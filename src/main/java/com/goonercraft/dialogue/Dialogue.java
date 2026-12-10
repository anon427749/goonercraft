package com.goonercraft.dialogue;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.goonercraft.Main;
import com.goonercraft.entity.BaseGirlEntity;
import com.goonercraft.entity.Pregnancy;
import com.goonercraft.networking.DialoguePacket;
import com.goonercraft.networking.PacketHandler;
import com.goonercraft.progress.Bond;
import com.goonercraft.progress.PlayerProgress;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.FileToIdConverter;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

/// What the girls say - and what they notice (roadmap 3; the Undertale feel: they remember what you did and see what is
/// going on around them). One data file per girl, `data/<ns>/dialogue/<her scene folder>.json`:
///
/// ```json
/// {"lines": [
///   {"id": "hurt", "priority": 60, "when": {"health_below": 0.4, "bond_min": 1}, "text": "{player}, you're bleeding!",
///    "bond": 1, "choices": [{"text": "It's nothing.", "reply": "brave"}, {"text": "Patch me up?", "bond": 2}]}
/// ]}
/// ```
///
/// Right-clicking her ([#talk]) picks the line she says: of those whose `when` holds, the one with the highest `priority`
/// (ties at random); a line is said once to each player unless `"once": false` (greetings). It shows in the box under her
/// menu ([DialoguePacket]); a choice ([#choose]) applies its effects and may lead to its `reply` line.
///
/// `when` (all must hold): `bond_min` / `bond_max` (his [Bond] level with her), `health_below` (his health, 0..1),
/// `night`, `rain`, `thunder` (booleans), `dimension` (`overworld` / `the_nether` / `the_end`), `away_days_min` (days
/// since he last talked to her, 0 the first time), `girl_nearby` (`true` or an entity id path: another girl within 12
/// blocks), `pregnant` (bool), `memory` ({event: at least n} - [#remember]), `quest` ({id: state, `none` = not started}),
/// `has` (`item*count` in his inventory), `first_meeting` (bool), `holding` (part of the id of what is in his hand:
/// `sword`, `poppy`), `wearing` (part of an armor piece's id: `diamond`, `leather`; `true` = any armor), `biome` (part of
/// the biome id: `desert`, `snowy`), `on_fire`, `sneaking`, `in_water`, `hungry` (booleans), `chance` (0..1, for variety),
/// `opened` / `not_opened` (an action she has / hasn't offered him yet - [Bond#open]), `amount_min` / `amount_max` (of
/// the event she reacts to - [#react]), `said` / `not_said` (a line id of hers he has heard), `time` (`morning`, `day`,
/// `evening`, `night`), `away_days_max`, `quest_active` (bool: any quest of his still running), `bond_points_min`,
/// `talks_min` / `talks_max` (how often he pressed "Talk" with her today, this time included), `following` (bool: she
/// follows someone), `health_girl_below` (her health, 0..1).
///
/// Variety: of the lines that fit equally well, she picks one she hasn't said to him lately (her last ten lines), so
/// talking again and again brings other lines while she has any.
///
/// `choices` can be the name of one of her `choice_sets` (top level of the file, shared lists such as the talk menu
/// every greeting offers), or contain `{"include": "<set>"}`; at most four show. A choice's `reply` can be a list of
/// line ids: the one that fits now is said (highest priority, ties at random; replies repeat unless `"once": true`).
///
/// Lines with `"ambient": true` are not answers to a right-click: she says them on her own when he is close and she
/// can see him ([#bark], every so often - [Awareness]), into his chat.
///
/// Effects (of a line when said, of a choice when picked): `bond` (points, negative ones take), `quest` (`id=state`),
/// `take` / `give` (`item*count`; `take` and `has` also several, comma separated), `forget` (a memory event back to 0, once it has been talked about), `remember` (a memory event +1), `unlock` (she offers him an action
/// of her menu: `strip`, `followme`, `setnewhome`, `garter`). A line's `face` is her expression
/// while she says it (`happy`, `angry`, `sad`, `surprised`, `flirty`, `blush`, `tongue` - client.model.GirlFaces). Choices also take `when`
/// (shown only then) and `reply` (the line that follows). Text: `{player}`, `{name}` (hers), `{other}` (the girl nearby),
/// `{nick}` (what she calls him at their bond level, her `voice.nick` list). Story: effect `story` (flags, comma
/// separated) and conditions `story` / `not_story` ([com.goonercraft.story.Story]).
///
/// Scenes (she leads the talk, he only answers where it matters): `text` can be a list of beats, one box each, said one
/// after the other; a beat may start with `[face:<face>]` (her expression from then on) and hold `[w:<ticks>]` pauses; a
/// beat starting with `*` is narration (grey, no voice: "*She goes back to her arrows.*"). A line without choices may name
/// a `next` line (or a list, like `reply`): its beats and effects follow in the same talk, so branches rejoin in a shared
/// ending. `fresh: true` marks a topic of the day: one a day per girl. Memory: `set` ({flag: value}), `inc` (a flag +1),
/// `gate` (opens bond level n: see the file's `gates`); conditions `flag` ({flag: at least, 0 = not set}), `flag_max`,
/// `days_since` ({line id: at least days since she said it}), `days_known_min` / `days_known_max`.
///
/// The file's top level: `voice` (`cps` letters per second, `pitch` of her blips, `nick` the names she calls him by bond
/// level) and `gates` (bond levels that need a scene: `{"3": true}` = no lover before a line with `"gate": 3` was said).
///
/// More files of hers: `dialogue/<her scene folder>/<anything>.json` add lines (and `choice_sets`) to hers, so new
/// topics don't have to go into one huge file. `dialogue/topics.json` lists what he can ask a girl about and
/// `dialogue/banter.json` what two girls say to each other ([Banter]); neither belongs to a girl.
///
/// Asking ([#ask], her menu's "Ask about..."): the topics he knows of (`known`, learnt from a line's `learn` effect, or
/// their `when` holds) that she has an answer to (a line with `"topic": "<id>"`, picked like a reply; topic lines repeat
/// unless `"once": true`, so a first telling can come before the short version). After her answer he can ask about
/// something else. Her lines `"on": "ask"` open the topic box, `"on": "ask_bye"` end it.
///
/// Alive: `temper` (her mood of the day, the same for everyone: weighted by her file's `tempers`, e.g. `{"bright": 3,
/// "tired": 1}`), `mood_min` / `mood_max` (how things stand with him lately, -10..10: effect `mood`, scenes and gifts
/// raise it, hurting her or her people drops it, it fades back a point a day), `met` (girl types he has talked to, comma
/// separated, all needed), `bond_with` ({type: level} the best he reached with one of that type), `kind_memory`
/// ({"type:event": n} with anyone of that type: `ellie:scenes`), `asked` ({topic: n} times he asked her), `asked_any`
/// (a topic he asked anyone about), `heard_from` (`jenny:dimming`), `knows` (topics he knows of), `advancement`
/// (a vanilla one he has, `nether/root`). Text: `{held}` (what is in his hand), `{biome}`, `{days_known}`.
public final class Dialogue {
   public static final FileToIdConverter FILES = FileToIdConverter.json("dialogue");
   private static volatile Map<String, List<JsonObject>> lines = Map.of();
   /// Each girl's shared choice lists (`choice_sets`), by name.
   private static volatile Map<String, Map<String, JsonArray>> choiceSets = Map.of();
   /// Each girl's `voice` and `gates` (top level of her file).
   private static volatile Map<String, JsonObject> voices = Map.of();
   private static volatile Map<String, JsonObject> gates = Map.of();
   /// Each girl's `tempers` (weights of her moods of the day).
   private static volatile Map<String, JsonObject> tempers = Map.of();
   /// What he can ask about (`dialogue/topics.json`), in menu order, and the words of the ask box.
   private static volatile Map<String, JsonObject> topics = Map.of();
   private static volatile JsonObject askWords = new JsonObject();

   private Dialogue() {
   }

   /// Data reload: every girl's lines.
   public static void replace(Map<Identifier, String> sources) {
      Map<String, List<JsonObject>> loaded = new HashMap<>();
      Map<String, Map<String, JsonArray>> sets = new HashMap<>();
      Map<String, JsonObject> voice = new HashMap<>();
      Map<String, JsonObject> gate = new HashMap<>();
      Map<String, java.util.Set<String>> unlocks = new HashMap<>();
      Map<String, JsonObject> temper = new HashMap<>();
      Map<String, JsonObject> topicList = new java.util.LinkedHashMap<>();
      JsonObject words = new JsonObject();
      List<JsonObject> banter = new ArrayList<>();
      java.util.Set<String> main = new java.util.HashSet<>();
      int count = 0;
      for (Map.Entry<Identifier, String> entry : sources.entrySet().stream()
         .sorted(Map.Entry.comparingByKey(java.util.Comparator.comparing(Identifier::getPath))).toList()) {
         try {
            JsonObject root = JsonParser.parseString(entry.getValue()).getAsJsonObject();
            String path = entry.getKey().getPath();
            if (path.equals("topics") || path.startsWith("topics/")) {   // what he can ask about: no girl's
               for (Map.Entry<String, JsonElement> topic : root.getAsJsonObject("topics").entrySet()) {
                  topicList.put(topic.getKey(), topic.getValue().getAsJsonObject());
               }

               if (root.has("words")) {
                  for (Map.Entry<String, JsonElement> w : root.getAsJsonObject("words").entrySet()) {
                     words.add(w.getKey(), w.getValue());
                  }
               }

               continue;
            }

            if (path.equals("banter") || path.startsWith("banter/")) {   // two girls talking to each other
               for (JsonElement exchange : root.getAsJsonArray("banter")) {
                  banter.add(exchange.getAsJsonObject());
               }

               continue;
            }

            String girl = path.contains("/") ? path.substring(0, path.indexOf('/')) : path;   // dialogue/<girl>/<more>.json adds to hers
            List<JsonObject> list = new ArrayList<>();
            for (JsonElement line : root.getAsJsonArray("lines")) {
               list.add(line.getAsJsonObject());
            }

            loaded.computeIfAbsent(girl, k -> new ArrayList<>()).addAll(list);
            if (!path.contains("/")) {
               main.add(girl);
            }

            count += list.size();
            collectUnlocks(root, unlocks.computeIfAbsent(girl, k -> new java.util.HashSet<>()));
            if (root.has("voice")) {
               voice.put(girl, root.getAsJsonObject("voice"));
            }

            if (root.has("gates")) {
               gate.put(girl, root.getAsJsonObject("gates"));
            }

            if (root.has("tempers")) {
               temper.put(girl, root.getAsJsonObject("tempers"));
            }

            if (root.has("choice_sets")) {
               for (Map.Entry<String, JsonElement> set : root.getAsJsonObject("choice_sets").entrySet()) {
                  sets.computeIfAbsent(girl, k -> new HashMap<>()).put(set.getKey(), set.getValue().getAsJsonArray());
               }
            }
         } catch (RuntimeException exception) {
            Main.LOGGER.error("Dialogue {} skipped: {}", entry.getKey(), exception.getMessage());
         }
      }

      for (Map.Entry<String, List<JsonObject>> girl : loaded.entrySet()) {   // all her files together: `next` may point into another
         lint(Identifier.fromNamespaceAndPath(Main.MODID, girl.getKey()), girl.getValue());
      }

      tempers = Map.copyOf(temper);
      topics = java.util.Collections.unmodifiableMap(topicList);
      askWords = words;
      Banter.replace(banter);
      lines = Map.copyOf(loaded);
      mainFiles = java.util.Set.copyOf(main);
      choiceSets = Map.copyOf(sets);
      voices = Map.copyOf(voice);
      gates = Map.copyOf(gate);
      offered = Map.copyOf(unlocks);
      Main.LOGGER.info("Loaded {} dialogue lines for {} girls, {} topics, {} banters", count, loaded.size(), topicList.size(), banter.size());
   }

   /// Load check: no dashes or middle dots in what she says (commas instead), every `next` id exists.
   static void lint(Identifier file, List<JsonObject> list) {
      java.util.Set<String> ids = new java.util.HashSet<>();
      for (JsonObject line : list) {
         if (!ids.add(line.get("id").getAsString())) {
            Main.LOGGER.warn("Dialogue {}: line id {} twice", file, line.get("id").getAsString());
         }
      }

      for (JsonObject line : list) {
         String id = line.get("id").getAsString();
         for (String beat : beats(line)) {
            if (beat.contains(" - ") || beat.contains("\u2014") || beat.contains("\u2013") || beat.contains("--") || beat.contains("\u00b7")) {
               Main.LOGGER.warn("Dialogue {}: line {} has a dash or dot: {}", file, id, beat);
            }
         }

         if (line.has("next")) {
            for (JsonElement next : line.get("next").isJsonArray() ? line.getAsJsonArray("next").asList() : List.of(line.get("next"))) {
               if (!ids.contains(next.getAsString())) {
                  Main.LOGGER.warn("Dialogue {}: line {} goes on to unknown {}", file, id, next.getAsString());
               }
            }
         }
      }
   }

   /// A line's beats: its `text`, one string or a list.
   static List<String> beats(JsonObject line) {
      List<String> beats = new ArrayList<>();
      JsonElement text = line.get("text");
      if (text == null) {
         return beats;
      }

      if (text.isJsonArray()) {
         for (JsonElement beat : text.getAsJsonArray()) {
            beats.add(beat.getAsString());
         }
      } else {
         beats.add(text.getAsString());
      }

      return beats;
   }

   /// Whether bond level `level` with her needs a scene (her file's `gates`) that he hasn't had yet.
   public static boolean gateClosed(ServerPlayer player, BaseGirlEntity girl, int level) {
      JsonObject gate = gates.get(girl.sceneFolder());
      return gate != null && gate.has(String.valueOf(level)) && gate.get(String.valueOf(level)).getAsBoolean()
         && !PlayerProgress.of(player).isUnlocked("gate:" + girl.getUUID() + ":" + level);
   }

   /// Dev tests: every bond level of hers open, as if he had had her gate scenes.
   public static void openGates(ServerPlayer player, BaseGirlEntity girl) {
      for (int level = 1; level <= Bond.MAX; level++) {
         String gate = "gate:" + girl.getUUID() + ":" + level;
         PlayerProgress.update(player, progress -> progress.unlock(gate));
      }
   }

   /// Her voice for the box: letters per second and blip pitch.
   static float[] voice(BaseGirlEntity girl) {
      JsonObject voice = voices.get(girl.sceneFolder());
      return new float[]{voice != null && voice.has("cps") ? voice.get("cps").getAsFloat() : 30.0F,
         voice != null && voice.has("pitch") ? voice.get("pitch").getAsFloat() : 1.0F};
   }

   // --- flags and days ---------------------------------------------------------------------------------------------

   static String flagKey(BaseGirlEntity girl, String flag) {
      return "flag:" + girl.getUUID() + ":" + flag;
   }

   public static int flag(ServerPlayer player, BaseGirlEntity girl, String flag) {
      return PlayerProgress.of(player).reputationWith(flagKey(girl, flag));
   }

   static void setFlag(ServerPlayer player, BaseGirlEntity girl, String flag, int value) {
      PlayerProgress.update(player, progress -> progress.addReputation(flagKey(girl, flag), value - progress.reputationWith(flagKey(girl, flag))));
   }

   /// Today, counted from 1 (days of play, like [Bond#talked]).
   static int today(ServerPlayer player) {
      return (int)(player.level().getGameTime() / 24000L) + 1;
   }

   /// Days since they met (a long time for a player who met her before this was counted).
   static int daysKnown(ServerPlayer player, BaseGirlEntity girl) {
      int met = PlayerProgress.of(player).reputationWith("metday:" + girl.getUUID());
      if (met == 0) {
         return PlayerProgress.of(player).reputationWith("bondday:" + girl.getUUID()) == 0 ? 0 : 999;
      }

      return today(player) - met;
   }

   /// Days since she said line `id` to him (huge when never).
   static int daysSince(ServerPlayer player, BaseGirlEntity girl, String id) {
      int day = PlayerProgress.of(player).reputationWith("saidday:" + girl.getUUID() + ":" + id);
      return day == 0 ? 99999 : today(player) - day;
   }

   // --- memories ---------------------------------------------------------------------------------------------------

   static String memoryKey(BaseGirlEntity girl, String event) {
      return "mem:" + girl.getUUID() + ":" + event;
   }

   /// SERVER: she remembers something he did (counts up; `memory` conditions read it).
   public static void remember(ServerPlayer player, BaseGirlEntity girl, String event, int amount) {
      PlayerProgress.update(player, progress -> progress.addReputation(memoryKey(girl, event), amount));
      if (amount > 0) {   // anyone of her kind (`kind_memory`): "you've been with an Ellie, haven't you"
         String kind = "kmem:" + girl.sceneFolder() + ":" + event;
         PlayerProgress.update(player, progress -> progress.addReputation(kind, amount));
         switch (event) {   // how things stand between them lately
            case "scenes" -> addMood(player, girl, 2);
            case "birth" -> addMood(player, girl, 5);
            case "hurt" -> addMood(player, girl, -4);
            case "villager_killed" -> addMood(player, girl, -3);
            default -> {
            }
         }
      }
   }

   // --- what happened to him (the girls hear of it) -----------------------------------------------------------------

   /// SERVER: something happened to him that any girl may bring up (`recent`: within days, `event_min`: how often):
   /// `died` and `died_<how>` (lava, fire, fall, drowned, mob, explosion, other), `nether`, `end`, `rain_start`...
   public static void event(ServerPlayer player, String name) {
      int day = today(player);
      PlayerProgress.update(player, progress -> progress.addReputation("ev:" + name, 1)
         .addReputation("evday:" + name, day - progress.reputationWith("evday:" + name)));
   }

   /// Days since it last happened to him (huge when never).
   static int eventAge(ServerPlayer player, String name) {
      int day = PlayerProgress.of(player).reputationWith("evday:" + name);
      return day == 0 ? 99999 : today(player) - day;
   }

   // --- her mood: of the day (temper, hers alone) and with him (mood, fades) ----------------------------------------

   static final String[] TEMPERS = {"bright", "calm", "tired", "restless", "wistful", "frisky"};
   static final int[] TEMPER_WEIGHTS = {3, 3, 1, 1, 1, 1};

   /// Her mood of the day, the same for everyone who talks to her: picked from her file's `tempers` weights by her and
   /// the day, so it holds all day and changes overnight. Rain and thunder make the wistful and the calm likelier.
   public static String temper(BaseGirlEntity girl, Level level) {
      JsonObject weights = tempers.get(girl.sceneFolder());
      List<String> names = new ArrayList<>();
      List<Integer> w = new ArrayList<>();
      if (weights != null && !weights.isEmpty()) {
         for (Map.Entry<String, JsonElement> e : weights.entrySet()) {
            names.add(e.getKey());
            w.add(e.getValue().getAsInt());
         }
      } else {
         for (int i = 0; i < TEMPERS.length; i++) {
            names.add(TEMPERS[i]);
            w.add(TEMPER_WEIGHTS[i]);
         }
      }

      if (level.isRaining()) {
         for (int i = 0; i < names.size(); i++) {
            if (names.get(i).equals("wistful") || names.get(i).equals("calm")) {
               w.set(i, w.get(i) * 2);
            }
         }
      }

      int total = w.stream().mapToInt(Integer::intValue).sum();
      if (total <= 0) {
         return names.isEmpty() ? "calm" : names.get(0);
      }

      long day = level.getGameTime() / 24000L;
      long seed = girl.getUUID().getMostSignificantBits() ^ girl.getUUID().getLeastSignificantBits() ^ (day * 0x9E3779B97F4A7C15L);
      seed ^= seed >>> 31;
      seed *= 0xBF58476D1CE4E5B9L;
      seed ^= seed >>> 29;
      int roll = (int)Math.floorMod(seed, (long)total);
      for (int i = 0; i < names.size(); i++) {
         roll -= w.get(i);
         if (roll < 0) {
            return names.get(i);
         }
      }

      return names.get(0);
   }

   static final int MOOD_LIMIT = 10;

   /// How things stand with him lately, -10..10: fades a point a day towards 0.
   public static int mood(ServerPlayer player, BaseGirlEntity girl) {
      PlayerProgress progress = PlayerProgress.of(player);
      int stored = progress.reputationWith("mood:" + girl.getUUID());
      int days = today(player) - progress.reputationWith("moodday:" + girl.getUUID());
      int faded = Math.max(0, Math.abs(stored) - Math.max(0, days));
      return Integer.signum(stored) * faded;
   }

   static void addMood(ServerPlayer player, BaseGirlEntity girl, int amount) {
      int now = Math.max(-MOOD_LIMIT, Math.min(MOOD_LIMIT, mood(player, girl) + amount));
      int day = today(player);
      String key = "mood:" + girl.getUUID();
      String dayKey = "moodday:" + girl.getUUID();
      PlayerProgress.update(player, progress -> progress.addReputation(key, now - progress.reputationWith(key))
         .addReputation(dayKey, day - progress.reputationWith(dayKey)));
   }

   /// Whether he has this vanilla advancement (`nether/root`, or a full id).
   static boolean hasAdvancement(ServerPlayer player, String id) {
      Identifier key = id.contains(":") ? Identifier.parse(id) : Identifier.withDefaultNamespace(id);
      net.minecraft.advancements.AdvancementHolder holder = player.level().getServer().getAdvancements().get(key);
      return holder != null && player.getAdvancements().getOrStartProgress(holder).isDone();
   }

   // --- asking her about things ------------------------------------------------------------------------------------

   /// Line ids of the ask box (`@ask:<page>`, `@ask:after`) and of an answer's own choices (`@topic:<line id>`).
   static final String ASK = "@ask:";
   static final String TOPIC_LINE = "@topic:";
   /// Topics on one page of the ask box (the fourth row: more / never mind).
   static final int TOPICS_PER_PAGE = 3;
   /// Whether he is in the middle of asking her (player:girl): her answers end with "ask about something else".
   private static final Map<String, Boolean> asking = new java.util.concurrent.ConcurrentHashMap<>();
   /// The topics of the page he is looking at (player:girl), in the order they show.
   private static final Map<String, List<String>> askPage = new java.util.concurrent.ConcurrentHashMap<>();

   static boolean asking(ServerPlayer player, BaseGirlEntity girl) {
      return asking.getOrDefault(player.getUUID() + ":" + girl.getUUID(), false);
   }

   // --- questions he left open ---------------------------------------------------------------------------------------

   /// The box of hers with choices that is up now (player:girl -> its line id, `@topic:` kept), and the ones he walked
   /// away from or died during: she asks those again the next time he talks to her.
   private static final Map<String, String> waiting = new java.util.concurrent.ConcurrentHashMap<>();
   private static final Map<String, Unanswered> unanswered = new java.util.concurrent.ConcurrentHashMap<>();

   record Unanswered(String id, boolean died) {
   }

   static String pairKey(ServerPlayer player, BaseGirlEntity girl) {
      return player.getUUID() + ":" + girl.getUUID();
   }

   /// SERVER: he closed her box while her question was up. She minds (`"on": "left"`, over her head) and asks again
   /// next talk (`"on": "repeat_question"` before it).
   public static void leftHanging(ServerPlayer player, BaseGirlEntity girl) {
      String id = waiting.remove(pairKey(player, girl));
      if (id == null) {
         return;
      }

      boolean died = player.isDeadOrDying();
      unanswered.put(pairKey(player, girl), new Unanswered(id, died));
      if (!died) {
         left(player, girl);
      }
   }

   /// SERVER: he died: every question he had open, she asks again after (`"on": "died_mid"` before it).
   public static void diedMidTalk(ServerPlayer player) {
      String prefix = player.getUUID() + ":";
      for (String key : List.copyOf(waiting.keySet())) {
         if (key.startsWith(prefix)) {
            unanswered.put(key, new Unanswered(waiting.remove(key), true));
         }
      }
   }

   /// He talks to her again after leaving her question open: her word on that, then the end of the question again
   /// (its last two beats) with its choices. False when there is nothing to ask again.
   static boolean askAgain(ServerPlayer player, BaseGirlEntity girl) {
      Unanswered open = unanswered.remove(pairKey(player, girl));
      JsonObject question = open == null ? null : find(girl, open.id());
      if (question == null || choicesFor(player, girl, question).isEmpty()) {
         return false;
      }

      String event = open.died() ? "died_mid" : "repeat_question";
      List<String> beats = new ArrayList<>();
      JsonObject intro = pick(player, girl, false, event);
      if (intro != null) {
         said(player, girl, intro);
         for (String beat : beats(intro)) {
            beats.add(fill(beat, player, girl));
         }
      } else {
         beats.add(word(event, open.died() ? "You died right in the middle of my question! Don't do that." : "You never answered me. So, again."));
      }

      List<String> asked = beats(question);
      for (String beat : asked.subList(Math.max(0, asked.size() - 2), asked.size())) {
         beats.add(fill(beat, player, girl));
      }

      List<String> choices = new ArrayList<>();
      for (JsonObject choice : choicesFor(player, girl, question)) {
         choices.add(fill(choice.get("text").getAsString(), player, girl));
      }

      asking.put(pairKey(player, girl), open.id().startsWith(TOPIC_LINE));
      waiting.put(pairKey(player, girl), open.id());
      float[] voice = voice(girl);
      String face = question.has("face") ? question.get("face").getAsString() : "";
      PacketHandler.networkWrapper.sendTo(DialoguePacket.of(girl, String.join("\n\n", beats), choices, open.id(), false)
         .withFace(face).withVoice(voice[0], voice[1]), player);
      return true;
   }

   // --- a condom first ---------------------------------------------------------------------------------------------

   /// SERVER: he picked a scene she does only with a condom on him ([com.goonercraft.progress.Bond#wantsCondom]) and
   /// wears none: she says no in her box (`"on": "condom_wanted"`). A girl without lines, or a wild one (no chat), only
   /// shows the old notice.
   public static void wantsCondom(ServerPlayer player, BaseGirlEntity girl) {
      JsonObject line = com.goonercraft.entity.GirlVoice.wild(girl) ? null : pick(player, girl, false, "condom_wanted");
      if (line != null) {
         say(player, girl, line);
      } else if (hasLines(girl) && !com.goonercraft.entity.GirlVoice.wild(girl)) {
         float[] voice = voice(girl);
         PacketHandler.networkWrapper.sendTo(DialoguePacket.of(girl,
            word("condom_wanted", "No way, not like that. Put a condom on first, I don't want to get pregnant."),
            List.of(), "@condom", false).withVoice(voice[0], voice[1]), player);
      } else {
         player.sendOverlayMessage(net.minecraft.network.chat.Component.translatable("goonercraft.condom.wanted", girl.getName()));
      }
   }

   static String askedKey(BaseGirlEntity girl, String topic) {
      return "asked:" + girl.getUUID() + ":" + topic;
   }

   /// A word of the ask box (`words` in topics.json).
   static String word(String key, String fallback) {
      return askWords.has(key) ? askWords.get(key).getAsString() : fallback;
   }

   /// Whether he knows of this topic: from the start (`known`), from a girl (`learn`), or its `when` holds for him.
   static boolean knowsTopic(ServerPlayer player, String id) {
      JsonObject topic = topics.get(id);
      return topic != null && (topic.has("known") && topic.get("known").getAsBoolean()
         || PlayerProgress.of(player).isUnlocked("topic:" + id));
   }

   /// What he may ask her about now, in the order of topics.json: topics he knows of that she has an answer to.
   public static List<String> topicsFor(ServerPlayer player, BaseGirlEntity girl) {
      List<String> out = new ArrayList<>();
      for (Map.Entry<String, JsonObject> topic : topics.entrySet()) {
         JsonObject t = topic.getValue();
         boolean known = knowsTopic(player, topic.getKey()) || t.has("when") && holds(player, girl, t.getAsJsonObject("when"));
         if (known && (!t.has("hide_when") || !holds(player, girl, t.getAsJsonObject("hide_when"))) && answer(player, girl, topic.getKey()) != null) {
            out.add(topic.getKey());
         }
      }

      return out;
   }

   /// Her answer to a topic now: of her lines for it whose `when` holds, the best (once-lines only until said).
   static JsonObject answer(ServerPlayer player, BaseGirlEntity girl, String topic) {
      PlayerProgress progress = PlayerProgress.of(player);
      List<JsonObject> best = new ArrayList<>();
      int bestPriority = Integer.MIN_VALUE;
      for (JsonObject line : linesOf(girl)) {
         if (!line.has("topic") || !topic.equals(line.get("topic").getAsString())) {
            continue;
         }

         boolean once = line.has("once") && line.get("once").getAsBoolean();
         if (once && progress.isUnlocked(saidKey(girl, line.get("id").getAsString())) || !kindAllowed(girl, line)
            || !holds(player, girl, line.getAsJsonObject("when"))) {
            continue;
         }

         int priority = score(line);
         if (priority > bestPriority) {
            best.clear();
            bestPriority = priority;
         }

         if (priority == bestPriority) {
            best.add(line);
         }
      }

      return freshest(player, girl, best);
   }

   /// Whether she still has something new to tell about a topic (a once-line he hasn't heard): "(new)" in the box.
   static boolean freshTopic(ServerPlayer player, BaseGirlEntity girl, String topic) {
      JsonObject line = answer(player, girl, topic);
      return line != null && line.has("once") && line.get("once").getAsBoolean();
   }

   /// The topic groups he can ask her about now (topics.json `groups` order), each with its topics.
   static java.util.LinkedHashMap<String, List<String>> groupsFor(ServerPlayer player, BaseGirlEntity girl) {
      java.util.LinkedHashMap<String, List<String>> out = new java.util.LinkedHashMap<>();
      JsonObject groups = askWords.has("groups") ? askWords.getAsJsonObject("groups") : new JsonObject();
      for (String group : groups.keySet()) {
         out.put(group, new ArrayList<>());
      }

      for (String topic : topicsFor(player, girl)) {
         JsonObject t = topics.get(topic);
         String group = t.has("group") ? t.get("group").getAsString() : "world";
         out.computeIfAbsent(group, k -> new ArrayList<>()).add(topic);
      }

      out.values().removeIf(List::isEmpty);
      return out;
   }

   /// SERVER: her menu's "Ask about...": first what about (herself, the others, the world, something he remembers),
   /// then the topics of that (a page of three, then "more" or "back"). With only one group it opens right away.
   public static void ask(ServerPlayer player, BaseGirlEntity girl) {
      noteKind(player, girl);
      ask(player, girl, null, 0, false);
   }

   static void ask(ServerPlayer player, BaseGirlEntity girl, String group, int page, boolean again) {
      String key = player.getUUID() + ":" + girl.getUUID();
      java.util.LinkedHashMap<String, List<String>> groups = groupsFor(player, girl);
      float[] voice = voice(girl);
      if (groups.isEmpty()) {
         asking.remove(key);
         JsonObject none = pick(player, girl, true, "ask_none");
         String text = none != null ? fill(String.join("\n\n", beats(none)), player, girl) : fill(word("nothing", "*{name} can't think of anything you could ask her.*"), player, girl);
         PacketHandler.networkWrapper.sendTo(DialoguePacket.of(girl, text, List.of(), "", false).withVoice(voice[0], voice[1]), player);
         return;
      }

      if (group != null && !groups.containsKey(group)) {
         group = null;
      }

      if (group == null && groups.size() == 1) {
         group = groups.keySet().iterator().next();
      }

      List<String> choices = new ArrayList<>();
      List<String> shown = new ArrayList<>();
      String lineId;
      JsonObject groupWords = askWords.has("groups") ? askWords.getAsJsonObject("groups") : new JsonObject();
      if (group == null) {   // what about
         for (Map.Entry<String, List<String>> g : groups.entrySet()) {
            String label = groupWords.has(g.getKey()) ? groupWords.get(g.getKey()).getAsString() : g.getKey();
            boolean fresh = g.getValue().stream().anyMatch(topic -> freshTopic(player, girl, topic));
            choices.add(fill(fresh ? label + word("new", " (new)") : label, player, girl));
            shown.add("#" + g.getKey());
         }

         lineId = ASK + "groups";
      } else {
         List<String> all = groups.get(group);
         boolean single = groups.size() == 1;
         int room = single ? 4 : 3;   // the last row goes back to the groups when there are several
         int pages = all.size() <= room ? 1 : (all.size() + TOPICS_PER_PAGE - 1) / TOPICS_PER_PAGE;
         page = Math.floorMod(page, pages);
         List<String> topicsShown = pages == 1 ? all : all.subList(page * TOPICS_PER_PAGE, Math.min(all.size(), (page + 1) * TOPICS_PER_PAGE));
         for (String topic : topicsShown) {
            JsonObject t = topics.get(topic);
            String label = fill(t.has("label") ? t.get("label").getAsString() : topic, player, girl);
            choices.add(freshTopic(player, girl, topic) ? label + word("new", " (new)") : label);
            shown.add(topic);
         }

         if (pages > 1) {
            choices.add(word("next", "Something else..."));
            shown.add("#next");
         } else if (!single) {
            choices.add(word("back", "Something else..."));
            shown.add("#back");
         }

         lineId = ASK + group + ":" + page;
      }

      askPage.put(key, List.copyOf(shown));
      asking.put(key, true);
      JsonObject prompt = pick(player, girl, true, again ? "ask_again" : "ask");
      if (prompt == null && again) {
         prompt = pick(player, girl, true, "ask");
      }

      String text = prompt != null ? fill(String.join("\n\n", beats(prompt)), player, girl)
         : fill(word(again ? "prompt_again" : "prompt", "*{name} waits for your question.*"), player, girl);
      String face = prompt != null && prompt.has("face") ? prompt.get("face").getAsString() : "";
      if (prompt != null) {
         heard(player, girl, prompt.get("id").getAsString());
      }

      PacketHandler.networkWrapper.sendTo(DialoguePacket.of(girl, text, choices, lineId, false).withFace(face).withVoice(voice[0], voice[1]), player);
   }

   /// He picked something in the ask box: a group, a topic (her answer), the next page, back, or after an answer
   /// "something else" / "that's all".
   static void askChose(ServerPlayer player, BaseGirlEntity girl, String id, int index) {
      String key = player.getUUID() + ":" + girl.getUUID();
      String rest = id.substring(ASK.length());
      if (rest.equals("talked")) {   // her talk ended: "can I ask you something?" opens his questions, else she's done
         if (index == 0) {
            ask(player, girl);
         } else {
            asking.remove(key);
            PacketHandler.networkWrapper.sendTo(DialoguePacket.close(girl), player);
         }

         return;
      }

      if (rest.equals("after")) {
         if (index == 0) {
            ask(player, girl, lastGroup.get(key), 0, true);
         } else {
            bye(player, girl);
         }

         return;
      }

      List<String> shown = askPage.getOrDefault(key, List.of());
      if (index < 0 || index >= shown.size()) {
         bye(player, girl);
         return;
      }

      String picked = shown.get(index);
      if (rest.equals("groups")) {
         ask(player, girl, picked.substring(1), 0, true);
         return;
      }

      String group = rest.contains(":") ? rest.substring(0, rest.lastIndexOf(':')) : rest;
      int page = 0;
      try {
         page = Integer.parseInt(rest.substring(rest.lastIndexOf(':') + 1));
      } catch (NumberFormatException e) {
         // page 0
      }

      if (picked.equals("#next")) {
         ask(player, girl, group, page + 1, true);
         return;
      }

      if (picked.equals("#back")) {
         ask(player, girl, null, 0, true);
         return;
      }

      JsonObject line = answer(player, girl, picked);
      if (line == null) {
         ask(player, girl, group, page, true);
         return;
      }

      String folder = girl.sceneFolder();
      lastGroup.put(key, group);
      PlayerProgress.update(player, progress -> progress.addReputation(askedKey(girl, picked), 1)
         .addReputation("topicasked:" + picked, 1).unlock("heardfrom:" + folder + ":" + picked).discover("lore:" + picked + ":" + folder));
      say(player, girl, line, true);
   }

   /// The group of the topic he asked last (player:girl): "ask about something else" goes back to it.
   private static final Map<String, String> lastGroup = new java.util.concurrent.ConcurrentHashMap<>();

   /// He has no more questions: her goodbye for that (`"on": "ask_bye"`), else the box closes.
   static void bye(ServerPlayer player, BaseGirlEntity girl) {
      asking.remove(player.getUUID() + ":" + girl.getUUID());
      JsonObject bye = pick(player, girl, true, "ask_bye");
      if (bye == null) {
         PacketHandler.networkWrapper.sendTo(DialoguePacket.close(girl), player);
         return;
      }

      heard(player, girl, bye.get("id").getAsString());
      apply(player, girl, bye);
      float[] voice = voice(girl);
      PacketHandler.networkWrapper.sendTo(DialoguePacket.of(girl, fill(String.join("\n\n", beats(bye)), player, girl), List.of(), bye.get("id").getAsString(), false)
         .withFace(bye.has("face") ? bye.get("face").getAsString() : "").withVoice(voice[0], voice[1]), player);
   }

   // --- speech bubbles ---------------------------------------------------------------------------------------------

   /// Line id that tells the client to show the words over her head instead of in her box.
   public static final String BUBBLE = "@bubble";

   /// SERVER: she says something to herself or to him in passing: over her head, seen by him only.
   public static void bubble(ServerPlayer player, BaseGirlEntity girl, String text) {
      PacketHandler.networkWrapper.sendTo(DialoguePacket.of(girl, text, List.of(), BUBBLE, false), player);
   }

   public static int memory(ServerPlayer player, BaseGirlEntity girl, String event) {
      return PlayerProgress.of(player).reputationWith(memoryKey(girl, event));
   }

   // --- talking ----------------------------------------------------------------------------------------------------

   /// SERVER: he right-clicked her - she says the line that fits best now (before [Bond#talked] counts the day).
   public static void talk(ServerPlayer player, BaseGirlEntity girl) {
      talks.merge(recentKey(player, girl), 1, Integer::sum);
      if (PlayerProgress.of(player).reputationWith("metday:" + girl.getUUID()) == 0
         && PlayerProgress.of(player).reputationWith("bondday:" + girl.getUUID()) == 0) {   // they meet now
         int day = today(player);
         PlayerProgress.update(player, progress -> progress.addReputation("metday:" + girl.getUUID(), day));
      }

      if (Kinds.kind(girl).equals("lookalike")) {
         String met = "met:lookalike:" + girl.sceneFolder();
         PlayerProgress.update(player, progress -> progress.unlock(met));
      }

      noteKind(player, girl);
      if (askAgain(player, girl)) {   // he left her question open last time
         return;
      }

      JsonObject line = pick(player, girl, false);
      if (line != null && chatter(line)) {   // small talk won: story she still has to tell comes first
         JsonObject story = pick(player, girl, false, null, true);
         if (story != null) {
            line = story;
         } else if (chatterToday.getOrDefault(recentKey(player, girl), 0) >= CHATTER_PER_DAY) {
            line = null;   // she already made small talk today: no more filler, she just looks at him
         }
      }

      if (line != null) {
         if (chatter(line)) {
            chatterToday.merge(recentKey(player, girl), 1, Integer::sum);
         }

         say(player, girl, line, false, true);
      } else {   // nothing new to say: a quiet moment, not a stock line (he may still ask her something)
         String idle = com.goonercraft.girl.Pronouns.key(girl, "goonercraft.dialogue.idle." + girl.getRandom().nextInt(IDLE_LINES));
         List<String> offer = askOffer(player, girl);
         PacketHandler.networkWrapper.sendTo(DialoguePacket.of(girl, idle, offer, offer.isEmpty() ? "" : ASK + "talked", true), player);
      }
   }

   /// He knows her kind now (`met`), and the best bond he has with one of her kind (`bond_with`).
   static void noteKind(ServerPlayer player, BaseGirlEntity girl) {
      String kind = girl.sceneFolder();
      int bond = Bond.level(player, girl);
      PlayerProgress.update(player, progress -> {
         PlayerProgress p = progress.unlock("metkind:" + kind);
         int best = p.reputationWith("bondkind:" + kind);
         return bond > best ? p.addReputation("bondkind:" + kind, bond - best) : p;
      });
   }

   /// Small talk a girl may repeat (`once: false`, low priority, no quest): at most [#CHATTER_PER_DAY] a day each.
   static final int CHATTER_PER_DAY = 2;
   static final int IDLE_LINES = 6;
   private static final Map<String, Integer> chatterToday = new java.util.concurrent.ConcurrentHashMap<>();

   static boolean chatter(JsonObject line) {
      boolean once = !line.has("once") || line.get("once").getAsBoolean();
      int priority = line.has("priority") ? line.get("priority").getAsInt() : 0;
      JsonObject when = line.has("when") ? line.getAsJsonObject("when") : new JsonObject();
      return !once && priority < 30 && !when.has("quest") && !when.has("quest_active") && !line.get("id").getAsString().startsWith("q_");
   }

   // --- variety: what she said lately, how often he talked to her today ----------------------------------------------

   /// The last lines she said to him (player + girl), newest last: of the lines that fit, those she said lately come
   /// last ([#freshest]) - talking to her again and again gives other lines while she has any.
   private static final Map<String, java.util.ArrayDeque<String>> recent = new java.util.concurrent.ConcurrentHashMap<>();
   private static final int RECENT = 10;
   /// How often he pressed "Talk" with her today (`talks_min` / `talks_max`), by player + girl + day.
   private static final Map<String, Integer> talks = new java.util.concurrent.ConcurrentHashMap<>();

   static String recentKey(ServerPlayer player, BaseGirlEntity girl) {
      return player.getUUID() + ":" + girl.getUUID() + ":" + player.level().getGameTime() / 24000L;
   }

   static int talksToday(ServerPlayer player, BaseGirlEntity girl) {
      return talks.getOrDefault(recentKey(player, girl), 0);
   }

   private static void heard(ServerPlayer player, BaseGirlEntity girl, String id) {
      java.util.ArrayDeque<String> lately = recent.computeIfAbsent(player.getUUID() + ":" + girl.getUUID(), k -> new java.util.ArrayDeque<>());
      synchronized (lately) {
         lately.remove(id);
         lately.addLast(id);
         while (lately.size() > RECENT) {
            lately.removeFirst();
         }
      }
   }

   /// Of equally good lines, one she hasn't said lately (else the one said longest ago).
   private static JsonObject freshest(ServerPlayer player, BaseGirlEntity girl, List<JsonObject> best) {
      if (best.isEmpty()) {
         return null;
      }

      java.util.ArrayDeque<String> lately = recent.get(player.getUUID() + ":" + girl.getUUID());
      if (lately == null) {
         return best.get(girl.getRandom().nextInt(best.size()));
      }

      List<String> order;
      synchronized (lately) {
         order = new ArrayList<>(lately);
      }

      List<JsonObject> fresh = best.stream().filter(line -> !order.contains(line.get("id").getAsString())).toList();
      if (!fresh.isEmpty()) {
         return fresh.get(girl.getRandom().nextInt(fresh.size()));
      }

      return best.stream().min(java.util.Comparator.comparingInt(line -> order.indexOf(line.get("id").getAsString()))).orElse(null);
   }

   /// SERVER: he picked choice `index` of line `id`.
   public static void choose(ServerPlayer player, BaseGirlEntity girl, String id, int index) {
      waiting.remove(pairKey(player, girl));   // he answered (a reply with choices of its own waits again)
      if (id.startsWith(ASK)) {   // the topic box, or "something else / that's all" after an answer
         askChose(player, girl, id, index);
         return;
      }

      JsonObject line = find(girl, id);
      if (line == null || !line.has("choices")) {
         return;
      }

      List<JsonObject> shown = choicesFor(player, girl, line);
      if (index < 0 || index >= shown.size()) {
         return;
      }

      JsonObject choice = shown.get(index);
      if (choice.has("take") && !has(player, choice.get("take").getAsString())) {
         PacketHandler.networkWrapper.sendTo(DialoguePacket.of(girl, "goonercraft.dialogue.missing", List.of(), "", true), player);
         return;
      }

      apply(player, girl, choice);
      noteKind(player, girl);
      JsonObject reply = choice.has("reply") ? reply(player, girl, choice.get("reply")) : null;
      if (reply != null) {
         boolean answer = id.startsWith(TOPIC_LINE) || asking(player, girl);
         say(player, girl, reply, answer, !answer);
      } else if (asking(player, girl)) {   // a choice inside an answer that ends there: back to his questions
         ask(player, girl, lastGroup.get(player.getUUID() + ":" + girl.getUUID()), 0, true);
      } else {
         PacketHandler.networkWrapper.sendTo(DialoguePacket.close(girl), player);
      }
   }

   /// She says a line - and the lines it goes on to (`next`), all in one talk: their beats one box each, the choices of
   /// the last one.
   private static void say(ServerPlayer player, BaseGirlEntity girl, JsonObject line) {
      say(player, girl, line, false);
   }

   /// `askMore`: an answer to his question - when it ends without choices of its own, he may ask about something else.
   private static void say(ServerPlayer player, BaseGirlEntity girl, JsonObject line, boolean askMore) {
      say(player, girl, line, askMore, false);
   }

   /// The end of a talk with nothing left to answer: he may ask her something (the old "Ask about..." button of her
   /// menu, now part of Talk). Empty when there is nothing he could ask her.
   static List<String> askOffer(ServerPlayer player, BaseGirlEntity girl) {
      if (groupsFor(player, girl).isEmpty()) {
         return List.of();
      }

      return List.of(word("ask_open", "Can I ask you something?"), word("done", "That's all"));
   }

   /// `offerAsk`: her talk ends here; when the line has no choices of its own, he may ask her something ([#askOffer]).
   private static void say(ServerPlayer player, BaseGirlEntity girl, JsonObject line, boolean askMore, boolean offerAsk) {
      List<String> beats = new ArrayList<>();
      String face = line.has("face") ? line.get("face").getAsString() : "";
      JsonObject last = line;
      for (int depth = 0; line != null && depth < 8; depth++) {
         said(player, girl, line);
         String lineFace = line.has("face") ? line.get("face").getAsString() : "";
         boolean first = true;
         for (String beat : beats(line)) {
            String filled = fill(beat, player, girl);
            if (first && !lineFace.isEmpty() && !filled.startsWith("[face:") && !filled.startsWith("*")) {
               filled = "[face:" + lineFace + "]" + filled;   // each line's own face where its beats start
            }

            beats.add(filled);
            first = false;
         }

         last = line;
         if (line.has("choices") || !line.has("next")) {
            break;
         }

         line = reply(player, girl, line.get("next"));
      }

      List<String> choices = new ArrayList<>();
      for (JsonObject choice : choicesFor(player, girl, last)) {
         choices.add(fill(choice.get("text").getAsString(), player, girl));
      }

      String lineId = last.get("id").getAsString();
      if (askMore && choices.isEmpty()) {
         choices.add(word("more", "Ask about something else"));
         choices.add(word("done", "That's all"));
         lineId = ASK + "after";
      } else if (askMore) {
         lineId = TOPIC_LINE + lineId;   // its choices' replies are still answers
      } else if (offerAsk && choices.isEmpty() && !(choices = new ArrayList<>(askOffer(player, girl))).isEmpty()) {
         lineId = ASK + "talked";
      }

      asking.put(player.getUUID() + ":" + girl.getUUID(), askMore);
      if (!choices.isEmpty() && !lineId.startsWith(ASK)) {   // her question is up: walking off leaves it open
         waiting.put(pairKey(player, girl), lineId);
      } else {
         waiting.remove(pairKey(player, girl));
      }

      float[] voice = voice(girl);
      PacketHandler.networkWrapper.sendTo(DialoguePacket.of(girl, String.join("\n\n", beats), choices, lineId, false)
         .withFace(face).withVoice(voice[0], voice[1]), player);
   }

   /// A line is said: remembered (once, on which day, lately), its effects applied, a topic of the day used up.
   private static void said(ServerPlayer player, BaseGirlEntity girl, JsonObject line) {
      String id = line.get("id").getAsString();
      heard(player, girl, id);
      if (!line.has("once") || line.get("once").getAsBoolean()) {
         PlayerProgress.update(player, progress -> progress.unlock(saidKey(girl, id)));
      }

      int day = today(player);
      String dayKey = "saidday:" + girl.getUUID() + ":" + id;
      PlayerProgress.update(player, progress -> progress.addReputation(dayKey, day - progress.reputationWith(dayKey)));
      if (line.has("fresh") && line.get("fresh").getAsBoolean()) {
         String freshKey = "freshday:" + girl.getUUID();
         PlayerProgress.update(player, progress -> progress.addReputation(freshKey, day - progress.reputationWith(freshKey)));
      }

      apply(player, girl, line);
   }

   /// SERVER: he walked off in the middle of a talk (closed her menu while she waited for his answer): she says so,
   /// a line `"on": "left"` of hers, over her head ([#leftHanging]).
   public static void left(ServerPlayer player, BaseGirlEntity girl) {
      barkLine(player, girl, pick(player, girl, true, "left"));
   }

   /// The line a choice leads to: one id, or a list of them - then the one that fits now (its `when` holds, not said
   /// yet if it is said once), the highest `priority` first, ties at random. Null: none fits (the box closes).
   private static JsonObject reply(ServerPlayer player, BaseGirlEntity girl, JsonElement reply) {
      if (!reply.isJsonArray()) {
         return find(girl, reply.getAsString());
      }

      PlayerProgress progress = PlayerProgress.of(player);
      List<JsonObject> best = new ArrayList<>();
      int bestPriority = Integer.MIN_VALUE;
      for (JsonElement id : reply.getAsJsonArray()) {
         JsonObject line = find(girl, id.getAsString());
         if (line == null) {
            Main.LOGGER.warn("Dialogue: no line {} for {}", id.getAsString(), girl.sceneFolder());
            continue;
         }

         boolean once = line.has("once") && line.get("once").getAsBoolean();   // replies repeat unless marked once
         if (once && progress.isUnlocked(saidKey(girl, line.get("id").getAsString())) || !kindAllowed(girl, line)
            || !holds(player, girl, line.getAsJsonObject("when")) || !freshAllowed(player, girl, line)) {
            continue;
         }

         int priority = score(line);
         if (priority > bestPriority) {
            best.clear();
            bestPriority = priority;
         }

         if (priority == bestPriority) {
            best.add(line);
         }
      }

      return freshest(player, girl, best);
   }

   /// How well a line fits: its `priority` first, then how specific it is (each condition it needs counts; a line
   /// for exactly this moment beats a general one - Valve's dynamic dialog).
   static int score(JsonObject line) {
      int priority = line.has("priority") ? line.get("priority").getAsInt() : 0;
      int specific = 0;
      if (line.has("when")) {
         for (String key : line.getAsJsonObject("when").keySet()) {
            if (!key.equals("chance")) {
               specific++;
            }
         }
      }

      return priority * 32 + Math.min(31, specific);
   }

   /// A topic of the day (`fresh`) only when she hasn't had one with him today.
   static boolean freshAllowed(ServerPlayer player, BaseGirlEntity girl, JsonObject line) {
      return !(line.has("fresh") && line.get("fresh").getAsBoolean())
         || PlayerProgress.of(player).reputationWith("freshday:" + girl.getUUID()) != today(player);
   }

   static String saidKey(BaseGirlEntity girl, String id) {
      return "said:" + girl.getUUID() + ":" + id;
   }

   /// Girls with a main dialogue file (`dialogue/<girl>.json`): the ones who talk. Wild girls with only a folder of
   /// remarks over their heads don't count (no lookalike names for every second goblin, [Kinds]).
   private static volatile java.util.Set<String> mainFiles = java.util.Set.of();

   /// Whether her type has a dialogue file of her own.
   public static boolean hasLines(BaseGirlEntity girl) {
      return mainFiles.contains(girl.sceneFolder());
   }

   /// Which actions some line or choice of each girl type offers (`"unlock": "<action>"`), by scene folder; rebuilt on
   /// data reload. An action no line of hers offers opens with the bond level alone ([Bond#isOpen]).
   private static volatile Map<String, java.util.Set<String>> offered = Map.of();

   /// Whether a line or choice of her file offers this action (`strip`, `followme`, `setnewhome`, `garter`).
   /// Every action her lines can offer (their `unlock`s), for testing shortcuts (`/bond max`).
   public static java.util.Set<String> allOffers(BaseGirlEntity girl) {
      return offered.getOrDefault(girl.sceneFolder(), java.util.Set.of());
   }

   public static boolean offers(BaseGirlEntity girl, String action) {
      java.util.Set<String> actions = offered.get(girl.sceneFolder());
      return actions != null && actions.contains(action);
   }

   private static void collectUnlocks(JsonElement element, java.util.Set<String> into) {
      if (element == null || element.isJsonNull()) {
         return;
      }

      if (element.isJsonArray()) {
         for (JsonElement child : element.getAsJsonArray()) {
            collectUnlocks(child, into);
         }
      } else if (element.isJsonObject()) {
         for (Map.Entry<String, JsonElement> field : element.getAsJsonObject().entrySet()) {
            if (field.getKey().equals("unlock") && field.getValue().isJsonPrimitive()) {
               for (String action : field.getValue().getAsString().split(",")) {
                  into.add(action.trim());
               }
            } else {
               collectUnlocks(field.getValue(), into);
            }
         }
      }
   }

   /// Whether she may say this line (`when.kind`, `original` when not given; `any` = original or lookalike - see [Kinds]).
   static boolean kindAllowed(BaseGirlEntity girl, JsonObject line) {
      JsonObject when = line.getAsJsonObject("when");
      String wants = when != null && when.has("kind") ? when.get("kind").getAsString() : "original";
      String is = Kinds.kind(girl);
      return wants.equals(is) || wants.equals("any") && !is.equals("daughter");
   }

   private static List<JsonObject> linesOf(BaseGirlEntity girl) {
      return lines.getOrDefault(girl.sceneFolder(), List.of());
   }

   private static JsonObject find(BaseGirlEntity girl, String id) {
      if (id.startsWith(TOPIC_LINE)) {
         id = id.substring(TOPIC_LINE.length());
      }

      for (JsonObject line : linesOf(girl)) {
         if (id.equals(line.get("id").getAsString())) {
            return line;
         }
      }

      return null;
   }

   /// SERVER: she says something on her own (an `ambient` line that fits, if any) - into his chat. True if she did.
   public static boolean bark(ServerPlayer player, BaseGirlEntity girl) {
      return barkLine(player, girl, pick(player, girl, true, null));
   }

   /// The amount of the event she is reacting to ([#react]), for `amount_min` / `amount_max`.
   private static int eventAmount;

   /// SERVER: she saw him do something (`drank`: a filled condom, `amount` its loads) - she remembers it, and says
   /// her line for it (lines with `"on": "<event>"`, said only then), into his chat. False when she has none.
   public static boolean react(ServerPlayer player, BaseGirlEntity girl, String event, int amount) {
      remember(player, girl, event, 1);
      eventAmount = amount;
      try {
         return barkLine(player, girl, pick(player, girl, true, event));
      } finally {
         eventAmount = 0;
      }
   }

   private static boolean barkLine(ServerPlayer player, BaseGirlEntity girl, JsonObject line) {
      if (line == null) {
         return false;
      }

      String id = line.get("id").getAsString();
      if (!line.has("once") || line.get("once").getAsBoolean()) {
         PlayerProgress.update(player, progress -> progress.unlock(saidKey(girl, id)));
      }

      apply(player, girl, line);
      String text = String.join(" ", beats(line)).replaceAll("\\[[a-z]+:[^\\]]*\\]", "");
      if (!com.goonercraft.entity.GirlVoice.mayChat(girl)) {   // out of a scene: over her head, not in his chat
         bubble(player, girl, fill(text, player, girl));
         return true;
      }

      player.sendSystemMessage(net.minecraft.network.chat.Component.literal(com.goonercraft.entity.GirlVoice.tag(girl) + " " + fill(text, player, girl)));
      return true;
   }

   private static JsonObject pick(ServerPlayer player, BaseGirlEntity girl, boolean ambient) {
      return pick(player, girl, ambient, null);
   }

   private static JsonObject pick(ServerPlayer player, BaseGirlEntity girl, boolean ambient, String event) {
      return pick(player, girl, ambient, event, false);
   }

   /// `storyOnly`: no small talk ([#chatter]), so what she still has to tell comes before her daily filler.
   private static JsonObject pick(ServerPlayer player, BaseGirlEntity girl, boolean ambient, String event, boolean storyOnly) {
      PlayerProgress progress = PlayerProgress.of(player);
      List<JsonObject> best = new ArrayList<>();
      int bestPriority = Integer.MIN_VALUE;
      for (JsonObject line : linesOf(girl)) {
         if (line.has("reply_only") && line.get("reply_only").getAsBoolean() || line.has("topic") || storyOnly && chatter(line)) {
            continue;
         }

         String on = line.has("on") ? line.get("on").getAsString() : null;
         if (!java.util.Objects.equals(on, event)) {   // event lines only for their event, and only they then
            continue;
         }

         if (event == null && (line.has("ambient") && line.get("ambient").getAsBoolean()) != ambient) {
            continue;
         }

         boolean once = !line.has("once") || line.get("once").getAsBoolean();
         if (once && progress.isUnlocked(saidKey(girl, line.get("id").getAsString()))) {
            continue;
         }

         if (!kindAllowed(girl, line) || !holds(player, girl, line.getAsJsonObject("when")) || !freshAllowed(player, girl, line)) {
            continue;
         }

         int priority = score(line);
         if (priority > bestPriority) {
            best.clear();
            bestPriority = priority;
         }

         if (priority == bestPriority) {
            best.add(line);
         }
      }

      return freshest(player, girl, best);
   }

   private static List<JsonObject> choicesFor(ServerPlayer player, BaseGirlEntity girl, JsonObject line) {
      List<JsonObject> shown = new ArrayList<>();
      if (line.has("choices")) {
         addChoices(player, girl, line.get("choices"), shown, 0);
      }

      return shown.size() > 4 ? shown.subList(0, 4) : shown;   // her box has room for four
   }

   /// Adds the choices that fit now: a list of choices, where `{"include": "<set>"}` (or the whole `choices` as a set's
   /// name) stands for one of her `choice_sets`.
   private static void addChoices(ServerPlayer player, BaseGirlEntity girl, JsonElement choices, List<JsonObject> shown, int depth) {
      if (depth > 4) {
         return;
      }

      if (choices.isJsonPrimitive()) {
         JsonArray set = choiceSets.getOrDefault(girl.sceneFolder(), Map.of()).get(choices.getAsString());
         if (set != null) {
            addChoices(player, girl, set, shown, depth + 1);
         }

         return;
      }

      for (JsonElement element : choices.getAsJsonArray()) {
         JsonObject choice = element.getAsJsonObject();
         if (choice.has("include")) {
            addChoices(player, girl, choice.get("include"), shown, depth + 1);
         } else if (holds(player, girl, choice.getAsJsonObject("when"))) {
            shown.add(choice);
         }
      }
   }

   // --- conditions -------------------------------------------------------------------------------------------------

   /// Condition `holding`: this stack's item id contains the text (either hand is checked).
   static boolean holdingItem(net.minecraft.world.item.ItemStack stack, String text) {
      return !stack.isEmpty() && BuiltInRegistries.ITEM.getKey(stack.getItem()).getPath().contains(text);
   }

   static boolean holds(ServerPlayer player, BaseGirlEntity girl, JsonObject when) {
      if (when == null) {
         return true;
      }

      Level level = player.level();
      int bond = Bond.level(player, girl);
      for (Map.Entry<String, JsonElement> entry : when.entrySet()) {
         JsonElement v = entry.getValue();
         boolean ok = switch (entry.getKey()) {
            case "bond_min" -> bond >= v.getAsInt();
            case "bond_max" -> bond <= v.getAsInt();
            case "health_below" -> player.getHealth() / player.getMaxHealth() < v.getAsFloat();
            case "night" -> level.isDarkOutside() == v.getAsBoolean();
            case "married" -> (girl instanceof com.goonercraft.entity.VillagerWomanEntity woman && woman.isMarried()) == v.getAsBoolean();
            case "rain" -> level.isRaining() == v.getAsBoolean();
            case "thunder" -> level.isThundering() == v.getAsBoolean();
            case "dimension" -> level.dimension().identifier().getPath().equals(v.getAsString());
            case "away_days_min" -> awayDays(player, girl) >= v.getAsInt();
            case "first_meeting" -> (PlayerProgress.of(player).reputationWith("bondday:" + girl.getUUID()) == 0) == v.getAsBoolean();
            case "girl_nearby" -> nearby(player, girl, v.getAsString()) != null;
            case "pregnant" -> Pregnancy.isPregnant(girl) == v.getAsBoolean();
            case "has" -> has(player, v.getAsString());
            case "hearts_min" -> heartGirls(player) >= v.getAsInt();   // Lewd Hearts of that many different girls on him
            case "hearts_max" -> heartGirls(player) <= v.getAsInt();
            case "holding" -> holdingItem(player.getMainHandItem(), v.getAsString()) || holdingItem(player.getOffhandItem(), v.getAsString());
            case "her_master" -> player.getUUID().toString().equals(girl.getEntityData().get(com.goonercraft.entity.BaseGirlEntity.MASTER)) == v.getAsBoolean();
            case "wearing" -> wearing(player, v.getAsString());
            case "biome" -> level.getBiome(player.blockPosition()).unwrapKey().map(k -> k.identifier().getPath().contains(v.getAsString())).orElse(false);
            case "on_fire" -> player.isOnFire() == v.getAsBoolean();
            case "sneaking" -> player.isCrouching() == v.getAsBoolean();
            case "in_water" -> player.isInWater() == v.getAsBoolean();
            case "hungry" -> (player.getFoodData().getFoodLevel() < 7) == v.getAsBoolean();
            case "chance" -> girl.getRandom().nextFloat() < v.getAsFloat();
            case "opened" -> Bond.isOpen(player, girl, v.getAsString());
            case "amount_min" -> eventAmount >= v.getAsInt();
            case "amount_max" -> eventAmount <= v.getAsInt();
            case "not_opened" -> !Bond.isOpen(player, girl, v.getAsString());
            case "said" -> PlayerProgress.of(player).isUnlocked(saidKey(girl, v.getAsString()));
            case "not_said" -> !PlayerProgress.of(player).isUnlocked(saidKey(girl, v.getAsString()));
            case "time" -> v.getAsString().equals(timeOfDay(level));
            case "away_days_max" -> awayDays(player, girl) <= v.getAsInt();
            case "quest_active" -> PlayerProgress.of(player).quests().values().stream().anyMatch(state -> !"done".equals(state)) == v.getAsBoolean();
            case "bond_points_min" -> Bond.points(player, girl) >= v.getAsInt();
            case "talks_min" -> talksToday(player, girl) >= v.getAsInt();
            case "talks_max" -> talksToday(player, girl) <= v.getAsInt();
            case "story" -> com.goonercraft.story.Story.has(player, v.getAsString());
            case "not_story" -> !com.goonercraft.story.Story.has(player, v.getAsString());
            case "following" -> girl.hasMaster() == v.getAsBoolean();
            case "health_girl_below" -> girl.getHealth() / girl.getMaxHealth() < v.getAsFloat();
            case "kind" -> true;   // kindAllowed
            case "met_lookalike" -> PlayerProgress.of(player).isUnlocked("met:lookalike:" + girl.sceneFolder()) == v.getAsBoolean();
            case "met_original" -> {
               java.util.UUID original = Kinds.original(girl.sceneFolder());
               yield (original != null && !original.equals(girl.getUUID()) && PlayerProgress.of(player).reputationWith("bondday:" + original) > 0) == v.getAsBoolean();
            }
            case "near_lookalike" -> nearKind(girl, "lookalike") == v.getAsBoolean();
            case "near_original" -> nearKind(girl, "original") == v.getAsBoolean();
            case "original_bond_min" -> {
               java.util.UUID original = Kinds.original(girl.sceneFolder());
               yield original != null && Bond.level(PlayerProgress.of(player).reputationWith("bond:" + original)) >= v.getAsInt();
            }
            case "recent" -> {
               boolean all = true;
               for (Map.Entry<String, JsonElement> e : v.getAsJsonObject().entrySet()) {
                  all &= eventAge(player, e.getKey()) <= e.getValue().getAsInt();
               }

               yield all;
            }
            case "event_min" -> {
               boolean all = true;
               for (Map.Entry<String, JsonElement> e : v.getAsJsonObject().entrySet()) {
                  all &= PlayerProgress.of(player).reputationWith("ev:" + e.getKey()) >= e.getValue().getAsInt();
               }

               yield all;
            }
            case "discovered" -> PlayerProgress.of(player).hasDiscovered(v.getAsString());
            case "temper" -> java.util.Arrays.asList(v.getAsString().split(",")).contains(temper(girl, player.level()));
            case "mood_min" -> mood(player, girl) >= v.getAsInt();
            case "mood_max" -> mood(player, girl) <= v.getAsInt();
            case "met" -> {
               boolean all = true;
               for (String kind : v.getAsString().split(",")) {
                  all &= PlayerProgress.of(player).isUnlocked("metkind:" + kind.trim());
               }

               yield all;
            }
            case "not_met" -> !PlayerProgress.of(player).isUnlocked("metkind:" + v.getAsString());
            case "bond_with" -> {
               boolean all = true;
               for (Map.Entry<String, JsonElement> b : v.getAsJsonObject().entrySet()) {
                  all &= PlayerProgress.of(player).reputationWith("bondkind:" + b.getKey()) >= b.getValue().getAsInt();
               }

               yield all;
            }
            case "kind_memory" -> {
               boolean all = true;
               for (Map.Entry<String, JsonElement> m : v.getAsJsonObject().entrySet()) {
                  all &= PlayerProgress.of(player).reputationWith("kmem:" + m.getKey()) >= m.getValue().getAsInt();
               }

               yield all;
            }
            case "asked" -> {
               boolean all = true;
               for (Map.Entry<String, JsonElement> a : v.getAsJsonObject().entrySet()) {
                  int want = a.getValue().getAsInt();
                  int n = PlayerProgress.of(player).reputationWith(askedKey(girl, a.getKey()));
                  all &= want == 0 ? n == 0 : n >= want;
               }

               yield all;
            }
            case "asked_any" -> PlayerProgress.of(player).reputationWith("topicasked:" + v.getAsString()) > 0;
            case "not_asked_any" -> PlayerProgress.of(player).reputationWith("topicasked:" + v.getAsString()) == 0;
            case "heard_from" -> PlayerProgress.of(player).isUnlocked("heardfrom:" + v.getAsString());
            case "knows" -> knowsTopic(player, v.getAsString());
            case "advancement" -> hasAdvancement(player, v.getAsString());
            case "days_known_min" -> daysKnown(player, girl) >= v.getAsInt();
            case "days_known_max" -> daysKnown(player, girl) <= v.getAsInt();
            case "flag" -> {
               boolean all = true;
               for (Map.Entry<String, JsonElement> f : v.getAsJsonObject().entrySet()) {
                  int want = f.getValue().getAsJsonPrimitive().isBoolean() ? (f.getValue().getAsBoolean() ? 1 : 0) : f.getValue().getAsInt();
                  all &= want == 0 ? flag(player, girl, f.getKey()) == 0 : flag(player, girl, f.getKey()) >= want;
               }

               yield all;
            }
            case "flag_max" -> {
               boolean all = true;
               for (Map.Entry<String, JsonElement> f : v.getAsJsonObject().entrySet()) {
                  all &= flag(player, girl, f.getKey()) <= f.getValue().getAsInt();
               }

               yield all;
            }
            case "days_since" -> {
               boolean all = true;
               for (Map.Entry<String, JsonElement> d : v.getAsJsonObject().entrySet()) {
                  all &= daysSince(player, girl, d.getKey()) >= d.getValue().getAsInt();
               }

               yield all;
            }
            case "memory" -> {
               boolean all = true;
               for (Map.Entry<String, JsonElement> m : v.getAsJsonObject().entrySet()) {
                  all &= memory(player, girl, m.getKey()) >= m.getValue().getAsInt();
               }

               yield all;
            }
            case "quest" -> {
               boolean all = true;
               for (Map.Entry<String, JsonElement> q : v.getAsJsonObject().entrySet()) {
                  String state = PlayerProgress.of(player).questState(q.getKey());
                  all &= "none".equals(q.getValue().getAsString()) ? state == null : q.getValue().getAsString().equals(state);
               }

               yield all;
            }
            default -> {
               Main.LOGGER.warn("Dialogue: unknown condition {}", entry.getKey());
               yield true;
            }
         };
         if (!ok) {
            return false;
         }
      }

      return true;
   }

   /// `morning` (6-10 o'clock), `day`, `evening` (18-21) or `night`.
   static String timeOfDay(Level level) {
      long t = level.getOverworldClockTime() % 24000L;
      return t < 4000L ? "morning" : t < 12000L ? "day" : t < 15000L ? "evening" : t < 22500L ? "night" : "morning";
   }

   /// Whether he wears armor whose id has this in it (`true` = any armor).
   static boolean wearing(ServerPlayer player, String what) {
      for (net.minecraft.world.entity.EquipmentSlot slot : new net.minecraft.world.entity.EquipmentSlot[]{
         net.minecraft.world.entity.EquipmentSlot.HEAD, net.minecraft.world.entity.EquipmentSlot.CHEST,
         net.minecraft.world.entity.EquipmentSlot.LEGS, net.minecraft.world.entity.EquipmentSlot.FEET}) {
         ItemStack piece = player.getItemBySlot(slot);
         if (!piece.isEmpty() && ("true".equals(what) || BuiltInRegistries.ITEM.getKey(piece.getItem()).getPath().contains(what))) {
            return true;
         }
      }

      return false;
   }

   /// Days since he last talked to her (0 when he never did, or did today).
   static int awayDays(ServerPlayer player, BaseGirlEntity girl) {
      int last = PlayerProgress.of(player).reputationWith("bondday:" + girl.getUUID());
      int today = (int)(player.level().getGameTime() / 24000L) + 1;
      return last == 0 ? 0 : Math.max(0, today - last);
   }

   /// Whether another girl of her type within 12 blocks is the original / a lookalike ([Kinds]).
   static boolean nearKind(BaseGirlEntity girl, String kind) {
      for (BaseGirlEntity other : girl.level().getEntitiesOfClass(BaseGirlEntity.class, girl.getBoundingBox().inflate(12.0))) {
         if (other != girl && other.getType() == girl.getType() && Kinds.kind(other).equals(kind)) {
            return true;
         }
      }

      return false;
   }

   /// Another girl within 12 blocks of her (`true` = any, else that entity id path), or null.
   static BaseGirlEntity nearby(ServerPlayer player, BaseGirlEntity girl, String which) {
      for (BaseGirlEntity other : girl.level().getEntitiesOfClass(BaseGirlEntity.class, girl.getBoundingBox().inflate(12.0))) {
         if (other != girl && ("true".equals(which) || which.equals(other.sceneFolder()))) {
            return other;
         }
      }

      return null;
   }

   // --- effects ----------------------------------------------------------------------------------------------------

   private static void apply(ServerPlayer player, BaseGirlEntity girl, JsonObject effects) {
      if (effects.has("gate")) {   // before the bond: the points of this scene may carry him over
         String gate = "gate:" + girl.getUUID() + ":" + effects.get("gate").getAsInt();
         PlayerProgress.update(player, progress -> progress.unlock(gate));
      }

      if (effects.has("set")) {
         for (Map.Entry<String, JsonElement> f : effects.getAsJsonObject("set").entrySet()) {
            setFlag(player, girl, f.getKey(), f.getValue().getAsJsonPrimitive().isBoolean()
               ? (f.getValue().getAsBoolean() ? 1 : 0) : f.getValue().getAsInt());
         }
      }

      if (effects.has("inc")) {
         String f = effects.get("inc").getAsString();
         setFlag(player, girl, f, flag(player, girl, f) + 1);
      }

      if (effects.has("bond")) {
         Bond.add(player, girl, effects.get("bond").getAsInt());
      }

      if (effects.has("story")) {
         for (String flag : effects.get("story").getAsString().split(",")) {
            com.goonercraft.story.Story.set(player, flag.trim());
         }
      }

      if (effects.has("quest")) {
         String[] quest = effects.get("quest").getAsString().split("=", 2);
         PlayerProgress.update(player, progress -> progress.withQuest(quest[0], quest.length > 1 ? quest[1] : "active"));
      }

      if (effects.has("take")) {
         take(player, effects.get("take").getAsString());
      }

      if (effects.has("give")) {
         ItemStack stack = stack(effects.get("give").getAsString());
         if (!stack.isEmpty() && !player.getInventory().add(stack)) {
            player.spawnAtLocation((net.minecraft.server.level.ServerLevel)player.level(), stack);
         }
      }

      if (effects.has("remember")) {
         remember(player, girl, effects.get("remember").getAsString(), 1);
      }

      if (effects.has("unlock")) {
         Bond.open(player, girl, effects.get("unlock").getAsString());
      }

      if (effects.has("forget")) {
         String event = effects.get("forget").getAsString();
         remember(player, girl, event, -memory(player, girl, event));
      }

      if (effects.has("learn")) {   // she mentioned something he can ask the girls about now
         for (String topic : effects.get("learn").getAsString().split(",")) {
            String key = "topic:" + topic.trim();
            PlayerProgress.update(player, progress -> progress.unlock(key));
         }
      }

      if (effects.has("mood")) {
         addMood(player, girl, effects.get("mood").getAsInt());
      }
   }

   private static ItemStack stack(String spec) {
      String[] parts = spec.split("\\*", 2);
      Item item = BuiltInRegistries.ITEM.getValue(Identifier.parse(parts[0]));
      return new ItemStack(item, parts.length > 1 ? Integer.parseInt(parts[1]) : 1);
   }

   /// `item*count`, or several of them comma separated (all needed).
   /// How many different girls' Lewd Hearts he carries (condition `hearts_min` / `hearts_max`; the lighter takes five).
   static int heartGirls(ServerPlayer player) {
      int n = 0;
      for (net.minecraft.world.item.Item heart : com.goonercraft.item.LewdHeartItem.HEARTS.values()) {
         if (player.getInventory().countItem(heart) > 0) {
            n++;
         }
      }

      return n;
   }

   static boolean has(ServerPlayer player, String spec) {
      if (player.getAbilities().instabuild) {
         return true;
      }

      for (String one : spec.split(",")) {
         ItemStack want = stack(one.trim());
         if (player.getInventory().countItem(want.getItem()) < want.getCount()) {
            return false;
         }
      }

      return true;
   }

   private static void take(ServerPlayer player, String spec) {
      if (player.getAbilities().instabuild) {
         return;
      }

      for (String one : spec.split(",")) {
         takeOne(player, one.trim());
      }
   }

   private static void takeOne(ServerPlayer player, String spec) {
      ItemStack want = stack(spec);
      int left = want.getCount();
      var inventory = player.getInventory();
      for (int i = 0; i < inventory.getContainerSize() && left > 0; i++) {
         ItemStack stack = inventory.getItem(i);
         if (stack.is(want.getItem())) {
            int taken = Math.min(left, stack.getCount());
            stack.shrink(taken);
            left -= taken;
         }
      }
   }

   static String fill(String text, ServerPlayer player, BaseGirlEntity girl) {
      BaseGirlEntity other = text.contains("{other}") ? nearby(player, girl, "true") : null;
      if (text.contains("{nick}")) {
         JsonObject voice = voices.get(girl.sceneFolder());
         String nick = player.getName().getString();
         if (voice != null && voice.has("nick") && !voice.getAsJsonArray("nick").isEmpty()) {
            JsonArray nicks = voice.getAsJsonArray("nick");
            nick = nicks.get(Math.min(nicks.size() - 1, Bond.level(player, girl))).getAsString().replace("{player}", nick);
         }

         text = text.replace("{nick}", nick);
      }

      if (text.contains("{held}")) {
         ItemStack held = player.getMainHandItem().isEmpty() ? player.getOffhandItem() : player.getMainHandItem();
         text = text.replace("{held}", held.isEmpty() ? "nothing" : held.getHoverName().getString().toLowerCase(java.util.Locale.ROOT));
      }

      if (text.contains("{biome}")) {
         String biome = player.level().getBiome(player.blockPosition()).unwrapKey().map(k -> k.identifier().getPath()).orElse("here");
         text = text.replace("{biome}", biome.replace('_', ' '));
      }

      if (text.contains("{days_known}")) {
         text = text.replace("{days_known}", String.valueOf(Math.max(1, daysKnown(player, girl))));
      }

      if (text.contains("{husband}") && girl instanceof com.goonercraft.entity.VillagerWomanEntity woman) {
         text = woman.withHusband(text);   // a married village woman's husband by name (her chat lines did this already)
      }

      return text.replace("{player}", player.getName().getString())
         .replace("{name}", girl.getName().getString())
         .replace("{other}", other == null ? "her" : other.getName().getString());
   }
}
