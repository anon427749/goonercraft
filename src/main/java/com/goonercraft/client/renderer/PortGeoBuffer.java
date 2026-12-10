package com.goonercraft.client.renderer;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import java.util.function.Function;
import javax.annotation.Nullable;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.OrderedSubmitNodeCollector;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import org.joml.Vector3f;

/// Stand-in for the 1.12 `Tessellator`/`BufferBuilder` + GL texture state the GeckoLib 3 renderers drew with.
///
/// Vertices are recorded exactly like before (`buffer.pos(x, y, z).tex(u, v).color(r, g, b, a).normal(x, y, z).endVertex()`,
/// positions already transformed by `GirlRenderer.MATRIX_STACK`), and `draw()` submits them as one custom geometry
/// node with the current [#poseStack] (the old GL matrix) and the bound texture (`bindTexture`).
///   - `begin(7)` quads (entity render type of the bound texture, see `GirlRenderer.portRenderType`),
///     `begin(1)` lines (`RenderTypes.lines()`, width from [#lineWidth]).
///   - Old GL matrix calls go to [#poseStack] (`GlStateManager.rotate(a, 1, 0, 0)` → `poseStack().rotateDegrees(Axis.XP, a)`).
///   - Old `itemRenderer.renderItem(entity, stack, TransformType.X)` → [#renderItem].
public class PortGeoBuffer {
   public static final int QUADS = 7;
   public static final int LINES = 1;
   private final PoseStack poseStack;
   private OrderedSubmitNodeCollector collector;
   private int packedLight;
   private final int packedOverlay;
   private Function<Identifier, RenderType> quadType;
   @Nullable
   private Identifier texture;
   private int mode = -1;
   private float lineWidth = 1.0F;
   private float[] data = new float[12 * 64];
   private int count = 0;
   private float px;
   private float py;
   private float pz;
   private float pu;
   private float pv;
   private float pr = 1.0F;
   private float pg = 1.0F;
   private float pb = 1.0F;
   private float pa = 1.0F;
   private float nx;
   private float ny = 1.0F;
   private float nz;

   public PortGeoBuffer(PoseStack poseStack, OrderedSubmitNodeCollector collector, int packedLight, int packedOverlay, Function<Identifier, RenderType> quadType) {
      this.poseStack = poseStack;
      this.collector = collector;
      this.packedLight = packedLight;
      this.packedOverlay = packedOverlay;
      this.quadType = quadType;
   }

   /// The old GL model-view matrix.
   public PoseStack poseStack() {
      return this.poseStack;
   }

   public OrderedSubmitNodeCollector collector() {
      return this.collector;
   }

   public int packedLight() {
      return this.packedLight;
   }

   /// The light of the next `draw()`s (e.g. full bright for something that glows).
   public void light(int packedLight) {
      this.packedLight = packedLight;
   }

   public int packedOverlay() {
      return this.packedOverlay;
   }

   /// Old `bindTexture(location)`; applies to the next `draw()`.
   public void bindTexture(Identifier location) {
      this.texture = location;
   }

   @Nullable
   public Identifier boundTexture() {
      return this.texture;
   }

   /// The render type of the next `draw()`s' quads, by texture (e.g. an enchanted armor piece's glint).
   public Function<Identifier, RenderType> quadType() {
      return this.quadType;
   }

   public void quadType(Function<Identifier, RenderType> quadType) {
      this.quadType = quadType;
   }

   /// Old `GlStateManager.glLineWidth(width)`.
   public void lineWidth(float width) {
      this.lineWidth = width;
   }

   /// Old `buffer.begin(mode, format)` (format ignored; 7 = quads, 1 = lines). Pending vertices are discarded.
   public void begin(int mode) {
      this.mode = mode;
      this.count = 0;
      this.styles.clear();
      this.styleFrom = 0;
   }

   /// Earlier stretches of the recorded quads drawn with another texture or render type: {first vertex, texture, type}.
   private final java.util.List<Object[]> styles = new java.util.ArrayList<>();
   private int styleFrom;

   /// Draws the quads recorded from now on with this texture and render type, without ending the recording: an armor
   /// piece with the glint or its netherite texture stays part of the body part around it (its round shading,
   /// [#roundNormals], counts vertices across these switches).
   public void style(@Nullable Identifier texture, Function<Identifier, RenderType> quadType) {
      if (this.count > this.styleFrom) {
         this.styles.add(new Object[]{this.styleFrom, this.texture, this.quadType});
      }

      this.styleFrom = this.count;
      this.texture = texture;
      this.quadType = quadType;
   }

   public void begin(int mode, Object ignoredFormat) {
      this.begin(mode);
   }

   public boolean isDrawing() {
      return this.mode != -1;
   }

   public PortGeoBuffer pos(double x, double y, double z) {
      this.px = (float)x;
      this.py = (float)y;
      this.pz = (float)z;
      return this;
   }

   public PortGeoBuffer tex(double u, double v) {
      this.pu = (float)u;
      this.pv = (float)v;
      return this;
   }

   public PortGeoBuffer color(float r, float g, float b, float a) {
      this.pr = r;
      this.pg = g;
      this.pb = b;
      this.pa = a;
      return this;
   }

   public PortGeoBuffer color(int r, int g, int b, int a) {
      return this.color(r / 255.0F, g / 255.0F, b / 255.0F, a / 255.0F);
   }

   public PortGeoBuffer normal(float x, float y, float z) {
      this.nx = x;
      this.ny = y;
      this.nz = z;
      return this;
   }

   /// The next vertex's place in the girl's rest pose, as 0..1 in her cum grid ([com.goonercraft.client.fluid.Wetness#restCoords]):
   /// the wet pass hands it to its shader as the vertex colour, which reads the cum there. NaN: none.
   public PortGeoBuffer rest(float x, float y, float z) {
      this.prx = x;
      this.pry = y;
      this.prz = z;
      return this;
   }

   /// The next vertex's place in its girl's marker paint atlas ([com.goonercraft.client.paint.PaintMap], 0..1): the
   /// paint pass draws with it instead of her texture coordinates (her texture reuses patches on many cubes; the atlas
   /// gives every face its own). NaN: none.
   public PortGeoBuffer paintUv(float u, float v) {
      this.ppu = u;
      this.ppv = v;
      return this;
   }

   private float ppu = Float.NaN;
   private float ppv = Float.NaN;
   private float[] puvs = new float[2 * 64];
   private float prx = Float.NaN;
   private float pry = Float.NaN;
   private float prz = Float.NaN;
   /// Per recorded vertex: its [#rest] coordinates (3 floats).
   private float[] rests = new float[3 * 64];

   public void endVertex() {
      if (this.rests.length < this.count * 3 + 3) {
         this.rests = java.util.Arrays.copyOf(this.rests, Math.max(192, this.rests.length * 2));
      }

      this.rests[this.count * 3] = this.prx;
      this.rests[this.count * 3 + 1] = this.pry;
      this.rests[this.count * 3 + 2] = this.prz;
      this.prx = this.pry = this.prz = Float.NaN;
      if (this.puvs.length < this.count * 2 + 2) {
         this.puvs = java.util.Arrays.copyOf(this.puvs, Math.max(128, this.puvs.length * 2));
      }

      this.puvs[this.count * 2] = this.ppu;
      this.puvs[this.count * 2 + 1] = this.ppv;
      this.ppu = this.ppv = Float.NaN;
      if (this.count * 12 + 12 > this.data.length) {
         float[] grown = new float[this.data.length * 2];
         System.arraycopy(this.data, 0, grown, 0, this.data.length);
         this.data = grown;
      }

      int i = this.count * 12;
      this.data[i] = this.px;
      this.data[i + 1] = this.py;
      this.data[i + 2] = this.pz;
      this.data[i + 3] = this.pu;
      this.data[i + 4] = this.pv;
      this.data[i + 5] = this.pr;
      this.data[i + 6] = this.pg;
      this.data[i + 7] = this.pb;
      this.data[i + 8] = this.pa;
      this.data[i + 9] = this.nx;
      this.data[i + 10] = this.ny;
      this.data[i + 11] = this.nz;
      if (this.flags.length < this.count + 1) {
         this.flags = java.util.Arrays.copyOf(this.flags, Math.max(64, this.flags.length * 2));
      }

      this.flags[this.count] = this.flag;
      this.count++;
   }

   /// Per recorded vertex: whether it was recorded while [#flag] was on.
   private boolean[] flags = new boolean[64];
   private boolean flag;

   /// Marks the vertices recorded from now on (the stand-in's dick: its wet sheen, [#overlayFlagged]).
   public void flag(boolean on) {
      this.flag = on;
   }

   /// [#draw] in this render type, after everything else of the frame's entities so far (a later submit order): the
   /// condom's latex over the dick ([PortRenderTypes#latex]).
   public void drawOnTop(RenderType type) {
      OrderedSubmitNodeCollector before = this.collector;
      Function<Identifier, RenderType> typeBefore = this.quadType;
      this.collector = before instanceof SubmitNodeCollector full ? full.order(BLEND_ORDER + 1) : before;
      this.quadType = texture -> type;
      try {
         this.draw();
      } finally {
         this.collector = before;
         this.quadType = typeBefore;
      }
   }

   /// [#draw] one submit order later, like vanilla's own layers (`order(1)`): over quads just drawn in the same place
   /// (a horse's markings over its coat), which an equal-depth draw in the same order could lose to.
   public void drawOver() {
      OrderedSubmitNodeCollector before = this.collector;
      this.collector = before instanceof SubmitNodeCollector full ? full.order(1) : before;
      try {
         this.draw();
      } finally {
         this.collector = before;
      }
   }

   /// Old `Tessellator.getInstance().draw()`: submits the recorded vertices and stops recording until `begin`.
   public void draw() {
      int mode = this.mode;
      this.mode = -1;
      if (this.count == 0 || mode == -1) {
         this.count = 0;
         return;
      }

      final float[] vertices = java.util.Arrays.copyOf(this.data, this.count * 12);
      final boolean[] marked = this.overlays.isEmpty() ? null : java.util.Arrays.copyOf(this.flags, this.count);
      final float[] restAll = this.overlays.isEmpty() ? null : java.util.Arrays.copyOf(this.rests, this.count * 3);
      final float[] puvAll = this.overlays.isEmpty() ? null : java.util.Arrays.copyOf(this.puvs, this.count * 2);
      final int vertexCount = this.count;
      this.count = 0;
      if (mode == QUADS && !this.styles.isEmpty()) {   // stretches in other textures / render types (#style)
         java.util.List<Object[]> slices = new java.util.ArrayList<>(this.styles);
         slices.add(new Object[]{this.styleFrom, this.texture, this.quadType});
         this.styles.clear();
         this.styleFrom = 0;
         Identifier textureAfter = this.texture;
         Function<Identifier, RenderType> typeAfter = this.quadType;
         for (int s = 0; s < slices.size(); s++) {
            int start = (int)slices.get(s)[0];
            int end = s + 1 < slices.size() ? (int)slices.get(s + 1)[0] : vertexCount;
            this.texture = (Identifier)slices.get(s)[1];
            @SuppressWarnings("unchecked")
            Function<Identifier, RenderType> type = (Function<Identifier, RenderType>)slices.get(s)[2];
            this.quadType = type;
            this.submitQuads(java.util.Arrays.copyOfRange(vertices, start * 12, end * 12), end - start,
               marked == null ? null : java.util.Arrays.copyOfRange(marked, start, end),
               restAll == null ? null : java.util.Arrays.copyOfRange(restAll, start * 3, end * 3),
               puvAll == null ? null : java.util.Arrays.copyOfRange(puvAll, start * 2, end * 2));
         }

         this.texture = textureAfter;
         this.quadType = typeAfter;
         return;
      }

      this.styleFrom = 0;
      if (mode == LINES) {
         final float width = this.lineWidth;
         this.collector.submitCustomGeometry(this.poseStack, RenderTypes.lines(), (pose, consumer) -> {
            for (int v = 0; v + 1 < vertexCount; v += 2) {
               int a = v * 12;
               int b = a + 12;
               Vector3f dir = new Vector3f(vertices[b] - vertices[a], vertices[b + 1] - vertices[a + 1], vertices[b + 2] - vertices[a + 2]);
               if (dir.lengthSquared() > 0.0F) {
                  dir.normalize();
               }

               portLineVertex(consumer, pose, vertices, a, dir, width);
               portLineVertex(consumer, pose, vertices, b, dir, width);
            }
         });
      } else {
         this.submitQuads(vertices, vertexCount, marked, restAll, puvAll);
      }
   }

   private void submitQuads(float[] vertices, int vertexCount, @Nullable boolean[] marked, @Nullable float[] restAll, @Nullable float[] puvAll) {
      if (this.texture != null && vertexCount > 0) {
         final int light = this.packedLight;
         final int overlay = this.packedOverlay;
         RenderType type = this.quadType.apply(this.texture);
         SubmitNodeCollector.CustomGeometryRenderer quads = (pose, consumer) -> {
            for (int v = 0; v < vertexCount; v++) {
               int i = v * 12;
               consumer.addVertex(pose, vertices[i], vertices[i + 1], vertices[i + 2])
                  .setColor(vertices[i + 5], vertices[i + 6], vertices[i + 7], vertices[i + 8])
                  .setUv(vertices[i + 3], vertices[i + 4])
                  .setOverlay(overlay)
                  .setLight(light)
                  .setNormal(pose, vertices[i + 9], vertices[i + 10], vertices[i + 11]);
            }
         };
         this.collector.submitCustomGeometry(this.poseStack, type, quads);
         RenderType blend = PortRenderTypes.blendPass(type);
         if (blend != null) {   // her see-through texels, over all the opaque ones (PortRenderTypes#body)
            OrderedSubmitNodeCollector later = this.collector instanceof SubmitNodeCollector full ? full.order(BLEND_ORDER) : this.collector;
            later.submitCustomGeometry(this.poseStack, blend, quads);
         }

         this.submitOverlay(vertices, vertexCount, marked, restAll, puvAll, light, overlay);
      }
   }

   /// Textures drawn over the quads of a texture once more: {her texture, overlay texture, flagged only} (her
   /// wetness, see [com.goonercraft.client.fluid.Wetness#attach]).
   private final java.util.List<Object[]> overlays = new java.util.ArrayList<>(2);

   /// Draws the quads recorded with texture `base` once more with `overlay` ([PortRenderTypes#wet]: same geometry, depth
   /// equal, after the body's passes), until [#clearOverlays].
   public void overlay(Identifier base, Identifier overlay) {
      if (base != null && overlay != null) {
         this.overlays.add(new Object[]{base, overlay, false, false});
      }
   }

   /// Her marker paint over the quads recorded with texture `base` ([PortRenderTypes#paint], her texture coordinates
   /// into `paint`), before her wetness so cum lies over it.
   public void overlayPaint(Identifier base, Identifier paint) {
      if (base != null && paint != null) {
         this.overlays.add(new Object[]{base, paint, false, true});
      }
   }

   /// [#overlay] for the [#flag]ged quads only, all at the middle of `overlay` (one value for the whole part: the
   /// stand-in's dick has no texture layout of its own, its cubes all sample one pixel of the skin).
   public void overlayFlagged(Identifier base, Identifier overlay) {
      if (base != null && overlay != null) {
         this.overlays.add(new Object[]{base, overlay, true, false});
      }
   }

   public void clearOverlays() {
      this.overlays.clear();
   }

   private void submitOverlay(float[] vertices, int vertexCount, @Nullable boolean[] marked, @Nullable float[] restAll, @Nullable float[] puvAll,
         int light, int overlayCoords) {
      for (Object[] pair : this.overlays) {
         if (!pair[0].equals(this.texture)) {
            continue;
         }

         if ((Boolean)pair[3]) {   // marker paint: her quads with her own texture coordinates
            RenderType paint = PortRenderTypes.paint((Identifier)pair[1]);
            if (paint == null || puvAll == null) {
               continue;
            }

            OrderedSubmitNodeCollector later = this.collector instanceof SubmitNodeCollector full ? full.order(BLEND_ORDER + 1) : this.collector;
            later.submitCustomGeometry(this.poseStack, paint, (pose, consumer) -> {
               for (int v = 0; v < vertexCount; v++) {
                  int i = v * 12;
                  consumer.addVertex(pose, vertices[i], vertices[i + 1], vertices[i + 2])
                     .setColor(1.0F, 1.0F, 1.0F, vertices[i + 8])
                     .setUv(Float.isNaN(puvAll[v * 2]) ? 0.0F : puvAll[v * 2], Float.isNaN(puvAll[v * 2 + 1]) ? 0.0F : puvAll[v * 2 + 1])
                     .setOverlay(overlayCoords)
                     .setLight(light)
                     .setNormal(pose, vertices[i + 9], vertices[i + 10], vertices[i + 11]);
               }
            });
            continue;
         }

         RenderType wet = PortRenderTypes.wet((Identifier)pair[1]);
         if (wet == null || marked == null) {
            return;
         }

         boolean flaggedOnly = (Boolean)pair[2];
         if (flaggedOnly) {
            OrderedSubmitNodeCollector later = this.collector instanceof SubmitNodeCollector full ? full.order(BLEND_ORDER + 1) : this.collector;
            later.submitCustomGeometry(this.poseStack, wet, (pose, consumer) -> {
               for (int q = 0; q + 3 < vertexCount; q += 4) {
                  if (!marked[q]) {
                     continue;
                  }

                  for (int v = q; v < q + 4; v++) {
                     int i = v * 12;
                     consumer.addVertex(pose, vertices[i], vertices[i + 1], vertices[i + 2])
                        .setColor(0.0F, 0.0F, 0.0F, vertices[i + 8])
                        .setUv(-0.5F, -0.5F)   // below 0: the dick (wet.fsh: one wetness value, the middle of her map)
                        .setOverlay(overlayCoords)
                        .setLight(light)
                        .setNormal(pose, vertices[i + 9], vertices[i + 10], vertices[i + 11]);
                  }
               }
            });
            return;
         }

         OrderedSubmitNodeCollector later = this.collector instanceof SubmitNodeCollector full ? full.order(BLEND_ORDER + 1) : this.collector;
         later.submitCustomGeometry(this.poseStack, wet, (pose, consumer) -> {
            for (int v = 0; v < vertexCount; v++) {
               int i = v * 12;
               // the colour carries the vertex's rest position in her cum grid (wet.fsh reads the cum there)
               float rx = restAll == null ? Float.NaN : restAll[v * 3];
               boolean known = !Float.isNaN(rx);
               consumer.addVertex(pose, vertices[i], vertices[i + 1], vertices[i + 2])
                  .setColor(known ? rx : 0.0F, known ? restAll[v * 3 + 1] : 0.0F, known ? restAll[v * 3 + 2] : 0.0F, vertices[i + 8])
                  .setUv(vertices[i + 3], vertices[i + 4])
                  .setOverlay(overlayCoords)
                  .setLight(light)
                  .setNormal(pose, vertices[i + 9], vertices[i + 10], vertices[i + 11]);
            }
         });
         return;
      }
   }

   /// Vertices recorded since the last [#draw].
   public int vertexCount() {
      return this.count;
   }

   /// PROTOTYPE: round shading for the vertices recorded from `from` on (one rounded body part made of stacked cubes):
   /// each normal is bent toward the normal of the ellipsoid that fills their bounding box, by `strength` (0..1), so the
   /// light runs smoothly over the steps between the cubes instead of every cube face catching it on its own.
   public float[] roundNormals(int from, float strength) {
      if (from < 0 || from >= this.count) {
         return null;
      }

      float[] min = {Float.MAX_VALUE, Float.MAX_VALUE, Float.MAX_VALUE};
      float[] max = {-Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE};
      for (int v = from; v < this.count; v++) {
         for (int k = 0; k < 3; k++) {
            min[k] = Math.min(min[k], this.data[v * 12 + k]);
            max[k] = Math.max(max[k], this.data[v * 12 + k]);
         }
      }

      float[] center = new float[3];
      float[] half = new float[3];
      for (int k = 0; k < 3; k++) {
         center[k] = (min[k] + max[k]) * 0.5F;
         half[k] = Math.max((max[k] - min[k]) * 0.5F, 1.0E-4F);
      }

      float[] shape = {center[0], center[1], center[2], half[0], half[1], half[2]};
      this.bendNormals(from, this.count, java.util.List.of(shape), strength);
      return shape;
   }

   /// [#roundNormals] for the vertices `from`..`to` with given ellipsoids (center xyz, half size xyz): each vertex takes
   /// the one whose center is nearest. The piece between the two breasts curves into each breast's roundness.
   public void bendNormals(int from, int to, java.util.List<float[]> shapes, float strength) {
      to = Math.min(to, this.count);
      if (from < 0 || shapes.isEmpty()) {
         return;
      }

      for (int v = from; v < to; v++) {
         int i = v * 12;
         float[] center = null;
         float[] half = null;
         float best = Float.MAX_VALUE;
         for (float[] shape : shapes) {
            float dx = this.data[i] - shape[0];
            float dy = this.data[i + 1] - shape[1];
            float dz = this.data[i + 2] - shape[2];
            float d = dx * dx + dy * dy + dz * dz;
            if (d < best) {
               best = d;
               center = new float[]{shape[0], shape[1], shape[2]};
               half = new float[]{shape[3], shape[4], shape[5]};
            }
         }

         float ex = (this.data[i] - center[0]) / (half[0] * half[0]);
         float ey = (this.data[i + 1] - center[1]) / (half[1] * half[1]);
         float ez = (this.data[i + 2] - center[2]) / (half[2] * half[2]);
         float el = (float)Math.sqrt(ex * ex + ey * ey + ez * ez);
         if (el < 1.0E-6F) {
            continue;
         }

         float nx = this.data[i + 9] * (1.0F - strength) + ex / el * strength;
         float ny = this.data[i + 10] * (1.0F - strength) + ey / el * strength;
         float nz = this.data[i + 11] * (1.0F - strength) + ez / el * strength;
         float nl = (float)Math.sqrt(nx * nx + ny * ny + nz * nz);
         if (nl > 1.0E-6F) {
            this.data[i + 9] = nx / nl;
            this.data[i + 10] = ny / nl;
            this.data[i + 11] = nz / nl;
         }
      }
   }

   /// [#roundNormals] for a part that turns with the pose (the dick, the balls): the ellipsoid follows the part's own
   /// axes (the principal axes of its vertices) instead of the world's, so a shaft pointing anywhere is shaded like a
   /// smooth tube with round ends. Its size comes from the spread of the vertices, which a small piece sticking out
   /// (the cord on top of a ball) barely moves.
   public void roundOriented(int from, float strength) {
      int n = this.count - from;
      if (from < 0 || n < 4) {
         return;
      }

      double[] c = new double[3];
      for (int v = from; v < this.count; v++) {
         for (int k = 0; k < 3; k++) {
            c[k] += this.data[v * 12 + k];
         }
      }

      for (int k = 0; k < 3; k++) {
         c[k] /= n;
      }

      double[][] cov = new double[3][3];
      for (int v = from; v < this.count; v++) {
         int i = v * 12;
         for (int a = 0; a < 3; a++) {
            for (int b = 0; b < 3; b++) {
               cov[a][b] += (this.data[i + a] - c[a]) * (this.data[i + b] - c[b]) / n;
            }
         }
      }

      double[][] axes = eigenvectors(cov);   // columns
      double[] inv = new double[3];
      for (int a = 0; a < 3; a++) {
         double variance = 0.0;
         for (int x = 0; x < 3; x++) {
            for (int y = 0; y < 3; y++) {
               variance += axes[x][a] * cov[x][y] * axes[y][a];
            }
         }

         double half = Math.max(Math.sqrt(3.0 * Math.max(variance, 0.0)), 1.0E-4);
         inv[a] = 1.0 / (half * half);
      }

      for (int v = from; v < this.count; v++) {
         int i = v * 12;
         double gx = 0.0;
         double gy = 0.0;
         double gz = 0.0;
         for (int a = 0; a < 3; a++) {
            double t = (this.data[i] - c[0]) * axes[0][a] + (this.data[i + 1] - c[1]) * axes[1][a] + (this.data[i + 2] - c[2]) * axes[2][a];
            gx += axes[0][a] * t * inv[a];
            gy += axes[1][a] * t * inv[a];
            gz += axes[2][a] * t * inv[a];
         }

         double gl = Math.sqrt(gx * gx + gy * gy + gz * gz);
         if (gl < 1.0E-9) {
            continue;
         }

         float nx = this.data[i + 9] * (1.0F - strength) + (float)(gx / gl) * strength;
         float ny = this.data[i + 10] * (1.0F - strength) + (float)(gy / gl) * strength;
         float nz = this.data[i + 11] * (1.0F - strength) + (float)(gz / gl) * strength;
         float nl = (float)Math.sqrt(nx * nx + ny * ny + nz * nz);
         if (nl > 1.0E-6F) {
            this.data[i + 9] = nx / nl;
            this.data[i + 10] = ny / nl;
            this.data[i + 11] = nz / nl;
         }
      }
   }

   /// Eigenvectors (as columns) of a symmetric 3x3 matrix, by Jacobi rotations.
   static double[][] eigenvectors(double[][] matrix) {
      double[][] a = {matrix[0].clone(), matrix[1].clone(), matrix[2].clone()};
      double[][] v = {{1, 0, 0}, {0, 1, 0}, {0, 0, 1}};
      for (int sweep = 0; sweep < 20; sweep++) {
         double off = a[0][1] * a[0][1] + a[0][2] * a[0][2] + a[1][2] * a[1][2];
         if (off < 1.0E-18) {
            break;
         }

         for (int p = 0; p < 2; p++) {
            for (int q = p + 1; q < 3; q++) {
               if (Math.abs(a[p][q]) < 1.0E-15) {
                  continue;
               }

               double theta = (a[q][q] - a[p][p]) / (2.0 * a[p][q]);
               double t = Math.signum(theta) / (Math.abs(theta) + Math.sqrt(theta * theta + 1.0));
               if (theta == 0.0) {
                  t = 1.0;
               }

               double cs = 1.0 / Math.sqrt(t * t + 1.0);
               double sn = t * cs;
               for (int k = 0; k < 3; k++) {   // a = J^T a J
                  double akp = a[k][p];
                  double akq = a[k][q];
                  a[k][p] = cs * akp - sn * akq;
                  a[k][q] = sn * akp + cs * akq;
               }

               for (int k = 0; k < 3; k++) {
                  double apk = a[p][k];
                  double aqk = a[q][k];
                  a[p][k] = cs * apk - sn * aqk;
                  a[q][k] = sn * apk + cs * aqk;
               }

               for (int k = 0; k < 3; k++) {
                  double vkp = v[k][p];
                  double vkq = v[k][q];
                  v[k][p] = cs * vkp - sn * vkq;
                  v[k][q] = sn * vkp + cs * vkq;
               }
            }
         }
      }

      return v;
   }

   /// The 1.12 fake depth tint ([com.goonercraft.entity.BodyParts#offsetBonePosition]) for the vertices from
   /// `from` on, per vertex from their (rounded) normals: per face it put a step of colour on every cube.
   public void tintRange(int from, net.minecraft.world.phys.Vec3 offset) {
      if (from < 0 || offset == null) {
         return;
      }

      for (int v = from; v < this.count; v++) {
         int i = v * 12;
         net.minecraft.world.phys.Vec3 tinted = com.goonercraft.entity.BodyParts.offsetBonePosition(
            new net.minecraft.world.phys.Vec3(this.data[i + 5], this.data[i + 6], this.data[i + 7]),
            new Vector3f(this.data[i + 9], this.data[i + 10], this.data[i + 11]), offset);
         this.data[i + 5] = (float)tinted.x;
         this.data[i + 6] = (float)tinted.y;
         this.data[i + 7] = (float)tinted.z;
      }
   }

   /// Submit order of the bodies' see-through pass; [#drawOnTop] comes after it.
   public static final int BLEND_ORDER = 1;

   private static void portLineVertex(VertexConsumer consumer, PoseStack.Pose pose, float[] vertices, int i, Vector3f dir, float width) {
      consumer.addVertex(pose, vertices[i], vertices[i + 1], vertices[i + 2])
         .setColor(vertices[i + 5], vertices[i + 6], vertices[i + 7], vertices[i + 8])
         .setNormal(pose, dir.x, dir.y, dir.z)
         .setLineWidth(width);
   }

   /// Old `itemRenderer.renderItem(entity, stack, transformType)` at the current [#poseStack].
   public void renderItem(@Nullable LivingEntity entity, ItemStack stack, ItemDisplayContext displayContext) {
      if (stack == null || stack.isEmpty()) {
         return;
      }

      ItemStackRenderState state = new ItemStackRenderState();
      Minecraft mc = Minecraft.getInstance();
      if (entity != null) {
         mc.getItemModelResolver().updateForLiving(state, stack, displayContext, entity);
      } else {
         mc.getItemModelResolver().updateForTopItem(state, stack, displayContext, null, null, 0);
      }

      if (this.collector instanceof SubmitNodeCollector full) {
         state.submit(this.poseStack, full, this.packedLight, OverlayTexture.NO_OVERLAY, 0);
      }
   }
}
