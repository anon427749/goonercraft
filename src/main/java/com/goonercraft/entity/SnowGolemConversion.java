package com.goonercraft.entity;

import com.goonercraft.potion.HornyPotion;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.LightningBolt;
import net.minecraft.world.entity.animal.golem.SnowGolem;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.entity.living.MobEffectEvent;

/// How the snow girl comes into the world: a snowman hit by the horny potion (thrown splash / lingering potion, or any
/// other way the effect lands on it) is struck by lightning and turns into her - same spot, same facing, keeps a name
/// tag. The lightning is visual only (no fire, no damage). SERVER; registered in `ForgeEventHandler`.
public class SnowGolemConversion {
   @SubscribeEvent
   public void onEffectAdded(MobEffectEvent.Added event) {
      if (!(event.getEntity() instanceof SnowGolem golem) || !(golem.level() instanceof ServerLevel level)) {
         return;
      }

      if (event.getEffectInstance().getEffect().value() != HornyPotion.HORNY_POTION.get()) {
         return;
      }

      // not while the effect is being applied: replace the snowman right after
      level.getServer().execute(() -> convert(level, golem));
   }

   static void convert(ServerLevel level, SnowGolem golem) {
      if (golem.isRemoved()) {
         return;
      }

      LightningBolt bolt = EntityTypes.LIGHTNING_BOLT.create(level, EntitySpawnReason.TRIGGERED);
      if (bolt != null) {
         bolt.snapTo(golem.getX(), golem.getY(), golem.getZ(), 0.0F, 0.0F);
         bolt.setVisualOnly(true);
         level.addFreshEntity(bolt);
      }

      SnowGirlEntity girl = new SnowGirlEntity(level);
      girl.snapTo(golem.getX(), golem.getY(), golem.getZ(), golem.getYRot(), 0.0F);
      girl.setYHeadRot(golem.getYRot());
      if (golem.hasCustomName()) {
         girl.setCustomName(golem.getCustomName());
      }

      level.addFreshEntity(girl);
      golem.discard();
   }
}
