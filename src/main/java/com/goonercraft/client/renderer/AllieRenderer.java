package com.goonercraft.client.renderer;

import com.geckolib.model.GeoModel;
import com.goonercraft.client.model.GirlAnimationProcessor;
import com.goonercraft.entity.AllieEntity;
import com.goonercraft.entity.Action;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.entity.EntityRendererProvider;

/**
 * Renderer for the Allie NPC.
 */
public class AllieRenderer extends GirlRenderer<AllieEntity> {
   public AllieRenderer(EntityRendererProvider.Context ctx, GeoModel<?> geoModel, double scaleFactor) {
      super(ctx, geoModel, scaleFactor);
   }

   @Override
   public void renderModel(GirlAnimationProcessor<?> model, AllieEntity entity, float partialTicks, float r, float g, float b, float a) {
      AllieEntity allie = entity;
      if (entity.getCurrentAction() != Action.NULL || entity.isLocallyRegistered()) {
         allie.LAMP_SCALE = allie.LAMP_SCALE == 1.0F ? allie.LAMP_SCALE : allie.LAMP_SCALE - 0.01F;
         float scale = allie.LAMP_SCALE;
         PoseStack poseStack = this.portBuffer.poseStack();
         poseStack.scale(scale, scale, scale);
         poseStack.translate(0.0F, scale == 1.0F ? 0.0F : 3.0F - scale * 3.0F, 0.0F);
         super.renderModel(model, entity, partialTicks, r, g, b, a);
      }
   }

   @Override
   protected void renderNameTag(double x, double y, double z) {
      if (this.renderEntity.getCurrentAction() != Action.NULL) {
         if (!this.renderEntity.isLocallyRegistered()) {
            if (!this.renderEntity.getCurrentAction().hideNameTag) {
               if (mc.getCameraEntity() != null) {
                  this.renderLivingLabel(this.renderEntity, this.renderEntity.getEffectiveDisplayName(), x, y + this.renderEntity.getScaleFactor(), z, 300);
               }
            }
         }
      }
   }

}
