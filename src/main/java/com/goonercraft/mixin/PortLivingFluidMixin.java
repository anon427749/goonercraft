package com.goonercraft.mixin;

import com.goonercraft.client.fluid.ModelFluid;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.model.EntityModel;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/// Cum on every vanilla style living thing ([ModelFluid]): when its render state is marked (fluid on it or near it,
/// [ModelFluid#tag]), while it is drawn (the pose stack still at its model's root, right before the pop) its cube faces
/// are captured and its clinging drops and stains drawn with them. Nothing else for the rest.
@Mixin(LivingEntityRenderer.class)
public abstract class PortLivingFluidMixin {
   @Shadow
   protected EntityModel<?> model;

   @Inject(method = "submit(Lnet/minecraft/client/renderer/entity/state/LivingEntityRenderState;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;Lnet/minecraft/client/renderer/state/level/CameraRenderState;)V",
      at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/vertex/PoseStack;popPose()V", ordinal = 0))
   private void goonercraft$fluidCapture(LivingEntityRenderState state, PoseStack poseStack, SubmitNodeCollector collector, CameraRenderState camera,
      CallbackInfo ci) {
      ModelFluid.capture(state, this.model, poseStack, collector);
   }
}
