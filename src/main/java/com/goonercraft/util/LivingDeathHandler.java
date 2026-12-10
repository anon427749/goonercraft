package com.goonercraft.util;

import com.goonercraft.entity.BaseGirlEntity;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;

/**
 * Forge death handler: cleans dead girls out of the global girl list
 * ({@code BaseGirlEntity.GLOBAL_GIRL_CACHE} / getGirlEntityList removals)
 * and handles girl-specific death bookkeeping.
 */
public class LivingDeathHandler {
   @SubscribeEvent(priority = EventPriority.LOW)
   public void onLivingDeath(LivingDeathEvent event) {
      if (event.getEntity() instanceof BaseGirlEntity) {
         BaseGirlEntity girl = (BaseGirlEntity)event.getEntity();
         BaseGirlEntity.getGirlEntityList().remove(girl);
      }
   }
}
