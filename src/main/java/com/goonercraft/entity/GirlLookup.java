package com.goonercraft.entity;

import com.goonercraft.client.entity.PortEntityClient;
import com.goonercraft.compat.PortSide;
import com.goonercraft.util.GirlIndex;
import java.util.ArrayList;
import java.util.ConcurrentModificationException;
import java.util.List;
import java.util.UUID;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;

/// Finding girls: every girl of a side, a girl by her id, the girl a player is in a scene with. The server's girls by
/// id come from [GirlIndex]; the client's from the client entity list. [BaseGirlEntity] keeps its old static names as
/// delegates (100+ callers).
public final class GirlLookup {
   private GirlLookup() {
   }

   /// The girls of the side this runs on, for code without a level at hand: the server's on the server thread,
   /// else this client's. With a level, [#getGirlEntityList(Level)] says the side.
   public static List<BaseGirlEntity> getGirlEntityList() {
      return getGirlEntityList(!PortSide.onServerThread());
   }

   /// The girls of the level's side (every server level's, or this client's).
   public static List<BaseGirlEntity> getGirlEntityList(Level level) {
      return getGirlEntityList(level.isClientSide());
   }

   /// A new list each call (removing from it changes nothing).
   public static List<BaseGirlEntity> getGirlEntityList(boolean clientSide) {
      if (clientSide) {
         return getClientGirls();
      }

      ArrayList<BaseGirlEntity> girls = new ArrayList<>();
      if (PortSide.server() == null) {
         return girls;
      }

      for (ServerLevel world : PortSide.server().getAllLevels()) {
         for (Entity entity : world.getAllEntities()) {
            if (entity instanceof BaseGirlEntity girl) {
               girls.add(girl);
            }
         }
      }

      return girls;
   }

   private static List<BaseGirlEntity> getClientGirls() {
      return PortSide.isClientDist() ? PortEntityClient.clientEntities() : new ArrayList<>();
   }

   /// This client's girl with that id; null on the server thread (as before: that thread only sees server girls).
   public static BaseGirlEntity getClientGirlEntity(UUID girlId) {
      if (girlId == null || PortSide.onServerThread()) {
         return null;
      }

      for (BaseGirlEntity girl : getGirlEntityList(true)) {
         if (girl != null && girl.level().isClientSide() && girl.getGirlId().equals(girlId)) {
            return girl;
         }
      }

      return null;
   }

   /// The server's girl with that id (O(1), [GirlIndex]); null when not called on the server thread.
   public static BaseGirlEntity getServerGirlEntity(UUID girlId) {
      if (girlId == null || !PortSide.onServerThread()) {
         return null;
      }

      return GirlIndex.server(girlId);
   }

   /// The girls with that id on the side this runs on (the server's through [GirlIndex]).
   public static ArrayList<BaseGirlEntity> girlList(UUID girlId) {
      ArrayList<BaseGirlEntity> girls = new ArrayList<>();
      if (girlId != null && PortSide.onServerThread()) {
         BaseGirlEntity girl = GirlIndex.server(girlId);
         if (girl != null) {
            girls.add(girl);
         }

         return girls;
      }

      try {
         for (BaseGirlEntity girl : getGirlEntityList(true)) {
            if (girl != null && girl.getGirlId().equals(girlId)) {
               girls.add(girl);
            }
         }
      } catch (ConcurrentModificationException ex) {
         System.out.println("had a ConcurrentModificationException while cycling through the girl list... hopefully nothin borke owo");
         ex.printStackTrace();
      }

      return girls;
   }

   public static BaseGirlEntity getCompanionInteractingWithPlayer(Player player) {
      return player == null ? null : getGirlByUUID(player.getUUID());
   }

   public static BaseGirlEntity getGirlByUUID(@Nonnull UUID uuid) {
      return getGirlByUUID(uuid, (Boolean)null);
   }

   public static BaseGirlEntity getGirlByUUID(@Nonnull UUID uuid, Boolean serverOnly) {
      try {
         for (BaseGirlEntity girl : getGirlEntityList()) {
            if (!girl.isRemoved() && uuid.equals(girl.getInteractionPlayerUUID())) {
               if (serverOnly == null) {
                  return girl;
               }

               boolean isRemote = girl.level().isClientSide();
               if (isRemote && !serverOnly) {
                  return girl;
               }

               if (!isRemote && serverOnly) {
                  return girl;
               }
            }
         }
      } catch (ConcurrentModificationException ex) {
      }

      return null;
   }

   @Nullable
   public static BaseGirlEntity getActiveSceneInfo(@Nonnull UUID uuid) {
      boolean noServer = PortSide.server() == null;

      try {
         for (BaseGirlEntity girl : getGirlEntityList()) {
            if (!girl.isRemoved()) {
               boolean isRemote = girl.level().isClientSide();
               if (isRemote == noServer && uuid.equals(girl.getInteractionPlayerUUID())) {
                  return girl;
               }
            }
         }
      } catch (ConcurrentModificationException ex) {
      }

      return null;
   }

   public static BaseGirlEntity getActiveSceneInfo(@Nonnull Player player) {
      return getActiveSceneInfo(player.getUUID());
   }
}
