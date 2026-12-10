package com.goonercraft.client.fluid;

import com.goonercraft.client.renderer.PortRenderTypes;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.Identifier;
import net.minecraft.util.LightCoordsUtil;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/// CLIENT: cum stains on blocks that outlast the drops (the idea of RedFX Blood Particle, MIT / CC0: a 16 x 16 canvas
/// per block face). Not baked into chunk geometry: a client side decal list, one quad per stained face drawn with
/// `goonercraft:core/stain` ([PortRenderTypes#stain]), all canvases in one 512 x 512 atlas texture (R = how much lies
/// there, G = how fresh), uploaded only when something changed (at most every [#UPLOAD_TICKS]). Drops paint into it
/// where they land ([FluidDrops]) and as they run down a wall; fresh stains are white and glossy, they dry into a
/// faint crust in about a minute and fade over [#LIFETIME_TICKS]. A stain goes when its block is broken or covered.
/// Budget: [#PER_CHUNK] per chunk, [#SLOTS] in all (the oldest go first). Nothing saved, nothing sent.
public final class BlockStains {
   static final int CANVAS = 16;
   static final int ATLAS = 512;
   static final int ROW = ATLAS / CANVAS;
   static final int SLOTS = ROW * ROW;
   static final int PER_CHUNK = 48;
   static final int UPLOAD_TICKS = 3;
   static final int DRY_TICKS = 20;
   /// About 8 minutes, then it is gone.
   static final int LIFETIME_TICKS = 20 * 60 * 8;
   static final double DRAW_DISTANCE = 48.0;

   private static final Map<Long, Stain> STAINS = new LinkedHashMap<>();
   private static final Map<Long, Integer> PER_CHUNK_COUNT = new HashMap<>();
   private static final ArrayDeque<Integer> FREE = new ArrayDeque<>();
   private static NativeImage image;
   private static DynamicTexture texture;
   private static Identifier id;
   private static boolean dirty;
   private static int ticks;
   /// Dev: atlas uploads so far.
   static int uploads;

   private BlockStains() {
   }

   static final class Stain {
      final long pos;
      final Direction face;
      /// Where the face's plane lies in its block (0..1 along the face's axis: 1 for a full block's top, 0.5 for a
      /// slab's).
      final float plane;
      final int slot;
      final float[] amount = new float[CANVAS * CANVAS];
      final float[] fresh = new float[CANVAS * CANVAS];
      int age;
      boolean changed = true;

      Stain(long pos, Direction face, float plane, int slot) {
         this.pos = pos;
         this.face = face;
         this.plane = plane;
         this.slot = slot;
      }
   }

   private static long key(long pos, Direction face) {
      return pos * 6L + face.ordinal();
   }

   private static long chunk(long pos) {
      BlockPos p = BlockPos.of(pos);
      return (long)(p.getX() >> 4) << 32 | (p.getZ() >> 4) & 0xFFFFFFFFL;
   }

   /// Paints a soft round spot at `at` (a point on the face `face` of a block, e.g. a hit location) with `radius`
   /// (blocks) and `amount` (0..1 at its middle, more stacks up).
   public static void paint(Level level, Vec3 at, Direction face, double radius, double amount) {
      if (level == null || at == null || face == null || !Double.isFinite(at.x + at.y + at.z + radius + amount) || amount <= 0.0) {
         return;
      }

      BlockPos pos = BlockPos.containing(at.x - face.getStepX() * 0.01, at.y - face.getStepY() * 0.01, at.z - face.getStepZ() * 0.01);
      BlockState state = level.getBlockState(pos);
      if (state.isAir() || !state.getFluidState().isEmpty()) {
         return;
      }

      double lx = at.x - pos.getX();
      double ly = at.y - pos.getY();
      double lz = at.z - pos.getZ();
      double u;
      double v;
      float plane;
      switch (face.getAxis()) {
         case Y -> {
            u = lx;
            v = lz;
            plane = (float)ly;
         }
         case Z -> {
            u = lx;
            v = 1.0 - ly;
            plane = (float)lz;
         }
         default -> {
            u = lz;
            v = 1.0 - ly;
            plane = (float)lx;
         }
      }

      Stain stain = stain(pos.asLong(), face, Math.max(0.0F, Math.min(1.0F, plane)));
      if (stain == null) {
         return;
      }

      float cx = (float)(u * CANVAS);
      float cy = (float)(v * CANVAS);
      float r = (float)Math.max(0.7, radius * CANVAS);
      int x0 = Math.max(0, (int)Math.floor(cx - r));
      int x1 = Math.min(CANVAS - 1, (int)Math.ceil(cx + r));
      int y0 = Math.max(0, (int)Math.floor(cy - r));
      int y1 = Math.min(CANVAS - 1, (int)Math.ceil(cy + r));
      for (int y = y0; y <= y1; y++) {
         for (int x = x0; x <= x1; x++) {
            float dx = x + 0.5F - cx;
            float dy = y + 0.5F - cy;
            float d = (dx * dx + dy * dy) / (r * r);
            if (d >= 1.0F) {
               continue;
            }

            float add = (float)amount * (1.0F - d) * (1.0F - d);
            int i = y * CANVAS + x;
            float before = stain.amount[i];
            stain.amount[i] = Math.min(1.0F, before + add);
            stain.fresh[i] = (stain.fresh[i] * before + add) / Math.max(1.0E-4F, before + add);
         }
      }

      stain.age = 0;
      stain.changed = true;
      dirty = true;
   }

   /// The stain of this face, made when there is none (the oldest of its chunk or of all go to make room).
   private static Stain stain(long pos, Direction face, float plane) {
      long key = key(pos, face);
      Stain stain = STAINS.get(key);
      if (stain != null) {
         return stain;
      }

      if (image == null && !makeAtlas()) {
         return null;
      }

      long chunk = chunk(pos);
      if (PER_CHUNK_COUNT.getOrDefault(chunk, 0) >= PER_CHUNK) {
         removeOldest(chunk);
      }

      if (FREE.isEmpty()) {
         removeOldest(null);
      }

      if (FREE.isEmpty()) {
         return null;
      }

      stain = new Stain(pos, face, plane, FREE.pop());
      STAINS.put(key, stain);
      PER_CHUNK_COUNT.merge(chunk, 1, Integer::sum);
      return stain;
   }

   private static boolean makeAtlas() {
      try {
         image = new NativeImage(ATLAS, ATLAS, true);
         image.fillRect(0, 0, ATLAS, ATLAS, 0);
         texture = new DynamicTexture(() -> "goonercraft stains", image);
         id = Identifier.fromNamespaceAndPath("goonercraft", "dynamic/stains");
         Minecraft.getInstance().getTextureManager().register(id, texture);
         FREE.clear();
         for (int i = 0; i < SLOTS; i++) {
            FREE.add(i);
         }

         return true;
      } catch (RuntimeException e) {
         com.goonercraft.Main.LOGGER.warn("[stains] atlas: {}", e.toString());
         image = null;
         return false;
      }
   }

   /// Removes the oldest stain (of `chunk`, or of all when null): the map keeps them in order of making.
   private static void removeOldest(Long chunk) {
      Stain oldest = null;
      for (Stain stain : STAINS.values()) {
         if (chunk == null || chunk(stain.pos) == chunk) {
            if (oldest == null || stain.age > oldest.age) {
               oldest = stain;
            }
         }
      }

      if (oldest != null) {
         remove(oldest);
      }
   }

   private static void remove(Stain stain) {
      STAINS.remove(key(stain.pos, stain.face));
      PER_CHUNK_COUNT.computeIfPresent(chunk(stain.pos), (k, n) -> n > 1 ? n - 1 : null);
      FREE.push(stain.slot);
      java.util.Arrays.fill(stain.amount, 0.0F);
      write(stain);
      dirty = true;
   }

   /// Every client tick: drying, fading, gone blocks, the upload.
   static void tick(Level level) {
      ticks++;
      if (STAINS.isEmpty()) {
         return;
      }

      if (ticks % DRY_TICKS == 0) {
         List<Stain> gone = new ArrayList<>();
         for (Stain stain : STAINS.values()) {
            stain.age += DRY_TICKS;
            boolean any = false;
            for (int i = 0; i < stain.amount.length; i++) {
               if (stain.amount[i] <= 0.0F) {
                  continue;
               }

               stain.fresh[i] = Math.max(0.0F, stain.fresh[i] - 0.022F);
               if (stain.fresh[i] <= 0.0F) {
                  stain.amount[i] = stain.amount[i] * 0.995F - (stain.age > LIFETIME_TICKS ? 0.03F : 0.0004F);
               }

               if (stain.amount[i] < 0.02F) {
                  stain.amount[i] = 0.0F;
               } else {
                  any = true;
               }
            }

            stain.changed = true;
            if (!any) {
               gone.add(stain);
            }
         }

         gone.forEach(BlockStains::remove);
         dirty = true;
      }

      if (ticks % 10 == 0 && level != null) {   // broken or covered blocks (every half second)
         List<Stain> gone = new ArrayList<>();
         for (Stain stain : STAINS.values()) {
            BlockPos pos = BlockPos.of(stain.pos);
            if (!level.isLoaded(pos)) {
               continue;
            }

            BlockState state = level.getBlockState(pos);
            BlockPos front = pos.relative(stain.face);
            boolean edge = stain.face.getAxisDirection() == Direction.AxisDirection.POSITIVE ? stain.plane > 0.98F : stain.plane < 0.02F;
            if (state.isAir() || edge && level.getBlockState(front).isCollisionShapeFullBlock(level, front)) {
               gone.add(stain);
            }
         }

         gone.forEach(BlockStains::remove);
      }

      if (dirty && ticks % UPLOAD_TICKS == 0 && texture != null) {
         for (Stain stain : STAINS.values()) {
            if (stain.changed) {
               write(stain);
               stain.changed = false;
            }
         }

         texture.upload();
         uploads++;
         dirty = false;
      }
   }

   private static void write(Stain stain) {
      if (image == null) {
         return;
      }

      int ox = stain.slot % ROW * CANVAS;
      int oy = stain.slot / ROW * CANVAS;
      for (int y = 0; y < CANVAS; y++) {
         for (int x = 0; x < CANVAS; x++) {
            int i = y * CANVAS + x;
            int r = Math.round(Math.min(1.0F, stain.amount[i]) * 255.0F);
            int g = Math.round(Math.min(1.0F, stain.fresh[i]) * 255.0F);
            image.setPixel(ox + x, oy + y, 0xFF000000 | r << 16 | g << 8);
         }
      }
   }

   /// Draws the stains near the camera (`poseStack` at the camera, as in `SubmitCustomGeometryEvent`).
   static void render(PoseStack poseStack, SubmitNodeCollector collector, Vec3 camera, Level level) {
      if (STAINS.isEmpty() || id == null || level == null || !PortRenderTypes.fluidShaders()) {   // the atlas isn't a colour texture
         return;
      }

      List<float[]> quads = new ArrayList<>();
      for (Stain stain : STAINS.values()) {
         BlockPos pos = BlockPos.of(stain.pos);
         double dx = pos.getX() + 0.5 - camera.x;
         double dy = pos.getY() + 0.5 - camera.y;
         double dz = pos.getZ() + 0.5 - camera.z;
         double distance = Math.sqrt(dx * dx + dy * dy + dz * dz);
         if (distance > DRAW_DISTANCE) {
            continue;
         }

         float fade = (float)Math.min(1.0, (DRAW_DISTANCE - distance) / 12.0);
         int light = LightCoordsUtil.getLightCoords(level, pos.relative(stain.face));
         quads.add(quad(stain, pos, camera, fade, light));
      }

      if (quads.isEmpty()) {
         return;
      }

      collector.submitCustomGeometry(poseStack, PortRenderTypes.stain(id), (pose, buffer) -> {
         try {
            for (float[] q : quads) {
               emit(pose, buffer, q);
            }
         } catch (RuntimeException e) {
            com.goonercraft.Main.LOGGER.warn("[stains] draw: {}", e.toString());
         }
      });
   }

   /// One stain's quad: 4 corners of x y z u v (camera relative), its normal, fade, light (as floats).
   private static float[] quad(Stain stain, BlockPos pos, Vec3 camera, float fade, int light) {
      float[] q = new float[4 * 5 + 6];
      Direction face = stain.face;
      float lift = 0.0015F;
      float off = stain.plane + lift * (face.getAxisDirection() == Direction.AxisDirection.POSITIVE ? 1.0F : -1.0F);
      int sx = stain.slot % ROW * CANVAS;
      int sy = stain.slot / ROW * CANVAS;
      float[][] canvas = {{0.0F, 0.0F}, {1.0F, 0.0F}, {1.0F, 1.0F}, {0.0F, 1.0F}};
      for (int c = 0; c < 4; c++) {
         float u = canvas[c][0];
         float v = canvas[c][1];
         float x;
         float y;
         float z;
         switch (face.getAxis()) {
            case Y -> {
               x = u;
               y = off;
               z = v;
            }
            case Z -> {
               x = u;
               y = 1.0F - v;
               z = off;
            }
            default -> {
               x = off;
               y = 1.0F - v;
               z = u;
            }
         }

         q[c * 5] = (float)(pos.getX() + x - camera.x);
         q[c * 5 + 1] = (float)(pos.getY() + y - camera.y);
         q[c * 5 + 2] = (float)(pos.getZ() + z - camera.z);
         // half a texel in from the slot's edge: no bleeding from the next slot with linear filtering
         q[c * 5 + 3] = (sx + 0.5F + u * (CANVAS - 1.0F)) / ATLAS;
         q[c * 5 + 4] = (sy + 0.5F + v * (CANVAS - 1.0F)) / ATLAS;
      }

      q[20] = face.getStepX();
      q[21] = face.getStepY();
      q[22] = face.getStepZ();
      q[23] = fade;
      q[24] = Float.intBitsToFloat(light);
      return q;
   }

   private static void emit(PoseStack.Pose pose, VertexConsumer buffer, float[] q) {
      int light = Float.floatToRawIntBits(q[24]);
      for (int c = 0; c < 4; c++) {
         buffer.addVertex(pose, q[c * 5], q[c * 5 + 1], q[c * 5 + 2])
            .setColor(1.0F, 1.0F, 1.0F, q[23])
            .setUv(q[c * 5 + 3], q[c * 5 + 4])
            .setOverlay(OverlayTexture.NO_OVERLAY)
            .setLight(light)
            .setNormal(pose, q[20], q[21], q[22]);
      }
   }

   /// Forgets every stain (a new world).
   static void clear() {
      for (Iterator<Stain> it = new ArrayList<>(STAINS.values()).iterator(); it.hasNext(); ) {
         remove(it.next());
      }

      STAINS.clear();
      PER_CHUNK_COUNT.clear();
   }

   static int count() {
      return STAINS.size();
   }
}
