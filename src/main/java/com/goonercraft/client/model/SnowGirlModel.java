package com.goonercraft.client.model;

import com.goonercraft.entity.anim.PortAnimationEvent;
import com.goonercraft.compat.PortIds;
import com.goonercraft.entity.Action;
import com.goonercraft.entity.BaseGirlEntity;
import com.goonercraft.entity.DataSceneGirlEntity;
import com.goonercraft.scene.SceneDefinition;
import net.minecraft.resources.Identifier;

/// Geckolib model of the snow girl ([com.goonercraft.entity.SnowGirlEntity]). Same rig as the slime girl
/// (bone names), her own geometry, texture and animations. One geometry for every outfit slot: her snow outfit is a set
/// of bones (`tools/snow_model_edit.py`) shown while she is dressed (outfit index 1), hidden while nude (0, scenes);
/// while dressed her detail bones are hidden instead.
public class SnowGirlModel extends SlimeNpcModel {
   static final String[] OUTFIT = {"snowTop", "snowCupL", "snowCupR", "snowPanty", "snowSkirt"};
   static final String[] DETAILS = {"nipple2", "nipple3", "vagina"};
   static final String BED = "snowBed";

   @Override
   protected Identifier[] getModelLocations() {
      Identifier dressed = PortIds.of("goonercraft", "geo/snow/snow.geo.json");
      return new Identifier[]{dressed, dressed, dressed};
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

      PortBone bed = processor.getBone(BED);
      if (bed != null) {
         bed.setHidden(!onDrift(entity));
      }

      PortJiggle.apply(entity, processor, 1.0F, !tailsHeld(entity));   // chest, butt and twin tails bounce with the body's motion
      followBreasts(processor);
      PortBone blush = processor.getBone("blush");
      if (blush != null) {   // horny: blushing (brought forward like the face animations do it; only outside scenes)
         boolean horny = entity.getEntityData().get(com.goonercraft.entity.SnowGirlEntity.HORNY);
         PortJiggle.offset(entity, "blush.pz", blush.getPositionZ(), horny ? -1.0F : 0.0F, blush::setPositionZ);
      }
   }

   /// Her snow drift (the slime's bed) shows in the doggy scenes borrowed from the slime and their community packs.
   /// Not by action like the slime's: her spooning uses the doggy actions too.
   static boolean onDrift(BaseGirlEntity entity) {
      SceneDefinition scene = entity instanceof DataSceneGirlEntity girl ? girl.scene() : null;
      if (scene == null || entity.getCurrentAction() == Action.NULL) {
         return false;
      }

      return scene.id.getPath().endsWith("/doggy") || "doggy".equals(scene.base);
   }

   /// The middle of her top hangs off the shared chest bone, but each breast moves on its own (animation keys and the
   /// bounce): the middle takes their average motion, so it stays with the cups (the user: it didn't move with them).
   static void followBreasts(GirlAnimationProcessor<BaseGirlEntity> processor) {
      PortBone left = processor.getBone("boobL"), right = processor.getBone("boobR"), middle = processor.getBone("snowTop_boobs");
      if (left == null || right == null || middle == null) {
         return;
      }

      // absolute (no animation keys it, so last frame's value would still be there): its rest plus the breasts' motion
      middle.setRotationX(middle.geoBone.baseRotX() + 0.5F * ((left.getRotationX() - left.geoBone.baseRotX()) + (right.getRotationX() - right.geoBone.baseRotX())));
      middle.setPositionY(0.5F * (left.getPositionY() + right.getPositionY()));
      middle.setPositionZ(0.5F * (left.getPositionZ() + right.getPositionZ()));
   }

   /// Doggy fast: he holds both her twin tails and pulls on them (the animation places them in his fists), so they
   /// don't bounce.
   static boolean tailsHeld(BaseGirlEntity entity) {
      SceneDefinition.Step step = entity instanceof DataSceneGirlEntity girl ? girl.step() : null;
      return step != null && step.animation != null && entity.getCurrentAction() != Action.NULL
         && java.util.List.of("animation.snow.doggyfast", "animation.snow.doggygrab", "animation.snow.doggyletgo", "animation.snow.doggyrelease").contains(step.animation);
   }

   /// Her cap and hair hang under the head bone (`tools/snow_model_edit.py`).
   @Override
   protected boolean hatCopiesHead() {
      return false;
   }

   @Override
   public Identifier getTextureLocation(BaseGirlEntity entity) {
      return PortIds.of("goonercraft", "textures/entity/snow/snow.png");
   }

   @Override
   public Identifier getAnimationFileLocation(BaseGirlEntity entity) {
      return PortIds.of("goonercraft", "animations/snow/snow.animation.json");
   }
}
