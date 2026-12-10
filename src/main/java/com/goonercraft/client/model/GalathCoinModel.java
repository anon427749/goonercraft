package com.goonercraft.client.model;

import com.goonercraft.compat.PortIds;
import com.goonercraft.item.GalathCoinItem;
import net.minecraft.resources.Identifier;

/**
 * Geckolib model for the Galath coin item (geo/texture/animation locations
 * only; the render animations live in {@code GalathCoinRenderer}).
 */
public class GalathCoinModel extends GirlModelBase<GalathCoinItem> {
   @Override
   public Identifier getModelLocation(GalathCoinItem item) { return PortIds.of("goonercraft", "geo/galath/galath_coin.geo.json"); }

   @Override
   public Identifier getTextureLocation(GalathCoinItem item) {
      return PortIds.of("goonercraft", "textures/items/galath_coin/galath_coin.png");
   }

   @Override
   public Identifier getAnimationFileLocation(GalathCoinItem item) {
      return PortIds.of("goonercraft", "animations/galath/galath_coin.animation.json");
   }
}
