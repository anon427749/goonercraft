package com.goonercraft.client.renderer;

import com.geckolib.model.GeoModel;
import com.goonercraft.client.model.GirlAnimationProcessor;
import com.goonercraft.client.model.PortBone;
import com.goonercraft.entity.BaseGirlEntity;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.resources.Identifier;
import net.minecraft.util.LightCoordsUtil;

/// An [OutfitGirlRenderer] with a glow layer: right after her body is drawn (same pose, same buffer), it is drawn again
/// with `glow` (a texture holding only the glowing pixels, transparent elsewhere) full bright and emissive, so those
/// pixels shine in the dark (the enderwoman's eyes, hair ends and trims). The player stand-in (`steve`) gets no glow.
/// (A separate pass after the whole render drew nowhere visible: its pose was gone by then.)
public class GlowGirlRenderer<T extends BaseGirlEntity> extends OutfitGirlRenderer<T> {
   final Identifier glow;

   public GlowGirlRenderer(EntityRendererProvider.Context ctx, GeoModel<?> model, double shadowSize, Identifier glow) {
      super(ctx, model, shadowSize);
      this.glow = glow;
   }

   @Override
   protected void renderModelBuffer(GirlAnimationProcessor<?> model, PortGeoBuffer buffer, T entity, float r, float g, float b, float a, float scale) {
      super.renderModelBuffer(model, buffer, entity, r, g, b, a, scale);
      // its own buffer on the same live pose, submitted in a later order than her body (drawn first, it was painted over)
      net.minecraft.client.renderer.OrderedSubmitNodeCollector collector = buffer.collector();
      if (collector instanceof net.minecraft.client.renderer.SubmitNodeCollector full) {
         collector = full.order(PortGeoBuffer.BLEND_ORDER + 2);
      }

      PortGeoBuffer glow = new PortGeoBuffer(buffer.poseStack(), collector, LightCoordsUtil.FULL_BRIGHT, buffer.packedOverlay(), RenderTypes::eyes);
      MATRIX_STACK.portReset();
      glow.begin(PortGeoBuffer.QUADS);
      glow.bindTexture(this.glow);
      for (PortBone bone : model.topLevelBones()) {
         if (!bone.getName().equals("steve")) {
            this.renderRecursively(glow, bone, 1.0F, 1.0F, 1.0F, 1.0F);
         }
      }

      glow.draw();
   }
}
