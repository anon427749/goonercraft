package com.goonercraft.client.fluid;

import com.mojang.blaze3d.platform.NativeImage;
import java.util.Locale;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.Identifier;

/// CLIENT: one girl's wetness in one texture space ([WetLayout]): a value 0..1 per model pixel, written smoothly into
/// a small runtime texture laid over her model ([Wetness#attach]) and drawn by the wet shader
/// ([com.goonercraft.client.renderer.PortRenderTypes#wet], `goonercraft:core/wet`).
///
/// Texture channels: R = wetness (bilinear between model pixels of the same region, so a wet patch fades out softly
/// instead of in steps; 0 where her texture is see-through), G = sweat level (the shader places the beads). The cum on
/// her is not in this UV space but in a grid around her rest pose ([#paintCum]), stored below it in the same texture
/// (red = cum, green = how fresh: 1 glossy, 0 a dry crust). Sampled
/// with linear filtering.
final class WetMap {
   private static int made;
   final WetLayout layout;
   final float[] wet = new float[WetLayout.GRID * WetLayout.GRID];
   /// The cum grid around her rest pose ([#paintCum]): [#GX] x [#GY] x [#GZ] cells of [#CELL] blocks from
   /// ([#MIN_X], [#MIN_Y], [#MIN_Z]), half a model pixel each. The wet shader reads it by each vertex's rest position.
   static final int GX = 64, GY = 96, GZ = 64;
   static final float CELL = 1.0F / 32.0F;
   static final float MIN_X = -1.0F, MIN_Y = -0.25F, MIN_Z = -1.0F;
   /// The texture: her UV space overlay (wet, sweat) in its top left [WetLayout#RES] square, the cum grid below it as
   /// [#GZ] slices of GX x GY texels, eight to a row (red: cum, green: how fresh).
   static final int TEX_W = 512, TEX_H = WetLayout.RES + GZ / 8 * GY;
   /// Cum per grid cell (0..1.5, thick) and its freshness (1 just landed, 0 dried).
   final float[] cum = new float[GX * GY * GZ];
   final float[] fresh = new float[GX * GY * GZ];
   /// Her goo particles as they lie now ([Goo#paintLive]): added to the cum when it goes up, rebuilt every update.
   final float[] live = new float[GX * GY * GZ];
   final float[] liveFresh = new float[GX * GY * GZ];
   int liveMinX, liveMinY, liveMinZ, liveMaxX = -1, liveMaxY = -1, liveMaxZ = -1;
   boolean anyLive;
   /// The coating's look: false smooth and glossy, true pixel matched ([#PIXEL_STYLE]).
   static boolean pixelStyle = Boolean.getBoolean("goonercraft.pixelCum");
   /// The box of cells the cum is in (empty: max below min), (its cum and the wet film painted under her goo).
   int minX = Integer.MAX_VALUE, minY = Integer.MAX_VALUE, minZ = Integer.MAX_VALUE;
   int maxX = Integer.MIN_VALUE, maxY = Integer.MIN_VALUE, maxZ = Integer.MIN_VALUE;

   /// Grows the cum's box to a cell.
   void grow(int x, int y, int z) {
      this.minX = Math.min(this.minX, x);
      this.minY = Math.min(this.minY, y);
      this.minZ = Math.min(this.minZ, z);
      this.maxX = Math.max(this.maxX, x);
      this.maxY = Math.max(this.maxY, y);
      this.maxZ = Math.max(this.maxZ, z);
   }
   /// Bumped by every change of [#cum] (the look hash).
   int cumVersion;
   private int cumShown = -1;
   private long uploadedAt;
   static final long CUM_UPLOAD_MS = 100;
   boolean anyCum;
   private NativeImage image;
   private DynamicTexture texture;
   private Identifier id;
   /// Hash of what was last uploaded (wetness in 1/32 steps, the beads); an unchanged look is not uploaded again.
   private long shown = Long.MIN_VALUE;
   /// Whether anything shows (the overlay is drawn at all).
   boolean visible;
   /// Dev: texture uploads so far.
   static int uploads;

   WetMap(WetLayout layout) {
      this.layout = layout;
   }

   /// `wet += weights * amount` per model pixel (capped at 1).
   void add(float[] weights, float amount) {
      for (int b = 0; b < this.wet.length; b++) {
         if (weights[b] > 0.0F) {
            this.wet[b] = Math.min(1.0F, this.wet[b] + weights[b] * amount);
         }
      }
   }

   /// Drying: `wet = wet * factor - minus`.
   void dry(float factor, float minus) {
      for (int b = 0; b < this.wet.length; b++) {
         if (this.wet[b] > 0.0F) {
            this.wet[b] = Math.max(0.0F, this.wet[b] * factor - minus);
         }
      }
   }

   /// Paints cum at rest position (`x`, `y`, `z`) blocks ([WetLayout#rest]): a soft round blob of `radius` blocks,
   /// `amount` at its middle, into the grid around her. One grid for her whole model: every face that lies there shows
   /// it, whichever cube it belongs to.
   void paintCum(float x, float y, float z, float radius, float amount) {
      if (!Float.isFinite(x + y + z + radius + amount) || radius <= 0.0F) {
         return;
      }

      float cx = (x - MIN_X) / CELL, cy = (y - MIN_Y) / CELL, cz = (z - MIN_Z) / CELL;
      float r = radius / CELL;
      int x0 = Math.max(0, (int)Math.floor(cx - r)), x1 = Math.min(GX - 1, (int)Math.ceil(cx + r));
      int y0 = Math.max(0, (int)Math.floor(cy - r)), y1 = Math.min(GY - 1, (int)Math.ceil(cy + r));
      int z0 = Math.max(0, (int)Math.floor(cz - r)), z1 = Math.min(GZ - 1, (int)Math.ceil(cz + r));
      boolean changed = false;
      for (int gz = z0; gz <= z1; gz++) {
         for (int gy = y0; gy <= y1; gy++) {
            for (int gx = x0; gx <= x1; gx++) {
               float dx = gx + 0.5F - cx, dy = gy + 0.5F - cy, dz = gz + 0.5F - cz;
               float d = (dx * dx + dy * dy + dz * dz) / (r * r);
               if (d >= 1.0F) {
                  continue;
               }

               float add = amount * (1.0F - d) * (1.0F - d);
               int i = cell(gx, gy, gz);
               float before = this.cum[i];
               this.cum[i] = Math.min(1.5F, before + add);
               // fresh cum over old: as fresh as their mix
               this.fresh[i] = (this.fresh[i] * before + add) / Math.max(1.0E-4F, before + add);
               changed = true;
            }
         }
      }

      if (changed) {
         this.grow(x0, y0, z0);
         this.grow(x1, y1, z1);
         this.cumVersion++;
         this.anyCum = true;
      }
   }

   /// The grid cell at a rest position, -1 outside the grid.
   int cellAt(float x, float y, float z) {
      int gx = (int)Math.floor((x - MIN_X) / CELL), gy = (int)Math.floor((y - MIN_Y) / CELL), gz = (int)Math.floor((z - MIN_Z) / CELL);
      return gx < 0 || gy < 0 || gz < 0 || gx >= GX || gy >= GY || gz >= GZ ? -1 : cell(gx, gy, gz);
   }

   static int cell(int gx, int gy, int gz) {
      return (gz * GY + gy) * GX + gx;
   }

   /// Drying of the cum (every [Wetness#CUM_DRY_TICKS]): fresh cum turns into a crust in about a minute, the crust
   /// fades over a few minutes.
   void dryCum() {
      if (!this.anyCum) {
         return;
      }

      boolean any = false;
      for (int i = 0; i < this.cum.length; i++) {
         if (this.cum[i] > 0.0F) {
            this.fresh[i] = Math.max(0.0F, this.fresh[i] - 0.025F);
            this.cum[i] = this.fresh[i] > 0.0F ? this.cum[i] * 0.997F : this.cum[i] * 0.985F - 0.002F;
            if (this.cum[i] <= 0.01F) {
               this.cum[i] = 0.0F;
               this.fresh[i] = 0.0F;
            } else {
               any = true;
            }
         }
      }

      this.anyCum = any;
      if (!any) {
         this.minX = this.minY = this.minZ = Integer.MAX_VALUE;
         this.maxX = this.maxY = this.maxZ = Integer.MIN_VALUE;
      }

      this.cumVersion++;
   }

   /// Redraws the texture when its look changed (called every few ticks); `mask` = her texture's opaque texels at
   /// overlay resolution (0 see-through, 1 opaque, 2 opaque skin; null: no mask).
   void update(float sweat, byte[] mask) {
      int grid = WetLayout.GRID;
      float[] shownWet = new float[grid * grid];
      long hash = 1469598103934665603L ^ Float.floatToIntBits(Math.round(sweat * 32.0F) / 32.0F);
      boolean any = this.anyCum || this.anyLive;
      for (int b = 0; b < shownWet.length; b++) {
         if (this.layout.blockRegion[b] == WetLayout.NONE) {
            continue;
         }

         float w = this.wet[b];
         shownWet[b] = w < 0.04F ? 0.0F : w;
         any |= this.layout.sweat != null && this.layout.sweat[b] * sweat > 0.04F;
         any |= shownWet[b] > 0.0F;
         hash = (hash ^ (int)(shownWet[b] * 32.0F)) * 1099511628211L;
      }

      this.visible = any;
      // the cum changes nearly every tick while drops run: those changes go up at most every CUM_UPLOAD_MS
      boolean cumChanged = this.cumVersion != this.cumShown;
      long now = System.nanoTime();
      boolean cumDue = cumChanged && (hash != this.shown || now - this.uploadedAt > CUM_UPLOAD_MS * 1_000_000L);
      if (!any || hash == this.shown && !cumDue) {
         return;
      }

      this.shown = hash;
      this.cumShown = this.cumVersion;
      this.uploadedAt = now;
      if (this.image == null) {
         this.image = new NativeImage(TEX_W, TEX_H, true);
         String name = String.format(Locale.ROOT, "wet%d", made++);
         this.id = Identifier.fromNamespaceAndPath("goonercraft", "dynamic/" + name);
         this.texture = new DynamicTexture(() -> name, this.image);
         Minecraft.getInstance().getTextureManager().register(this.id, this.texture);
      }

      int res = WetLayout.RES;
      int sub = WetLayout.SUB;
      for (int y = 0; y < res; y++) {
         for (int x = 0; x < res; x++) {
            int i = y * res + x;
            byte region = this.layout.region[i];
            if (region == WetLayout.NONE || mask != null && mask[i] == 0) {
               this.image.setPixel(x, y, 0xFF000000);   // no wetness, no sweat, no cum (fresh: no dry edge around a spot)
               continue;
            }

            // texel center in model pixels, bilinear over the 4 nearest model pixels of the same region
            float gx = (x + 0.5F) / sub - 0.5F;
            float gy = (y + 0.5F) / sub - 0.5F;
            int bx = (int)Math.floor(gx);
            int by = (int)Math.floor(gy);
            float fx = gx - bx;
            float fy = gy - by;
            int own = Math.min(grid - 1, y / sub) * grid + Math.min(grid - 1, x / sub);
            float sum = 0.0F;
            float weight = 0.0F;
            for (int k = 0; k < 4; k++) {
               int cx = bx + (k & 1);
               int cy = by + (k >> 1);
               if (cx < 0 || cy < 0 || cx >= grid || cy >= grid) {
                  continue;
               }

               int b = cy * grid + cx;
               if (this.layout.blockRegion[b] != region && b != own) {
                  continue;
               }

               float wk = ((k & 1) == 1 ? fx : 1.0F - fx) * ((k >> 1) == 1 ? fy : 1.0F - fy);
               sum += shownWet[b] * wk;
               weight += wk;
            }

            float w = weight > 0.0F ? sum / weight : shownWet[own];
            boolean skin = mask == null || mask[i] == 2;
            if (!skin && (region == WetLayout.HEAD || region == WetLayout.MOUTH)) {
               w = 0.0F;   // the head cube carries her hair: only the skin of her face gets wet
            }

            float sweatHere = skin && this.layout.sweat != null ? this.layout.sweat[own] * sweat : 0.0F;
            if (sweatHere > 0.0F) {
               w += sweatHere * 0.35F;   // a sweaty sheen on skin only
            }

            int r = Math.round(Math.min(1.0F, w) * 255.0F);
            int g = Math.round(Math.min(1.0F, sweatHere) * 255.0F);
            this.image.setPixel(x, y, 0xFF000000 | r << 16 | g << 8);
         }
      }

      // the cum grid: slice z at (z % 8, z / 8), red = cum, green = freshness
      for (int gz = 0; gz < GZ; gz++) {
         int ox = (gz % 8) * GX, oy = WetLayout.RES + (gz / 8) * GY;
         for (int gy = 0; gy < GY; gy++) {
            for (int gx = 0; gx < GX; gx++) {
               int i = cell(gx, gy, gz);
               float c = this.cum[i] + this.live[i];
               int cr = Math.round(Math.min(1.0F, c / 1.5F) * 255.0F);
               float f = c > 0.0F ? (this.fresh[i] * this.cum[i] + this.liveFresh[i] * this.live[i]) / c : 1.0F;
               int cg = Math.round(Math.min(1.0F, f) * 255.0F);
               this.image.setPixel(ox + gx, oy + gy, 0xFF000000 | cr << 16 | cg << 8);
            }
         }
      }

      // a flag texel in the unused corner: which look the coating has (wet.fsh)
      this.image.setPixel(TEX_W - 1, 0, pixelStyle ? 0xFFFFFFFF : 0xFF000000);
      this.texture.upload();
      uploads++;
   }

   /// The overlay texture, null while nothing shows.
   Identifier id() {
      return this.visible ? this.id : null;
   }

   void close() {
      if (this.id != null) {
         Minecraft.getInstance().getTextureManager().release(this.id);
         this.id = null;
         this.image = null;
         this.texture = null;
      }
   }
}
