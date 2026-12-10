package com.goonercraft.client.model;

import com.goonercraft.compat.PortIds;
import com.goonercraft.item.WinchesterItem;
import net.minecraft.resources.Identifier;

/**
 * Geckolib model for the Winchester summoning item (geo/texture/animation
 * locations only).
 */
public class SummonItemModel extends GirlModelBase<WinchesterItem> {
   @Override
   public Identifier getModelLocation(WinchesterItem item) { return PortIds.of("goonercraft", "geo/west/winchester.geo.json"); }

   @Override
   public Identifier getTextureLocation(WinchesterItem item) {
      return PortIds.of("goonercraft", "textures/items/winchester/winchester.png");
   }

   @Override
   public Identifier getAnimationFileLocation(WinchesterItem item) {
      return PortIds.of("goonercraft", "animations/west/winchester.animation.json");
   }
}
