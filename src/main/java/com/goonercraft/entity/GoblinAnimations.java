package com.goonercraft.entity;

import static com.goonercraft.entity.GoblinEntity.*;
import com.goonercraft.client.entity.PortFamilyCClient;
import com.goonercraft.client.entity.PortEntityClient;
import com.geckolib.animatable.GeoAnimatable;
import com.geckolib.animatable.manager.AnimatableManager;
import com.geckolib.animation.object.PlayState;
import com.goonercraft.client.gui.SceneFadeOverlay;
import com.goonercraft.client.gui.HornyMeterHud;
import com.goonercraft.entity.anim.PortAnimationEvent;
import com.goonercraft.entity.anim.GirlAnimationController;
import com.goonercraft.util.SoundHandler;
import net.minecraft.world.entity.player.Player;

/// CLIENT: the goblin's animations: which animation each controller plays ([#predicate]) and what the sound
/// keyframes do ([#registerControllers]). `self` is the goblin.
final class GoblinAnimations {
   private GoblinAnimations() {
   }

   static <E extends GeoAnimatable> PlayState predicate(GoblinEntity self, PortAnimationEvent<E> event) {
      if (self.actionController == null) {
         self.initAnimationControllers();
      }

      switch (event.getController().getName()) {
         case "eyes":
            if (self.getCurrentAction() != Action.NULL) {
               self.createAnimation("animation.goblin.null", true, event);
            } else {
               self.createAnimation("animation.goblin.blink", true, event);
            }
            break;
         case "movement":
            if (self.getCurrentAction() != Action.NULL) {
               self.createAnimation("animation.goblin.null", true, event);
            } else {
               double moved = Math.abs(self.xo - self.getX()) + Math.abs(self.zo - self.getZ());
               if (!self.entityDataManager.get(IS_ANCHORED) && moved > 0.0) {
                  if (self.onGround() && Math.abs(Math.abs(self.yo) - Math.abs(self.getY())) < 0.1F) {
                     if (moved > 0.2F) {
                        self.createAnimation("animation.goblin.walk", true, event);
                     } else {
                        self.createAnimation("animation.goblin.walk", true, event);
                     }

                     self.setYRot(self.yHeadRot);
                  } else {
                     self.createAnimation("animation.goblin.fly", true, event);
                  }
               } else {
                  self.createAnimation("animation.goblin.idle", true, event);
               }
            }
            break;
         case "action":
            if (self.scenes().animate(event)) {
               break;
            }

            String camMode = PortFamilyCClient.viewSuffix(self.getOwnerUUID());
            switch (self.getCurrentAction()) {
               case NULL:
                  self.createAnimation("animation.goblin.null", true, event);
                  break;
               case SHOULDER_IDLE:
                  self.createAnimation("animation.goblin.shoulder_idle", true, event);
                  break;
               case PICK_UP:
                  self.createAnimation(String.format("animation.goblin.pick_up_%sperson", camMode), true, event);
                  break;
               case SIT:
                  self.createAnimation("animation.goblin.sit", true, event);
                  break;
               case RUN:
                  if (self.onGround()) {
                     self.createAnimation("animation.goblin.running", true, event);
                  } else {
                     self.createAnimation("animation.goblin.fly", true, event);
                  }
                  break;
               case CATCH:
                  self.createAnimation(String.format("animation.goblin.catch_%sperson", camMode), true, event);
                  break;
               case CATCH_BJ:
                  self.createAnimation(String.format("animation.goblin.catch_%spersonBj", camMode), true, event);
                  break;
               case CATCH_BJ_IDLE:
                  self.createAnimation(String.format("animation.goblin.catch_%spersonBj_idle", camMode), true, event);
                  break;
               case START_THROWING:
                  self.createAnimation(String.format("animation.goblin.throw_%sperson", camMode), true, event);
                  break;
               case THROWN:
                  self.createAnimation("animation.goblin.thrown", true, event);
                  break;
               case JUMP_0:
                  self.createAnimation("animation.goblin.jump_1", true, event);
                  break;
               case JUMP_1:
                  self.createAnimation("animation.goblin.jump_2", true, event);
                  break;
               case JUMP_2:
                  self.createAnimation("animation.goblin.jump_3", true, event);
                  break;
               case VANISH:
               case AWAIT_PICK_UP:
                  self.createAnimation("animation.goblin.await_pick_up", true, event);
                  break;
               case STAND_UP:
                  self.createAnimation("animation.goblin.stand_up", false, event);
            }
      }

      return PlayState.CONTINUE;
   }

   /**
    * CLIENT: registers the controllers plus the sound listener driving the
    * catch dialogue, paizuri, nelson and breeding scenes. Key transitions:
    * {@code catchDone} -&gt; {@link Action#CATCH_BJ} when the catch was a
    * blowjob, {@code paizuri_startDone} -&gt; {@link Action#PAIZURI_IDLE},
    * {@code neslon_introDone} -&gt; {@link Action#NELSON_SLOW},
    * {@code breedingIntroDone} -&gt; {@link Action#BREEDING_SLOW_0}, jump on
    * the ready keyframes switches fast/hard, {@code paizuriCumDone}/
    * {@code nelson_cumDone} -&gt; {@code resetCameraAndPhysics()} + NULL.
    * Movement controller uses a 2-tick transition.
    */
   static void registerControllers(GoblinEntity self, AnimatableManager.ControllerRegistrar data) {
      if (self.actionController == null) {
         self.initAnimationControllers();
      }

      GirlAnimationController.ISoundListener soundListener = sound -> {
         if (self.scenes().onMarker(sound.sound)) {
            return;
         }

         switch (sound.sound) {
            case "catchEh":
               self.sendChatMessage(com.goonercraft.entity.GirlVoice.line(self, "goblin.dialogue.catch_eh"));
               self.playRandomSound(SoundHandler.MISC_PLOB);
               break;
            case "catchAkward":
               self.sendChatMessage(com.goonercraft.entity.GirlVoice.line(self, "goblin.dialogue.catch_awkward"));
               self.playRandomSound(SoundHandler.MISC_PLOB);
               break;
            case "catchWell":
               self.sendChatMessage(com.goonercraft.entity.GirlVoice.line(self, "goblin.dialogue.catch_well"));
               self.playRandomSound(SoundHandler.MISC_PLOB);
               break;
            case "catchRather":
               self.sendChatMessage(com.goonercraft.entity.GirlVoice.line(self, "goblin.dialogue.catch_rather"));
               self.playRandomSound(SoundHandler.MISC_PLOB);
               break;
            case "catchMe":
               self.sendChatMessage(com.goonercraft.entity.GirlVoice.line(self, "goblin.dialogue.catch_me"));
               self.playRandomSound(SoundHandler.MISC_PLOB);
               break;
            case "catchDone":
               if ("bj".equals(self.entityDataManager.get(GIRL_HAND_STATES))) {
                  self.setCurrentAction(Action.CATCH_BJ);
               }
               break;
            case "catchBjDone":
               self.setCurrentAction(Action.CATCH_BJ_IDLE);
               if (self.isControlledByLocalPlayer()) {
                  Player player = PortEntityClient.localPlayer();
                  PortEntityClient.goblinOffer(self, player, self.entityDataManager.get(STOLEN_ITEM));   // her offer in her dialogue box
               }
               break;
            case "touch":
               self.playRandomSoundAtVolume(SoundHandler.MISC_TOUCH, 3.0F);
               break;
            case "pound":
               self.playRandomSound(SoundHandler.MISC_POUNDING);
               if (self.isControlledByLocalPlayer()) {
                  HornyMeterHud.addToHornyMeter(0.04F);
               }
               break;
            case "blackScreen":
               if (self.isControlledByLocalPlayer()) {
                  SceneFadeOverlay.enableInteraction();
               }
               break;
            case "jumpCam":
               if (self.isControlledByLocalPlayer()) {
                  PortFamilyCClient.setLocalRotation(self.getYawRotation() + 170.0F, -20.0F, true);
                  PortFamilyCClient.setThirdPersonView(2);
               }
               break;
         }
      };
      self.actionController.registerSoundListener(soundListener);
      self.movementController.transitionLengthTicks = 10.0;
      data.add(self.actionController);
      data.add(self.movementController);
      data.add(self.eyesController);
   }
}
