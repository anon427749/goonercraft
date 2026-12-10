package com.goonercraft.util;

import com.goonercraft.entity.BaseGirlEntity;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.player.Player;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;

/**
 * <b>Role.</b> Combat protection for girls: girls in an active scene (interaction
 * partner set) cannot be hurt by normal sources; a player
 * standing within 1 block of the girl he owns is likewise invulnerable (except
 * void/succubus damage). Prevents scene-breaking damage and griefing during
 * animations.
 * <p>
 * <b>Invariants.</b> {@code DamageSource.OUT_OF_WORLD} is never cancelled (girls
 * must still die to the void). Player-girls are unconditionally protected;
 * NPC girls only while an interaction partner is bound.
 */
public class GirlCombatProtection {
   // 1.12 LivingAttackEvent → LivingIncomingDamageEvent (cancelling it still prevents the attack)
   @SubscribeEvent
   public void onLivingAttack(LivingIncomingDamageEvent event) {
      if (!event.getSource().is(DamageTypes.FELL_OUT_OF_WORLD)) {
         if (event.getEntity() instanceof BaseGirlEntity) {
            BaseGirlEntity girl = (BaseGirlEntity)event.getEntity();
            event.setCanceled(girl.getInteractionPlayerUUID() != null);
         }
      }
   }

   @SubscribeEvent
   public void onPlayerDamage(LivingIncomingDamageEvent event) {
      DamageSource source = event.getSource();
      if (!source.is(DamageTypes.FELL_OUT_OF_WORLD) && !(source instanceof SuccubusDamageSource)) {
         if (event.getEntity() instanceof Player) {
            Player player = (Player)event.getEntity();
            BaseGirlEntity girl = BaseGirlEntity.getGirlByUUID(player.getUUID());
            if (girl != null) {
               if (girl.distanceTo(player) < 1.0F) {
                  event.setCanceled(true);
               }
            }
         }
      }
   }

}
