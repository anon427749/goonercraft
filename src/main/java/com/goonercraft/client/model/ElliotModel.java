package com.goonercraft.client.model;

import com.goonercraft.compat.PortIds;
import com.goonercraft.entity.BaseGirlEntity;
import com.goonercraft.entity.ElliotEntity;
import net.minecraft.resources.Identifier;

/// Elliot's model: Jenny's rig in A2's Elliot packs (tools/elliot_import.py), one nude and one dressed model and a skin
/// per look ([ElliotEntity#LOOK]: `geo/elliot/<look>nude|dressed.geo.json`, `textures/entity/elliot/<look>.png`), his
/// one animation file for all of them. Jenny's armor and outfit bone groups (his models keep her bone names).
public class ElliotModel extends GirlModel<BaseGirlEntity> {
   private static final Identifier[][] MODELS = new Identifier[ElliotEntity.LOOKS.length][];
   private static final Identifier[] TEXTURES = new Identifier[ElliotEntity.LOOKS.length];

   static {
      for (int i = 0; i < ElliotEntity.LOOKS.length; i++) {
         String look = ElliotEntity.LOOKS[i];
         MODELS[i] = new Identifier[]{PortIds.of("goonercraft", "geo/elliot/" + look + "nude.geo.json"),
            PortIds.of("goonercraft", "geo/elliot/" + look + "dressed.geo.json")};
         TEXTURES[i] = PortIds.of("goonercraft", "textures/entity/elliot/" + look + ".png");
      }
   }

   static int look(BaseGirlEntity entity) {
      return entity instanceof ElliotEntity elliot ? elliot.look() : 0;
   }

   @Override
   protected Identifier[] getModelLocations() {
      return MODELS[0];
   }

   /// His look's model, nude or dressed (`OUTFIT_INDEX`, as [GirlModel#getSexWorldTexture]).
   @Override
   public Identifier getModelLocation(BaseGirlEntity entity) {
      Identifier[] models = MODELS[look(entity)];
      int outfit = entity == null ? 0 : entity.getDataManager().get(BaseGirlEntity.OUTFIT_INDEX);
      return models[outfit >= 0 && outfit < models.length ? outfit : 0];
   }

   @Override
   public Identifier getTextureLocation(BaseGirlEntity entity) {
      return TEXTURES[look(entity)];
   }

   @Override
   public Identifier getAnimationFileLocation(BaseGirlEntity entity) {
      return PortIds.of("goonercraft", "animations/elliot/elliot.animation.json");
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
   public String[] BottomArmor() {
      return new String[]{"armorBootyR", "armorBootyL", "armorPantsLowL", "armorPantsLowR", "armorPantsUpR", "armorPantsUpL", "armorHip"};
   }

   @Override
   public String[] ShoesArmor() {
      return new String[]{"armorShoesL", "armorShoesR"};
   }
}
