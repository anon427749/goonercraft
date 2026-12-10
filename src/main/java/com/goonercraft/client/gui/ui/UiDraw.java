package com.goonercraft.client.gui.ui;

import com.goonercraft.client.compat.PortGuiEntity;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.util.Util;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;

/// Drawing helpers of the UI framework: the parts every screen and HUD is built from ([UiTheme] colours). All
/// coordinates are GUI pixels; sizes are outer sizes (frame included).
public final class UiDraw {
   /// Magic partial-tick value that marks a GUI preview render (was GirlCameraHelper.CAMERA_SCALE).
   static final float PREVIEW_PARTIAL_TICK = 1.2345679F;

   private UiDraw() {
   }

   public static Font font() {
      return Minecraft.getInstance().font;
   }

   /// The one window frame: 1px outline, 1px bevel, flat fill.
   public static void frame(GuiGraphicsExtractor g, int x, int y, int w, int h) {
      frame(g, x, y, w, h, UiTheme.PANEL);
   }

   public static void frame(GuiGraphicsExtractor g, int x, int y, int w, int h, int fill) {
      g.fill(x, y, x + w, y + h, UiTheme.OUTLINE);
      g.fill(x + 1, y + 1, x + w - 1, y + h - 1, UiTheme.PANEL_HI);
      g.fill(x + 2, y + 2, x + w - 1, y + h - 1, UiTheme.PANEL_LO);
      g.fill(x + 2, y + 2, x + w - 2, y + h - 2, fill);
   }

   /// Inset area (portrait, lists, bars): dark top-left edge, light bottom-right.
   public static void well(GuiGraphicsExtractor g, int x, int y, int w, int h) {
      g.fill(x, y, x + w, y + h, UiTheme.PANEL_HI);
      g.fill(x, y, x + w - 1, y + h - 1, UiTheme.PANEL_LO);
      g.fill(x + 1, y + 1, x + w - 1, y + h - 1, UiTheme.WELL);
   }

   /// A list row; hovered / selected rows get the rose marker on the left.
   public static void row(GuiGraphicsExtractor g, int x, int y, int w, int h, boolean highlighted) {
      g.fill(x, y, x + w, y + h, highlighted ? UiTheme.ROW_HOVER : UiTheme.ROW);
      g.fill(x, y, x + 2, y + h, highlighted ? UiTheme.ACCENT : UiTheme.PANEL_HI);
   }

   /// A button face (see [UiButton]).
   public static void button(GuiGraphicsExtractor g, int x, int y, int w, int h, int base, boolean hovered, boolean active) {
      g.fill(x, y, x + w, y + h, UiTheme.OUTLINE);
      g.fill(x + 1, y + 1, x + w - 1, y + h - 1, !active ? UiTheme.ROW : hovered ? UiTheme.ROW_HOVER : base);
      g.fill(x + 1, y + 1, x + w - 1, y + 2, hovered && active ? UiTheme.ACCENT : UiTheme.PANEL_HI);
   }

   public static void text(GuiGraphicsExtractor g, String text, int x, int y, int color) {
      g.text(font(), text, x, y, color, true);
   }

   public static void centeredText(GuiGraphicsExtractor g, String text, int centerX, int y, int color) {
      g.text(font(), text, centerX - font().width(text) / 2, y, color, true);
   }

   /// The skin picture (a dress on a hanger, 16 x 16): the skins' icon in the menus.
   public static void skinIcon(GuiGraphicsExtractor g, int x, int y) {
      com.goonercraft.client.compat.PortGuiDraw.blitSized(g, net.minecraft.resources.Identifier.fromNamespaceAndPath("goonercraft", "textures/gui/skin.png"),
         x, y, 0, 0, 16, 16, 16, 16);
   }

   /// Text in a running rainbow (bosses in the index).
   public static void rainbowText(GuiGraphicsExtractor g, String text, int x, int y) {
      long now = Util.getMillis();
      for (int i = 0; i < text.length(); i++) {
         String c = String.valueOf(text.charAt(i));
         float hue = ((now / 12L + i * 40L) % 1000L) / 1000.0F;
         g.text(font(), c, x, y, 0xFF000000 | java.awt.Color.HSBtoRGB(hue, 0.65F, 1.0F), true);
         x += font().width(c);
      }
   }

   /// Price / state chip: an optional item icon (drawn at half size) and a text on a dark pill. Returns its width.
   public static int chip(GuiGraphicsExtractor g, int x, int y, ItemStack icon, String text, int color) {
      int w = chipWidth(icon, text);
      g.fill(x, y, x + w, y + 12, UiTheme.OUTLINE);
      g.fill(x + 1, y + 1, x + w - 1, y + 11, UiTheme.WELL);
      int tx = x + 3;
      if (icon != null && !icon.isEmpty()) {
         g.pose().pushMatrix();
         g.pose().translate(x + 2, y + 1);
         g.pose().scale(0.625F, 0.625F);
         g.item(icon, 0, 0);
         g.pose().popMatrix();
         tx += 11;
      }

      g.text(font(), text, tx, y + 2, color, true);
      return w;
   }

   public static int chipWidth(ItemStack icon, String text) {
      return font().width(text) + (icon != null && !icon.isEmpty() ? 11 : 0) + 6;
   }

   /// Progress bar in a well; `frac` 0..1.
   public static void bar(GuiGraphicsExtractor g, int x, int y, int w, int h, float frac, int color) {
      well(g, x, y, w, h);
      int fw = Math.round((w - 2) * Math.max(0.0F, Math.min(1.0F, frac)));
      if (fw > 0) {
         g.fill(x + 1, y + 1, x + 1 + fw, y + h - 1, color);
         g.fill(x + 1, y + 1, x + 1 + fw, y + 2, 0x50FFFFFF);
      }
   }

   /// On/off switch (20 x 10; a checkbox at its right end in the modern look).
   public static void toggle(GuiGraphicsExtractor g, int x, int y, boolean on) {
      if (Glass.enabled) {
         Glass.checkbox(g, x + 11, y, on ? 1.0F : 0.0F, 1.0F);
         return;
      }

      g.fill(x, y, x + 20, y + 10, UiTheme.OUTLINE);
      g.fill(x + 1, y + 1, x + 19, y + 9, on ? UiTheme.ACCENT : UiTheme.WELL);
      int knob = on ? x + 11 : x + 1;
      g.fill(knob, y + 1, knob + 8, y + 9, UiTheme.TEXT);
   }

   /// A key button of the scene HUD in the original 1.12 style (light grey plate like the SHIFT / JUMP buttons of
   /// `buttons.png`; dark while `pressed`): `[key] label`. Returns its width.
   public static int plate(GuiGraphicsExtractor g, int x, int y, String key, String label, boolean pressed) {
      String text = label.isEmpty() ? key : key + "  " + label;
      int w = font().width(text) + 10;
      int h = 14;
      g.fill(x, y, x + w, y + h, 0xFF000000);
      g.fill(x + 1, y + 1, x + w - 1, y + h - 1, pressed ? UiTheme.PLATE_PRESSED : UiTheme.PLATE_HI);
      g.fill(x + 2, y + 2, x + w - 1, y + h - 1, pressed ? 0xFF202020 : UiTheme.PLATE_LO);
      g.fill(x + 2, y + 2, x + w - 2, y + h - 2, pressed ? UiTheme.PLATE_PRESSED : UiTheme.PLATE);
      int keyColor = pressed ? 0xFFC6C6C6 : UiTheme.PLATE_TEXT;
      g.text(font(), key, x + 5, y + 3, keyColor, false);
      if (!label.isEmpty()) {
         g.text(font(), label, x + 5 + font().width(key + "  "), y + 3, pressed ? 0xFFA0A0A0 : 0xFF404040, false);
      }

      return w;
   }

   /// A live entity inside a well (`x`, `y`, `w`, `h`): feet near the bottom, sized to fill the height. `spin` in
   /// degrees around her vertical axis (about 20 = facing the viewer); `zoom` 1 = whole body.
   public static void entityBox(GuiGraphicsExtractor g, int x, int y, int w, int h, LivingEntity entity, float spin, float zoom) {
      well(g, x, y, w, h);
      g.fillGradient(x + 1, y + 1, x + w - 1, y + h - 1, 0x30000000 | UiTheme.ACCENT & 0xFFFFFF, 0x10000000);
      entity(g, x, y, w, h, entity, spin, zoom);
   }

   /// [#entityBox] in the grey look of the girls' menus ([#plateWell]).
   public static void plateEntityBox(GuiGraphicsExtractor g, int x, int y, int w, int h, LivingEntity entity, float spin, float zoom) {
      plateWell(g, x, y, w, h);
      entity(g, x, y, w, h, entity, spin, zoom);
   }

   /// The grey window of the girls' menus (a vanilla container): light grey, white top-left and dark bottom-right bevel.
   public static void plate(GuiGraphicsExtractor g, int x, int y, int w, int h) {
      g.fill(x + 1, y, x + w - 1, y + h, 0xFF000000);
      g.fill(x, y + 1, x + w, y + h - 1, 0xFF000000);
      g.fill(x + 1, y + 1, x + w - 1, y + h - 1, UiTheme.PLATE_HI);
      g.fill(x + 3, y + 3, x + w - 1, y + h - 1, UiTheme.PLATE_LO);
      g.fill(x + 3, y + 3, x + w - 3, y + h - 3, UiTheme.PLATE);
   }

   /// An inset in a [#plate] (like an inventory slot): dark top-left edge, white bottom-right, mid grey inside.
   public static void plateWell(GuiGraphicsExtractor g, int x, int y, int w, int h) {
      g.fill(x, y, x + w, y + h, UiTheme.PLATE_HI);
      g.fill(x, y, x + w - 1, y + h - 1, UiTheme.PLATE_PRESSED);
      g.fill(x + 1, y + 1, x + w - 1, y + h - 1, 0xFF8B8B8B);
   }

   /// A list row in a [#plate]; the hovered / shown one is lighter with a dark marker on the left.
   public static void plateRow(GuiGraphicsExtractor g, int x, int y, int w, int h, boolean highlighted) {
      g.fill(x, y, x + w, y + h, highlighted ? 0xFFDCDCDC : 0xFFB0B0B0);
      g.fill(x, y + h - 1, x + w, y + h, UiTheme.PLATE_LO);
      g.fill(x, y, x + 2, y + h, highlighted ? UiTheme.PLATE_TEXT : UiTheme.PLATE_LO);
   }

   /// Dark text without shadow, like a vanilla container's title.
   public static void plateText(GuiGraphicsExtractor g, String text, int x, int y, int color) {
      g.text(font(), text, x, y, color, false);
   }

   /// `entity` fitted inside `x`, `y`, `w`, `h` (no well drawn), clipped to it; "?" for none.
   public static void entity(GuiGraphicsExtractor g, int x, int y, int w, int h, LivingEntity entity, float spin, float zoom) {
      if (entity == null) {
         centeredText(g, "?", x + w / 2, y + h / 2 - 4, UiTheme.DISABLED);
         return;
      }

      // fit her whole model (hair, horns, wings, tails: measured as she renders, PreviewFit) inside the box with a
      // margin, also turned any way (her reach from the vertical axis); before her first render, a guess from her hitbox
      PreviewFit.Box box = PreviewFit.of(entity);
      // a stray part far off (some skin packs carry one, e.g. 11 blocks under her feet) would shrink her to a dot:
      // no body reaches further than this from her hitbox
      float bb = Math.max(0.5F, entity.getBbHeight());
      float bottom = box != null ? Math.max(box.minY(), -0.12F * bb) : 0.0F;
      float height = box != null ? Math.min(box.maxY(), 2.0F * bb) - bottom : bb * 1.2F;
      float reach = box != null ? Math.min(box.radius(), 1.2F * bb) : Math.max(0.3F, entity.getBbWidth());
      int margin = 6;
      float fit = Math.min((h - 2 * margin) / Math.max(0.5F, height), (w - 2 * margin) / Math.max(0.25F, 2.0F * reach));
      float scale = fit * zoom;
      // zoomed in, her upper body stays in view
      int feet = y + h - margin + Math.round(bottom * scale) + Math.round((zoom - 1.0F) * (h - 2 * margin) * 0.55F);
      g.enableScissor(x + 1, y + 1, x + w - 1, y + h - 1);
      PortGuiEntity.draw(g, x + w / 2, feet, scale, entity, PREVIEW_PARTIAL_TICK, spin, 0.0F);
      g.disableScissor();
   }
}
