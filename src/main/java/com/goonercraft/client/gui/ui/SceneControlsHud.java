package com.goonercraft.client.gui.ui;

import com.goonercraft.Main;
import com.goonercraft.client.gui.HornyMeterHud;
import com.goonercraft.client.ClientProxy;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.util.Util;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderGuiLayerEvent;
import net.neoforged.neoforge.client.gui.VanillaGuiLayers;

/// The scene's key buttons next to the cum meter ([HornyMeterHud], which stays the original 1.12 HUD): plates in the
/// style of its SHIFT button for the camera (vanilla's perspective key: first person / behind / in front) and for
/// leaving the scene. Leaving asks first: the first press arms it ([#armLeave], the plate turns into "confirm"), a
/// second press within [#CONFIRM_MILLIS] leaves ([com.goonercraft.client.SexSceneKeyHandler]), any other key
/// cancels.
@EventBusSubscriber(modid = Main.MODID, value = Dist.CLIENT)
public final class SceneControlsHud {
   public static final long CONFIRM_MILLIS = 3000L;
   /// Where the plates start: right of the meter's top (gui pixels) - clear of the chat, which fills the bottom left
   /// during scenes.
   private static final int X = 122;
   private static final int Y = 8;
   private static long leaveArmedAt = -1L;

   private SceneControlsHud() {
   }

   public static boolean leaveArmed() {
      return leaveArmedAt >= 0L && Util.getMillis() - leaveArmedAt < CONFIRM_MILLIS;
   }

   public static void armLeave() {
      leaveArmedAt = Util.getMillis();
   }

   public static void disarmLeave() {
      leaveArmedAt = -1L;
   }

   @SubscribeEvent
   public static void onRenderLayer(RenderGuiLayerEvent.Post event) {
      Minecraft mc = Minecraft.getInstance();
      if (!event.getName().equals(VanillaGuiLayers.HOTBAR) || mc.player == null || mc.gui.hud.isHidden() || !inScene(mc)) {
         return;
      }

      draw(event.getGuiGraphics(), mc);
   }

   /// Whether the local player is in a scene (the meter isn't up during every step, e.g. a scene's start).
   public static boolean inScene(Minecraft mc) {
      // flying a girl is no scene: no camera and leave plates (sneak gets him off, as from any mount)
      return mc.player != null && !(mc.player.getVehicle() instanceof com.goonercraft.entity.BaseGirlEntity) && (HornyMeterHud.isHornyMeterVisible() || com.goonercraft.client.SexSceneKeyHandler.inScene(mc, mc.player.getUUID()));
   }

   static void draw(GuiGraphicsExtractor g, Minecraft mc) {
      if (mc.gui.screen() instanceof com.goonercraft.client.gui.AmalythCatchScreen) {
         return;   // Amalyth's catch: neither key does anything, and her boss bar is there
      }

      int y = Y;
      String camera = mc.options.keyTogglePerspective.getTranslatedKeyMessage().getString();
      boolean firstPerson = mc.options.getCameraType().isFirstPerson();
      UiDraw.plate(g, X, y, camera, I18n.get(firstPerson ? "goonercraft.ui.scene.camera" : "goonercraft.ui.scene.camera_back"), !firstPerson);
      y += 17;
      if (com.goonercraft.client.SexSceneKeyHandler.noLeave(mc, mc.player.getUUID())) {
         return;   // Galath's boss catch: no leave plate, only her escape
      }

      String leave = ClientProxy.keyBindings == null ? "?" : ClientProxy.keyBindings[2].getTranslatedKeyMessage().getString();
      if (leaveArmed()) {
         int w = UiDraw.plate(g, X, y, leave, I18n.get("goonercraft.ui.scene.leave_confirm"), true);
         g.fill(X + 1, y + 13, X + w - 1, y + 14, UiTheme.BAD);
         UiDraw.text(g, I18n.get("goonercraft.ui.scene.leave_cancel"), X + 2, y + 17, 0xFFE0E0E0);
      } else {
         UiDraw.plate(g, X, y, leave, I18n.get("goonercraft.ui.scene.leave"), false);
      }
   }
}
