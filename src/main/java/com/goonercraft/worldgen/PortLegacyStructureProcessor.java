package com.goonercraft.worldgen;

import com.mojang.serialization.MapCodec;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.level.ServerLevelAccessor;
import net.minecraft.world.level.block.BannerBlock;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.DoublePlantBlock;
import net.minecraft.world.level.block.FlowerPotBlock;
import net.minecraft.world.level.block.SkullBlock;
import net.minecraft.world.level.block.WallBannerBlock;
import net.minecraft.world.level.block.WallSkullBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.ChestType;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureProcessor;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate.StructureBlockInfo;

/// Repairs blocks of the 1.12 structure templates whose full state 1.12 only computed at runtime ("actual state")
/// or kept in the block entity. 1.12 templates store each block's raw metadata state and the 26.3 data fixer converts
/// structures block by block, without the neighbour/block-entity passes it runs for 1.12 chunks
/// (`ChunkPalettedStorageFix`). This processor does those passes:
/// - doors: facing/open live only in the lower half, hinge/powered only in the upper half. 26.3 stores the full state
///   in both halves and the placement shape update copies one half onto the other, so both halves end up wrong.
/// - double plants: the variant lives only in the lower half.
/// - beds (`color`), banners (`Base`, already 26.3 colour ids after the block entity fixes), flower pots (`Item` +
///   `Data`) and skulls (`SkullType`, `Rot`): 26.3 has one block per colour/content/type.
/// - chests: 1.12 merged two adjacent chests with the same facing into a double chest at runtime.
/// - structure blocks left in a template by its author are dropped (26.3 draws their box and air blocks to ops).
/// Only needed for placement, so the codec is never serialized or registered.
public final class PortLegacyStructureProcessor implements StructureProcessor {
   public static final PortLegacyStructureProcessor INSTANCE = new PortLegacyStructureProcessor();
   private static final MapCodec<PortLegacyStructureProcessor> CODEC = MapCodec.unit(INSTANCE);
   /// 1.12 flower pot content (`Item` + `Data`) → potted block, as in `ChunkPalettedStorageFix`.
   private static final Map<String, String> FLOWER_POTS = Map.ofEntries(
      Map.entry("minecraft:red_flower0", "potted_poppy"),
      Map.entry("minecraft:red_flower1", "potted_blue_orchid"),
      Map.entry("minecraft:red_flower2", "potted_allium"),
      Map.entry("minecraft:red_flower3", "potted_azure_bluet"),
      Map.entry("minecraft:red_flower4", "potted_red_tulip"),
      Map.entry("minecraft:red_flower5", "potted_orange_tulip"),
      Map.entry("minecraft:red_flower6", "potted_white_tulip"),
      Map.entry("minecraft:red_flower7", "potted_pink_tulip"),
      Map.entry("minecraft:red_flower8", "potted_oxeye_daisy"),
      Map.entry("minecraft:yellow_flower0", "potted_dandelion"),
      Map.entry("minecraft:sapling0", "potted_oak_sapling"),
      Map.entry("minecraft:sapling1", "potted_spruce_sapling"),
      Map.entry("minecraft:sapling2", "potted_birch_sapling"),
      Map.entry("minecraft:sapling3", "potted_jungle_sapling"),
      Map.entry("minecraft:sapling4", "potted_acacia_sapling"),
      Map.entry("minecraft:sapling5", "potted_dark_oak_sapling"),
      Map.entry("minecraft:red_mushroom0", "potted_red_mushroom"),
      Map.entry("minecraft:brown_mushroom0", "potted_brown_mushroom"),
      Map.entry("minecraft:deadbush0", "potted_dead_bush"),
      Map.entry("minecraft:tallgrass2", "potted_fern"),
      Map.entry("minecraft:cactus0", "potted_cactus")
   );
   /// 1.12 `SkullType` → 26.3 floor block name (wall blocks insert `wall_` before the last word).
   private static final String[] SKULLS = {"skeleton_skull", "wither_skeleton_skull", "zombie_head", "player_head", "creeper_head", "dragon_head"};

   private PortLegacyStructureProcessor() {
   }

   @Override
   public MapCodec<? extends StructureProcessor> codec() {
      return CODEC;
   }

   @Override
   public List<StructureBlockInfo> finalizeProcessing(
      ServerLevelAccessor level,
      BlockPos position,
      BlockPos referencePos,
      List<StructureBlockInfo> originalBlockInfoList,
      List<StructureBlockInfo> processedBlockInfoList,
      StructurePlaceSettings settings
   ) {
      // positions are already in world space here; the states are rotated/mirrored only when placed
      List<StructureBlockInfo> result = new ArrayList<>(processedBlockInfoList);
      result.removeIf(info -> info.state().is(Blocks.STRUCTURE_BLOCK));
      Map<BlockPos, Integer> byPos = new HashMap<>();
      for (int i = 0; i < result.size(); i++) {
         byPos.put(result.get(i).pos(), i);
      }

      for (int i = 0; i < result.size(); i++) {
         StructureBlockInfo info = result.get(i);
         Block block = info.state().getBlock();
         if (block instanceof DoorBlock || block instanceof DoublePlantBlock) {
            portJoinHalves(result, byPos, i);
         } else if (block instanceof ChestBlock) {
            portJoinChest(result, byPos, i, settings);
         } else if (info.nbt() != null) {
            result.set(i, portFromBlockEntity(info));
         }
      }

      return result;
   }

   private static void portJoinHalves(List<StructureBlockInfo> result, Map<BlockPos, Integer> byPos, int i) {
      StructureBlockInfo info = result.get(i);
      BlockState lower = info.state();
      if (lower.getValue(BlockStateProperties.DOUBLE_BLOCK_HALF) != DoubleBlockHalf.LOWER) {
         return;
      }

      Integer upperIndex = byPos.get(info.pos().above());
      if (upperIndex == null) {
         return;
      }

      StructureBlockInfo upper = result.get(upperIndex);
      BlockState upperState = upper.state();
      if (!upperState.hasProperty(BlockStateProperties.DOUBLE_BLOCK_HALF)
         || upperState.getValue(BlockStateProperties.DOUBLE_BLOCK_HALF) != DoubleBlockHalf.UPPER) {
         return;
      }

      if (lower.hasProperty(BlockStateProperties.DOOR_HINGE) && upperState.hasProperty(BlockStateProperties.DOOR_HINGE)) {
         lower = lower.setValue(BlockStateProperties.DOOR_HINGE, upperState.getValue(BlockStateProperties.DOOR_HINGE))
            .setValue(BlockStateProperties.POWERED, upperState.getValue(BlockStateProperties.POWERED));
      }

      result.set(i, new StructureBlockInfo(info.pos(), lower, info.nbt()));
      result.set(upperIndex, new StructureBlockInfo(upper.pos(), lower.setValue(BlockStateProperties.DOUBLE_BLOCK_HALF, DoubleBlockHalf.UPPER), upper.nbt()));
   }

   private static void portJoinChest(List<StructureBlockInfo> result, Map<BlockPos, Integer> byPos, int i, StructurePlaceSettings settings) {
      StructureBlockInfo info = result.get(i);
      BlockState state = info.state();
      if (state.getValue(ChestBlock.TYPE) != ChestType.SINGLE) {
         return;
      }

      // a LEFT half has its partner on facing.getClockWise() (ChestBlock.getConnectedDirection); positions are rotated
      Direction toPartner = settings.getRotation().rotate(settings.getMirror().mirror(state.getValue(ChestBlock.FACING).getClockWise()));
      Integer partnerIndex = byPos.get(info.pos().relative(toPartner));
      if (partnerIndex == null) {
         return;
      }

      StructureBlockInfo partner = result.get(partnerIndex);
      BlockState partnerState = partner.state();
      if (partnerState.getBlock() != state.getBlock()
         || partnerState.getValue(ChestBlock.TYPE) != ChestType.SINGLE
         || partnerState.getValue(ChestBlock.FACING) != state.getValue(ChestBlock.FACING)) {
         return;
      }

      result.set(i, new StructureBlockInfo(info.pos(), state.setValue(ChestBlock.TYPE, ChestType.LEFT), info.nbt()));
      result.set(partnerIndex, new StructureBlockInfo(partner.pos(), partnerState.setValue(ChestBlock.TYPE, ChestType.RIGHT), partner.nbt()));
   }

   private static StructureBlockInfo portFromBlockEntity(StructureBlockInfo info) {
      CompoundTag nbt = info.nbt();
      BlockState state = info.state();
      Block block = state.getBlock();
      Optional<BlockState> fixed = Optional.empty();
      if (block instanceof BedBlock) {
         fixed = nbt.getInt("color").flatMap(color -> portBlock(DyeColor.byId(color).getName() + "_bed")).map(bed -> bed.withPropertiesOf(state));
      } else if (block instanceof WallBannerBlock || block instanceof BannerBlock) {
         String suffix = block instanceof WallBannerBlock ? "_wall_banner" : "_banner";
         fixed = nbt.getInt("Base").flatMap(color -> portBlock(DyeColor.byId(color).getName() + suffix)).map(banner -> banner.withPropertiesOf(state));
      } else if (block instanceof FlowerPotBlock && block == Blocks.FLOWER_POT) {
         String content = FLOWER_POTS.get(nbt.getStringOr("Item", "") + nbt.getIntOr("Data", 0));
         fixed = content == null ? Optional.empty() : portBlock(content).map(Block::defaultBlockState);
      } else if (block instanceof WallSkullBlock || block instanceof SkullBlock) {
         int type = nbt.getIntOr("SkullType", 0);
         if (type >= 0 && type < SKULLS.length) {
            if (block instanceof WallSkullBlock) {
               String name = SKULLS[type];
               int split = name.lastIndexOf('_');
               fixed = portBlock(name.substring(0, split) + "_wall" + name.substring(split)).map(skull -> skull.withPropertiesOf(state));
            } else {
               int rotation = nbt.getIntOr("Rot", 0) & 15;
               fixed = portBlock(SKULLS[type]).map(skull -> skull.defaultBlockState().setValue(BlockStateProperties.ROTATION_16, rotation));
            }
         }
      }

      return fixed.map(fixedState -> new StructureBlockInfo(info.pos(), fixedState, nbt)).orElse(info);
   }

   private static Optional<Block> portBlock(String path) {
      return BuiltInRegistries.BLOCK.getOptional(Identifier.withDefaultNamespace(path));
   }
}
