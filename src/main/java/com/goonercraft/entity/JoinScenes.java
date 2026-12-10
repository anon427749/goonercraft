package com.goonercraft.entity;

import com.goonercraft.networking.PacketHandler;
import com.goonercraft.networking.SetPlayerMovementPacket;
import com.goonercraft.scene.SceneDefinition;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

/// A second player joins a running scene (the baseline: Jenny's doggy, the joiner in front of her, in her mouth).
///
/// A scene file offers it with a `join` block: `menu` (lang key of the menu entry), `pose` (right, up, forward, yaw,
/// pitch: he is put in front of her face, where his rig is, lifted by `up`, turned by `yaw` from her facing, looking
/// down by `pitch`; right / forward are unused) and `animations` (her animation while
/// one is joined, per animation of the scene: `animation.jenny.doggyslow` -> `..._join`, made by tools/join_rig.py with
/// a second rig `steve_j` in her model). A joiner can come in at any step of the scene; his body shows while one of
/// those animations plays (before that he waits at his spot).
///
/// Flow: another player right-clicks her mid-scene -> her join menu (client) -> `joinRequest` (server: [#request]) ->
/// her partner is asked yes/no (the Gender Fluid invite box) -> yes: [#accept] (he is [BaseGirlEntity#JOINER], held at
/// the pose, his body drawn by `steve_j` in his skin). Her partner keeps steering the scene; the joiner leaves with
/// Right Shift twice (`joinLeave`). When her scene ends, or he goes away, he is let go ([#release], [#tick]).
public final class JoinScenes {
   /// The joiner's rig in her model (tools/join_rig.py).
   public static final String RIG = "steve_j";
   /// Blocks a joiner may be from her to ask.
   static final double REACH = 8.0;
   private static final Map<String, Join> JOINS = new ConcurrentHashMap<>();
   private static final Join NONE = new Join(null, null, Map.of(), Map.of(), 0, null);
   /// The text [BaseGirlEntity#JOINER] ends with while he finishes ([#finish]).
   static final String CUMMING = "|cum";
   /// SERVER: the players held in a girl's scene as her joiner ([#Events]).
   private static final java.util.Set<UUID> HELD = ConcurrentHashMap.newKeySet();
   /// SERVER: when each girl's joiner began his own finish (game time), by girl id.
   private static final Map<Integer, Long> FINISHED_AT = new ConcurrentHashMap<>();

   private JoinScenes() {
   }

   /// A scene file's `join` block. `finishes`: her animation -> the one where he finishes on his own while her
   /// partner goes on (`<base>_joincum`, his part `finish_seconds` long); `mouth`: her bone his cum comes out of.
   public record Join(String menu, double[] pose, Map<String, String> animations, Map<String, String> finishes,
      int finishTicks, String mouth) {
   }

   /// The scene's join block, or null.
   public static Join of(SceneDefinition scene) {
      if (scene == null) {
         return null;
      }

      Join join = JOINS.computeIfAbsent(scene.id + "|" + scene.json.hashCode(), key -> parse(scene));
      return join == NONE ? null : join;
   }

   private static Join parse(SceneDefinition scene) {
      try {
         JsonObject root = JsonParser.parseString(scene.json).getAsJsonObject();
         if (!root.has("join")) {
            return NONE;
         }

         JsonObject join = root.getAsJsonObject("join");
         double[] pose = new double[]{0.0, 0.0, 1.2, 180.0, 30.0};
         if (join.has("pose")) {
            var list = join.getAsJsonArray("pose");
            for (int i = 0; i < Math.min(pose.length, list.size()); i++) {
               pose[i] = list.get(i).getAsDouble();
            }
         }

         Map<String, String> animations = new HashMap<>();
         for (Map.Entry<String, JsonElement> entry : join.getAsJsonObject("animations").entrySet()) {
            animations.put(entry.getKey(), entry.getValue().getAsString());
         }

         Map<String, String> finishes = new HashMap<>();
         if (join.has("finishes")) {
            for (Map.Entry<String, JsonElement> entry : join.getAsJsonObject("finishes").entrySet()) {
               finishes.put(entry.getKey(), entry.getValue().getAsString());
            }
         }

         int finishTicks = (int)Math.round(20.0 * (join.has("finish_seconds") ? join.get("finish_seconds").getAsDouble() : 5.0));
         String mouth = join.has("mouth") ? join.get("mouth").getAsString() : null;
         return new Join(join.get("menu").getAsString(), pose, Map.copyOf(animations), Map.copyOf(finishes), finishTicks, mouth);
      } catch (RuntimeException e) {
         com.goonercraft.Main.LOGGER.warn("[join] bad join block in {}: {}", scene.id, e.toString());
         return NONE;
      }
   }

   // ============================================================ who

   /// The player who joined her scene, or null (both sides: synced).
   public static UUID joiner(BaseGirlEntity girl) {
      String id = girl.getEntityData().get(BaseGirlEntity.JOINER);
      int bar = id.indexOf('|');
      try {
         return id.isEmpty() ? null : UUID.fromString(bar < 0 ? id : id.substring(0, bar));
      } catch (IllegalArgumentException e) {
         return null;
      }
   }

   /// Whether her joiner is finishing on his own now (both sides: synced).
   public static boolean finishing(BaseGirlEntity girl) {
      return girl.getEntityData().get(BaseGirlEntity.JOINER).endsWith(CUMMING);
   }

   /// Her animation now with a joiner (`animation` = what her scene plays without one): its `_join` twin (`_joincum`
   /// while he finishes on his own), or itself.
   public static String animation(BaseGirlEntity girl, String animation) {
      if (joiner(girl) == null) {
         return animation;
      }

      Join join = of(girl.scenes().scene());
      if (join == null) {
         return animation;
      }

      String joined = finishing(girl) && join.finishes().containsKey(animation) ? join.finishes().get(animation) : join.animations().get(animation);
      if (joined == null) {
         return animation;
      }

      return joined;
   }

   /// How far in front of her (blocks, along her facing) the joiner stands: his rig's place in her model.
   static final double JOINER_AHEAD = 1.75;

   /// Whether there is no room for a joiner: where he would stand (in front of her face) is still bed (she lies along
   /// it, not with her head at its end). Both sides work it out the same way (her anchor, her facing, the blocks).
   public static boolean noRoom(BaseGirlEntity girl) {
      Vec3 base = girl.isAnchored() ? girl.getTargetPosition() : girl.position();
      Vec3 at = base.add(Vec3.directionFromRotation(0.0F, girl.getYawRotation()).scale(JOINER_AHEAD));
      net.minecraft.core.BlockPos feet = net.minecraft.core.BlockPos.containing(at.x, base.y + 0.1, at.z);
      return girl.level().getBlockState(feet).getBlock() instanceof net.minecraft.world.level.block.BedBlock;
   }

   /// Whether the joiner's rig shows now: someone joined and her animation has him in it.
   public static boolean rigShows(BaseGirlEntity girl) {
      return joiner(girl) != null && joinable(girl);
   }

   /// Whether her scene is at a point a joiner can be in (its step plays one of the join's animations).
   public static boolean joinable(BaseGirlEntity girl) {
      Join join = of(girl.scenes().scene());
      SceneDefinition.Step step = girl.scenes().step();
      return join != null && step != null && (join.animations().containsKey(step.animation)
         || step.jumpAnimation != null && join.animations().containsKey(step.jumpAnimation));
   }

   /// Why `player` can't join her scene now, or null: she is in a joinable scene with someone else, nobody joined yet,
   /// and he is near and in no scene of his own.
   public static String refusal(BaseGirlEntity girl, Player player) {
      UUID partner = girl.getInteractionPlayerUUID();
      if (partner == null || girl.getCurrentAction() == Action.NULL || of(girl.scenes().scene()) == null) {
         return "not joinable now";   // (any step of a scene with a join: before he is in her animation he waits at his spot)
      }

      if (!girl.isAnchored() || noRoom(girl)) {
         return "no room";   // still on her way to the bed, or the bed goes on in front of her face: he'd stand in it
      }

      if (partner.equals(player.getUUID()) || player.getUUID().equals(girl.playerOwner())) {
         return "her own partner";
      }

      if (joiner(girl) != null) {
         return "someone joined";
      }

      if (player.distanceToSqr(girl) > REACH * REACH || BaseGirlEntity.getActiveSceneInfo(player) != null
         || com.goonercraft.genderfluid.GenderFluid.girlOf(player) != null) {
         return "not free";
      }

      return null;
   }

   /// The menu entry a player gets for her now (her join's `menu`), or null.
   public static String offer(BaseGirlEntity girl, Player player) {
      if (refusal(girl, player) != null) {
         return null;
      }

      Join join = of(girl.scenes().scene());
      return join == null ? null : join.menu();
   }

   // ============================================================ server

   /// SERVER: `from` picked the join in her menu: who is asked (yes: [#accept]) is her partner, or, when she is a
   /// player (Gender Fluid), she herself.
   public static void request(ServerPlayer from, BaseGirlEntity girl) {
      String why = refusal(girl, from);
      Join join = of(girl.scenes().scene());
      ServerPlayer partner = player(girl, girl.playerOwned() ? girl.playerOwner() : girl.getInteractionPlayerUUID());
      com.goonercraft.Main.LOGGER.info("[join] {} asks to join {}'s scene: {}", from.getName().getString(), girl.getName().getString(),
         why != null ? why : partner == null ? "nobody to ask" : "asking " + partner.getName().getString());
      if (why != null || join == null || partner == null) {
         from.sendOverlayMessage(Component.translatable("goonercraft.join.cannot", girl.getName()));
         return;
      }

      com.goonercraft.genderfluid.GenderFluid.askJoin(from, partner, girl, join.menu());
   }

   /// SERVER: her partner said yes (or no) to `from` joining.
   public static void answered(BaseGirlEntity girl, ServerPlayer from, ServerPlayer partner, boolean yes) {
      if (!yes) {
         from.sendOverlayMessage(Component.translatable("goonercraft.genderfluid.declined", partner.getName().getString()));
         return;
      }

      if (refusal(girl, from) != null) {
         from.sendOverlayMessage(Component.translatable("goonercraft.join.cannot", girl.getName()));
         return;
      }

      accept(girl, from);
   }

   /// SERVER: `player` is in her scene from now on: held at the join's pose, his body her `steve_j` rig.
   public static void accept(BaseGirlEntity girl, ServerPlayer player) {
      Join join = of(girl.scenes().scene());
      if (join == null) {
         return;
      }

      girl.getEntityData().set(BaseGirlEntity.JOINER, player.getUUID().toString());
      Vec3 at = position(girl, join);
      float yaw = girl.getYawRotation() + (float)join.pose()[3];
      player.setNoGravity(true);
      player.noPhysics = true;
      HELD.add(player.getUUID());
      player.teleportTo((net.minecraft.server.level.ServerLevel)girl.level(), at.x, at.y, at.z, java.util.Set.of(), yaw, (float)join.pose()[4], false);
      if (!(player instanceof net.neoforged.neoforge.common.util.FakePlayer)) {   // (the Steve bot has no client)
         PacketHandler.networkWrapper.sendTo(new SetPlayerMovementPacket(false), player);
      }
      player.sendOverlayMessage(Component.translatable("goonercraft.join.joined", girl.getName()));
      com.goonercraft.Main.LOGGER.info("[join] {} joined {}'s scene", player.getName().getString(), girl.getName().getString());
   }

   /// SERVER: the joiner leaves her scene (his Right Shift, her scene over, he went away): his body is his own again.
   public static void release(BaseGirlEntity girl) {
      UUID id = joiner(girl);
      girl.getEntityData().set(BaseGirlEntity.JOINER, "");
      FINISHED_AT.remove(girl.getId());
      if (id != null) {
         HELD.remove(id);
         ServerPlayer player = player(girl, id);
         if (player instanceof net.neoforged.neoforge.common.util.FakePlayer) {
            player.noPhysics = false;
            player.setNoGravity(false);
         } else if (player != null) {
            com.goonercraft.networking.ResetGirlPacket.Handler.resetGirls(player);
            com.goonercraft.Main.LOGGER.info("[join] {} left {}'s scene", player.getName().getString(), girl.getName().getString());
         }
      }
   }

   /// SERVER, `joinLeave`: the joiner himself leaves.
   public static void leave(ServerPlayer player, BaseGirlEntity girl) {
      if (player.getUUID().equals(joiner(girl))) {
         release(girl);
      }
   }

   /// SERVER, `joinFinish`: his meter went over the top: he finishes in her mouth on his own (her `_joincum`
   /// animation) while her partner goes on, and is let go after it ([#tick]). Nothing when her own finish is already
   /// playing: he finishes with her partner then.
   public static void finish(ServerPlayer player, BaseGirlEntity girl) {
      Join join = of(girl.scenes().scene());
      SceneDefinition.Step step = girl.scenes().step();
      if (join == null || step == null || !player.getUUID().equals(joiner(girl)) || finishing(girl)
         || !join.finishes().containsKey(step.animation)) {
         return;
      }

      girl.getEntityData().set(BaseGirlEntity.JOINER, player.getUUID() + CUMMING);
      FINISHED_AT.put(girl.getId(), girl.level().getGameTime());
      com.goonercraft.Main.LOGGER.info("[join] {} finishes in {}'s mouth", player.getName().getString(), girl.getName().getString());
   }

   /// SERVER, every AI tick of a girl: lets her joiner go once her scene is over or past him, or he is gone.
   public static void tick(BaseGirlEntity girl) {
      UUID id = joiner(girl);
      if (id == null) {
         return;
      }

      ServerPlayer player = player(girl, id);
      Join join = of(girl.scenes().scene());
      boolean over = girl.getInteractionPlayerUUID() == null || girl.getCurrentAction() == Action.NULL || join == null;
      Long finished = FINISHED_AT.get(girl.getId());
      if (finished != null && join != null && girl.level().getGameTime() - finished > join.finishTicks()) {
         over = true;   // he finished on his own: his part is over, her scene goes on
      }

      if (player == null || !player.isAlive() || player.level() != girl.level() || player.distanceToSqr(girl) > 36.0 || over) {
         release(girl);
      }
   }

   /// SERVER: a player in her level by id (the Steve bot too: a fake player is in the level, not the player list).
   static ServerPlayer player(BaseGirlEntity girl, UUID id) {
      return id != null && girl.level().getPlayerByUUID(id) instanceof ServerPlayer player ? player : null;
   }

   /// Where the joiner stands: her position + the join's pose, turned by her yaw.
   public static Vec3 position(BaseGirlEntity girl, Join join) {
      // (in front of her face, where his rig is: her facing; `pose` only lifts him, its yaw turns him to her)
      Vec3 base = girl.isAnchored() ? girl.getTargetPosition() : girl.getPositionVector();
      return base.add(Vec3.directionFromRotation(0.0F, girl.getYawRotation()).scale(JOINER_AHEAD)).add(0.0, join.pose()[1], 0.0);
   }

   /// SERVER: a joiner stays without collisions. Minecraft turns a player's `noPhysics` back off at the start of each
   /// of his ticks, so the server pushed him out of the bed edge or block his spot touched while his client held him
   /// in it: his view shook. It is set again after every tick of his.
   @net.neoforged.fml.common.EventBusSubscriber(modid = com.goonercraft.Main.MODID)
   public static final class Events {
      private Events() {
      }

      @net.neoforged.bus.api.SubscribeEvent
      public static void onPlayerTick(net.neoforged.neoforge.event.tick.PlayerTickEvent.Post event) {
         if (event.getEntity() instanceof ServerPlayer player && HELD.contains(player.getUUID())) {
            player.noPhysics = true;
            player.setNoGravity(true);
            player.fallDistance = 0.0;
         }
      }

      @net.neoforged.bus.api.SubscribeEvent
      public static void onLogout(net.neoforged.neoforge.event.entity.player.PlayerEvent.PlayerLoggedOutEvent event) {
         HELD.remove(event.getEntity().getUUID());
      }
   }
}
