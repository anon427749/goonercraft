package com.goonercraft.mixin;

import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/// Dev checks only: the client's clock follows a faster server tick rate too. Vanilla takes the longer of its own 50 ms
/// and the server's tick length (a client slows down with `/tick rate`, it never speeds up), so a scene test at
/// `speed=N` only sped up the server while the test, the animations and the scene steps (all client ticks) stayed at
/// 20 per second. Only while [com.goonercraft.util.DevHooks#fastClock] is set (scene test `speed=N`;
/// a mixin class can't be referenced from other code, so the switch lives there; the dev source set sets it).
@Mixin(Minecraft.class)
public abstract class PortFastClockMixin {
   @Inject(method = "getTickTargetMillis", at = @At("HEAD"), cancellable = true)
   private void portFastClock(float defaultMillis, CallbackInfoReturnable<Float> cir) {
      Minecraft mc = (Minecraft)(Object)this;
      if (com.goonercraft.util.DevHooks.fastClock && mc.level != null && mc.level.tickRateManager().runsNormally()) {
         cir.setReturnValue(mc.level.tickRateManager().millisecondsPerTick());
      }
   }
}
