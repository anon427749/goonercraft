package com.goonercraft.entity;

import java.util.UUID;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;

/// One player per girl: the first player who starts getting close to her (talks to her, [com.goonercraft.progress.Bond#talked])
/// is the one she bonds with ([BaseGirlEntity#BONDING], saved with her), and from then on other players can't use her
/// (her menu, talking, her services): she tells them she is getting close to someone already. A girl with a master is
/// her master's the same way. Not for girls nobody bonds with: wild girls, villager women (they only sell), a player's
/// own girl body (Gender Fluid). Joining a scene of hers ([JoinScenes]) still asks her partner as before.
public final class BondLock {
   private BondLock() {
   }

   /// Whether a girl like her bonds with one player at all.
   public static boolean applies(BaseGirlEntity girl) {
      return !girl.playerOwned() && !girl.wildGirl() && !(girl instanceof VillagerWomanEntity) && !(girl instanceof SelfEntity);
   }

   /// The player she bonds with: who started it, else her master; null for nobody yet.
   public static UUID with(BaseGirlEntity girl) {
      String raw = girl.getEntityData().get(BaseGirlEntity.BONDING);
      int bar = raw.indexOf('|');
      String id = raw.isEmpty() ? girl.getEntityData().get(BaseGirlEntity.MASTER) : bar < 0 ? raw : raw.substring(0, bar);
      try {
         return id == null || id.isEmpty() ? null : UUID.fromString(id);
      } catch (IllegalArgumentException e) {
         return null;
      }
   }

   /// That player's name as it was when they started (for the message to the others).
   public static String name(BaseGirlEntity girl) {
      String raw = girl.getEntityData().get(BaseGirlEntity.BONDING);
      int bar = raw.indexOf('|');
      if (bar >= 0) {
         return raw.substring(bar + 1);
      }

      UUID id = with(girl);
      Player player = id == null ? null : girl.level().getPlayerByUUID(id);
      return player != null ? player.getName().getString() : "someone";
   }

   /// Whether `player` can't use her: she bonds with someone else.
   public static boolean blocks(BaseGirlEntity girl, Player player) {
      if (player == null || !applies(girl)) {
         return false;
      }

      UUID with = with(girl);
      return with != null && !with.equals(player.getUUID());
   }

   /// The line a player she turns away sees.
   public static Component refusal(BaseGirlEntity girl) {
      return Component.translatable("goonercraft.bond.taken", girl.getName(), name(girl));
   }

   /// SERVER: `player` starts getting close to her (her first talk with him): she is his from now on, unless she
   /// already is someone's.
   public static void start(ServerPlayer player, BaseGirlEntity girl) {
      if (applies(girl) && with(girl) == null) {
         take(player, girl);
      }
   }

   /// SERVER: she bonds with `player`, whoever it was before (`/bond`).
   public static void take(ServerPlayer player, BaseGirlEntity girl) {
      girl.getEntityData().set(BaseGirlEntity.BONDING, player.getUUID() + "|" + player.getName().getString());
   }
}
