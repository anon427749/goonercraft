package com.goonercraft.entity;

import static com.goonercraft.entity.KoboldEntity.*;
import com.geckolib.animatable.GeoAnimatable;
import com.geckolib.animatable.manager.AnimatableManager;
import com.geckolib.animation.object.PlayState;
import com.goonercraft.client.gui.SceneFadeOverlay;
import com.goonercraft.entity.anim.PortAnimationEvent;
import com.goonercraft.entity.anim.GirlAnimationController;
import com.goonercraft.util.SoundHandler;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.phys.Vec3;

/// CLIENT: the kobold's animations: which animation each controller plays ([#predicate]), what the sound keyframes
/// do ([#registerControllers]) and her scene files' `hook` effects ([#onSceneHook], looks only). `self` is the kobold.
final class KoboldAnimations {
   private KoboldAnimations() {
   }

   static <E extends GeoAnimatable> PlayState predicate(KoboldEntity self, PortAnimationEvent<E> event) {
      if (self.actionController == null) {
         self.initAnimationControllers();
      }

      float shrink = 0.25F - self.getDataManager().get(KOBOLD_SIZE);
      // 1.12: GeckoLibCache parser.setValue("size", shrink) (now a per-entity actor variable, see portRegisterSizeVariable).
      portRegisterSizeVariable();
      switch (event.getController().getName()) {
         case "eyes":
            if (self.getCurrentAction() != Action.NULL) {
               self.createAnimation("animation.kobold.null", true, event);
            } else {
               self.createAnimation("animation.kobold.blink", true, event);
            }
            break;
         case "movement":
            if (self.getCurrentAction() != Action.NULL) {
               self.createAnimation("animation.kobold.null", true, event);
            } else if (self.isRiding()) {
               self.createAnimation("animation.kobold.sit", true, event);
            } else {
               double moved = Math.abs(self.xo - self.getX()) + Math.abs(self.zo - self.getZ());
               if (!(Boolean)self.entityDataManager.get(IS_ANCHORED) && moved > 0.0) {
                  if (self.onGround() && Math.abs(Math.abs(self.yo) - Math.abs(self.getY())) < 0.1F) {
                     self.setYRot(self.yHeadRot);
                     double speed = 1.0 + shrink * 2.0F;
                     self.movementController.setAnimationSpeed(speed);
                     if (self.isBlockedByCeiling()) {
                        self.createAnimation("animation.kobold.crouch_walk", true, event);
                     } else if ((Boolean)self.entityDataManager.get(IS_ARMED)) {
                        self.createAnimation("animation.kobold.run_armed", true, event);
                     } else if (moved > 0.2F) {
                        self.createAnimation("animation.kobold.run", true, event);
                     } else {
                        self.createAnimation("animation.kobold.walk", true, event);
                     }
                  } else {
                     self.createAnimation("animation.kobold.fly", true, event);
                  }
               } else if (self.isBlockedByCeiling()) {
                  self.createAnimation("animation.kobold.crouch_idle", true, event);
               } else {
                  self.createAnimation(self.entityDataManager.get(IS_ARMED) ? "animation.kobold.idle_armed" : "animation.kobold.idle", true, event);
               }
            }
            break;
         case "action":
            if (self.scenes().animate(event)) {
               break;
            }

            switch (self.getCurrentAction()) {
               case NULL:
                  self.createAnimation("animation.kobold.null", true, event);
                  break;
               case ATTACK:
                  self.createAnimation("animation.kobold.attack", false, event);
                  break;
               case RIDE:
               case SIT:
                  self.createAnimation("animation.kobold.sit", true, event);
                  break;
               case MINE:
                  self.createAnimation("animation.kobold.fall_tree", true, event);
                  break;
               case PAYMENT:
                  self.createAnimation("animation.kobold.paymentBackpack", true, event);
                  break;
               case SLEEP:
                  self.createAnimation("animation.kobold.sleep", true, event);
                  break;
            }
      }

      return PlayState.CONTINUE;
   }

   static void registerControllers(KoboldEntity self, AnimatableManager.ControllerRegistrar data) {
      if (self.actionController == null) {
         self.initAnimationControllers();
      }

      portRegisterSizeVariable();
      GirlAnimationController.ISoundListener<KoboldEntity> soundListener = sound -> {
         if (self.scenes().onMarker(sound.sound)) {
            return;
         }

         switch (sound.sound) {
            case "attackSound":
               self.playSound(SoundEvents.PLAYER_ATTACK_STRONG);
               break;
            case "paymentMSG1":
               self.sendChatMessageToPlayer(self.getInteractionPlayerUUID(), com.goonercraft.entity.GirlVoice.line(self, "kobold.dialogue.payment"));
               self.playRandomSound(SoundHandler.MISC_PLOB);
               break;
            case "plob":
               self.playRandomSound(SoundHandler.MISC_PLOB);
               break;
            case "blackScreen":
               if (self.isControlledByLocalPlayer()) {
                  SceneFadeOverlay.enableInteraction();
               }
               break;
            case "paymentDone":
               if (self.isControlledByLocalPlayer()) {
                  self.startChosenScene();
               }
               break;
            case "giggle":
               self.playRandomSounds(SoundHandler.GIRLS_KOBOLD_GIGGLE);
               break;
            case "haa":
               self.playRandomSound(SoundHandler.GIRLS_KOBOLD_HAA, 0.7F);
               break;
            case "interested":
               self.playRandomSounds(SoundHandler.GIRLS_KOBOLD_INTERESTED);
               break;
            case "yep":
               self.playRandomSounds(SoundHandler.GIRLS_KOBOLD_YEP);
               break;
         }
      };
      self.movementController.transitionLengthTicks = 10.0;
      self.actionController.registerSoundListener(soundListener);
      data.add(self.actionController);
      data.add(self.movementController);
      data.add(self.eyesController);
   }

   /// Camera / player placements and the blowjob loop side of her scene files (`hook` effects).
   static void onSceneHook(KoboldEntity self, String hook) {
      switch (hook) {
         case "blowjob_side_reset" -> {
            self.blowjobSwitching = false;
            self.blowjobRightSide = true;
         }
         case "blowjob_switch" -> {
            self.blowjobSwitching = self.getRNG().nextBoolean();
            self.actionController.clearAnimationCache();
         }
         case "blowjob_end_switch" -> {
            self.blowjobSwitching = false;
            self.blowjobRightSide = !self.blowjobRightSide;
            self.actionController.clearAnimationCache();
         }
         case "show_egg" -> self.isRenderEgg = true;
         case "blowjob_camera_1" -> self.placePartner(new Vec3(0.0, 0.625, -1.0), 180.0F, 0.0F);
         case "blowjob_camera_2" -> self.placePartner(new Vec3(0.5, 0.5, -0.6875), 140.0F, 0.0F);
         case "anal_camera" -> self.placePartner(new Vec3(0.0, 0.5625, 0.5625), 0.0F, 0.0F);
         case "mating_camera" -> self.placePartner(new Vec3(0.0, 0.4375, -0.6875), 180.0F, 10.0F);
         case "mating_cum_camera" -> self.placePartner(new Vec3(0.0, 1.1875, 0.125), 180.0F, 70.0F);
         default -> {
         }
      }
   }
}
