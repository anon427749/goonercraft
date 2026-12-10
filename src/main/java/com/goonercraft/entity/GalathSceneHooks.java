package com.goonercraft.entity;

import static com.goonercraft.entity.GalathEntity.*;
import com.goonercraft.client.entity.CumTrails;
import com.goonercraft.client.entity.PortFamilyBClient;
import com.goonercraft.client.entity.PortEntityClient;
import com.goonercraft.client.gui.SceneFadeOverlay;
import com.goonercraft.client.gui.EscapeMinigameHud;
import com.goonercraft.client.gui.HornyMeterHud;
import com.goonercraft.networking.GalathRapePouncePacket;
import com.goonercraft.networking.PacketHandler;
import com.goonercraft.networking.TeleportPlayerPacket;
import com.goonercraft.util.SoundHandler;
import com.goonercraft.util.VectorMath;
import com.goonercraft.client.util.HandlePlayerMovement;
import com.goonercraft.client.renderer.DynamicTrailRenderer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

/// The `hook` effects of Galath's scene files (`data/goonercraft/scenes/galath`): the client looks (sounds, trails,
/// camera, HUD) in [#onSceneHook], the state parts the server runs in [#onServerSceneHook].
final class GalathSceneHooks {
   private GalathSceneHooks() {
   }

   /// CLIENT, `hook` effects of her scene files (`data/goonercraft/scenes/galath`).
   static void onSceneHook(GalathEntity galath, String hook) {
      boolean partner = galath.isControlledByLocalPlayer();
      switch (hook) {
         case "switch_moan":
            if (galath.moanToggle) {
               galath.playRandomSound(SoundHandler.GIRLS_GALATH_BREATHING);
            } else {
               galath.playRandomSound(galath.getRNG().nextBoolean() ? SoundHandler.GIRLS_GALATH_MOAN : SoundHandler.GIRLS_GALATH_AHH);
            }

            galath.moanToggle = !galath.moanToggle;
            break;
         case "reload_renderer":
            if (partner && !PortEntityClient.isFirstPerson()) {
               PortFamilyBClient.reloadRenderers();
            }
            break;
         case "rape_hurt":
            if (!galath.hasMaster() && partner && galath.clientRunsScene()) {
               PacketHandler.networkWrapper.sendToServer(new GalathRapePouncePacket(false));
            }
            break;
         case "rape_pound":
            galath.playRandomSound(SoundHandler.MISC_POUNDING);
            if (partner) {
               if (galath.hasMaster()) {
                  HornyMeterHud.addToHornyMeter(0.03F);
               } else if (galath.clientRunsScene()) {
                  PacketHandler.networkWrapper.sendToServer(new GalathRapePouncePacket(true));
               }
            }
            break;
         case "rape_ui":
            if (partner) {
               if (galath.hasMaster()) {
                  HornyMeterHud.setHornyMeterVisible(false);
               } else {
                  EscapeMinigameHud.showMinigame();
               }
            }
            break;
         case "rape_ui_remove":
            if (partner && !galath.hasMaster()) {
               EscapeMinigameHud.failMinigame();
            }
            break;
         case "rape_check":
            if (!galath.hasMaster() && partner && galath.clientRunsScene()) {
               Player player = PortEntityClient.localPlayer();
               if (0.0F >= player.getHealth() - 1.0F) {
                  galath.setCurrentAction(Action.RAPE_CUM);
               }
            }
            break;
         case "corrupt_boy_cam":
            if (partner) {
               galath.corruptIntroActive = false;
            }
            break;
         case "corrupt_cam":
            if (partner) {
               galath.corruptIntroActive = true;
               Player player = PortEntityClient.localPlayer();
               float yaw = galath.getYawRotation() + 220.0F;
               Vec3 corruptPos = VectorMath.rotateByYaw(new Vec3(0.5, 0.5F - player.getEyeHeight(), 0.4F), galath.getYawRotation()).add(galath.getTargetPosition());
               PacketHandler.networkWrapper.sendToServer(new TeleportPlayerPacket(player.getUUID().toString(), corruptPos, yaw, 15.0F));
               HornyMeterHud.showHornyMeter();
            }
            break;
         case "creampie":
            if (CumLeak.condomCaughtIt(galath)) {
               break;
            }

            CumTrails.registerTrail(
               new DynamicTrailRenderer(
                  100,
                  girl -> VectorMath.rotateByYaw(new Vec3(0.0, 0.0, 0.6F), galath.getYawRotation()),
                  girl -> girl.getCachedBoneOffset("creampiePos").add(girl.getTargetPosition()),
                  galath,
                  0.6F,
                  0.5F
               )
            );
            break;
         case "creampie_galath":
            if (com.goonercraft.ClientConfig.futa()) {   // she comes with him: real fluid out of her tip (GirlCum)
               com.goonercraft.client.fluid.GirlCum.fromDick(galath, 4);
            }

            galath.playSoundAtVolume(SoundHandler.randomSound(SoundHandler.MISC_SMALLINSERTS), 3.0F);
            break;
         case "clearcum":
            CumTrails.spawnCummyTrails(galath);
            break;
         case "black_screen_wild":
            if (!galath.hasMaster() && partner) {
               SceneFadeOverlay.enableInteraction();
            }
            break;
         case "black_screen_master":
            if (PortEntityClient.isLocalPlayer(galath.getMasterUUID())) {
               SceneFadeOverlay.enableInteraction();
               HandlePlayerMovement.setMovementLock(false);
            }
            break;
         case "good_timing":
            galath.sendChatMessage(com.goonercraft.entity.GirlVoice.line(galath, "galath.dialogue.goodtiming"));
            break;
         default:
            break;
      }
   }

   /// SERVER, server scenes: the state part of her hooks (her partner's client sent these before). `rape_hurt` /
   /// `rape_pound`: the wild fight's pounce ([GalathRapePouncePacket]); `rape_check`: her partner at his last heart
   /// is finished. The rest of her hooks are looks (sounds, trails, camera, HUD) and stay on the clients.
   static void onServerSceneHook(GalathEntity galath, String hook) {
      if (galath.hasMaster() || galath.interactionPlayer() == null) {   // (her partner's client sent these: only with a partner)
         return;
      }

      switch (hook) {
         case "rape_hurt" -> galath.handleRapeAction(false);
         case "rape_pound" -> galath.handleRapeAction(true);
         case "rape_check" -> {
            Player player = galath.interactionPlayer();
            if (player != null && 0.0F >= player.getHealth() - 1.0F) {
               galath.setCurrentAction(Action.RAPE_CUM);
            }
         }
         default -> {
         }
      }
   }
}
