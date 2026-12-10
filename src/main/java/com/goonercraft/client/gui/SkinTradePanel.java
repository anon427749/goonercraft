package com.goonercraft.client.gui;

import com.goonercraft.client.compat.PortGuiDraw;
import com.goonercraft.client.gui.ui.Glass;
import com.goonercraft.client.gui.ui.UiDraw;
import com.goonercraft.client.gui.ui.UiTheme;
import com.goonercraft.client.reskin.GirlSkinCache;
import com.goonercraft.client.reskin.ReskinManager;
import com.goonercraft.entity.VillagerWomanEntity;
import com.goonercraft.networking.BuySkinPacket;
import com.goonercraft.networking.PacketHandler;
import com.goonercraft.reskin.ReskinEntry;
import com.goonercraft.reskin.SkinShop;
import java.util.List;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/// A villager woman's skin shop, on the left of her menu ([GirlInventoryScreen]): one compact list of her offers
/// ([SkinShop#stock] - packs from the player's own reskin folder). Each row is the skin's picture, its name in its
/// rarity's colour, a line with the rarity and the girls it fits, and its price on the right (the full price struck
/// through while her after-service discount runs). Under the list: Buy (the picked skin; inactive when he can't pay)
/// and Preview, which shows the skin on the girl it fits ([GirlSkinCache#preview]) big over the screen. Drawn in the
/// modern look ([Glass]) or the legacy grey one. Buying sends [BuySkinPacket]; the server takes the emeralds.
/// Also draws her married badge ([#marriedBadge]).
public class SkinTradePanel {
   /// [#FIRST_ID] + row buys that row ([#onButton], also the test harness), [#PREVIEW_ID] opens the preview.
   public static final int FIRST_ID = 100;
   static final int PREVIEW_ID = FIRST_ID + 90;
   static final int WIDTH = 184;
   static final int HEAD = 17;
   static final int ROW = 22;
   static final int FOOT = 22;
   static final int PREVIEW_W = 56;
   private static final Identifier BUTTON = Identifier.withDefaultNamespace("widget/button");
   private static final Identifier BUTTON_HOVER = Identifier.withDefaultNamespace("widget/button_highlighted");
   private static final Identifier BUTTON_OFF = Identifier.withDefaultNamespace("widget/button_disabled");
   private static final ItemStack EMERALD = new ItemStack(Items.EMERALD);

   final VillagerWomanEntity woman;
   final Player player;
   final List<ReskinEntry> stock;
   /// The offer picked (clicked) in the list.
   int picked;
   /// The big preview over the screen is open.
   boolean big;
   /// Where the panel was drawn last (for clicks).
   int px, py;

   public SkinTradePanel(VillagerWomanEntity woman, Player player) {
      this.woman = woman;
      this.player = player;
      long period = SkinShop.period(woman.level().getGameTime());
      this.stock = SkinShop.stock(ReskinManager.INSTANCE.scan(), woman.getUUID(), period);
   }

   int price(ReskinEntry pack) {
      return SkinShop.price(SkinShop.tier(pack), this.woman.skinDiscount());
   }

   boolean affordable(int price) {
      return this.player.getAbilities().instabuild || this.player.getInventory().countItem(Items.EMERALD) >= price;
   }

   int height() {
      return HEAD + Math.max(1, this.stock.size()) * ROW + (this.stock.isEmpty() ? 4 : FOOT + 2);
   }

   private int listY() {
      return this.py + HEAD;
   }

   private int footY() {
      return this.listY() + this.stock.size() * ROW + 3;
   }

   private int buyW() {
      return WIDTH - 12 - PREVIEW_W - 3;
   }

   // ------------------------------------------------------------ drawing

   /// Draws the panel with its left edge at `x` (it slides in with the menu).
   public void draw(GuiGraphicsExtractor g, int x, int y, int mouseX, int mouseY) {
      this.px = x;
      this.py = y;
      boolean glass = Glass.enabled;
      int h = this.height();
      if (glass) {
         Glass.box(g, x, y, WIDTH, h, Glass.BOX);
      } else {
         UiDraw.plate(g, x, y, WIDTH, h);
      }

      text(g, I18n.get("goonercraft.villager_woman.skins"), x + 6, y + 6, glass ? Glass.TEXT : UiTheme.PLATE_TEXT);
      long left = SkinShop.RESTOCK_TICKS - Math.floorMod(this.woman.level().getGameTime(), SkinShop.RESTOCK_TICKS);
      String restock = I18n.get("goonercraft.villager_woman.restock_short", (left + 23999) / 24000);
      text(g, restock, x + WIDTH - 6 - UiDraw.font().width(restock), y + 6, muted());
      if (this.stock.isEmpty()) {
         List<net.minecraft.util.FormattedCharSequence> lines = UiDraw.font().split(
            net.minecraft.network.chat.Component.translatable("goonercraft.villager_woman.no_skins"), WIDTH - 12);
         for (int i = 0; i < Math.min(2, lines.size()); i++) {
            g.text(UiDraw.font(), lines.get(i), x + 6, this.listY() + 2 + i * 10, muted(), !glass);
         }

         return;
      }

      this.picked = Math.min(this.picked, this.stock.size() - 1);
      for (int i = 0; i < this.stock.size(); i++) {
         this.row(g, i, x + 4, this.listY() + i * ROW, mouseX, mouseY);
      }

      int fy = this.footY();
      int price = this.price(this.stock.get(this.picked));
      boolean canPay = this.affordable(price);
      int bw = this.buyW();
      boolean overBuy = inside(mouseX, mouseY, x + 6, fy, bw, 16);
      this.button(g, x + 6, fy, bw, overBuy, canPay);
      String buy = I18n.get("goonercraft.villager_woman.trade");
      int chipW = UiDraw.chipWidth(EMERALD, String.valueOf(price));
      int labelX = x + 6 + (bw - UiDraw.font().width(buy) - 4 - chipW) / 2;
      text(g, buy, labelX, fy + 4, canPay ? (glass ? Glass.ACCENT : 0xFFFFFFFF) : muted());
      UiDraw.chip(g, labelX + UiDraw.font().width(buy) + 4, fy + 2, EMERALD, String.valueOf(price), canPay ? UiTheme.GOLD : UiTheme.BAD);
      int vx = x + WIDTH - 6 - PREVIEW_W;
      this.button(g, vx, fy, PREVIEW_W, inside(mouseX, mouseY, vx, fy, PREVIEW_W, 16), true);
      String preview = I18n.get("goonercraft.villager_woman.preview");
      text(g, preview, vx + (PREVIEW_W - UiDraw.font().width(preview)) / 2, fy + 4, glass ? Glass.TEXT : 0xFFFFFFFF);
   }

   /// One offer: picture, name, rarity and girls, price.
   private void row(GuiGraphicsExtractor g, int i, int rx, int ry, int mouseX, int mouseY) {
      ReskinEntry pack = this.stock.get(i);
      int w = WIDTH - 8;
      int tier = SkinShop.tier(pack);
      boolean on = i == this.picked;
      boolean over = inside(mouseX, mouseY, rx, ry, w, ROW - 1);
      if (Glass.enabled) {
         if (on || over) {
            Glass.box(g, rx, ry, w, ROW - 1, on ? 0x40FFFFFF : 0x20FFFFFF);
         }

         if (on) {
            g.fill(rx, ry, rx + 2, ry + ROW - 1, Glass.ACCENT);
         }
      } else {
         UiDraw.plateRow(g, rx, ry, w, ROW - 1, on || over);
      }

      icon(g, pack, rx + 4, ry + 2, 17);
      int price = this.price(pack);
      String cost = String.valueOf(price);
      int chipW = UiDraw.chipWidth(EMERALD, cost);
      int chipX = rx + w - 3 - chipW;
      UiDraw.chip(g, chipX, ry + 5, EMERALD, cost, this.affordable(price) ? UiTheme.GOLD : UiTheme.BAD);
      int textRight = chipX - 4;
      if (this.woman.skinDiscount()) {   // the full price, struck through, left of the chip
         String old = String.valueOf(SkinShop.price(tier, false));
         int ow = UiDraw.font().width(old);
         int ox = chipX - 3 - ow;
         text(g, old, ox, ry + 7, muted());
         g.fill(ox - 1, ry + 10, ox + ow, ry + 11, 0xFFE04848);
         textRight = ox - 4;
      }

      int tx = rx + 25;
      int room = textRight - tx;
      text(g, UiDraw.font().plainSubstrByWidth(SkinShop.displayName(pack), room), tx, ry + 2, tierColor(tier));
      String sub = I18n.get("goonercraft.skin.tier." + SkinShop.TIERS[tier]) + ", " + girls(pack);
      text(g, UiDraw.font().plainSubstrByWidth(sub, room), tx, ry + 11, muted());
   }

   /// The girls a skin fits by their names ("Jenny, Ellie"), not their ids.
   private static String girls(ReskinEntry pack) {
      if (pack.girls.isEmpty()) {
         return "?";
      }
      StringBuilder out = new StringBuilder();
      for (String id : pack.girls) {
         String key = "entity.goonercraft." + id;
         out.append(out.isEmpty() ? "" : ", ").append(net.minecraft.locale.Language.getInstance().has(key) ? I18n.get(key) : id);
      }
      return out.toString();
   }

   /// A button face: flat see through in the modern look, the vanilla button in the legacy one.
   private void button(GuiGraphicsExtractor g, int x, int y, int w, boolean hovered, boolean active) {
      if (Glass.enabled) {
         Glass.box(g, x, y, w, 16, !active ? 0x50000000 : hovered ? 0x50FFFFFF : 0x28FFFFFF);
         if (hovered && active) {
            g.fill(x, y + 15, x + w, y + 16, Glass.ACCENT);
         }
      } else {
         g.blitSprite(RenderPipelines.GUI_TEXTURED, !active ? BUTTON_OFF : hovered ? BUTTON_HOVER : BUTTON, x, y, w, 16);
      }
   }

   /// The skin's own picture (its pack.png), `size` square; a dress on a hanger when the pack has none.
   private static void icon(GuiGraphicsExtractor g, ReskinEntry pack, int x, int y, int size) {
      Identifier thumb = GirlSkinCache.thumbnail(SkinShop.packId(pack));
      if (thumb != null) {
         PortGuiDraw.blitSized(g, thumb, x, y, 0, 0, size, size, size, size);
      } else {
         UiDraw.skinIcon(g, x + (size - 16) / 2, y + (size - 16) / 2);
      }
   }

   private static void text(GuiGraphicsExtractor g, String text, int x, int y, int color) {
      g.text(UiDraw.font(), text, x, y, color, Glass.enabled);
   }

   private static int muted() {
      return Glass.enabled ? Glass.MUTED : 0xFF555555;
   }

   /// The rarity's colour: dark on the grey plate, light on the modern dark boxes.
   static int tierColor(int tier) {
      if (Glass.enabled) {
         return switch (tier) {
            case 1 -> 0xFF7CE08A;
            case 2 -> 0xFF7FB0FF;
            case 3 -> 0xFFE58CF0;
            default -> Glass.TEXT;
         };
      }

      return switch (tier) {
         case 1 -> 0xFF1F7A2C;
         case 2 -> 0xFF2350B0;
         case 3 -> 0xFF9A1F86;
         default -> UiTheme.PLATE_TEXT;
      };
   }

   private static boolean inside(double mx, double my, int x, int y, int w, int h) {
      return mx >= x && mx < x + w && my >= y && my < y + h;
   }

   /// The skin turning on the girl it fits (its picture if the model can't be drawn).
   void model(GuiGraphicsExtractor g, ReskinEntry pack, int x, int y, int w, int h, float zoom) {
      String type = pack.girls.isEmpty() ? "" : pack.girls.iterator().next();
      float spin = 20.0F + (float)Math.sin(net.minecraft.util.Util.getMillis() / 1400.0) * 25.0F;
      String id = SkinShop.packId(pack);
      if (!GirlSkinCache.loads(id)) {
         GirlSkinCache.drawThumbnail(g, id, x, y, w, h);
      } else if (Glass.enabled) {
         Glass.box(g, x, y, w, h, 0x50000000);
         UiDraw.entity(g, x, y, w, h, GirlSkinCache.preview(type, id), spin, zoom);
      } else {
         UiDraw.plateEntityBox(g, x, y, w, h, GirlSkinCache.preview(type, id), spin, zoom);
      }
   }

   /// The big preview, over everything (after the screen's widgets): the picked skin large in the middle of the screen.
   public void drawOverlay(GuiGraphicsExtractor g, int screenWidth, int screenHeight) {
      if (!this.big || this.stock.isEmpty()) {
         return;
      }

      g.fill(0, 0, screenWidth, screenHeight, 0xA0000000);
      int h = Math.min(screenHeight - 40, 260), w = h * 2 / 3;
      int x = (screenWidth - w) / 2, y = (screenHeight - h) / 2;
      ReskinEntry pack = this.stock.get(Math.min(this.picked, this.stock.size() - 1));
      if (Glass.enabled) {
         Glass.box(g, x - 6, y - 18, w + 12, h + 34, Glass.BOX);
      } else {
         UiDraw.plate(g, x - 6, y - 18, w + 12, h + 34);
      }

      text(g, SkinShop.displayName(pack), x, y - 12, tierColor(SkinShop.tier(pack)));
      this.model(g, pack, x, y, w, h, 0.8F);   // a little room round her head
      text(g, I18n.get("goonercraft.villager_woman.preview_close"), x, y + h + 4, muted());
   }

   // ------------------------------------------------------------ input

   /// A click on the panel: closes the big preview, picks a row, or presses Buy / Preview. True if it used the click.
   public boolean mouseClicked(int mouseX, int mouseY) {
      if (this.big) {
         this.big = false;
         PortGuiDraw.playClickSound();
         return true;
      }

      if (this.stock.isEmpty()) {
         return false;
      }

      int ly = this.listY();
      if (inside(mouseX, mouseY, this.px + 4, ly, WIDTH - 8, this.stock.size() * ROW)) {
         this.picked = (mouseY - ly) / ROW;
         PortGuiDraw.playClickSound();
         return true;
      }

      int fy = this.footY();
      if (inside(mouseX, mouseY, this.px + 6, fy, this.buyW(), 16)) {
         return this.affordable(this.price(this.stock.get(this.picked))) && this.onButton(FIRST_ID + this.picked);
      }

      if (inside(mouseX, mouseY, this.px + WIDTH - 6 - PREVIEW_W, fy, PREVIEW_W, 16)) {
         return this.onButton(PREVIEW_ID);
      }

      return false;
   }

   /// Buy (`FIRST_ID + row`): ask the server for that skin; [#PREVIEW_ID]: the big preview. True if the id was the panel's.
   public boolean onButton(int id) {
      if (id == PREVIEW_ID) {
         this.big = true;
         PortGuiDraw.playClickSound();
         return true;
      }

      int row = id - FIRST_ID;
      if (row < 0 || row >= this.stock.size()) {
         return false;
      }

      ReskinEntry pack = this.stock.get(row);
      PacketHandler.networkWrapper.sendToServer(new BuySkinPacket(this.woman.getGirlId(), SkinShop.packId(pack), pack.girlSummary(), SkinShop.tier(pack)));
      PortGuiDraw.playClickSound();
      return true;
   }

   // ------------------------------------------------------------ her badge
   /// A married woman's badge: a small gold ring (our own pixel sprite) and "Married - everything costs x2", right-aligned
   /// to `right`, its top at `y`.
   public static void marriedBadge(GuiGraphicsExtractor g, String text, int right, int y) {
      marriedBadge(g, text, right, y, true);
   }

   /// Her status badge: with the ring (gold) when married, plain when she is single.
   public static void marriedBadge(GuiGraphicsExtractor g, String text, int right, int y, boolean married) {
      int textWidth = UiDraw.font().width(text);
      int width = (married ? 9 + 4 : 4) + textWidth + 8;
      int x = right - width;
      UiDraw.frame(g, x, y - 3, width, 15);
      if (married) {
         ring(g, x + 4, y);
      }

      UiDraw.text(g, text, x + (married ? 4 + 9 + 4 : 8), y + 1, married ? UiTheme.GOLD : UiTheme.TEXT);
   }

   /// A 9x9 gold ring with a pink gem on top.
   static void ring(GuiGraphicsExtractor g, int x, int y) {
      String[] rows = {
         "...pp....",
         "..pPPp...",
         "..gppg...",
         ".g....g..",
         "g......g.",
         "g......G.",
         "g......G.",
         ".G....G..",
         "..GGGG...",
      };
      for (int row = 0; row < rows.length; row++) {
         for (int col = 0; col < rows[row].length(); col++) {
            int color = switch (rows[row].charAt(col)) {
               case 'g' -> UiTheme.GOLD;
               case 'G' -> 0xFFAA7420;
               case 'p' -> UiTheme.ACCENT;
               case 'P' -> UiTheme.ACCENT_HI;
               default -> 0;
            };
            if (color != 0) {
               g.fill(x + col, y + row, x + col + 1, y + row + 1, color);
            }
         }
      }
   }
}
