package com.goonercraft.util;

import com.goonercraft.entity.BaseGirlEntity;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent.EntityInteract;

/**
 * Handles name-tag naming of girls on right-click (sets CUSTOM_NAME).
 */
public class NameTagInteractHandler {
   // 1.12 EntityInteractSpecific is merged into EntityInteract in 26.3
   @SubscribeEvent
   public void onEntityInteractSpecific(EntityInteract event) {
      Entity target = event.getTarget();
      if (target instanceof BaseGirlEntity) {
         Player player = event.getEntity();
         ItemStack stack;
         if (player.getMainHandItem().getItem() == Items.NAME_TAG) {
            stack = player.getMainHandItem();
         } else {
            if (player.getOffhandItem().getItem() != Items.NAME_TAG) {
               return;
            }

            stack = player.getOffhandItem();
         }

         String displayName = stack.getHoverName().getString();
         if (!"".equals(displayName)) {
            ((BaseGirlEntity)target).setCustomNameOverride(displayName);
            if (!player.getAbilities().instabuild) {
               stack.shrink(1);
            }

            event.setCanceled(true);
            event.setCancellationResult(InteractionResult.SUCCESS);
         }
      }
   }

}
