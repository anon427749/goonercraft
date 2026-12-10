package com.goonercraft.client.model;

import com.goonercraft.compat.PortIds;
import com.goonercraft.item.AmalythCrystalItem;
import net.minecraft.resources.Identifier;

/// Geckolib model of Amalyth's crystal ([AmalythCrystalItem]): geo, texture and animations from
/// `tools/artifact_models.py`.
public class AmalythCrystalModel extends GirlModelBase<AmalythCrystalItem> {
   @Override
   public Identifier getModelLocation(AmalythCrystalItem item) {
      return PortIds.of("goonercraft", "geo/amalyth/amalyth_crystal.geo.json");
   }

   @Override
   public Identifier getTextureLocation(AmalythCrystalItem item) {
      return PortIds.of("goonercraft", "textures/items/amalyth_crystal/amalyth_crystal.png");
   }

   @Override
   public Identifier getAnimationFileLocation(AmalythCrystalItem item) {
      return PortIds.of("goonercraft", "animations/amalyth/amalyth_crystal.animation.json");
   }
}
