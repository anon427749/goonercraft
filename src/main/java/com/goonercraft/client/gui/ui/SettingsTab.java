package com.goonercraft.client.gui.ui;

import com.goonercraft.ClientConfig;
import java.util.List;
import java.util.Locale;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.common.ModConfigSpec;

/// The window's Settings tab: the mod's client settings ([ClientConfig]) as on/off rows, then the menu tint (a colour
/// bar) and the ride HUD spot. In the solid look each row has a second line on what it does; in the modern look
/// ([Glass]) rows are one line and the hovered row's line shows in a box below. Saved at once.
public class SettingsTab extends UiTab {
   private static final int ROW = 18;
   private static final int GLASS_ROW = 18;
   private static final List<Setting> SETTINGS = List.of(
      new Setting("modern_ui", ClientConfig.MODERN_UI),
      new Setting("show_dick", ClientConfig.SHOW_OWN_DICK),
      new Setting("jiggle", ClientConfig.DICK_JIGGLE),
      new Setting("xray", ClientConfig.XRAY),
      new Setting("blips", ClientConfig.VOICE_BLIPS),
      new Setting("bond_level", ClientConfig.SHOW_BOND_LEVEL),
      new Setting("blocky", ClientConfig.BLOCKY_BODY),
      new Setting("mount_head", ClientConfig.HIDE_MOUNT_HEAD),
      new Setting("pregnancy", ClientConfig.PREGNANCY));
   /// After the on/off rows: the menu tint, then the ride HUD's spot (cycles top, top left, top right, above the hotbar).
   private static final String TINT_KEY = "ui_tint";
   private static final String SPOT_KEY = "ride_hud";
   private static final int TINT_ROW = SETTINGS.size();
   private static final int SPOT_ROW = SETTINGS.size() + 1;
   private static final int ROWS = SETTINGS.size() + 2;
   /// The tint bar: hues, then a grey end; the default swatch sits left of it.
   private static final int BAR_W = 84;
   private static final int GREY_W = 10;
   private static final int GREY = 0xFFD0D0D0;

   record Setting(String key, ModConfigSpec.BooleanValue value) {
   }

   /// The glass look's motion ([Glass]): each row's hover fade, each checkbox's fill (0 off .. 1 on), the last frame,
   /// the hint below (which row, how far faded in).
   private final float[] hover = new float[ROWS];
   private float[] knob;
   private long lastFrame;
   private String hint;
   private float hintFade;
   /// Dragging along the tint bar.
   private boolean dragging;

   @Override
   public Component title() {
      return Component.translatable("goonercraft.ui.settings");
   }

   @Override
   public String icon() {
      return "settings";   // a gear
   }

   @Override
   public boolean glassAware() {
      return true;
   }

   private static String key(int r) {
      return r < SETTINGS.size() ? SETTINGS.get(r).key() : r == TINT_ROW ? TINT_KEY : SPOT_KEY;
   }

   private static int rowH() {
      return Glass.enabled ? GLASS_ROW : ROW;
   }

   /// A row's top relative to the tab; in the glass look the two rows after the on/off block sit a bit apart.
   private static int rowY(int r) {
      return r * rowH() + (Glass.enabled && r >= SETTINGS.size() ? 4 : 0);
   }

   private static int hitH() {
      return Glass.enabled ? GLASS_ROW : ROW - 2;
   }

   private int barX() {
      return this.x + this.w - 8 - BAR_W;
   }

   private int barY() {
      return this.y + rowY(TINT_ROW) + 5;
   }

   private static String spotValue() {
      return I18n.get("goonercraft.ui.settings." + SPOT_KEY + "." + ClientConfig.RIDE_HUD_SPOT.get().name().toLowerCase(Locale.ROOT));
   }

   @Override
   public void render(GuiGraphicsExtractor g, int mouseX, int mouseY, float a) {
      if (Glass.enabled) {
         this.renderGlass(g, mouseX, mouseY);
         return;
      }

      for (int r = 0; r < ROWS; r++) {
         int ry = this.y + rowY(r);
         UiDraw.row(g, this.x, ry, this.w, ROW - 2, inside(mouseX, mouseY, this.x, ry, this.w, ROW - 2));
         int room = r < SETTINGS.size() ? this.w - 40 : r == TINT_ROW ? this.w - BAR_W - 30 : this.w - 80;
         UiDraw.text(g, I18n.get("goonercraft.ui.settings." + key(r)), this.x + 6, ry + 1, UiTheme.TEXT);
         UiDraw.text(g, UiDraw.font().plainSubstrByWidth(I18n.get("goonercraft.ui.settings." + key(r) + ".hint"), room), this.x + 6, ry + 9, UiTheme.MUTED);
         if (r < SETTINGS.size()) {
            UiDraw.toggle(g, this.x + this.w - 26, ry + 3, SETTINGS.get(r).value().get());
         } else if (r == TINT_ROW) {
            this.tintBar(g, 1.0F);
         } else {
            String value = spotValue();
            UiDraw.text(g, value, this.x + this.w - 8 - UiDraw.font().width(value), ry + 5, UiTheme.TEXT);
         }
      }
   }

   /// The glass rows (Sodium style): one line each, the on/off ones as one block of flat boxes with a checkbox, the
   /// tint bar and the ride HUD spot apart; the hovered row's hint in a box below. Rows fade in one after another
   /// when the tab is shown, a hovered row darkens, checkboxes fill.
   private void renderGlass(GuiGraphicsExtractor g, int mouseX, int mouseY) {
      long now = Glass.now();
      float dt = this.lastFrame == 0L ? 0.0F : Math.min(0.1F, (now - this.lastFrame) / 1000.0F);
      this.lastFrame = now;
      if (this.knob == null) {
         this.knob = new float[SETTINGS.size()];
         for (int i = 0; i < SETTINGS.size(); i++) {
            this.knob[i] = SETTINGS.get(i).value().get() ? 1.0F : 0.0F;
         }
      }

      float open = this.screen.openFade();
      long shown = this.screen.contentShownAt();
      int rh = GLASS_ROW;
      int hovered = -1;
      for (int r = 0; r < ROWS; r++) {
         float t = Glass.easeOut(Glass.progress(shown + (long)r * Glass.STAGGER, Glass.ROW_MS));
         float alpha = t * open;
         int ry = this.y + rowY(r);
         int rx = this.x + Math.round((1.0F - t) * 4.0F);
         boolean over = inside(mouseX, mouseY, this.x, ry, this.w, rh);
         if (over) {
            hovered = r;
         }

         this.hover[r] = Glass.approach(this.hover[r], over ? 1.0F : 0.0F, dt, 20.0F);
         Glass.box(g, rx, ry, this.w, rh, Glass.fade(Glass.mix(Glass.BOX, Glass.BOX_HOVER, this.hover[r]), alpha));
         Glass.text(g, I18n.get("goonercraft.ui.settings." + key(r)), rx + 6, ry + 5, Glass.TEXT, alpha);
         if (r < SETTINGS.size()) {
            this.knob[r] = Glass.approach(this.knob[r], SETTINGS.get(r).value().get() ? 1.0F : 0.0F, dt, 22.0F);
            Glass.checkbox(g, rx + this.w - 15, ry + 4, this.knob[r], alpha);
         } else if (r == TINT_ROW) {
            this.tintBar(g, alpha);
         } else {
            String value = spotValue().toUpperCase(Locale.ROOT);
            Glass.text(g, value, rx + this.w - 6 - UiDraw.font().width(value), ry + 5, Glass.ACCENT, alpha);
         }
      }

      if (hovered >= 0) {
         this.hint = key(hovered);
      }

      this.hintFade = Glass.approach(this.hintFade, hovered >= 0 ? 1.0F : 0.0F, dt, 16.0F);
      if (this.hint != null && this.hintFade > 0.02F) {
         int hy = this.y + rowY(ROWS) + 4;
         Glass.box(g, this.x, hy, this.w, 18, Glass.fade(Glass.BOX, this.hintFade * open));
         Glass.text(g, UiDraw.font().plainSubstrByWidth(I18n.get("goonercraft.ui.settings." + this.hint + ".hint"), this.w - 12), this.x + 6, hy + 5,
            Glass.MUTED, this.hintFade * open);
      }
   }

   /// The tint picker: a swatch of the default colour, then a bar of hues ending in grey, a mark on the colour picked.
   private void tintBar(GuiGraphicsExtractor g, float alpha) {
      int bx = this.barX();
      int by = this.barY();
      int tint = ClientConfig.UI_TINT.get();
      int frame = Glass.fade(Glass.enabled ? 0xFF000000 : UiTheme.OUTLINE | 0xFF000000, alpha);
      // the default swatch, outlined while no tint is picked
      int sx = bx - 13;
      g.fill(sx - 1, by - 1, sx + 9, by + 9, tint < 0 ? Glass.fade(0xFFFFFFFF, alpha) : frame);
      g.fill(sx, by, sx + 8, by + 8, Glass.fade(Glass.enabled ? UiTheme.MODERN_ACCENT : 0xFFE85D8C, alpha));
      g.fill(bx - 1, by - 1, bx + BAR_W + 1, by + 9, frame);
      int hues = BAR_W - GREY_W;
      for (int i = 0; i < hues; i++) {
         g.fill(bx + i, by, bx + i + 1, by + 8, Glass.fade(0xFF000000 | java.awt.Color.HSBtoRGB(i / (float)hues, 0.65F, 0.95F), alpha));
      }

      g.fill(bx + hues, by, bx + BAR_W, by + 8, Glass.fade(GREY, alpha));
      if (tint >= 0) {
         float[] hsb = java.awt.Color.RGBtoHSB(tint >> 16 & 255, tint >> 8 & 255, tint & 255, null);
         int mx = hsb[1] < 0.1F ? bx + hues + GREY_W / 2 : bx + Math.round(hsb[0] * (hues - 1));
         g.fill(mx - 1, by - 2, mx + 2, by + 10, Glass.fade(0xFF000000, alpha));
         g.fill(mx, by - 1, mx + 1, by + 9, Glass.fade(0xFFFFFFFF, alpha));
      }
   }

   /// The tint at `mouseX` on the bar (RGB).
   private int tintAt(double mouseX) {
      int hues = BAR_W - GREY_W;
      int i = (int)Math.floor(mouseX - this.barX());
      if (i >= hues) {
         return GREY & 0xFFFFFF;
      }

      return java.awt.Color.HSBtoRGB(Math.max(0, i) / (float)hues, 0.65F, 0.95F) & 0xFFFFFF;
   }

   private static void setTint(int rgb) {
      if (ClientConfig.UI_TINT.get() != rgb) {
         ClientConfig.UI_TINT.set(rgb);
         UiTheme.sync();
      }
   }

   @Override
   public boolean mouseClicked(double mouseX, double mouseY, int button) {
      for (int i = 0; i < SETTINGS.size(); i++) {
         if (inside(mouseX, mouseY, this.x, this.y + rowY(i), this.w, hitH())) {
            Setting setting = SETTINGS.get(i);
            YouScreen.flip(setting.value());
            UiSounds.click();
            if (setting.value() == ClientConfig.PREGNANCY) {   // the server decides, it keeps his choice
               com.goonercraft.client.PregnancyPrefClient.send();
            }

            if (setting.value() == ClientConfig.MODERN_UI) {   // the other look lays the window out differently
               UiTheme.sync();
               this.knob = null;
               this.screen.relayout();
            }

            return true;
         }
      }

      int by = this.barY();
      if (inside(mouseX, mouseY, this.barX() - 14, by - 3, 11, 14)) {   // the default swatch
         setTint(-1);
         ClientConfig.UI_TINT.save();
         UiSounds.click();
         return true;
      }

      if (inside(mouseX, mouseY, this.barX(), by - 3, BAR_W, 14)) {
         this.dragging = true;
         setTint(this.tintAt(mouseX));
         UiSounds.click();
         return true;
      }

      if (inside(mouseX, mouseY, this.x, this.y + rowY(SPOT_ROW), this.w, hitH())) {
         ClientConfig.RIDE_HUD_SPOT.set(ClientConfig.RIDE_HUD_SPOT.get().next());
         ClientConfig.RIDE_HUD_SPOT.save();
         UiSounds.click();
         return true;
      }

      return false;
   }

   @Override
   public boolean mouseDragged(double mouseX, double mouseY, int button, double dx, double dy) {
      if (this.dragging) {
         setTint(this.tintAt(mouseX));
         return true;
      }

      return false;
   }

   @Override
   public void mouseReleased(double mouseX, double mouseY, int button) {
      if (this.dragging) {
         this.dragging = false;
         ClientConfig.UI_TINT.save();
      }
   }
}
