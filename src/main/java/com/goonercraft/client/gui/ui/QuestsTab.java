package com.goonercraft.client.gui.ui;

import com.goonercraft.progress.PlayerProgress;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;

/// The quest log (roadmap 2): the player's quests from [PlayerProgress#quests] - active ones first, then the done
/// ones - and the selected quest's page with its current step. "Track" puts a quest on the HUD ([QuestTrackerHud]).
///
/// Quest texts are lang keys made from the quest id (`goonercraft:intro` -> `quest.goonercraft.intro`, `.desc`,
/// `.step.<state>`); a missing key falls back to the id / state in words, so a quest shows even before it has texts.
public class QuestsTab extends UiTab {
   private static final int LIST_WIDTH = 124;
   private String selected;

   @Override
   public Component title() {
      return Component.translatable("goonercraft.ui.quests");
   }

   @Override
   public String icon() {
      return "quests";   // a scroll with a tick
   }

   static Map<String, String> quests() {
      Minecraft mc = Minecraft.getInstance();
      return mc.player == null ? Map.of() : PlayerProgress.of(mc.player).quests();
   }

   static boolean done(String state) {
      return "done".equals(state);
   }

   /// The quest's title (`quest.<ns>.<path>`, else its id in words).
   public static String title(String quest) {
      String key = "quest." + quest.replace(':', '.').replace('/', '.');
      return net.minecraft.locale.Language.getInstance().has(key) ? I18n.get(key) : words(quest.substring(quest.indexOf(':') + 1));
   }

   /// What to do now (`quest.<id>.step.<state>`, else `quest.<id>.desc` while just active).
   public static String objective(String quest, String state) {
      String key = "quest." + quest.replace(':', '.').replace('/', '.');
      if (done(state)) {
         return I18n.get("goonercraft.ui.quests.done");
      }

      if (net.minecraft.locale.Language.getInstance().has(key + ".step." + state)) {
         return I18n.get(key + ".step." + state);
      }

      if (net.minecraft.locale.Language.getInstance().has(key + ".desc")) {
         return I18n.get(key + ".desc");
      }

      return "active".equals(state) ? I18n.get("goonercraft.ui.quests.active") : words(state);
   }

   private static String words(String id) {
      String text = id.replace('_', ' ').replace('/', ' ');
      return text.isEmpty() ? text : Character.toUpperCase(text.charAt(0)) + text.substring(1);
   }

   private List<String> ordered() {
      List<String> list = new ArrayList<>();
      quests().forEach((id, state) -> {
         if (!done(state)) {
            list.add(id);
         }
      });
      quests().forEach((id, state) -> {
         if (done(state)) {
            list.add(id);
         }
      });
      return list;
   }

   @Override
   public void init(UiWindowScreen screen, int x, int y, int w, int h) {
      super.init(screen, x, y, w, h);
      List<String> list = this.ordered();
      if (this.selected == null || !list.contains(this.selected)) {
         this.selected = QuestTrackerHud.tracked() != null ? QuestTrackerHud.tracked() : list.isEmpty() ? null : list.get(0);
      }

      if (this.selected != null && !done(quests().get(this.selected))) {
         boolean tracking = this.selected.equals(QuestTrackerHud.tracked());
         int bw = 70;
         screen.add(new UiButton(x + w - bw, y + h - 16, bw, 16,
            Component.translatable(tracking ? "goonercraft.ui.quests.untrack" : "goonercraft.ui.quests.track"), () -> {
               QuestTrackerHud.track(tracking ? "" : this.selected);
               UiSounds.click();
               screen.showTab(1);
            }).style(tracking ? UiButton.Style.NORMAL : UiButton.Style.PRIMARY));
      }
   }

   @Override
   public void render(GuiGraphicsExtractor g, int mouseX, int mouseY, float a) {
      UiDraw.well(g, this.x, this.y, LIST_WIDTH, this.h);
      List<String> list = this.ordered();
      int px = this.x + LIST_WIDTH + UiTheme.PAD;
      int pw = this.w - LIST_WIDTH - UiTheme.PAD;
      if (list.isEmpty()) {
         UiDraw.text(g, I18n.get("goonercraft.ui.quests.none"), this.x + 6, this.y + 6, UiTheme.DISABLED);
         int ty = this.y + 2;
         UiDraw.text(g, I18n.get("goonercraft.ui.quests"), px, ty, UiTheme.ACCENT_HI);
         ty += 14;
         for (FormattedCharSequence line : UiDraw.font().split(Component.translatable("goonercraft.ui.quests.none_hint"), pw)) {
            g.text(UiDraw.font(), line, px, ty, UiTheme.MUTED, true);
            ty += 10;
         }

         return;
      }

      int ry = this.y + 1;
      boolean doneHeader = false;
      UiDraw.text(g, I18n.get("goonercraft.ui.quests.active_header"), this.x + 5, ry + 3, UiTheme.MUTED);
      ry += UiTheme.ROW_HEIGHT;
      for (String quest : list) {
         String state = quests().get(quest);
         if (done(state) && !doneHeader) {
            doneHeader = true;
            UiDraw.text(g, I18n.get("goonercraft.ui.quests.done_header"), this.x + 5, ry + 3, UiTheme.MUTED);
            ry += UiTheme.ROW_HEIGHT;
         }

         if (ry + UiTheme.ROW_HEIGHT > this.y + this.h) {
            break;
         }

         boolean hovered = inside(mouseX, mouseY, this.x + 1, ry, LIST_WIDTH - 2, UiTheme.ROW_HEIGHT);
         boolean isSelected = quest.equals(this.selected);
         if (hovered || isSelected) {
            UiDraw.row(g, this.x + 1, ry, LIST_WIDTH - 2, UiTheme.ROW_HEIGHT - 1, isSelected);
         }

         String marker = quest.equals(QuestTrackerHud.tracked()) ? "> " : "";
         net.minecraft.world.item.ItemStack icon = QuestGoals.icon(quest);
         int tx = this.x + 7;
         if (!icon.isEmpty()) {
            smallItem(g, icon, tx - 2, ry + 1);
            tx += 11;
         }

         String text = UiDraw.font().plainSubstrByWidth(marker + title(quest), LIST_WIDTH - 14 - (tx - this.x - 7));
         UiDraw.text(g, text, tx, ry + 3, done(state) ? UiTheme.DISABLED : UiTheme.TEXT);
         ry += UiTheme.ROW_HEIGHT;
      }

      if (this.selected == null) {
         return;
      }

      String state = quests().getOrDefault(this.selected, "active");
      int ty = this.y + 2;
      net.minecraft.world.item.ItemStack icon = QuestGoals.icon(this.selected);
      int titleX = px;
      if (!icon.isEmpty()) {
         g.item(icon, px, ty - 4);
         titleX += 20;
      }

      UiDraw.text(g, title(this.selected), titleX, ty, done(state) ? UiTheme.GOOD : UiTheme.ACCENT_HI);
      ty += 14;
      UiDraw.text(g, I18n.get("goonercraft.ui.quests.now"), px, ty, UiTheme.MUTED);
      ty += 11;
      for (FormattedCharSequence line : UiDraw.font().split(Component.literal(objective(this.selected, state)), pw)) {
         g.text(UiDraw.font(), line, px, ty, UiTheme.TEXT, true);
         ty += 10;
      }

      // what to bring, with how many he has
      ty += 6;
      for (QuestGoals.Goal goal : QuestGoals.goals(this.selected, state)) {
         g.item(goal.icon(), px, ty);
         String name = goal.icon().getHoverName().getString();
         UiDraw.text(g, name, px + 20, ty + 4, UiTheme.TEXT);
         if (goal.count() > 0) {
            String counter = goal.counter();
            UiDraw.text(g, counter, px + pw - UiDraw.font().width(counter) - 2, ty + 4, goal.met() ? UiTheme.GOOD : UiTheme.GOLD);
         }

         ty += 18;
      }
   }

   /// An item at 3/4 size (12 px) at x, y.
   static void smallItem(GuiGraphicsExtractor g, net.minecraft.world.item.ItemStack stack, int x, int y) {
      g.pose().pushMatrix();
      g.pose().translate(x, y);
      g.pose().scale(0.75F, 0.75F);
      g.item(stack, 0, 0);
      g.pose().popMatrix();
   }

   @Override
   public boolean mouseClicked(double mouseX, double mouseY, int button) {
      if (!inside(mouseX, mouseY, this.x + 1, this.y + 1, LIST_WIDTH - 2, this.h - 2)) {
         return false;
      }

      int ry = this.y + 1 + UiTheme.ROW_HEIGHT;
      boolean doneHeader = false;
      for (String quest : this.ordered()) {
         if (done(quests().get(quest)) && !doneHeader) {
            doneHeader = true;
            ry += UiTheme.ROW_HEIGHT;
         }

         if (mouseY >= ry && mouseY < ry + UiTheme.ROW_HEIGHT) {
            if (!quest.equals(this.selected)) {
               this.selected = quest;
               UiSounds.page();
               this.screen.showTab(1);
            }

            return true;
         }

         ry += UiTheme.ROW_HEIGHT;
      }

      return false;
   }
}
