package com.goonercraft.client.model;

import com.goonercraft.entity.anim.PortAnimationEvent;
import com.goonercraft.compat.PortIds;
import com.goonercraft.entity.BaseGirlEntity;
import com.goonercraft.entity.Action;
import java.util.Arrays;
import net.minecraft.resources.Identifier;
import org.joml.Vector3f;

/**
 * Geckolib model for the slime NPC: three outfit geo variants (nude, armored,
 * dressed) plus the bed-scene slime body — the {@code bedSlime}/
 * {@code bedSlimeLayer} bones are only visible during the doggy bed actions —
 * and a hat bone that mirrors the head's pose for plain NPCs.
 */
public class SlimeNpcModel extends GirlModel<BaseGirlEntity> {
   Action[] bedSlimeActions = new Action[]{Action.STARTDOGGY, Action.DOGGYCUM, Action.DOGGYSLOW, Action.DOGGYFAST, Action.DOGGYCUM, Action.DOGGYSTART, Action.WAITDOGGY};

   @Override
   protected Identifier[] getModelLocations() {
      return new Identifier[]{
         PortIds.of("goonercraft", "geo/slime/nude.geo.json"),
         PortIds.of("goonercraft", "geo/slime/armored.geo.json"),
         PortIds.of("goonercraft", "geo/slime/dressed.geo.json")
      };
   }

   @Override
   public Identifier getTextureLocation(BaseGirlEntity entity) {
      return PortIds.of("goonercraft", "textures/entity/slime/slime.png");
   }

   @Override
   public Identifier getAnimationFileLocation(BaseGirlEntity entity) {
      return PortIds.of("goonercraft", "animations/slime/slime.animation.json");
   }

   /**
    * Toggles the bed-slime bones by action (visible only for the doggy bed
    * actions) and copies the head pose onto the hat bone for plain NPCs.
    */
   @Override
   public void setLivingAnimations(BaseGirlEntity entity, Integer uniqueID, PortAnimationEvent event) {
      super.setLivingAnimations(entity, uniqueID, event);
      GirlAnimationProcessor<BaseGirlEntity> processor = this.getAnimationProcessor();
      if (processor.getBone("bedSlime") != null && processor.getBone("bedSlimeLayer") != null) {
         processor.getBone("bedSlime").setHidden(!Arrays.asList(this.bedSlimeActions).contains(entity.getCurrentAction()));
         processor.getBone("bedSlimeLayer").setHidden(!Arrays.asList(this.bedSlimeActions).contains(entity.getCurrentAction()));
      }

      if (this.hatCopiesHead()) {
         this.applyBoneName(new String[]{"head"}, "hat");
      }
   }

   /// The slime's hat is not a child of the head, so the head's own pose is copied onto it. Models whose hat hangs
   /// under the head (the snow girl) return false - the copy would turn it twice.
   protected boolean hatCopiesHead() {
      return true;
   }

   /**
    * Sums the named bones' rotations/positions into the target bone — used to
    * bind the hat to the head's current pose.
    */
   void applyBoneName(String[] boneNames, String targetBoneName) {
      GirlAnimationProcessor<BaseGirlEntity> processor = this.getAnimationProcessor();
      PortBone targetBone = processor.getBone(targetBoneName);
      PortBone[] sourceBones = new PortBone[boneNames.length];

      for (int i = 0; i < sourceBones.length; i++) {
         sourceBones[i] = processor.getBone(boneNames[i]);
      }

      Vector3f rotationSum = new Vector3f(0.0F, 0.0F, 0.0F);
      Vector3f positionSum = new Vector3f(0.0F, 0.0F, 0.0F);

      for (PortBone bone : sourceBones) {
         rotationSum.add(new Vector3f(bone.getRotationX(), bone.getRotationY(), bone.getRotationZ()));
         positionSum.add(new Vector3f(bone.getPositionX(), bone.getPositionY(), bone.getPositionZ()));
      }

      targetBone.setRotationX(rotationSum.x);
      targetBone.setRotationY(rotationSum.y);
      targetBone.setRotationZ(rotationSum.z);
      targetBone.setPositionX(positionSum.x);
      targetBone.setPositionY(positionSum.y);
      targetBone.setPositionZ(positionSum.z);
      targetBone.setPositionZ(positionSum.z);
   }

   @Override
   public String[] HeadArmor() {
      return new String[]{"armorHelmet"};
   }

   @Override
   public String[] Attachments() {
      return new String[]{"bigblob"};
   }

   @Override
   public String[] TopArmor() {
      return new String[]{"armorShoulderR", "armorShoulderL", "armorChest", "armorBoobs"};
   }

   @Override
   public String[] Top() {
      return new String[]{"boobsFlesh", "upperBodyL", "upperBodyR", "cloth"};
   }

   @Override
   public String[] BottomArmor() {
      return new String[]{"armorBootyR", "armorBootyL", "armorPantsLowL", "armorPantsLowR", "armorPantsLowR", "armorPantsUpR", "armorPantsUpL", "armorHip"};
   }

   @Override
   public String[] Bottom() {
      return new String[]{"fleshL", "fleshR", "vagina", "curvesL", "curvesR", "kneeL", "kneeR"};
   }

   @Override
   public String[] ShoesArmor() {
      return new String[]{"armorShoesL", "armorShoesR"};
   }

}
