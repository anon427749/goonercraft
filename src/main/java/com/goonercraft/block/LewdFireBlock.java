package com.goonercraft.block;

import com.goonercraft.PortRegistries;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.ScheduledTickAccess;
import net.minecraft.world.level.block.BaseFireBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.level.material.PushReaction;

/// Ember fire: the Ember Lighter's purple flame ([com.goonercraft.item.LewdLighterItem]; the user: the
/// lighter needs different fire, purple, only its own). A fire like any other where it matters: it hurts and sets
/// alight what walks into it and lights a Nether portal frame (vanilla's [BaseFireBlock#onPlace]; the portal seal
/// lets the lighter through, [com.goonercraft.story.Story]). It doesn't spread and burns out after a while
/// (30 to 60 seconds), so it never runs wild. Textures and models: `tools/story_item_art.py`.
public class LewdFireBlock extends BaseFireBlock {
   public static Block FIRE;
   static final int BURN_MIN = 600;
   static final int BURN_SPREAD = 600;

   public LewdFireBlock(BlockBehaviour.Properties properties) {
      super(properties, 1.0F);
   }

   @Override
   protected boolean canBurn(BlockState state) {
      return true;
   }

   /// Like fire: it needs something solid under it.
   @Override
   protected boolean canSurvive(BlockState state, LevelReader level, BlockPos pos) {
      BlockPos below = pos.below();
      return level.getBlockState(below).isFaceSturdy(level, below, Direction.UP);
   }

   @Override
   protected BlockState updateShape(BlockState state, LevelReader level, ScheduledTickAccess ticks, BlockPos pos, Direction direction,
                                    BlockPos neighborPos, BlockState neighborState, RandomSource random) {
      return this.canSurvive(state, level, pos) ? state : Blocks.AIR.defaultBlockState();
   }

   @Override
   protected void onPlace(BlockState state, Level level, BlockPos pos, BlockState oldState, boolean moved) {
      super.onPlace(state, level, pos, oldState, moved);   // a portal frame lights here
      if (!level.isClientSide() && level.getBlockState(pos).is(this)) {
         level.scheduleTick(pos, this, BURN_MIN + level.getRandom().nextInt(BURN_SPREAD));
      }
   }

   /// Burnt out.
   @Override
   protected void tick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
      level.removeBlock(pos, false);
   }

   public static void register() {
      PortRegistries.BLOCKS.registerBlock("lewd_fire", p -> {
         LewdFireBlock block = new LewdFireBlock(p);
         FIRE = block;
         return block;
      }, () -> BlockBehaviour.Properties.of().mapColor(MapColor.COLOR_PURPLE).replaceable().noCollision().instabreak()
         .lightLevel(state -> 13).sound(SoundType.WOOL).pushReaction(PushReaction.POPPED).noLootTable());
   }
}
