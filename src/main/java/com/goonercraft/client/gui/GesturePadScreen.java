package com.goonercraft.client.gui;

import com.goonercraft.client.compat.PortGuiDraw;
import com.goonercraft.compat.PortIds;
import com.goonercraft.entity.BaseGirlEntity;
import com.goonercraft.entity.GoblinEntity;
import com.goonercraft.entity.Action;
import com.goonercraft.client.ClientProxy;
import com.goonercraft.util.ThreadNames;
import net.minecraft.client.Minecraft;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.resources.Identifier;

/**
 * Direction-pad control screen for Galath (and goblin throw/pickup): the
 * player holds the mouse in one of four quadrants around the screen center and
 * closes the screen (release key or Escape) to commit the action.
 * <p>
 * <b>Action decision.</b> While open, per-frame mouse position accumulates
 * quadrant indicators ({@code animLeft/Right/Top/Bottom}, clamped to 0..1).
 * {@link #onGuiClosed()} then picks: left = start throwing
 * ({@code Action.START_THROWING}), top = throw the goblin at the player,
 * bottom = pick the goblin up. For non-goblin targets only the left action is
 * meaningful.
 * <p>
 * CLIENT-side only. Closing the screen is what commits the action — if a
 * future editor makes closing conditional, the action must still be dispatched
 * exactly once.
 */
public class GesturePadScreen extends PortGuiScreen {
   static final Identifier GUI_TEXTURE = PortIds.of("goonercraft", "textures/gui/command.png");
   float animProgress = 0.0F;
   float animLeft = 0.0F;
   float animRight = 0.0F;
   float animTop = 0.0F;
   float animBottom = 0.0F;
   BaseGirlEntity targetEntity;
   boolean isGoblinTarget = false;
   /// Dev tests: closing does nothing (the pad's screenshot).
   public boolean portSkipAction;

   public GesturePadScreen(BaseGirlEntity target) {
      this.targetEntity = target;
      this.isGoblinTarget = target instanceof GoblinEntity;
   }

   /**
    * Commits the chosen action from the accumulated quadrant indicators (see
    * class javadoc). Must fire exactly once per screen lifetime.
    */
   @Override
   public void onGuiClosed() {
      super.onGuiClosed();
      if (this.portSkipAction) {
         return;
      }

      if (this.animTop != 0.0F || this.animBottom != 0.0F || this.animLeft != 0.0F) {
         if (this.animLeft > 0.0F) {
            this.startGoblinThrow();
         } else if (this.isGoblinTarget) {
            if (this.animTop > this.animBottom) {
               this.throwGoblin();
            } else {
               this.pickupGoblin();
            }
         }
      }
   }

   /**
    * Marks the goblin to be thrown at the local player (entity-side flag set
    * via {@code setThrowTarget}).
    */
   void throwGoblin() {
      if (this.isGoblinTarget) {
         ((GoblinEntity)this.targetEntity).setThrowTarget(Minecraft.getInstance().player.getUUID());
      }
   }

   /**
    * Marks the goblin to be picked up by the local player
    * ({@code setPickupTarget}).
    */
   void pickupGoblin() {
      ((GoblinEntity)this.targetEntity).setPickupTarget(Minecraft.getInstance().player.getUUID());
   }

   /**
    * Starts the throw sequence ({@code Action.START_THROWING}) — only valid
    * while the target girl is not already interacting with another player.
    */
   void startGoblinThrow() {
      if (this.targetEntity.getInteractionPlayerUUID() == null) {
         this.targetEntity.setCurrentAction(Action.START_THROWING);
      }
   }

   /**
    * Closes the screen when the pad toggle key is released — either G
    * (keyBindings[0], the original) or RShift (keyBindings[2], the dual
    * keybind). Committing the chosen action happens in {@link #onGuiClosed()},
    * so without this the pad stayed open until Escape.
    */
   @Override
   public boolean keyReleased(KeyEvent event) {
      boolean padToggle = ClientProxy.keyBindings[0].matches(event) || ClientProxy.keyBindings[2].matches(event);
      if (padToggle) {
         closeScreen();
         return true;
      }

      return super.keyReleased(event);
   }

   /**
    * Draws the pad in the mod's UI ([com.goonercraft.client.gui.ui.UiTheme]): "Throw her" on the left,
    * "Use her" on the right, which opens into "Paizuri" (up) and "Full nelson" (down) once the mouse is on that side.
    * The picked one is lit; a hint says to let go of the key. Mouse-side accumulation (animLeft/Right/Top/Bottom)
    * happens here, which {@link #onGuiClosed()} reads when the screen closes. 1.12 drew baked labels from
    * `command.png`.
    */
   @Override
   public void drawScreen(int mouseX, int mouseY, float partialTicks) {
      super.drawScreen(mouseX, mouseY, partialTicks);
      float tickLength = PortGuiDraw.tickLength();
      this.animProgress = Math.min(1.0F, this.animProgress + tickLength / 5.0F);
      this.animLeft = ThreadNames.clampFloat(this.animLeft + (mouseX < this.width / 2 ? 1 : -1) * tickLength, 0.0F, 1.0F);
      this.animRight = ThreadNames.clampFloat(this.animRight + (mouseX > this.width / 2 ? 1 : -1) * tickLength, 0.0F, 1.0F);
      this.animTop = ThreadNames.clampFloat(this.animTop + (mouseY < this.height / 2 - 1 ? 1 : -1) * tickLength, 0.0F, 1.0F);
      this.animBottom = ThreadNames.clampFloat(this.animBottom + (mouseY > this.height / 2 ? 1 : -1) * tickLength, 0.0F, 1.0F);
      var g = this.portGraphics;
      var pose = g.pose();
      float scale = (float)this.easeOutBack(this.animProgress);
      int cx = this.width / 2;
      int cy = this.height / 2;
      pose.pushMatrix();
      pose.translate(cx, cy);
      pose.scale(scale, scale);
      final int w = 76;
      final int h = 30;
      final int gap = 6;
      boolean left = this.animLeft > 0.0F;
      this.padButton(-w - gap / 2 - Math.round(this.animLeft * 6.0F), -h / 2, w, h, "throw", left, 1.0F + this.animLeft * 0.08F);
      if (this.isGoblinTarget) {
         float open = this.animRight;
         int x = gap / 2 + Math.round(open * 6.0F);
         if (open < 1.0F) {
            this.padButton(x, -h / 2, w, h, "use", false, 1.0F - open * 0.3F);
         }

         if (open > 0.0F) {   // "use her" opens into her two scenes
            boolean up = !left && this.animTop > this.animBottom;
            int spread = Math.round(open * (h / 2 + gap / 2));
            this.padButton(x, -h / 2 - spread, w, h, "paizuri", up, open);
            this.padButton(x, -h / 2 + spread, w, h, "nelson", !left && !up, open);
         }
      }

      pose.popMatrix();
      String key = ClientProxy.keyBindings[0].getTranslatedKeyMessage().getString();
      com.goonercraft.client.gui.ui.UiDraw.centeredText(g, net.minecraft.network.chat.Component.translatable("goonercraft.ui.goblin.hint", key).getString(),
         cx, cy + h + 26, com.goonercraft.client.gui.ui.UiTheme.MUTED);
   }

   /// One button of the pad, `scale` around its own center (`label`: `goonercraft.ui.goblin.<label>`).
   private void padButton(int x, int y, int w, int h, String label, boolean picked, float scale) {
      if (scale <= 0.05F) {
         return;
      }

      var g = this.portGraphics;
      var pose = g.pose();
      pose.pushMatrix();
      pose.translate(x + w / 2.0F, y + h / 2.0F);
      pose.scale(scale, scale);
      int bx = -w / 2;
      int by = -h / 2;
      com.goonercraft.client.gui.ui.UiDraw.button(g, bx, by, w, h, com.goonercraft.client.gui.ui.UiTheme.PANEL, picked, true);
      if (picked) {   // a rose frame around the one she'd do
         int accent = com.goonercraft.client.gui.ui.UiTheme.ACCENT;
         g.fill(bx - 1, by - 1, bx + w + 1, by, accent);
         g.fill(bx - 1, by + h, bx + w + 1, by + h + 1, accent);
         g.fill(bx - 1, by, bx, by + h, accent);
         g.fill(bx + w, by, bx + w + 1, by + h, accent);
      }

      String text = net.minecraft.network.chat.Component.translatable("goonercraft.ui.goblin." + label).getString();
      com.goonercraft.client.gui.ui.UiDraw.centeredText(g, text, 0, -4, picked
         ? com.goonercraft.client.gui.ui.UiTheme.ACCENT_HI : com.goonercraft.client.gui.ui.UiTheme.TEXT);
      pose.popMatrix();
   }

   double easeOutBack(double t) {
      double c1 = 1.70158;
      double c3 = 2.70158;
      return 1.0 + c3 * Math.pow(t - 1.0, 3.0) + c1 * Math.pow(t - 1.0, 2.0);
   }

   @Override
   public boolean doesGuiPauseGame() {
      return false;
   }

}
