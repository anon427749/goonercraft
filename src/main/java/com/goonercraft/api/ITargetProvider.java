package com.goonercraft.api;

import com.goonercraft.entity.BaseGirlEntity;
import net.minecraft.world.phys.Vec3;

@FunctionalInterface
/**
 * Provides a target entity (used by scene targeting helpers).
 */
public interface ITargetProvider {
   Vec3 getTargetPosition(BaseGirlEntity girl);
}
