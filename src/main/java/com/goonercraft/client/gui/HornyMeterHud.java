package com.goonercraft.client.gui;

import com.goonercraft.client.compat.PortGuiDraw;
import com.goonercraft.compat.PortIds;
import com.goonercraft.util.RotationHelper;
import com.goonercraft.client.util.HandlePlayerMovement;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.resources.Identifier;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.client.event.RenderGuiLayerEvent;

/**
 * CLIENT cum meter HUD ("the balls"), now the edging meter: visible during scenes and while masturbating. The shaft
 * fills and drains as {@link EdgeMeter} decides; its top ({@link EdgeTuning#RED_ZONE}) is drawn red and glows while
 * the meter is held inside it; going over the top finishes by itself (the full shaft flashes, then empties as he finishes, {@link #isExpanded}).
 * <p>
 * Key API: {@link #showHornyMeter()} (scene start, empty), {@link #resetHornyMeter()} (scene end / between actions),
 * {@link #addToHornyMeter(double)} (a scene's thrust marker: the edging gain goes in now, the amount only times it),
 * {@link #hideHornyMeter()}. The meter state is static/global: one meter per client, not per girl.
 */
/// HUD overlay; register an instance on the game bus as before, it draws on [PortGuiLayers#TEXT].
public class HornyMeterHud {
   static Identifier BUTTON_TEXTURE = PortIds.of("goonercraft", "textures/gui/buttons.png");
   static Identifier METER_TEXTURE = PortIds.of("goonercraft", "textures/gui/hornymeter.png");
   public static boolean isVisible = false;
   public static double meterValue = 0.0;
   /// Over the top: the release's length (ticks) and the share of it the full shaft flashes before it empties.
   static final float RELEASE_TICKS = 50.0F;
   static final float RELEASE_HOLD = 0.2F;
   static double smoothedMeter = meterValue;
   static float slideInProgress = 0.0F;
   static float slideOutProgress = 0.0F;
   static boolean isExpanded = false;
   static boolean displayState = true;

   public static void showHornyMeter() {
      if (!isVisible) {
         resetHornyMeter();
         isVisible = true;
         displayState = true;
      }
   }

   public static void setHornyMeterVisible(boolean visible) {
      if (!isVisible) {
         resetHornyMeter();
         isVisible = true;
         displayState = visible;
      }
   }

   public static void hideHornyMeter() {
      resetHornyMeter();
      isVisible = false;
      displayState = true;
   }

   public static boolean isHornyMeterVisible() {
      return isVisible;
   }

   /// Dev trailer shots: not drawn while set.
   public static boolean hiddenForCapture;

   @SubscribeEvent
   public void onRenderGameOverlay(RenderGuiLayerEvent.Post event) {
      if (hiddenForCapture) {
         return;
      }

      if (PortGuiLayers.isTextLayer(event)) {
         for (int i = 0; i < PortGuiLayers.PORT_TEXT_EVENTS_PER_FRAME; i++) {
            this.portDraw(event.getGuiGraphics(), i == PortGuiLayers.PORT_TEXT_EVENTS_PER_FRAME - 1);
         }
      }
   }

   /// `last`: the frame's last pass (the translucent red zone and the text are drawn once, not stacked).
   void portDraw(GuiGraphicsExtractor g, boolean last) {
      if (isVisible) {
         float tickLength = PortGuiDraw.tickLength();
         if (slideInProgress < 1.0F) {
            slideInProgress = slideInProgress + tickLength / 25.0F;
         } else {
            slideInProgress = 1.0F;
         }

         g.pose().pushMatrix();
         Identifier texture = BUTTON_TEXTURE;
         g.pose().scale(0.35F, 0.35F);
         isExpanded = EdgeMeter.over();
         if (!isExpanded) {
            slideOutProgress = 0.0F;
         }

         if (displayState && !isExpanded) {
            int jumpOffset = HandlePlayerMovement.isJumping ? 54 : 0;
            PortGuiDraw.blit(g, texture, (int)RotationHelper.lerp(-200.0F, 98.0F, slideInProgress), 405, 0, jumpOffset, 158, 54);
         }

         g.pose().scale(2.857143F, 2.857143F);
         texture = METER_TEXTURE;
         g.pose().scale(0.75F, 0.75F);
         PortGuiDraw.blit(g, texture, 10, (int)RotationHelper.lerp(-200.0F, 10.0F, slideInProgress), 0, 0, 146, 175);
         // the lerp factor is the frame's length in ticks: above 1 it overshoots, above 2 every frame overshoots more
         // until the value is infinite (a long frame, low fps, a fast tick rate) and the GUI layout loops forever on it
         smoothedMeter = RotationHelper.lerpDouble(smoothedMeter, meterValue, Math.min(1.0F, tickLength));
         double shown = smoothedMeter;
         float flash = 0.0F;
         if (isExpanded) {   // over the top: the full shaft flashes, then empties smoothly as he finishes
            slideOutProgress = Math.min(1.0F, slideOutProgress + tickLength / RELEASE_TICKS);
            float drain = Math.max(0.0F, (slideOutProgress - RELEASE_HOLD) / (1.0F - RELEASE_HOLD));
            shown = 1.0 - drain * drain * (3.0F - 2.0F * drain);
            flash = slideOutProgress < RELEASE_HOLD ? 1.0F - slideOutProgress / RELEASE_HOLD : 0.0F;
         }

         int meterHeight = (int)RotationHelper.lerpDouble(0.0, 160.0, shown);
         int meterY = (int)RotationHelper.lerpDouble(167.0, 8.0, shown);
         double lerpedY = RotationHelper.lerpDouble(178.0, 18.0, shown);
         int fillTop = (int)RotationHelper.lerpDouble(-45.0, lerpedY, slideInProgress);
         PortGuiDraw.blit(g, texture, 67, fillTop, 159, meterY, 32, meterHeight);
         if (last && !isExpanded) {
            this.redZone(g, (int)RotationHelper.lerpDouble(-45.0, 18.0, slideInProgress));
         }

         double balls = isExpanded ? 1.0 : shown;   // emptied into the release, they stay empty while the shaft drains
         for (int x : new int[]{120, 18}) {
            PortGuiDraw.blit(
               g,
               texture,
               x,
               (int)RotationHelper.lerpDouble(-58.0, RotationHelper.lerpDouble(178.0, 149.0, 1.0 - balls), slideInProgress),
               212,
               (int)RotationHelper.lerpDouble(169.0, 141.0, 1.0 - balls),
               28,
               (int)RotationHelper.lerpDouble(1.0, 29.0, 1.0 - balls)
            );
         }

         if (last && flash > 0.0F) {   // the release: a white glow over the shaft, fading out
            float pulse = flash * (0.75F + 0.25F * (float)Math.sin(slideOutProgress * 60.0F));
            g.fill(61, fillTop - 6, 105, 184, (int)(90 * pulse) << 24 | 0xFFD8E8);
            g.fill(67, fillTop, 99, 178, (int)(200 * pulse) << 24 | 0xFFFFFF);
         }

         g.pose().popMatrix();
         if (last && displayState) {
            String key = null;   // no "On the edge" / "Aim with your view" text (the owner: not needed; the glow says it)
            if (key != null) {
               PortGuiDraw.drawStringWithShadow(g, net.minecraft.client.resources.language.I18n.get(key), 34, 164, 0xFFFF5070);
            }
         }
      }
   }

   /// The red zone over the shaft's top (`top`: the shaft's inside top, meter pixels): a dark red mark, glowing and
   /// pulsing while the meter is held inside it.
   void redZone(GuiGraphicsExtractor g, int top) {
      int height = (int)Math.round(160.0 * (1.0 - EdgeTuning.RED_ZONE));
      boolean inside = EdgeMeter.inRed();
      if (!inside) {
         g.fill(67, top, 99, top + height, 0x70B01818);
         g.fill(67, top + height, 99, top + height + 1, 0xC0FF3030);
         return;
      }

      float pulse = 0.5F + 0.5F * (float)Math.sin((EdgeMeter.ticks() + PortGuiDraw.tickLength()) * 0.45);
      int core = (int)(150 + 90 * pulse) << 24 | 0xFF2A3A;
      int glow = (int)(40 + 70 * pulse) << 24 | 0xFF4060;
      g.fill(61, top - 6, 105, top + height + 6, glow);
      g.fill(64, top - 3, 102, top + height + 3, glow);
      g.fill(67, top, 99, top + height, core);
      g.fill(67, top + height, 99, top + height + 1, 0xFFFFD0D8);
   }

   /// A thrust marker of the scene (its `horny` amount only times it): the edging gain held since the last thrust goes
   /// in now ([EdgeMeter#thrust]).
   public static void addToHornyMeter(double amount) {
      if (amount > 0.0) {
         EdgeMeter.thrust();
      }
   }

   public static void resetHornyMeter() {
      meterValue = 0.0;
      isExpanded = false;
      // also reset the animation state so a re-shown meter slides in again
      slideInProgress = 0.0F;
      slideOutProgress = 0.0F;
      smoothedMeter = 0.0;
      EdgeMeter.reset();
   }

}
