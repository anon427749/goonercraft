package com.goonercraft.block;

import com.goonercraft.PortRegistries;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.FireBlock;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;

/// Fire that never ticks (no spreading, never burns out). Registered as `goonercraft:fire`.
/**
 * <b>Role.</b> Inert fire block registered as {@code goonercraft:fire} — its
 * {@link #updateTick} is deliberately empty so the block never spreads or
 * burns. Used by the galath/dragon effects that place a non-spreading fire
 * block. {@link #register()} wires it into the block registry event.
 */
public class SexFireBlock extends FireBlock {
   /// Assigned when the block registry fires (was `new SexFireBlock()`).
   public static Block FIRE;

   public SexFireBlock(BlockBehaviour.Properties properties) {
      super(properties);
   }

   /// Was `updateTick`.
   @Override
   protected void tick(BlockState state, ServerLevel world, BlockPos pos, RandomSource random) {
   }

   public static void register() {
      // 1.12 translation key "fire"; the 26.3 key is block.goonercraft.fire
      PortRegistries.BLOCKS.registerBlock("fire", p -> {
         SexFireBlock block = new SexFireBlock(p);
         FIRE = block;
         return block;
      }, () -> BlockBehaviour.Properties.ofFullCopy(Blocks.FIRE));
   }
}
