package com.goonercraft.mixin;

import net.minecraft.client.sounds.SoundEngine;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/// Test clients only ([com.goonercraft.util.DevHooks#quietSound], set by the dev source set): the sound engine never
/// reloads for a changed audio device. On a PC whose default device keeps "changing" (a remote desktop session) the
/// engine tried to restart several times a second, every try failing and stalling the client thread, which threw the
/// tests' timing off. Test clients are muted anyway; a player's game is untouched.
@Mixin(SoundEngine.class)
public abstract class PortQuietSoundMixin {
   @Inject(method = "shouldChangeDevice", at = @At("HEAD"), cancellable = true)
   private void portNoDeviceReload(CallbackInfoReturnable<Boolean> cir) {
      if (com.goonercraft.util.DevHooks.quietSound) {
         cir.setReturnValue(false);
      }
   }
}
