package com.goonercraft.client.util;

import java.io.File;
import java.io.IOException;
import java.util.Locale;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Checkbox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;

/**
 * Second developer debug overlay window (leftover, largely dormant).
 */
/// Was a Swing `JFrame` dialog (title on top, text in the middle, check box + two buttons at the bottom). AWT/Swing is
/// unreliable on 26.3 (macOS, headless), so it is an in-game screen with the same text, buttons and actions now.
/// Closing it without a button (Esc, like the window's close box) just returns to the previous screen.
///
/// "Below 18" no longer deletes anything: 1.12 wiped the `sexmod` folder, wrote a script into `mods` that deleted the
/// mod's jar, ran it and killed Java. Now it writes [#LOCKED] and closes the game; every later start shows only a
/// locked notice with a quit button until the mod is removed (as in the 1.21.1 port PooPooWumboDoodyCraft).
public class DebugWindow2 extends Screen {
   public static final File LOCKED = new File("goonercraft/locked");
   static DebugWindow2 instance;
   public static boolean isVisible = true;
   private final Screen portParent;
   private Checkbox dontAskCheckbox;

   public static void showDebugWindow() {
      Minecraft mc = Minecraft.getInstance();
      mc.execute(() -> {
         try {
            instance = new DebugWindow2(mc.gui.screen());
            mc.gui.setScreen(instance);
         } catch (Exception exception) {
            exception.printStackTrace();
         }
      });
   }

   public DebugWindow2() {
      this(Minecraft.getInstance().gui.screen());
   }

   private DebugWindow2(Screen parent) {
      super(Component.literal(I18n.get("window.pornwarning.title")));
      this.portParent = parent;
   }

   @Override
   protected void init() {
      int rowY = this.height - 30;
      if (LOCKED.exists()) {
         this.addRenderableWidget(Button.builder(Component.translatable("menu.quit"), b -> this.minecraft.stop())
            .bounds((this.width - 100) / 2, rowY, 100, 20).build());
         return;
      }

      this.dontAskCheckbox = Checkbox.builder(Component.literal(I18n.get("window.pornwarning.dontaskagain")), this.font).pos(0, rowY).build();
      Button am18Button = Button.builder(Component.literal(I18n.get("window.pornwarning.am18")), b -> this.portAccept()).size(100, 20).build();
      Button not18Button = Button.builder(Component.literal(I18n.get("window.pornwarning.not18")), b -> this.portDecline()).size(100, 20).build();
      int total = this.dontAskCheckbox.getWidth() + 8 + 100 + 8 + 100;
      int x = (this.width - total) / 2;
      this.dontAskCheckbox.setX(x);
      x += this.dontAskCheckbox.getWidth() + 8;
      am18Button.setPosition(x, rowY);
      x += 108;
      not18Button.setPosition(x, rowY);
      this.addRenderableWidget(this.dontAskCheckbox);
      this.addRenderableWidget(am18Button);
      this.addRenderableWidget(not18Button);
   }

   private void portAccept() {
      isVisible = false;
      if (this.dontAskCheckbox.selected()) {
         File goonercraftDir = new File("goonercraft");
         goonercraftDir.mkdir();
         File dontAskFile = new File("goonercraft/dontAskAgain");

         try {
            dontAskFile.createNewFile();
         } catch (IOException ioException) {
            ioException.printStackTrace();
         }
      }

      this.onClose();
   }

   private void portDecline() {
      isVisible = false;
      try {
         LOCKED.getParentFile().mkdirs();
         LOCKED.createNewFile();
      } catch (IOException ioException) {
         ioException.printStackTrace();
      }

      this.minecraft.stop();
   }

   @Override
   public void onClose() {
      if (LOCKED.exists()) {   // no way past the locked notice
         return;
      }

      this.minecraft.gui.setScreen(this.portParent);
   }

   @Override
   public boolean isPauseScreen() {
      return false;
   }

   /// The old centre text pane (content type `"text/html"`); markup is dropped when that type is HTML.
   private String portBodyText() {
      String text = "<html><center><p style='font-family: Tahoma'>" + I18n.get(LOCKED.exists() ? "window.pornwarning.locked" : "window.pornwarning.text") + "</p></center></html> ";
      if ("text/html".toLowerCase(Locale.ROOT).contains("html")) {
         text = text.replaceAll("(?i)<br\\s*/?>|</p>|</div>|</li>", "\n").replaceAll("<[^>]*>", "")
            .replace("&nbsp;", " ").replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&amp;", "&");
      }

      return text.trim();
   }

   @Override
   public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float a) {
      // title pane (old 16 pt font)
      graphics.pose().pushMatrix();
      graphics.pose().translate(this.width / 2.0F, 14.0F);
      graphics.pose().scale(1.5F, 1.5F);
      graphics.centeredText(this.font, this.title, 0, 0, 0xFFFFFFFF);
      graphics.pose().popMatrix();
      int y = 40;
      int textWidth = Math.min(this.width - 32, 400);
      for (String paragraph : this.portBodyText().split("\n", -1)) {
         for (FormattedCharSequence line : this.font.split(Component.literal(paragraph), textWidth)) {
            if (y > this.height - 50) {
               break;
            }

            graphics.text(this.font, line, (this.width - textWidth) / 2, y, 0xFFFFFFFF, true);
            y += this.font.lineHeight + 1;
         }
      }

      super.extractRenderState(graphics, mouseX, mouseY, a);
   }
}
