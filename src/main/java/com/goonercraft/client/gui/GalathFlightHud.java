package com.goonercraft.client.gui;

import com.goonercraft.client.compat.PortGuiDraw;
import com.goonercraft.compat.PortIds;
import com.goonercraft.util.RotationHelper;
import com.goonercraft.util.ThreadNames;
import com.goonercraft.util.Rectangle;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.resources.Identifier;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.client.event.RenderGuiLayerEvent;

/**
 * HUD showing Galath's flight boost charges (her three wings), drawn like
 * Amalyth's ride HUD while Galath is ridden.
 * <p>
 * <b>State.</b> her boosts are the server's (GalathEntity#RIDE_HUD; was a 3s cooldown
 * between uses); spent charges regenerate one per 5s
 * ({@link #updateChargeRegen()}, driven from the overlay render). UI fades in
 * on {@link #showHud()} and out 500ms after {@link #startFadeOut()}.
 * <p>
 * CLIENT-side only; static state, single instance. Timing is wall-clock
 * ({@code System.currentTimeMillis()}), not game ticks.
 */
/// HUD overlay; register an instance on the game bus as before, it draws on [PortGuiLayers#TEXT].
public class GalathFlightHud {
   static final Identifier UI_TEXTURE = PortIds.of("goonercraft", "textures/gui/galath_flight_ui.png");
   static final Rectangle BACKGROUND_BOUNDS = new Rectangle(0, 77, 128, 41);
   static final Rectangle CHARGE_ACTIVE_BOUNDS = new Rectangle(0, 0, 23, 36);
   static final Rectangle CHARGE_BLINK_BOUNDS = new Rectangle(0, 36, 23, 36);
   static final Rectangle ICON_SHADOWS_BOUNDS = new Rectangle(23, 2, 20, 31);
   static final long FADE_DURATION = 500L;
   static boolean isUIVisible = false;
   static int availableCharges = 3;
   static long lastChargeUsedTime = 0L;
   static long lastRegenTime = 0L;
   static long uiFadeInStartTime = 0L;
   static long uiFadeOutStartTime = 9223372036854775307L;
   /// Graphics + tint of the draw in progress (old bound texture / `GlStateManager.color`).
   private GuiGraphicsExtractor portGraphics;
   private int portColor = -1;

   /// Her boosts left and the next one's progress, from her synced [com.goonercraft.entity.GalathEntity#RIDE_HUD].
   static float regenFill = 1.0F;

   /**
    * Regenerates one charge every 5 seconds, measured from the later of the
    * last use and the last regeneration. No-op while at max charges.
    */
   void updateChargeRegen() {
      var mc = net.minecraft.client.Minecraft.getInstance();
      if (mc.player != null && mc.player.getVehicle() instanceof com.goonercraft.entity.GalathEntity galath) {
         int hud = galath.getEntityData().get(com.goonercraft.entity.GalathEntity.RIDE_HUD);
         if (hud != 0) {
            availableCharges = Math.min(3, hud & 7);
            regenFill = (hud >> 3 & 31) / 31.0F;
         }
      }
   }

   /// Her HUD done as Amalyth's ride HUD ([AmalythRideHud]), with her own art: her brush stroke above the hotbar, her
   /// three wings on it. A wing is lit while its boost is there; spending one pops it up and away in a white flash, the
   /// next to come back paints in from the bottom while it recharges and flashes white when it is whole. The whole HUD
   /// fades in and out (500 ms).
   static final int WING_STEP = 22;
   static final long POP_MS = 200L;
   static final long FLASH_MS = 350L;
   static final long REGEN_MS = 5000L;
   /// When each wing went out / came back (ms), and the charges last frame.
   final long[] spentAt = new long[3];
   final long[] backAt = new long[3];
   int lastCharges = 3;

   /// 1.12 drew this on every overlay event of the frame; it is time based, so once per frame is enough.
   @SubscribeEvent
   public void onRenderGameOverlay(RenderGuiLayerEvent.Post event) {
      if (!PortGuiLayers.isTextLayer(event)) {
         return;
      }

      this.portGraphics = event.getGuiGraphics();
      this.updateChargeRegen();
      if (isUIVisible && !net.minecraft.client.Minecraft.getInstance().gui.hud.isHidden()) {
         long now = System.currentTimeMillis();
         if (now - uiFadeOutStartTime > FADE_DURATION) {
            hideHud();
         } else {
            float alpha;
            if (now < uiFadeInStartTime + FADE_DURATION) {
               alpha = (float)(now - uiFadeInStartTime) / FADE_DURATION;
            } else if (now < uiFadeOutStartTime + FADE_DURATION) {
               alpha = 1.0F + (float)(uiFadeOutStartTime - now) / FADE_DURATION;
            } else {
               alpha = 1.0F;
            }

            alpha = ThreadNames.clampFloat(alpha, 0.0F, 1.0F);
            for (int i = availableCharges; i < this.lastCharges && i < 3; i++) {
               this.spentAt[i] = now;
            }

            for (int i = this.lastCharges; i < availableCharges && i < 3; i++) {
               this.backAt[i] = now;
            }

            this.lastCharges = availableCharges;
            int[] at = com.goonercraft.RideHudSpot.place(this.portGraphics.guiWidth(), this.portGraphics.guiHeight(), BACKGROUND_BOUNDS.width);   // as Amalyth's
            int cx = at[0];
            int y = at[1] + 4;
            this.portColor = PortGuiDraw.alphaTint(alpha * 0.9F);
            this.drawChargeText(BACKGROUND_BOUNDS, cx - BACKGROUND_BOUNDS.width / 2, y);
            float regen = regenFill;
            for (int i = 0; i < 3; i++) {
               int x = cx + (i - 1) * WING_STEP - CHARGE_ACTIVE_BOUNDS.width / 2;
               float fill = i < availableCharges ? 1.0F : i == availableCharges ? regen : 0.0F;
               this.wing(x, y, fill, now - this.spentAt[i], now - this.backAt[i], alpha);
            }

            this.portColor = -1;
         }
      }

      this.portGraphics = null;
   }

   /// One wing: its shadow; lit (or painting in from the bottom while it comes back); popping up and away when spent.
   void wing(int x, int y, float fill, long sinceSpent, long sinceBack, float fade) {
      GuiGraphicsExtractor g = this.portGraphics;
      Rectangle icon = CHARGE_ACTIVE_BOUNDS, white = CHARGE_BLINK_BOUNDS;
      this.portColor = PortGuiDraw.alphaTint(fade);
      this.drawChargeText(ICON_SHADOWS_BOUNDS, x + 1, y + 3);
      if (fill >= 1.0F) {
         this.drawChargeText(icon, x, y);
         if (sinceBack < FLASH_MS) {
            this.portColor = PortGuiDraw.alphaTint(fade * (1.0F - sinceBack / (float)FLASH_MS));
            this.drawChargeText(white, x, y);
         }

         return;
      }

      if (fill > 0.0F) {   // the bottom of the wing, painting in
         int h = Math.round(icon.height * fill);
         PortGuiDraw.blit(g, UI_TEXTURE, x, y + icon.height - h, icon.x, icon.y + icon.height - h, icon.width, h, PortGuiDraw.alphaTint(fade * 0.75F));
      }

      if (sinceSpent < POP_MS) {   // spent: up, a little bigger, fading, with a white blink
         float p = (float)RotationHelper.easeInOutQuad(sinceSpent / (float)POP_MS);
         float scale = 1.0F + 0.15F * p;
         g.pose().pushMatrix();
         g.pose().translate(x + icon.width / 2.0F, y + icon.height / 2.0F - 9.0F * p);
         g.pose().scale(scale, scale);
         PortGuiDraw.blit(g, UI_TEXTURE, -icon.width / 2, -icon.height / 2, icon.x, icon.y, icon.width, icon.height, PortGuiDraw.alphaTint(fade * (1.0F - p)));
         PortGuiDraw.blit(g, UI_TEXTURE, -icon.width / 2, -icon.height / 2, white.x, white.y, white.width, white.height,
            PortGuiDraw.alphaTint(fade * (float)Math.sin(Math.PI * p) * 0.8F));
         g.pose().popMatrix();
      }
   }

   public static void showHud() {
      if (!isUIVisible) {
         isUIVisible = true;
         uiFadeInStartTime = System.currentTimeMillis();
         uiFadeOutStartTime = 9223372036854775307L;
      }
   }

   /**
    * Begins the fade-out; the HUD disappears 500ms later (checked in the
    * overlay render).
    */
   public static void startFadeOut() {
      uiFadeOutStartTime = System.currentTimeMillis();
   }

   public static void hideHud() {
      isUIVisible = false;
      uiFadeOutStartTime = 9223372036854775307L;
      uiFadeInStartTime = 0L;
   }

   void drawChargeText(Rectangle bounds, int x, int y) {
      PortGuiDraw.blit(this.portGraphics, UI_TEXTURE, x, y, bounds.x, bounds.y, bounds.width, bounds.height, this.portColor);
   }

}
