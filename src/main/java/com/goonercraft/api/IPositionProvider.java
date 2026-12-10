package com.goonercraft.api;

import com.goonercraft.entity.BaseGirlEntity;
import net.minecraft.world.phys.Vec3;

@FunctionalInterface
/**
 * Provides a Vec3d position (used by scene positioning helpers).
 */
public interface IPositionProvider {
   Vec3 getPosition(BaseGirlEntity girl);
}
