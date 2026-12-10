package com.goonercraft.client.gui.ui;

import com.goonercraft.ClientConfig;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.common.NeoForge;

/// The one theme of the mod's UI (roadmap 1 "One UI framework"): every window, row, chip and bar takes its colours
/// from here, so the index, quest log, dialogue and HUDs look like one mod. ARGB.
///
/// Two families:
/// - **Velvet** (windows: index, quests, wardrobe, menus): dark plum panels, rose accent, gold for prices. These follow
///   the player's settings ([#sync]): the menu tint ([ClientConfig#UI_TINT]) turns the whole family to another hue,
///   and the modern look ([ClientConfig#MODERN_UI], [Glass]) swaps it for see through black boxes with no bevels.
/// - **Plate** (scene HUD key buttons): the light grey plates of the original 1.12 HUD (`textures/gui/buttons.png`),
///   kept so the scene HUD stays close to the original.
public final class UiTheme {
   // the solid look's own colours, before any tint
   private static final int L_SHADE = 0x960C060E;
   private static final int L_OUTLINE = 0xFF0A060C;
   private static final int L_PANEL = 0xF61E1522;
   private static final int L_PANEL_HI = 0xFF4A3452;
   private static final int L_PANEL_LO = 0xFF120B14;
   private static final int L_WELL = 0xEB140D17;
   private static final int L_ROW = 0xFF2C1F32;
   private static final int L_ROW_HOVER = 0xFF5C2C46;
   private static final int L_PRIMARY = 0xFF78284C;
   private static final int L_ACCENT = 0xFFE85D8C;
   private static final int L_ACCENT_HI = 0xFFFF8CB2;
   private static final int L_TEXT = 0xFFF3E9F0;
   private static final int L_MUTED = 0xFFA8929F;
   private static final int L_DISABLED = 0xFF6B5A64;
   /// The modern look's accent before any tint.
   public static final int MODERN_ACCENT = 0xFFFF7FAA;

   // live, set by sync()
   public static int SHADE = L_SHADE;        // full-screen dim behind windows
   public static int OUTLINE = L_OUTLINE;
   public static int PANEL = L_PANEL;
   public static int PANEL_HI = L_PANEL_HI;  // bevel light (top / left)
   public static int PANEL_LO = L_PANEL_LO;  // bevel dark (bottom / right)
   public static int WELL = L_WELL;          // inset areas: lists, portraits, bars
   public static int ROW = L_ROW;
   public static int ROW_HOVER = L_ROW_HOVER;
   public static int PRIMARY = L_PRIMARY;
   public static int ACCENT = L_ACCENT;
   public static int ACCENT_HI = L_ACCENT_HI;
   public static int TEXT = L_TEXT;
   public static int MUTED = L_MUTED;
   public static int DISABLED = L_DISABLED;

   public static final int DANGER = 0xFF6E1E20;
   public static final int GOLD = 0xFFF2C14E;
   public static final int GOOD = 0xFF7BD389;
   public static final int BAD = 0xFFE2554F;

   /// Index chapters: 1 overworld (green), 2 Nether (red), 3 End (end stone yellow); bosses are drawn in a rainbow.
   public static final int CHAPTER_1 = 0xFF6FD45A;
   public static final int CHAPTER_2 = 0xFFE0473C;
   public static final int CHAPTER_3 = 0xFFE8E59A;

   public static final int PLATE = 0xFFC6C6C6;
   public static final int PLATE_HI = 0xFFFFFFFF;
   public static final int PLATE_LO = 0xFF555555;
   public static final int PLATE_PRESSED = 0xFF373737;
   public static final int PLATE_TEXT = 0xFF202020;

   /// Layout grid: gaps between parts of a window, padding inside a frame, row height of lists.
   public static final int GAP = 4;
   public static final int PAD = 6;
   public static final int ROW_HEIGHT = 14;

   /// What the colours were last made for (modern, tint); `null` before the first [#sync].
   private static Boolean madeModern;
   private static int madeTint;

   static {
      NeoForge.EVENT_BUS.addListener((ClientTickEvent.Post event) -> sync());
      sync();
   }

   private UiTheme() {
   }

   public static int chapterColor(int chapter) {
      return switch (chapter) {
         case 2 -> CHAPTER_2;
         case 3 -> CHAPTER_3;
         default -> CHAPTER_1;
      };
   }

   /// Remakes the Velvet colours when the modern look or the tint setting changed (every client tick, and right after
   /// the Settings tab changes one).
   public static void sync() {
      boolean modern = ClientConfig.SPEC.isLoaded() && ClientConfig.MODERN_UI.get();
      int tint = ClientConfig.SPEC.isLoaded() ? ClientConfig.UI_TINT.get() : -1;
      if (madeModern != null && madeModern == modern && madeTint == tint) {
         return;
      }

      madeModern = modern;
      madeTint = tint;
      Glass.enabled = modern;
      if (modern) {
         ACCENT = tinted(MODERN_ACCENT, MODERN_ACCENT, tint);
         ACCENT_HI = Glass.mix(ACCENT, 0xFFFFFFFF, 0.35F);
         SHADE = Glass.DIM;
         OUTLINE = 0;
         PANEL = Glass.BOX;
         PANEL_HI = 0;
         PANEL_LO = 0;
         WELL = 0x50000000;
         ROW = 0x40000000;
         ROW_HOVER = 0x90000000;
         PRIMARY = 0xC0000000 | Glass.mix(0xFF000000, ACCENT, 0.45F) & 0xFFFFFF;
         TEXT = Glass.TEXT;
         MUTED = Glass.MUTED;
         DISABLED = 0xFF6A6A6A;
         Glass.ACCENT = ACCENT;
      } else {
         SHADE = tinted(L_SHADE, L_ACCENT, tint);
         OUTLINE = tinted(L_OUTLINE, L_ACCENT, tint);
         PANEL = tinted(L_PANEL, L_ACCENT, tint);
         PANEL_HI = tinted(L_PANEL_HI, L_ACCENT, tint);
         PANEL_LO = tinted(L_PANEL_LO, L_ACCENT, tint);
         WELL = tinted(L_WELL, L_ACCENT, tint);
         ROW = tinted(L_ROW, L_ACCENT, tint);
         ROW_HOVER = tinted(L_ROW_HOVER, L_ACCENT, tint);
         PRIMARY = tinted(L_PRIMARY, L_ACCENT, tint);
         ACCENT = tinted(L_ACCENT, L_ACCENT, tint);
         ACCENT_HI = tinted(L_ACCENT_HI, L_ACCENT, tint);
         TEXT = tinted(L_TEXT, L_ACCENT, tint);
         MUTED = tinted(L_MUTED, L_ACCENT, tint);
         DISABLED = tinted(L_DISABLED, L_ACCENT, tint);
         Glass.ACCENT = tinted(MODERN_ACCENT, MODERN_ACCENT, tint);
      }
   }

   /// `color` turned to the hue of `tint` (RGB, -1: unchanged), its saturation scaled by how
   /// saturated the tint is against `base` (a grey tint gives grey). Brightness and alpha stay.
   public static int tinted(int color, int base, int tint) {
      if (tint < 0) {
         return color;
      }

      float[] b = hsb(base);
      float[] t = hsb(tint);
      float[] c = hsb(color);
      float hue = t[0];   // every colour takes the tint's hue (the solid look's plum and rose differ a little)
      float sat = Math.min(1.0F, c[1] * (b[1] > 0.0F ? t[1] / b[1] : 0.0F));
      int rgb = java.awt.Color.HSBtoRGB(hue - (float)Math.floor(hue), sat, c[2]) & 0xFFFFFF;
      return color & 0xFF000000 | rgb;
   }

   private static float[] hsb(int rgb) {
      return java.awt.Color.RGBtoHSB(rgb >> 16 & 255, rgb >> 8 & 255, rgb & 255, null);
   }
}
