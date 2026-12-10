package com.goonercraft.entity;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.world.entity.player.Player;

/// SERVER: one wild girl at a time per player (the snow girl, the bee, the slime catch players themselves). The user:
/// two girls hit with the potion must not both go for him at once. A girl going for a player claims him and renews the
/// claim every tick she keeps at it; any other wild girl leaves him alone until the claim has gone stale (the first
/// gave up) or he is free again after his scene. A player in a scene is never free.
public final class WildCatch {
   /// Ticks a claim lasts without being renewed.
   static final long STALE = 40L;
   static final Map<UUID, Claim> CLAIMS = new HashMap<>();

   record Claim(UUID girl, long at) {
   }

   private WildCatch() {
   }

   /// True when `girl` may go for `player` now (and claims him for her): he is in no scene and no other wild girl
   /// holds a fresh claim on him.
   public static boolean claim(Player player, BaseGirlEntity girl) {
      if (player == null || player.isSpectator() || BaseGirlEntity.getActiveSceneInfo(player) != null) {
         return false;
      }

      long now = girl.level().getGameTime();
      Claim held = CLAIMS.get(player.getUUID());
      if (held != null && !held.girl().equals(girl.getUUID()) && now - held.at() <= STALE) {
         return false;
      }

      CLAIMS.put(player.getUUID(), new Claim(girl.getUUID(), now));
      return true;
   }

   /// `girl` stopped going for `player` (caught him, or gave up).
   public static void release(Player player, BaseGirlEntity girl) {
      if (player != null) {
         CLAIMS.computeIfPresent(player.getUUID(), (k, held) -> held.girl().equals(girl.getUUID()) ? null : held);
      }
   }
}
