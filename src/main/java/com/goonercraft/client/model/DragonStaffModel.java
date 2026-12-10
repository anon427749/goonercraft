package com.goonercraft.client.model;

import com.goonercraft.compat.PortIds;
import com.goonercraft.item.DragonStaffItem;
import net.minecraft.resources.Identifier;

/**
 * Geckolib model for the dragon staff item (geo/texture/animation locations
 * only).
 */
public class DragonStaffModel extends GirlModelBase<DragonStaffItem> {
   @Override
   public Identifier getModelLocation(DragonStaffItem item) { return PortIds.of("goonercraft", "geo/kobold/staff.geo.json"); }

   @Override
   public Identifier getTextureLocation(DragonStaffItem item) {
      return PortIds.of("goonercraft", "textures/entity/kobold/staff.png");
   }

   @Override
   public Identifier getAnimationFileLocation(DragonStaffItem item) {
      return PortIds.of("goonercraft", "animations/kobold/staff.animation.json");
   }
}
