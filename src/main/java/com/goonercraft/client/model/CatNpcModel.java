package com.goonercraft.client.model;

import com.goonercraft.entity.BaseGirlEntity;
import com.goonercraft.compat.PortIds;
import net.minecraft.resources.Identifier;

/**
 * Geckolib model for the cat NPC: cat geo (both outfit slots map to the same
 * file), shared texture, standard armor/nude bone groups.
 */
public class CatNpcModel extends GirlModel<BaseGirlEntity> {
   @Override
   protected Identifier[] getModelLocations() {
      return new Identifier[]{PortIds.of("goonercraft", "geo/cat/cat.geo.json"), PortIds.of("goonercraft", "geo/cat/cat.geo.json")};
   }

   @Override
   public Identifier getTextureLocation(BaseGirlEntity entity) {
      return PortIds.of("goonercraft", "textures/entity/cat/cat.png");
   }

   @Override
   public Identifier getAnimationFileLocation(BaseGirlEntity entity) { return PortIds.of("goonercraft", "animations/cat/cat.animation.json");
   }

   @Override
   public String[] HeadArmor() {
      return new String[]{"armorHelmet"};
   }

   @Override
   public String[] TopArmor() {
      return new String[]{"armorShoulderR", "armorShoulderL", "armorChest", "armorBoobs"};
   }

   @Override
   public String[] Top() {
      return new String[]{"boobsFlesh", "cloth"};
   }

   @Override
   public String[] BottomArmor() {
      return new String[]{"armorBootyR", "armorBootyL", "armorPantsLowL", "armorPantsLowR", "armorPantsLowR", "armorPantsUpR", "armorPantsUpL", "armorHip"};
   }

   @Override
   public String[] Bottom() {
      return new String[]{"fleshL", "fleshR", "vagina", "curvesL", "curvesR", "kneeL", "kneeR", "cloth"};
   }

   @Override
   public String[] ShoesArmor() {
      return new String[]{"armorShoesL", "armorShoesR"};
   }
}
