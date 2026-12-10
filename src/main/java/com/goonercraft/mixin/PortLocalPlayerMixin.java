package com.goonercraft.mixin;

import com.goonercraft.util.GirlBedInteraction;
import net.minecraft.client.player.LocalPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/// Replaces 1.12's cancellable `PlayerSPPushOutOfBlocksEvent`, which NeoForge 26.3 no longer has.
@Mixin(LocalPlayer.class)
public abstract class PortLocalPlayerMixin {
   @Inject(method = "moveTowardsClosestSpace", at = @At("HEAD"), cancellable = true)
   private void portSkipPushOut(double x, double z, CallbackInfo ci) {
      if (GirlBedInteraction.onPushOutOfBlocks((LocalPlayer)(Object)this)) {
         ci.cancel();
      }
   }
}
