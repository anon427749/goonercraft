package com.goonercraft.entity;

import com.goonercraft.Main;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.CanPlayerSleepEvent;

/// No sleeping in a bed a girl is on (lying in it for a scene, sitting on it, sleeping in it): a girl's body anywhere
/// over either half of the bed keeps the player out.
@EventBusSubscriber(modid = Main.MODID)
public final class BedUse {
   private BedUse() {
   }

   @SubscribeEvent(priority = EventPriority.HIGH)
   public static void onTrySleep(CanPlayerSleepEvent event) {
      if (event.getProblem() != null || event.getLevel().isClientSide()) {
         return;
      }

      BaseGirlEntity girl = on(event.getEntity(), event.getPos());
      if (girl != null) {
         Main.LOGGER.info("[bed] {} can't sleep at {}: {} is using it", event.getEntity().getName().getString(), event.getPos(), girl.getName().getString());
         event.setProblem(Player.BedSleepingProblem.OTHER_PROBLEM);
         event.getEntity().sendOverlayMessage(Component.translatable("goonercraft.bed.in_use", girl.getName()));
      }
   }

   /// The girl on the bed at `pos` (either half), or null. A player's own girl body (Gender Fluid) doesn't count.
   static BaseGirlEntity on(Player player, BlockPos pos) {
      BlockState state = player.level().getBlockState(pos);
      AABB box = new AABB(pos);
      if (state.getBlock() instanceof BedBlock) {
         box = box.minmax(new AABB(pos.relative(BedBlock.getConnectedDirection(state))));
      }

      AABB on = box.deflate(0.15, 0.0, 0.15).expandTowards(0.0, 0.8, 0.0);   // (not a girl just standing beside it)
      // in a scene her anchor can be a block off the bed while her body lies on it (her hips at its edge)
      AABB near = box.inflate(1.2, 0.0, 1.2).expandTowards(0.0, 1.0, 0.0);
      for (BaseGirlEntity girl : player.level().getEntitiesOfClass(BaseGirlEntity.class, near)) {
         if (girl.isRemoved() || player.getUUID().equals(girl.playerOwner())) {
            continue;
         }

         boolean busy = girl.getCurrentAction() != Action.NULL || girl.isAnchored();
         if (busy || girl.getBoundingBox().intersects(on)) {
            return girl;
         }
      }

      return null;
   }
}
