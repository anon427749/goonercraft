package com.goonercraft.api;

import com.goonercraft.entity.GalathEntity;

@FunctionalInterface
/**
 * Callback fired when a galath scene/fight starts.
 */
public interface IGalathStart {
   void start(GalathEntity galath);
}
