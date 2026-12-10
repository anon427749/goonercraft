package com.goonercraft.client.model;

import com.goonercraft.compat.PortIds;
import com.goonercraft.entity.BaseGirlEntity;
import net.minecraft.resources.Identifier;

/**
 * Geckolib model for the Allie NPC: three outfit geo variants (nude, armored,
 * nude-2) with the shared Allie texture and the standard armor/nude bone
 * groups.
 */
public class AllieNpcModel extends GirlModel<BaseGirlEntity> {
   @Override
   protected Identifier[] getModelLocations() {
      return new Identifier[]{
         PortIds.of("goonercraft", "geo/allie/allie.geo.json"),
         PortIds.of("goonercraft", "geo/allie/armored.geo.json"),
         PortIds.of("goonercraft", "geo/allie/allie.geo.json")
      };
   }

   @Override
   public Identifier getTextureLocation(BaseGirlEntity entity) {
      return PortIds.of("goonercraft", "textures/entity/allie/allie.png");
   }

   @Override
   public Identifier getAnimationFileLocation(BaseGirlEntity entity) {
      return PortIds.of("goonercraft", "animations/allie/allie.animation.json");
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
      return new String[]{"boobsFlesh", "clothes", "clothesR", "clothesL"};
   }

}
