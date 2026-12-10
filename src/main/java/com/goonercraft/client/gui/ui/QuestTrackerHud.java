package com.goonercraft.client.gui.ui;

import com.goonercraft.Main;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.network.chat.Component;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderGuiLayerEvent;
import net.neoforged.neoforge.client.gui.VanillaGuiLayers;

/// The current quest on screen (roadmap 2 "tracking one quest on the HUD"): a small panel at the right edge, below
/// the status effect icons - the quest's icon and title, what to do now and what to bring with his count of it ([QuestGoals]). Shows the tracked quest ([#track], from the quest
/// log), else the first active one; nothing while there is none, in a scene (the cum meter has the screen then), with
/// the HUD hidden (F1) or a screen open.
@EventBusSubscriber(modid = Main.MODID, value = Dist.CLIENT)
public final class QuestTrackerHud {
   private static final int WIDTH = 120;
   /// Quest id the player tracks; "" = none chosen (show the first active), null-safe.
   private static String tracked = "";

   private QuestTrackerHud() {
   }

   public static void track(String quest) {
      tracked = quest == null ? "" : quest;
   }

   /// The quest shown: the tracked one while it is still active, else the first active quest (null = none).
   public static String tracked() {
      Map<String, String> quests = QuestsTab.quests();
      if (!tracked.isEmpty() && quests.containsKey(tracked) && !QuestsTab.done(quests.get(tracked))) {
         return tracked;
      }

      return quests.entrySet().stream().filter(entry -> !QuestsTab.done(entry.getValue())).map(Map.Entry::getKey).findFirst().orElse(null);
   }

   @SubscribeEvent
   public static void onRenderLayer(RenderGuiLayerEvent.Post event) {
      if (!event.getName().equals(VanillaGuiLayers.EFFECTS)) {
         return;
      }

      Minecraft mc = Minecraft.getInstance();
      if (mc.player == null || !com.goonercraft.ClientConfig.SHOW_QUEST.get() || mc.gui.hud.isHidden() || mc.gui.screen() != null || SceneControlsHud.inScene(mc)) {
         return;
      }

      String quest = tracked();
      if (quest != null) {
         draw(event.getGuiGraphics(), quest, QuestsTab.quests().get(quest));
      }
   }

   static void draw(GuiGraphicsExtractor g, String quest, String state) {
      int x = g.guiWidth() - WIDTH - 4;
      int y = 54;
      var lines = UiDraw.font().split(Component.literal(QuestsTab.objective(quest, state)), WIDTH - 12);
      var goals = QuestGoals.goals(quest, state);
      int shown = Math.min(goals.isEmpty() ? 3 : 2, lines.size());
      int h = 22 + shown * 10 + goals.size() * 13 + (goals.isEmpty() ? 0 : 2);
      UiDraw.frame(g, x, y, WIDTH, h);
      g.fill(x + 2, y + 2, x + 4, y + h - 2, UiTheme.ACCENT);
      net.minecraft.world.item.ItemStack icon = QuestGoals.icon(quest);
      int tx = x + 7;
      if (!icon.isEmpty()) {
         QuestsTab.smallItem(g, icon, tx - 1, y + 4);
         tx += 13;
      }

      UiDraw.text(g, UiDraw.font().plainSubstrByWidth(QuestsTab.title(quest), WIDTH - 7 - (tx - x)), tx, y + 6, UiTheme.ACCENT_HI);
      int ty = y + 18;
      for (int i = 0; i < shown; i++) {
         FormattedCharSequence line = lines.get(i);
         g.text(UiDraw.font(), line, x + 7, ty, UiTheme.TEXT, true);
         ty += 10;
      }

      // what to bring: icon and his count of it (1/3), green once he has enough
      ty += 2;
      for (QuestGoals.Goal goal : goals) {
         QuestsTab.smallItem(g, goal.icon(), x + 6, ty);
         if (goal.count() > 0) {
            UiDraw.text(g, goal.counter(), x + 21, ty + 2, goal.met() ? UiTheme.GOOD : UiTheme.GOLD);
         }

         ty += 13;
      }
   }
}
