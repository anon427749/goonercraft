package com.goonercraft.entity;

import static com.goonercraft.entity.GalathEntity.*;
import com.goonercraft.client.entity.CumTrails;
import com.goonercraft.client.entity.PortFamilyBClient;
import com.goonercraft.client.entity.PortEntityClient;
import com.geckolib.animatable.GeoAnimatable;
import com.geckolib.animatable.manager.AnimatableManager;
import com.geckolib.animation.object.PlayState;
import com.goonercraft.client.gui.SceneFadeOverlay;
import com.goonercraft.client.gui.GalathFlightHud;
import com.goonercraft.client.gui.HornyMeterHud;
import com.goonercraft.entity.anim.PortAnimationEvent;
import com.goonercraft.entity.anim.GirlAnimationController;
import com.goonercraft.networking.PacketHandler;
import com.goonercraft.util.RotationHelper;
import com.goonercraft.util.SoundHandler;
import com.goonercraft.util.VectorMath;
import com.goonercraft.client.renderer.DynamicTrailRenderer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec2;
import net.minecraft.world.phys.Vec3;

/// CLIENT: Galath's animations: which animation each of her three controllers plays ([#predicate]) and what the
/// sound keyframes of her animations do ([#registerControllers]: sounds, VFX, the scene markers).
final class GalathAnimations {
   private GalathAnimations() {
   }

   /// CLIENT: her ride's animation, the same on her action and movement layers (a stopped layer kept laying its last
   /// pose over the other, which froze her wings): her own 1.12 flight and boost (her body, breasts, face and wings all
   /// move in them); the boost's direction shows as her lean (GalathNpcModel#handleActionPose). Her wing beat quickens
   /// with her speed.
   static <E extends GeoAnimatable> PlayState ride(GalathEntity galath, GirlAnimationController controller, PortAnimationEvent<E> event) {
      if (galath.getCurrentAction() == Action.BOOST) {
         controller.setAnimationSpeed(1.0);
         galath.createAnimation("animation.galath.boost", true, event);
      } else {
         controller.setAnimationSpeed(RiddenFlight.flapSpeed(galath));
         galath.createAnimation("animation.galath.controlled_flight", true, event);
      }

      return PlayState.CONTINUE;
   }

   /// CLIENT: flying along with him (Action.FLY), the same on both layers as her ride: moving, her flight's wing beat
   /// (quicker the faster she goes); hanging in the air near him, her hovering flight.
   static <E extends GeoAnimatable> PlayState flying(GalathEntity galath, GirlAnimationController controller, PortAnimationEvent<E> event) {
      double speed = Math.sqrt((galath.getX() - galath.xo) * (galath.getX() - galath.xo) + (galath.getZ() - galath.zo) * (galath.getZ() - galath.zo));
      if (speed > 0.12) {
         controller.setAnimationSpeed(RiddenFlight.flapSpeed(galath));
         galath.createAnimation("animation.galath.controlled_flight", true, event);
      } else {
         galath.createAnimation("animation.galath.idle_flying", true, event);
      }

      return PlayState.CONTINUE;
   }

   static <E extends GeoAnimatable> PlayState predicate(GalathEntity galath, PortAnimationEvent<E> event) {
      if (galath.isLocallyRegistered()) {
         galath.createAnimation("animation.galath.idle", true, event);
         return PlayState.CONTINUE;
      }

      Action action = galath.getCurrentAction();
      GirlAnimationController controller = event.getController();
      controller.setAnimationSpeed(1.0);
      if (controller.equals(galath.eyesController)) {
         if (action.autoBlink && action != Action.GALATH_DE_SUMMON) {
            galath.createAnimation("animation.galath.blink", true, event);
            return PlayState.CONTINUE;
         } else {
            return PlayState.STOP;
         }
      } else if (controller.equals(galath.movementController)) {
         if (galath.getFirstPassenger() instanceof net.minecraft.world.entity.player.Player) {
            // ridden: this layer plays her ride too (a stopped layer kept laying its last pose, her standing idle,
            // over the action layer's: her wings sat still on her back)
            return ride(galath, controller, event);
         } else if (action == Action.FLY) {
            return flying(galath, controller, event);
         } else if (action != Action.NULL) {
            // her action layer has it: an empty animation here, not STOP (a stopped layer kept laying its last pose,
            // her flight's, over every scene: in her leech scene he stood up through her from her flight's rider seat)
            galath.createAnimation("animation.galath.empty", true, event);
            return PlayState.CONTINUE;
         } else if (!galath.onGround()) {
            galath.createAnimation("animation.galath.controlled_flight", true, event);
            return PlayState.CONTINUE;
         } else {
            Vec3 movement = galath.getPositionVector().subtract(new Vec3(galath.xOld, galath.yOld, galath.zOld));
            if (movement.equals(Vec3.ZERO)) {
               galath.createAnimation("animation.galath.idle", true, event);
               return PlayState.CONTINUE;
            } else {
               galath.setYRot(galath.yHeadRot);
               galath.createAnimation("animation.galath." + (galath.entityDataManager.get(FOLLOW_SPRINTING) ? "run" : "walk"), true, event);
               return PlayState.CONTINUE;
            }
         }
      } else {
         if (galath.getFirstPassenger() instanceof net.minecraft.world.entity.player.Player && controller.equals(galath.actionController)) {
            return ride(galath, controller, event);   // ridden: her ride, whatever her action says
         }

         if (galath.scenes().animate(event)) {
            return PlayState.CONTINUE;
         }

         switch (galath.getCurrentAction()) {
            case HUG_MANG:
               galath.createAnimation("animation.galath.hug_mang", true, event);
               break;
            case RAPE_CHARGE:
               galath.createAnimation("animation.galath.rape_charge", true, event);
               break;
            case RAPE_PREPARE:
               galath.createAnimation("animation.galath.rape_prepare", true, event);
               break;
            case COWGIRLCUM:
            default:
               break;
            case NULL:
               // an empty animation (no bones), not STOP: a stopped layer kept laying its last pose (a scene's end) over her
               galath.createAnimation("animation.galath.empty", true, event);
               return PlayState.CONTINUE;
            case FLY:
               return flying(galath, controller, event);
            case SUMMON_SKELETON:
               galath.createAnimation("animation.galath.summon_skeleton" + (galath.entityDataManager.get(ENERGY_BALLS_MIRRORED) ? "Mirrored" : ""), true, event);
               break;
            case ATTACK_SWORD:
               galath.createAnimation("animation.galath.attack", true, event);
               break;
            case KNOCK_OUT_FLY:
               controller.setAnimationSpeed(1.5);
               galath.createAnimation("animation.galath.knockout_air", true, event);
               break;
            case KNOCK_OUT_GROUND:
               galath.createAnimation("animation.galath.knocked_out", true, event);
               break;
            case KNOCK_OUT_STAND_UP:
               galath.createAnimation("animation.galath.knocked_out_stand_up", true, event);
               break;
            case CONTROLLED_FLIGHT:
               controller.setAnimationSpeed(RiddenFlight.flapSpeed(galath));   // her wing beats quicken with her speed
               galath.createAnimation("animation.galath.controlled_flight", true, event);
               break;
            case BOOST:
               galath.createAnimation("animation.galath.boost", true, event);
               break;
            case GALATH_MISSILES:
               galath.createAnimation("animation.galath.missiles", false, event);
               break;
            case GALATH_CAST:
               galath.createAnimation("animation.galath.cast_up", false, event);
               break;
            case GALATH_LANCE:
               galath.createAnimation("animation.galath.lance", false, event);
               break;
            case GALATH_TIRED:
               galath.createAnimation("animation.galath.tired", true, event);
               break;
            case GALATH_FLINCH:
               galath.createAnimation("animation.galath.flinch", false, event);
               break;
            case GALATH_TAKEOFF:
               galath.createAnimation("animation.galath.takeoff", false, event);
               break;
            case GALATH_RISE:
            case GALATH_SUMMON:
               galath.createAnimation("animation.galath.summon", false, event);
               break;
            case GALATH_DE_SUMMON:
               galath.createAnimation("animation.galath.desummon" + (galath.onGround() ? "_standing" : ""), true, event);
               break;
            case GIVE_COIN:
               galath.createAnimation("animation.galath.give_coin", true, event);
               break;
            case RUN:
               controller.setAnimationSpeed(0.7);
               galath.createAnimation("animation.galath.running", true, event);
               break;
         }

         return PlayState.CONTINUE;
      }
   }

   /**
    * CLIENT: registers the action (via {@link GirlAnimationController}),
    * movement and eyes controllers plus the sound listener that drives the
    * wild fight (charge sounds, sword render toggles, stars) and the tamed
    * scenes (rape switch/UI, corrupt switch, coin cam, morning blowjob,
    * creampie trails). {@code blackScreenTamed} only black-screens wild
    * girls; {@code flapControlled} is a wing beat's sound (her
    * ridden flight steers on the server, GalathCompanion#tickBoost).
    */
   static void registerControllers(GalathEntity galath, AnimatableManager.ControllerRegistrar data) {
      if (galath.actionController == null) {
         galath.initAnimationControllers();
      }

      galath.actionController
         .registerSoundListener(
            sound -> {
               if (com.goonercraft.client.renderer.GalathVfx.onMarker(galath, sound.sound) || galath.scenes().onMarker(sound.sound)) {
                  return;
               }

               switch (sound.sound) {
                  case "huh":
                     galath.playRandomSound(SoundHandler.GIRLS_GALATH_HUH);
                     break;
                  case "giggle":
                     Vec3 vec = galath.getVectorTowardPlayer();
                     galath.level()
                        .playLocalSound(
                           vec.x,
                           vec.y,
                           vec.z,
                           SoundHandler.randomSound(SoundHandler.GIRLS_GALATH_GIGGLE),
                           SoundSource.HOSTILE,
                           1.0F,
                           1.0F,
                           false
                        );
                     break;
                  case "dialog1":
                     galath.playSound(SoundHandler.GIRLS_GALATH_DIALOG[1]);
                     break;
                  case "moan":
                     galath.playRandomSound(SoundHandler.GIRLS_GALATH_MOAN);
                     break;
                  case "breath":
                     galath.playRandomSound(SoundHandler.GIRLS_GALATH_BREATHING);
                     break;
                  case "dialog5":
                     galath.playSound(SoundHandler.GIRLS_GALATH_DIALOG[5]);
                     break;
                  case "lightcharge":
Vec3 aimVec = galath.getVectorTowardPlayer();
                     galath.level()
                        .playLocalSound(
                           aimVec.x,
                           aimVec.y,
                           aimVec.z,
                           SoundHandler.randomSound(SoundHandler.GIRLS_GALATH_LIGHTCHARGE),
                           SoundSource.HOSTILE,
                           1.0F,
                           1.0F,
                           false
                        );
                     break;
                  case "strongcharge":
                     galath.playRandomSound(SoundHandler.GIRLS_GALATH_STRONGCHARGE);
                     break;
                  case "hmph":
                     galath.playRandomSound(SoundHandler.GIRLS_GALATH_HMPH);
                     break;
                  case "cum":
                     galath.playRandomSoundAtVolume(SoundHandler.MISC_SMALLINSERTS, 2.0F);
                     break;
                  case "giggle0":
                     galath.playSound(SoundHandler.GIRLS_GALATH_GIGGLE[0]);
                     break;
                  case "orgasm":
                     galath.playRandomSound(SoundHandler.GIRLS_GALATH_ORGASM);
                     break;
                  case "pound":
                     galath.playRandomSound(SoundHandler.MISC_POUNDING);
                     break;
                  case "flap":
Vec3 flapVec = galath.getVectorTowardPlayer();
                     galath.level()
                        .playLocalSound(
                           flapVec.x,
                           flapVec.y,
                           flapVec.z,
                           SoundHandler.randomSound(SoundHandler.MISC_FLAP),
                           SoundSource.HOSTILE,
                           1.0F,
                           1.0F,
                           false
                        );
                     break;
                  case "startRenderSword":
                     galath.renderSword = true;
                     galath.swordParticles = true;
                     break;
                  case "stopFadeInParticles":
                     galath.swordParticles = false;
                     break;
                  case "stopRenderSword":
                     galath.renderSword = false;
                     galath.swordParticles = false;
                     break;
                  case "dontDrawStars":
                     galath.drawStars = false;
                     break;
                  case "setNude":
                     galath.nude = true;
                     Vec3 pos = galath.getPositionVector();
                     Vec3 slipR = galath.getCachedBoneOffset("slipR").add(pos);
                     Vec3 slipL = galath.getCachedBoneOffset("slipL").add(pos);
                     Vec3 turnable = galath.getCachedBoneOffset("turnable").add(pos);
                     galath.level()
                        .addParticle(GalathFight.portDragonBreath(), slipR.x, slipR.y, slipR.z, 0.0, 0.0, 0.0);
                     galath.level()
                        .addParticle(GalathFight.portDragonBreath(), slipL.x, slipL.y, slipL.z, 0.0, 0.0, 0.0);
                     galath.level()
                        .addParticle(GalathFight.portDragonBreath(), turnable.x, turnable.y, turnable.z, 0.0, 0.0, 0.0);
                     break;
                  case "addCum":
                     HornyMeterHud.addToHornyMeter(0.03);
                     break;
                  case "masterbateCumming":
                     break;   // the threesome's end (Manglelie's turn): she doesn't come there
                  case "blackScreen":
                     if (galath.isControlledByLocalPlayer()) {
                        SceneFadeOverlay.enableInteraction();
                     }
                     break;
                  case "flapControlled":   // a wing beat: sound and HUD only, her ridden flight steers on the server (GalathCompanion#tickBoost)
                     if (galath.isControlledByLocalPlayer()) {
                        GalathFlightHud.showHud();
                        galath.playRandomSound(SoundHandler.MISC_FLAP);
                     }
                     break;
                  case "clap":
                     galath.playRandomSound(SoundHandler.MISC_CLAP);
                     break;
                  case "energysound":
                     galath.playSound(SoundHandler.MISC_BEEW[1]);
                     break;
                  case "energy2":
                     galath.playSound(SoundHandler.MISC_BEEW[2]);
                     break;
                  case "tpSound":
                     galath.playSound(SoundHandler.MISC_WEOWEO[2]);
                     break;
                  case "lick":
                     galath.playSound(SoundHandler.randomSound(SoundHandler.GIRLS_ALLIE_LIPSOUND));
                     break;
                  case "setCoinLook":
                     if (galath.isControlledByLocalPlayer()) {
                        float coinYaw = galath.getYawRotation() + 180.0F;
                        PortFamilyBClient.setLocalRotation(coinYaw, 0.0F);
                     }
                     break;
                  case "sexui":
                     if (galath.isControlledByLocalPlayer()) {
                        HornyMeterHud.showHornyMeter();
                     }
                     break;
                  case "boostSound":
                     PortEntityClient.localPlayer().playSound(SoundHandler.randomSound(SoundHandler.GIRLS_GALATH_LIGHTCHARGE), 1.0F, 1.0F);
                     PortEntityClient.localPlayer().playSound(SoundHandler.randomSound(SoundHandler.MISC_FLAP), 1.0F, 1.0F);
               }
            }
         );
      data.add(galath.actionController);
      data.add(galath.eyesController);
      data.add(galath.movementController);
   }
}
