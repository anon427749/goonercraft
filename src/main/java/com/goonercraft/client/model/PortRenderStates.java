package com.goonercraft.client.model;

import com.goonercraft.client.renderer.PortGeoEntityState;
import com.goonercraft.entity.anim.PortAnimationEvent;
import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;

/// The client side of [PortAnimationEvent]: reads the living / girl render state into the event's model data.
/// Installed by `ClientProxy` at mod construction.
public final class PortRenderStates {
   private PortRenderStates() {
   }

   public static void install() {
      PortAnimationEvent.stateReader = (renderState, data) -> {
         if (renderState instanceof LivingEntityRenderState living) {
            data.isChild = living.isBaby;
            data.netHeadYaw = -living.yRot;
            data.headPitch = -living.xRot;
            data.limbSwing = living.walkAnimationPos;
            data.limbSwingAmount = Math.min(living.walkAnimationSpeed, 1.0F);
         }

         if (renderState instanceof PortGeoEntityState state) {
            data.isSitting = state.portSitting;
         }
      };
   }
}
