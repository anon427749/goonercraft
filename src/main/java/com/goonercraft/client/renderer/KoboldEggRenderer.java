package com.goonercraft.client.renderer;

import com.geckolib.cache.model.BakedGeoModel;
import com.geckolib.cache.model.GeoBone;
import com.geckolib.model.GeoModel;
import com.geckolib.renderer.GeoEntityRenderer;
import com.geckolib.renderer.base.GeoRenderState;
import com.geckolib.renderer.base.RenderPassInfo;
import com.geckolib.util.RenderUtil;
import com.goonercraft.client.model.GirlModelBase;
import com.goonercraft.entity.EyeAndKoboldColor;
import com.goonercraft.entity.KoboldEggEntity;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import java.awt.Color;
import javax.annotation.Nullable;
import net.minecraft.client.renderer.OrderedSubmitNodeCollector;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.core.Vec3i;
import net.minecraft.util.ARGB;

/**
 * Entity renderer for the thrown/spawned kobold egg: geckolib egg model with
 * the {@code shell} bone in the static egg color and the {@code colorSpots}
 * bone in the egg's stored color (data-manager {@code EGG_COLOR}), so each egg
 * entity shows its own wool-color variant.
 * <p>
 * CLIENT-side render thread only.
 */
public class KoboldEggRenderer extends GeoEntityRenderer<KoboldEggEntity, KoboldEggRenderer.PortEggState> {
   public static final Color eggColor = new Color(223, 206, 155);
   KoboldEggEntity eggEntity;

   public KoboldEggRenderer(EntityRendererProvider.Context ctx, GeoModel<?> model) {
      super(ctx, (GeoModel<KoboldEggEntity>) (GeoModel) model);
   }

   @Override
   public PortEggState createRenderState(KoboldEggEntity animatable, @Nullable Void relatedObject) {
      return new PortEggState();
   }

   /// Old `render(model, egg, ...)`: remembers the egg; its colour is captured into the render state.
   @Override
   public void addRenderData(KoboldEggEntity egg, @Nullable Void relatedObject, PortEggState renderState, float partialTick) {
      this.eggEntity = egg;
      renderState.addGeckolibData(GirlModelBase.PORT_ANIMATABLE, egg);
      renderState.portColour = EyeAndKoboldColor.safeValueOf((String)this.eggEntity.getEntityData().get(KoboldEggEntity.EGG_COLOR)).getMainColor();
   }

   /// GeckoLib 5 renders a whole model in one colour; this draws the bones one by one so they can be coloured individually
   /// (the old `renderRecursively` colour override, inherited by child bones).
   @Override
   public void submitRenderTasks(RenderPassInfo<PortEggState> renderPassInfo, OrderedSubmitNodeCollector renderTasks, @Nullable RenderType renderType) {
      BakedGeoModel model = renderPassInfo.model();
      if (renderType == null || model.isMissingno()) {
         super.submitRenderTasks(renderPassInfo, renderTasks, renderType);
         return;
      }

      final int packedLight = renderPassInfo.packedLight();
      final int packedOverlay = renderPassInfo.packedOverlay();
      final int renderColor = renderPassInfo.renderColor();
      final Vec3i eggColour = renderPassInfo.renderState().portColour;
      renderTasks.submitCustomGeometry(renderPassInfo.poseStack(), renderType, (pose, vertexConsumer) -> {
         PoseStack poseStack = renderPassInfo.poseStack();
         poseStack.pushPose();
         poseStack.last().set(pose);
         renderPassInfo.renderPosed(() -> {
            for (GeoBone bone : model.topLevelBones()) {
               this.portRenderBone(renderPassInfo, poseStack, bone, vertexConsumer, packedLight, packedOverlay, renderColor, eggColour);
            }
         });
         poseStack.popPose();
      });
   }

   private void portRenderBone(
      RenderPassInfo<PortEggState> renderPassInfo, PoseStack poseStack, GeoBone bone, VertexConsumer vertexConsumer, int packedLight, int packedOverlay,
      int color, @Nullable Vec3i eggColour
   ) {
      float alpha = ARGB.alphaFloat(color);
      float r = ARGB.redFloat(color);
      float g = ARGB.greenFloat(color);
      float b = ARGB.blueFloat(color);
      int boneColor = this.renderRecursively(bone, r, g, b, alpha, eggColour);
      poseStack.pushPose();
      RenderUtil.prepMatrixForBoneAndUpdateListeners(poseStack, bone, renderPassInfo);
      bone.render(renderPassInfo, poseStack, vertexConsumer, packedLight, packedOverlay, boneColor);
      if (bone.frameSnapshot == null || !bone.frameSnapshot.areChildrenHidden()) {
         for (GeoBone child : bone.children()) {
            this.portRenderBone(renderPassInfo, poseStack, child, vertexConsumer, packedLight, packedOverlay, boneColor, eggColour);
         }
      }

      poseStack.popPose();
   }

   /**
    * Per-bone tint pass: {@code shell} -> static egg color, {@code colorSpots}
    * -> the entity's {@code EGG_COLOR} data-manager value (safe lookup).
    */
   /// Old `renderRecursively` colour override; returns the ARGB colour of `bone` (and its children).
   int renderRecursively(GeoBone bone, float r, float g, float b, float alpha, @Nullable Vec3i eggColour) {
      String boneName = bone.name();
      if ("shell".equals(boneName)) {
         r = eggColor.getRed() / 255.0F;
         g = eggColor.getGreen() / 255.0F;
         b = eggColor.getBlue() / 255.0F;
      }

      if ("colorSpots".equals(boneName) && eggColour != null) {
         Vec3i eggColor = eggColour;
         r = eggColor.getX() / 255.0F;
         g = eggColor.getY() / 255.0F;
         b = eggColor.getZ() / 255.0F;
      }

      return ARGB.colorFromFloat(alpha, r, g, b);
   }

   /// Render state of the egg (GeckoLib's mixin supplies the [GeoRenderState] data at runtime).
   public static class PortEggState extends LivingEntityRenderState implements GeoRenderState {
      @Nullable
      public Vec3i portColour;
   }
}
