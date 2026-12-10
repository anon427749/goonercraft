package com.goonercraft.entity;

import com.goonercraft.compat.PortSide;
import java.util.ConcurrentModificationException;
import java.util.UUID;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent.PlayerChangedDimensionEvent;

public class GoblinEvents {
   // the 1.12 `@SideOnly(Side.CLIENT)` handlers: client.entity.GoblinClientEvents (client listeners)

   @SubscribeEvent
   public void onPlayerChangedDimension(PlayerChangedDimensionEvent event) {
      Player player = event.getEntity();
      UUID uuid = player.getUUID();
      int dimension = PortSide.dimensionId(event.getTo());
      Level world = player.level();
      GoblinEntity existing = null;

      try {
         for (BaseGirlEntity girl : BaseGirlEntity.getGirlEntityList()) {
            if (!girl.world.isClientSide() && girl instanceof GoblinEntity) {
               GoblinEntity goblin = (GoblinEntity)girl;
               if (uuid.equals(goblin.getOwnerUUID())) {
                  String modelCode = goblin.getCustomModelCode();
                  String partCode = goblin.getCustomPartListCode();
                  existing = goblin;
                  existing.setOwnerUUID(null);
                  existing.setInteractionPlayerUUID(null);
                  existing.setCurrentAction(Action.NULL);
                  // old `dimension = dimension; forceSpawn = true`: the new entity is created in the player's new level
                  GoblinEntity newGoblin = new GoblinEntity(world);
                  newGoblin.setCustomModelCode(modelCode);
                  newGoblin.setCustomPartListCode(partCode);
                  newGoblin.entityDataManager.set(GoblinEntity.IS_TAMED, true);
                  world.addFreshEntity(newGoblin);
                  newGoblin.setPositionAndUpdate(player.getX(), player.getY(), player.getZ());
                  newGoblin.setOwnerUUID(uuid);
                  newGoblin.setCurrentAction(Action.SHOULDER_IDLE);
                  break;
               }
            }
         }
      } catch (ConcurrentModificationException ex) {
      }

      if (existing != null) {
         existing.discard();
         BaseGirlEntity.getGirlEntityList().remove(existing);
      }
   }

   // 1.12 LivingAttackEvent → LivingIncomingDamageEvent
   @SubscribeEvent
   public void onLivingAttack(LivingIncomingDamageEvent event) {
      DamageSource source = event.getSource();
      // 1.12 DamageSource.OUT_OF_WORLD also served the /kill command (now GENERIC_KILL)
      if (!source.is(DamageTypes.FELL_OUT_OF_WORLD) && !source.is(DamageTypes.GENERIC_KILL)) {
         LivingEntity living = event.getEntity();
         if (living instanceof GoblinEntity) {
            GoblinEntity goblin = (GoblinEntity)living;
            if (goblin.getOwnerUUID() != null) {
               event.setCanceled(true);
            }
         }
      }
   }

}
