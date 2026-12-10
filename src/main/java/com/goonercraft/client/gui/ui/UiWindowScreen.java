package com.goonercraft.client.gui.ui;

import com.goonercraft.Main;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Renderable;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.narration.NarratableEntry;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

/// The mod's window: a centred [UiDraw#frame] with tabs on top ([UiTab]s: index, quests, map, wardrobe, settings, controls), the world dimmed
/// behind it. Doesn't pause the game. The tab shown last is remembered while the game runs.
///
/// Layout: the window is at most [#MAX_WIDTH] x [#MAX_HEIGHT] GUI pixels and keeps an 8px margin to the screen edges;
/// tabs (an icon and the title, see [#tabRects]) sit above its top edge; the content area is the inside minus [UiTheme#PAD].
public class UiWindowScreen extends Screen {
   public static final int MAX_WIDTH = 360;
   public static final int MAX_HEIGHT = 212;
   private static final int TAB_HEIGHT = 16;
   private static final int TAB_PAD = 4;
   private static final int TAB_ICON = 12;
   private static final int TAB_ICON_GAP = 2;
   private static int lastTab;

   private final List<UiTab> tabs;
   private int current;
   private int wx;
   private int wy;
   private int ww;
   private int wh;
   /// The glass look ([Glass]): tabs as a column of boxes on the left (Sodium style), the content right of them.
   private static final int SIDE_W = 88;
   private static final int SIDE_ITEM = 18;
   private static final int SIDE_GAP = 3;
   /// Its motion: when the window opened and the current tab was shown, the selection outline's gliding y, each
   /// tab's hover fade, the last frame's time.
   private final long openedAt = Glass.now();
   private long contentAt = this.openedAt;
   private float selY = -1.0F;
   private float[] tabHover = new float[0];
   private long lastFrame;

   public UiWindowScreen(List<UiTab> tabs) {
      this(tabs, lastTab);
   }

   /// `tab` < 0: the tab shown last.
   public UiWindowScreen(List<UiTab> tabs, int tab) {
      super(Component.translatable("goonercraft.ui.window"));
      this.tabs = tabs;
      this.current = Math.max(0, Math.min(tabs.size() - 1, tab < 0 ? lastTab : tab));
   }

   /// The standard window's tabs.
   public static final int INDEX = 0;
   public static final int QUESTS = 1;
   public static final int MAP = 2;
   public static final int WARDROBE = 3;
   public static final int SETTINGS = 4;
   public static final int CONTROLS = 5;

   /// The standard window: index, quests, map (your girls and the land you explored), wardrobe, settings, controls.
   public static UiWindowScreen standard(int tab) {
      return new UiWindowScreen(List.of(new IndexTab(), new QuestsTab(), new MapTab(), new WardrobeTab(), new SettingsTab(), new ControlsTab()), tab);
   }

   public static void open(int tab) {
      Minecraft.getInstance().gui.setScreen(standard(tab));
   }

   /// Lays the window out again (after the look changed in the Settings tab).
   public void relayout() {
      this.rebuildWidgets();
   }

   public UiTab currentTab() {
      return this.tabs.get(this.current);
   }

   public void showTab(int tab) {
      this.current = Math.max(0, Math.min(this.tabs.size() - 1, tab));
      lastTab = this.current;
      this.contentAt = Glass.now();
      this.rebuildWidgets();
   }

   /// Each tab's x, width and whether its title shows (1) or only its icon (0). Every tab shows icon and title while they
   /// all fit over the window; on a window too narrow for that, the tabs not shown are icons only.
   private int[][] tabRects() {
      int n = this.tabs.size();
      int[] full = new int[n];
      int total = 4 + 2 * (n - 1);
      for (int i = 0; i < n; i++) {
         UiTab tab = this.tabs.get(i);
         full[i] = UiDraw.font().width(tab.title().getString()) + 2 * TAB_PAD + (tab.icon() != null ? TAB_ICON + TAB_ICON_GAP : 0);
         total += full[i];
      }

      boolean compact = total > this.ww - 2;
      int[][] rects = new int[n][];
      int tx = this.wx + 4;
      for (int i = 0; i < n; i++) {
         boolean titled = !compact || i == this.current || this.tabs.get(i).icon() == null;
         int tw = titled ? full[i] : TAB_ICON + 2 * TAB_PAD;
         rects[i] = new int[]{tx, tw, titled ? 1 : 0};
         tx += tw + 2;
      }

      return rects;
   }

   /// Lets a tab add its widgets.
   public <T extends GuiEventListener & Renderable & NarratableEntry> T add(T widget) {
      return this.addRenderableWidget(widget);
   }

   @Override
   protected void init() {
      UiTheme.sync();
      this.ww = Math.min(MAX_WIDTH + (Glass.enabled ? SIDE_W + 4 : 0), this.width - 16);   // the tab column comes out of the window's width
      this.wh = Math.min(MAX_HEIGHT, this.height - 16 - TAB_HEIGHT);
      this.wx = (this.width - this.ww) / 2;
      this.wy = (this.height - this.wh + TAB_HEIGHT) / 2;
      if (Glass.enabled) {
         int cx = this.wx + SIDE_W + 4;
         int cw = this.ww - SIDE_W - 4;
         int ch = this.wh + TAB_HEIGHT - 3;
         if (this.currentTab().glassAware()) {
            this.currentTab().init(this, cx, this.glassTop(), cw, ch);
         } else {
            this.currentTab().init(this, cx + UiTheme.PAD, this.glassTop() + UiTheme.PAD, cw - 2 * UiTheme.PAD, ch - 2 * UiTheme.PAD);
         }

         return;
      }

      this.currentTab().init(this, this.wx + UiTheme.PAD, this.wy + UiTheme.PAD, this.ww - 2 * UiTheme.PAD, this.wh - 2 * UiTheme.PAD);
   }

   @Override
   public void tick() {
      this.currentTab().tick();
   }

   @Override
   public boolean isPauseScreen() {
      return false;
   }

   @Override
   public void extractBackground(GuiGraphicsExtractor g, int mouseX, int mouseY, float a) {
      if (Glass.enabled) {   // the world blurred (the player's menu blur setting) and only lightly dimmed
         this.extractBlurredBackground(g);
         g.fill(0, 0, this.width, this.height, Glass.fade(Glass.DIM, this.openFade()));
         return;
      }

      g.fill(0, 0, this.width, this.height, UiTheme.SHADE);
   }

   /// When the current tab was shown (its content fades in from then on, [Glass]).
   public long contentShownAt() {
      return this.contentAt;
   }

   /// 0..1: how far the window has faded in.
   public float openFade() {
      return Glass.easeOut(Glass.progress(this.openedAt, Glass.OPEN_MS));
   }

   private int glassTop() {
      return this.wy - TAB_HEIGHT + 3;
   }

   private int sideY(int i) {
      return this.glassTop() + i * (SIDE_ITEM + SIDE_GAP);
   }

   /// The glass window: the tabs a column of flat boxes on the left (icon and title, a white outline gliding to the
   /// selected one), the content right of them. A tab drawn for the old look gets a box behind it.
   private void extractGlass(GuiGraphicsExtractor g, int mouseX, int mouseY, float a) {
      long now = Glass.now();
      float dt = this.lastFrame == 0L ? 0.0F : Math.min(0.1F, (now - this.lastFrame) / 1000.0F);
      this.lastFrame = now;
      float open = this.openFade();
      int n = this.tabs.size();
      if (this.tabHover.length != n) {
         this.tabHover = new float[n];
      }

      for (int i = 0; i < n; i++) {
         int iy = this.sideY(i);
         boolean hovered = UiTab.inside(mouseX, mouseY, this.wx, iy, SIDE_W, SIDE_ITEM);
         this.tabHover[i] = Glass.approach(this.tabHover[i], hovered ? 1.0F : 0.0F, dt, 20.0F);
         Glass.box(g, this.wx, iy, SIDE_W, SIDE_ITEM, Glass.fade(Glass.mix(Glass.BOX, Glass.BOX_HOVER, this.tabHover[i]), open));
      }

      // the selected tab: a rose tint and outline that glide to it
      float target = this.sideY(this.current);
      this.selY = this.selY < 0.0F ? target : Glass.approach(this.selY, target, dt, 22.0F);
      int sy = Math.round(this.selY);
      Glass.box(g, this.wx, sy, SIDE_W, SIDE_ITEM, Glass.fade(Glass.ACCENT, 0.4F * open));
      Glass.outline(g, this.wx, sy, SIDE_W, SIDE_ITEM, Glass.fade(Glass.ACCENT, open));
      for (int i = 0; i < n; i++) {
         UiTab tab = this.tabs.get(i);
         int iy = this.sideY(i);
         int textX = this.wx + 6;
         if (tab.icon() != null) {
            g.blitSprite(RenderPipelines.GUI_TEXTURED, Identifier.fromNamespaceAndPath(Main.MODID, "tabs/" + tab.icon()), this.wx + 4, iy + 3, TAB_ICON, TAB_ICON,
               Glass.fade(Glass.TEXT, open));
            textX = this.wx + 4 + TAB_ICON + 4;
         }

         Glass.text(g, tab.title().getString(), textX, iy + 5, Glass.TEXT, open);
      }

      if (!this.currentTab().glassAware()) {
         Glass.box(g, this.wx + SIDE_W + 4, this.glassTop(), this.ww - SIDE_W - 4, this.wh + TAB_HEIGHT - 3,
            Glass.fade(Glass.BOX, Glass.easeOut(Glass.progress(this.contentAt, Glass.ROW_MS)) * open));
      }

      this.currentTab().render(g, mouseX, mouseY, a);
      super.extractRenderState(g, mouseX, mouseY, a);
   }

   @Override
   public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float a) {
      if (Glass.enabled) {
         this.extractGlass(g, mouseX, mouseY, a);
         return;
      }

      int[][] tabs = this.tabRects();
      int top = this.wy - TAB_HEIGHT + 3;
      for (int i = 0; i < this.tabs.size(); i++) {
         UiTab tab = this.tabs.get(i);
         int tx = tabs[i][0];
         int tw = tabs[i][1];
         boolean selected = i == this.current;
         boolean hovered = UiTab.inside(mouseX, mouseY, tx, top, tw, TAB_HEIGHT);
         UiDraw.frame(g, tx, top, tw, TAB_HEIGHT, selected ? UiTheme.PANEL : hovered ? UiTheme.ROW_HOVER : UiTheme.ROW);
         int ink = selected ? UiTheme.ACCENT_HI : UiTheme.MUTED;
         int textX = tx + TAB_PAD;
         if (tab.icon() != null) {
            g.blitSprite(RenderPipelines.GUI_TEXTURED, Identifier.fromNamespaceAndPath(Main.MODID, "tabs/" + tab.icon()), tx + TAB_PAD, top + 2, TAB_ICON, TAB_ICON,
               selected ? UiTheme.ACCENT_HI : hovered ? UiTheme.TEXT : UiTheme.MUTED);
            textX += TAB_ICON + TAB_ICON_GAP;
         }

         if (tabs[i][2] == 1) {
            UiDraw.text(g, tab.title().getString(), textX, top + 4, ink);
         }
      }

      UiDraw.frame(g, this.wx, this.wy, this.ww, this.wh);
      this.currentTab().render(g, mouseX, mouseY, a);
      super.extractRenderState(g, mouseX, mouseY, a);
   }

   @Override
   public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
      int[][] tabs = this.tabRects();
      for (int i = 0; i < this.tabs.size(); i++) {
         boolean hit = Glass.enabled ? UiTab.inside(event.x(), event.y(), this.wx, this.sideY(i), SIDE_W, SIDE_ITEM)
            : UiTab.inside(event.x(), event.y(), tabs[i][0], this.wy - TAB_HEIGHT + 3, tabs[i][1], TAB_HEIGHT);
         if (hit) {
            if (i != this.current) {
               UiSounds.click();
               this.showTab(i);
            }

            return true;
         }
      }

      if (super.mouseClicked(event, doubleClick)) {
         return true;
      }

      return this.currentTab().mouseClicked(event.x(), event.y(), event.button());
   }

   @Override
   public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
      return this.currentTab().mouseDragged(event.x(), event.y(), event.button(), dx, dy) || super.mouseDragged(event, dx, dy);
   }

   @Override
   public boolean mouseReleased(MouseButtonEvent event) {
      this.currentTab().mouseReleased(event.x(), event.y(), event.button());
      return super.mouseReleased(event);
   }

   @Override
   public boolean mouseScrolled(double x, double y, double scrollX, double scrollY) {
      return this.currentTab().mouseScrolled(x, y, scrollY) || super.mouseScrolled(x, y, scrollX, scrollY);
   }

   @Override
   public boolean keyPressed(KeyEvent event) {
      if (UiKeys.INDEX != null && UiKeys.INDEX.matches(event)) {
         this.onClose();
         return true;
      }

      // page up / down switch tabs (number keys are left to the lists)
      if (event.key() == com.mojang.blaze3d.platform.InputConstants.KEY_PAGEDOWN || event.key() == com.mojang.blaze3d.platform.InputConstants.KEY_PAGEUP) {
         int step = event.key() == com.mojang.blaze3d.platform.InputConstants.KEY_PAGEDOWN ? 1 : -1;
         this.showTab(Math.floorMod(this.current + step, this.tabs.size()));
         return true;
      }

      return super.keyPressed(event);
   }
}
