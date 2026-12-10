package com.goonercraft.client.fluid;

import com.goonercraft.client.renderer.DynamicTrailRenderer;
import com.goonercraft.client.renderer.PortRenderTypes;
import com.goonercraft.entity.BaseGirlEntity;
import com.mojang.blaze3d.vertex.PoseStack;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Random;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.LightCoordsUtil;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import org.joml.Vector3f;

/// CLIENT: free drops of cum anywhere in the world, one emitter for everything ([#emit], [#spurt]): scenes, her leak
/// ([DynamicTrailRenderer#leak]), his own finish ([com.goonercraft.client.self.SelfActions]). Per client tick, in
/// blocks per tick:
///   - flying: gravity and a little drag; drops of one spurt are linked, a sticky string is drawn between neighbours
///     while they are close ([#LINK_MAX]), so a shot is a rope that tears into drops;
///   - a girl in the way: it sticks to her cube faces and runs down her ([BodyFluid#catchDrop]); another living
///     thing: it sticks to the cube faces of its model the same way ([ModelFluid#catchDrop]), or to its bounding
///     box while its model isn't drawn (it slides down and drops off);
///   - a block's top: it lands in a puddle (one smooth surface per floor cell, [Puddle]) and stains the block
///     ([BlockStains]); the puddle soaks in after a while, the stain stays longer;
///   - a block's side: it sticks and slowly runs down, leaving a stain trail; at the lower edge it hangs, stretches
///     into a string ([Strand]) and drips off; under a ceiling it hangs at once.
/// Budget: at most [#MAX_DROPS] (the oldest go), [#MAX_PUDDLES] puddle cells; not drawn beyond [#DRAW_DISTANCE],
/// gone beyond [#KEEP_DISTANCE]. NaN never gets in ([#emit]) nor out ([FluidMesh]).
public final class FluidDrops {
   public static final int MAX_DROPS = 320;
   static final int MAX_PUDDLES = 48;
   static final int PUDDLE_DROPS = 200;
   public static final double GRAVITY = 0.032;
   static final double DRAG = 0.985;
   /// A drop of [#REF_VOLUME] has a radius of about 0.021 blocks (a third of a model pixel).
   public static final double REF_VOLUME = 4.0E-5;
   static final double LINK_MAX = 0.6;
   static final double DRAW_DISTANCE = 48.0;
   static final double KEEP_DISTANCE = 96.0;
   /// Ticks a puddle stays fresh, then soaks in over [#SOAK_TICKS] (its stain stays).
   static final int PUDDLE_FRESH = 700;
   static final int SOAK_TICKS = 500;

   enum State { FLYING, WALL, HANG, ENTITY, GONE }

   private static final List<Drop> DROPS = new ArrayList<>();
   private static final Map<Long, FloorPuddle> PUDDLES = new HashMap<>();
   private static final Random RANDOM = new Random();
   /// Dev: landed shot drops joined to the one before.
   private static int joins;
   /// Per spurt: where its last drop landed (x y z volume).
   private static final Map<Integer, double[]> LANDED = new HashMap<>();
   private static int shots;

   private FluidDrops() {
   }

   /// One drop.
   public static final class Drop {
      double x;
      double y;
      double z;
      double lx;
      double ly;
      double lz;
      double vx;
      double vy;
      double vz;
      double volume;
      State state = State.FLYING;
      Direction face;
      int age;
      /// The drop before it in the same shot: a string is drawn between them while close.
      Drop link;
      /// Hanging at a block's lower edge or a ceiling: its string.
      Strand hang;
      int hangTicks;
      Entity entity;
      double ox;
      double oy;
      double oz;
      /// Who it came from (not caught by them for its first ticks).
      Object source;
      int grace;
      /// It ended in a puddle on a floor (its string to the next drop of the shot lies on the floor too).
      boolean landed;
      /// Clear liquid (her squirt): drawn like water, doesn't cling to anyone as cum, leaves no puddle.
      boolean clear;
      /// The spurt it came from (0 = none).
      int shot;

      double radius() {
         return Math.cbrt(this.volume * 0.75 / Math.PI);
      }

      public Vec3 position() {
         return new Vec3(this.x, this.y, this.z);
      }

      public boolean gone() {
         return this.state == State.GONE;
      }
   }

   // =====================================================================================================
   // Emitter
   // =====================================================================================================

   /// A drop at `pos` (world) with `velocity` (blocks per tick) and `volume` (blocks³, [#REF_VOLUME] a normal drop);
   /// null when not made (NaN, nothing in it). `source` (may be null) doesn't catch it for `grace` ticks.
   public static Drop emit(Vec3 pos, Vec3 velocity, double volume, Object source, int grace) {
      if (pos == null || velocity == null || !Double.isFinite(pos.x + pos.y + pos.z + velocity.x + velocity.y + velocity.z + volume) || volume <= 0.0
         || velocity.lengthSqr() > 4.0) {
         return null;
      }

      if (DROPS.size() >= MAX_DROPS) {
         DROPS.remove(0).state = State.GONE;   // the oldest
      }

      Drop drop = new Drop();
      drop.x = drop.lx = pos.x;
      drop.y = drop.ly = pos.y;
      drop.z = drop.lz = pos.z;
      drop.vx = velocity.x;
      drop.vy = velocity.y;
      drop.vz = velocity.z;
      drop.volume = Math.min(volume, REF_VOLUME * 40.0);
      drop.source = source;
      drop.grace = grace;
      DROPS.add(drop);
      return drop;
   }

   public static Drop emit(Vec3 pos, Vec3 velocity, double volume) {
      return emit(pos, velocity, volume, null, 0);
   }

   /// A new shot id: the drops of one stream share it ([#streamDrop]).
   static int newShot() {
      return ++shots == 0 ? ++shots : shots;
   }

   /// One drop of a stream fed out over several ticks (a pulse that stays on the tip while it pumps): linked to the
   /// one before it (`before`, null for the first), with the stream's shot id. Null when it couldn't be made.
   static Drop streamDrop(Vec3 from, Vec3 velocity, double volume, Object source, Drop before, int shot) {
      return streamDrop(from, velocity, volume, source, before, shot, false);
   }

   static Drop streamDrop(Vec3 from, Vec3 velocity, double volume, Object source, Drop before, int shot, boolean clear) {
      Drop drop = emit(from, velocity, volume, source, 1);   // it leaves the tip outwards: it may land on him (her stand-in) at once
      if (drop != null) {
         drop.link = before;
         drop.shot = shot;
         drop.clear = clear;
      }

      return drop;
   }

   /// A spurt: `count` drops from `from` along `direction` (unit) at `speed` (blocks per tick), the first fastest and
   /// biggest, the rest slower behind it, each linked to the one before (a rope that stretches out and tears).
   /// `volume` = all of it.
   public static void spurt(Vec3 from, Vec3 direction, double speed, int count, double volume, Object source) {
      if (from == null || direction == null || count <= 0 || direction.lengthSqr() < 1.0E-8) {
         return;
      }

      Vec3 dir = direction.normalize();
      Drop before = null;
      int shot = ++shots == 0 ? ++shots : shots;
      for (int i = 0; i < count; i++) {
         double t = (double)i / Math.max(1, count - 1);
         double s = speed * (1.0 - 0.6 * t) * (0.94 + RANDOM.nextDouble() * 0.12);
         // a little spread, growing to the tail (one pulse is one stream, not a spray of drops)
         Vec3 spread = new Vec3(RANDOM.nextGaussian(), RANDOM.nextGaussian(), RANDOM.nextGaussian()).scale(0.0012 + 0.0035 * t);
         double share = volume / count * (1.5 - t) * (0.7 + RANDOM.nextDouble() * 0.6);
         Drop drop = emit(from, dir.scale(s).add(spread), share, source, 5);
         if (drop != null) {
            drop.link = before;
            drop.shot = shot;
            before = drop;
         }
      }
   }

   // =====================================================================================================
   // Ticking
   // =====================================================================================================

   static void tick(Level level, Vec3 camera) {
      if (level == null) {
         return;
      }

      for (Iterator<Drop> it = DROPS.iterator(); it.hasNext(); ) {
         Drop drop = it.next();
         drop.lx = drop.x;
         drop.ly = drop.y;
         drop.lz = drop.z;
         drop.age++;
         if (drop.grace > 0) {
            drop.grace--;
         }

         try {
            switch (drop.state) {
               case FLYING -> fly(level, drop);
               case WALL -> wall(level, drop);
               case HANG -> hang(level, drop);
               case ENTITY -> stuck(drop);
               default -> {
               }
            }
         } catch (RuntimeException e) {
            drop.state = State.GONE;
         }

         if (!Double.isFinite(drop.x + drop.y + drop.z + drop.vx + drop.vy + drop.vz) || drop.y < level.getMinY() - 8 || drop.age > 1800
            || camera != null && Math.abs(drop.x - camera.x) + Math.abs(drop.z - camera.z) > KEEP_DISTANCE * 1.4) {
            drop.state = State.GONE;
         }

         if (drop.state == State.GONE) {
            it.remove();
         }
      }

      for (Drop drop : DROPS) {
         if (drop.link != null && dist(drop, drop.link) > LINK_MAX) {
            drop.link = null;   // the string between them tore
         }
      }

      tickPuddles(level);
   }

   private static double dist(Drop a, Drop b) {
      double dx = a.x - b.x;
      double dy = a.y - b.y;
      double dz = a.z - b.z;
      return Math.sqrt(dx * dx + dy * dy + dz * dz);
   }

   private static void fly(Level level, Drop drop) {
      drop.vy -= GRAVITY;
      drop.vx *= DRAG;
      drop.vy *= DRAG;
      drop.vz *= DRAG;
      double tx = drop.x + drop.vx;
      double ty = drop.y + drop.vy;
      double tz = drop.z + drop.vz;
      if (!drop.clear) {
         BodyFluid.wantFacesNear(drop.x, drop.y, drop.z);
      }

      if (!drop.clear && (BodyFluid.catchDrop(drop, tx, ty, tz) || ModelFluid.catchDrop(level, drop, tx, ty, tz))) {
         drop.state = State.GONE;
         return;
      }

      if (!drop.clear && stickToEntity(level, drop, tx, ty, tz)) {
         return;
      }

      Vec3 from = new Vec3(drop.x, drop.y, drop.z);
      Vec3 to = new Vec3(tx, ty, tz);
      BlockHitResult hit = level.clip(new ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.ANY, CollisionContext.empty()));
      if (hit.getType() != HitResult.Type.BLOCK) {
         drop.x = tx;
         drop.y = ty;
         drop.z = tz;
         return;
      }

      Vec3 at = hit.getLocation();
      Direction face = hit.getDirection();
      if (!level.getFluidState(hit.getBlockPos()).isEmpty() || drop.clear) {
         drop.state = State.GONE;   // into water or lava; clear liquid soaks away
         return;
      }

      double r = drop.radius();
      double amount = Math.min(1.0, 0.45 + drop.volume / REF_VOLUME * 0.25);
      if (face == Direction.UP) {
         double speed = Math.sqrt(drop.vx * drop.vx + drop.vy * drop.vy + drop.vz * drop.vz);
         if (speed > 0.06) {
            // it splats: part of it runs out on the floor, the puddle's outline gets ragged
            land(level, at, drop.volume * 0.55);
            for (int i = 0; i < 3; i++) {
               double reach = speed * (0.3 + RANDOM.nextDouble() * 0.5);
               double angle = RANDOM.nextDouble() * Math.PI * 2.0;
               double ax = drop.vx * 0.8 + Math.cos(angle) * reach;
               double az = drop.vz * 0.8 + Math.sin(angle) * reach;
               land(level, at.add(ax, 0.0, az), drop.volume * 0.15);
            }
         } else {
            land(level, at, drop.volume);
         }

         BlockStains.paint(level, at, face, r * 2.2 + 0.02, amount);
         double[] before = drop.shot != 0 ? LANDED.get(drop.shot) : null;
         if (before != null && Math.abs(before[1] - at.y) < 0.05
            && (before[0] - at.x) * (before[0] - at.x) + (before[2] - at.z) * (before[2] - at.z) < 0.45 * 0.45) {
            // the shot's rope lands as a line: goo joining its puddles on the floor
            double dx = before[0] - at.x;
            double dz = before[2] - at.z;
            double length = Math.sqrt(dx * dx + dz * dz);
            int steps = (int)Math.min(12, length / 0.035);
            for (int i = 1; i < steps; i++) {
               double t = (double)i / steps;
               Vec3 p = new Vec3(at.x + dx * t, at.y, at.z + dz * t);
               land(level, p, Math.min(drop.volume, before[3]) * 0.35);
               BlockStains.paint(level, p, face, r * 1.2, amount * 0.6);
            }

            joins++;
         }

         drop.landed = true;
         if (drop.shot != 0) {
            if (LANDED.size() > 64) {
               LANDED.clear();
            }

            LANDED.put(drop.shot, new double[]{at.x, at.y, at.z, drop.volume});
         }
         drop.x = at.x;
         drop.y = at.y;
         drop.z = at.z;
         drop.state = State.GONE;
         return;
      }

      drop.x = at.x + face.getStepX() * r * 0.5;
      drop.y = at.y + face.getStepY() * r * 0.5;
      drop.z = at.z + face.getStepZ() * r * 0.5;
      drop.vx = 0.0;
      drop.vz = 0.0;
      drop.vy = 0.0;
      drop.face = face;
      BlockStains.paint(level, at, face, r * 1.8 + 0.01, amount);
      drop.state = face == Direction.DOWN ? State.HANG : State.WALL;
   }

   /// A living thing that isn't a girl (girls catch drops on their cube faces): the drop sticks to its box.
   private static boolean stickToEntity(Level level, Drop drop, double tx, double ty, double tz) {
      AABB path = new AABB(drop.x, drop.y, drop.z, tx, ty, tz).inflate(0.05);
      for (LivingEntity entity : level.getEntitiesOfClass(LivingEntity.class, path, e -> !(e instanceof BaseGirlEntity) && e.isAlive() && !e.isSpectator())) {
         if (drop.grace > 0 && entity == drop.source || ModelFluid.modelled(entity)) {
            continue;   // its own shot, or drops meet its drawn model ([ModelFluid])
         }

         AABB box = entity.getBoundingBox();
         if (box.contains(drop.x, drop.y, drop.z)) {
            continue;   // it comes out of this one (his own finish)
         }

         if (box.clip(new Vec3(drop.x, drop.y, drop.z), new Vec3(tx, ty, tz)).isEmpty() && !box.contains(tx, ty, tz)) {
            continue;
         }

         Vec3 at = box.clip(new Vec3(drop.x, drop.y, drop.z), new Vec3(tx, ty, tz)).orElse(new Vec3(tx, ty, tz));
         drop.entity = entity;
         drop.ox = at.x - entity.getX();
         drop.oy = at.y - entity.getY();
         drop.oz = at.z - entity.getZ();
         drop.x = at.x;
         drop.y = at.y;
         drop.z = at.z;
         drop.state = State.ENTITY;
         return true;
      }

      return false;
   }

   /// Stuck on an entity's box (its model wasn't drawn): moves onto its model once it is ([ModelFluid#adopt]), else
   /// slides down its box, falls off at its feet, when it is gone, or when it moves fast.
   private static void stuck(Drop drop) {
      Entity entity = drop.entity;
      if (entity == null || entity.isRemoved()) {
         drop.state = State.FLYING;
         return;
      }

      if (entity instanceof LivingEntity living && ModelFluid.adopt(living, drop)) {
         drop.state = State.GONE;   // its model is drawn now: the drop clings to it there
         return;
      }

      drop.oy -= 0.003 * Math.min(2.0, 0.5 + drop.volume / REF_VOLUME);
      drop.volume *= 0.997;
      drop.x = entity.getX() + drop.ox;
      drop.y = entity.getY() + drop.oy;
      drop.z = entity.getZ() + drop.oz;
      Vec3 motion = entity.getDeltaMovement();
      if (drop.oy < 0.04 || motion.lengthSqr() > 0.09 && RANDOM.nextInt(6) == 0 || drop.age > 1200) {
         drop.vx = motion.x;
         drop.vy = motion.y;
         drop.vz = motion.z;
         drop.entity = null;
         drop.state = State.FLYING;
      }
   }

   /// Stuck on a block's side: runs down slowly, leaving a stain; over the lower edge it hangs.
   private static void wall(Level level, Drop drop) {
      Direction face = drop.face;
      double r = drop.radius();
      double heavy = Math.min(2.2, drop.volume / REF_VOLUME);
      if (heavy < 0.12) {
         drop.state = State.GONE;   // all of it left in its trail
         return;
      }

      drop.vy = Math.max(drop.vy - 0.0005, -0.009 * heavy);
      double ny = drop.y + drop.vy;
      double moved = Math.abs(drop.vy);
      drop.volume *= Math.max(0.0, 1.0 - moved * 1.6);
      // the block it runs on, at its new height
      double bx = drop.x - face.getStepX() * (r * 0.5 + 0.02);
      double bz = drop.z - face.getStepZ() * (r * 0.5 + 0.02);
      BlockPos behind = BlockPos.containing(bx, ny, bz);
      BlockState state = level.getBlockState(behind);
      boolean wall = !state.isAir() && state.isFaceSturdy(level, behind, face);
      BlockPos front = BlockPos.containing(drop.x + face.getStepX() * 0.02, ny - r, drop.z + face.getStepZ() * 0.02);
      if (!level.getBlockState(front).getCollisionShape(level, front).isEmpty()) {
         // it reached the floor in front of the wall
         Vec3 at = new Vec3(drop.x, Math.floor(ny - r) + 1.0, drop.z).add(face.getStepX() * r, 0.0, face.getStepZ() * r);
         land(level, at, drop.volume);
         BlockStains.paint(level, at, Direction.UP, r * 2.0, 0.6);
         drop.state = State.GONE;
         return;
      }

      if (!wall) {
         // over the lower edge: it hangs there
         drop.y = Math.floor(drop.y);   // the lower edge of the block it ran down
         drop.state = State.HANG;
         return;
      }

      drop.y = ny;
      BlockStains.paint(level, new Vec3(drop.x - face.getStepX() * r * 0.5, drop.y, drop.z - face.getStepZ() * r * 0.5), face, r * 1.15,
         0.12 + 0.2 * Math.min(1.0, heavy));
   }

   /// Whether something still holds a puddle: any of its drops has a block under it.
   private static boolean floorUnder(Level level, FloorPuddle puddle) {
      if (level == null || puddle.drops.isEmpty()) {
         return true;
      }

      for (double[] d : puddle.drops) {
         BlockPos below = BlockPos.containing(d[0], puddle.floor - 0.05, d[1]);
         if (!level.isLoaded(below) || !level.getBlockState(below).getCollisionShape(level, below).isEmpty()) {
            return true;
         }
      }

      return false;
   }

   /// Whether a hanging drop still hangs from something: a block just above it or right beside its top (an edge).
   private static boolean held(Level level, Drop drop) {
      for (int dx = -1; dx <= 1; dx++) {
         for (int dz = -1; dz <= 1; dz++) {
            BlockPos pos = BlockPos.containing(drop.x + dx * 0.12, drop.y + 0.05, drop.z + dz * 0.12);
            if (!level.isLoaded(pos) || !level.getBlockState(pos).getCollisionShape(level, pos).isEmpty()) {
               return true;
            }
         }
      }

      return false;
   }

   /// Hanging at an edge or under a ceiling: a string grows under it and drips off; what is left stays a moment.
   private static void hang(Level level, Drop drop) {
      if (!held(level, drop)) {   // the block it hung from was broken: it falls
         drop.hang = null;
         drop.vx = 0.0;
         drop.vy = 0.0;
         drop.vz = 0.0;
         drop.state = State.FLYING;
         return;
      }

      if (drop.hang == null) {
         drop.hang = new Strand(drop.volume * 0.7);
      }

      Vec3 top = new Vec3(drop.x, drop.y, drop.z);
      drop.hang.tick(top, drop.volume > REF_VOLUME * 0.3 ? 2.0E-7 : 0.0);
      drop.hangTicks++;
      if (drop.hang.snapped != null) {
         double[] s = drop.hang.snapped;
         drop.hang.snapped = null;
         double falling = Math.min(drop.volume * 0.75, Math.max(s[6], drop.volume * 0.4));
         Drop fall = emit(new Vec3(s[0], s[1], s[2]), new Vec3(s[3], s[4], s[5]), falling, null, 0);
         drop.volume -= falling;
         if (fall != null) {
            fall.link = null;
         }
      }

      if (drop.volume < REF_VOLUME * 0.08 && drop.hangTicks > 30 || drop.hangTicks > 900) {
         drop.state = State.GONE;
      }
   }

   // =====================================================================================================
   // Puddles
   // =====================================================================================================

   /// A smooth puddle on one floor cell (2 x 2 blocks at one height).
   static final class FloorPuddle {
      final double floor;
      final List<double[]> drops = new ArrayList<>();
      final Puddle mesh;
      boolean dirty;
      int age;

      FloorPuddle(double floor) {
         this.floor = floor;
         this.mesh = new Puddle(floor);
      }
   }

   private static long cell(double x, double y, double z) {
      long cx = (long)Math.floor(x / 2.0) & 0x1FFFFF;
      long cz = (long)Math.floor(z / 2.0) & 0x1FFFFF;
      long cy = Math.round(y * 32.0) & 0x3FFFFF;
      return cx << 43 | cz << 22 | cy;
   }

   /// A drop landed on a floor at `at`.
   static void land(Level level, Vec3 at, double volume) {
      long key = cell(at.x, at.y, at.z);
      FloorPuddle puddle = PUDDLES.get(key);
      if (puddle == null) {
         if (PUDDLES.size() >= MAX_PUDDLES) {
            Long oldest = null;
            int age = -1;
            for (Map.Entry<Long, FloorPuddle> entry : PUDDLES.entrySet()) {
               if (entry.getValue().age > age) {
                  age = entry.getValue().age;
                  oldest = entry.getKey();
               }
            }

            PUDDLES.remove(oldest);
         }

         puddle = new FloorPuddle(at.y);
         PUDDLES.put(key, puddle);
      }

      double weight = Math.max(0.35, Math.min(4.0, volume / REF_VOLUME));
      if (puddle.drops.size() >= PUDDLE_DROPS) {
         double[] nearest = null;
         double best = Double.MAX_VALUE;
         for (double[] d : puddle.drops) {
            double dd = (d[0] - at.x) * (d[0] - at.x) + (d[1] - at.z) * (d[1] - at.z);
            if (dd < best) {
               best = dd;
               nearest = d;
            }
         }

         nearest[2] = Math.min(6.0, nearest[2] + weight * 0.5);
      } else {
         puddle.drops.add(new double[]{at.x, at.z, weight});
      }

      puddle.age = Math.min(puddle.age, PUDDLE_FRESH / 2);
      puddle.dirty = true;
   }

   private static void tickPuddles(Level level) {
      int rebuilt = 0;
      for (Iterator<FloorPuddle> it = PUDDLES.values().iterator(); it.hasNext(); ) {
         FloorPuddle puddle = it.next();
         puddle.age++;
         if (puddle.age > PUDDLE_FRESH + SOAK_TICKS || puddle.age % 10 == 0 && !floorUnder(level, puddle)) {
            it.remove();   // dried in, or the block under it was broken
            continue;
         }

         if (puddle.dirty && rebuilt < 4) {
            puddle.mesh.rebuild(puddle.drops, 1.0F);
            puddle.dirty = false;
            rebuilt++;
         }
      }
   }

   // =====================================================================================================
   // Drawing
   // =====================================================================================================

   static void render(PoseStack poseStack, SubmitNodeCollector collector, Vec3 camera, float partialTicks, Level level) {
      if (level == null || DROPS.isEmpty() && PUDDLES.isEmpty()) {
         return;
      }

      // everything is gathered now (camera relative floats), drawn in the callback
      List<float[]> beads = new ArrayList<>();
      List<float[]> tubes = new ArrayList<>();
      List<Strand> hanging = new ArrayList<>();
      List<int[]> hangingLight = new ArrayList<>();
      boolean goo = GooRenderer.enabled();   // flying goo drawn as one liquid with the goo on the girls: a shot is one rope
      java.util.IdentityHashMap<Drop, float[]> streams = new java.util.IdentityHashMap<>();   // flying drops: camera relative x y z, radius, light
      for (Drop drop : DROPS) {
         double x = drop.lx + (drop.x - drop.lx) * partialTicks;
         double y = drop.ly + (drop.y - drop.ly) * partialTicks;
         double z = drop.lz + (drop.z - drop.lz) * partialTicks;
         if (drop.state == State.ENTITY && drop.entity != null) {
            Vec3 at = drop.entity.getPosition(partialTicks);
            x = at.x + drop.ox;
            y = at.y + drop.oy;
            z = at.z + drop.oz;
         }

         double dx = x - camera.x;
         double dy = y - camera.y;
         double dz = z - camera.z;
         double distance = Math.sqrt(dx * dx + dy * dy + dz * dz);
         if (distance > DRAW_DISTANCE) {
            continue;
         }

         int light = LightCoordsUtil.getLightCoords(level, BlockPos.containing(x, y, z));
         float r = (float)drop.radius();
         boolean coarse = distance > 14.0;
         switch (drop.state) {
            case FLYING, ENTITY -> {
               double speed = Math.sqrt(drop.vx * drop.vx + drop.vy * drop.vy + drop.vz * drop.vz);
               float stretch = (float)Math.min(2.6, 1.0 + speed * 9.0);
               Vector3f axis = speed > 1.0E-4 ? new Vector3f((float)drop.vx, (float)drop.vy, (float)drop.vz).normalize() : new Vector3f(0.0F, -1.0F, 0.0F);
               if (goo && distance < 32.0) {
                  if (drop.state == State.FLYING) {
                     streams.put(drop, new float[]{(float)dx, (float)dy, (float)dz, r, gooBrightness(level, x, y, z), drop.clear ? 1.0F : 0.0F});
                     break;   // drawn with its shot as one stream below
                  }

                  GooRenderer.brightness = gooBrightness(level, x, y, z);
                  GooRenderer.sphere((float)dx, (float)dy, (float)dz, r, 0.0F, 1.0F, 0.0F, r, 1.0F);
                  break;
               }

               beads.add(new float[]{0, (float)dx, (float)dy, (float)dz, axis.x, axis.y, axis.z, r * stretch, r / (float)Math.sqrt(stretch), 0, 0, 0,
                  Float.intBitsToFloat(light), coarse ? 1 : 0});
            }
            case WALL -> {
               Direction face = drop.face;
               // flattened against the wall, longer downwards
               beads.add(new float[]{1, (float)dx, (float)dy, (float)dz, 0.0F, -1.0F, 0.0F, r * 1.35F, r * 0.95F, face.getStepX(), face.getStepY(),
                  face.getStepZ(), Float.intBitsToFloat(light), coarse ? 1 : 0});
            }
            case HANG -> {
               if (drop.hang != null) {
                  hanging.add(drop.hang);
                  hangingLight.add(new int[]{light});
               }
            }
            default -> {
            }
         }

         Drop link = drop.link;
         if (link != null && drop.state == State.FLYING && distance < 32.0) {
            double lx = link.lx + (link.x - link.lx) * partialTicks - camera.x;
            double ly = link.ly + (link.y - link.ly) * partialTicks - camera.y;
            double lz = link.lz + (link.z - link.lz) * partialTicks - camera.z;
            double length = Math.sqrt((lx - dx) * (lx - dx) + (ly - dy) * (ly - dy) + (lz - dz) * (lz - dz));
            if (length > 1.0E-3) {
               // volume kept: thinner the longer it is, thinnest in its middle
               float rr = (float)Math.min(Math.min(r, link.radius()) * 0.85, Math.sqrt(Math.min(drop.volume, link.volume) * 0.6 / (Math.PI * length)));
               if (goo) {
                  continue;   // the stream is drawn below
               }

               tubes.add(new float[]{(float)dx, (float)dy, (float)dz, (float)lx, (float)ly, (float)lz, Math.max(0.0015F, rr), Float.intBitsToFloat(light)});
            }
         }
      }

      if (!streams.isEmpty()) {
         drawStreams(streams);
      }

      List<FloorPuddle> puddles = new ArrayList<>();
      List<int[]> puddleLight = new ArrayList<>();
      for (FloorPuddle puddle : PUDDLES.values()) {
         if (puddle.mesh.grid != null && Math.abs(puddle.mesh.originX - camera.x) + Math.abs(puddle.floor - camera.y) + Math.abs(puddle.mesh.originZ - camera.z)
            < DRAW_DISTANCE * 1.5) {
            puddles.add(puddle);
            puddleLight.add(new int[]{LightCoordsUtil.getLightCoords(level, BlockPos.containing(puddle.mesh.originX + 0.5, puddle.floor + 0.1,
               puddle.mesh.originZ + 0.5))});
         }
      }

      if (beads.isEmpty() && tubes.isEmpty() && hanging.isEmpty() && puddles.isEmpty()) {
         return;
      }

      collector.submitCustomGeometry(poseStack, PortRenderTypes.fluid(DynamicTrailRenderer.texture()), (pose, buffer) -> {
         try {
            for (float[] b : beads) {
               int light = Float.floatToRawIntBits(b[12]);
               Vector3f c = new Vector3f(b[1], b[2], b[3]);
               if (b[0] == 0) {
                  FluidMesh.drop(pose, buffer, c, new Vector3f(b[4], b[5], b[6]), b[7], b[8], 0.92F, light, b[13] > 0);
               } else {
                  FluidMesh.bead(pose, buffer, c, new Vector3f(b[9], b[10], b[11]), new Vector3f(b[4], b[5], b[6]), b[7], b[8], b[8] * 0.6F, 0.92F, light,
                     b[13] > 0);
               }
            }

            for (float[] t : tubes) {
               float mx = (t[0] + t[3]) * 0.5F;
               float my = (t[1] + t[4]) * 0.5F - 0.01F;   // a little sag
               float mz = (t[2] + t[5]) * 0.5F;
               FluidMesh.tube(pose, buffer, new float[]{t[0], t[1], t[2], mx, my, mz, t[3], t[4], t[5]},
                  new float[]{t[6] * 1.3F, t[6] * 0.7F, t[6] * 1.3F}, new float[]{0.9F, 0.8F, 0.9F}, 3, Float.floatToRawIntBits(t[7]));
            }

            for (int i = 0; i < hanging.size(); i++) {
               hanging.get(i).render(pose, buffer, camera, partialTicks, hangingLight.get(i)[0]);
            }

            for (int i = 0; i < puddles.size(); i++) {
               FloorPuddle puddle = puddles.get(i);
               float fade = puddle.age <= PUDDLE_FRESH ? 1.0F : Math.max(0.0F, 1.0F - (puddle.age - PUDDLE_FRESH) / (float)SOAK_TICKS);
               FluidMesh.surface(pose, buffer, puddle.mesh.grid, puddle.mesh.nx, puddle.mesh.nz, (float)(puddle.mesh.originX - camera.x),
                  (float)(puddle.floor - camera.y), (float)(puddle.mesh.originZ - camera.z), puddleLight.get(i)[0], fade * 0.86F);
            }
         } catch (RuntimeException e) {
            com.goonercraft.Main.LOGGER.warn("[fluid] drops draw: {}", e.toString());
         }
      });
   }

   /// A shot in flight as one round stream of liquid ([GooRenderer]): a smooth curve through its drops (each linked to the
   /// one before it), nearly as thick as they are, a little thinner between them and the longer it is drawn out the
   /// thinner (its volume spread over its length), its spheres close enough to melt into one surface.
   private static void drawStreams(java.util.IdentityHashMap<Drop, float[]> streams) {
      java.util.IdentityHashMap<Drop, Drop> next = new java.util.IdentityHashMap<>();   // a drop -> the one behind it
      for (Drop drop : streams.keySet()) {
         if (drop.link != null && streams.containsKey(drop.link)) {
            next.put(drop.link, drop);
         }
      }

      // each inner drop drawn a little towards its neighbours: the stream a smooth arc, not the zigzag of its drops
      java.util.IdentityHashMap<Drop, float[]> smooth = new java.util.IdentityHashMap<>();
      for (java.util.Map.Entry<Drop, float[]> entry : streams.entrySet()) {
         Drop drop = entry.getKey();
         float[] p = entry.getValue();
         float[] prev = drop.link != null ? streams.get(drop.link) : null;
         Drop behindDrop = next.get(drop);
         float[] nxt = behindDrop != null ? streams.get(behindDrop) : null;
         float[] q = p.clone();
         if (prev != null && nxt != null) {
            for (int k = 0; k < 3; k++) {
               q[k] = p[k] * 0.4F + (prev[k] + nxt[k]) * 0.3F;
            }
         }

         smooth.put(drop, q);
      }

      streams = smooth;
      for (java.util.Map.Entry<Drop, float[]> entry : streams.entrySet()) {
         Drop drop = entry.getKey();
         float[] b = entry.getValue();
         GooRenderer.brightness = b[4];
         boolean linked = drop.link != null && streams.containsKey(drop.link) || next.containsKey(drop);
         float blob = linked ? b[3] * 0.95F : b[3];
         GooRenderer.sphere(b[0], b[1], b[2], blob, 0.0F, 1.0F, 0.0F, blob, 1.0F, b[5]);
         Drop link = drop.link;
         float[] a = link == null ? null : streams.get(link);
         if (a == null) {
            continue;
         }

         float length = (float)Math.sqrt((a[0] - b[0]) * (a[0] - b[0]) + (a[1] - b[1]) * (a[1] - b[1]) + (a[2] - b[2]) * (a[2] - b[2]));
         if (length < 1.0E-4F || length > LINK_MAX) {
            continue;
         }

         // the curve's ends' neighbours (or straight on past the ends)
         float[] before = link.link != null ? streams.get(link.link) : null;
         Drop behind = next.get(drop);
         float[] after = behind != null ? streams.get(behind) : null;
         float[] p0 = before != null ? before : new float[]{2 * a[0] - b[0], 2 * a[1] - b[1], 2 * a[2] - b[2]};
         float[] p3 = after != null ? after : new float[]{2 * b[0] - a[0], 2 * b[1] - a[1], 2 * b[2] - a[2]};
         float thin = (float)Math.max(0.35, Math.min(1.0, Math.sqrt(0.06 / length)));
         float ra = a[3] * 0.8F * thin, rb = b[3] * 0.8F * thin;
         float step = Math.max(0.002F, Math.min(ra, rb) * 0.55F);
         int n = Math.max(2, Math.min(48, (int)Math.ceil(length / step)));
         for (int k = 1; k < n; k++) {
            float t = (float)k / n;
            float t2 = t * t, t3 = t2 * t;
            // Catmull-Rom from a (t 0) to b (t 1)
            float w0 = -0.5F * t3 + t2 - 0.5F * t, w1 = 1.5F * t3 - 2.5F * t2 + 1.0F, w2 = -1.5F * t3 + 2.0F * t2 + 0.5F * t, w3 = 0.5F * t3 - 0.5F * t2;
            float x = p0[0] * w0 + a[0] * w1 + b[0] * w2 + p3[0] * w3;
            float y = p0[1] * w0 + a[1] * w1 + b[1] * w2 + p3[1] * w3;
            float z = p0[2] * w0 + a[2] * w1 + b[2] * w2 + p3[2] * w3;
            float radius = (ra + (rb - ra) * t) * (1.0F - 0.22F * (float)Math.sin(Math.PI * t));
            GooRenderer.sphere(x, y, z, radius, 0.0F, 1.0F, 0.0F, radius, 1.0F, b[5]);
         }
      }
   }

   /// The light where a drop is, as the goo's brightness 0..1.
   private static float gooBrightness(Level level, double x, double y, double z) {
      int raw = level.getMaxLocalRawBrightness(BlockPos.containing(x, y, z));
      return 0.14F + 0.86F * (float)Math.pow(raw / 15.0, 1.25);
   }

   static void clear() {
      for (Drop drop : DROPS) {
         drop.state = State.GONE;
      }

      DROPS.clear();
      PUDDLES.clear();
   }

   public static int count() {
      return DROPS.size();
   }

   static int puddleCount() {
      return PUDDLES.size();
   }

   /// Dev: drops by state.
   static String describe() {
      int[] n = new int[State.values().length];
      for (Drop drop : DROPS) {
         n[drop.state.ordinal()]++;
      }

      int points = 0;
      for (FloorPuddle puddle : PUDDLES.values()) {
         points += puddle.drops.size();
      }

      return String.format(java.util.Locale.ROOT, "drops %d (fly %d wall %d hang %d entity %d) puddles %d (%d points, %d joins)", DROPS.size(), n[0], n[1], n[2],
         n[3], PUDDLES.size(), points, joins);
   }
}
