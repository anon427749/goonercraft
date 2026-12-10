package com.goonercraft.client.gui;

import com.goonercraft.client.compat.PortGuiDraw;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Util;

/// Base for screens ported from 1.12 `GuiScreen`: keeps the old method shapes (`drawScreen`, `initGui`,
/// `mouseClicked(int, int, int)`, `actionPerformed`, `onGuiClosed`, `doesGuiPauseGame`, `buttonList`,
/// `bindTexture` + `drawTexturedModalRect`) on top of the 26.3 [Screen] input / render-state API.
/// Like 1.12, nothing is drawn behind the screen unless [#drawDefaultBackground()] is called.
public abstract class PortGuiScreen extends Screen {
   protected final Minecraft mc;
   protected final Font fontRenderer;
   protected final PortButtonList buttonList = new PortButtonList();
   /// The graphics of the frame being drawn (valid inside [#drawScreen]).
   protected GuiGraphicsExtractor portGraphics;
   protected Identifier portBoundTexture;
   private MouseButtonEvent portClickEvent;
   private boolean portClickDouble;
   private MouseButtonEvent portReleaseEvent;
   private MouseButtonEvent portDragEvent;
   private double portDragX;
   private double portDragY;
   private long portLastClickTime;
   private double portScrollMouseX;
   private double portScrollMouseY;
   private double portScrollX;
   private double portScrollY;
   private int portEventWheel;
   private boolean portScrollHandled;

   protected PortGuiScreen() {
      super(Component.empty());
      this.mc = this.minecraft;
      this.fontRenderer = this.font;
   }

   // ---- lifecycle -------------------------------------------------------------------------------------------------

   @Override
   protected final void init() {
      this.setWorldAndResolution(this.mc, this.width, this.height);
   }

   /// Old `setWorldAndResolution`: width / height are already set; clears the buttons and calls [#initGui()].
   public void setWorldAndResolution(Minecraft mc, int width, int height) {
      this.buttonList.clear();
      this.initGui();
   }

   public void initGui() {
   }

   @Override
   public void tick() {
      this.updateScreen();
   }

   public void updateScreen() {
   }

   @Override
   public void removed() {
      this.onGuiClosed();
   }

   public void onGuiClosed() {
   }

   @Override
   public boolean isPauseScreen() {
      return this.doesGuiPauseGame();
   }

   public boolean doesGuiPauseGame() {
      return true;
   }

   // ---- rendering -------------------------------------------------------------------------------------------------

   @Override
   public void extractBackground(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float a) {
      this.minecraft.gui.hud.extractDeferredSubtitles();
   }

   @Override
   public final void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float a) {
      this.portGraphics = graphics;
      this.drawScreen(mouseX, mouseY, a);
   }

   /// Old `drawScreen`; the base implementation draws the buttons / widgets (old `super.drawScreen`).
   public void drawScreen(int mouseX, int mouseY, float partialTicks) {
      super.extractRenderState(this.portGraphics, mouseX, mouseY, partialTicks);
   }

   /// Old `drawDefaultBackground()`.
   public void drawDefaultBackground() {
      if (this.minecraft.level != null) {
         this.portGraphics.fillGradient(0, 0, this.width, this.height, -1072689136, -804253680);
      } else {
         this.extractMenuBackground(this.portGraphics);
      }
   }

   /// Old `mc.renderEngine.bindTexture(texture)` for the following [#drawTexturedModalRect] calls.
   public void bindTexture(Identifier texture) {
      this.portBoundTexture = texture;
   }

   public void drawTexturedModalRect(int x, int y, int textureX, int textureY, int width, int height) {
      PortGuiDraw.blit(this.portGraphics, this.portBoundTexture, x, y, textureX, textureY, width, height);
   }

   public void drawTexturedModalRect(float x, float y, int textureX, int textureY, int width, int height) {
      PortGuiDraw.blit(this.portGraphics, this.portBoundTexture, x, y, textureX, textureY, width, height);
   }

   public static void drawRect(GuiGraphicsExtractor graphics, int left, int top, int right, int bottom, int color) {
      graphics.fill(left, top, right, bottom, color);
   }

   /// Old `drawRect(left, top, right, bottom, color)`.
   public void drawRect(int left, int top, int right, int bottom, int color) {
      this.portGraphics.fill(left, top, right, bottom, color);
   }

   public void drawGradientRect(int left, int top, int right, int bottom, int startColor, int endColor) {
      this.portGraphics.fillGradient(left, top, right, bottom, startColor, endColor);
   }

   public void drawCenteredString(Font font, String text, int x, int y, int color) {
      this.portGraphics.centeredText(font, text, x, y, PortGuiDraw.textColor(color));
   }

   public void drawString(Font font, String text, int x, int y, int color) {
      this.portGraphics.text(font, text, x, y, PortGuiDraw.textColor(color), true);
   }

   /// Old `drawHoveringText(text, x, y)` (shown as this frame's tooltip).
   public void drawHoveringText(String text, int x, int y) {
      this.portGraphics.setTooltipForNextFrame(this.font, Component.literal(text), x, y);
   }

   // ---- input -----------------------------------------------------------------------------------------------------

   @Override
   public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
      this.portClickEvent = event;
      this.portClickDouble = doubleClick;
      this.portLastClickTime = Util.getMillis();
      this.mouseClicked((int)event.x(), (int)event.y(), oldButton(event.button()));
      this.portClickEvent = null;
      return true;
   }

   /// 26.3 numbers the mouse buttons from 1 (left 1, middle 2, right 3); the old methods take 1.12's (left 0, right 1,
   /// middle 2).
   static int oldButton(int button) {
      return switch (button) {
         case com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_LEFT -> 0;
         case com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_RIGHT -> 1;
         case com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_MIDDLE -> 2;
         default -> button - 1;
      };
   }

   /// Old `mouseClicked`; the base implementation lets the buttons / widgets handle the click.
   protected void mouseClicked(int mouseX, int mouseY, int mouseButton) {
      if (this.portClickEvent != null) {
         super.mouseClicked(this.portClickEvent, this.portClickDouble);
      }
   }

   @Override
   public boolean mouseReleased(MouseButtonEvent event) {
      this.portReleaseEvent = event;
      this.mouseReleased((int)event.x(), (int)event.y(), oldButton(event.button()));
      this.portReleaseEvent = null;
      return true;
   }

   protected void mouseReleased(int mouseX, int mouseY, int state) {
      if (this.portReleaseEvent != null) {
         super.mouseReleased(this.portReleaseEvent);
      }
   }

   @Override
   public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
      this.portDragEvent = event;
      this.portDragX = dx;
      this.portDragY = dy;
      this.mouseClickMove((int)event.x(), (int)event.y(), oldButton(event.button()), Util.getMillis() - this.portLastClickTime);
      this.portDragEvent = null;
      return true;
   }

   protected void mouseClickMove(int mouseX, int mouseY, int clickedMouseButton, long timeSinceLastClick) {
      if (this.portDragEvent != null) {
         super.mouseDragged(this.portDragEvent, this.portDragX, this.portDragY);
      }
   }

   @Override
   public boolean mouseScrolled(double x, double y, double scrollX, double scrollY) {
      this.portScrollMouseX = x;
      this.portScrollMouseY = y;
      this.portScrollX = scrollX;
      this.portScrollY = scrollY;
      this.portEventWheel = scrollY > 0.0 ? 120 : (scrollY < 0.0 ? -120 : 0);
      this.portScrollHandled = false;
      this.handleMouseInput();
      this.portEventWheel = 0;
      return true;
   }

   /// Old `handleMouseInput`; only called for wheel events (all the ported screens only read the wheel).
   public void handleMouseInput() {
      if (!this.portScrollHandled) {
         this.portScrollHandled = true;
         super.mouseScrolled(this.portScrollMouseX, this.portScrollMouseY, this.portScrollX, this.portScrollY);
      }
   }

   /// Old `Mouse.getEventDWheel()` inside [#handleMouseInput()] (sign only, 120 per notch like LWJGL 2).
   protected int portEventDWheel() {
      return this.portEventWheel;
   }

   /// Old `Mouse.getEventX() * width / mc.displayWidth` inside [#handleMouseInput()].
   protected int portEventMouseX() {
      return (int)this.portScrollMouseX;
   }

   protected int portEventMouseY() {
      return (int)this.portScrollMouseY;
   }

   /// Old `player.closeScreen()` / `mc.displayGuiScreen(null)` from a client screen. Tells the server only when a menu
   /// of its is open (an item menu): a plain screen just goes away - else a menu the server opens just then (her
   /// equipment, from her menu's button) was closed again on the server and every click in it rolled back.
   public static void closeScreen() {
      Minecraft minecraft = Minecraft.getInstance();
      if (minecraft.player != null && minecraft.player.containerMenu != minecraft.player.inventoryMenu) {
         minecraft.player.closeContainer();
      } else {
         minecraft.gui.setScreen(null);
      }
   }

   /// Old `actionPerformed(GuiButton)`.
   protected void actionPerformed(PortGuiButton button) {
   }

   /// Old `buttonList`: adding / clearing adds / removes the widgets.
   public final class PortButtonList {
      private final List<PortGuiButton> buttons = new ArrayList<>();

      public void add(PortGuiButton button) {
         this.buttons.add(button);
         PortGuiScreen.this.addRenderableWidget(button);
      }

      public void clear() {
         for (PortGuiButton button : this.buttons) {
            PortGuiScreen.this.removeWidget(button);
         }

         this.buttons.clear();
      }

      public List<PortGuiButton> list() {
         return this.buttons;
      }
   }
}
