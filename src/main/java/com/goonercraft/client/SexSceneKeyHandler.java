package com.goonercraft.client;

import com.goonercraft.entity.BaseGirlEntity;
import com.goonercraft.entity.GoblinEntity;
import com.mojang.blaze3d.platform.InputConstants;
import com.goonercraft.client.gui.HornyMeterHud;
import com.goonercraft.client.gui.ui.SceneControlsHud;
import com.goonercraft.util.SceneDebug;
import java.util.ConcurrentModificationException;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.client.event.InputEvent;

/**
 * CLIENT keybind handler for the "Leave sex scene" key (R-Shift,
 * {@code ClientProxy.keyBindings[2]}) and the x-ray toggle.
 * <p>
 * <b>Leave (roadmap 5 exit button):</b> ends the scene at once - no finish,
 * no refund - after a confirm: the first press arms it (the scene HUD's leave
 * plate turns into "confirm", {@link SceneControlsHud}), a second press within
 * {@link SceneControlsHud#CONFIRM_MILLIS} leaves through
 * {@link BaseGirlEntity#resetCameraAndPhysics()} (clears the scene camera,
 * unlocks movement, un-hides the player and sends the full ResetGirlPacket),
 * any other key cancels.
 * <p>
 * <b>History:</b> before the UI framework the key progressed the scene to its
 * ending (cum action, else the next action, else the full exit); the full exit
 * was only the fallback for scenes stuck at PAYMENT/NULL.
 * <p>
 * When a goblin rides the player's shoulder the key opens her gesture pad instead.
 */
public class SexSceneKeyHandler {
   @SubscribeEvent
   public void onKeyInput(InputEvent.Key event) {
      if (ClientProxy.keyBindings[3].consumeClick()) {
         com.goonercraft.client.gui.XrayHud.toggle();
      }

      if (ClientProxy.keyBindings[2].consumeClick()) {
         SceneDebug.log(SceneDebug.RSHIFT, "R-SHIFT pressed (Leave sex scene)");
         Minecraft mc = Minecraft.getInstance();
         if (mc.player == null) {
            return;
         }

         UUID playerUuid = mc.player.getUUID();

         // DUAL KEYBIND: RShift = goblin gesture pad when a goblin is riding our
         // shoulder (same action as G / keyBindings[0]). Otherwise fall through to
         // the scene-exit behavior below.
         if (com.goonercraft.client.entity.PortFamilyCClient.openMenu(playerUuid)) {
            SceneDebug.log(SceneDebug.RSHIFT, "R-SHIFT: opened goblin throw/pickup pad");
            return;
         }

         // "Leave sex scene" (roadmap 5 exit button): leaves at once - no finish, no refund - but only after a
         // confirm: the first press arms it (the scene HUD's plate asks), a second press within 3 s leaves, any
         // other key cancels (see the top of this method).
         if (!inScene(mc, playerUuid) || noLeave(mc, playerUuid) || mc.player.getVehicle() instanceof BaseGirlEntity) {
            return;   // (Galath's boss catch: no leaving, he has to fight his way out; riding a girl: sneak gets him off)
         }

         if (!SceneControlsHud.leaveArmed()) {
            SceneControlsHud.armLeave();
            SceneDebug.log(SceneDebug.RSHIFT, "R-SHIFT: leave armed");
            return;
         }

         SceneControlsHud.disarmLeave();
         leaveScene(mc, playerUuid);
      } else if (event != null && event.getAction() == InputConstants.PRESS && SceneControlsHud.leaveArmed()) {
         SceneControlsHud.disarmLeave();
      }
   }

   /// Whether his scene is one he can't just leave: wild Galath's catch in her boss fight (her leech scene), which
   /// only her escape minigame ends (client.gui.EscapeMinigameHud).
   public static boolean noLeave(Minecraft mc, UUID playerUuid) {
      try {
         for (BaseGirlEntity girl : BaseGirlEntity.getGirlEntityList(true)) {
            if ((girl instanceof com.goonercraft.entity.GalathEntity || girl instanceof com.goonercraft.entity.AmalythEntity && caught(girl))
               && girl.isAlive() && girl.level().isClientSide() && !girl.hasMaster() && playerUuid.equals(girl.getInteractionPlayerUUID())) {
               return true;
            }
         }
      } catch (ConcurrentModificationException cme) {
      }

      return false;
   }

   /// Amalyth's catch (not her binding): only her circles end it (client.gui.AmalythCatchScreen).
   private static boolean caught(BaseGirlEntity girl) {
      com.goonercraft.entity.Action action = girl.getCurrentAction();
      return action == com.goonercraft.entity.Action.RAPE_INTRO || action == com.goonercraft.entity.Action.RAPE_ON_GOING || action == com.goonercraft.entity.Action.RAPE_CUM;
   }

   /// Whether the local player is in a scene (an NPC girl's partner, or his own girl form in one).
   public static boolean inScene(Minecraft mc, UUID playerUuid) {
      try {
         for (BaseGirlEntity girl : BaseGirlEntity.getGirlEntityList(true)) {
            if (girl.isAlive() && girl.level().isClientSide() && playerUuid.equals(girl.getInteractionPlayerUUID()) && !girl.preparing()) {
               return true;
            }
         }
      } catch (ConcurrentModificationException cme) {
      }

      return com.goonercraft.client.genderfluid.GenderFluidClient.inOwnScene()   // the player who is the girl (Gender Fluid)
         || JoinClient.joined() != null;   // or joined someone's scene
   }

   /// Ends the local player's scene at once: the full client exit ([BaseGirlEntity#resetCameraAndPhysics]: scene camera
   /// cleared, movement unlocked, player shown, full ResetGirlPacket to the server) and the meter hidden.
   public static void leaveScene(Minecraft mc, UUID playerUuid) {
      if (JoinClient.leave()) {   // joined someone's scene: only he leaves, hers goes on
         return;
      }

      try {
         for (BaseGirlEntity girl : BaseGirlEntity.getGirlEntityList(true)) {
            if (girl.isAlive() && girl.level().isClientSide() && playerUuid.equals(girl.getInteractionPlayerUUID())) {
               SceneDebug.log(SceneDebug.RSHIFT, "R-SHIFT: leaving the scene with %s at %s", girl.getDisplayNameText(), girl.getCurrentAction());
               girl.resetCameraAndPhysics();
            }
         }
      } catch (ConcurrentModificationException cme) {
      }

      com.goonercraft.client.genderfluid.GenderFluidClient.leaveOwnScene();   // she ends it too (Gender Fluid)
      HornyMeterHud.hideHornyMeter();
   }

}
