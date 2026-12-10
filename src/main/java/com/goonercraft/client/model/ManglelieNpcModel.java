package com.goonercraft.client.model;

import com.goonercraft.entity.anim.PortAnimationEvent;
import com.goonercraft.client.renderer.ManglelieRenderer;
import com.goonercraft.entity.BaseGirlEntity;
import com.goonercraft.entity.GalathEntity;
import com.goonercraft.entity.ManglelieEntity;
import com.goonercraft.entity.Action;
import com.goonercraft.client.ClientProxy;
import com.goonercraft.util.RotationHelper;
import com.goonercraft.util.ThreadNames;
import com.goonercraft.util.EntityLookVectorHelper;
import com.goonercraft.util.Vector2f;
import com.goonercraft.util.Vector3fSpecial;
import com.goonercraft.util.TrigMath;
import com.goonercraft.compat.PortIds;
import javax.annotation.Nonnull;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

/**
 * Geckolib model for Manglelie: the manglelie geo (with a combined Galath pose
 * variant for outfit index 2) whose per-frame pass runs the corruption arm/
 * head animation, the ride-mommy pose blend, the threesome pose (body follows
 * Galath's published rotation/scale) and the skirt/cheek visibility for the
 * look pose.
 * <p>
 * <b>Corruption animation.</b> While corrupting, the arms swing toward/away
 * from Galath with a frame-rate independent blend cycle
 * ({@code armPoseBlend}/{@code armPoseNoTarget} on the entity) between the corrupt pose and
 * the ride pose; the head tracks Galath with a speed-limited chase
 * ({@code headLookYaw}/{@code headLookPitch}). The entity fields are written by this class —
 * do not move this logic.
 * <p>
 * CLIENT-side only; skipped in the {@link SexWorldClient} preload world and
 * during preloading.
 */
public class ManglelieNpcModel extends GirlModel<BaseGirlEntity> {
   public static final float HEAD_ROTATION_SPEED = 7.0F;
   public static final float headRotSpeed = 0.75F;
   static final float LOWER_ARM_BASE_ANGLE = TrigMath.wrapDegrees(140.0F);
   static final float UPPER_ARM_BASE_ANGLE = TrigMath.wrapDegrees(35.0F);
   static final float armSwing = 90.0F;
   static final float ARM_SWING_ANGLE = TrigMath.wrapDegrees(45.0F);
   static final float CORRUPTION_POSE_OFFSET = TrigMath.wrapDegrees(-45.0F);
   public static final Identifier MANGLELIE_TEXTURE = PortIds.of("goonercraft", "textures/entity/manglelie/manglelie.png");

   @Override
   protected Identifier[] getModelLocations() {
      return new Identifier[]{
         PortIds.of("goonercraft", "geo/manglelie/manglelie.geo.json"),
         PortIds.of("goonercraft", "geo/manglelie/manglelie.geo.json"),
         PortIds.of("goonercraft", "geo/galath/galath_con_mang.geo.json")
      };
   }

   /// In the threesome: the combined model (`galath_con_mang`) - her threesome render pass draws its `body2` (her) and
   /// `steve` bones.
   @Override
   public Identifier getModelLocation(BaseGirlEntity entity) {
      if (entity != null && isInThreesome(entity)) {
         return this.modelLocations[2];
      }

      return super.getModelLocation(entity);
   }

   @Override
   public Identifier getTextureLocation(BaseGirlEntity entity) {
      return PortIds.of("goonercraft", "textures/entity/manglelie/manglelie.png");
   }

   /**
    * Whether the girl is in a threesome action (slow/fast/cum) — disables the
    * corruption and look poses.
    */
   public static boolean isInThreesome(BaseGirlEntity girl) {
      return Action.isAnyAction(girl, Action.THREESOME_SLOW, Action.THREESOME_FAST, Action.THREESOME_CUM);
   }

   @Override
   public Identifier getAnimationFileLocation(BaseGirlEntity entity) {
      return PortIds.of("goonercraft", "animations/manglelie/manglelie.animation.json");
   }

   /**
    * Per-frame pass: shared animation (skirt/cheek/cock-stage bones), then
    * the corruption arm/head poses, threesome body coupling and the
    * corruption leg/arm offset.
    */
   @Override
   public void setLivingAnimations(BaseGirlEntity entity, Integer uniqueID, PortAnimationEvent event) {
      super.setLivingAnimations(entity, uniqueID, event);
      animateModel(entity, this.getAnimationProcessor(), event.getPartialTick());
      this.updatePoseBones(entity);
      this.updateCorruptBones(entity);
      this.updateThreesomePose(entity);
      this.updateCorruptPose(entity);
   }

   /**
    * Static corruption offset on the leg/forearms while Galath runs her
    * corruption actions (not in threesome).
    */
   void updateCorruptPose(BaseGirlEntity entity) {
      if (!this.mc.isPaused()) {
         if (!isInThreesome(entity)) {
            GalathEntity galath = ManglelieEntity.getGalathPartnerOf(entity, false);
            if (galath != null) {
               if (Action.isAny(galath.getCurrentAction(), Action.CORRUPT_CUM, Action.CARRY_FAST, Action.CORRUPT_INTRO, Action.CORRUPT_SLOW)) {
                  GirlAnimationProcessor<BaseGirlEntity> processor = this.getAnimationProcessor();
                  PortBone legRBone = processor.getBone("legR");
                  legRBone.setRotationY(legRBone.getRotationY() + CORRUPTION_POSE_OFFSET);
                  PortBone lowerArmRBone = processor.getBone("lowerArmR");
                  PortBone lowerArmLBone = processor.getBone("lowerArmL");
                  lowerArmRBone.setRotationX(lowerArmRBone.getRotationX() + CORRUPTION_POSE_OFFSET);
                  lowerArmLBone.setRotationX(lowerArmLBone.getRotationX() + CORRUPTION_POSE_OFFSET);
               }
            }
         }
      }
   }

   /**
    * Threesome coupling: the body yaw follows Galath's published rotation
    * ({@code bodyBoneRotY}) and its scale follows {@code bodyBoneScaleY} — Manglelie mirrors
    * Galath's pose in the threesome scenes.
    */
   void updateThreesomePose(BaseGirlEntity entity) {
      if (entity instanceof ManglelieEntity) {
         if (!isInThreesome(entity)) {
            ManglelieEntity manglelie = (ManglelieEntity)entity;
            GalathEntity galath = manglelie.getGalathPartner(false);
            if (galath != null) {
               PortBone bodyBone = this.getAnimationProcessor().getBone("body");
               bodyBone.setRotationY(galath.bodyBoneRotY + (this.mc.isPaused() ? 0.0F : bodyBone.getRotationY()));
               bodyBone.setScaleX(galath.bodyBoneScaleY);
               bodyBone.setScaleY(galath.bodyBoneScaleY);
               bodyBone.setScaleZ(galath.bodyBoneScaleY);
            }
         }
      }
   }

   Vec3 getLookVector(@Nonnull Entity entity) {
      return EntityLookVectorHelper.getEntityLookVector(entity, this.mc.getDeltaTracker().getGameTimeDeltaPartialTick(false)).add(0.0, entity.getEyeHeight(), 0.0);
   }

   /**
    * Corruption arm animation: blends between the corrupt pose and the ride
    * pose on a frame-rate independent cycle (entity fields {@code armPoseBlend}
    * + {@code armPoseNoTarget}) and applies the resulting rotations/scales/elbows to all
    * four arm bones. The look target is the corrupt entity when present, else
    * Galath's look vector.
    */
   void updateCorruptBones(BaseGirlEntity entity) {
      if (!ClientProxy.IS_PRELOADING) {
         if (!isInThreesome(entity)) {
            if (!this.mc.isPaused()) {
               ManglelieEntity manglelie = (ManglelieEntity)entity;
               if (manglelie.isCorrupting()) {
                  GalathEntity galath = manglelie.getGalathPartner(false);
                  if (galath != null) {
                     GirlAnimationProcessor<BaseGirlEntity> processor = this.getAnimationProcessor();
                     PortBone armLBone = processor.getBone("armL");
                     PortBone armRBone = processor.getBone("armR");
                     PortBone lowerArmLBone = processor.getBone("lowerArmL");
                     PortBone lowerArmRBone = processor.getBone("lowerArmR");
                     PortBone elbowRBone = processor.getBone("elbowR");
                     PortBone elbowLBone = processor.getBone("elbowL");
                     Entity corruptEntity = manglelie.getCorruptEntity();
                     boolean hasNoCorruptEntity = corruptEntity == null;
                     if (hasNoCorruptEntity) {
                        float fps2 = Minecraft.getInstance().getFps();
                        if (fps2 == 0.0F) {
                           fps2 = 1.0F;
                        }

                        if (manglelie.armPoseNoTarget == hasNoCorruptEntity) {
                           manglelie.armPoseBlend = 0.0F;
                        } else {
                           manglelie.armPoseBlend += 1.5F / fps2;
                        }

                        if (manglelie.armPoseBlend >= 1.0F) {
                           manglelie.armPoseBlend = 0.0F;
                           manglelie.armPoseNoTarget = hasNoCorruptEntity;
                        }

                        ManglelieNpcModel.RotationData rotationData2;
                        if (manglelie.armPoseBlend == 0.0F) {
                           rotationData2 = this.updateCorruptPose(galath, armRBone, armLBone, lowerArmLBone, lowerArmRBone);
                        } else {
                           rotationData2 = ManglelieNpcModel.RotationData.lerpRotationData(
                              this.updateCorruptPose(galath, armRBone, armLBone, lowerArmLBone, lowerArmRBone),
                              this.updateRidePose(manglelie, galath, lowerArmRBone, lowerArmLBone, processor),
                              (float)(manglelie.armPoseNoTarget ? RotationHelper.smoothStep(manglelie.armPoseBlend) : 1.0 - RotationHelper.smoothStep(manglelie.armPoseBlend))
                           );
                        }

                        armRBone.setRotationX(rotationData2.armRRotation.x);
                        armRBone.setRotationY(rotationData2.armRRotation.y);
                        armRBone.setRotationZ(rotationData2.armRRotation.z);
                        armLBone.setRotationX(rotationData2.armLRotation.x);
                        armLBone.setRotationY(rotationData2.armLRotation.y);
                        armLBone.setRotationZ(rotationData2.armLRotation.z);
                        lowerArmLBone.setRotationX(rotationData2.lowerArmLRotation.x);
                        lowerArmLBone.setRotationY(rotationData2.lowerArmLRotation.y);
                        lowerArmLBone.setRotationZ(rotationData2.lowerArmLRotation.z);
                        lowerArmRBone.setRotationX(rotationData2.lowerArmRRotation.x);
                        lowerArmRBone.setRotationY(rotationData2.lowerArmRRotation.y);
                        lowerArmRBone.setRotationZ(rotationData2.lowerArmRRotation.z);
                        armLBone.setScaleY(rotationData2.armLScale);
                        armRBone.setScaleY(rotationData2.armRScale);
                        elbowRBone.setRotationY(rotationData2.elbowRRotationY);
                        elbowLBone.setRotationY(rotationData2.elbowLRotationY);
                     } else {
                        manglelie.ZERO_VECTOR = this.getLookVector(corruptEntity);
                        float fps = Minecraft.getInstance().getFps();
                        if (fps == 0.0F) {
                           fps = 1.0F;
                        }

                        if (manglelie.armPoseNoTarget == hasNoCorruptEntity) {
                           manglelie.armPoseBlend = 0.0F;
                        } else {
                           manglelie.armPoseBlend += 1.5F / fps;
                        }

                        if (manglelie.armPoseBlend >= 1.0F) {
                           manglelie.armPoseBlend = 0.0F;
                           manglelie.armPoseNoTarget = hasNoCorruptEntity;
                        }

                        ManglelieNpcModel.RotationData rotationData;
                        if (manglelie.armPoseBlend == 0.0F) {
                           rotationData = this.updateRidePose(manglelie, galath, lowerArmRBone, lowerArmLBone, processor);
                        } else {
                           rotationData = ManglelieNpcModel.RotationData.lerpRotationData(
                              this.updateCorruptPose(galath, armRBone, armLBone, lowerArmLBone, lowerArmRBone),
                              this.updateRidePose(manglelie, galath, lowerArmRBone, lowerArmLBone, processor),
                              (float)(manglelie.armPoseNoTarget ? RotationHelper.smoothStep(manglelie.armPoseBlend) : 1.0 - RotationHelper.smoothStep(manglelie.armPoseBlend))
                           );
                        }

                        armRBone.setRotationX(rotationData.armRRotation.x);
                        armRBone.setRotationY(rotationData.armRRotation.y);
                        armRBone.setRotationZ(rotationData.armRRotation.z);
                        armLBone.setRotationX(rotationData.armLRotation.x);
                        armLBone.setRotationY(rotationData.armLRotation.y);
                        armLBone.setRotationZ(rotationData.armLRotation.z);
                        lowerArmLBone.setRotationX(rotationData.lowerArmLRotation.x);
                        lowerArmLBone.setRotationY(rotationData.lowerArmLRotation.y);
                        lowerArmLBone.setRotationZ(rotationData.lowerArmLRotation.z);
                        lowerArmRBone.setRotationX(rotationData.lowerArmRRotation.x);
                        lowerArmRBone.setRotationY(rotationData.lowerArmRRotation.y);
                        lowerArmRBone.setRotationZ(rotationData.lowerArmRRotation.z);
                        armLBone.setScaleY(rotationData.armLScale);
                        armRBone.setScaleY(rotationData.armRScale);
                        elbowRBone.setRotationY(rotationData.elbowRRotationY);
                        elbowLBone.setRotationY(rotationData.elbowLRotationY);
                     }
                  }
               }
            }
         }
      }
   }

   /**
    * Ride-pose arm data: arms reach toward Galath's look point (aim angles
    * from the bone offsets), with scale/elbow corrections and a staged arm
    * swing during the corruption progress phases.
    *
    * @return the computed arm rotations for this frame
    */
   ManglelieNpcModel.RotationData updateRidePose(@Nonnull ManglelieEntity manglelie, @Nonnull GalathEntity galath, PortBone lowerArmLBone, PortBone lowerArmRBone, GirlAnimationProcessor<?> processor) {
      ManglelieNpcModel.RotationData rotationData = new ManglelieNpcModel.RotationData();
      rotationData.lowerArmLRotation = new Vector3fSpecial(UPPER_ARM_BASE_ANGLE, 0.0F, lowerArmLBone.getRotationZ());
      rotationData.lowerArmRRotation = new Vector3fSpecial(LOWER_ARM_BASE_ANGLE, 0.0F, lowerArmRBone.getRotationZ());
      float upperBodyRotation = galath.headBoneRotX + processor.getBone("upperBody").getRotationX();
      float partialTicks = this.mc.getDeltaTracker().getGameTimeDeltaPartialTick(false);
      Vec3 galathLookVec = ManglelieRenderer.getEntityLookVector(galath, partialTicks);
      Vec3 armRPoint = manglelie.getCachedBoneOffset("armR").add(galathLookVec);
      Vec3 armLPoint = manglelie.getCachedBoneOffset("armL").add(galathLookVec);
      Vector2f armRAngles = ThreadNames.getLookAngles(armRPoint, manglelie.ZERO_VECTOR);
      Vector2f armLAngles = ThreadNames.getLookAngles(armLPoint, manglelie.ZERO_VECTOR);
      Float aimYaw = GalathEntity.getAimYaw(galath, partialTicks);
      float headYaw = aimYaw == null ? RotationHelper.lerpFloat(galath.yHeadRotO, galath.yHeadRot, partialTicks) : aimYaw;
      float wrappedHeadYaw = TrigMath.wrapDegrees(headYaw);
      float corruptProgress = manglelie.getCorruptProgress(partialTicks);
      float easedProgress = (float)RotationHelper.easeInOutQuad(Math.min(1.0F, corruptProgress));
      float swingProgress;
      if (easedProgress != 1.0F) {
         swingProgress = 0.0F;
      } else {
         swingProgress = (corruptProgress * 28.0F - 28.0F) / 32.0F;
         swingProgress = Math.max(0.0F, swingProgress - 0.5F) * 2.0F;
      }

      float easedSwingProgress = (float)RotationHelper.easeInOutQuad(swingProgress);
      float armLift = TrigMath.wrapDegrees(RotationHelper.lerp(0.0F, 90.0F, easedProgress));
      boolean isLookingAtGalath = manglelie.isLookingAtGalathPoint(manglelie.ZERO_VECTOR, partialTicks);
      if (isLookingAtGalath) {
         rotationData.armRRotation = new Vector3fSpecial(-upperBodyRotation + armRAngles.y + TrigMath.wrapDegrees(90.0F), armRAngles.x, 0.0F);
         rotationData.armLRotation = new Vector3fSpecial(
            -upperBodyRotation + armLAngles.y + TrigMath.wrapDegrees(90.0F),
            (float)(armLAngles.x + TrigMath.wrapDegrees(-20.0F) * Math.cos(armRAngles.x + wrappedHeadYaw * 1.0F) + RotationHelper.lerp(armLift / 2.0F, 0.0F, easedSwingProgress)),
            0.0F
         );
         rotationData.armLScale = 1.0F + Math.abs(Math.abs(armRAngles.x) - Math.abs(wrappedHeadYaw)) * 0.1909F;
         rotationData.elbowLRotationY = TrigMath.wrapDegrees(90.0F);
         rotationData.lowerArmLRotation.z = RotationHelper.lerp(armLift, 0.0F, easedSwingProgress);
         if (swingProgress > 0.5) {
            rotationData.lowerArmLRotation.x = UPPER_ARM_BASE_ANGLE + (float)RotationHelper.lerpDouble(ARM_SWING_ANGLE, 0.0, RotationHelper.easeInOutQuad((swingProgress - 0.5F) * 2.0F));
         } else if (swingProgress != 0.0F && swingProgress < 0.5) {
            rotationData.lowerArmLRotation.x = UPPER_ARM_BASE_ANGLE + (float)RotationHelper.lerpDouble(0.0, ARM_SWING_ANGLE, RotationHelper.easeInOutQuad(swingProgress * 2.0F));
         }
      } else {
         rotationData.armLRotation = new Vector3fSpecial(-upperBodyRotation + armLAngles.y + TrigMath.wrapDegrees(90.0F), armLAngles.x, 0.0F);
         rotationData.armRRotation = new Vector3fSpecial(
            -upperBodyRotation + armRAngles.y + TrigMath.wrapDegrees(90.0F),
            (float)(armRAngles.x + TrigMath.wrapDegrees(20.0F) * Math.cos(armLAngles.x + wrappedHeadYaw * 1.0F)) - RotationHelper.lerp(armLift / 2.0F, 0.0F, easedSwingProgress),
            0.0F
         );
         rotationData.armRScale = 1.0F + Math.abs(Math.abs(armLAngles.x) - Math.abs(wrappedHeadYaw)) * 0.1909F;
         rotationData.elbowRRotationY = TrigMath.wrapDegrees(90.0F);
         rotationData.lowerArmRRotation.z = -RotationHelper.lerp(armLift, 0.0F, easedSwingProgress);
         if (swingProgress > 0.5) {
            rotationData.lowerArmRRotation.x = LOWER_ARM_BASE_ANGLE + (float)RotationHelper.lerpDouble(ARM_SWING_ANGLE, 0.0, RotationHelper.easeInOutQuad((swingProgress - 0.5F) * 2.0F));
         } else if (swingProgress != 0.0F && swingProgress < 0.5) {
            rotationData.lowerArmRRotation.x = LOWER_ARM_BASE_ANGLE + (float)RotationHelper.lerpDouble(0.0, ARM_SWING_ANGLE, RotationHelper.easeInOutQuad(swingProgress * 2.0F));
         }
      }

      rotationData.armRRotation.y += wrappedHeadYaw;
      rotationData.armLRotation.y += wrappedHeadYaw;
      return rotationData;
   }

   /**
    * Corrupt-pose arm data from Galath's head rotation: positive head pitch
    * bends both arms up with mirrored yaw/z offsets; negative pitch drops the
    * forearms (scaled factors) and spreads the arms slightly.
    */
   ManglelieNpcModel.RotationData updateCorruptPose(GalathEntity galath, PortBone armRBone, PortBone armLBone, PortBone lowerArmLBone, PortBone lowerArmRBone) {
      float headRotation = galath.headBoneRotX;
      ManglelieNpcModel.RotationData rotationData = new ManglelieNpcModel.RotationData();
      if (headRotation > 0.0F) {
         rotationData.armRRotation = new Vector3fSpecial(armRBone.getRotationX() - headRotation, armRBone.getRotationY() - headRotation * -25.0F / 45.0F, armRBone.getRotationZ() + headRotation * 12.5F / 45.0F);
         rotationData.armLRotation = new Vector3fSpecial(armLBone.getRotationX() - headRotation, armLBone.getRotationY() + headRotation * 15.0F / 45.0F, armLBone.getRotationZ());
         rotationData.lowerArmLRotation = new Vector3fSpecial(lowerArmLBone.getRotationX(), lowerArmLBone.getRotationY(), lowerArmLBone.getRotationZ());
         rotationData.lowerArmRRotation = new Vector3fSpecial(lowerArmRBone.getRotationX(), lowerArmRBone.getRotationY(), lowerArmRBone.getRotationZ());
         return rotationData;
      } else {
         rotationData.lowerArmRRotation = new Vector3fSpecial(lowerArmRBone.getRotationX() + 2.0F * headRotation, lowerArmRBone.getRotationY(), lowerArmRBone.getRotationZ());
         rotationData.lowerArmLRotation = new Vector3fSpecial(lowerArmLBone.getRotationX() + 2.2222223F * headRotation, lowerArmLBone.getRotationY(), lowerArmLBone.getRotationZ());
         rotationData.armRRotation = new Vector3fSpecial(armRBone.getRotationX() - headRotation, armRBone.getRotationY(), armRBone.getRotationZ() + headRotation * 5.0F / 45.0F);
         rotationData.armLRotation = new Vector3fSpecial(armLBone.getRotationX() - headRotation, armLBone.getRotationY(), armLBone.getRotationZ() - headRotation * 5.0F / 45.0F);
         return rotationData;
      }
   }

   /**
    * Corruption head/body tracking: the rotation tool follows Galath's head
    * rotation, the upper body/head/boobs bend by it, and the head chases
    * Galath with a speed-limited (7 deg/frame at 60fps) wrap-around lerp —
    * state persists in the entity's {@code headLookYaw}/{@code headLookPitch} fields.
    */
   void updatePoseBones(BaseGirlEntity entity) {
      if (!ClientProxy.IS_PRELOADING) {
         if (!this.mc.isPaused()) {
            ManglelieEntity manglelie = (ManglelieEntity)entity;
            if (ManglelieRenderer.isCorrupting(manglelie)) {
               GalathEntity galath = manglelie.getGalathPartner(false);
               if (galath != null) {
                  GirlAnimationProcessor<BaseGirlEntity> processor = this.getAnimationProcessor();
                  float headRotation = galath.headBoneRotX;
                  processor.getBone("rotationTool").setRotationX(headRotation);
                  PortBone headBone = processor.getBone("head");
                  PortBone upperBodyBone = processor.getBone("upperBody");
                  PortBone boobsBone = processor.getBone("boobs");
                  if (headRotation > 0.0F) {
                     upperBodyBone.setRotationX(-1.1111112F * headRotation);
                     headBone.setRotationX(0.1333F * headRotation);
                     boobsBone.setRotationX(headRotation * 22.5F / 45.0F);
                  } else {
                     upperBodyBone.setRotationX(-1.6666666F * headRotation);
                     headBone.setRotationX(headRotation * 0.666F);
                  }

                  float yawError = ThreadNames.wrapAngle(manglelie.headLookYaw, manglelie.headLookTargetYaw);
                  float pitchError = ThreadNames.wrapAngle(manglelie.headLookPitch, manglelie.rotationLerp);
                  float fps = Minecraft.getInstance().getFps();
                  if (fps == 0.0F) {
                     fps = 1.0F;
                  }

                  float yawStep = 7.0F * (Math.abs(yawError) < 7.0F ? yawError : (yawError > 0.0F ? 7.0F : -7.0F)) * (1.0F / fps);
                  float pitchStep = 7.0F * (Math.abs(pitchError) < 7.0F ? pitchError : (pitchError > 0.0F ? 7.0F : -7.0F)) * (1.0F / fps);
                  float newYaw = manglelie.headLookYaw + yawStep;
                  float newPitch = manglelie.headLookPitch + pitchStep;
                  headBone.setRotationY(headBone.getRotationY() + newYaw);
                  headBone.setRotationX(headBone.getRotationX() + newPitch);
                  manglelie.headLookYaw = newYaw;
                  manglelie.headLookPitch = newPitch;
               }
            }
         }
      }
   }

   /**
    * Shared pose pass (also called from {@code GalathNpcModel} while Galath
    * hugs Manglelie): toggles the skirt/cheek bones by the look state and
    * stages the cock bones by the corruption stage ({@code cockStage}).
    */
   public static void animateModel(BaseGirlEntity girl, GirlAnimationProcessor<?> processor, float partialTicks) {
      if (!ClientProxy.IS_PRELOADING) {
         boolean isGalathLooking = ManglelieRenderer.isGalathLooking(girl);
         setCheekHidden(processor, isGalathLooking);
         setSkirtHidden(processor, isGalathLooking);
         animatePose(girl, processor, partialTicks);
      }
   }

   /**
    * Cock-stage bone visibility from the corruption stage counter.
    */
   static void animatePose(BaseGirlEntity girl, GirlAnimationProcessor<?> processor, float partialTicks) {
      if (girl instanceof ManglelieEntity) {
         for (int i = 0; i < 3; i++) {
            PortBone cockBone = processor.getBone("cockStage" + i);
            if (cockBone != null) {
               cockBone.setHidden(i > ((ManglelieEntity)girl).cockStage);
            }
         }
      }
   }

   /**
    * Hides the skirt bone while the look pose is active (the custom ribbon
    * mesh replaces it).
    */
   static void setSkirtHidden(GirlAnimationProcessor<?> processor, boolean hidden) {
      setHidden(processor, "skirt", !hidden);
   }

   /**
    * Swaps the below-skirt cheek/side bones against their skirted variants
    * depending on the look pose.
    */
   static void setCheekHidden(GirlAnimationProcessor<?> processor, boolean hidden) {
      setHidden(processor, "cheekRBelowSkirt", hidden);
      setHidden(processor, "cheekLBelowSkirt", hidden);
      setHidden(processor, "sideRNoSkirt", hidden);
      setHidden(processor, "sideRSkirt", !hidden);
      setHidden(processor, "sideLNoSkirt", hidden);
      setHidden(processor, "sideLSkirt", !hidden);
   }

   /// This pass also runs on Galath's own model while she hugs Manglelie / has her morning blowjob
   /// (`GalathNpcModel`), which has none of Manglelie's skirt bones: a bone the model lacks is skipped (1.12 crashed).
   static void setHidden(GirlAnimationProcessor<?> processor, String name, boolean hidden) {
      PortBone bone = processor.getBone(name);
      if (bone != null) {
         bone.setHidden(hidden);
      }
   }

   /**
    * Per-frame arm pose bundle (rotations, scales, elbow yaws) lerped between
    * the corrupt and ride poses during the corruption cycle.
    */
   private static class RotationData {
      private Vector3fSpecial armRRotation;
      private Vector3fSpecial armLRotation;
      private Vector3fSpecial lowerArmRRotation;
      private Vector3fSpecial lowerArmLRotation;
      private float armRScale = 1.0F;
      private float armLScale = 1.0F;
      private float elbowLRotationY = 0.0F;
      private float elbowRRotationY = 0.0F;

      private RotationData() {
      }

      /**
    * Component-wise lerp of two pose bundles.
    */
   static ManglelieNpcModel.RotationData lerpRotationData(ManglelieNpcModel.RotationData from, ManglelieNpcModel.RotationData to, float progress) {
         ManglelieNpcModel.RotationData result = new ManglelieNpcModel.RotationData();
         result.armRRotation = RotationHelper.lerpVector3f(from.armRRotation, to.armRRotation, progress);
         result.armLRotation = RotationHelper.lerpVector3f(from.armLRotation, to.armLRotation, progress);
         result.lowerArmRRotation = RotationHelper.lerpVector3f(from.lowerArmRRotation, to.lowerArmRRotation, progress);
         result.lowerArmLRotation = RotationHelper.lerpVector3f(from.lowerArmLRotation, to.lowerArmLRotation, progress);
         result.armRScale = RotationHelper.lerp(from.armRScale, to.armRScale, progress);
         result.armLScale = RotationHelper.lerp(from.armLScale, to.armLScale, progress);
         result.elbowLRotationY = RotationHelper.lerp(from.elbowLRotationY, to.elbowLRotationY, progress);
         result.elbowRRotationY = RotationHelper.lerp(from.elbowRRotationY, to.elbowRRotationY, progress);
         return result;
      }
   }
}
