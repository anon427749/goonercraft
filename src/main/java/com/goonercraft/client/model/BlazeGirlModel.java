package com.goonercraft.client.model;

import com.goonercraft.entity.anim.PortAnimationEvent;
import com.goonercraft.compat.PortIds;
import com.goonercraft.entity.BaseGirlEntity;
import net.minecraft.resources.Identifier;

/// Geckolib model of the blaze girl ([com.goonercraft.entity.BlazeGirlEntity]): Ellie's rig reshaped
/// (`tools/blaze_model.py`), her own texture and animations (`tools/blaze_texture.py`, `tools/blaze_animations.py`).
/// One geometry for every outfit slot: her outfit is a set of bones shown while she is dressed (outfit index 1),
/// hidden while nude (0, scenes); while dressed her detail bones are hidden instead. Her golden limbs, choker, rods and
/// hair always show.
public class BlazeGirlModel extends GirlModel<BaseGirlEntity> {
   static final String[] OUTFIT = {"blazeTopL", "blazeTopR", "blazeStrings", "blazeBelt"};
   static final String[] DETAILS = {"nipple2", "nipple3", "vagina"};

   @Override
   protected Identifier[] getModelLocations() {
      Identifier model = PortIds.of("goonercraft", "geo/blaze/blaze.geo.json");
      return new Identifier[]{model, model, model};
   }

   @Override
   public Identifier getTextureLocation(BaseGirlEntity entity) {
      return PortIds.of("goonercraft", "textures/entity/blaze/blaze.png");
   }

   @Override
   public Identifier getAnimationFileLocation(BaseGirlEntity entity) {
      return PortIds.of("goonercraft", "animations/blaze/blaze.animation.json");
   }

   @Override
   public void setLivingAnimations(BaseGirlEntity entity, Integer uniqueID, PortAnimationEvent event) {
      super.setLivingAnimations(entity, uniqueID, event);
      boolean dressed = entity.getEntityData().get(BaseGirlEntity.OUTFIT_INDEX) != 0;
      GirlAnimationProcessor<BaseGirlEntity> processor = this.getAnimationProcessor();
      for (String name : OUTFIT) {
         PortBone bone = processor.getBone(name);
         if (bone != null) {
            bone.setHidden(!dressed);
         }
      }

      for (String name : DETAILS) {
         PortBone bone = processor.getBone(name);
         if (bone != null) {
            bone.setHidden(dressed);
         }
      }

      PortJiggle.apply(entity, processor);   // chest and butt bounce with the body's motion
   }
}
