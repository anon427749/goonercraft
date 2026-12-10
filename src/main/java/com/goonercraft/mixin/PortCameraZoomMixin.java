package com.goonercraft.mixin;

import net.minecraft.client.Camera;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/// The third person camera's distance scaled by the mouse wheel during scenes ([com.goonercraft.client.SceneZoom]).
@Mixin(Camera.class)
public abstract class PortCameraZoomMixin {
   @ModifyVariable(method = "getMaxZoom", at = @At("HEAD"), argsOnly = true)
   private float portSceneZoom(float distance) {
      return com.goonercraft.client.SceneZoom.distance(distance);
   }
}
