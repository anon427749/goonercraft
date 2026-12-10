package com.goonercraft.entity;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;

/// SERVER: his bound girls fight with him. A mob that hurts him, or one he hurts, becomes the target of his Galath
/// (her own tamed fight: GalathFight#tickFlightCombat) and his Amalyth (her void bolts, AmalythEntity#tickAssist),
/// when they are near (within [#RANGE]). Never players, never his own girls. Game bus (util.ForgeEventHandler).
public class CompanionAssist {
   static final double RANGE = 32.0;
   /// The wither skeleton guards the boss girls raise (EnergyBallEntity): they never turn on a girl, even when her
   /// own attacks hit them.
   public static final String GUARD_TAG = "goonercraft_guard";

   @SubscribeEvent
   public void onTarget(net.neoforged.neoforge.event.entity.living.LivingChangeTargetEvent event) {
      if (event.getEntity().entityTags().contains(GUARD_TAG) && event.getNewAboutToBeSetTarget() instanceof BaseGirlEntity) {
         event.setCanceled(true);
      }
   }

   @SubscribeEvent
   public void onGuardHit(LivingIncomingDamageEvent event) {
      if (event.getEntity() instanceof BaseGirlEntity && event.getSource().getEntity() != null
         && event.getSource().getEntity().entityTags().contains(GUARD_TAG)) {
         event.setCanceled(true);   // a guard's stray swing never hurts her
      }
   }

   @SubscribeEvent
   public void onHurt(LivingIncomingDamageEvent event) {
      LivingEntity victim = event.getEntity();
      if (victim.level().isClientSide() || !(event.getSource().getEntity() instanceof LivingEntity attacker) || attacker == victim) {
         return;
      }

      if (victim instanceof ServerPlayer master && !(attacker instanceof Player)) {
         assist(master, attacker);   // something hurt him
      } else if (attacker instanceof ServerPlayer master && !(victim instanceof Player)) {
         assist(master, victim);     // he hit something
      }
   }

   static void assist(ServerPlayer master, LivingEntity target) {
      if (!target.isAlive() || target instanceof BaseGirlEntity girl && master.getUUID().equals(girl.getMasterUUID())) {
         return;
      }

      for (BaseGirlEntity girl : master.level().getEntitiesOfClass(BaseGirlEntity.class, master.getBoundingBox().inflate(RANGE))) {
         if (girl == target || !master.getUUID().equals(girl.getMasterUUID()) || girl.getInteractionPlayerUUID() != null || girl.isVehicle()) {
            continue;
         }

         if (girl instanceof GalathEntity galath) {
            GalathFight.assist(galath, target);
         } else if (girl instanceof AmalythEntity amalyth) {
            amalyth.assist(target);
         }
      }
   }
}
