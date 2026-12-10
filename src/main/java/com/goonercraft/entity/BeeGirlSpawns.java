package com.goonercraft.entity;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.animal.bee.Bee;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;

/// SERVER: bee girls come from the bees: a vanilla bee first appearing in the world (from its nest, an egg, a natural
/// spawn) is a bee girl instead one time in [#CHANCE]. Each bee is rolled once (a tag on it, kept when it goes in and
/// out of its hive), so a bee stays a bee. Game bus (util.ForgeEventHandler).
public class BeeGirlSpawns {
   static final float CHANCE = 0.12F;
   static final String ROLLED = "goonercraft_bee_rolled";

   @SubscribeEvent
   public void onJoin(EntityJoinLevelEvent event) {
      if (!(event.getEntity() instanceof Bee bee) || !(event.getLevel() instanceof ServerLevel level) || event.loadedFromDisk()
         || bee.entityTags().contains(ROLLED)) {
         return;
      }

      bee.addTag(ROLLED);
      if (bee.isBaby() || level.getRandom().nextFloat() >= CHANCE) {
         return;
      }

      event.setCanceled(true);
      var girl = com.goonercraft.girl.GirlTypes.BEE.get().create(level, EntitySpawnReason.CONVERSION);
      if (girl != null) {
         girl.snapTo(bee.getX(), bee.getY(), bee.getZ(), bee.getYRot(), 0.0F);
         level.addFreshEntity(girl);
      }
   }
}
