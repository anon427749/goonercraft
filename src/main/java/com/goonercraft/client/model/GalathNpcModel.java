package com.goonercraft.client.model;

import com.goonercraft.entity.anim.PortAnimationEvent;
import com.goonercraft.entity.anim.GirlAnimationController;
import com.geckolib.loading.math.MathParser;
import com.goonercraft.compat.PortIds;
import com.goonercraft.entity.BaseGirlEntity;
import com.goonercraft.entity.GalathEntity;
import com.goonercraft.entity.api.IGalath;
import com.goonercraft.entity.Action;
import com.goonercraft.client.ClientProxy;
import com.goonercraft.util.RotationHelper;
import com.goonercraft.util.SoundHandler;
import com.goonercraft.util.ThreadNames;
import com.goonercraft.util.EntityLookVectorHelper;
import com.goonercraft.util.Vector4d;
import com.goonercraft.util.Vector3fSpecial;
import com.goonercraft.util.TrigMath;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

/**
 * Geckolib model for Galath: three geo variants (normal, normal, and the
 * combined Manglelie pose {@code galath_con_mang}). The per-frame pass
 * orchestrates every flight/dash/hurt/scene pose: flight-bone lerping,
 * sword-dash body motion, knock-out-flight body rotation, rape-charge pose,
 * pussy-licking head tracking with lip sounds, wing visibility, futa bones
 * (from {@code ClientConfig.FUTA}), and the HUG_MANG body2 placement.
 * <p>
 * <b>Couplings.</b> Publishes {@code body} rotation/scale into the entity
 * ({@code bodyBoneRotY}/{@code bodyBoneScaleY}) and the head rotation into {@code headBoneRotX} — read by the
 * renderer/geometry code; do not reorder the pose chain or drop these writes.
 * While hugging Manglelie, {@link ManglelieNpcModel#animateModel} takes over.
 */
public class GalathNpcModel extends GirlModel<BaseGirlEntity> {
   public static Identifier GALATH_TEXTURE = PortIds.of("goonercraft", "textures/entity/galath/galath.png");
   float lastPussyLickingWave = 0.0F;
   long swordDashStartTime = -1L;
   long swordDashEndTime = -1L;

   public GalathNpcModel() {
      this.modelLocations = this.getModelLocations();
   }

   @Override
   protected Identifier[] getModelLocations() {
      return new Identifier[]{
         PortIds.of("goonercraft", "geo/galath/galath.geo.json"),
         PortIds.of("goonercraft", "geo/galath/galath.geo.json"),
         PortIds.of("goonercraft", "geo/galath/galath_con_mang.geo.json")
      };
   }

   /// While she hugs Manglelie / has her morning blowjob: the combined model (`galath_con_mang`: her, Manglelie's
   /// `body2`, `mangTongue`, `head3`, ...) - the renderer and the shared Manglelie bone pass expect its bones.
   @Override
   public Identifier getModelLocation(BaseGirlEntity entity) {
      if (entity instanceof GalathEntity galath && galath.isHuggingManglelie()) {
         return this.modelLocations[2];
      }

      return super.getModelLocation(entity);
   }

   @Override
   public Identifier getTextureLocation(BaseGirlEntity entity) {
      return PortIds.of("goonercraft", "textures/entity/galath/galath.png");
   }

   @Override
   public Identifier getAnimationFileLocation(BaseGirlEntity entity) {
      return PortIds.of("goonercraft", "animations/galath/galath.animation.json");
   }

   /// Old `Minecraft.getMinecraft().getRenderPartialTicks()`.
   static float portPartialTicks() {
      return Minecraft.getInstance().getDeltaTracker().getGameTimeDeltaPartialTick(false);
   }

   /**
    * Skips Galath's render entirely when she has a target (she flies/attacks
    * invisibly until anchored) unless she has a master.
    */
   @Override
   protected boolean shouldRender(BaseGirlEntity girl) {
      if (!(girl instanceof GalathEntity)) {
         return true;
      }

      GalathEntity galath = (GalathEntity)girl;
      return galath.hasMaster() ? true : galath.getTargetEntity() == null;
   }

   /**
    * The full per-frame pose chain (see class javadoc for the order and the
    * published values).
    */
   /// GeckoLib 5: runs after the frame's animations were applied (the molang values set by [#updateIdlePose] therefore apply
   /// from the next frame on).
   @Override
   public void setLivingAnimations(BaseGirlEntity entity, Integer uniqueID, PortAnimationEvent event) {
      this.updateIdlePose(entity);
      super.setLivingAnimations(entity, uniqueID, event);
      this.handleActionPose(entity);
      this.updateHurtPose(entity);
      this.handleFlightPose(entity);
      this.handleWingState(entity);
      this.updateSwordBones(entity);
      this.hideWings(entity);
      this.hideFutaBone();
      if (!entity.getCurrentAction().hasPlayer || entity.isVehicle()) {   // her scenes move it by hand (ridden is no scene)
         PortJiggle.futa(entity, this.getAnimationProcessor(), entity.getY());
      }
      this.updateModelState(entity);
      this.updatePussyPose(entity);
      this.handleDashAnimation(entity);
      if (entity instanceof GalathEntity) {
         GalathEntity galath = (GalathEntity)entity;
         PortBone galathHeadBone = this.getAnimationProcessor().getBone("head");
         if (galathHeadBone != null) {
            galath.headBoneRotX = galathHeadBone.getRotationX();
         }
         if (galath.isHuggingManglelie()) {
            ManglelieNpcModel.animateModel(galath, this.getAnimationProcessor(), event.getPartialTick());
         }
      }
   }

   /**
    * Pussy-licking head tracking: the head follows the sword-swing offset
    * (lerped by the sword attack progress) and the lip sound fires on each
    * lick wave (sine zero-crossing).
    */
   void updatePussyPose(BaseGirlEntity entity) {
      if (Action.isAnyAction(entity, Action.PUSSY_LICKING)) {
         if (entity instanceof GalathEntity) {
            if (!this.mc.isPaused()) {
               GirlAnimationProcessor<BaseGirlEntity> processor = this.getAnimationProcessor();
               PortBone headBone = processor.getBone("head");
               float waveTime = portPartialTicks() + this.mc.player.tickCount;
               Vector3fSpecial swordOffset = this.getSwordPos((GalathEntity)entity, waveTime);
               headBone.setRotationX(headBone.getRotationX() + swordOffset.x);
               headBone.setRotationY(headBone.getRotationY() + swordOffset.y);
               headBone.setRotationZ(headBone.getRotationZ() + swordOffset.z);
               if (entity.getCurrentAction() == Action.PUSSY_LICKING && !entity.scenes().playingIntro()) {
                  float wave = (float)(Math.sin(waveTime * 0.3F) * 10.0);
                  if (wave > 0.0F && this.lastPussyLickingWave < 0.0F || wave < 0.0F && this.lastPussyLickingWave > 0.0F) {
                     entity.playSound(SoundHandler.randomSound(SoundHandler.GIRLS_ALLIE_LIPSOUND));
                  }

                  this.lastPussyLickingWave = wave;
               }
            }
         }
      }
   }

   Vector3fSpecial getSwordPos(GalathEntity galath, float partialTicks) {
      return RotationHelper.lerpVector3f(this.getSwordSwingOffset(partialTicks), Vector3fSpecial.ZERO, galath.getSwordAttackProgress(portPartialTicks()));
   }

   Vector3fSpecial getSwordSwingOffset(float time) {
      return new Vector3fSpecial(
         (float)Math.sin(time * 0.3F) * TrigMath.wrapDegrees(10.0F),
         (float)Math.sin(time * 0.15F) * TrigMath.wrapDegrees(7.0F),
         (float)Math.sin(time * -0.15) * TrigMath.wrapDegrees(7.0F)
      );
   }

   /**
    * Publishes the body bone's rotation/scale to the entity fields
    * ({@code bodyBoneRotY} = rotationY, {@code bodyBoneScaleY} = scaleY) — consumed by the wing/
    * geometry renderers.
    */
   void updateModelState(BaseGirlEntity entity) {
      if (entity instanceof GalathEntity) {
         GalathEntity galath = (GalathEntity)entity;
         GirlAnimationProcessor<BaseGirlEntity> processor = this.getAnimationProcessor();
         PortBone bodyBone = processor.getBone("body");
         galath.bodyBoneRotY = bodyBone.getRotationY();
         galath.bodyBoneScaleY = bodyBone.getScaleY();
      }
   }

   /**
    * HUG_MANG transition: positions the {@code body2} bone (Manglelie's
    * attachment) while the controller transitions into the hug.
    */
   void handleDashAnimation(BaseGirlEntity entity) {
      if (entity.actionController != null && entity.actionController.getAnimationState() == GirlAnimationController.PortAnimationState.Transitioning) {
         GirlAnimationProcessor<BaseGirlEntity> processor = this.getAnimationProcessor();
         Action action = entity.getCurrentAction();
         if (action == Action.HUG_MANG) {
            PortBone body2Bone = processor.getBone("body2");
            if (body2Bone == null) {
               return;
            }

            body2Bone.setPositionX(0.0F);
            body2Bone.setPositionY(-0.53F);
            body2Bone.setPositionZ(-40.05F);
         }
      }
   }

   /**
    * Masturbate pose: drives the molang variables (pitch, armpitch, armyaw,
    * yaw) from the look vector to the master player so the animation reacts
    * to his position.
    */
   /// GeckoLib 3 `parser.setValue(name, value)` → GeckoLib 5 molang variables (`MathParser.setVariable`).
   void updateIdlePose(BaseGirlEntity entity) {
      if (!ClientProxy.IS_PRELOADING) {
         if (entity.getCurrentAction() == Action.MASTERBATE) {
            Object masterPlayer = entity.getMasterPlayer();
            if (masterPlayer == null) {
               masterPlayer = this.mc.player;
            }

            Vec3 lookVec = EntityLookVectorHelper.getLookVectorTo(entity, (Player)masterPlayer, portPartialTicks()).add(entity.getCachedBoneOffset("head"));
            float yaw = (float)TrigMath.sinDegrees(Math.atan2(lookVec.z, lookVec.x)) - entity.getYawRotation();
            float pitch = (float)TrigMath.sinDegrees(
               Math.atan2(lookVec.y, Math.sqrt(lookVec.x * lookVec.x + lookVec.z * lookVec.z))
            );
            double magnitude = Math.abs(lookVec.x) + Math.abs(lookVec.y) + Math.abs(lookVec.z);
            double pitchMolang = magnitude * 7.0 + -20.0;
            double armpitchMolang = magnitude * 5.0 + -20.0;
            portSetMolang("pitch", pitchMolang + pitch - 80.0);
            portSetMolang("armpitch", armpitchMolang + pitch + -110.0);
            portSetMolang("armyaw", yaw + 80.0F);
            portSetMolang("yaw", yaw + 90.0F);
         }
      }
   }

   /// Old `GeckoLibCache.getInstance().parser.setValue(name, value)`.
   static void portSetMolang(String name, double value) {
      MathParser.setVariable(name, state -> value);
   }

   /**
    * Hides the futa bones unless the futa command is enabled.
    */
   void hideFutaBone() {
      if (!ClientProxy.IS_PRELOADING) {
         this.getAnimationProcessor().getBone("futaCock").setHidden(!com.goonercraft.ClientConfig.futa());
         this.getAnimationProcessor().getBone("futaBallLL").setHidden(!com.goonercraft.ClientConfig.futa());
         this.getAnimationProcessor().getBone("futaBallLR").setHidden(!com.goonercraft.ClientConfig.futa());
      }
   }

   void hideWings(BaseGirlEntity entity) {
      this.getAnimationProcessor().getBone("wings").setHidden(!((IGalath)entity).areWingsAnimated());
   }

   /**
    * Nipple/bra/slip visibility by wing state: while the wings are hidden
    * (idle/corrupted) the nipples hide and the bra/slip show; wing-animated
    * states expose the nipples.
    */
   void updateSwordBones(BaseGirlEntity entity) {
      GirlAnimationProcessor<BaseGirlEntity> processor = this.getAnimationProcessor();
      PortBone nippleRBone = processor.getBone("nippleR");
      PortBone nippleLBone = processor.getBone("nippleL");
      PortBone braBoobLBone = processor.getBone("braBoobL");
      PortBone braBoobRBone = processor.getBone("braBoobR");
      PortBone slipBone = processor.getBone("slip");
      boolean wingsAnimated = ((IGalath)entity).isWingsAnimated();
      if (wingsAnimated) {
         Action.isAnyAction(entity, Action.PUSSY_LICKING, Action.MASTERBATE_SITTING, Action.MASTERBATE_SITTING_CUM);
         if (nippleRBone != null) {
            if (braBoobLBone != null) {
               PortBone nippleRBone3 = nippleRBone;
               nippleRBone3.setHidden(false);
               PortBone nippleLBone3 = nippleLBone;
               nippleLBone3.setHidden(false);
               braBoobLBone.setHidden(wingsAnimated);
               braBoobRBone.setHidden(wingsAnimated);
               PortBone slipBone3 = slipBone;
               slipBone3.setHidden(true);
            }
         }
      } else {
         boolean isPussyAction = Action.isAnyAction(entity, Action.PUSSY_LICKING, Action.MASTERBATE_SITTING, Action.MASTERBATE_SITTING_CUM);
         if (nippleRBone != null) {
            if (braBoobLBone != null) {
               PortBone nippleRBone2 = nippleRBone;
               nippleRBone2.setHidden(true);
               PortBone nippleLBone2 = nippleLBone;
               nippleLBone2.setHidden(true);
               braBoobLBone.setHidden(wingsAnimated);
               braBoobRBone.setHidden(wingsAnimated);
               PortBone slipBone2 = slipBone;
               slipBone2.setHidden(isPussyAction);
            }
         }
      }
   }

   /**
    * Knock-out-flight pose: while flying with the KNOCK_OUT_FLY action the
    * body pitches -90 (hovering) or follows the interpolated flight vector.
    */
   void handleWingState(BaseGirlEntity entity) {
      if (entity instanceof GalathEntity) {
         if (entity.getDataManager().get(GalathEntity.KNOCKED_DOWN)) {
            if (entity.getCurrentAction() == Action.KNOCK_OUT_FLY) {
               PortBone bodyBone = this.getAnimationProcessor().getBone("body");
               Vec3 lastPos = new Vec3(entity.xOld, entity.yOld, entity.zOld);
               Vec3 motion = entity.getPositionVector().subtract(lastPos);
               boolean isHovering = Math.abs(motion.x) + Math.abs(motion.z) < 0.01F;
               if (isHovering) {
                  bodyBone.setRotationX(TrigMath.wrapDegrees(-90.0F));
                  bodyBone.setPositionY(0.0F);
                  bodyBone.setPositionZ(0.0F);
               } else {
                  Vec3 interpolated = getInterpolatedPosition(entity);
                  bodyBone.setRotationX(-((float)interpolated.x));
                  bodyBone.setPositionY((float)interpolated.y);
                  bodyBone.setPositionZ((float)interpolated.z);
               }
            }
         }
      }
   }

   /**
    * Rape-charge pose: the rotation tool/body follow the interpolated charge
    * vector, with the body yaw from the charge progress value ({@code RAPE_CHARGE_PROGRESS}).
    */
   void updateHurtPose(BaseGirlEntity entity) {
      if (entity instanceof GalathEntity) {
         if (entity.getCurrentAction() == Action.RAPE_CHARGE) {
            Vec3 interpolated = getInterpolatedPosition(entity);
            PortBone bodyBone = this.getAnimationProcessor().getBone("body");
            PortBone rotationToolBone = this.getAnimationProcessor().getBone("rotationTool");
            rotationToolBone.setRotationX((float)interpolated.x);
            bodyBone.setPositionY((float)interpolated.y);
            bodyBone.setPositionZ((float)interpolated.z);
            float chargeProgress = entity.getDataManager().get(GalathEntity.RAPE_CHARGE_PROGRESS);
            bodyBone.setRotationY(TrigMath.wrapDegrees(chargeProgress * 180.0F));
         }
      }
   }

   /**
    * Sword-dash body motion: while the dash progress is in the 24..32 window
    * the body lerps from the dash-start offset back to zero (8-tick dash).
    */
   void handleFlightPose(BaseGirlEntity entity) {
      if (entity instanceof GalathEntity) {
         GalathEntity galath = (GalathEntity)entity;
         if (galath.getCurrentAction() != Action.ATTACK_SWORD) {
            this.swordDashStartTime = -1L;
            this.swordDashEndTime = -1L;
         } else {
            int dashTick = galath.getSwordAttackTick();
            if (dashTick == 24 && this.swordDashStartTime == -1L) {
               this.swordDashStartTime = this.mc.level.getGameTime();
               this.swordDashEndTime = this.swordDashStartTime + 8L;
            }

            if (false) {   // the dash moves her for real now ([GalathFlightData#ATTACK_SWORD])
               PortBone bodyBone = this.getAnimationProcessor().getBone("body");
               Vec3 dashOffset = GirlModel.getBoneOffsetWorld(galath, galath.getFlightTargetPos());
               float dashProgress = ((float)Minecraft.getInstance().level.getGameTime() + portPartialTicks() - (float)this.swordDashStartTime) / (float)(this.swordDashEndTime - this.swordDashStartTime);
               dashOffset = RotationHelper.lerpVec3dDouble(dashOffset, Vec3.ZERO, dashProgress);
               bodyBone.setRotationX((float)dashOffset.x);
               bodyBone.setPositionY((float)dashOffset.y);
               bodyBone.setPositionZ((float)dashOffset.z);
            }
         }
      }
   }

   /**
    * Flight/boost pose: lerps the rotation tool between the flight data
    * vectors (with an extra 45-degree pitch during the boost window).
    */
   void handleActionPose(BaseGirlEntity entity) {
      float boostPitch = 0.0F;
      float boostRoll = 0.0F;
      switch (entity.getCurrentAction()) {
         case BOOST:
            if (entity.actionTicks() > 13 && entity.actionTicks() < 40) {
               // the dash leans the way it goes (radians, as the flight data): nose down forwards, back first backwards,
               // rolled hard onto its side to the left or right, eased in and out over the dash
               float k = (float)Math.sin(Math.PI * (entity.actionTicks() - 13 + portPartialTicks()) / 27.0);
               Vec3 v = entity.getDeltaMovement();
               double flat = Math.sqrt(v.x * v.x + v.z * v.z);
               if (flat > 0.05) {
                  double yaw = Math.toRadians(entity.getYRot());
                  double forward = (-Math.sin(yaw) * v.x + Math.cos(yaw) * v.z) / flat;   // 1 ahead, -1 behind
                  double side = (Math.cos(yaw) * v.x + Math.sin(yaw) * v.z) / flat;       // her left / right
                  boostPitch = (float)(0.55 * forward) * k;
                  boostRoll = (float)(-0.8 * side) * k;
               } else {
                  boostPitch = ((IGalath)entity).getFlightData().x < -0.05 ? -0.4F * k : 0.4F * k;
               }
            }
         case FLY:
         case CONTROLLED_FLIGHT:
            float partialTicks = portPartialTicks();
            PortBone rotationToolBone = this.getAnimationProcessor().getBone("rotationTool");
            Vector4d flightData = ((IGalath)entity).getFlightData();
            rotationToolBone.setRotationX((float)RotationHelper.lerpDouble(flightData.z + boostPitch, flightData.x + boostPitch, partialTicks));
            rotationToolBone.setRotationZ((float)RotationHelper.lerpDouble(flightData.w + boostRoll, flightData.y + boostRoll, partialTicks));
            // ridden, she tilts round his seat on her back (as Amalyth), not round her feet: he stays on her
            rotationToolBone.setPivotY(entity.isVehicle() ? RIDDEN_PIVOT_Y : 0.0F);
            return;
         default:
            // out of flight: level again (no animation of hers moves this bone, so her last tilt would stay)
            PortBone tool = this.getAnimationProcessor().getBone("rotationTool");
            if (tool != null) {
               tool.setRotationX(0.0F);
               tool.setRotationZ(0.0F);
               tool.setPivotY(0.0F);
            }
      }
   }


   /// Her rig's tilt pivot while ridden (pixels): about his seat on her back.
   static final float RIDDEN_PIVOT_Y = 20.0F;

   @Override
   public String[] HeadArmor() {
      return new String[]{"armorHelmet"};
   }

}
