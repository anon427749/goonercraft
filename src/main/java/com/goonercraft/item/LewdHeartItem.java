package com.goonercraft.item;

import com.goonercraft.PortRegistries;
import java.util.LinkedHashMap;
import java.util.Map;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Rarity;

/// The LewdHearts (STORY.md): the spark a girl gives once she trusts him completely, one item per girl
/// (`lewd_heart_<girl>`, her own heart picture in her colour, drawn by `tools/story_item_art.py`), and
/// the Ember Lighter crafted from five of them (`data/goonercraft/recipe/lewd_lighter.json`): a flint and steel whose fire
/// the portal seal can't refuse ([com.goonercraft.story.Story]). Hearts also craft ender pearls with blaze
/// powder (`ender_pearl_from_lewd_heart.json`, tag `#goonercraft:lewd_hearts`).
public final class LewdHeartItem {
   /// The girls with a heart, in recipe order: the four story girls, then the bond girls (their type's
   /// [com.goonercraft.girl.GirlType#heart]).
   public static final String[] GIRLS = com.goonercraft.girl.GirlTypes.heartGirls().toArray(String[]::new);
   /// Her heart by scene folder, filled as the items register.
   public static final Map<String, Item> HEARTS = new LinkedHashMap<>();
   public static Item LEWD_LIGHTER;

   private LewdHeartItem() {
   }

   public static void register() {
      for (String girl : GIRLS) {
         PortRegistries.ITEMS.registerItem("lewd_heart_" + girl, p -> {
            Item heart = new Item(p.stacksTo(16).rarity(Rarity.RARE));
            HEARTS.put(girl, heart);
            return heart;
         });
      }

      PortRegistries.ITEMS.registerItem("lewd_lighter", p -> LEWD_LIGHTER = new LewdLighterItem(p.durability(64).rarity(Rarity.EPIC)));
      // what the eye of ender recipe makes until Galath opens his eyes (data/minecraft/recipe/ender_eye.json, Story#awakenEyes)
      PortRegistries.ITEMS.registerItem("sealed_ender_eye", p -> SEALED_EYE = new Item(p.rarity(Rarity.UNCOMMON)));
   }

   /// The Sealed Eye of Ender: an eye of ender with Amalyth's seal on it, blind until Galath opens it.
   public static Item SEALED_EYE;
}
