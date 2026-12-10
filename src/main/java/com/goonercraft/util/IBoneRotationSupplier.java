package com.goonercraft.util;

import com.goonercraft.entity.BaseGirlEntity;

@FunctionalInterface
/**
 * Supplies a bone rotation value (render-time hook for bone animation).
 */
public interface IBoneRotationSupplier {
   float getRotation(BaseGirlEntity girl);
}
