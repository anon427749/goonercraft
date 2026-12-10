package com.goonercraft.client.fluid;

import com.goonercraft.Main;
import com.goonercraft.client.renderer.PortRenderTypes;
import com.mojang.blaze3d.buffers.Std140Builder;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.commands.CommandEncoder;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.pipeline.BindGroupLayout;
import com.mojang.renderpearl.api.pipeline.BlendFunction;
import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.renderpearl.api.pipeline.CompareOp;
import com.mojang.renderpearl.api.pipeline.DepthStencilState;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import com.mojang.renderpearl.api.pipeline.UniformType;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.textures.GpuSampler;
import com.mojang.renderpearl.api.vertex.VertexFormat;
import java.nio.ByteBuffer;
import java.util.Optional;
import java.util.OptionalDouble;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.BindGroupLayouts;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.resources.Identifier;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterRenderPipelinesEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;
import org.joml.Vector4f;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;

/// CLIENT: draws all goo ([Goo]) as one liquid, screen space fluid rendering (the way games draw slime and blood):
///   1. every particle is a sphere; their fronts go into a depth image of their own, tested against the level (her body
///      hides the half of each dome that is sunk into her), and how much goo the eye looks through goes into a second;
///   2. that depth image is smoothed (a blur that keeps to neighbours at about the same depth, twice each way), so the
///      spheres melt into one smooth surface: drops flow together, a string of spheres becomes one round string;
///   3. the smoothed surface is shaded onto the level (normals from its depth, gloss, a sky reflection, see-through
///      where thin) and written into its depth.
/// Done after the level is drawn ([RenderLevelStageEvent.AfterLevel]: no render pass open then). Spheres are handed in
/// while the girls are drawn ([#sphere], before the level's passes run) and cleared once drawn. Off with shader packs and without
/// the mod's fluid shaders ([PortRenderTypes#fluidShaders]); then the goo is drawn as plain domes ([#enabled]).
@EventBusSubscriber(modid = Main.MODID, value = Dist.CLIENT)
public final class GooRenderer {
   /// How far the smoothing reaches (blocks) and how different in depth a neighbour may be to count (blocks).
   static final float BLUR_RADIUS = 0.05F;
   static final float DEPTH_FALLOFF = 0.04F;

   static final VertexFormat SPHERE = VertexFormat.builder(1).addAttribute("Sphere", GpuFormat.RGBA32_FLOAT).addAttribute("Axis", GpuFormat.RGBA32_FLOAT)
      .addAttribute("Info", GpuFormat.RGBA32_FLOAT).build();
   private static final int BYTES_PER = 48;
   private static final int FLOATS_PER = 12;

   private static Identifier id(String path) {
      return Identifier.fromNamespaceAndPath("goonercraft", path);
   }

   private static final BindGroupLayout TRANSFORMS = BindGroupLayout.builder().withUniform("DynamicTransforms", UniformType.UNIFORM_BUFFER).build();

   static final RenderPipeline DEPTH = RenderPipeline.builder(RenderPipelines.GLOBALS_SNIPPET)
      .withLocation(id("pipeline/goo_depth"))
      .withVertexShader(id("core/goo_sphere"))
      .withFragmentShader(id("core/goo_depth"))
      .withBindGroupLayout(BindGroupLayouts.PROJECTION)
      .withBindGroupLayout(TRANSFORMS)
      .withVertexBinding(0, SPHERE)
      .withPrimitiveTopology(PrimitiveTopology.TRIANGLES)
      .withCull(false)
      .withColorTargetState(new ColorTargetState(Optional.empty(), GpuFormat.RGBA32_FLOAT, ColorTargetState.WRITE_ALL))
      .withDepthStencilState(new DepthStencilState(CompareOp.GREATER_THAN_OR_EQUAL, true))
      .build();
   static final RenderPipeline THICK = RenderPipeline.builder(RenderPipelines.GLOBALS_SNIPPET)
      .withLocation(id("pipeline/goo_thick"))
      .withVertexShader(id("core/goo_sphere"))
      .withFragmentShader(id("core/goo_thick"))
      .withBindGroupLayout(BindGroupLayouts.PROJECTION)
      .withBindGroupLayout(TRANSFORMS)
      .withBindGroupLayout(BindGroupLayout.builder().withUniform("SceneDepthSampler", UniformType.COMBINED_IMAGE_SAMPLER).build())
      .withVertexBinding(0, SPHERE)
      .withPrimitiveTopology(PrimitiveTopology.TRIANGLES)
      .withCull(false)
      .withColorTargetState(new ColorTargetState(Optional.of(BlendFunction.ADDITIVE), GpuFormat.R16_FLOAT, ColorTargetState.WRITE_ALL))
      .withDepthStencilState(new DepthStencilState(CompareOp.GREATER_THAN_OR_EQUAL, false))
      .build();
   static final RenderPipeline BLUR = RenderPipeline.builder(RenderPipelines.GLOBALS_SNIPPET)
      .withLocation(id("pipeline/goo_blur"))
      .withVertexShader(Identifier.withDefaultNamespace("core/screenquad"))
      .withFragmentShader(id("core/goo_blur"))
      .withBindGroupLayout(BindGroupLayouts.PROJECTION)
      .withBindGroupLayout(BindGroupLayout.builder().withUniform("DepthSampler", UniformType.COMBINED_IMAGE_SAMPLER)
         .withUniform("GooBlur", UniformType.UNIFORM_BUFFER).build())
      .withPrimitiveTopology(PrimitiveTopology.TRIANGLES)
      .withColorTargetState(new ColorTargetState(Optional.empty(), GpuFormat.RGBA32_FLOAT, ColorTargetState.WRITE_ALL))
      .build();
   static final RenderPipeline COMPOSITE = RenderPipeline.builder(RenderPipelines.GLOBALS_SNIPPET)
      .withLocation(id("pipeline/goo_composite"))
      .withVertexShader(Identifier.withDefaultNamespace("core/screenquad"))
      .withFragmentShader(id("core/goo_composite"))
      .withBindGroupLayout(BindGroupLayouts.PROJECTION)
      .withBindGroupLayout(TRANSFORMS)
      .withBindGroupLayout(BindGroupLayout.builder().withUniform("DepthSampler", UniformType.COMBINED_IMAGE_SAMPLER)
         .withUniform("ThickSampler", UniformType.COMBINED_IMAGE_SAMPLER).build())
      .withPrimitiveTopology(PrimitiveTopology.TRIANGLES)
      .withColorTargetState(new ColorTargetState(Optional.of(BlendFunction.TRANSLUCENT), GpuFormat.RGBA8_UNORM, ColorTargetState.WRITE_COLOR))
      .withDepthStencilState(new DepthStencilState(CompareOp.GREATER_THAN_OR_EQUAL, true))
      .build();

   /// Mod bus: registered with the mod's other pipelines ([PortRenderTypes#registerPipelines]).
   public static void registerPipelines(RegisterRenderPipelinesEvent event) {
      event.registerPipeline(DEPTH);
      event.registerPipeline(THICK);
      event.registerPipeline(BLUR);
      event.registerPipeline(COMPOSITE);
   }

   // =====================================================================================================
   // The spheres of this frame
   // =====================================================================================================

   private static float[] data = new float[FLOATS_PER * 512];
   private static int count;
   /// Brightness for the spheres handed in next (her light where she stands, 0..1).
   static float brightness = 1.0F;
   private static boolean failed;

   private GooRenderer() {
   }

   /// Whether goo is drawn this way (else as plain domes by the caller).
   static boolean enabled() {
      return !failed && PortRenderTypes.fluidShaders();
   }

   /// A particle to draw this frame ([Goo.SphereSink]).
   static void sphere(float x, float y, float z, float radius, float nx, float ny, float nz, float half, float fresh) {
      sphere(x, y, z, radius, nx, ny, nz, half, fresh, 0.0F);
   }

   /// As above; `clear` 1: clear liquid (her squirt: like water, see-through and glossy), 0: cum.
   static void sphere(float x, float y, float z, float radius, float nx, float ny, float nz, float half, float fresh, float clear) {
      if (!Float.isFinite(x + y + z + radius + nx + ny + nz + half) || radius <= 0.0F || half <= 0.0F || count >= 16384) {
         return;
      }

      if ((count + 1) * FLOATS_PER > data.length) {
         data = java.util.Arrays.copyOf(data, data.length * 2);
      }

      int o = count * FLOATS_PER;
      data[o] = x;
      data[o + 1] = y;
      data[o + 2] = z;
      data[o + 3] = radius;
      data[o + 4] = nx;
      data[o + 5] = ny;
      data[o + 6] = nz;
      data[o + 7] = half;
      data[o + 8] = fresh;
      data[o + 9] = brightness;
      data[o + 10] = clear;
      data[o + 11] = 0.0F;
      count++;
   }

   static int lastCount;

   // =====================================================================================================
   // Drawing
   // =====================================================================================================

   private static TextureTarget sphereTarget;
   private static TextureTarget sceneDepth;
   private static TextureTarget thickTarget;
   private static TextureTarget blurA;
   private static TextureTarget blurB;
   private static GpuBuffer vertices;
   private static long vertexBytes;
   private static GpuBuffer blurX;
   private static GpuBuffer blurY;
   private static GpuBuffer blurZ;

   @SubscribeEvent
   public static void onAfterLevel(RenderLevelStageEvent.AfterLevel event) {
      lastCount = count;
      if (count == 0 || !enabled()) {
         count = 0;
         return;
      }

      try {
         render(new Matrix4f(event.getModelViewMatrix()));
      } catch (RuntimeException e) {
         failed = true;   // drawn as plain domes from now on
         Main.LOGGER.warn("[fluid] goo rendering failed, falling back to plain domes", e);
      } finally {
         count = 0;
      }
   }

   private static void render(Matrix4f modelView) {
      RenderTarget main = Minecraft.getInstance().gameRenderer.mainRenderTarget();
      int w = main.width, h = main.height;
      ensureTargets(main, w, h);
      CommandEncoder encoder = RenderSystem.getDevice().createCommandEncoder();
      // uploads and copies first (nothing may happen while a pass is open)
      long bytes = (long)count * BYTES_PER;
      if (vertices == null || vertexBytes < bytes) {
         if (vertices != null) {
            vertices.close();
         }

         vertexBytes = Math.max(bytes, 64L * 1024L);
         vertices = RenderSystem.getDevice().createBuffer(() -> "goo spheres", GpuBuffer.USAGE_VERTEX | GpuBuffer.USAGE_COPY_DST, vertexBytes);
      }

      ByteBuffer upload = MemoryUtil.memAlloc((int)bytes);
      try {
         for (int i = 0; i < count * FLOATS_PER; i++) {
            upload.putFloat(data[i]);
         }

         upload.flip();
         encoder.writeToBuffer(vertices.slice(0, bytes), upload);
      } finally {
         MemoryUtil.memFree(upload);
      }

      if (blurX == null) {
         blurX = blurUbo("goo blur wide", 1.0F, 0.0F);
         blurY = blurUbo("goo blur fine", 0.5F, 0.0F);
         blurZ = blurUbo("goo blur finest", 0.18F, 0.0F);
      }

      encoder.copyTextureToTexture(main.getDepthTexture(), sphereTarget.getDepthTexture(), 0, 0, 0, 0, 0, w, h);
      encoder.copyTextureToTexture(main.getDepthTexture(), sceneDepth.getDepthTexture(), 0, 0, 0, 0, 0, w, h);
      GpuBufferSlice transform = RenderSystem.getDynamicUniforms().writeTransform(modelView);
      GpuSampler nearest = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST);
      Vector4f zero = new Vector4f(0.0F, 0.0F, 0.0F, 0.0F);
      GpuBufferSlice spheres = vertices.slice(0, bytes);

      // how much goo each pixel looks through (tested against the level only: before the spheres' own depth is in)
      try (RenderPass pass = encoder.createRenderPass(() -> "goo thickness", thickTarget.getColorTextureView(), Optional.of(zero),
         sphereTarget.getDepthTextureView(), OptionalDouble.empty())) {
         RenderSystem.bindDefaultUniforms(pass);
         pass.setUniform("DynamicTransforms", transform);
         pass.setUniform("SceneDepthSampler", sceneDepth.getDepthTextureView(), nearest);
         pass.setPipeline(RenderSystem.getCompiledPipeline(THICK));
         pass.setVertexBuffer(0, spheres);
         pass.draw(6, count, 0, 0);
      }

      // the nearest goo surface per pixel
      try (RenderPass pass = encoder.createRenderPass(() -> "goo depth", sphereTarget.getColorTextureView(), Optional.of(zero),
         sphereTarget.getDepthTextureView(), OptionalDouble.empty())) {
         RenderSystem.bindDefaultUniforms(pass);
         pass.setUniform("DynamicTransforms", transform);
         pass.setPipeline(RenderSystem.getCompiledPipeline(DEPTH));
         pass.setVertexBuffer(0, spheres);
         pass.draw(6, count, 0, 0);
      }

      // smoothed: wide, fine, finest (the last irons out the steps of the wider taps)
      blur(encoder, sphereTarget, blurA, blurX, nearest);
      blur(encoder, blurA, blurB, blurY, nearest);
      blur(encoder, blurB, blurA, blurZ, nearest);
      blur(encoder, blurA, blurB, blurZ, nearest);

      // shaded onto the level
      try (RenderPass pass = encoder.createRenderPass(() -> "goo composite", main.getColorTextureView(), Optional.empty(), main.getDepthTextureView(),
         OptionalDouble.empty())) {
         RenderSystem.bindDefaultUniforms(pass);
         pass.setUniform("DynamicTransforms", transform);
         pass.setUniform("DepthSampler", blurB.getColorTextureView(), nearest);
         pass.setUniform("ThickSampler", thickTarget.getColorTextureView(), nearest);
         pass.setPipeline(RenderSystem.getCompiledPipeline(COMPOSITE));
         pass.draw(3, 1, 0, 0);
      }
   }

   private static void blur(CommandEncoder encoder, TextureTarget in, TextureTarget out, GpuBuffer ubo, GpuSampler sampler) {
      try (RenderPass pass = encoder.createRenderPass(() -> "goo blur", out.getColorTextureView(), Optional.empty())) {
         RenderSystem.bindDefaultUniforms(pass);
         pass.setUniform("DepthSampler", in.getColorTextureView(), sampler);
         pass.setUniform("GooBlur", ubo);
         pass.setPipeline(RenderSystem.getCompiledPipeline(BLUR));
         pass.draw(3, 1, 0, 0);
      }
   }

   private static GpuBuffer blurUbo(String label, float dx, float dy) {
      int size = new com.mojang.blaze3d.buffers.Std140SizeCalculator().putVec2().putFloat().putFloat().get();
      try (MemoryStack stack = MemoryStack.stackPush()) {
         Std140Builder b = Std140Builder.onStack(stack, size);
         b.putVec2(dx, dy).putFloat(BLUR_RADIUS).putFloat(DEPTH_FALLOFF);
         return RenderSystem.getDevice().createBuffer(() -> label, GpuBuffer.USAGE_UNIFORM, b.get());
      }
   }

   private static void ensureTargets(RenderTarget main, int w, int h) {
      GpuFormat depthFormat = main.getDepthTexture().getFormat();
      if (sphereTarget == null || sceneDepth.getDepthTexture().getFormat() != depthFormat) {
         close();
         sphereTarget = new TextureTarget("goo spheres", w, h, GpuFormat.RGBA32_FLOAT, depthFormat);
         sceneDepth = new TextureTarget("goo scene depth", w, h, null, depthFormat);
         thickTarget = new TextureTarget("goo thickness", w, h, GpuFormat.R16_FLOAT, null);
         blurA = new TextureTarget("goo blur a", w, h, GpuFormat.RGBA32_FLOAT, null);
         blurB = new TextureTarget("goo blur b", w, h, GpuFormat.RGBA32_FLOAT, null);
         return;
      }

      if (sphereTarget.width != w || sphereTarget.height != h) {
         sphereTarget.resize(w, h);
         sceneDepth.resize(w, h);
         thickTarget.resize(w, h);
         blurA.resize(w, h);
         blurB.resize(w, h);
      }
   }

   private static void close() {
      for (TextureTarget t : new TextureTarget[]{sphereTarget, sceneDepth, thickTarget, blurA, blurB}) {
         if (t != null) {
            t.destroyBuffers();
         }
      }
   }
}
