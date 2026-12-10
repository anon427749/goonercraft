package com.goonercraft.client.model;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.PartPose;
import net.minecraft.client.model.geom.builders.CubeListBuilder;
import net.minecraft.client.model.geom.builders.MeshDefinition;
import net.minecraft.client.renderer.OrderedSubmitNodeCollector;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import org.joml.Vector3f;

/// 1.12 `ModelBase` (default texture 64 x 32) → two baked 26.3 [ModelPart]s. The old
/// `render(entity, limbSwing, spin, ..., scale)` GL transforms are applied to a [PoseStack] and every part is
/// submitted as a model part with the given render type (old bound texture).
/**
 * Simple vanilla "glass crystal" model: three nested transparent cubes with
 * scale/rotation offsets. Used by {@code DragonStaffRenderer} as the spinning
 * end-crystal on the dragon staff. Renders with the caller-bound texture
 * (e.g. the ender-crystal texture); the rotation parameter spins the crystal.
 */
public class GalathModel {
   private static final Axis PORT_DIAGONAL = Axis.of(new Vector3f(0.7071F, 0.0F, 0.7071F).normalize());
   private final ModelPart wingModel;
   private final ModelPart bodyModel;

   public GalathModel() {
      MeshDefinition mesh = new MeshDefinition();
      this.bodyModel = mesh.getRoot()
         .addOrReplaceChild("glass", CubeListBuilder.create().texOffs(0, 0).addBox(-4.0F, -4.0F, -4.0F, 8.0F, 8.0F, 8.0F), PartPose.ZERO)
         .bake(64, 32);
      this.wingModel = mesh.getRoot()
         .addOrReplaceChild("cube", CubeListBuilder.create().texOffs(32, 0).addBox(-4.0F, -4.0F, -4.0F, 8.0F, 8.0F, 8.0F), PartPose.ZERO)
         .bake(64, 32);
   }

   /// Old `render(entity, limbSwing, spin, ageInTicks, netHeadYaw, headPitch, scale)`; `scale` was the 1.12 model scale
   /// (0.0625 = one pixel, the fixed unit of 26.3 model parts).
   public void render(PoseStack poseStack, OrderedSubmitNodeCollector collector, RenderType renderType, int light, float spin, float scale) {
      poseStack.pushPose();
      if (scale != 0.0625F) {
         float factor = scale / 0.0625F;
         poseStack.scale(factor, factor, factor);
      }

      poseStack.scale(2.0F, 2.0F, 2.0F);
      poseStack.rotate(Axis.YP.rotationDegrees(spin));
      poseStack.rotate(PORT_DIAGONAL.rotationDegrees(60.0F));
      this.portSubmit(this.bodyModel, poseStack, collector, renderType, light);
      poseStack.scale(0.875F, 0.875F, 0.875F);
      poseStack.rotate(PORT_DIAGONAL.rotationDegrees(60.0F));
      poseStack.rotate(Axis.YP.rotationDegrees(spin));
      this.portSubmit(this.bodyModel, poseStack, collector, renderType, light);
      poseStack.scale(0.875F, 0.875F, 0.875F);
      poseStack.rotate(PORT_DIAGONAL.rotationDegrees(60.0F));
      poseStack.rotate(Axis.YP.rotationDegrees(spin));
      this.portSubmit(this.wingModel, poseStack, collector, renderType, light);
      poseStack.popPose();
   }

   private void portSubmit(ModelPart part, PoseStack poseStack, OrderedSubmitNodeCollector collector, RenderType renderType, int light) {
      collector.submitModelPart(part, poseStack, renderType, light, OverlayTexture.NO_OVERLAY, null);
   }
}
