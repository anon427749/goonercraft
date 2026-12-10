package com.goonercraft.client.gui;

import com.goonercraft.client.compat.PortGuiDraw;
import com.goonercraft.compat.PortIds;
import com.goonercraft.util.RotationHelper;
import com.goonercraft.util.ThreadNames;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.resources.Identifier;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.client.event.RenderGuiLayerEvent;

/**
 * Shared transition overlay / black-screen effect used by the girls' scenes
 * (not only bees): when visible it covers the whole screen with an animated
 * scrolling texture for about a second, then hides itself. While animating it
 * also hides the {@link HornyMeterHud}.
 * <p>
 * <b>Usage contract.</b> Scene code calls {@link #runOnMainThread(Runnable)}
 * (which makes the overlay visible and schedules the given action) or
 * {@link #enableInteraction()}; the overlay auto-resets after {@code animTimer}
 * exceeds 69 ticks of animation. {@code isVisible} is a static flag — exactly
 * one transition can play at a time.
 * <p>
 * CLIENT-side only, rendered via the game-overlay event (it never takes input
 * focus; {@code doesGuiPauseGame} returns {@code false}).
 */
/// HUD overlay (was a `GuiScreen` used only for its drawing helpers). Register an instance on the game bus as before;
/// it draws on [PortGuiLayers#TEXT].
public class SceneFadeOverlay {
   public static final int TRADE_TIMEOUT = 1200;
   private static boolean isVisible = false;
   private static double animTimer = 0.0;
   static Identifier TRADE_TEXTURE = PortIds.of("goonercraft", "textures/gui/transitionscreen.png");
   static Identifier MIRROR_TEXTURE = PortIds.of("goonercraft", "textures/gui/mirroredtransitionscreen.png");
   static Identifier BLANK_TEXTURE = PortIds.of("goonercraft", "textures/gui/blackscreen.png");

   public static boolean isBeeScreenVisible() {
      return isVisible;
   }

   public static void enableInteraction() {
      isVisible = true;
   }

   /**
    * Shows the overlay and runs {@code action} on a daemon thread with a
    * {@value #TRADE_TIMEOUT} ms delay (see {@code ThreadNames.createDaemonThread}),
    * so the screen covers a scene transition while the action executes. Do not
    * call from the render thread expecting immediate execution.
    */
   public static void runOnMainThread(Runnable action) {
      isVisible = true;
      ThreadNames.createDaemonThread(1200, action);
   }

   public boolean doesGuiPauseGame() {
      return false;
   }

   /**
    * Renders the animated transition: three tiled strips of the trade texture
    * slide horizontally (speed depends on gui scale) followed by the mirrored
    * strip and a solid black band, all translated by a cosine-lerped offset.
    * After 30 animation ticks the horny meter is hidden; after 69 the overlay
    * resets and un-visibilizes itself. Runs on the CLIENT game-overlay event
    * (ElementType.TEXT).
    */
   @SubscribeEvent
   public void onRenderGameOverlay(RenderGuiLayerEvent.Post event) {
      if (PortGuiLayers.isTextLayer(event)) {
         for (int i = 0; i < PortGuiLayers.PORT_TEXT_EVENTS_PER_FRAME; i++) {
            this.portDraw(event.getGuiGraphics());
         }
      }
   }

   void portDraw(GuiGraphicsExtractor g) {
      if (isVisible) {
         Minecraft mc = Minecraft.getInstance();
         animTimer = animTimer + PortGuiDraw.tickLength() * 0.75F;
         int guiScale = mc.options.guiScale().get();
         float offsetX;
         if (guiScale == 1) {
            offsetX = (float)RotationHelper.lerpDouble(-1800.0, 1000.0, 0.5 * Math.cos(animTimer / 25.0) + 0.5);
         } else if (guiScale == 2) {
            offsetX = (float)RotationHelper.lerpDouble(-900.0, 750.0, 0.5 * Math.cos(animTimer / 25.0) + 0.5);
         } else {
            offsetX = (float)RotationHelper.lerpDouble(-900.0, 600.0, 0.5 * Math.cos(animTimer / 25.0) + 0.5);
         }

         g.pose().pushMatrix();
         if (guiScale == 1) {
            g.pose().scale(2.0F, 2.0F);
         }

         if (guiScale == 2) {
            g.pose().scale(1.5F, 1.5F);
         }

         PortGuiDraw.blit(g, TRADE_TEXTURE, offsetX, 0.0F, 0, (int)(animTimer * 1.5), 256, 256);
         PortGuiDraw.blit(g, TRADE_TEXTURE, offsetX, 256.0F, 0, (int)(animTimer * 1.5), 256, 256);
         PortGuiDraw.blit(g, TRADE_TEXTURE, offsetX, 512.0F, 0, (int)(animTimer * 1.5), 256, 256);
         PortGuiDraw.blit(g, MIRROR_TEXTURE, offsetX + 600.0F, 0.0F, 0, (int)(animTimer * 1.5), 256, 256);
         PortGuiDraw.blit(g, MIRROR_TEXTURE, offsetX + 600.0F, 256.0F, 0, (int)(animTimer * 1.5), 256, 256);
         PortGuiDraw.blit(g, MIRROR_TEXTURE, offsetX + 600.0F, 512.0F, 0, (int)(animTimer * 1.5), 256, 256);
         PortGuiDraw.blit(g, BLANK_TEXTURE, offsetX + 200.0F, 0.0F, 0, 0, 400, 256);
         PortGuiDraw.blit(g, BLANK_TEXTURE, offsetX + 200.0F, 256.0F, 0, 0, 400, 256);
         PortGuiDraw.blit(g, BLANK_TEXTURE, offsetX + 200.0F, 512.0F, 0, 0, 400, 256);
         if (animTimer > 30.0) {
            HornyMeterHud.hideHornyMeter();
         }

         if (animTimer > 69.0) {
            animTimer = 0.0;
            isVisible = false;
         }

         g.pose().popMatrix();
      }
   }

}
