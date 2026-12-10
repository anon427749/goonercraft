package com.goonercraft.client.gui.ui;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.goonercraft.Main;
import java.io.Reader;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/// CLIENT: what a quest's steps ask for, for the quest log and the tracker ([QuestsTab], [QuestTrackerHud]): its icon
/// and, per quest state, the items to bring with how many he has (`1/3`). Read from `assets/goonercraft/quest_goals.json`:
///
/// ```json
/// "goonercraft:jenny_flowers": {"icon": "minecraft:poppy", "steps": {"active": [{"item": "minecraft:poppy", "count": 3}]}}
/// ```
///
/// A goal without an item (`{"icon": ...}`) has no counter, only its icon. Quests without an entry show no icon.
public final class QuestGoals {
   private static final Identifier FILE = Identifier.fromNamespaceAndPath("goonercraft", "quest_goals.json");
   private static Map<String, JsonObject> quests;

   private QuestGoals() {
   }

   /// One thing to bring: the item (its icon), how many, how many he has now; `count` 0 = no counter.
   public record Goal(ItemStack icon, int count, int have) {
      public boolean met() {
         return this.count == 0 || this.have >= this.count;
      }

      public String counter() {
         return Math.min(this.have, this.count) + "/" + this.count;
      }
   }

   private static Map<String, JsonObject> quests() {
      if (quests == null) {
         quests = new HashMap<>();
         try (Reader reader = Minecraft.getInstance().getResourceManager().getResource(FILE).orElseThrow().openAsReader()) {
            for (Map.Entry<String, JsonElement> entry : JsonParser.parseReader(reader).getAsJsonObject().entrySet()) {
               quests.put(entry.getKey(), entry.getValue().getAsJsonObject());
            }
         } catch (Exception e) {
            Main.LOGGER.warn("Quest goals: can't read {}: {}", FILE, e.getMessage());
         }
      }

      return quests;
   }

   /// The quest's icon (empty when it has none).
   public static ItemStack icon(String quest) {
      JsonObject entry = quests().get(quest);
      return entry == null || !entry.has("icon") ? ItemStack.EMPTY : item(entry.get("icon").getAsString(), 1);
   }

   /// What its step `state` asks for, with his counts (empty when nothing is listed, e.g. once done).
   public static List<Goal> goals(String quest, String state) {
      List<Goal> goals = new ArrayList<>();
      JsonObject entry = quests().get(quest);
      JsonObject steps = entry == null || !entry.has("steps") ? null : entry.getAsJsonObject("steps");
      if (steps == null || !steps.has(state)) {
         return goals;
      }

      Minecraft mc = Minecraft.getInstance();
      for (JsonElement element : steps.getAsJsonArray(state)) {
         JsonObject goal = element.getAsJsonObject();
         if (goal.has("item")) {
            ItemStack stack = item(goal.get("item").getAsString(), 1);
            int count = goal.has("count") ? goal.get("count").getAsInt() : 1;
            int have = mc.player == null ? 0 : mc.player.getInventory().countItem(stack.getItem());
            goals.add(new Goal(stack, count, have));
         } else if (goal.has("icon")) {
            goals.add(new Goal(item(goal.get("icon").getAsString(), 1), 0, 0));
         }
      }

      return goals;
   }

   private static ItemStack item(String id, int count) {
      Identifier key = Identifier.tryParse(id);
      return key == null ? ItemStack.EMPTY : new ItemStack(BuiltInRegistries.ITEM.getOptional(key).orElse(Items.BARRIER), count);
   }
}
