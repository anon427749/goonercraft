package com.goonercraft.client.renderer;

import java.util.function.Function;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.rendertype.RenderSetup;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Util;

/// Render types for the mod's own model drawing (client only).
public final class PortRenderTypes {
   /// Vanilla `RenderTypes.entityTranslucent` minus its order-independent-transparency pipelines. With OIT active the
   /// translucent entity pipeline neither writes depth nor keeps opaque pixels opaque, so inner parts drawn later
   /// showed through the surface in front of them (e.g. the kobold's tongue through its snout). 1.12 drew the models
   /// with blending and depth writes, which is this.
   private static final Function<Identifier, RenderType> ENTITY_TRANSLUCENT_NO_OIT = Util.memoize(
      texture -> RenderType.create("goonercraft_entity_translucent", RenderSetup.builder(RenderPipelines.ENTITY_TRANSLUCENT)
         .withTexture("Sampler0", texture)
         .useLightmap()
         .useOverlay()
         .affectsCrumbling()
         .sortOnUpload()
         .setOutline(RenderSetup.OutlineProperty.AFFECTS_OUTLINE)
         .createRenderSetup())
   );

   /// The condom's latex: [#entityTranslucent] that doesn't write depth. Drawn in a batch of its own (its texture), and
   /// that batch could come before the skin's - writing depth, the latex then hid the dick inside it (he saw the
   /// trousers through the condom). It is also submitted after the body ([PortGeoBuffer#drawOnTop]).
   public static final com.mojang.renderpearl.api.pipeline.RenderPipeline LATEX_PIPELINE = com.mojang.renderpearl.api.pipeline.RenderPipeline
      .builder(RenderPipelines.ENTITY_SNIPPET)
      .withLocation(Identifier.fromNamespaceAndPath("goonercraft", "pipeline/latex"))
      .withShaderDefine("ALPHA_CUTOUT", 0.1F)
      .withShaderDefine("PER_FACE_LIGHTING")
      .withBindGroupLayout(net.minecraft.client.renderer.BindGroupLayouts.SAMPLER1)
      .withColorTargetState(new com.mojang.renderpearl.api.pipeline.ColorTargetState(com.mojang.renderpearl.api.pipeline.BlendFunction.TRANSLUCENT))
      .withDepthStencilState(new com.mojang.renderpearl.api.pipeline.DepthStencilState(com.mojang.renderpearl.api.pipeline.CompareOp.GREATER_THAN_OR_EQUAL, false))
      .withCull(false)
      .build();
   private static final Function<Identifier, RenderType> LATEX = Util.memoize(
      texture -> RenderType.create("goonercraft_latex", RenderSetup.builder(LATEX_PIPELINE)
         .withTexture("Sampler0", texture)
         .useLightmap()
         .useOverlay()
         .sortOnUpload()
         .createRenderSetup())
   );

   /// A girl's body, in two passes ([PortGeoBuffer#draw]). One translucent pass (blending AND depth writes, quads sorted
   /// by distance) let a half see-through cube in front of the face, like the blush, write depth before the face behind
   /// it was drawn: the face then failed the depth test there and turned see-through, flickering as the sort order
   /// changed with the view. Now the fully opaque texels go first ([#BODY_OPAQUE_PIPELINE], depth written, blending
   /// off), then only the see-through ones blend on top without writing depth ([#BODY_BLEND_PIPELINE], a later order).
   public static final com.mojang.renderpearl.api.pipeline.RenderPipeline BODY_OPAQUE_PIPELINE = com.mojang.renderpearl.api.pipeline.RenderPipeline
      .builder(RenderPipelines.ENTITY_SNIPPET)
      .withLocation(Identifier.fromNamespaceAndPath("goonercraft", "pipeline/body_opaque"))
      .withShaderDefine("ALPHA_CUTOUT", 0.99F)
      .withVertexShader(Identifier.fromNamespaceAndPath("goonercraft", "core/body"))
      .withShaderDefine("NO_CARDINAL_LIGHTING")   // soft lighting (core/body): 1.12 drew them unlit, no facets or seams
      .withShaderDefine("BODY_SHADE", 0.35F)
      .withBindGroupLayout(net.minecraft.client.renderer.BindGroupLayouts.SAMPLER1)
      .withCull(false)
      .withColorTargetState(com.mojang.renderpearl.api.pipeline.ColorTargetState.DEFAULT)
      .build();
   /// The see-through texels of [#BODY_OPAQUE_PIPELINE]'s pass (the opaque ones redraw the same colour over themselves).
   public static final com.mojang.renderpearl.api.pipeline.RenderPipeline BODY_BLEND_PIPELINE = com.mojang.renderpearl.api.pipeline.RenderPipeline
      .builder(RenderPipelines.ENTITY_SNIPPET)
      .withLocation(Identifier.fromNamespaceAndPath("goonercraft", "pipeline/body_blend"))
      .withShaderDefine("ALPHA_CUTOUT", 0.01F)
      .withVertexShader(Identifier.fromNamespaceAndPath("goonercraft", "core/body"))
      .withShaderDefine("NO_CARDINAL_LIGHTING")   // soft lighting (core/body): 1.12 drew them unlit, no facets or seams
      .withShaderDefine("BODY_SHADE", 0.35F)
      .withBindGroupLayout(net.minecraft.client.renderer.BindGroupLayouts.SAMPLER1)
      .withColorTargetState(new com.mojang.renderpearl.api.pipeline.ColorTargetState(com.mojang.renderpearl.api.pipeline.BlendFunction.TRANSLUCENT))
      .withDepthStencilState(new com.mojang.renderpearl.api.pipeline.DepthStencilState(com.mojang.renderpearl.api.pipeline.CompareOp.GREATER_THAN_OR_EQUAL, false))
      .withCull(false)
      .build();
   private static final Function<Identifier, RenderType> BODY_OPAQUE = Util.memoize(
      texture -> RenderType.create("goonercraft_body_opaque", RenderSetup.builder(BODY_OPAQUE_PIPELINE)
         .withTexture("Sampler0", texture)
         .useLightmap()
         .useOverlay()
         .affectsCrumbling()
         .setOutline(RenderSetup.OutlineProperty.AFFECTS_OUTLINE)
         .createRenderSetup())
   );
   private static final Function<Identifier, RenderType> BODY_BLEND = Util.memoize(
      texture -> RenderType.create("goonercraft_body_blend", RenderSetup.builder(BODY_BLEND_PIPELINE)
         .withTexture("Sampler0", texture)
         .useLightmap()
         .useOverlay()
         .sortOnUpload()
         .createRenderSetup())
   );
   /// The fluids (cum drops, strands, puddles): their own shader (`goonercraft:core/fluid`: smooth, glossy, a little
   /// see-through white with view dependent highlights), blended, depth tested without writing depth (they are sorted).
   public static final com.mojang.renderpearl.api.pipeline.RenderPipeline FLUID_PIPELINE = com.mojang.renderpearl.api.pipeline.RenderPipeline
      .builder(RenderPipelines.ENTITY_SNIPPET)
      .withLocation(Identifier.fromNamespaceAndPath("goonercraft", "pipeline/fluid"))
      .withVertexShader(Identifier.fromNamespaceAndPath("goonercraft", "core/fluid"))
      .withFragmentShader(Identifier.fromNamespaceAndPath("goonercraft", "core/fluid"))
      .withColorTargetState(new com.mojang.renderpearl.api.pipeline.ColorTargetState(com.mojang.renderpearl.api.pipeline.BlendFunction.TRANSLUCENT))
      .withDepthStencilState(new com.mojang.renderpearl.api.pipeline.DepthStencilState(com.mojang.renderpearl.api.pipeline.CompareOp.GREATER_THAN_OR_EQUAL, false))
      .withCull(false)
      .build();
   /// The wet sheen over a girl's skin ([com.goonercraft.client.fluid.Wetness]): her own vertices again with the
   /// wetness texture, `goonercraft:core/wet` (darker wet skin, specular sheen, sweat beads), depth equal, no depth write.
   public static final com.mojang.renderpearl.api.pipeline.RenderPipeline WET_PIPELINE = com.mojang.renderpearl.api.pipeline.RenderPipeline
      .builder(RenderPipelines.ENTITY_SNIPPET)
      .withLocation(Identifier.fromNamespaceAndPath("goonercraft", "pipeline/wet"))
      .withVertexShader(Identifier.fromNamespaceAndPath("goonercraft", "core/fluid"))
      .withFragmentShader(Identifier.fromNamespaceAndPath("goonercraft", "core/wet"))
      .withColorTargetState(new com.mojang.renderpearl.api.pipeline.ColorTargetState(com.mojang.renderpearl.api.pipeline.BlendFunction.TRANSLUCENT))
      .withDepthStencilState(new com.mojang.renderpearl.api.pipeline.DepthStencilState(com.mojang.renderpearl.api.pipeline.CompareOp.GREATER_THAN_OR_EQUAL, false))
      .withCull(false)
      .build();
   /// Marker paint on the girls ([com.goonercraft.client.paint.PaintMap]): her quads once more with her paint texture,
   /// `goonercraft:core/paint`, blended, depth equal without writing depth (no fighting with her skin).
   public static final com.mojang.renderpearl.api.pipeline.RenderPipeline PAINT_PIPELINE = com.mojang.renderpearl.api.pipeline.RenderPipeline
      .builder(RenderPipelines.ENTITY_SNIPPET)
      .withLocation(Identifier.fromNamespaceAndPath("goonercraft", "pipeline/paint"))
      .withVertexShader(Identifier.fromNamespaceAndPath("goonercraft", "core/fluid"))
      .withFragmentShader(Identifier.fromNamespaceAndPath("goonercraft", "core/paint"))
      .withColorTargetState(new com.mojang.renderpearl.api.pipeline.ColorTargetState(com.mojang.renderpearl.api.pipeline.BlendFunction.TRANSLUCENT))
      .withDepthStencilState(new com.mojang.renderpearl.api.pipeline.DepthStencilState(com.mojang.renderpearl.api.pipeline.CompareOp.GREATER_THAN_OR_EQUAL, false))
      .withCull(false)
      .build();
   /// Cum stains on blocks ([com.goonercraft.client.fluid.BlockStains]): one quad per stained face with its canvas from
   /// an atlas, `goonercraft:core/stain` (fresh: white, glossy, with relief; dry: a faint crust), blended, depth tested
   /// without writing depth.
   public static final com.mojang.renderpearl.api.pipeline.RenderPipeline STAIN_PIPELINE = com.mojang.renderpearl.api.pipeline.RenderPipeline
      .builder(RenderPipelines.ENTITY_SNIPPET)
      .withLocation(Identifier.fromNamespaceAndPath("goonercraft", "pipeline/stain"))
      .withVertexShader(Identifier.fromNamespaceAndPath("goonercraft", "core/fluid"))
      .withFragmentShader(Identifier.fromNamespaceAndPath("goonercraft", "core/stain"))
      .withColorTargetState(new com.mojang.renderpearl.api.pipeline.ColorTargetState(com.mojang.renderpearl.api.pipeline.BlendFunction.TRANSLUCENT))
      .withDepthStencilState(new com.mojang.renderpearl.api.pipeline.DepthStencilState(com.mojang.renderpearl.api.pipeline.CompareOp.GREATER_THAN_OR_EQUAL, false))
      .withCull(false)
      .build();
   /// Linear filtering: the fluids and the wetness are smooth, not pixels.
   private static com.mojang.renderpearl.api.textures.GpuSampler linearSampler() {
      return com.mojang.blaze3d.systems.RenderSystem.getSamplerCache().getSampler(com.mojang.renderpearl.api.textures.AddressMode.CLAMP_TO_EDGE,
         com.mojang.renderpearl.api.textures.AddressMode.CLAMP_TO_EDGE, com.mojang.renderpearl.api.textures.FilterMode.LINEAR,
         com.mojang.renderpearl.api.textures.FilterMode.LINEAR, false);
   }

   private static final Function<Identifier, RenderType> FLUID = Util.memoize(
      texture -> RenderType.create("goonercraft_fluid", RenderSetup.builder(FLUID_PIPELINE)
         .withTexture("Sampler0", texture, PortRenderTypes::linearSampler)
         .useLightmap()
         .sortOnUpload()
         .createRenderSetup())
   );
   private static final Function<Identifier, RenderType> STAIN = Util.memoize(
      texture -> RenderType.create("goonercraft_stain", RenderSetup.builder(STAIN_PIPELINE)
         .withTexture("Sampler0", texture, PortRenderTypes::linearSampler)
         .useLightmap()
         .sortOnUpload()
         .createRenderSetup())
   );
   private static final Function<Identifier, RenderType> WET = Util.memoize(
      texture -> RenderType.create("goonercraft_wet", RenderSetup.builder(WET_PIPELINE)
         .withTexture("Sampler0", texture, PortRenderTypes::linearSampler)
         .useLightmap()
         .sortOnUpload()
         .createRenderSetup())
   );

   private static final Function<Identifier, RenderType> PAINT = Util.memoize(
      texture -> RenderType.create("goonercraft_paint", RenderSetup.builder(PAINT_PIPELINE)
         .withTexture("Sampler0", texture, PortRenderTypes::linearSampler)
         .useLightmap()
         .sortOnUpload()
         .createRenderSetup())
   );

   /// The marker paint's render type, null without the fluid shaders (then her paint is not drawn).
   public static RenderType paint(Identifier texture) {
      return fluidShaders() ? PAINT.apply(texture) : null;
   }

   /// Whether the fluid shaders are used: not with a shader pack mod (Iris / Oculus replace entity shaders and may
   /// not run a mod's own pipeline), nor with `-Dgoonercraft.fluidShaders=false`. Without them the fluids are drawn
   /// with the vanilla translucent entity type and the wet sheen is left out.
   public static boolean fluidShaders() {
      if (fluidShaders == null) {
         boolean packs = false;
         try {
            var mods = net.neoforged.fml.ModList.get();
            packs = mods != null && (mods.isLoaded("iris") || mods.isLoaded("oculus"));
         } catch (RuntimeException ignored) {
         }

         fluidShaders = !packs && !"false".equals(System.getProperty("goonercraft.fluidShaders"));
      }

      return fluidShaders;
   }

   private static Boolean fluidShaders;

   /// Dev: switch the fluid shaders off (true) or back to the default (false) at runtime.
   public static void testFluidShadersOff(boolean off) {
      fluidShaders = off ? Boolean.FALSE : null;
   }

   /// The fluids' render type (their shader, or the vanilla translucent entity type, see [#fluidShaders]).
   public static RenderType fluid(Identifier texture) {
      return fluidShaders() ? FLUID.apply(texture) : entityTranslucent(texture);
   }

   /// The block stains' render type (their shader, or the vanilla translucent entity type, see [#fluidShaders]).
   public static RenderType stain(Identifier texture) {
      return fluidShaders() ? STAIN.apply(texture) : entityTranslucent(texture);
   }

   /// The wet sheen's render type, null without the fluid shaders.
   public static RenderType wet(Identifier texture) {
      return fluidShaders() ? WET.apply(texture) : null;
   }

   /// Opaque pass type → its blend pass type.
   private static final java.util.Map<RenderType, RenderType> BLEND_PASS = new java.util.concurrent.ConcurrentHashMap<>();

   private PortRenderTypes() {
   }

   /// A model's body: the opaque pass; [PortGeoBuffer] adds the [#blendPass] after it.
   public static RenderType body(Identifier texture) {
      RenderType opaque = BODY_OPAQUE.apply(texture);
      BLEND_PASS.computeIfAbsent(opaque, type -> BODY_BLEND.apply(texture));
      return opaque;
   }

   /// The see-through pass to draw after this type, or null (a single pass type).
   public static RenderType blendPass(RenderType type) {
      return BLEND_PASS.get(type);
   }

   public static RenderType latex(Identifier texture) {
      return LATEX.apply(texture);
   }

   /// Vanilla debug quads (coloured, blended, both faces) seen through everything: no depth test, no depth write. For
   /// what has to show behind walls, like the ghost of Amalyth where her aimed blink lands (AmalythVfx#blinkGhost).
   public static final com.mojang.renderpearl.api.pipeline.RenderPipeline SEE_THROUGH_QUADS_PIPELINE = com.mojang.renderpearl.api.pipeline.RenderPipeline
      .builder(RenderPipelines.DEBUG_FILLED_SNIPPET)
      .withLocation(Identifier.fromNamespaceAndPath("goonercraft", "pipeline/see_through_quads"))
      .withCull(false)
      .withDepthStencilState(new com.mojang.renderpearl.api.pipeline.DepthStencilState(com.mojang.renderpearl.api.pipeline.CompareOp.ALWAYS_PASS, false))
      .build();
   private static RenderType seeThroughQuads;

   public static RenderType seeThroughQuads() {
      if (seeThroughQuads == null) {
         seeThroughQuads = RenderType.create("goonercraft_see_through_quads", RenderSetup.builder(SEE_THROUGH_QUADS_PIPELINE).sortOnUpload().createRenderSetup());
      }

      return seeThroughQuads;
   }

   /// Mod bus (client): the mod's own pipelines.
   public static void registerPipelines(net.neoforged.neoforge.client.event.RegisterRenderPipelinesEvent event) {
      event.registerPipeline(LATEX_PIPELINE);
      event.registerPipeline(BODY_OPAQUE_PIPELINE);
      event.registerPipeline(BODY_BLEND_PIPELINE);
      event.registerPipeline(FLUID_PIPELINE);
      event.registerPipeline(WET_PIPELINE);
      event.registerPipeline(PAINT_PIPELINE);
      event.registerPipeline(STAIN_PIPELINE);
      event.registerPipeline(SEE_THROUGH_QUADS_PIPELINE);
      com.goonercraft.client.fluid.GooRenderer.registerPipelines(event);
   }

   public static RenderType entityTranslucent(Identifier texture) {
      return ENTITY_TRANSLUCENT_NO_OIT.apply(texture);
   }
}
