package com.goonercraft.client.gui;

import com.goonercraft.client.compat.PortGuiDraw;
import com.goonercraft.compat.PortIds;
import com.goonercraft.networking.GalathBackOffRapePacket;
import com.goonercraft.networking.PacketHandler;
import com.goonercraft.util.EscapeDirectionKey;
import com.goonercraft.util.RotationHelper;
import java.util.Random;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Options;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.resources.Identifier;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.RenderGuiLayerEvent;

/// CLIENT: Galath's escape while she drains him (her leech scene). The four movement keys are on screen, W above A S D,
/// one of them lit: press the lit one and the next one lights up; [#STREAK] right in a row and he throws her off
/// ([GalathBackOffRapePacket]). A wrong key starts the row over (the keys flash red). Five pips under the keys count
/// the row. [#showMinigame] starts it (her `rape_ui` marker), [#failMinigame] takes it away; it slides in and out.
/// State is static: one at a time. HUD overlay on [PortGuiLayers#TEXT].
public class EscapeMinigameHud {
   static final Identifier HUD_TEXTURE = PortIds.of("goonercraft", "textures/gui/escape_minigame_ui.png");
   /// Right presses in a row that throw her off.
   public static final int STREAK = 5;
   /// A key's picture in the texture (52 px: W at u 0, A 52, S 104, D 156; lit one row down) and its size on screen.
   static final int KEY_TEX = 52;
   static final int KEY = 26;
   static final int GAP = 3;
   static final int SLIDE_TICKS = 10;
   static final int FLASH_TICKS = 8;
   static boolean showHud = false;
   static EscapeDirectionKey currentKey = null;
   static int streak = 0;
   static int timer = 0;
   static int wrongTicks = 0;
   static int rightTicks = 0;
   /// The key just pressed (its burst: green when right, red when wrong).
   static EscapeDirectionKey lastPressed = null;
   static int failTimer = 0;
   static boolean failed = false;
   static boolean hasStarted = false;
   static final Random RANDOM = new Random();

   /// Whether the escape minigame is up (its W A S D are for it, [com.goonercraft.client.SceneCamera]).
   public static boolean isOpen() {
      return showHud;
   }

   /// CLIENT, every tick: counts its slide in and out and the flashes; gone with the world.
   public static void tickHud() {
      if (!showHud) {
         return;
      }

      if (Minecraft.getInstance().level == null) {
         showHud = false;
         return;
      }

      timer++;
      wrongTicks = Math.max(0, wrongTicks - 1);
      rightTicks = Math.max(0, rightTicks - 1);
      if (failed && ++failTimer >= SLIDE_TICKS) {
         showHud = false;
      }
   }

   /// A new lit key, never the one just pressed.
   static void pickNextKey() {
      EscapeDirectionKey previous = currentKey;
      do {
         currentKey = EscapeDirectionKey.values()[RANDOM.nextInt(EscapeDirectionKey.values().length)];
      } while (previous == currentKey);
   }

   /// He made it: she backs off (once), the keys slide away.
   static void escaped() {
      if (showHud && !hasStarted) {
         hasStarted = true;
         PacketHandler.networkWrapper.sendToServer(new GalathBackOffRapePacket());
         failMinigame();
      }
   }

   public static void showMinigame() {
      showHud = true;
      hasStarted = false;
      failed = false;
      failTimer = 0;
      timer = 0;
      streak = 0;
      wrongTicks = 0;
      rightTicks = 0;
      currentKey = null;
      pickNextKey();
   }

   public static void closeIfOpen() {
      if (showHud && !failed) {
         failMinigame();
      }
   }

   public static void failMinigame() {
      failed = true;
      failTimer = 0;
   }

   @SubscribeEvent
   public void onRenderGameOverlay(RenderGuiLayerEvent.Post event) {
      if (PortGuiLayers.isTextLayer(event)) {
         this.portDraw(event.getGuiGraphics(), event.getPartialTick().getGameTimeDeltaPartialTick(false));
      }
   }

   /// The keys a little below the middle of the screen (W above A S D), the lit one to press; the row's pips under them
   /// and a line of text above. Slides up from below as it starts, back down as it goes.
   void portDraw(GuiGraphicsExtractor g, float partialTicks) {
      if (!showHud || currentKey == null) {
         return;
      }

      double slide = failed ? 1.0 - RotationHelper.easeInOutQuad(Math.min(1.0F, (failTimer + partialTicks) / SLIDE_TICKS))
         : RotationHelper.smoothStep(Math.min(1.0F, (timer + partialTicks) / SLIDE_TICKS));
      int w = g.guiWidth(), h = g.guiHeight();
      int cx = w / 2 + (wrongTicks > 0 ? (int)Math.round(Math.sin(timer * 2.6) * 3.0 * wrongTicks / FLASH_TICKS) : 0);   // a wrong key: they shake
      int top = (int)RotationHelper.lerpDouble(h + 10, h / 2 - 30, slide);   // round the middle, clear of the hotbar
      int alpha = (int)(255 * Math.max(0.0, Math.min(1.0, slide)));
      int tint = wrongTicks > 0 ? 0xFF6060 : 0xFFFFFF;
      int colour = alpha << 24 | tint;

      PortGuiDraw.drawCenteredString(g, "She is draining you! Press the lit key", cx, top - 12, alpha << 24 | 0xFF7FA0);
      key(g, EscapeDirectionKey.W, 0, cx - KEY / 2, top, colour);
      key(g, EscapeDirectionKey.A, KEY_TEX, cx - KEY / 2 - KEY - GAP, top + KEY + GAP, colour);
      key(g, EscapeDirectionKey.S, KEY_TEX * 2, cx - KEY / 2, top + KEY + GAP, colour);
      key(g, EscapeDirectionKey.D, KEY_TEX * 3, cx + KEY / 2 + GAP, top + KEY + GAP, colour);
      int burst = Math.max(rightTicks, wrongTicks);
      if (burst > 0 && lastPressed != null) {   // the key just pressed: a frame bursting out of it, green or red, fading
         int kx = lastPressed == EscapeDirectionKey.W || lastPressed == EscapeDirectionKey.S ? cx - KEY / 2
            : lastPressed == EscapeDirectionKey.A ? cx - KEY / 2 - KEY - GAP : cx + KEY / 2 + GAP;
         int ky = lastPressed == EscapeDirectionKey.W ? top : top + KEY + GAP;
         float t = 1.0F - (burst - partialTicks) / FLASH_TICKS;
         int grow = (int)(2 + t * 7);
         int a = (int)(alpha * (1.0F - Math.max(0.0F, t)));
         int c = (a << 24) | (rightTicks > 0 ? 0x5CFF8A : 0xFF4A4A);
         g.fill(kx - grow, ky - grow, kx + KEY + grow, ky - grow + 2, c);
         g.fill(kx - grow, ky + KEY + grow - 2, kx + KEY + grow, ky + KEY + grow, c);
         g.fill(kx - grow, ky - grow, kx - grow + 2, ky + KEY + grow, c);
         g.fill(kx + KEY + grow - 2, ky - grow, kx + KEY + grow, ky + KEY + grow, c);
         if (rightTicks > 0) {   // a tick floats up out of it
            PortGuiDraw.drawCenteredString(g, "+1", kx + KEY / 2, ky - 10 - (int)(t * 8), c);
         }
      }

      int pipsY = top + 2 * (KEY + GAP) + 4, pip = 8, step = 12;
      int left = cx - (STREAK * step - (step - pip)) / 2;
      for (int i = 0; i < STREAK; i++) {
         int x = left + i * step;
         g.fill(x, pipsY, x + pip, pipsY + pip, alpha / 2 << 24);
         if (i < streak) {
            g.fill(x + 1, pipsY + 1, x + pip - 1, pipsY + pip - 1, alpha << 24 | (rightTicks > 0 && i == streak - 1 ? 0xFFFFFF : 0xFF5F8F));
         }
      }
   }

   /// One key: its picture (its letter is in it), lit when it is the one to press.
   void key(GuiGraphicsExtractor g, EscapeDirectionKey which, int u, int x, int y, int colour) {
      boolean lit = which == currentKey && !failed;
      g.pose().pushMatrix();
      g.pose().translate((float)x, (float)y);
      float scale = KEY / (float)KEY_TEX;
      if (lit) {   // the lit key a touch bigger, pulsing
         float pulse = 1.0F + 0.08F * (float)Math.sin(timer * 0.6);
         g.pose().translate(KEY / 2.0F, KEY / 2.0F);
         g.pose().scale(pulse, pulse);
         g.pose().translate(-KEY / 2.0F, -KEY / 2.0F);
      }

      g.pose().scale(scale, scale);
      PortGuiDraw.blit(g, HUD_TEXTURE, 0, 0, u, lit ? KEY_TEX : 0, KEY_TEX, KEY_TEX, colour);
      g.pose().popMatrix();
   }

   /// A click of the escape for him only.
   static void uiSound(net.minecraft.sounds.SoundEvent sound, float pitch) {
      Minecraft.getInstance().getSoundManager().play(net.minecraft.client.resources.sounds.SimpleSoundInstance.forUI(sound, pitch));
   }

   /// The key to press now (null when the escape isn't on).
   public static EscapeDirectionKey litKey() {
      return showHud && !failed ? currentKey : null;
   }

   static String keyName(EscapeDirectionKey key) {
      Options o = Minecraft.getInstance().options;
      return (key == EscapeDirectionKey.W ? o.keyUp : key == EscapeDirectionKey.A ? o.keyLeft : key == EscapeDirectionKey.S ? o.keyDown : o.keyRight)
         .getTranslatedKeyMessage().getString().toUpperCase();
   }

   @SubscribeEvent
   public void onClientTick(ClientTickEvent.Pre event) {
      tickHud();
   }

   /// A movement key pressed: the lit one adds to the row (the next one lights up), any other starts it over.
   @SubscribeEvent
   public void onKeyInput(InputEvent.Key event) {
      if (!showHud || failed || currentKey == null || event.getAction() != com.mojang.blaze3d.platform.InputConstants.PRESS) {
         return;
      }

      Options o = Minecraft.getInstance().options;
      EscapeDirectionKey pressed = o.keyUp.isDown() ? EscapeDirectionKey.W : o.keyLeft.isDown() ? EscapeDirectionKey.A
         : o.keyDown.isDown() ? EscapeDirectionKey.S : o.keyRight.isDown() ? EscapeDirectionKey.D : null;
      if (pressed != null) {
         press(pressed);
      }
   }

   /// One movement key pressed during the escape (also the dev bridge's `escapekey`).
   public static void press(EscapeDirectionKey pressed) {
      if (!showHud || failed || currentKey == null) {
         return;
      }

      lastPressed = pressed;
      if (pressed == currentKey) {
         streak++;
         rightTicks = FLASH_TICKS;
         wrongTicks = 0;
         uiSound(net.minecraft.sounds.SoundEvents.NOTE_BLOCK_PLING.value(), 0.8F + streak * 0.15F);   // rising with the row
         if (streak >= STREAK) {
            escaped();
            return;
         }

         pickNextKey();
      } else {
         streak = 0;
         wrongTicks = FLASH_TICKS;
         rightTicks = 0;
         uiSound(net.minecraft.sounds.SoundEvents.NOTE_BLOCK_BASS.value(), 0.6F);
         pickNextKey();
      }
   }
}
