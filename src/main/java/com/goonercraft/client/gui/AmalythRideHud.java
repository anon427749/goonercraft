package com.goonercraft.client.gui;

import com.goonercraft.client.compat.PortGuiDraw;
import com.goonercraft.compat.PortIds;
import com.goonercraft.entity.AmalythEntity;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.resources.Identifier;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.client.event.RenderGuiLayerEvent;

/// CLIENT: the HUD while he rides Amalyth, Galath's flight HUD ([GalathFlightHud]) done for her: a painted brush stroke
/// above the hotbar with her five wings on it (Galath has three), her breath's fire comet left of them and her
/// teleport's rune ring right of them. Sheet: `textures/gui/amalyth_ride_ui.png` (tools/amalyth_ride_ui.py).
/// - a wing is lit while its boost is there; spending one pops it up and away in a white flash (Galath's pip
///   animation), the next one to come back paints in from the bottom and flashes white when it is whole;
/// - the breath and the teleport show their shadow while they cool down, the icon painting in from the bottom as the
///   cooldown runs out, and a white flash with a little pop when ready.
/// All from her synced [AmalythEntity#RIDE_HUD].
public class AmalythRideHud {
   static final Identifier SHEET = PortIds.of("goonercraft", "textures/gui/amalyth_ride_ui.png");
   static final int ICON_W = 26;
   static final int ICON_H = 36;
   static final int WING_U = 0;
   static final int PORTAL_U = 52;
   static final int BREATH_U = 104;
   static final int STROKE_V = 128;
   static final int STROKE_W = 220;
   static final int STROKE_H = 46;
   /// Wing spacing, and the extra room between the wings and the two moves.
   static final int WING_STEP = 20;
   static final int MOVE_GAP = 26;
   static final long POP_MS = 200L;
   static final long FLASH_MS = 350L;
   /// When each wing went out / came back, when each move came ready (ms).
   final long[] spentAt = new long[AmalythEntity.BOOSTS];
   final long[] backAt = new long[AmalythEntity.BOOSTS];
   final long[] readyAt = new long[2];
   final boolean[] wasReady = {true, true};
   int lastBoosts = AmalythEntity.BOOSTS;
   long shownAt;
   boolean shown;

   @SubscribeEvent
   public void onRender(RenderGuiLayerEvent.Post event) {
      if (!PortGuiLayers.isTextLayer(event)) {
         return;
      }

      Minecraft mc = Minecraft.getInstance();
      int hud = mc.player != null && mc.player.getVehicle() instanceof AmalythEntity amalyth ? amalyth.getEntityData().get(AmalythEntity.RIDE_HUD) : 0;
      if (!AmalythEntity.hudRiding(hud) || mc.gui.hud.isHidden()) {
         this.shown = false;
         return;
      }

      long now = System.currentTimeMillis();
      int boosts = AmalythEntity.hudBoosts(hud);
      if (!this.shown) {
         this.shown = true;
         this.shownAt = now;
         this.lastBoosts = boosts;
      }

      for (int i = boosts; i < this.lastBoosts && i < this.spentAt.length; i++) {
         this.spentAt[i] = now;
      }

      for (int i = this.lastBoosts; i < boosts && i < this.backAt.length; i++) {
         this.backAt[i] = now;
      }

      this.lastBoosts = boosts;
      GuiGraphicsExtractor g = event.getGuiGraphics();
      float fade = Math.min(1.0F, (now - this.shownAt) / 400.0F);
      int[] at = com.goonercraft.RideHudSpot.place(g.guiWidth(), g.guiHeight(), STROKE_W);   // the setting: top middle unless moved
      int cx = at[0];
      int y = at[1] + 4;
      PortGuiDraw.blit(g, SHEET, cx - STROKE_W / 2, y - 4, 0, STROKE_V, STROKE_W, STROKE_H, PortGuiDraw.alphaTint(fade * 0.9F));
      for (int i = 0; i < AmalythEntity.BOOSTS; i++) {
         int x = cx + (i - 2) * WING_STEP - ICON_W / 2;
         float fill = i < boosts ? 1.0F : i == boosts ? AmalythEntity.hudRegen(hud) : 0.0F;
         this.wing(g, x, y, fill, now - this.spentAt[i], now - this.backAt[i], fade);
      }

      int side = 2 * WING_STEP + MOVE_GAP;
      this.move(g, 0, BREATH_U, cx - side - ICON_W / 2, y, AmalythEntity.hudBreath(hud), now, fade);
      this.move(g, 1, PORTAL_U, cx + side - ICON_W / 2, y, AmalythEntity.hudBlink(hud), now, fade);
   }

   /// One wing: its shadow; lit (or painting in from the bottom while it comes back); popping up and away when spent.
   void wing(GuiGraphicsExtractor g, int x, int y, float fill, long sinceSpent, long sinceBack, float fade) {
      PortGuiDraw.blit(g, SHEET, x, y, WING_U + ICON_W, 0, ICON_W, ICON_H, PortGuiDraw.alphaTint(fade));
      if (fill >= 1.0F) {
         PortGuiDraw.blit(g, SHEET, x, y, WING_U, 0, ICON_W, ICON_H, PortGuiDraw.alphaTint(fade));
         if (sinceBack < FLASH_MS) {
            PortGuiDraw.blit(g, SHEET, x, y, WING_U, ICON_H, ICON_W, ICON_H, PortGuiDraw.alphaTint(fade * (1.0F - sinceBack / (float)FLASH_MS)));
         }
         return;
      }

      if (fill > 0.0F) {
         this.partial(g, WING_U, x, y, fill, fade * 0.75F);
      }

      if (sinceSpent < POP_MS) {   // Galath's spent pip: up, a little bigger, fading, with a white blink
         float p = easeInOutQuad(sinceSpent / (float)POP_MS);
         float scale = 1.0F + 0.15F * p;
         g.pose().pushMatrix();
         g.pose().translate(x + ICON_W / 2.0F, y + ICON_H / 2.0F - 9.0F * p);
         g.pose().scale(scale, scale);
         PortGuiDraw.blit(g, SHEET, -ICON_W / 2, -ICON_H / 2, WING_U, 0, ICON_W, ICON_H, PortGuiDraw.alphaTint(fade * (1.0F - p)));
         PortGuiDraw.blit(g, SHEET, -ICON_W / 2, -ICON_H / 2, WING_U, ICON_H, ICON_W, ICON_H, PortGuiDraw.alphaTint(fade * (float)Math.sin(Math.PI * p) * 0.8F));
         g.pose().popMatrix();
      }
   }

   /// A move (breath, teleport): shadow while it cools down with the icon painting in from the bottom; ready, the icon
   /// whole, with a white flash and a little pop the moment it comes ready. `left`: cooldown left, 0..1.
   void move(GuiGraphicsExtractor g, int slot, int u, int x, int y, float left, long now, float fade) {
      boolean ready = left <= 0.0F;
      if (ready && !this.wasReady[slot]) {
         this.readyAt[slot] = now;
      }

      this.wasReady[slot] = ready;
      PortGuiDraw.blit(g, SHEET, x, y, u + ICON_W, 0, ICON_W, ICON_H, PortGuiDraw.alphaTint(fade));
      if (!ready) {
         this.partial(g, u, x, y, 1.0F - left, fade * 0.55F);
         return;
      }

      long since = now - this.readyAt[slot];
      float pop = since < FLASH_MS ? (float)Math.sin(Math.PI * since / FLASH_MS) * 0.12F : 0.0F;
      g.pose().pushMatrix();
      g.pose().translate(x + ICON_W / 2.0F, y + ICON_H / 2.0F);
      g.pose().scale(1.0F + pop, 1.0F + pop);
      PortGuiDraw.blit(g, SHEET, -ICON_W / 2, -ICON_H / 2, u, 0, ICON_W, ICON_H, PortGuiDraw.alphaTint(fade));
      if (since < FLASH_MS) {
         PortGuiDraw.blit(g, SHEET, -ICON_W / 2, -ICON_H / 2, u, ICON_H, ICON_W, ICON_H, PortGuiDraw.alphaTint(fade * (1.0F - since / (float)FLASH_MS)));
      }
      g.pose().popMatrix();
   }

   /// The bottom `fill` of an icon (painting in from the bottom).
   void partial(GuiGraphicsExtractor g, int u, int x, int y, float fill, float alpha) {
      int h = Math.round(ICON_H * Math.min(1.0F, fill));
      if (h > 0) {
         PortGuiDraw.blit(g, SHEET, x, y + ICON_H - h, u, ICON_H - h, ICON_W, h, PortGuiDraw.alphaTint(alpha));
      }
   }

   static float easeInOutQuad(float t) {
      t = Math.max(0.0F, Math.min(1.0F, t));
      return t < 0.5F ? 2 * t * t : 1 - (float)Math.pow(-2 * t + 2, 2) / 2;
   }
}
