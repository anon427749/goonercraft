package com.goonercraft.client.gui.ui;

import com.goonercraft.entity.BaseGirlEntity;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;

/// The wardrobe tab: the two kinds of skins, told apart. A girl's own skin (one girl, everyone sees it: her menu's Skin
/// tab, skins bought from villager women or given by the girl wand) and skin packs for this screen only (the button:
/// the reskin browser, every girl of a type in the pack's look, like a resource pack, for him alone).
///
/// Below: the skins the player has unlocked ([com.goonercraft.reskin.GirlSkins]) with their picture and the
/// girl each fits; hovering one shows it live in the preview box on a girl of that type.
public class WardrobeTab extends UiTab {
   private float spin = 20.0F;
   /// The hovered unlocked skin (shown live in the preview box), or null.
   private com.goonercraft.reskin.GirlSkins.Unlocked hovered;
   /// Wheel scroll of the skin list (pixels) and its visible span, from the last render.
   private int scroll;
   private int maxScroll;
   private int listTop;
   private int listBottom;

   @Override
   public Component title() {
      return Component.translatable("goonercraft.ui.wardrobe");
   }

   @Override
   public String icon() {
      return "wardrobe";   // a dress on a hanger
   }

   @Override
   public void init(UiWindowScreen screen, int x, int y, int w, int h) {
      super.init(screen, x, y, w, h);
      Minecraft mc = Minecraft.getInstance();
      if (mc.player != null) {   // skin packs for this screen only: every girl of a type looks like the pack, for him alone
         screen.add(new UiButton(x + w - 150, y + h - 18, 150, 18, Component.translatable("goonercraft.ui.wardrobe.every_girl"),
            () -> com.goonercraft.client.reskin.ReskinBrowserScreen.show(mc, null)));
      }
   }

   @Override
   public void render(GuiGraphicsExtractor g, int mouseX, int mouseY, float a) {
      float sway = (float)Math.sin(net.minecraft.util.Util.getMillis() / 1400.0) * 18.0F;
      BaseGirlEntity shown = this.hovered == null || !com.goonercraft.client.reskin.GirlSkinCache.loads(this.hovered.pack()) ? null
         : com.goonercraft.client.reskin.GirlSkinCache.preview(this.hovered.girls().split("/")[0], this.hovered.pack());
      UiDraw.entityBox(g, this.x, this.y, 96, this.h, shown, this.spin + sway, 1.0F);
      int tx = this.x + 104;
      int ty = this.y + 2;
      UiDraw.text(g, I18n.get("goonercraft.ui.wardrobe"), tx, ty, UiTheme.ACCENT_HI);
      ty += 14;
      for (FormattedCharSequence line : UiDraw.font().split(Component.translatable("goonercraft.ui.wardrobe.no_form"), this.w - 104)) {
         g.text(UiDraw.font(), line, tx, ty, UiTheme.MUTED, true);
         ty += 10;
      }

      this.renderSkins(g, tx, ty + 8, mouseX, mouseY);
   }

   /// The unlocked skins in the right column under the hint: [UiTheme#ROW_HEIGHT] rows (picture, name, a chip with the
   /// girl it fits), the hovered one highlighted; scrolls with the wheel when longer than the room above the outfit
   /// button.
   private void renderSkins(GuiGraphicsExtractor g, int tx, int ty, int mouseX, int mouseY) {
      Minecraft mc = Minecraft.getInstance();
      java.util.List<com.goonercraft.reskin.GirlSkins.Unlocked> skins = mc.player == null ? java.util.List.of()
         : com.goonercraft.reskin.GirlSkins.unlocked(mc.player);
      UiDraw.text(g, I18n.get("goonercraft.ui.wardrobe.skins"), tx, ty, UiTheme.GOLD);
      ty += 12;
      this.hovered = null;
      if (skins.isEmpty()) {
         UiDraw.text(g, I18n.get("goonercraft.ui.wardrobe.no_skins"), tx, ty, UiTheme.MUTED);
         return;
      }

      int rowW = this.x + this.w - tx;
      int row = UiTheme.ROW_HEIGHT + 1;
      int bottom = this.y + this.h - 22;
      this.listTop = ty;
      this.listBottom = bottom;
      this.maxScroll = Math.max(0, skins.size() * row - (bottom - ty));
      this.scroll = Math.max(0, Math.min(this.scroll, this.maxScroll));
      g.enableScissor(tx, ty, tx + rowW, bottom);
      int rowY = ty - this.scroll;
      for (com.goonercraft.reskin.GirlSkins.Unlocked skin : skins) {
         if (rowY + row > ty && rowY < bottom) {
            boolean over = mouseX >= tx && mouseX < tx + rowW && mouseY >= Math.max(ty, rowY) && mouseY < Math.min(bottom, rowY + UiTheme.ROW_HEIGHT);
            if (over) {
               this.hovered = skin;
            }

            UiDraw.row(g, tx, rowY, rowW, UiTheme.ROW_HEIGHT, over);
            net.minecraft.resources.Identifier thumb = com.goonercraft.client.reskin.GirlSkinCache.thumbnail(skin.pack());
            if (thumb != null) {
               com.goonercraft.client.compat.PortGuiDraw.blitSized(g, thumb, tx + 1, rowY + 1, 0, 0, 12, 12, 12, 12);
            }

            String fits = skin.girls();
            int chipX = tx + rowW - 2 - UiDraw.chipWidth(net.minecraft.world.item.ItemStack.EMPTY, fits);
            String name = UiDraw.font().plainSubstrByWidth(com.goonercraft.reskin.GirlSkins.name(skin.pack()), chipX - tx - 20);
            UiDraw.text(g, name, tx + 16, rowY + 3, UiTheme.TEXT);
            UiDraw.chip(g, chipX, rowY + 1, net.minecraft.world.item.ItemStack.EMPTY, fits, UiTheme.MUTED);
         }

         rowY += row;
      }

      g.disableScissor();
   }

   @Override
   public boolean mouseScrolled(double mouseX, double mouseY, double scroll) {
      if (this.maxScroll > 0 && mouseY >= this.listTop && mouseY < this.listBottom && mouseX >= this.x + 104) {
         this.scroll = (int)Math.max(0, Math.min(this.maxScroll, this.scroll - scroll * (UiTheme.ROW_HEIGHT + 1)));
         return true;
      }

      return false;
   }
}
