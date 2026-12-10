package com.goonercraft.client.model;

import com.goonercraft.entity.anim.PortEntityModelData;
import com.goonercraft.entity.anim.PortAnimationEvent;
import com.goonercraft.compat.PortIds;
import com.goonercraft.entity.BaseGirlEntity;
import com.goonercraft.entity.Action;
import net.minecraft.resources.Identifier;

/**
 * Geckolib model for the bee NPC: bee geo (nude/armored variants) with a
 * chest-bone visibility toggle driven by the current animation name, plus the
 * standard head-look and armor/nude bone groups.
 */
public class BeeNpcModel extends GirlModel<BaseGirlEntity> {
   @Override
   protected Identifier[] getModelLocations() {
      return new Identifier[]{PortIds.of("goonercraft", "geo/bee/bee.geo.json"), PortIds.of("goonercraft", "geo/bee/armored.geo.json")};
   }

   @Override
   public Identifier getTextureLocation(BaseGirlEntity entity) {
      return PortIds.of("goonercraft", "textures/entity/bee/bee.png");
   }

   @Override
   public Identifier getAnimationFileLocation(BaseGirlEntity entity) {
      return PortIds.of("goonercraft", "animations/bee/bee.animation.json");
   }

   /**
    * Hides the {@code chest} bone unless the movement controller's current
    * animation is a chest animation (e.g. the chest-opening scene).
    */
   @Override
   public void setLivingAnimations(BaseGirlEntity entity, Integer uniqueID, PortAnimationEvent event) {
      super.setLivingAnimations(entity, uniqueID, event);
      GirlAnimationProcessor<BaseGirlEntity> processor = this.getAnimationProcessor();
      PortBone chestBone = processor.getBone("chest");
      if (chestBone != null) {
         chestBone.setHidden(entity.movementController.getCurrentAnimation() == null || !entity.movementController.getCurrentAnimation().animationName.contains("chest"));
      }
   }

   @Override
   protected void handleAnimationEvent(BaseGirlEntity entity, GirlAnimationProcessor<BaseGirlEntity> processor, PortAnimationEvent event) {
      if ((entity.getCurrentAction() == Action.NULL || entity.getCurrentAction() == Action.ATTACK || entity.getCurrentAction() == Action.BOW)
         && com.goonercraft.entity.BaseGirlEntity.POSE_OVERRIDE.apply(entity) == null) {
         PortEntityModelData modelData = (PortEntityModelData) event.getExtraDataOfType(PortEntityModelData.class).get(0);
         PortBone neckBone = processor.getBone("neck");
         if (neckBone != null) {
            neckBone.setRotationY(modelData.netHeadYaw * 0.5F * (float) (Math.PI / 180.0));
         }
         PortBone headBone = processor.getBone("head");
         if (headBone != null) {
            headBone.setRotationY(modelData.netHeadYaw * (float) (Math.PI / 180.0));
            headBone.setRotationX(1.0F + modelData.headPitch * (float) (Math.PI / 180.0));
         }
         PortBone bodyBone = processor.getBone("body");
         if (bodyBone == null) bodyBone = processor.getBone("dd");
         if (bodyBone != null) {
            bodyBone.setRotationY(0.0F);
         }
      }
   }

   @Override
   public String[] HeadArmor() {
      return new String[]{"armorHelmet"};
   }

   @Override
   public String[] Attachments() {
      return new String[]{"band", "feeler", "feeler2", "brow", "brow2", "brow3", "brow4"};
   }

   @Override
   public String[] TopArmor() {
      return new String[]{"armorShoulderR", "armorShoulderL", "armorChest", "armorBoobs"};
   }

   @Override
   public String[] Top() {
      return new String[]{"boobsFlesh", "upperBodyL", "upperBodyR"};
   }

   @Override
   public String[] BottomArmor() {
      return new String[]{"armorBootyR", "armorBootyL", "armorPantsLowL", "armorPantsLowR", "armorPantsLowR", "armorPantsUpR", "armorPantsUpL", "armorHip"};
   }

   @Override
   public String[] Bottom() {
      return new String[]{"sideL", "sideR", "fleshL", "fleshR", "vagina", "curvesL", "curvesR", "kneeL", "kneeR"};
   }

   @Override
   public String[] ShoesArmor() {
      return new String[]{"armorShoesL", "armorShoesR"};
   }

}
