package com.goonercraft.item;

import com.goonercraft.block.LewdFireBlock;
import net.minecraft.core.BlockPos;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.FlintAndSteelItem;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseFireBlock;
import net.minecraft.world.level.block.CampfireBlock;
import net.minecraft.world.level.block.CandleBlock;
import net.minecraft.world.level.block.CandleCakeBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.gameevent.GameEvent;

/// The Ember Lighter ([LewdHeartItem]): a flint and steel that strikes purple ember fire ([LewdFireBlock]) instead
/// of fire. Campfires and candles it lights as usual.
public class LewdLighterItem extends FlintAndSteelItem {
   public LewdLighterItem(Properties properties) {
      super(properties);
   }

   @Override
   public InteractionResult useOn(UseOnContext context) {
      Level level = context.getLevel();
      BlockState clicked = level.getBlockState(context.getClickedPos());
      if (CampfireBlock.canLight(clicked) || CandleBlock.canLight(clicked) || CandleCakeBlock.canLight(clicked) || LewdFireBlock.FIRE == null) {
         return super.useOn(context);
      }

      BlockPos pos = context.getClickedPos().relative(context.getClickedFace());
      if (!BaseFireBlock.canBePlacedAt(level, pos, context.getHorizontalDirection())) {
         return InteractionResult.FAIL;
      }

      Player player = context.getPlayer();
      level.playSound(player, pos, SoundEvents.FLINTANDSTEEL_USE, SoundSource.BLOCKS, 1.0F, level.getRandom().nextFloat() * 0.4F + 0.8F);
      level.setBlock(pos, LewdFireBlock.FIRE.defaultBlockState(), 11);
      level.gameEvent(player, GameEvent.BLOCK_PLACE, pos);
      if (player != null) {
         context.getItemInHand().hurtAndBreak(1, player, context.getHand().asEquipmentSlot());
      }

      return InteractionResult.SUCCESS;
   }
}
