package com.goonercraft.client.util;

import com.goonercraft.entity.BaseGirlEntity;
import com.goonercraft.util.SceneDebug;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.ClientInput;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.MovementInputUpdateEvent;
import com.mojang.blaze3d.platform.InputConstants;

/// Client only (registered from [ForgeEventHandler#registerDebugWindow]); [#setMovementLock] / [#isSneakingState] are only called on the client.
/**
 * CLIENT-side player input interceptor for scenes.
 * <p>
 * <b>Movement lock.</b> {@link #setMovementLock(boolean)} toggles the mod's
 * input lock (static {@code isSneaking} flag, confusingly named). While
 * unlocked (in a scene), {@code onInputUpdate} zeroes all movement and maps
 * the keys to scene controls:
 * <ul>
 *   <li><b>sneak (shift)</b> — {@code triggerFastSexAction}: advance the
 *       action chain one step ({@code getNextAction}); also exposes
 *       {@link #isJumping} (yes, it mirrors sneak).</li>
 *   <li><b>jump (space)</b>: nothing any more; the scene finishes when the
 *       edging meter ({@link com.goonercraft.client.gui.EdgeMeter}) goes over
 *       the top. Still exposed as {@link #isInAction}.</li>
 * </ul>
 * While locked, the mouse is captured ({@link #onMouse}) so the player cannot
 * click away from the scene.
 * <p>
 * <b>Pitfall:</b> the lock must be released (true) at scene end — the natural
 * end does this via {@code resetCameraAndPhysics} ->
 * {@code resetLocalPlayerClientState}; the R-Shift keybind
 * ({@code SexSceneKeyHandler}) does it through the same client exit path when
 * the scene cannot progress.
 */
public class HandlePlayerMovement {
   /** True while the mod's input lock is engaged (idle); false during scenes. */
   private static boolean isSneaking = true;

   /** Mirrors the sneak key while in a scene (used by action "Done" checks). */
   public static boolean isJumping = false;

   /** Mirrors the jump key while in a scene (cum-meter expansion check). */
   public static boolean isInAction = false;

   /** The latest MovementInput from {@link #onInputUpdate}. */
   public static ClientInput input;

   /**
    * CLIENT input hook: captures movement while a scene is active and maps
    * sneak/jump to the scene controls (see class doc).
    */
   @SubscribeEvent
   public void onInputUpdate(MovementInputUpdateEvent event) {
      input = event.getInput();
      isJumping = input.keyPresses.shift();
      isInAction = input.keyPresses.jump();
      if (!isSneaking) {
         if (input.keyPresses.shift()) {
            BaseGirlEntity.triggerFastSexAction(Minecraft.getInstance().player.getUUID());
         }

         // no finish key: going over the top of the edging meter finishes by itself (EdgeMeter)

         // old: back/forward/left/right/sneak/jump = false, moveForward = moveStrafe = 0
         input.keyPresses = Input.EMPTY;
         PortUtilClient.clearMoveVector(input);
         Minecraft.getInstance().player.setDeltaMovement(Vec3.ZERO);
      }
   }

   public static boolean isSneakingState() {
      return isSneaking;
   }

   public static void setMovementLock(boolean locked) {
      SceneDebug.log(SceneDebug.MOVEMENT, "setMovementLock(%s) (was %s)", locked, isSneaking);
      isSneaking = locked;
   }

   // 1.12 MouseEvent with a pressed button → InputEvent.MouseButton.Pre with a press action.
   // 1.12 only fired MouseEvent without an open screen (screens read the mouse themselves); 26.3 fires it for screens
   // too, so without the screen check every menu (pause menu, in-scene choices) was unclickable during a scene.
   @SubscribeEvent
   public void onMouse(InputEvent.MouseButton.Pre event) {
      if (!isSneaking && event.getAction() == InputConstants.PRESS && Minecraft.getInstance().gui.screen() == null) {
         if (event.getButton() == InputConstants.MOUSE_BUTTON_RIGHT) {   // a scene step's right click (`use`)
            com.goonercraft.entity.DataSceneGirlEntity.useLocal();
         }

         event.setCanceled(true);
      }
   }

}
