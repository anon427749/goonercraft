package com.goonercraft.client.fluid;

import com.goonercraft.client.renderer.DynamicTrailRenderer;
import com.goonercraft.client.renderer.PortRenderTypes;
import com.goonercraft.entity.BaseGirlEntity;
import com.goonercraft.scene.SceneDefinition;
import com.mojang.blaze3d.vertex.PoseStack;
import java.util.ArrayList;
import java.util.ConcurrentModificationException;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.WeakHashMap;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.LightCoordsUtil;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

/// CLIENT: sticky strings of cum between two points: her mouth and his tip after oral, her hole and his tip when he
/// pulls out, her body and a drop falling off her, a drop and the ground. A Verlet chain of [#NODES] nodes pinned to
/// its two anchors ([Anchor]; an anchor that is gone leaves its end hanging free, falling, and sticking where it hits a
/// block). It sags (heavy damping, honey like), slowly gives way when held stretched, and keeps its volume: the longer,
/// the thinner, thinnest in the middle. Its stretch is counted apart from the solver (which keeps the segments near
/// their rest length): past [#snapStretch] times its first length, or too long, it snaps in the middle into two stubs,
/// each pulling back to its anchor and ending as a drop ([FluidDrops]); a drop also falls from the break.
/// Scene strings come from [#sceneTick]. Budget: [#MAX] in all, [#PER_GIRL] per girl.
public final class FluidStrings {
   static final int NODES = 10;
   static final int MAX = 24;
   static final int PER_GIRL = 4;
   static final double GRAVITY = 0.0035;
   static final double DAMPING = 0.88;
   static final int ITERATIONS = 4;
   static final double MAX_LENGTH = 0.9;
   static final double DRAW_DISTANCE = 40.0;

   private static final List<Str> STRINGS = new ArrayList<>();
   private static final Random RANDOM = new Random();

   private FluidStrings() {
   }

   /// One end of a string: where it is now (world), null when gone (the end then hangs free).
   public interface Anchor {
      Vec3 pos();

      /// Its place for drawing this frame (default: [#pos]).
      default Vec3 renderPos(float partialTicks) {
         return this.pos();
      }
   }

   /// A fixed point; with `ticks` >= 0 it lets go after that many ticks.
   public static final class FixedAnchor implements Anchor {
      private final Vec3 at;
      private int ticks;

      public FixedAnchor(Vec3 at, int ticks) {
         this.at = at;
         this.ticks = ticks;
      }

      @Override
      public Vec3 pos() {
         if (this.ticks == 0) {
            return null;
         }

         if (this.ticks > 0) {
            this.ticks--;
         }

         return this.at;
      }

      @Override
      public Vec3 renderPos(float partialTicks) {
         return this.ticks == 0 ? null : this.at;
      }
   }

   /// A drop ([FluidDrops]): it follows it, and stays where the drop ended (landed, caught).
   public static final class DropAnchor implements Anchor {
      private final FluidDrops.Drop drop;

      public DropAnchor(FluidDrops.Drop drop) {
         this.drop = drop;
      }

      @Override
      public Vec3 pos() {
         return this.drop.position();
      }

      @Override
      public Vec3 renderPos(float partialTicks) {
         if (this.drop.gone()) {
            return this.drop.position();
         }

         return new Vec3(this.drop.lx + (this.drop.x - this.drop.lx) * partialTicks, this.drop.ly + (this.drop.y - this.drop.ly) * partialTicks,
            this.drop.lz + (this.drop.z - this.drop.lz) * partialTicks);
      }
   }

   /// A girl's anchor bone ([BodyFluid#anchor]); a few missed frames are bridged with the last place.
   public static final class BoneAnchor implements Anchor {
      private final java.lang.ref.WeakReference<BaseGirlEntity> girl;
      private final String name;
      private Vec3 last;
      private int missing;

      public BoneAnchor(BaseGirlEntity girl, String name) {
         this.girl = new java.lang.ref.WeakReference<>(girl);
         this.name = name;
      }

      @Override
      public Vec3 pos() {
         BaseGirlEntity g = this.girl.get();
         Vec3 at = g == null || g.isRemoved() ? null : BodyFluid.anchor(g, this.name);
         if (at != null) {
            this.last = at;
            this.missing = 0;
            return at;
         }

         return ++this.missing < 4 ? this.last : null;
      }

      @Override
      public Vec3 renderPos(float partialTicks) {
         BaseGirlEntity g = this.girl.get();
         Vec3 at = g == null ? null : BodyFluid.anchor(g, this.name);
         return at != null ? at : this.missing < 4 ? this.last : null;
      }
   }

   /// One string.
   static final class Str {
      Anchor a;
      Anchor b;
      final double[] pos = new double[NODES * 3];
      final double[] prev = new double[NODES * 3];
      final double[] last = new double[NODES * 3];
      double volume;
      double rest;
      double first;
      double snapStretch;
      int age;
      boolean stub;
      boolean started;
      BaseGirlEntity owner;
      boolean aFree;
      boolean bFree;

      double length() {
         double length = 0.0;
         for (int i = 0; i + 1 < NODES; i++) {
            int o = i * 3;
            double dx = this.pos[o + 3] - this.pos[o];
            double dy = this.pos[o + 4] - this.pos[o + 1];
            double dz = this.pos[o + 5] - this.pos[o + 2];
            length += Math.sqrt(dx * dx + dy * dy + dz * dz);
         }

         return length;
      }
   }

   /// A string from `a` to `b` holding `volume` (blocks³), null when over budget or an anchor isn't there.
   public static Str connect(Anchor a, Anchor b, double volume, BaseGirlEntity owner) {
      if (a == null || b == null || !(volume > 0.0) || !Double.isFinite(volume)) {
         return null;
      }

      int mine = 0;
      for (Str str : STRINGS) {
         if (owner != null && str.owner == owner && !str.stub) {
            mine++;
         }
      }

      if (owner != null && mine >= PER_GIRL) {
         return null;
      }

      if (STRINGS.size() >= MAX) {
         STRINGS.remove(0);
      }

      Str str = new Str();
      str.a = a;
      str.b = b;
      str.volume = volume;
      str.owner = owner;
      str.snapStretch = 3.0 + RANDOM.nextDouble() * 1.8;
      STRINGS.add(str);
      return str;
   }

   static void tick(Level level) {
      List<Str> made = new ArrayList<>();
      for (Iterator<Str> it = STRINGS.iterator(); it.hasNext(); ) {
         Str str = it.next();
         boolean keep;
         try {
            keep = tick(level, str, made);
         } catch (RuntimeException e) {
            keep = false;
         }

         if (!keep) {
            it.remove();
         }
      }

      for (Str str : made) {
         if (STRINGS.size() < MAX + 4) {
            STRINGS.add(str);
         }
      }
   }

   private static void set(double[] array, int node, double x, double y, double z) {
      array[node * 3] = x;
      array[node * 3 + 1] = y;
      array[node * 3 + 2] = z;
   }

   /// False: it is gone.
   private static boolean tick(Level level, Str str, List<Str> made) {
      Vec3 a = str.a == null || str.aFree ? null : str.a.pos();
      Vec3 b = str.b == null || str.bFree ? null : str.b.pos();
      str.aFree |= a == null;
      str.bFree |= b == null;
      if (!str.started) {
         if (a == null || b == null) {
            return false;
         }

         for (int i = 0; i < NODES; i++) {
            double t = (double)i / (NODES - 1);
            set(str.pos, i, a.x + (b.x - a.x) * t, a.y + (b.y - a.y) * t, a.z + (b.z - a.z) * t);
            set(str.prev, i, a.x + (b.x - a.x) * t, a.y + (b.y - a.y) * t, a.z + (b.z - a.z) * t);
         }

         str.first = Math.max(0.03, a.distanceTo(b));
         str.rest = str.first;
         str.started = true;
      }

      str.age++;
      System.arraycopy(str.pos, 0, str.last, 0, str.pos.length);
      for (int i = 0; i < NODES; i++) {
         boolean pinned = i == 0 && a != null || i == NODES - 1 && b != null;
         if (pinned) {
            continue;
         }

         int o = i * 3;
         double vx = (str.pos[o] - str.prev[o]) * DAMPING;
         double vy = (str.pos[o + 1] - str.prev[o + 1]) * DAMPING;
         double vz = (str.pos[o + 2] - str.prev[o + 2]) * DAMPING;
         str.prev[o] = str.pos[o];
         str.prev[o + 1] = str.pos[o + 1];
         str.prev[o + 2] = str.pos[o + 2];
         // a free end carries the most: it is the drop at its end
         double weight = (i == 0 || i == NODES - 1) ? 2.5 : 1.0;
         str.pos[o] += vx;
         str.pos[o + 1] += vy - GRAVITY * weight;
         str.pos[o + 2] += vz;
      }

      if (str.stub) {
         str.rest *= 0.86;   // it pulls back to where it hangs
      } else {
         double length = str.length();
         if (length > str.rest) {
            str.rest += (length - str.rest) * 0.03;   // held stretched, it slowly gives way
         }
      }

      double segment = str.rest / (NODES - 1);
      for (int pass = 0; pass < ITERATIONS; pass++) {
         if (a != null) {
            set(str.pos, 0, a.x, a.y, a.z);
         }

         if (b != null) {
            set(str.pos, NODES - 1, b.x, b.y, b.z);
         }

         for (int i = 0; i + 1 < NODES; i++) {
            int p = i * 3;
            int q = p + 3;
            double dx = str.pos[q] - str.pos[p];
            double dy = str.pos[q + 1] - str.pos[p + 1];
            double dz = str.pos[q + 2] - str.pos[p + 2];
            double d = Math.sqrt(dx * dx + dy * dy + dz * dz);
            if (d < 1.0E-9 || d <= segment) {
               continue;   // a string only pulls
            }

            double diff = (d - segment) / d;
            boolean pinP = i == 0 && a != null;
            boolean pinQ = i + 1 == NODES - 1 && b != null;
            double wp = pinP ? 0.0 : pinQ ? 1.0 : 0.5;
            double wq = pinQ ? 0.0 : pinP ? 1.0 : 0.5;
            str.pos[p] += dx * diff * wp;
            str.pos[p + 1] += dy * diff * wp;
            str.pos[p + 2] += dz * diff * wp;
            str.pos[q] -= dx * diff * wq;
            str.pos[q + 1] -= dy * diff * wq;
            str.pos[q + 2] -= dz * diff * wq;
         }
      }

      // a free end that hits a block sticks there (body to ground)
      for (int end = 0; end < 2; end++) {
         boolean free = end == 0 ? a == null : b == null;
         int i = end == 0 ? 0 : NODES - 1;
         int o = i * 3;
         if (!free || level == null) {
            continue;
         }

         BlockPos at = BlockPos.containing(str.pos[o], str.pos[o + 1], str.pos[o + 2]);
         if (!level.getBlockState(at).getCollisionShape(level, at).isEmpty()) {
            Vec3 hit = new Vec3(str.prev[o], Math.max(str.prev[o + 1], at.getY() + 1.0), str.prev[o + 2]);
            set(str.pos, i, hit.x, hit.y, hit.z);
            if (end == 0) {
               str.a = new FixedAnchor(hit, -1);
               str.aFree = false;
            } else {
               str.b = new FixedAnchor(hit, -1);
               str.bFree = false;
            }

            BlockStains.paint(level, hit, Direction.UP, 0.04, 0.5);
         }
      }

      double length = str.length();
      for (double v : str.pos) {
         if (!Double.isFinite(v)) {
            return false;
         }
      }

      if (str.stub) {
         if (length < 0.012 || str.age > 70 || a == null && b == null) {
            // what is left becomes a drop at its tip
            int tip = (a != null ? NODES - 1 : 0) * 3;
            FluidDrops.emit(new Vec3(str.pos[tip], str.pos[tip + 1], str.pos[tip + 2]), Vec3.ZERO, str.volume * 0.8, str.owner, 3);
            return false;
         }

         return true;
      }

      boolean bothFree = a == null && b == null;
      double stretch = length / str.first;
      if (stretch > str.snapStretch || length > MAX_LENGTH || str.age > 520 || bothFree && str.age > 10 || radius(str, length) < 0.0011) {
         snap(str, a, b, made);
         return false;
      }

      return true;
   }

   /// Mean radius of a string of this length holding its volume.
   private static double radius(Str str, double length) {
      return Math.sqrt(str.volume / (Math.PI * Math.max(0.01, length)));
   }

   /// It breaks in the middle: a stub on each anchored end and a drop from the break.
   private static void snap(Str str, Vec3 a, Vec3 b, List<Str> made) {
      int mid = NODES / 2;
      int m = mid * 3;
      Vec3 at = new Vec3(str.pos[m], str.pos[m + 1], str.pos[m + 2]);
      Vec3 velocity = new Vec3(str.pos[m] - str.prev[m], str.pos[m + 1] - str.prev[m + 1], str.pos[m + 2] - str.prev[m + 2]);
      FluidDrops.emit(at, velocity, str.volume * 0.25, str.owner, 3);
      if (a != null) {
         made.add(stub(str, str.a, 0, mid));
      }

      if (b != null) {
         made.add(stub(str, str.b, NODES - 1, mid));
      }
   }

   /// A stub from the anchored node `from` to the break at node `to`: it keeps that half's shape and motion.
   private static Str stub(Str str, Anchor anchor, int from, int to) {
      Str stub = new Str();
      stub.a = anchor;
      stub.stub = true;
      stub.started = true;
      stub.owner = str.owner;
      stub.volume = str.volume * 0.35;
      stub.snapStretch = 99.0;
      stub.bFree = true;
      for (int i = 0; i < NODES; i++) {
         double t = (double)i / (NODES - 1) * Math.abs(to - from);
         int lo = (int)Math.floor(t);
         int hi = Math.min(Math.abs(to - from), lo + 1);
         double f = t - lo;
         int nodeLo = from + (to > from ? lo : -lo);
         int nodeHi = from + (to > from ? hi : -hi);
         for (int k = 0; k < 3; k++) {
            stub.pos[i * 3 + k] = str.pos[nodeLo * 3 + k] + (str.pos[nodeHi * 3 + k] - str.pos[nodeLo * 3 + k]) * f;
            stub.prev[i * 3 + k] = str.prev[nodeLo * 3 + k] + (str.prev[nodeHi * 3 + k] - str.prev[nodeLo * 3 + k]) * f;
         }
      }

      System.arraycopy(stub.pos, 0, stub.last, 0, stub.pos.length);
      stub.first = Math.max(0.01, stub.length());
      stub.rest = stub.first;
      return stub;
   }

   // =====================================================================================================
   // Drawing
   // =====================================================================================================

   static void render(PoseStack poseStack, SubmitNodeCollector collector, Vec3 camera, float partialTicks, Level level) {
      if (STRINGS.isEmpty() || level == null) {
         return;
      }

      List<float[][]> tubes = new ArrayList<>();
      for (Str str : STRINGS) {
         if (!str.started) {
            continue;
         }

         float[] points = new float[NODES * 3];
         for (int i = 0; i < NODES * 3; i++) {
            double at = str.last[i] + (str.pos[i] - str.last[i]) * partialTicks;
            points[i] = (float)(at - (i % 3 == 0 ? camera.x : i % 3 == 1 ? camera.y : camera.z));
         }

         // pinned ends at their anchors as drawn this frame (they move with her between ticks)
         Vec3 a = str.aFree || str.a == null ? null : str.a.renderPos(partialTicks);
         Vec3 b = str.bFree || str.b == null ? null : str.b.renderPos(partialTicks);
         if (a != null) {
            points[0] = (float)(a.x - camera.x);
            points[1] = (float)(a.y - camera.y);
            points[2] = (float)(a.z - camera.z);
         }

         if (b != null) {
            int e = (NODES - 1) * 3;
            points[e] = (float)(b.x - camera.x);
            points[e + 1] = (float)(b.y - camera.y);
            points[e + 2] = (float)(b.z - camera.z);
         }

         if (Math.abs(points[0]) + Math.abs(points[1]) + Math.abs(points[2]) > DRAW_DISTANCE * 1.7) {
            continue;
         }

         double length = 0.0;
         for (int i = 0; i + 1 < NODES; i++) {
            double dx = points[i * 3 + 3] - points[i * 3];
            double dy = points[i * 3 + 4] - points[i * 3 + 1];
            double dz = points[i * 3 + 5] - points[i * 3 + 2];
            length += Math.sqrt(dx * dx + dy * dy + dz * dz);
         }

         double base = radius(str, length);
         float[] radius = new float[NODES];
         float[] alpha = new float[NODES];
         for (int i = 0; i < NODES; i++) {
            double t = (double)i / (NODES - 1);
            // a string thins in its middle; a stub from its anchor to its round tip
            double profile = str.stub ? 1.25 - 0.45 * t : 1.4 - 0.8 * Math.sin(Math.PI * t);
            radius[i] = (float)Math.max(0.0012, Math.min(0.03, base * profile));
            alpha[i] = (float)Math.min(0.97, 0.78 + radius[i] * 20.0);
         }

         int light = LightCoordsUtil.getLightCoords(level, BlockPos.containing(str.pos[0], str.pos[1], str.pos[2]));
         float drop = (float)Math.max(0.006, Math.min(0.028, Math.cbrt(str.volume * 0.2 * 0.75 / Math.PI)));
         tubes.add(new float[][]{points, radius, alpha, {light, drop, str.aFree ? 1 : 0, str.bFree || str.stub ? 1 : 0}});
      }

      if (tubes.isEmpty()) {
         return;
      }

      collector.submitCustomGeometry(poseStack, PortRenderTypes.fluid(DynamicTrailRenderer.texture()), (pose, buffer) -> {
         try {
            for (float[][] tube : tubes) {
               float[] points = tube[0];
               int light = (int)tube[3][0];
               float drop = tube[3][1];
               FluidMesh.tube(pose, buffer, points, tube[1], tube[2], NODES, light);
               Vector3f down = new Vector3f(0.0F, -1.0F, 0.0F);
               // beads where it holds on, a drop at a free end
               for (int end = 0; end < 2; end++) {
                  int o = end == 0 ? 0 : (NODES - 1) * 3;
                  boolean free = tube[3][2 + end] > 0;
                  float r = tube[1][end == 0 ? 0 : NODES - 1];
                  Vector3f c = new Vector3f(points[o], points[o + 1], points[o + 2]);
                  if (free) {
                     FluidMesh.drop(pose, buffer, c.add(0.0F, -drop * 0.4F, 0.0F), down, drop * 1.25F, drop, 0.92F, light, false);
                  } else {
                     FluidMesh.drop(pose, buffer, c, down, r * 1.5F, r * 1.35F, 0.92F, light, false);
                  }
               }
            }
         } catch (RuntimeException e) {
            com.goonercraft.Main.LOGGER.warn("[fluid] strings draw: {}", e.toString());
         }
      });
   }

   // =====================================================================================================
   // Scenes: strings when he pulls out
   // =====================================================================================================

   private static final Map<BaseGirlEntity, SceneState> SCENES = new WeakHashMap<>();

   static final class SceneState {
      boolean finishing;
      boolean inside;
      String hole;
      int cooldown;
      Vec3 lastTip;
   }

   /// Every client tick: during a scene's finish, a string between her hole (or mouth) and his tip each time the tip
   /// comes out of her; when the finish ends (he pulls out, the stand-in is gone), one from her to where his tip was,
   /// falling free. Oral: a few drops on her lips and chin too.
   static void sceneTick() {
      List<BaseGirlEntity> girls;
      try {
         girls = new ArrayList<>(BaseGirlEntity.getGirlEntityList(true));
      } catch (ConcurrentModificationException e) {
         return;
      }

      for (BaseGirlEntity girl : girls) {
         if (girl.isRemoved() || !girl.level().isClientSide()) {
            continue;
         }

         SceneDefinition scene = girl.runningScene();
         SceneState state = SCENES.get(girl);
         if (scene == null && (state == null || !state.finishing)) {
            continue;
         }

         if (state == null) {
            state = new SceneState();
            SCENES.put(girl, state);
         }

         SceneDefinition.Step step = scene == null ? null : scene.stepOf(girl.getCurrentAction());
         boolean finishing = step != null && step.last;
         if (finishing) {
            Set<Wetness.Kind> kinds = Wetness.kinds(scene);
            state.hole = hole(girl, kinds);
         }

         if (state.cooldown > 0) {
            state.cooldown--;
         }

         String hole = state.hole;
         Vec3 tip = BodyFluid.anchor(girl, "nut");
         Vec3 base = BodyFluid.anchor(girl, "cock");
         Vec3 at = hole == null ? null : BodyFluid.anchor(girl, hole);
         if (finishing && tip != null && at != null) {
            double d = tip.distanceTo(at);
            // out of her when the tip and the root of his dick lie on the same side of her hole
            boolean out = base == null || tip.subtract(at).dot(base.subtract(at)) > 0.0;
            if (!out || d < 0.06) {
               state.inside = true;
            } else if (state.inside && d > 0.07 && state.cooldown == 0) {
               connect(new BoneAnchor(girl, hole), new BoneAnchor(girl, "nut"), FluidDrops.REF_VOLUME * (2.4 + RANDOM.nextDouble() * 2.0), girl);
               state.inside = false;
               state.cooldown = 30;
            }

            state.lastTip = tip;
         }

         if (state.finishing && !finishing && hole != null && state.lastTip != null) {
            // the finish is over: he pulls out
            Vec3 now = BodyFluid.anchor(girl, hole);
            if (now != null && now.distanceTo(state.lastTip) < 0.6) {
               connect(new BoneAnchor(girl, hole), new FixedAnchor(state.lastTip, 3), FluidDrops.REF_VOLUME * 3.2, girl);
            }

            if ("mouth".equals(hole) && now != null) {
               BodyFluid.splash(girl, now.add(0.0, -0.04, 0.0), 0.08, 4, FluidDrops.REF_VOLUME * 0.8);
            }

            state.lastTip = null;
            state.inside = false;
         }

         state.finishing = finishing;
      }
   }

   /// Her anchor for the scene's contact: her mouth (oral), else her hole.
   private static String hole(BaseGirlEntity girl, Set<Wetness.Kind> kinds) {
      String[] names = kinds.contains(Wetness.Kind.ORAL) && !kinds.contains(Wetness.Kind.VAGINAL) && !kinds.contains(Wetness.Kind.ANAL)
         ? new String[]{"mouth"}
         : kinds.contains(Wetness.Kind.ANAL) ? new String[]{"asshole", "fuckhole", "vagina"} : new String[]{"vagina", "fuckhole", "asshole"};
      for (String name : names) {
         if (BodyFluid.anchor(girl, name) != null) {
            return name;
         }
      }

      return null;
   }

   static void clear() {
      STRINGS.clear();
      SCENES.clear();
   }

   static int count() {
      return STRINGS.size();
   }
}
