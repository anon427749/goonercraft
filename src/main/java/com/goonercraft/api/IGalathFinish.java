package com.goonercraft.api;

import com.goonercraft.entity.GalathEntity;

@FunctionalInterface
/**
 * Callback fired when a galath scene/fight finishes.
 */
public interface IGalathFinish {
   void finish(GalathEntity galath);
}
