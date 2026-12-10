package com.goonercraft.character;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.goonercraft.progress.PlayerProgress;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

/// One character, read from `data/<namespace>/characters/<entity id>.json` ([CharacterDefinitions]): what the game
/// needs to know about a girl that isn't animation or AI - her name, size, animation set, index page and the price and
/// unlock rules of each of her services (scenes).
///
/// Example (`data/goonercraft/characters/snow_girl.json`):
/// ```json
/// { "name": "character.snow_girl.name", "scale": 1.6, "animation_group": "snow",
///   "index": {"description": "character.snow_girl.description", "location": "character.snow_girl.location", "chapter": 1},
///   "services": {
///     "goonercraft:snow_girl/anal": {"price": {"item": "minecraft:emerald", "count": 3}},
///     "goonercraft:snow_girl/spoon": {"price": {"item": "minecraft:emerald", "count": 2}, "requires": {"reputation": 1}} } }
/// ```
/// Spawning stays in NeoForge biome modifier files (`data/goonercraft/neoforge/biome_modifier/`).
public final class CharacterDefinition {
   /// e.g. `goonercraft:snow_girl`; the path is the girl's entity id path.
   public final Identifier id;
   /// Lang key (or a plain name).
   public final String name;
   public final float scale;
   /// `snow` for `animation.snow.*` (default: the entity id path).
   public final String animationGroup;
   /// Index page lang keys (shown by the index, roadmap 2): what she is, where to find her. May be null.
   public final String description;
   public final String location;
   /// Index chapter she belongs to (1 overworld, 2 Nether, 3 End; default 1) and whether she is a boss (listed under
   /// the bosses instead, roadmap 2).
   public final int chapter;
   public final boolean boss;
   /// Place in her chapter's list: the order you meet them in the story (lower first, default 100).
   public final int order;
   /// Dialogue tree id (roadmap 3), null until dialogue exists.
   public final String dialogue;
   /// She can get pregnant (her model has a `pregBelly` bone; [com.goonercraft.entity.Pregnancy]).
   public final boolean babies;
   /// Chance per load that she gets pregnant ([com.goonercraft.entity.Pregnancy]; default 0.25).
   public final float fertility;
   /// Her canal is deep: the shaft doesn't reach her cervix, so after a load inside more of it runs out when he pulls out
   /// (Ellie, Allie, Galath, the blaze girl; `client.CumLeak`).
   public final boolean deep;
   /// Scene id (`goonercraft:snow_girl/anal`) -> its price / unlock rules. Scenes without an entry are free and open.
   public final Map<String, Service> services;
   /// `bond_gates`: the bond level an action of her menu (`action.names.*`) needs before she can offer it; such an
   /// action is `???` in her menu until a line of hers opens it ([com.goonercraft.progress.Bond#allows]).
   public final Map<String, Integer> bondGates;
   public final String json;

   CharacterDefinition(Identifier id, JsonObject root, String json) {
      this.id = id;
      this.json = json;
      this.name = string(root, "name", id.getPath());
      this.scale = root.has("scale") ? root.get("scale").getAsFloat() : 1.0F;
      this.animationGroup = string(root, "animation_group", id.getPath());
      JsonObject index = root.has("index") ? root.getAsJsonObject("index") : new JsonObject();
      this.description = string(index, "description", null);
      this.location = string(index, "location", null);
      this.order = index.has("order") ? index.get("order").getAsInt() : 100;
      this.chapter = index.has("chapter") ? index.get("chapter").getAsInt() : 1;
      this.boss = index.has("boss") && index.get("boss").getAsBoolean();
      this.dialogue = string(root, "dialogue", null);
      this.babies = root.has("babies") && root.get("babies").getAsBoolean();
      this.fertility = root.has("fertility") ? root.get("fertility").getAsFloat() : 0.25F;
      this.deep = root.has("deep") && root.get("deep").getAsBoolean();
      Map<String, Service> services = new LinkedHashMap<>();
      if (root.has("services")) {
         for (Map.Entry<String, JsonElement> entry : root.getAsJsonObject("services").entrySet()) {
            if (Identifier.tryParse(entry.getKey()) == null) {
               throw new IllegalArgumentException("service '" + entry.getKey() + "' is not a scene id (namespace:girl/scene)");
            }

            services.put(entry.getKey(), new Service(entry.getKey(), entry.getValue().getAsJsonObject()));
         }
      }

      this.services = Collections.unmodifiableMap(services);
      Map<String, Integer> gates = new LinkedHashMap<>();
      if (root.has("bond_gates")) {
         for (Map.Entry<String, JsonElement> entry : root.getAsJsonObject("bond_gates").entrySet()) {
            gates.put(entry.getKey(), entry.getValue().getAsInt());
         }
      }

      this.bondGates = Collections.unmodifiableMap(gates);
   }

   /// The rules of a scene, or [Service#FREE].
   public Service service(String sceneId) {
      return this.services.getOrDefault(sceneId, Service.FREE);
   }

   static String string(JsonObject object, String key, String fallback) {
      return object.has(key) && !object.get(key).isJsonNull() ? object.get(key).getAsString() : fallback;
   }

   /// Price and unlock rules of one service.
   /// - `price`: `{"item": "<item id>", "count": n}` - taken when the player picks it (the horny potion pays instead).
   /// - `requires`: `{"reputation": n}` (reputation with her at least n), `{"unlocked": true}` (unlocked for the
   ///   player by a quest / dialogue: [PlayerProgress#isUnlocked] with the scene id) and/or `{"master": true}` (only
   ///   for the player she belongs to). Until then it's not in her menu.
   ///   `{"holding": "<item id>"}`: he must hold that item (either hand); until he does the scene shows in her menu
   ///   greyed out with the reason, like Ellie's horny lock (the kobold's mating press and the dragon staff).
   public static final class Service {
      public static final Service FREE = new Service();
      public final String scene;
      public final Item priceItem;
      public final int priceCount;
      public final int reputation;
      public final boolean needsUnlock;
      public final boolean needsMaster;
      /// The item he must hold to pick it (`requires.holding`), or null.
      public final Item holding;

      private Service() {
         this.scene = null;
         this.priceItem = null;
         this.priceCount = 0;
         this.reputation = 0;
         this.needsUnlock = false;
         this.needsMaster = false;
         this.holding = null;
      }

      Service(String scene, JsonObject object) {
         this.scene = scene;
         if (object.has("price")) {
            JsonObject price = object.getAsJsonObject("price");
            Identifier item = Identifier.tryParse(string(price, "item", ""));
            if (item == null || !BuiltInRegistries.ITEM.containsKey(item)) {
               throw new IllegalArgumentException("service '" + scene + "': unknown price item '" + string(price, "item", "") + "'");
            }

            this.priceItem = BuiltInRegistries.ITEM.getValue(item);
            this.priceCount = price.has("count") ? price.get("count").getAsInt() : 1;
         } else {
            this.priceItem = null;
            this.priceCount = 0;
         }

         JsonObject requires = object.has("requires") ? object.getAsJsonObject("requires") : new JsonObject();
         this.reputation = requires.has("reputation") ? requires.get("reputation").getAsInt() : 0;
         this.needsUnlock = requires.has("unlocked") && requires.get("unlocked").getAsBoolean();
         this.needsMaster = requires.has("master") && requires.get("master").getAsBoolean();
         Identifier held = requires.has("holding") ? Identifier.tryParse(requires.get("holding").getAsString()) : null;
         if (requires.has("holding") && (held == null || !BuiltInRegistries.ITEM.containsKey(held))) {
            throw new IllegalArgumentException("service '" + scene + "': unknown holding item '" + requires.get("holding").getAsString() + "'");
         }

         this.holding = held == null ? null : BuiltInRegistries.ITEM.getValue(held);
      }

      /// Whether he holds what it needs (always true without `holding`).
      public boolean heldBy(net.minecraft.world.entity.player.Player player) {
         return this.holding == null || player.getMainHandItem().is(this.holding) || player.getOffhandItem().is(this.holding);
      }

      /// The price as a stack for the menu, or null if free.
      public ItemStack price() {
         return this.priceItem == null ? null : new ItemStack(this.priceItem, this.priceCount);
      }

      /// Whether the player may book it (reputation with `girl` and unlocks; `master` is checked by the girl).
      public boolean availableTo(PlayerProgress progress, String girl) {
         return progress.reputationWith(girl) >= this.reputation && (!this.needsUnlock || progress.isUnlocked(this.scene));
      }
   }
}
