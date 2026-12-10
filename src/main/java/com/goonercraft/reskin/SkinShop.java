package com.goonercraft.reskin;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.UUID;

/// The villager women's skin trade: which of the player's reskin packs a woman sells, how rare each one is and what it
/// costs. Nothing is shipped or redistributed - a woman only ever sells packs from the player's own reskin folder
/// ([ReskinManager#scan]); the stock is rolled on the client from that list, the server charges the price
/// ([com.goonercraft.networking.BuySkinPacket]).
///
/// **Rarity** (from the pack's contents, [#tier]): how detailed its model is - the size of its geo files, which grows with
/// the number of cubes - one tier per [#DETAIL_STEP] bytes (a texture-only pack is common), one tier more when it brings
/// its own voice (sounds); 0 common, 1 uncommon, 2 rare, 3 legendary. Nearly every community pack ships a model and
/// animations, so their presence alone says nothing.
///
/// | tier | price (emeralds) |
/// |---|---|
/// | common | 8 |
/// | uncommon | 16 |
/// | rare | 28 |
/// | legendary | 48 |
///
/// Skins always cost that, married or not (marriage only doubles her services). One thing is never explained in game:
/// after the player has bought a service from her, she sells her skins at half price ([#DISCOUNT_TICKS], one in-game
/// day from the end of that scene; it does not stack). Her panel shows it like a vanilla trade: the old price struck
/// through in red, then the new one.
///
/// **Stock**: each woman sells [#MIN_STOCK]-[#MAX_STOCK] packs (fewer if the folder has fewer), rolled from her UUID
/// and the current restock period ([#RESTOCK_TICKS], three in-game days) - so not every villager sells everything, and
/// her shelf changes every three days. Every woman rolls from all the packs, whatever her biome, each as likely as the
/// next; a pack added to the folder or to the mod is in the next roll.
public final class SkinShop {
   public static final String[] TIERS = {"common", "uncommon", "rare", "legendary"};
   public static final int[] PRICES = {8, 16, 28, 48};
   public static final long DETAIL_STEP = 2_000_000L;
   public static final int MIN_STOCK = 3;
   public static final int MAX_STOCK = 5;
   public static final long RESTOCK_TICKS = 3 * 24000L;
   public static final long DISCOUNT_TICKS = 24000L;

   private SkinShop() {
   }

   /// The pack's rarity tier (0-3), see the class comment.
   public static int tier(ReskinEntry entry) {
      long geo = 0L;
      boolean sounds = false;
      for (ReskinEntry.FileInfo file : entry.files) {
         String name = file.name.toLowerCase(Locale.ROOT);
         if (name.endsWith(".geo.json") || name.contains("/geo/") && name.endsWith(".json")) {
            geo += file.size;
         } else if (name.endsWith(".ogg")) {
            sounds = true;
         }
      }

      int tier = (int)Math.min(3L, geo / DETAIL_STEP) + (sounds ? 1 : 0);
      return Math.min(TIERS.length - 1, tier);
   }

   /// Emeralds for a pack of this tier, halved (rounded up) while her after-service discount runs.
   public static int price(int tier, boolean discounted) {
      int price = PRICES[Math.max(0, Math.min(PRICES.length - 1, tier))];
      return discounted ? (price + 1) / 2 : price;
   }

   /// The restock period at this world time: her stock is the same within one period.
   public static long period(long gameTime) {
      return Math.max(0L, gameTime) / RESTOCK_TICKS;
   }

   /// What a woman sells right now: [#MIN_STOCK]-[#MAX_STOCK] packs from `packs` (packs that dress a girl - a target
   /// girl and a texture or model), the same for the same woman, period and folder.
   public static List<ReskinEntry> stock(List<ReskinEntry> packs, UUID woman, long period) {
      List<ReskinEntry> pool = new ArrayList<>();
      for (ReskinEntry pack : packs) {
         SkinCatalog.Entry ours = SkinCatalog.get(pack.displayName);
         if ((ours == null || ours.sold()) && pack.error == null && !pack.girls.isEmpty() && (pack.hasTexture || pack.hasGeo)) {
            pool.add(pack);
         }
      }

      pool.sort(Comparator.comparing(pack -> pack.displayName.toLowerCase(Locale.ROOT)));
      Random random = new Random(woman.getMostSignificantBits() ^ woman.getLeastSignificantBits() * 31L + period * 0x9E3779B97F4A7C15L);
      int count = Math.min(pool.size(), MIN_STOCK + random.nextInt(MAX_STOCK - MIN_STOCK + 1));
      List<ReskinEntry> stock = new ArrayList<>();
      while (stock.size() < count) {
         stock.add(pool.remove(random.nextInt(pool.size())));
      }

      return stock;
   }

   /// The pack id a skin item stores: the archive's file name (unique within the player's folder).
   public static String packId(ReskinEntry pack) {
      return pack.displayName;
   }

   /// Who made the pack, for the credit line ("" when unknown or not one of ours).
   public static String author(ReskinEntry pack) {
      SkinCatalog.Entry ours = SkinCatalog.get(pack.displayName);
      return ours == null ? "" : ours.author();
   }

   /// A readable pack name: the file name without its extension and the "(1.2)" style version prefix.
   public static String displayName(ReskinEntry pack) {
      return displayName(pack.displayName);
   }

   /// The same from a pack id ([#packId]), for the server side that has no pack loaded.
   public static String displayName(String id) {
      SkinCatalog.Entry ours = SkinCatalog.get(id);
      if (ours != null) {
         return ours.name();
      }

      String name = id.replaceFirst("(?i)\\.(zip|rar)$", "");
      return name.replaceFirst("^\\([^)]*\\)\\s*", "").trim();
   }
}
