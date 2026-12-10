package com.goonercraft.util;

import com.goonercraft.entity.GalathEntity;

@FunctionalInterface
/**
 * Per-tick update hook for galath AI states.
 */
public interface IGalathUpdate {
   boolean update(GalathEntity galath);
}
