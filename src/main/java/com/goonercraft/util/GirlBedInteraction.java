package com.goonercraft.util;

import com.goonercraft.entity.BaseGirlEntity;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.phys.AABB;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.level.block.BreakBlockEvent;

/**
 * Right-click-on-bed interaction hook used by bed scenes (girls walking a
 * player to bed / waking up).
 */
public class GirlBedInteraction {

   // 1.12 BreakEvent (server only) → BreakBlockEvent (both sides); 1.12 Blocks.BED covered every bed colour
   @SubscribeEvent
   public void onBlockBreak(BreakBlockEvent event) {
      Block block = event.getState().getBlock();
      if (block instanceof BedBlock) {
         BlockPos pos = event.getPos();
         AABB aabb = new AABB(
            pos.getX() - 3,
            pos.getY() - 3,
            pos.getZ() - 3,
            pos.getX() + 3,
            pos.getY() + 3,
            pos.getZ() + 3
         );
         List girls = event.getLevel().getEntitiesOfClass(BaseGirlEntity.class, aabb);
         boolean found = false;

         for (BaseGirlEntity girl : (java.util.Collection<BaseGirlEntity>) (girls) ) {
            if (!girl.isRemoved() && (Boolean)girl.getEntityData().get(BaseGirlEntity.IS_ANCHORED)) {
               found = true;
               break;
            }
         }

         if (found) {
            if (!event.getLevel().isClientSide()) {
               event.getPlayer().sendOverlayMessage(Component.literal("this bed is currently used by a girl.. pls don't disturb okay? ... you are kinda mean rn"));
            }

            event.setNotifyClient(true);
            event.setCanceled(true);
         }
      }
   }

   /// Was the client `PlayerSPPushOutOfBlocksEvent` handler (cancelled the push). NeoForge 26.3 has no such event:
   /// returns whether the local player's push-out-of-blocks should be skipped (needs a hook into
   /// `LocalPlayer.moveTowardsClosestSpace`).
   public static boolean onPushOutOfBlocks(Player player) {
      return BaseGirlEntity.getActiveSceneInfo(player) != null;
   }

}
