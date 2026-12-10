package com.goonercraft.client.gui;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;

/// 1.12 `GuiButton(id, x, y, w, h, text)`: a vanilla button that reports presses to its [PortGuiScreen]'s
/// `actionPerformed`.
public class PortGuiButton extends net.minecraft.client.gui.components.Button.Plain {
   public final int id;
   public final String displayString;
   /// Drawn in the UI framework's style ([com.goonercraft.client.gui.ui.UiDraw#button]) instead of the vanilla
   /// sprite, with an optional chip (price) on the right - see [#themed].
   private boolean themed;
   private net.minecraft.world.item.ItemStack chipIcon = net.minecraft.world.item.ItemStack.EMPTY;
   private String chipText;
   private int chipColor;
   /// A special button ([#special]): its tint (0: none) and the icon at its left.
   private int tint;
   private net.minecraft.world.item.ItemStack leadIcon = net.minecraft.world.item.ItemStack.EMPTY;

   public PortGuiButton(PortGuiScreen screen, int id, int x, int y, int width, int height, String displayString) {
      super(x, y, width, height, Component.literal(displayString), b -> screen.actionPerformed((PortGuiButton)b), DEFAULT_NARRATION);
      this.id = id;
      this.displayString = displayString;
   }

   /// Switches this button to the UI framework's look; `chipText` (may be null) is drawn in a chip on the right, after
   /// `chipIcon` (may be empty).
   public PortGuiButton themed(net.minecraft.world.item.ItemStack chipIcon, String chipText, int chipColor) {
      this.themed = true;
      this.chipIcon = chipIcon == null ? net.minecraft.world.item.ItemStack.EMPTY : chipIcon;
      this.chipText = chipText;
      this.chipColor = chipColor;
      return this;
   }

   /// The legacy menu row (1.12 `GirlInventoryScreen`): Minecraft's grey button, the label at its left, and the price
   /// (`tagText`, may be null for none, after `tagIcon`) in a dark tooltip box left of the button that slides out from
   /// behind it as `slide` goes 0..1.
   public PortGuiButton legacy(net.minecraft.world.item.ItemStack tagIcon, String tagText, int tagColor, float slide) {
      this.themed(tagIcon, tagText, tagColor);
      this.tag = true;
      this.tagSlide = slide;
      return this;
   }

   private boolean tag;
   private float tagSlide;

   /// The 1.12 price tag: a tooltip style box (dark, purple rim) with the count and the item, tucked behind the
   /// button's left edge until it slides out.
   private void extractTag(GuiGraphicsExtractor graphics, Font font) {
      int x = this.getX();
      int y = this.getY();
      int textW = font.width(this.chipText);
      // one width for every tag (room for "64x" and an item), so they line up; a longer text still gets its room
      int w = Math.max(4 + font.width("64x") + 19, 4 + textW + (this.chipIcon.isEmpty() ? 4 : 19));
      int left = x + 2 - Math.round(w * this.tagSlide);
      int right = left + w;
      int top = y + 1;
      int bottom = y + 19;
      int bg = 0xF0100010;
      int rimTop = 0x505000FF;
      int rimBottom = 0x5028007F;
      graphics.fill(left + 1, top, right - 1, bottom, bg);
      graphics.fill(left, top + 1, left + 1, bottom - 1, bg);
      graphics.fill(right - 1, top + 1, right, bottom - 1, bg);
      graphics.fillGradient(left + 1, top + 1, left + 2, bottom - 1, rimTop, rimBottom);
      graphics.fillGradient(right - 2, top + 1, right - 1, bottom - 1, rimTop, rimBottom);
      graphics.fill(left + 2, top + 1, right - 2, top + 2, rimTop);
      graphics.fill(left + 2, bottom - 2, right - 2, bottom - 1, rimBottom);
      int color = this.chipColor == com.goonercraft.client.gui.ui.UiTheme.GOLD ? 0xFFFFFFFF : this.chipColor;
      graphics.text(font, this.chipText, left + 4, y + 6, color, true);
      if (!this.chipIcon.isEmpty()) {
         graphics.item(this.chipIcon, left + 4 + textW + 1, y + 2);
      }
   }

   /// A special button (Galath's fly and strip): Minecraft's button washed in `tint`, `icon` at the left and the label
   /// after it.
   public PortGuiButton special(net.minecraft.world.item.ItemStack icon, int tint) {
      this.tint = tint;
      this.leadIcon = icon == null ? net.minecraft.world.item.ItemStack.EMPTY : icon;
      return this;
   }

   private void extractSpecial(GuiGraphicsExtractor graphics, int mouseX, int mouseY) {
      int x = this.getX();
      int y = this.getY();
      int w = this.getWidth();
      int h = this.getHeight();
      this.extractDefaultSprite(graphics);
      boolean hover = this.active && mouseX >= x && mouseX < x + w && mouseY >= y && mouseY < y + h;
      graphics.fill(x + 1, y + 1, x + w - 1, y + h - 1, (this.tint & 0xFFFFFF) | (hover ? 0x90000000 : 0x60000000));
      int textX = x + 8;
      if (!this.leadIcon.isEmpty()) {
         graphics.item(this.leadIcon, x + 5, y + (h - 16) / 2);
         textX = x + 24;
      }

      Font font = Minecraft.getInstance().font;
      String label = font.plainSubstrByWidth(this.getMessage().getString(), Math.max(0, x + w - 4 - textX));
      graphics.text(font, label, textX, y + (h - 8) / 2, this.active ? 0xFFFFFFFF : 0xFFA0A0A0, true);
   }

   /// The first version's look: Minecraft's own grey button, the price (item and count) plainly on its right.
   private void extractThemed(GuiGraphicsExtractor graphics) {
      int x = this.getX();
      int y = this.getY();
      int w = this.getWidth();
      int h = this.getHeight();
      Font font = Minecraft.getInstance().font;
      if (this.tag) {
         if (this.chipText != null && this.tagSlide > 0.0F) {
            this.extractTag(graphics, font);
         }

         this.extractDefaultSprite(graphics);
         this.fittedLabel(graphics, font, x + 5, w - 10, y + (h - 8) / 2, this.active ? 0xFFFFFFFF : 0xFFA0A0A0);
         return;
      }

      this.extractDefaultSprite(graphics);
      int right = x + w - 4;
      if (this.chipText != null) {
         right -= font.width(this.chipText);
         graphics.text(font, this.chipText, right, y + (h - 8) / 2, this.chipColor, true);
         if (!this.chipIcon.isEmpty()) {
            right -= 17;
            graphics.item(this.chipIcon, right, y + (h - 16) / 2);
         }

         right -= 3;
      }

      String label = font.plainSubstrByWidth(this.getMessage().getString(), Math.max(0, right - x - 6));
      int color = this.active ? 0xFFFFFFFF : 0xFFA0A0A0;
      graphics.text(font, label, this.chipText != null ? x + 6 : x + (w - font.width(label)) / 2, y + (h - 8) / 2, color, true);
   }

   /// The too long label being hovered, when that hover began and when it was last drawn (ms). Static: menus rebuild
   /// their buttons every frame, a field would restart the slide each frame.
   private static String hoverText;
   private static long hoverSince;
   private static long hoverSeen;

   /// A menu row's label, centered in `left`..`left + avail`. Too long: cut with "..."; while hovered it slides slowly
   /// from its start to its end and back (pausing at both ends) so the whole name can be read.
   private void fittedLabel(GuiGraphicsExtractor graphics, Font font, int left, int avail, int textY, int color) {
      String text = this.getMessage().getString();
      int textW = font.width(text);
      if (avail <= 0) {
         return;
      }

      if (textW <= avail) {
         graphics.text(font, text, left + (avail - textW) / 2, textY, color, true);
         return;
      }

      boolean onScreen = this.getX() >= 0 && this.getY() >= 0 && this.getRight() <= graphics.guiWidth() && this.getBottom() <= graphics.guiHeight();
      if (!this.isHovered() || !onScreen) {   // cut, "..." at the end
         String cut = font.plainSubstrByWidth(text, Math.max(0, avail - font.width("..."))).stripTrailing() + "...";
         graphics.text(font, cut, left + (avail - font.width(cut)) / 2, textY, color, true);
         return;
      }

      long now = net.minecraft.util.Util.getMillis();
      if (!text.equals(hoverText) || now - hoverSeen > 150L) {   // a new hover: start at the beginning
         hoverText = text;
         hoverSince = now;
      }

      hoverSeen = now;

      int overflow = textW - avail;
      float travelMs = overflow * 1000.0F / 18.0F;   // 18 px a second: slow enough to read
      float pauseMs = 700.0F;
      float cycle = 2.0F * (pauseMs + travelMs);
      float t = (now - hoverSince) % cycle;
      float offset;
      if (t < pauseMs) {
         offset = 0.0F;
      } else if (t < pauseMs + travelMs) {
         offset = (t - pauseMs) / travelMs * overflow;
      } else if (t < 2.0F * pauseMs + travelMs) {
         offset = overflow;
      } else {
         offset = overflow * (1.0F - (t - 2.0F * pauseMs - travelMs) / travelMs);
      }

      graphics.enableScissor(left, this.getY(), left + avail, this.getBottom());
      graphics.text(font, text, left - Math.round(offset), textY, color, true);
      graphics.disableScissor();
   }

   /// Vanilla scrolls a label that is wider than the button inside a clip rectangle cut to the screen; 26.3 crashes
   /// ("Scissor size must be >0") when that rectangle is empty - e.g. the interaction menu's buttons, which slide in
   /// from beyond the screen edge, with a long (or missing) translation. Such a label is drawn cut to the button
   /// instead until the button is fully on screen.
   @Override
   protected void extractContents(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float a) {
      if (this.tint != 0) {
         this.extractSpecial(graphics, mouseX, mouseY);
         return;
      }

      if (this.themed) {
         this.extractThemed(graphics);
         return;
      }

      Font font = Minecraft.getInstance().font;
      boolean onScreen = this.getX() >= 0 && this.getY() >= 0 && this.getRight() <= graphics.guiWidth() && this.getBottom() <= graphics.guiHeight();
      if (onScreen || font.width(this.getMessage()) <= this.getWidth() - 4) {
         super.extractContents(graphics, mouseX, mouseY, a);
         return;
      }

      this.extractDefaultSprite(graphics);
      String text = font.plainSubstrByWidth(this.getMessage().getString(), this.getWidth() - 4);
      graphics.centeredText(font, text, this.getX() + this.getWidth() / 2, this.getY() + (this.getHeight() - 8) / 2, this.active ? 0xFFFFFFFF : 0xFFA0A0A0);
   }
}
