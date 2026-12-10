package com.goonercraft.client.model;

import com.goonercraft.entity.anim.PortAnimationEvent;
import com.goonercraft.compat.PortIds;
import com.goonercraft.entity.BaseGirlEntity;
import com.goonercraft.entity.GoblinEntity;
import com.goonercraft.entity.api.IGoblin;
import com.goonercraft.entity.Action;
import com.goonercraft.util.RotationHelper;
import com.goonercraft.util.ThreadNames;
import com.goonercraft.util.TrigMath;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.player.PlayerModelType;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/**
 * Geckolib model for the goblin: nude/armored geo variants whose per-frame
 * pass drives the throw/pick-up/vanishing/breeding poses — pregnancy bone,
 * first-person body hiding, throw-leg swing from the owner's limb motion,
 * head look-at for awaiting players, and the body offset during breeding
 * scenes in first person.
 * <p>
 * <b>Pose matrix.</b> Body/head bones are hidden or repositioned per action
 * and per perspective (owner in first person vs. onlookers); the goblin
 * renderer relies on these exact hidden states for the shoulder/pick-up
 * views — keep the action switch intact.
 */
public class GoblinNpcModel extends GirlModel<BaseGirlEntity> {
   final float legSwingAngle = 60.0F;
   Minecraft mc = Minecraft.getInstance();

   @Override
   protected Identifier[] getModelLocations() {
      return new Identifier[]{
         PortIds.of("goonercraft", "geo/goblin/goblin.geo.json"), PortIds.of("goonercraft", "geo/goblin/armored.geo.json")
      };
   }

   @Override
   public Identifier getTextureLocation(BaseGirlEntity entity) {
      return PortIds.of("goonercraft", "textures/entity/goblin/goblin.png");
   }

   @Override
   public Identifier getAnimationFileLocation(BaseGirlEntity entity) { return PortIds.of("goonercraft", "animations/goblin/goblin.animation.json");
   }

   @Override
   protected boolean canRender(BaseGirlEntity girl) {
      if (!(girl instanceof GoblinEntity)) {
         return super.canRender(girl);
      }

      GoblinEntity goblin = (GoblinEntity)girl;
      UUID uuid = goblin.getInteractionPlayerUUID();
      if (uuid == null) {
         uuid = goblin.getOwnerUUID();
      }

      if (uuid == null) {
         return true;
      }

      Level world = goblin.level();
      Player player = world.getPlayerByUUID(uuid);
      return !(player instanceof AbstractClientPlayer clientPlayer) ? true : clientPlayer.getSkin().model() == PlayerModelType.WIDE;
   }

   /// Old `mc.gameSettings.thirdPersonView == 0`.
   private boolean portFirstPerson() {
      return this.mc.options.getCameraType().isFirstPerson();
   }

   private boolean portIsLocalPlayer(UUID uuid) {
      return this.mc.player != null && this.mc.player.getUUID().equals(uuid);
   }

   /**
    * Per-frame pose pass (see class javadoc): pregnancy bone, breeding body
    * offset, look/throw/vanish bone states, throw leg swing and walk/idle
    * poses. Two near-identical branches cover owned goblins vs. other
    * entities — keep them in sync.
    */
   @Override
   public void setLivingAnimations(BaseGirlEntity entity, Integer uniqueID, PortAnimationEvent event) {
      super.setLivingAnimations(entity, uniqueID, event);
      GirlAnimationProcessor<BaseGirlEntity> processor = this.getAnimationProcessor();
      if (processor == null) {
         return;
      }

      if (entity instanceof GoblinEntity) {
         PortBone preggyBone2 = processor.getBone("preggy");
         if (preggyBone2 != null) {
            preggyBone2.setHidden(!entity.getDataManager().get(GoblinEntity.IS_QUEEN_PREGNANT));
         }

         PortBone bodyBone2 = processor.getBone("body");
         PortBone headBone2 = processor.getBone("head");
         if (bodyBone2 == null) {
            return;
         }

         Action action2 = entity.getCurrentAction();
         if ((action2 == Action.BREEDING_SLOW_2 || action2 == Action.BREEDING_FAST_2 || action2 == Action.BREEDING_CUM_2) && this.portFirstPerson()) {
            bodyBone2.setPositionY(bodyBone2.getPositionY() + 1.5F);
         }

         IGoblin goblin2 = (IGoblin)entity;
         if (action2 == Action.AWAIT_PICK_UP || action2 == Action.VANISH) {
            this.updateBoneLook(entity, bodyBone2, headBone2);
         }

         if (action2 == Action.SIT) {
            this.updateBoneLook(entity, headBone2);
         }

         if (action2 == Action.START_THROWING) {
            if (this.portIsLocalPlayer(goblin2.getOwnerUUID())) {
               this.applyGoblinBone(bodyBone2, processor, entity, goblin2);
            } else {
               this.applyBoneState(bodyBone2, processor, entity);
            }
         } else {
            bodyBone2.setHidden(false);
         }

         if (!bodyBone2.isHidden() && action2 == Action.START_THROWING || action2 == Action.THROWN) {
            Vec3 interpolatedPos2 = getInterpolatedPosition(entity);
            bodyBone2.setRotationX((float)interpolatedPos2.x);
            bodyBone2.setPositionY((float)interpolatedPos2.y);
            bodyBone2.setPositionZ((float)interpolatedPos2.z);
         }

         if (action2 == Action.START_THROWING || action2 == Action.PICK_UP) {
            this.updateThrowPose(processor, goblin2, entity);
         }
      } else {
         PortBone preggyBone = processor.getBone("preggy");
         if (preggyBone != null) {
            // 1.12 read a GoblinEntity flag here as well; the data id it used (126) belonged to a key of the former goblin player form on these entities
            preggyBone.setHidden(!entity.getDataManager().get(portFlagKey(entity)));
         }

         PortBone bodyBone = processor.getBone("body");
         PortBone headBone = processor.getBone("head");
         if (bodyBone == null) {
            return;
         }

         Action action = entity.getCurrentAction();
         if ((action == Action.BREEDING_SLOW_2 || action == Action.BREEDING_FAST_2 || action == Action.BREEDING_CUM_2) && this.portFirstPerson()) {
            bodyBone.setPositionY(bodyBone.getPositionY() + 1.5F);
         }

         IGoblin goblin = (IGoblin)entity;
         if (action == Action.VANISH) {
            this.updateBoneLook(entity, bodyBone, headBone);
         }

         if (action == Action.START_THROWING) {
            if (this.portIsLocalPlayer(goblin.getOwnerUUID())) {
               this.applyGoblinBone(bodyBone, processor, entity, goblin);
            } else {
               this.applyBoneState(bodyBone, processor, entity);
            }
         } else {
            bodyBone.setHidden(false);
         }

         if (!bodyBone.isHidden() && action == Action.START_THROWING || action == Action.THROWN) {
            Vec3 interpolatedPos = getInterpolatedPosition(entity);
            bodyBone.setRotationX((float)interpolatedPos.x);
            bodyBone.setPositionY((float)interpolatedPos.y);
            bodyBone.setPositionZ((float)interpolatedPos.z);
         }

         if (action == Action.START_THROWING || action == Action.PICK_UP) {
            this.updateThrowPose(processor, goblin, entity);
         }

         this.updateWalkPose(processor, entity);
      }
   }

   /// 1.12 data keys were plain ids: the GoblinEntity flag (id 126) read on the former goblin player form meant that form's key with the same id.
   private static net.minecraft.network.syncher.EntityDataAccessor<Boolean> portFlagKey(BaseGirlEntity entity) {
      return GoblinEntity.IS_QUEEN_PREGNANT;
   }

   /**
    * While the goblin is picked up, onlookers see it lowered by 32 px (dangling
    * in the owner's hands); the owner in first person keeps the POV placement.
    */
   void updateWalkPose(GirlAnimationProcessor<BaseGirlEntity> processor, BaseGirlEntity goblin) {
      if (goblin.getCurrentAction() == Action.PICK_UP) {
         if (!this.portFirstPerson() || !this.portIsLocalPlayer(((IGoblin)goblin).getOwnerUUID())) {
            PortBone bodyBone = processor.getBone("body");
            if (bodyBone != null) {
               PortBone steveBone = processor.getBone("steve");
               if (steveBone != null) {
                  bodyBone.setPositionY(bodyBone.getPositionY() - 32.0F);
                  steveBone.setPositionY(steveBone.getPositionY() - 32.0F);
               }
            }
         }
      }
   }

   /**
    * Throw/catch leg swing: the goblin's legs swing opposite the owner's
    * interpolated limb swing (60-degree amplitude) while throwing or being
    * picked up.
    */
   void updateThrowPose(GirlAnimationProcessor<BaseGirlEntity> processor, IGoblin goblin, BaseGirlEntity entity) {
      UUID ownerUuid = goblin.getOwnerUUID();
      if (ownerUuid != null) {
         Player owner = entity.level().getPlayerByUUID(ownerUuid);
         if (owner != null) {
            float partialTicks = this.mc.getDeltaTracker().getGameTimeDeltaPartialTick(false);
            float limbSwingAmount = owner.walkAnimation.speed(partialTicks);
            float limbSwing = owner.walkAnimation.position();
            float swingSin = (float)Math.sin(limbSwing);
            PortBone leftLegBone = processor.getBone("LeftLeg");
            PortBone rightLegBone = processor.getBone("RightLeg");
            float swingAngle = TrigMath.wrapDegrees(60.0F * swingSin * limbSwingAmount);
            if (leftLegBone != null) {
               leftLegBone.setRotationX(swingAngle);
            }

            if (rightLegBone != null) {
               rightLegBone.setRotationX(-swingAngle);
            }
         }
      } else {
         entity.getInteractionPlayerUUID();
      }
   }

   /**
    * Head-only look at the nearest player within 15 blocks, gated by the
    * goblin's facing (only looks when the player is in front of it).
    */
   void updateBoneLook(BaseGirlEntity entity, PortBone headBone) {
      if (headBone == null) {
         return;
      }

      Player player = entity.level().getNearestPlayer(entity, 15.0);
      if (player != null) {
         Vec3 playerPos = player.position();
         Vec3 entityPos = entity.position();
         Vec3 delta = playerPos.subtract(entityPos);
         float yaw = entity.getYRot();
         boolean inFront = false;
         switch ((int)yaw) {
            case -90:
               inFront = playerPos.x > entityPos.x;
               break;
            case 0:
               inFront = playerPos.z > entityPos.z;
               break;
            case 90:
               inFront = playerPos.x < entityPos.x;
               break;
            case 180:
               inFront = playerPos.z < entityPos.z;
         }

         if (!inFront) {
            headBone.setRotationY(0.0F);
         } else {
            float facingOffset = 0.0F;
            switch ((int)yaw) {
               case 0:
                  facingOffset = -90.0F;
                  break;
               case 90:
                  facingOffset = 180.0F;
                  break;
               case 180:
                  facingOffset = 90.0F;
            }

            float yawAngle = (float)(-(Mth.atan2(delta.z, delta.x) * (180.0 / Math.PI) + facingOffset));
            float pitch = ThreadNames.clampFloat((float)(player.getEyeHeight() + playerPos.y - (entity.getEyeHeight() + entityPos.y)), -0.75F, 0.75F);
            headBone.setRotationY(TrigMath.wrapDegrees(yawAngle));
            headBone.setRotationX(pitch);
         }
      }
   }

   /**
    * Body+head look at the nearest player (vanishing pose): body yaw + head
    * pitch, clamped by the height difference.
    */
   void updateBoneLook(BaseGirlEntity entity, PortBone bodyBone, PortBone headBone) {
      Player player = entity.level().getNearestPlayer(entity, 15.0);
      if (player != null) {
         Vec3 playerPos = player.position();
         Vec3 entityPos = entity.position();
         Vec3 delta = playerPos.subtract(entityPos);
         float yaw = (float)(-(Math.atan2(delta.z, delta.x) * (180.0 / Math.PI))) + 90.0F;
         float pitch = ThreadNames.clampFloat((float)(player.getEyeHeight() + playerPos.y - (entity.getEyeHeight() + entityPos.y)), -0.75F, 0.75F);
         bodyBone.setRotationY(TrigMath.wrapDegrees(yaw));
         if (headBone != null) {
            headBone.setRotationX(pitch);
         }
      }
   }

   /**
    * Start-throw body state for non-owners: locally registered goblins hide
    * the body; real ones show it with the steve skin hidden.
    */
   void applyBoneState(PortBone bodyBone, GirlAnimationProcessor<BaseGirlEntity> processor, BaseGirlEntity goblin) {
      if (goblin.isLocallyRegistered()) {
         bodyBone.setHidden(true);
      } else {
         bodyBone.setHidden(false);
         PortBone steveBone = processor.getBone("steve");
         if (steveBone != null) {
            steveBone.setHidden(true);
         }
      }
   }

   /**
    * Start-throw body state for the owner: body hidden for locally registered
    * previews, else hidden until the throw progress passes 15 ticks; steve
    * skin always hidden during the throw.
    */
   void applyGoblinBone(PortBone bodyBone, GirlAnimationProcessor<BaseGirlEntity> processor, BaseGirlEntity goblin, IGoblin goblinApi) {
      if (goblin.isLocallyRegistered()) {
         bodyBone.setHidden(true);
      } else {
         bodyBone.setHidden(goblinApi.getThrowProgress() < 15);
      }

      if (!goblin.isLocallyRegistered()) {
         PortBone steveBone = processor.getBone("steve");
         if (steveBone != null) {
            steveBone.setHidden(true);
         }
      }
   }

   @Override
   public String[] HeadArmor() {
      return new String[]{"armorHelmet"};
   }

   @Override
   public String[] TopArmor() {
      return new String[]{"armorBoobL", "armorBoobR"};
   }

   @Override
   public String[] Top() {
      return new String[]{"nippleL", "nippleR"};
   }

   @Override
   public String[] BottomArmor() {
      return new String[]{"armorCheekR", "armorCheekL", "armorLegL", "armorLegR", "armorShinL", "armorShinR", "armorTorso"};
   }

   @Override
   public String[] Bottom() {
      return new String[]{"fuckhole", "vagina", "meatCheekR", "meatCheekL", "meatLegL", "meatLegR", "meatShinL", "meatShinR"};
   }

   @Override
   public String[] ShoesArmor() {
      return new String[]{"armorFootL", "armorFootR"};
   }

   @Override
   public String[] Shoes() {
      return new String[]{"meatFootL", "meatFootR"};
   }

}
