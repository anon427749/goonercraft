package com.goonercraft.util;

import com.goonercraft.compat.PortSide;
import com.goonercraft.entity.BaseGirlEntity;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import javax.annotation.Nullable;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;

/// The server's girls by girl id (`BaseGirlEntity.getGirlId`), so a packet finds its girl without scanning every
/// entity of every level. Server thread only. Kept by `BaseGirlEntity.onAddedToLevel` / `onRemovedFromLevel` and a
/// change of her synced id; a lookup that misses falls back to the old scan (and remembers what it finds), so a girl
/// the index somehow lost is still found. Cleared when the server stops (`Main.onWorldClosed`).
///
/// [GirlRegistry] is something else: the client's preview girls (screens).
public final class GirlIndex {
   private static final Map<UUID, BaseGirlEntity> BY_ID = new HashMap<>();

   private GirlIndex() {
   }

   public static void add(BaseGirlEntity girl) {
      BY_ID.put(girl.getGirlId(), girl);
   }

   public static void remove(BaseGirlEntity girl) {
      BY_ID.values().removeIf(g -> g == girl);
   }

   /// Her id changed (loaded from NBT after she joined, or minted): drop the old key.
   public static void reindex(BaseGirlEntity girl) {
      remove(girl);
      add(girl);
   }

   public static void clear() {
      BY_ID.clear();
   }

   /// The girl with this id in a server level, or null.
   @Nullable
   public static BaseGirlEntity server(UUID girlId) {
      BaseGirlEntity girl = BY_ID.get(girlId);
      if (girl != null && !girl.isRemoved() && !girl.level().isClientSide() && girlId.equals(girl.getGirlId())) {
         return girl;
      }

      girl = scan(girlId);
      if (girl != null) {
         BY_ID.put(girlId, girl);
      } else {
         BY_ID.remove(girlId);
      }

      return girl;
   }

   @Nullable
   private static BaseGirlEntity scan(UUID girlId) {
      MinecraftServer server = PortSide.server();
      if (server == null) {
         return null;
      }

      for (ServerLevel level : server.getAllLevels()) {
         for (Entity entity : level.getAllEntities()) {
            if (entity instanceof BaseGirlEntity girl && girlId.equals(girl.getGirlId())) {
               return girl;
            }
         }
      }

      return null;
   }
}
