package com.goonercraft.mixin;

import com.goonercraft.client.genderfluid.GenderFluidClient;
import net.minecraft.client.Camera;
import net.minecraft.client.DeltaTracker;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/// The camera of a player who is a girl (Gender Fluid) in one of her scenes: at her eyes, looking where
/// [GenderFluidClient#cameraOverride] says, set after the vanilla camera update (moving his body for it fought the
/// server's and the client's own position updates: the camera stayed at his body).
@Mixin(Camera.class)
public abstract class PortCameraMixin {
   @Shadow
   protected abstract void setPosition(Vec3 position);

   @Shadow
   protected abstract void setRotation(float yRot, float xRot);

   @Inject(method = "update", at = @At("TAIL"))
   private void portGirlEyes(DeltaTracker deltaTracker, CallbackInfo ci) {
      Object[] paint = com.goonercraft.client.paint.PaintClient.camera();   // the marker's drawing mode: circling her
      if (paint != null) {
         this.setPosition((Vec3)paint[0]);
         this.setRotation((Float)paint[1], (Float)paint[2]);
         return;
      }

      GenderFluidClient.CameraShot shot = GenderFluidClient.cameraOverride();
      if (shot != null) {
         this.setPosition(shot.eye());
         this.setRotation(shot.yaw(), shot.pitch());
         return;
      }

      Object[] scene = com.goonercraft.client.SceneCamera.camera(deltaTracker.getGameTimeDeltaPartialTick(false));   // F5 in a scene
      if (scene != null) {
         this.setPosition((Vec3)scene[0]);
         this.setRotation((Float)scene[1], (Float)scene[2]);
      }
   }
}
