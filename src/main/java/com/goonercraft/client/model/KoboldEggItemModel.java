package com.goonercraft.client.model;

import com.goonercraft.compat.PortIds;
import com.goonercraft.item.KoboldEggItem;
import net.minecraft.resources.Identifier;

/**
 * Geckolib model for the kobold egg item (held stack; geo/texture/animation
 * locations only).
 */
public class KoboldEggItemModel extends GirlModelBase<KoboldEggItem> {
   @Override
   public Identifier getModelLocation(KoboldEggItem item) { return PortIds.of("goonercraft", "geo/kobold/koboldegg.geo.json"); }

   @Override
   public Identifier getTextureLocation(KoboldEggItem item) {
      return PortIds.of("goonercraft", "textures/entity/kobold/koboldegg.png");
   }

   @Override
   public Identifier getAnimationFileLocation(KoboldEggItem item) {
      return PortIds.of("goonercraft", "animations/kobold/egg.animation.json");
   }
}
