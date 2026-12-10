package com.goonercraft.mixin;

import net.minecraft.world.entity.WalkAnimationState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/// A walk animation state copied as it is: a player's girl body (Gender Fluid) walks with his own steps, not with the
/// stutter her lagging position gave her ([com.goonercraft.client.genderfluid.GenderFluidClient]).
@Mixin(WalkAnimationState.class)
public interface PortWalkAnimationAccessor {
   @Accessor("speedOld")
   float portSpeedOld();

   @Accessor("speedOld")
   void portSetSpeedOld(float value);

   @Accessor("speed")
   float portSpeed();

   @Accessor("speed")
   void portSetSpeed(float value);

   @Accessor("position")
   float portPosition();

   @Accessor("position")
   void portSetPosition(float value);
}
