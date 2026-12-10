package com.goonercraft.client.model;

import com.goonercraft.entity.anim.PortEntityModelData;
import com.goonercraft.entity.anim.PortAnimationEvent;
import com.goonercraft.entity.anim.GirlAnimationController;
import com.goonercraft.compat.PortIds;
import com.goonercraft.entity.AbstractNpcOnlyEntity;
import com.goonercraft.entity.BaseGirlEntity;
import com.goonercraft.entity.KoboldEntity;
import com.goonercraft.entity.api.IKobold;
import com.goonercraft.entity.Action;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;

/**
 * Geckolib model for the kobold NPC: kobold geo (nude/armored variants) whose
 * per-frame pass applies the owner's model code — horn variants (up/down),
 * boob/eye scales, freckle variants, backpack/tailpack pose, crown/egg
 * visibility — plus action-specific body positioning during the
 * blowjob/anal/mating-press scenes (transition-time interpolation) and a
 * tongue bone shown only for blowjob actions.
 * <p>
 * <b>Pitfall:</b> the scene body offsets in {@link #handleSwingAnimation}
 * depend on the action controller being in {@code Transitioning} state and
 * the {@code KOBOLD_SIZE} data value (0.25 - value); changing either breaks the scene
 * positioning.
 */
public class KoboldNpcModel extends GirlModel<BaseGirlEntity> {
   static final float swingProgress = 1.2F;
   static final float legSwing = 1.0F;

   @Override
   protected Identifier[] getModelLocations() {
      return new Identifier[]{
         PortIds.of("goonercraft", "geo/kobold/kobold.geo.json"), PortIds.of("goonercraft", "geo/kobold/armored.geo.json")
      };
   }

   @Override
   public Identifier getTextureLocation(BaseGirlEntity entity) {
      return PortIds.of("goonercraft", "textures/entity/kobold/kobold.png");
   }

   @Override
   public Identifier getAnimationFileLocation(BaseGirlEntity entity) {
      return PortIds.of("goonercraft", "animations/kobold/kobold.animation.json");
   }

   /**
    * Per-frame pass: crown/egg visibility (real kobolds only), model-code
    * part application (horns, scales, freckles, packs, colors), tongue
    * visibility by action, then the scene swing animation. Skipped in the
    * {@link SexWorldClient} preload world.
    */
   @Override
   public void setLivingAnimations(BaseGirlEntity entity, Integer uniqueID, PortAnimationEvent event) {
      super.setLivingAnimations(entity, uniqueID, event);
      {
         GirlAnimationProcessor<BaseGirlEntity> processor = this.getAnimationProcessor();
         if (!entity.isLocallyRegistered() && entity instanceof KoboldEntity) {
            processor.getBone("crown").setHidden(!(Boolean)entity.getDataManager().get(KoboldEntity.IS_TRIBE_LEADER));
            processor.getBone("egg").setHidden(!((KoboldEntity)entity).isRenderEgg);
         } else {
            processor.getBone("crown").setHidden(true);
            processor.getBone("egg").setHidden(true);
         }

         String[] modelCodeParts = AbstractNpcOnlyEntity.getModelCodeParts(entity);
         this.getHornsUp(processor, modelCodeParts[0]);
         this.getHornsDown(processor, modelCodeParts[1]);
         this.setBoneRotationMulti(processor, modelCodeParts[2], 0.75F, 1.35F, "boobL", "boobR", "armorBoobs");
         this.setBoneRotationMulti(processor, modelCodeParts[3], 1.0F, 1.2F, "eyeL", "eyeR");
         this.setBoneRotation(processor, modelCodeParts[3], 1.0F, 1.2F);
         this.getBoneData(processor, modelCodeParts[4]);
         this.parseBoneColor(processor, modelCodeParts[5]);
         this.updateBonePose(entity, processor, modelCodeParts[6]);
         switch (entity.getCurrentAction()) {
            case STARTBLOWJOB:
            case SUCKBLOWJOB_BLINK:
            case THRUSTBLOWJOB:
            case CUMBLOWJOB:
               processor.getBone("tounge").setHidden(false);
               break;
            default:
               processor.getBone("tounge").setHidden(true);
         }

         this.handleSwingAnimation(entity, processor);
      }
   }

   /**
    * Scene body positioning while the controller transitions into a scene
    * action: blowjob actions drive the body forward (positionZ), anal actions
    * lower+shift it, mating-press actions raise it — all interpolated from
    * the {@code KOBOLD_SIZE} transition value. See class javadoc pitfall.
    */
   void handleSwingAnimation(BaseGirlEntity entity, GirlAnimationProcessor<BaseGirlEntity> processor) {
      if (entity.actionController.getAnimationState() == GirlAnimationController.PortAnimationState.Transitioning) {
         float transitionValue = KoboldEntity.portSizeOf(entity);
         transitionValue = 0.25F - transitionValue;
         switch (entity.getCurrentAction()) {
            case SUCKBLOWJOB_BLINK:
            case THRUSTBLOWJOB:
            case CUMBLOWJOB:
               PortBone blowjobBodyBone = processor.getBone("body");
               blowjobBodyBone.setPositionZ(11.43F + transitionValue * -7.0F);
               return;
            case KOBOLD_ANAL_SLOW:
            case ANAL_FAST:
            case ANAL_CUM:
            case ANAL_START:
               PortBone analBodyBone = processor.getBone("body");
               analBodyBone.setPositionX(1.78F + transitionValue * -1.5F);
               analBodyBone.setPositionY(13.07F + transitionValue * -11.0F);
               analBodyBone.setPositionZ(2.05F + transitionValue * -8.0F);
               return;
            case MATING_PRESS_CUM:
            case MATING_PRESS_HARD:
            case MATING_PRESS_SOFT:
            case MATING_PRESS_START:
               PortBone matingBodyBone = processor.getBone("body");
               matingBodyBone.setPositionX(0.0F);
               matingBodyBone.setPositionY(2.85F);
               matingBodyBone.setPositionZ(-7.0F + transitionValue * 4.7F);
               return;
         }
      }
   }

   /**
    * Backpack/tailpack pose from the model code (0..3 combinations of
    * visible/hidden), with the backpack forced visible during PAYMENT.
    */
   void updateBonePose(BaseGirlEntity entity, GirlAnimationProcessor<BaseGirlEntity> processor, String modelCode) {
      int poseValue = Integer.parseInt(modelCode);
      PortBone backpackBone = processor.getBone("backpack");
      PortBone tailpackBone = processor.getBone("tailpack");
      switch (poseValue) {
         case 0:
            backpackBone.setHidden(false);
            tailpackBone.setHidden(true);
            break;
         case 1:
            backpackBone.setHidden(false);
            tailpackBone.setHidden(false);
            break;
         case 2:
            backpackBone.setHidden(true);
            tailpackBone.setHidden(false);
            break;
         case 3:
            backpackBone.setHidden(true);
            tailpackBone.setHidden(true);
      }

      if (entity.getCurrentAction() == Action.PAYMENT) {
         backpackBone.setHidden(false);
      }
   }

   /**
    * Freckle-head variant selection from the model code (1 = variant 1 pair,
    * 2 = variant 2 pair, else hidden).
    */
   void parseBoneColor(GirlAnimationProcessor<BaseGirlEntity> processor, String modelCode) {
      int variant = Integer.parseInt(modelCode);
      PortBone frecklesHR1Bone = processor.getBone("frecklesHR1");
      PortBone frecklesHR2Bone = processor.getBone("frecklesHR2");
      PortBone frecklesHL1Bone = processor.getBone("frecklesHL1");
      PortBone frecklesHL2Bone = processor.getBone("frecklesHL2");
      frecklesHL1Bone.setHidden(variant != 1);
      frecklesHR1Bone.setHidden(variant != 1);
      frecklesHL2Bone.setHidden(variant != 2);
      frecklesHR2Bone.setHidden(variant != 2);
   }

   /**
    * Freckle-arm variant selection (same 1/2 semantics as the head variant).
    */
   void getBoneData(GirlAnimationProcessor<BaseGirlEntity> processor, String modelCode) {
      int variant = Integer.parseInt(modelCode);
      PortBone frecklesAR1Bone = processor.getBone("frecklesAR1");
      PortBone frecklesAR2Bone = processor.getBone("frecklesAR2");
      PortBone frecklesAL1Bone = processor.getBone("frecklesAL1");
      PortBone frecklesAL2Bone = processor.getBone("frecklesAL2");
      frecklesAL1Bone.setHidden(variant != 1);
      frecklesAR1Bone.setHidden(variant != 1);
      frecklesAL2Bone.setHidden(variant != 2);
      frecklesAR2Bone.setHidden(variant != 2);
   }

   /**
    * Eye-spacing from the model code: shifts both eyes apart/symmetrically by
    * the normalized value (0..1 lerp between the given bounds minus 1).
    */
   void setBoneRotation(GirlAnimationProcessor<BaseGirlEntity> processor, String modelCode, float min, float max) {
      if (!Minecraft.getInstance().isPaused()) {
         float eyeSpacing = Float.parseFloat(modelCode);
         eyeSpacing /= 100.0F;
         eyeSpacing = min + (max - min) * eyeSpacing - 1.0F;
         PortBone eyeLBone = processor.getBone("eyeL");
         eyeLBone.setPositionX(eyeLBone.getPositionX() + eyeSpacing);
         PortBone eyeRBone = processor.getBone("eyeR");
         eyeRBone.setPositionX(eyeRBone.getPositionX() - eyeSpacing);
      }
   }

   /**
    * Uniform scale for the named bones from the model code (0..1 lerp between
    * the given bounds) — used for boobs and eyes.
    */
   void setBoneRotationMulti(GirlAnimationProcessor<BaseGirlEntity> processor, String modelCode, float min, float max, String... boneNames) {
      float scale = Float.parseFloat(modelCode);
      scale /= 100.0F;
      scale = min + (max - min) * scale;

      for (String boneName : boneNames) {
         PortBone bone = processor.getBone(boneName);
         if (bone != null) {
            bone.setScaleX(scale);
            bone.setScaleY(scale);
            bone.setScaleZ(scale);
         }
      }
   }

   /**
    * Horn part selection: hides every down-horn variant bone and shows the
    * one chosen by the model code.
    */
   void getHornsDown(GirlAnimationProcessor<BaseGirlEntity> processor, String modelCode) {
      List<PortBone> downLeftBones = this.getHornBones(processor, "hornDL");
      List<PortBone> downRightBones = this.getHornBones(processor, "hornDR");
      this.hideAllBones(downLeftBones);
      this.hideAllBones(downRightBones);
      int variant = Integer.parseInt(modelCode);
      processor.getBone("hornDL" + variant).setHidden(false);
      processor.getBone("hornDR" + variant).setHidden(false);
   }

   /**
    * Up-horn variant selection (mirror of {@link #getHornsDown}).
    */
   void getHornsUp(GirlAnimationProcessor<BaseGirlEntity> processor, String modelCode) {
      List<PortBone> upLeftBones = this.getHornBones(processor, "hornUL");
      List<PortBone> upRightBones = this.getHornBones(processor, "hornUR");
      this.hideAllBones(upLeftBones);
      this.hideAllBones(upRightBones);
      int variant = Integer.parseInt(modelCode);
      processor.getBone("hornUL" + variant).setHidden(false);
      processor.getBone("hornUR" + variant).setHidden(false);
   }

   /**
    * Collects all bones sharing the given prefix (numbered suffixes until a
    * null bone) — used for the horn variants.
    */
   List<PortBone> getHornBones(GirlAnimationProcessor<BaseGirlEntity> processor, String prefix) {
      ArrayList<PortBone> bones = new ArrayList<>();
      int i = 0;

      while (true) {
         PortBone bone = processor.getBone(prefix + i);
         if (bone == null) {
            return bones;
         }

         bones.add(bone);
         i++;
      }
   }

   void hideAllBones(List<PortBone> bones) {
      for (PortBone bone : bones) {
         bone.setHidden(true);
      }
   }

   /**
    * Head-look for the idle action, skipped while the kobold is blocked by a
    * ceiling or on an unstable surface (the scene poses take over).
    */
   @Override
   protected void handleAnimationEvent(BaseGirlEntity entity, GirlAnimationProcessor<BaseGirlEntity> processor, PortAnimationEvent event) {
      {
         switch (entity.getCurrentAction()) {
            case NULL:
               if (Math.abs(entity.xo - entity.getX()) + Math.abs(entity.zo - entity.getZ()) < 0.0
                  || entity.onGround() && Math.abs(Math.abs(entity.yo) - Math.abs(entity.getY())) > 0.1F
                  || !((IKobold)entity).isBlockedByCeiling()) {
                  PortEntityModelData modelData = (PortEntityModelData) event.getExtraDataOfType(PortEntityModelData.class).get(0);
                  PortBone headBone = processor.getBone("head");
                  headBone.setRotationY(modelData.netHeadYaw * (float) (Math.PI / 180.0));
                  headBone.setRotationX(modelData.headPitch * (float) (Math.PI / 180.0));
                  PortBone bodyBone = processor.getBone("body") == null ? processor.getBone("dd") : processor.getBone("body");
                  bodyBone.setRotationY(0.0F);
                  return;
               }
         }
      }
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
      return new String[]{"boobsFlesh", "upperBodyL", "upperBodyR"};
   }

   @Override
   public String[] BottomArmor() {
      return new String[]{
         "armorBootyR",
         "armorBootyL",
         "armorPantsLowL",
         "armorPantsLowR",
         "armorPantsLowR",
         "armorPantsUpR",
         "armorPantsUpL",
         "armorHip",
         "armorKneeR",
         "armorKneeL"
      };
   }

   @Override
   public String[] Bottom() {
      return new String[]{"fleshL", "fleshR", "vagina", "fuckhole", "curvesL", "curvesR", "kneeL", "kneeR"};
   }

   @Override
   public String[] ShoesArmor() {
      return new String[]{"armorShoesL", "armorShoesR"};
   }

   @Override
   public String[] Shoes() {
      return new String[]{"toesR", "toesL"};
   }

}
