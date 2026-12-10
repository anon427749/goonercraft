package com.goonercraft.util;

import com.goonercraft.entity.GalathEntity;

@FunctionalInterface
/**
 * Executable action hook for galath AI states.
 */
public interface IGalathExecute {
   boolean canExecute(GalathEntity galath);
}
