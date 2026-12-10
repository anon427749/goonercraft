package com.goonercraft.client.gui;

import com.goonercraft.networking.DialogueChoicePacket;
import com.goonercraft.networking.PacketHandler;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.FormattedCharSequence;

/// CLIENT: the box a girl talks in ([com.goonercraft.dialogue.Dialogue]) - under her menu, like Undertale's: a
/// black box with a white frame, her name on it, her words typing out letter by letter in her voice, then her choices
/// inside the box with the red heart on the marked one.
///
/// What she says comes as beats (one scene: several boxes in a row, split by a blank line), each maybe with her face for
/// it (`[face:happy]` at its start), pauses (`[w:10]`, ticks) or as narration (`*She looks away.*`: grey, no voice). A
/// beat too long for the box comes in pages of [#PAGE_ROWS] rows. Her letters come at her own speed with a breath after
/// commas and full stops; a left click on the box, Enter or Space ([#advance]) finishes the typing, then goes to the next
/// box, then picks the marked choice (arrows / W S move the mark) or puts the box away. Her choices only take a press
/// [#ARM_MS] after they show, so mashing through her words never answers for him.
public final class DialogueBox {
   /// Ids of her choices ([#choose]: the first is this, the next one more, ...).
   public static final int FIRST_ID = 80;
   static final int GAP = 4;
   /// Text rows per box.
   static final int PAGE_ROWS = 3;
   /// How long her choices wait before a press counts (ms).
   static final long ARM_MS = 400L;

   private static int girl = -1;
   private static String name = "";
   /// All she says this time (beats split by blank lines), its boxes (made at the first draw, for the box's width) and
   /// the box showing now.
   private static String full = "";
   private static List<Page> pages = null;
   private static int page;
   /// The text of the box showing now ("" = the box is away).
   private static String text = "";
   private static String startFace = "";
   private static float cps = 30.0F;
   private static float pitch = 1.0F;
   private static List<String> choices = List.of();
   private static String line = "";
   private static long shownAt;
   private static int blipped;
   /// When her choices take a press (0: not shown yet).
   private static long armedAt;
   /// The marked choice (Enter picks it).
   private static int selected;

   /// One box: its text, her face for it, narration or her voice, and when each letter shows (ms after the box opened).
   record Page(String text, String face, boolean narration, long[] at) {
   }

   private DialogueBox() {
   }

   /// A box shown by the client itself ([#showLocal]): its choices go here instead of to her dialogue file.
   private static java.util.function.IntConsumer localChoice;

   /// A box of the client's own, for talk that isn't in a dialogue file (the goblin who stole his gold): `chosen` gets
   /// the index of the picked choice.
   public static void showLocal(int girlId, String speaker, String said, List<String> options, String face, float lettersPerSecond,
      float voicePitch, java.util.function.IntConsumer chosen) {
      show(girlId, speaker, said, options, "", face, lettersPerSecond, voicePitch);
      localChoice = chosen;
   }

   public static void show(int girlId, String speaker, String said, List<String> options, String lineId, String face, float lettersPerSecond, float voicePitch) {
      localChoice = null;
      girl = girlId;
      name = speaker;
      full = said;
      pages = null;
      page = 0;
      text = said.isEmpty() ? "" : " ";   // showing; the first box comes at the first draw
      startFace = face == null ? "" : face;
      cps = lettersPerSecond > 1.0F ? lettersPerSecond : 30.0F;
      pitch = voicePitch > 0.1F ? voicePitch : 1.0F;
      choices = new ArrayList<>(options);
      line = lineId;
      shownAt = System.currentTimeMillis();
      blipped = 0;
      armedAt = 0L;
      selected = 0;
   }

   public static void close(int girlId) {
      if (girl == girlId) {
         girl = -1;
         text = "";
         localChoice = null;
      }
   }

   public static boolean showing(int girlId) {
      return girl == girlId && !text.isEmpty();
   }

   /// Whether she is waiting for his answer (her choices are up, or still to come in this talk).
   public static boolean waitingForAnswer(int girlId) {
      return showing(girlId) && !choices.isEmpty();
   }

   static boolean lastPage() {
      return pages == null || page >= pages.size() - 1;
   }

   /// Her choices - on the last box only.
   static List<String> shown() {
      return lastPage() ? choices : List.of();
   }

   /// Splits what she says into boxes for a box this wide: beat by beat, a beat's rows in pages of [#PAGE_ROWS].
   static void paginate(int boxWidth) {
      Font font = Minecraft.getInstance().font;
      pages = new ArrayList<>();
      String face = startFace;
      for (String raw : full.split("\n\n")) {
         String beat = raw.strip();
         java.util.regex.Matcher faceTag = java.util.regex.Pattern.compile("^\\[face:([a-z_]*)\\]").matcher(beat);
         if (faceTag.find()) {
            face = faceTag.group(1);
            beat = beat.substring(faceTag.end()).strip();
         }

         boolean narration = beat.startsWith("*");
         if (narration) {
            beat = beat.replaceAll("^\\*+|\\*+$", "").strip();
         }

         // pauses: [w:n] before the letter with this many letters (no spaces) before it
         java.util.Map<Integer, Integer> waits = new java.util.HashMap<>();
         StringBuilder clean = new StringBuilder();
         java.util.regex.Matcher tag = java.util.regex.Pattern.compile("\\[(w|face):([^\\]]*)\\]").matcher(beat);
         int from = 0;
         while (tag.find()) {
            clean.append(beat, from, tag.start());
            if (tag.group(1).equals("w")) {
               int letters = (int)clean.chars().filter(c -> !Character.isWhitespace(c)).count();
               waits.merge(letters, parse(tag.group(2)) * 50, Integer::sum);
            }

            from = tag.end();
         }

         clean.append(beat.substring(from));
         List<String> rows = new ArrayList<>();
         for (net.minecraft.network.chat.FormattedText row : font.getSplitter().splitLines(clean.toString(), boxWidth - 16, net.minecraft.network.chat.Style.EMPTY)) {
            rows.add(row.getString().strip());
         }

         int letters = 0;
         for (int i = 0; i < rows.size(); i += PAGE_ROWS) {
            String pageText = String.join(" ", rows.subList(i, Math.min(rows.size(), i + PAGE_ROWS)));
            long[] at = new long[pageText.length()];
            long t = 0L;
            float speed = narration ? cps * 1.4F : cps;
            for (int c = 0; c < pageText.length(); c++) {
               char ch = pageText.charAt(c);
               if (!Character.isWhitespace(ch)) {
                  t += waits.getOrDefault(letters, 0);
                  letters++;
               }

               at[c] = t;
               t += (long)(1000.0F / speed) + pauseAfter(pageText, c);
            }

            pages.add(new Page(pageText, face, narration, at));
         }
      }

      if (pages.isEmpty()) {
         pages.add(new Page("", startFace, false, new long[0]));
      }

      page = 0;
      openPage();
   }

   static int parse(String number) {
      try {
         return Integer.parseInt(number.strip());
      } catch (NumberFormatException e) {
         return 0;
      }
   }

   /// The breath after letter `c` (ms): a comma a little, a full stop / ! / ? more, each dot of "..." a bit.
   static long pauseAfter(String s, int c) {
      char ch = s.charAt(c);
      boolean end = c + 1 >= s.length() || Character.isWhitespace(s.charAt(c + 1));
      if (ch == '.' && (c + 1 < s.length() && s.charAt(c + 1) == '.' || c > 0 && s.charAt(c - 1) == '.')) {
         return 150L;
      }

      if (!end) {
         return 0L;
      }

      return switch (ch) {
         case ',', ';', ':' -> 110L;
         case '.', '!', '?' -> 260L;
         default -> 0L;
      };
   }

   /// Shows box [#page]: its text, her face while it types.
   static void openPage() {
      Page current = pages.get(page);
      text = current.text().isEmpty() ? " " : current.text();
      shownAt = System.currentTimeMillis();
      blipped = 0;
      armedAt = 0L;
      selected = 0;
      long typing = current.at().length == 0 ? 0L : current.at()[current.at().length - 1];
      com.goonercraft.client.model.GirlFaces.talk(girl, current.face(), current.narration() ? 0L : typing);
   }

   static Page current() {
      return pages == null || pages.isEmpty() ? null : pages.get(Math.min(page, pages.size() - 1));
   }

   /// Letters of the box showing now that have typed out.
   static int typed() {
      Page current = current();
      if (current == null) {
         return 0;
      }

      long elapsed = System.currentTimeMillis() - shownAt;
      int n = 0;
      while (n < current.at().length && current.at()[n] <= elapsed) {
         n++;
      }

      return Math.min(n, text.length());
   }

   static boolean typedOut() {
      return typed() >= text.length();
   }

   /// Draws the box at the bottom of the screen (if she is talking) - and blips while it types. Once her last box has
   /// typed out, her choices show inside it like Undertale's: white text, the marked one yellow with a red heart before
   /// it; the mouse over a choice marks it ([#hover]).
   public static void draw(GuiGraphicsExtractor g, int girlId, int width, int height, int mouseX, int mouseY) {
      if (!showing(girlId)) {
         return;
      }

      Font font = Minecraft.getInstance().font;
      if (pages == null) {
         paginate(boxWidth(width));
      }

      Page current = current();
      int[] box = box(width, height);
      int x = box[0];
      int y = box[1];
      int w = box[2];
      int h = box[3];
      g.fill(x - 3, y - 3, x + w + 3, y + h + 3, 0xFFFFFFFF);
      g.fill(x, y, x + w, y + h, 0xFF000000);
      g.text(font, name, x + 6, y - 13, 0xFFFFFFFF, true);
      int shown = typed();
      int lineY = y + 8;
      Component typedText = Component.literal(text.substring(0, shown));
      if (current != null && current.narration()) {
         typedText = typedText.copy().withStyle(ChatFormatting.ITALIC);
      }

      for (FormattedCharSequence row : font.split(typedText, w - 16)) {
         g.text(font, row, x + 8, lineY, current != null && current.narration() ? 0xFFA8A8A8 : 0xFFFFFFFF, false);
         lineY += 10;
      }

      boolean done = shown >= text.length();
      if (done && shown().isEmpty() && System.currentTimeMillis() / 400L % 2L == 0L) {   // more? press on
         g.text(font, "▼", x + w - 12, y + h - 10, 0xFFFFFFFF, false);
      }

      if (done && !shown().isEmpty()) {
         if (armedAt == 0L) {
            armedAt = System.currentTimeMillis() + ARM_MS;
         }

         hover(width, height, mouseX, mouseY);
         for (int i = 0; i < choices.size(); i++) {
            int[] at = choiceAt(i, width, height);
            boolean marked = i == selected;
            if (marked) {
               heart(g, at[0], at[1] + 1);
            }

            String label = fitted(i, x + w - 6 - at[0] - HEART);
            g.text(font, label, at[0] + HEART, at[1], marked ? 0xFFFFFF00 : 0xFFFFFFFF, false);
            if (!label.equals(choices.get(i)) && mouseX >= at[0] && mouseX < x + w && mouseY >= at[1] - 2 && mouseY < at[1] + 11) {   // cut: the whole of it
               g.setTooltipForNextFrame(font, Component.literal(choices.get(i)), mouseX, mouseY);
            }
         }
      }

      if (current != null && !current.narration() && shown > blipped && shown < text.length() && shown / 2 > blipped / 2) {   // her voice every second letter
         blipped = shown;
         char letter = text.charAt(shown - 1);
         if (Character.isLetterOrDigit(letter)) {
            blip(letter);
         }
      }
   }

   /// Whether her choices take a press yet ([#ARM_MS] after they showed).
   static boolean armed() {
      return armedAt != 0L && System.currentTimeMillis() >= armedAt;
   }

   /// Space before a choice's text for the heart, and the height of a row of choices.
   static final int HEART = 12;
   static final int CHOICE_ROW = 13;

   /// Her box (x, y, width, height): at the bottom, as tall as her words plus her choices.
   static int[] box(int width, int height) {
      Font font = Minecraft.getInstance().font;
      int w = boxWidth(width);
      int room = width - LEFT - RIGHT;
      int x = room >= w ? LEFT + (room - w) / 2 : (width - w) / 2;
      int lines = font.split(Component.literal(text), w - 16).size();
      int h = 16 + Math.max(2, lines) * 10 + (shown().isEmpty() ? 0 : 6 + choiceRows(w) * CHOICE_ROW);
      return new int[]{x, height - h - 8, w, h};
   }

   /// Two columns when every choice fits half the box (Undertale's FIGHT / ACT grid), else one per row.
   static boolean twoColumns(int boxWidth) {
      if (shown().size() < 2) {
         return false;
      }

      Font font = Minecraft.getInstance().font;
      for (String choice : choices) {
         if (font.width(choice) + HEART > (boxWidth - 16) / 2 - 6) {
            return false;
         }
      }

      return true;
   }

   /// Choice `i` cut to `room` pixels ("..." at the end) so it never runs out of the box.
   static String fitted(int i, int room) {
      Font font = Minecraft.getInstance().font;
      String choice = choices.get(i);
      if (font.width(choice) <= room) {
         return choice;
      }

      return font.plainSubstrByWidth(choice, Math.max(0, room - font.width("..."))).stripTrailing() + "...";
   }

   static int choiceRows(int boxWidth) {
      return twoColumns(boxWidth) ? (choices.size() + 1) / 2 : choices.size();
   }

   /// Where choice `i` starts (its heart): under her words, in the box.
   static int[] choiceAt(int i, int width, int height) {
      int[] box = box(width, height);
      int top = box[1] + box[3] - 4 - choiceRows(box[2]) * CHOICE_ROW;
      if (twoColumns(box[2])) {
         return new int[]{box[0] + 10 + i % 2 * ((box[2] - 16) / 2), top + i / 2 * CHOICE_ROW};
      }

      return new int[]{box[0] + 10, top + i * CHOICE_ROW};
   }

   /// The choice under the mouse, or -1.
   static int choiceUnder(int width, int height, double mouseX, double mouseY) {
      if (shown().isEmpty() || !typedOut()) {
         return -1;
      }

      Font font = Minecraft.getInstance().font;
      for (int i = 0; i < choices.size(); i++) {
         int[] at = choiceAt(i, width, height);
         int[] box = box(width, height);
         if (mouseX >= at[0] - 2 && mouseX < Math.min(at[0] + HEART + font.width(choices.get(i)) + 2, box[0] + box[2]) && mouseY >= at[1] - 2 && mouseY < at[1] + 11) {
            return i;
         }
      }

      return -1;
   }

   private static double lastMouseX = -1;
   private static double lastMouseY = -1;

   /// The mouse moved onto a choice: the heart goes there (with the move sound). Only when the mouse moves, so the keys
   /// can mark too.
   static void hover(int width, int height, int mouseX, int mouseY) {
      if (mouseX == lastMouseX && mouseY == lastMouseY) {
         return;
      }

      lastMouseX = mouseX;
      lastMouseY = mouseY;
      int under = choiceUnder(width, height, mouseX, mouseY);
      if (under >= 0 && under != selected) {
         selected = under;
         moveSound();
      }
   }

   /// A left click: on a choice picks it, elsewhere on her box goes on ([#advance]) - true; off the box nothing (false).
   public static boolean click(int girlId, int width, int height, double mouseX, double mouseY) {
      if (!showing(girlId)) {
         return false;
      }

      int under = choiceUnder(width, height, mouseX, mouseY);
      if (under < 0) {
         int[] box = box(width, height);
         if (mouseX >= box[0] - 3 && mouseX < box[0] + box[2] + 3 && mouseY >= box[1] - 14 && mouseY < box[1] + box[3] + 3) {
            advance(girlId);
            return true;
         }

         return false;
      }

      if (armed()) {
         selected = under;
         com.goonercraft.client.compat.PortGuiDraw.playClickSound();
         choose(FIRST_ID + under);
      }

      return true;
   }

   /// Undertale's soul: a small red pixel heart (7 x 6) at x, y.
   static void heart(GuiGraphicsExtractor g, int x, int y) {
      int red = 0xFFFF0000;
      g.fill(x + 1, y, x + 3, y + 1, red);
      g.fill(x + 4, y, x + 6, y + 1, red);
      g.fill(x, y + 1, x + 7, y + 3, red);
      g.fill(x + 1, y + 3, x + 6, y + 4, red);
      g.fill(x + 2, y + 4, x + 5, y + 5, red);
      g.fill(x + 3, y + 5, x + 4, y + 6, red);
   }

   static void moveSound() {
      Minecraft mc = Minecraft.getInstance();
      if (mc.player != null) {
         mc.player.playSound(SoundEvents.NOTE_BLOCK_HAT.value(), 0.3F, 1.2F);
      }
   }

   /// A syllable of her own voice (`blip.<her type>`, cut from her voice lines by tools/make_voice_blips.py), at her
   /// pitch, wandering a little with the letter, vowels a bit higher; girls without one get a soft click.
   static void blip(char letter) {
      blip(girl, letter);
   }

   /// [#blip(char)] in the voice of the girl with this entity id.
   static void blip(int girl, char letter) {
      Minecraft mc = Minecraft.getInstance();
      if (mc.level == null || mc.player == null || !com.goonercraft.ClientConfig.VOICE_BLIPS.get()) {
         return;
      }

      float wander = 0.94F + 0.03F * (Character.toLowerCase(letter) % 5) + ("aeiouAEIOU".indexOf(letter) >= 0 ? 0.05F : 0.0F);
      float tone = wander * pitch;
      net.minecraft.world.entity.Entity speaker = mc.level.getEntity(girl);
      if (speaker != null) {
         net.minecraft.resources.Identifier voice = net.minecraft.resources.Identifier.fromNamespaceAndPath("goonercraft",
            "blip." + net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE.getKey(speaker.getType()).getPath());
         if (mc.getSoundManager().getSoundEvent(voice) != null) {
            mc.getSoundManager().play(net.minecraft.client.resources.sounds.SimpleSoundInstance.forUI(
               net.minecraft.sounds.SoundEvent.createVariableRangeEvent(voice), tone, 0.35F));
            return;
         }
      }

      mc.player.playSound(SoundEvents.NOTE_BLOCK_HAT.value(), 0.15F, 1.5F + tone * 0.2F);
   }

   /// Enter / Space / a click on the box: finish typing, else the next box, else pick the marked choice (once they
   /// take a press), else put the box away. False when she isn't talking (the key is someone else's).
   public static boolean advance(int girlId) {
      if (!showing(girlId)) {
         return false;
      }

      if (pages == null) {
         return true;   // not drawn yet
      }

      if (!typedOut()) {
         skip();
      } else if (!lastPage()) {   // her next box
         page++;
         openPage();
      } else if (!choices.isEmpty()) {
         if (armed()) {
            com.goonercraft.client.compat.PortGuiDraw.playClickSound();
            choose(FIRST_ID + selected);
         }
      } else {
         text = "";
      }

      return true;
   }

   /// Arrows / W S (A D side by side): moves the mark over her choices. False when there is nothing to mark.
   public static boolean move(int girlId, int by) {
      if (!showing(girlId) || shown().size() < 2 || !typedOut()) {
         return false;
      }

      selected = Math.floorMod(selected + by, choices.size());
      moveSound();
      return true;
   }

   /// Her menu's gear panel takes the left [#LEFT] pixels, its service buttons the right [#RIGHT].
   static final int LEFT = 64;
   static final int RIGHT = 132;

   /// The whole gap between her menu's gear panel (left) and its service buttons (right), never over either (at least
   /// 160 on a small screen, at most 380).
   static int boxWidth(int width) {
      return Math.max(160, Math.min(380, width - LEFT - RIGHT));
   }

   /// A choice was picked.
   public static void choose(int buttonId) {
      int index = buttonId - FIRST_ID;
      if (girl >= 0 && index >= 0 && index < choices.size() && localChoice != null) {
         java.util.function.IntConsumer chosen = localChoice;
         localChoice = null;
         choices = List.of();
         selected = 0;
         chosen.accept(index);
         return;
      }

      if (girl >= 0 && index >= 0 && index < choices.size()) {
         PacketHandler.networkWrapper.sendToServer(new DialogueChoicePacket(girl, line, index));
         choices = List.of();   // until her answer comes
         selected = 0;
      }
   }

   /// Skips the typing (a click on the box).
   public static void skip() {
      shownAt = 0L;
   }
}
