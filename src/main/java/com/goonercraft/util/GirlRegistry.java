package com.goonercraft.util;

import com.goonercraft.entity.BaseGirlEntity;
import java.util.HashMap;
import java.util.UUID;

/**
 * <b>Role.</b> Global girl UUID registry (girlId -> entity instance). Kept in
 * sync by {@link BaseGirlEntity} (register on spawn, unregister on removal) and
 * cleared on world close. Used by {@code setLocallyRegistered} and fast UUID
 * lookups that must not scan the entity list.
 * <p>
 * <b>Pitfall.</b> The registry is a plain static map — entries must be removed
 * when girls despawn or stale references keep dead entities alive. Do not use it
 * across worlds.
 */
public class GirlRegistry {
   static HashMap<UUID, BaseGirlEntity> girlsById = new HashMap<>();

   public static void registerGirl(BaseGirlEntity girl) {
      girlsById.put(girl.getGirlId(), girl);
   }

   public static void unregisterGirl(BaseGirlEntity girl) {
      girlsById.remove(girl.getGirlId());
   }

   public static void clearAll() {
      girlsById.clear();
   }

   public static BaseGirlEntity getGirl(UUID uuid) {
      return girlsById.get(uuid);
   }
}
