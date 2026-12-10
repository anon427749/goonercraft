package com.goonercraft.progress;

import com.goonercraft.entity.BaseGirlEntity;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.player.Player;

/// The bond between a player and one girl (STORY.md, "the bond loop"): points she gives for time spent together, in
/// levels that open her actions. Every girl has her own - two Jennys are two bonds. Stored in the player's
/// [PlayerProgress] (`reputation` under `bond:<her uuid>`), so it is saved, kept on death and synced to his client,
/// which shows it as the bar over her menu and locks the actions above his level.
///
/// | level | name | her lines can offer |
/// |---|---|---|
/// | 0 | stranger | (talking, her services without a gate) |
/// | 1 | acquaintance | stripping |
/// | 2 | friend | follow me (she fights for you) |
/// | 3 | lover | set new home; her services cost half |
/// | 4 | devoted | the condom garter; her services are free |
///
/// A level only opens the talks: the action itself opens when she offers it ([#open]). A girl's character file can
/// gate her scenes too (`bond_gates`, e.g. Jenny: blowjob as a friend, boobjob as a lover, doggy when devoted).
///
/// Points: talking to her (once a Minecraft day), finishing a service with her (a lot the first time for each service,
/// a little after); quests and gifts add theirs later (roadmap 3).
public final class Bond {
   /// Points needed for each level.
   public static final int[] THRESHOLDS = {0, 20, 60, 120, 200};
   public static final int MAX = THRESHOLDS.length - 1;
   static final int TALK = 3;
   static final int SERVICE_FIRST = 15;
   static final int SERVICE_AGAIN = 3;

   private Bond() {
   }

   static String key(BaseGirlEntity girl) {
      return "bond:" + girl.getUUID();
   }

   /// No bond with her at all: she is a player (Gender Fluid), not a girl he gets to know: no levels, no locks, no
   /// prices, no points.
   public static boolean none(BaseGirlEntity girl) {
      return girl != null && girl.playerOwned();
   }

   /// His bond points with her; in creative she is devoted to him (the top level), whatever he really has.
   public static int points(Player player, BaseGirlEntity girl) {
      return player != null && player.isCreative() ? THRESHOLDS[MAX] : stored(player, girl);
   }

   /// The points he really has with her (creative or not).
   public static int stored(Player player, BaseGirlEntity girl) {
      return PlayerProgress.of(player).reputationWith(key(girl));
   }

   public static int level(int points) {
      int level = 0;
      while (level < MAX && points >= THRESHOLDS[level + 1]) {
         level++;
      }

      return level;
   }

   public static int level(Player player, BaseGirlEntity girl) {
      return level(points(player, girl));
   }

   /// Whether the level goes after her name: the client setting ([com.goonercraft.ClientConfig#SHOW_BOND_LEVEL]).
   static boolean showLevel() {
      try {
         return com.goonercraft.ClientConfig.SHOW_BOND_LEVEL.get();
      } catch (IllegalStateException notLoaded) {
         return true;
      }
   }

   /// After her name tag: ` [Lv.N]`, his bond level with her - once he has talked to her ("" before).
   public static String tag(Player player, BaseGirlEntity girl) {
      if (player == null || none(girl) || !showLevel() || PlayerProgress.of(player).reputationWith("bondday:" + girl.getUUID()) == 0) {
         return "";
      }

      return " §e[Lv." + level(player, girl) + "]§r";
   }

   /// The level's name (a lang key's text), in the level's colour ([#color]).
   public static Component name(int level) {
      return Component.translatable("goonercraft.bond.level." + level).withColor(color(level) & 0xFFFFFF);
   }

   /// Each level's colour (ARGB): stranger grey, acquaintance yellow, friend green, lover pink, devoted dark red.
   public static int color(int level) {
      return switch (Math.max(0, Math.min(MAX, level))) {
         case 0 -> 0xFFAAAAAA;
         case 1 -> 0xFFFFFF55;
         case 2 -> 0xFF55FF55;
         case 3 -> 0xFFFF6EB4;
         default -> 0xFFB00000;
      };
   }

   /// Points he loses when he hurts her.
   static final int HURT = 5;
   /// Days he may stay away before she starts drifting away from him, and points lost per day after that (at most
   /// [#MISSED_MAX] at once).
   static final int AWAY_GRACE = 3;
   static final int AWAY_PER_DAY = 3;
   static final int MISSED_MAX = 30;

   /// How far into the current level (0..1; 1 at the top level).
   public static float progress(int points) {
      int level = level(points);
      if (level >= MAX) {
         return 1.0F;
      }

      return (points - THRESHOLDS[level]) / (float)(THRESHOLDS[level + 1] - THRESHOLDS[level]);
   }

   /// The level an action of her menu needs (`action.names.*`; 0 = none). The garter: [#GARTER].
   public static int required(BaseGirlEntity girl, String action) {
      com.goonercraft.character.CharacterDefinition character = girl.scenes().character();
      Integer gate = character == null ? null : character.bondGates.get(action);
      return gate != null ? gate : required(action);
   }

   /// The default gates (girls whose character file has no `bond_gates` for it).
   public static int required(String action) {
      return switch (action) {
         case "action.names.strip" -> 1;
         case "action.names.followme", "action.names.stopfollowme", "action.names.equipment" -> 2;
         case "action.names.setnewhome", "action.names.gohome" -> 3;
         default -> 0;
      };
   }

   /// The condom garter's level.
   public static final int GARTER = 4;

   /// Whether her menu lets him use this action: the actions above her basic services aren't bought with levels but
   /// come out of what they talk about - a line of hers (at the right level) offers it, and its choice unlocks it
   /// ([#open], dialogue effect `unlock`). Until then her menu shows it as `???`.
   public static boolean allows(Player player, BaseGirlEntity girl, String action) {
      if (none(girl)) {
         return true;   // a player: everything of hers is his to ask for (he says yes or no himself)
      }

      String service = serviceOpener(girl, action);
      if (service != null) {   // one of her services: open once she has offered it (then it is paid, see #price)
         return isOpen(player, girl, service);
      }

      return required(girl, action) == 0 || isOpen(player, girl, opener(shortName(action)));
   }

   /// The offer that opens one of her scene services, or null when no line of hers offers services of that kind (her
   /// services are open then, only paid). Her own scenes open with their own offer (`cowgirl`); a community pack scene
   /// opens with the first offered scene of the same kind (vaginal, anal, or the rest), so the packs follow her story.
   public static String serviceOpener(BaseGirlEntity girl, String action) {
      String own = shortName(action);
      if (com.goonercraft.dialogue.Dialogue.offers(girl, own)) {
         return own;
      }

      com.goonercraft.scene.SceneDefinition scene = girl.scenes().byMenu(action);
      if (scene == null) {
         return null;
      }

      String any = null;
      for (com.goonercraft.scene.SceneDefinition other : girl.scenes().all()) {
         if (other.menu == null || other == scene) {
            continue;
         }

         String name = shortName(other.menu);
         if (!com.goonercraft.dialogue.Dialogue.offers(girl, name)) {
            continue;
         }

         if (other.vaginal == scene.vaginal && other.anal == scene.anal) {
            return name;
         }

         if (any == null) {
            any = name;
         }
      }

      return any;
   }

   /// Whether she wants a condom on him for this scene first: vaginal, and he is not yet devoted to her.
   public static boolean wantsCondom(Player player, BaseGirlEntity girl, com.goonercraft.scene.SceneDefinition scene) {
      return scene != null && scene.vaginal && !girl.wildGirl() && !none(girl) && level(player, girl) < MAX;
   }

   /// What a paid service of hers costs him now: the full price, half (rounded up) once they are lovers, nothing when
   /// he is devoted to her. Empty: free.
   public static net.minecraft.world.item.ItemStack price(Player player, BaseGirlEntity girl, net.minecraft.world.item.ItemStack full) {
      if (full == null || full.isEmpty()) {
         return net.minecraft.world.item.ItemStack.EMPTY;
      }

      int level = level(player, girl);
      if (level >= MAX) {
         return net.minecraft.world.item.ItemStack.EMPTY;
      }

      return level >= 3 ? full.copyWithCount((full.getCount() + 1) / 2) : full.copy();
   }

   /// The offer that opens an action: her gear and stopping her come with "follow me" (she fights for him then), going
   /// home with "set new home" (a home they chose together); the others open themselves.
   static String opener(String action) {
      return switch (action) {
         case "equipment", "stopfollowme" -> "followme";
         case "gohome" -> "setnewhome";
         default -> action;
      };
   }

   /// `strip` of `action.names.strip`.
   public static String shortName(String action) {
      return action.substring(action.lastIndexOf('.') + 1);
   }

   static String openKey(BaseGirlEntity girl, String action) {
      return "act:" + girl.getUUID() + ":" + action;
   }

   /// Whether she offered him this (`strip`, `followme`, `setnewhome`, `garter`).
   /// A girl none of whose lines offers it (no dialogue file yet, or not this action) opens it with the bond level alone,
   /// so strip, follow and home don't stay locked forever for her.
   public static boolean isOpen(Player player, BaseGirlEntity girl, String action) {
      if (player.isCreative() || PlayerProgress.of(player).isUnlocked(openKey(girl, action))) {
         return true;   // in creative she offers him everything
      }

      if (com.goonercraft.dialogue.Dialogue.offers(girl, action)) {
         return false;
      }

      int needs = action.equals("garter") ? GARTER : required(girl, "action.names." + action);
      return level(player, girl) >= needs;
   }

   /// SERVER: she offers him this now (a dialogue choice): it opens in her menu, and he hears and reads about it.
   public static void open(ServerPlayer player, BaseGirlEntity girl, String action) {
      // stored already: nothing to do (not isOpen: in creative that is always true, so /bond max there stored nothing
      // and every offer was shut again in survival)
      if (PlayerProgress.of(player).isUnlocked(openKey(girl, action))) {
         return;
      }

      PlayerProgress.update(player, progress -> progress.unlock(openKey(girl, action)));
      player.sendOverlayMessage(Component.translatable("goonercraft.bond.opened", girl.getName(),
         Component.translatable(action.equals("garter") ? "goonercraft.bond.garter" : "action.names." + action)));
      player.level().playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.PLAYER_LEVELUP, SoundSource.PLAYERS, 0.6F, 1.6F);
   }

   /// SERVER: adds points (negative: takes them, never below 0); on a new level he hears it and reads its name, on a
   /// lost one too.
   public static void add(ServerPlayer player, BaseGirlEntity girl, int amount) {
      if (none(girl)) {
         return;
      }

      if ((girl instanceof com.goonercraft.entity.GalathEntity || girl instanceof com.goonercraft.entity.AmalythEntity) && girl.hasMaster()) {
         return;   // his tamed slave (Galath, Amalyth): no bond with her (her menu says so), no level messages
      }

      int before = stored(player, girl);
      if (amount > 0) {   // a level her file gates (a scene of hers opens it) stops the points just below it
         for (int level = level(before) + 1; level <= MAX; level++) {
            if (com.goonercraft.dialogue.Dialogue.gateClosed(player, girl, level)) {
               amount = Math.min(amount, Math.max(0, THRESHOLDS[level] - 1 - before));
               break;
            }
         }
      }

      int change = Math.max(amount, -before);
      if (change == 0) {
         return;
      }

      PlayerProgress.update(player, progress -> progress.addReputation(key(girl), change));
      int now = before + change;
      if (level(now) > level(before)) {
         player.sendOverlayMessage(Component.translatable("goonercraft.bond.up", girl.getName(), name(level(now))));
         player.level().playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.PLAYER_LEVELUP, SoundSource.PLAYERS, 0.6F, 1.2F);
         if (level(now) >= MAX) {   // she trusts him completely: her LewdHeart
            com.goonercraft.story.Story.heartFor(player, girl);
         }
      } else if (level(now) < level(before)) {
         player.sendOverlayMessage(Component.translatable("goonercraft.bond.down", girl.getName(), name(level(now))));
         player.level().playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.NOTE_BLOCK_BASS.value(), SoundSource.PLAYERS, 0.8F, 0.6F);
      }
   }

   /// SERVER: he hurt her - she trusts him less (and says so, a line `"on": "hurt"` of hers).
   public static void hurt(ServerPlayer player, BaseGirlEntity girl) {
      if (none(girl)) {
         return;
      }

      if (PlayerProgress.of(player).reputationWith("bondday:" + girl.getUUID()) == 0) {
         return;   // they haven't met
      }

      add(player, girl, -HURT);
      com.goonercraft.dialogue.Dialogue.react(player, girl, "hurt", 1);
   }

   /// SERVER: he talked to her (opened her menu) - points once per Minecraft day.
   public static void talked(ServerPlayer player, BaseGirlEntity girl) {
      if (none(girl) || com.goonercraft.entity.BondLock.blocks(girl, player)) {
         return;
      }

      com.goonercraft.entity.BondLock.start(player, girl);   // their first talk: she is getting close to him now

      String day = "bondday:" + girl.getUUID();
      int today = (int)(player.level().getGameTime() / 24000L) + 1;   // days of play, not the clock: /time set skips none
      if (PlayerProgress.of(player).reputationWith(day) == today) {
         return;
      }

      int last = PlayerProgress.of(player).reputationWith(day);
      int away = last == 0 ? 0 : today - last;
      if (away > AWAY_GRACE && stored(player, girl) > 0) {   // he left her alone too long: she drifted a little
         int lost = Math.min(MISSED_MAX, (away - AWAY_GRACE) * AWAY_PER_DAY);
         add(player, girl, -lost);
         player.sendSystemMessage(Component.translatable("goonercraft.bond.missed", girl.getName(), away, lost).withStyle(net.minecraft.ChatFormatting.GRAY));
      }

      PlayerProgress.update(player, progress -> progress.addReputation(day, today - progress.reputationWith(day)));
      add(player, girl, TALK);
   }

   /// SERVER: a service with her finished (`scene` its id): a lot the first time, a little after.
   public static void served(ServerPlayer player, BaseGirlEntity girl, String scene) {
      if (none(girl)) {
         return;
      }

      String first = "served:" + girl.getUUID() + ":" + scene;
      boolean firstTime = !PlayerProgress.of(player).isUnlocked(first);
      if (firstTime) {
         PlayerProgress.update(player, progress -> progress.unlock(first));
      }

      PlayerProgress.update(player, progress -> progress.discover("scene:" + scene));   // the index shows the scenes he did
      boolean devotedBefore = level(stored(player, girl)) >= MAX;
      add(player, girl, firstTime ? SERVICE_FIRST : SERVICE_AGAIN);
      com.goonercraft.dialogue.Dialogue.remember(player, girl, "scenes", 1);
      if (devotedBefore) {   // (the service that made her Devoted already gave one in add)
         com.goonercraft.story.Story.heartFor(player, girl);
      }
   }
}
