package com.goonercraft.client.gui;

import com.goonercraft.client.gui.ui.UiDraw;
import com.goonercraft.client.gui.ui.UiTheme;
import com.goonercraft.client.reskin.GirlSkinCache;
import com.goonercraft.entity.BaseGirlEntity;
import com.goonercraft.networking.PacketHandler;
import com.goonercraft.networking.SetGirlSkinPacket;
import com.goonercraft.reskin.GirlSkins;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;

/// A girl's own skin (the Skins button under her equipment, [GirlInventoryContainerGui2], the girl wand): "Default"
/// and the skins that fit her type (the player's unlocked ones, [GirlSkins#fitting]; the wand: every pack he has). The
/// mod's dark window: her live preview on the left (the hovered row, else what she wears, [GirlSkinCache#preview]),
/// the skins as a scrolling list on the right (wheel or the bar). A click tells the server ([SetGirlSkinPacket]) and
/// she wears it from then on, she alone.
public class SkinPickerScreen extends Screen implements GirlScreen {
   static final int WIDTH = 300;
   static final int HEIGHT = 196;
   static final int ROW = UiTheme.ROW_HEIGHT + 4;
   static final int PREVIEW = 100;

   final BaseGirlEntity girl;
   final List<GirlSkins.Unlocked> skins;
   final String type;
   /// Her menu, back to it on close (null: closes).
   final Screen back;
   /// The window's corner and the list's box (from the last frame).
   int windowX;
   int windowY;
   int listX;
   int listY;
   int listW;
   int listH;
   /// The list's scroll (pixels), and the row under the mouse (-1 none).
   int scroll;
   int hovered = -1;

   public SkinPickerScreen(BaseGirlEntity girl, Player player) {
      this(girl, player, null);
   }

   public SkinPickerScreen(BaseGirlEntity girl, Player player, Screen back) {
      this(girl, GirlSkins.fitting(player, girl), back);
   }

   SkinPickerScreen(BaseGirlEntity girl, List<GirlSkins.Unlocked> skins, Screen back) {
      super(Component.translatable("goonercraft.skin.picker", girl.getName()));
      this.girl = girl;
      this.back = back;
      this.type = GirlSkins.type(girl);
      this.skins = skins;
   }

   public static void open(BaseGirlEntity girl, Player player) {
      Minecraft.getInstance().gui.setScreen(new SkinPickerScreen(girl, player));
   }

   /// The girl wand's picker: every pack in the player's reskin folder that fits her, owned or not.
   public static void openAll(BaseGirlEntity girl, Player player) {
      String type = GirlSkins.type(girl);
      if (type.isEmpty()) {
         player.sendOverlayMessage(Component.translatable("goonercraft.wand.no_skins", girl.getName()));
         return;
      }

      List<GirlSkins.Unlocked> all = new java.util.ArrayList<>();
      for (com.goonercraft.reskin.ReskinEntry pack : com.goonercraft.client.reskin.ReskinManager.INSTANCE.scan()) {
         GirlSkins.Unlocked skin = new GirlSkins.Unlocked(pack.girlSummary(), com.goonercraft.reskin.SkinShop.packId(pack));
         if (skin.fits(type)) {
            all.add(skin);
         }
      }

      Minecraft.getInstance().gui.setScreen(new SkinPickerScreen(girl, all, null));
   }

   @Override
   public boolean isPauseScreen() {
      return false;
   }

   int rows() {
      return this.skins.size() + 1;
   }

   String pack(int row) {
      return row == 0 ? "" : this.skins.get(row - 1).pack();
   }

   int maxScroll() {
      return Math.max(0, this.rows() * ROW - this.listH);
   }

   @Override
   public void extractBackground(GuiGraphicsExtractor g, int mouseX, int mouseY, float a) {
   }

   @Override
   public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float a) {
      int x = (this.width - WIDTH) / 2;
      int y = Math.max(4, (this.height - HEIGHT) / 2);
      this.windowX = x;
      this.windowY = y;
      LookTabs.window(g, this.width, this.height, x, y, WIDTH, HEIGHT);

      int in = UiTheme.PAD;
      UiDraw.text(g, this.title.getString(), x + in, y + in, UiTheme.ACCENT_HI);
      this.listX = x + in + PREVIEW + UiTheme.GAP;
      this.listY = y + in + 14;
      this.listW = x + WIDTH - in - this.listX - 6;   // (the scroll bar on its right)
      this.listH = y + HEIGHT - in - this.listY;
      this.scroll = Math.max(0, Math.min(this.scroll, this.maxScroll()));

      // the rows: picture, name, "Worn" on the one she wears
      String worn = this.girl.getEntityData().get(BaseGirlEntity.SKIN);
      this.hovered = -1;
      UiDraw.well(g, this.listX - 1, this.listY - 1, this.listW + 2, this.listH + 2);
      g.enableScissor(this.listX, this.listY, this.listX + this.listW, this.listY + this.listH);
      for (int row = 0; row < this.rows(); row++) {
         int ry = this.listY + row * ROW - this.scroll;
         if (ry + ROW <= this.listY || ry >= this.listY + this.listH) {
            continue;
         }

         String pack = this.pack(row);
         boolean over = mouseX >= this.listX && mouseX < this.listX + this.listW && mouseY >= Math.max(this.listY, ry)
            && mouseY < Math.min(this.listY + this.listH, ry + ROW - 2);
         if (over) {
            this.hovered = row;
         }

         UiDraw.row(g, this.listX, ry, this.listW, ROW - 2, over || pack.equals(worn));
         int textX = this.listX + 6;
         net.minecraft.resources.Identifier thumb = pack.isEmpty() ? null : GirlSkinCache.thumbnail(pack);
         if (thumb != null) {
            com.goonercraft.client.compat.PortGuiDraw.blitSized(g, thumb, this.listX + 4, ry + 1, 0, 0, ROW - 4, ROW - 4, ROW - 4, ROW - 4);
            textX = this.listX + ROW + 2;
         }

         String chip = pack.equals(worn) ? I18n.get("goonercraft.skin.worn") : null;
         int right = this.listX + this.listW - 3 - (chip == null ? 0 : UiDraw.chipWidth(ItemStack.EMPTY, chip) + 3);
         String label = row == 0 ? I18n.get("goonercraft.skin.default") : GirlSkins.name(pack);
         UiDraw.text(g, UiDraw.font().plainSubstrByWidth(label, right - textX), textX, ry + (ROW - 2 - 8) / 2 + 1, UiTheme.TEXT);
         if (chip != null) {
            UiDraw.chip(g, right + 3, ry + (ROW - 2 - 12) / 2, ItemStack.EMPTY, chip, UiTheme.GOOD);
         }
      }

      g.disableScissor();

      // the scroll bar, when the list is longer than its box
      int barX = this.listX + this.listW + 2;
      if (this.maxScroll() > 0) {
         int total = this.rows() * ROW;
         int knob = Math.max(12, this.listH * this.listH / total);
         int knobY = this.listY + (int)((long)(this.listH - knob) * this.scroll / this.maxScroll());
         g.fill(barX, this.listY, barX + 3, this.listY + this.listH, UiTheme.WELL);
         g.fill(barX, knobY, barX + 3, knobY + knob, UiTheme.ACCENT);
      }

      if (this.skins.isEmpty()) {   // no skins of hers: where they come from
         int ty = this.listY + ROW + 4;
         for (FormattedCharSequence line : UiDraw.font().split(Component.translatable(com.goonercraft.girl.Pronouns.key(this.girl, "goonercraft.skin.none_fit")), this.listW - 8)) {
            g.text(UiDraw.font(), line, this.listX + 4, ty, UiTheme.MUTED, true);
            ty += 10;
         }
      }

      // her preview: the hovered skin, else what she wears
      int shown = this.hovered >= 0 ? this.hovered : 0;
      if (this.hovered < 0) {
         for (int row = 1; row < this.rows(); row++) {
            if (this.pack(row).equals(worn)) {
               shown = row;
            }
         }
      }

      String shownPack = this.pack(shown);
      float spin = 20.0F + (float)Math.sin(net.minecraft.util.Util.getMillis() / 1400.0) * 25.0F;
      int px = x + in;
      int py = y + in + 14;
      int ph = y + HEIGHT - in - py;
      if (shownPack.isEmpty() || GirlSkinCache.loads(shownPack)) {
         UiDraw.entityBox(g, px, py, PREVIEW, ph, GirlSkinCache.preview(this.type, shownPack), spin, 1.0F);
      } else {
         UiDraw.well(g, px, py, PREVIEW, ph);
         GirlSkinCache.drawThumbnail(g, shownPack, px + 1, py + 1, PREVIEW - 2, ph - 2);
      }

      super.extractRenderState(g, mouseX, mouseY, a);
   }

   @Override
   public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
      if (mouseX >= this.listX && mouseX < this.listX + this.listW + 6 && mouseY >= this.listY && mouseY < this.listY + this.listH) {
         this.scroll = Math.max(0, Math.min(this.maxScroll(), this.scroll - (int)(scrollY * ROW)));
         return true;
      }

      return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
   }

   @Override
   public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
      int barX = this.listX + this.listW + 2;
      if (event.button() == 0 && this.maxScroll() > 0 && event.x() >= barX - 2 && event.x() < barX + 6) {   // the bar
         double f = (event.y() - this.listY) / (double)this.listH;
         this.scroll = (int)Math.max(0, Math.min(this.maxScroll(), f * this.maxScroll()));
         return true;
      }

      return super.mouseDragged(event, dx, dy);
   }

   @Override
   public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
      int mouseX = (int)event.x();
      int mouseY = (int)event.y();
      if (event.button() == 0 && this.hovered >= 0) {
         com.goonercraft.client.compat.PortGuiDraw.playClickSound();
         PacketHandler.networkWrapper.sendToServer(new SetGirlSkinPacket(this.girl.getGirlId(), this.pack(this.hovered)));
         return true;
      }

      return super.mouseClicked(event, doubleClick);
   }

   /// Dev checks: row `row` clicked, as the mouse does; its pack.
   public String devPick(int row) {
      row = Math.max(0, Math.min(this.rows() - 1, row));
      PacketHandler.networkWrapper.sendToServer(new SetGirlSkinPacket(this.girl.getGirlId(), this.pack(row)));
      return this.pack(row);
   }

   @Override
   public void onClose() {
      Minecraft.getInstance().gui.setScreen(this.back);
   }

   @Override
   public BaseGirlEntity screenGirl() {
      return this.girl;
   }
}
