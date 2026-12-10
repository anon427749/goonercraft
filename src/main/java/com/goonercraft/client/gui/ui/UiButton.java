package com.goonercraft.client.gui.ui;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.input.InputWithModifiers;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;

/// A themed button: label (left-aligned after an optional item icon, else centred) on a [UiDraw#button] face, with an
/// optional price / state chip on the right. Vanilla widget underneath (focus, keyboard, narration).
public class UiButton extends AbstractButton {
   public enum Style { NORMAL, PRIMARY, DANGER }

   private final Runnable onPress;
   private Style style = Style.NORMAL;
   private ItemStack icon = ItemStack.EMPTY;
   private ItemStack chipIcon = ItemStack.EMPTY;
   private String chipText;
   private int chipColor = UiTheme.GOLD;
   private int textColor = UiTheme.TEXT;

   public UiButton(int x, int y, int width, int height, Component message, Runnable onPress) {
      super(x, y, width, height, message);
      this.onPress = onPress;
   }

   public UiButton style(Style style) {
      this.style = style;
      return this;
   }

   public UiButton icon(ItemStack icon) {
      this.icon = icon == null ? ItemStack.EMPTY : icon;
      return this;
   }

   /// A chip on the right side (e.g. the price: item + "2x").
   public UiButton chip(ItemStack icon, String text, int color) {
      this.chipIcon = icon == null ? ItemStack.EMPTY : icon;
      this.chipText = text;
      this.chipColor = color;
      return this;
   }

   public UiButton textColor(int color) {
      this.textColor = color;
      return this;
   }

   @Override
   public void onPress(InputWithModifiers input) {
      this.onPress.run();
   }

   @Override
   protected void extractContents(GuiGraphicsExtractor g, int mouseX, int mouseY, float a) {
      int base = switch (this.style) {
         case PRIMARY -> UiTheme.PRIMARY;
         case DANGER -> UiTheme.DANGER;
         default -> UiTheme.ROW;
      };
      int x = this.getX();
      int y = this.getY();
      int w = this.getWidth();
      int h = this.getHeight();
      UiDraw.button(g, x, y, w, h, base, this.isHoveredOrFocused(), this.active);
      int right = x + w - 3;
      if (this.chipText != null) {
         int cw = UiDraw.chipWidth(this.chipIcon, this.chipText);
         right -= cw;
         UiDraw.chip(g, right, y + (h - 12) / 2, this.chipIcon, this.chipText, this.chipColor);
         right -= 3;
      }

      String label = this.getMessage().getString();
      int ty = y + (h - 8) / 2 + 1;
      int color = this.active ? this.textColor : UiTheme.DISABLED;
      if (!this.icon.isEmpty()) {
         g.item(this.icon, x + 3, y + (h - 16) / 2);
         label = UiDraw.font().plainSubstrByWidth(label, right - x - 22);
         UiDraw.text(g, label, x + 22, ty, color);
      } else if (this.chipText != null) {
         label = UiDraw.font().plainSubstrByWidth(label, right - x - 6);
         UiDraw.text(g, label, x + 6, ty, color);
      } else {
         label = UiDraw.font().plainSubstrByWidth(label, w - 6);
         UiDraw.centeredText(g, label, x + w / 2, ty, color);
      }
   }

   @Override
   protected void updateWidgetNarration(NarrationElementOutput output) {
      this.defaultButtonNarrationText(output);
   }
}
