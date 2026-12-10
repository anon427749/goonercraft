package com.goonercraft.client.gui.ui;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;

/// One tab of a [UiWindowScreen] (index, quests, wardrobe): lays itself out in the window's content area on
/// [#init] (adding its widgets through the screen) and draws / handles input there.
public abstract class UiTab {
   protected UiWindowScreen screen;
   protected int x;
   protected int y;
   protected int w;
   protected int h;

   public abstract Component title();

   /// Its icon left of the title on the tab: `textures/gui/sprites/tabs/<icon>.png`, 12 x 12, light grey so the tab can
   /// tint it (null: no icon).
   public String icon() {
      return null;
   }

   /// Whether it draws the [Glass] look itself (it then gets the whole content area and no box behind it).
   public boolean glassAware() {
      return false;
   }

   /// Called whenever the tab is shown or the window is resized; the screen's widgets were cleared before.
   public void init(UiWindowScreen screen, int x, int y, int w, int h) {
      this.screen = screen;
      this.x = x;
      this.y = y;
      this.w = w;
      this.h = h;
   }

   public abstract void render(GuiGraphicsExtractor g, int mouseX, int mouseY, float a);

   public boolean mouseClicked(double mouseX, double mouseY, int button) {
      return false;
   }

   public boolean mouseDragged(double mouseX, double mouseY, int button, double dx, double dy) {
      return false;
   }

   public void mouseReleased(double mouseX, double mouseY, int button) {
   }

   public boolean mouseScrolled(double mouseX, double mouseY, double scroll) {
      return false;
   }

   public void tick() {
   }

   protected static boolean inside(double mx, double my, int x, int y, int w, int h) {
      return mx >= x && my >= y && mx < x + w && my < y + h;
   }
}
