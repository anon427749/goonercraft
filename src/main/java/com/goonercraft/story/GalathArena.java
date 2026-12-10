package com.goonercraft.story;

import com.goonercraft.Main;
import com.goonercraft.entity.GalathEntity;
import com.goonercraft.entity.GoonerCraftEntities;
import com.goonercraft.save.StoryData;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.BuiltinStructures;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import net.minecraft.world.phys.AABB;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

/// Galath's throne (STORY.md chapter 2): the queen of the Nether holds court beside a fortress. The first time a player
/// walks into a Nether fortress, a round arena of blackstone is built just outside it, joined to it by a bridge, with a
/// throne on the far side and Galath waiting on it. One per world, saved in [StoryData].
///
/// While a player who hasn't bound her comes near and no wild Galath is around (she died, or never was), she is there
/// again. She keeps to her arena while nobody fights her ([#home], used by her wandering in [GalathEntity]).
public final class GalathArena {
   static final int RADIUS = 16;
   static final int HEIGHT = 22;
   /// How far outside the fortress's box the arena's centre goes.
   static final int OUTSIDE = RADIUS + 6;

   private GalathArena() {
   }

   /// This world's arena, or null before it exists.
   static StoryData.Arena arena(ServerLevel level) {
      return StoryData.get(level.getServer()).arena();
   }

   /// Where a wild Galath wanders back to: the arena's centre when she is near it, else null.
   public static BlockPos home(GalathEntity galath) {
      if (galath.hasMaster() || galath.level().dimension() != Level.NETHER || !(galath.level() instanceof ServerLevel level)) {
         return null;
      }

      StoryData.Arena arena = arena(level);
      return arena != null && arena.centre().distSqr(galath.blockPosition()) < 96 * 96 ? arena.centre() : null;
   }

   public static class Events {
      @SubscribeEvent
      public void onPlayerTick(PlayerTickEvent.Post event) {
         if (!(event.getEntity() instanceof ServerPlayer player) || player.tickCount % 40 != 0 || !(player.level() instanceof ServerLevel level)
            || level.dimension() != Level.NETHER) {
            return;
         }

         StoryData.Arena arena = arena(level);
         if (arena == null) {
            StructureStart fortress = level.structureManager().getStructureWithPieceAt(player.blockPosition(), holder -> holder.is(BuiltinStructures.FORTRESS));
            if (fortress != null && fortress.isValid()) {
               build(level, player, fortress.getBoundingBox());
            }

            return;
         }

         BlockPos centre = arena.centre();
         if (centre.distSqr(player.blockPosition()) < 72 * 72 && !Story.has(player, Story.GALATH_BOUND)
            && level.getEntitiesOfClass(GalathEntity.class, new AABB(centre).inflate(80.0), galath -> !galath.hasMaster()).isEmpty()
            && level.isLoaded(centre)) {
            spawnGalath(level, arena);
         }
      }
   }

   public static void spawnGalath(ServerLevel level, StoryData.Arena arena) {
      BlockPos seat = throne(arena.centre(), arena.open()).above(2);
      GalathEntity galath = (GalathEntity)com.goonercraft.girl.GirlTypes.GALATH.get().spawn(level, seat, EntitySpawnReason.STRUCTURE);
      if (galath != null) {
         galath.setYRot(arena.open().toYRot());
      }

      Main.LOGGER.info("[story] Galath waits on her throne at {}", seat);
   }

   /// The throne: on the side opposite the one the arena opens to (towards the fortress).
   static BlockPos throne(BlockPos centre, Direction open) {
      return centre.relative(open.getOpposite(), RADIUS - 3);
   }

   public static void build(ServerLevel level, ServerPlayer player, BoundingBox box) {
      // the box side nearest to him; the arena stands outside it, level with the floor he walks on
      int px = player.getBlockX();
      int pz = player.getBlockZ();
      int floor = player.getBlockY() - 1;
      int[] dist = {px - box.minX(), box.maxX() - px, pz - box.minZ(), box.maxZ() - pz};
      int side = 0;
      for (int i = 1; i < 4; i++) {
         if (dist[i] < dist[side]) {
            side = i;
         }
      }

      BlockPos c = switch (side) {
         case 0 -> new BlockPos(box.minX() - OUTSIDE, floor, pz);
         case 1 -> new BlockPos(box.maxX() + OUTSIDE, floor, pz);
         case 2 -> new BlockPos(px, floor, box.minZ() - OUTSIDE);
         default -> new BlockPos(px, floor, box.maxZ() + OUTSIDE);
      };
      Direction open = switch (side) {
         case 0 -> Direction.EAST;
         case 1 -> Direction.WEST;
         case 2 -> Direction.SOUTH;
         default -> Direction.NORTH;
      };
      StoryData.Arena arena = new StoryData.Arena(c, open);
      StoryData.get(level.getServer()).setArena(arena);

      BlockState air = Blocks.AIR.defaultBlockState();
      BlockState shell = Blocks.BLACKSTONE.defaultBlockState();
      // hollow out a dome: air inside, any liquid at its skin turned to blackstone so no lava runs in
      for (int dx = -RADIUS - 3; dx <= RADIUS + 3; dx++) {
         for (int dz = -RADIUS - 3; dz <= RADIUS + 3; dz++) {
            double r = Math.sqrt(dx * dx + dz * dz);
            for (int dy = -4; dy <= HEIGHT + 2; dy++) {
               BlockPos pos = c.offset(dx, dy, dz);
               boolean inside = r <= RADIUS + 1 && dy >= 1 && dy <= HEIGHT;
               if (inside) {
                  level.setBlock(pos, air, 2);
               } else if (r <= RADIUS + 3 && !level.getFluidState(pos).isEmpty()) {
                  level.setBlock(pos, shell, 2);
               }
            }
         }
      }

      // the floor: polished blackstone bricks, gilded rings, a gold star at the centre; nether bricks under it
      for (int dx = -RADIUS; dx <= RADIUS; dx++) {
         for (int dz = -RADIUS; dz <= RADIUS; dz++) {
            double r = Math.sqrt(dx * dx + dz * dz);
            if (r > RADIUS + 0.5) {
               continue;
            }

            int ring = (int)Math.round(r);
            BlockState top = ring == 4 || ring == 10 ? Blocks.GILDED_BLACKSTONE.defaultBlockState()
               : ring <= 1 ? Blocks.GOLD_BLOCK.defaultBlockState()
               : ring >= RADIUS ? Blocks.CHISELED_POLISHED_BLACKSTONE.defaultBlockState()
               : Blocks.POLISHED_BLACKSTONE_BRICKS.defaultBlockState();
            level.setBlock(c.offset(dx, 0, dz), top, 2);
            for (int dy = -1; dy >= -3; dy--) {
               level.setBlock(c.offset(dx, dy, dz), Blocks.NETHER_BRICKS.defaultBlockState(), 2);
            }

            if (ring == RADIUS && !inGap(open, dx, dz)) {   // a low wall round the edge, open towards the fortress
               level.setBlock(c.offset(dx, 1, dz), Blocks.NETHER_BRICK_FENCE.defaultBlockState(), 3);
            }
         }
      }

      // supports down to the ground
      for (int i = 0; i < 8; i++) {
         double angle = Math.PI * 2.0 * i / 8.0;
         int sx = (int)Math.round(Math.cos(angle) * (RADIUS - 2));
         int sz = (int)Math.round(Math.sin(angle) * (RADIUS - 2));
         for (int dy = -4; dy > -60; dy--) {
            BlockPos pos = c.offset(sx, dy, sz);
            if (level.getBlockState(pos).isSolid() && level.getFluidState(pos).isEmpty()) {
               break;
            }

            for (int ox = 0; ox <= 1; ox++) {
               for (int oz = 0; oz <= 1; oz++) {
                  level.setBlock(pos.offset(ox, 0, oz), Blocks.NETHER_BRICKS.defaultBlockState(), 2);
               }
            }
         }
      }

      // six pillars with soul fire on top
      for (int i = 0; i < 6; i++) {
         double angle = Math.PI * 2.0 * (i + 0.5) / 6.0;
         int sx = (int)Math.round(Math.cos(angle) * (RADIUS - 3));
         int sz = (int)Math.round(Math.sin(angle) * (RADIUS - 3));
         for (int dy = 1; dy <= 8; dy++) {
            level.setBlock(c.offset(sx, dy, sz), (dy == 1 || dy == 8 ? Blocks.CHISELED_NETHER_BRICKS : Blocks.NETHER_BRICKS).defaultBlockState(), 2);
         }

         level.setBlock(c.offset(sx, 9, sz), Blocks.SOUL_SOIL.defaultBlockState(), 2);
         level.setBlock(c.offset(sx, 10, sz), Blocks.SOUL_FIRE.defaultBlockState(), 3);
         level.setBlock(c.offset(sx, 7, sz).relative(open), Blocks.SOUL_LANTERN.defaultBlockState()
            .setValue(net.minecraft.world.level.block.LanternBlock.HANGING, false), 3);
      }

      // the throne on the far side: three steps up, a gilded seat with a crying obsidian back
      BlockPos seat = throne(c, open);
      Direction back = open.getOpposite();
      Direction across = open.getClockWise();
      for (int step = 0; step < 3; step++) {
         BlockPos row = seat.relative(open, 3 - step);
         for (int w = -3 + step; w <= 3 - step; w++) {
            for (int h = 1; h <= step + 1; h++) {
               level.setBlock(row.relative(across, w).above(h - 1).above(), Blocks.POLISHED_BLACKSTONE_BRICKS.defaultBlockState(), 2);
            }
         }
      }

      for (int w = -1; w <= 1; w++) {
         for (int h = 1; h <= 3; h++) {
            level.setBlock(seat.relative(across, w).above(h), Blocks.POLISHED_BLACKSTONE_BRICKS.defaultBlockState(), 2);
         }
      }

      level.setBlock(seat.above(4), Blocks.GILDED_BLACKSTONE.defaultBlockState(), 2);
      for (int h = 4; h <= 8; h++) {
         level.setBlock(seat.relative(back).above(h), Blocks.CRYING_OBSIDIAN.defaultBlockState(), 2);
      }

      level.setBlock(seat.relative(back).above(9), Blocks.GOLD_BLOCK.defaultBlockState(), 2);
      level.setBlock(seat.relative(back).relative(across).above(8), Blocks.GOLD_BLOCK.defaultBlockState(), 2);
      level.setBlock(seat.relative(back).relative(across.getOpposite()).above(8), Blocks.GOLD_BLOCK.defaultBlockState(), 2);

      // the bridge to the fortress: three wide, fenced, until it meets the fortress's nether bricks
      BlockPos start = c.relative(open, RADIUS + 1);
      Direction aside = open.getClockWise();
      for (int i = 0; i < 90; i++) {
         BlockPos mid = start.relative(open, i);
         if (i > 2 && level.getBlockState(mid).is(Blocks.NETHER_BRICKS)) {
            break;
         }

         for (int w = -2; w <= 2; w++) {
            BlockPos pos = mid.relative(aside, w);
            level.setBlock(pos, Blocks.NETHER_BRICKS.defaultBlockState(), 2);
            for (int dy = 1; dy <= 4; dy++) {
               level.setBlock(pos.above(dy), Math.abs(w) == 2 && dy == 1 ? Blocks.NETHER_BRICK_FENCE.defaultBlockState() : air, 3);
            }
         }
      }

      spawnGalath(level, arena);
      player.sendSystemMessage(Component.translatable("goonercraft.story.galath_arena").withStyle(net.minecraft.ChatFormatting.LIGHT_PURPLE));
      Main.LOGGER.info("[story] Galath's arena built at {} (open {}), fortress {}", c, open, box);
   }

   /// The gap in the edge wall where the bridge comes in.
   static boolean inGap(Direction open, int dx, int dz) {
      int along = open.getStepX() * dx + open.getStepZ() * dz;
      int aside = Math.abs(open.getStepZ() * dx - open.getStepX() * dz);
      return along > 0 && aside <= 2;
   }
}
