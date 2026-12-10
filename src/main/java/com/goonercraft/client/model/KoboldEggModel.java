package com.goonercraft.client.model;

import com.goonercraft.compat.PortIds;
import com.goonercraft.entity.KoboldEggEntity;
import net.minecraft.resources.Identifier;

/**
 * Geckolib model for the kobold egg entity (thrown/spawned; geo/texture/
 * animation locations only).
 */
public class KoboldEggModel extends GirlModelBase<KoboldEggEntity> {
   @Override
   public Identifier getModelLocation(KoboldEggEntity egg) { return PortIds.of("goonercraft", "geo/kobold/koboldegg.geo.json"); }

   @Override
   public Identifier getTextureLocation(KoboldEggEntity egg) {
      return PortIds.of("goonercraft", "textures/entity/kobold/koboldegg.png");
   }

   @Override
   public Identifier getAnimationFileLocation(KoboldEggEntity egg) {
      return PortIds.of("goonercraft", "animations/kobold/egg.animation.json");
   }
}
