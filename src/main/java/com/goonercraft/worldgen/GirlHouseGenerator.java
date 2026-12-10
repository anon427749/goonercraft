package com.goonercraft.worldgen;

import com.goonercraft.compat.PortIds;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.ServerLevelAccessor;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplateManager;

/// 1.12 `WorldGenerator` that pastes the structure template `goonercraft:<structureName>` (data/goonercraft/structure/).
/// Works on a live level as well as on a world-generation region.
/**
 * Generates the girls' houses in the overworld — the structures where NPC
 * girls spawn and call home ({@code homePos}).
 */
public class GirlHouseGenerator implements IWorldGen {
   public String structureName;

   public GirlHouseGenerator(String structureName) {
      this.structureName = structureName;
   }

   /// How many blocks a template sits below the ground layer it is placed at: Ellie's house stands on a two block
   /// basement under its floor (its doors were two blocks up in the air); the open air around that basement is structure
   /// void in the template, so it doesn't dig into the hill.
   public static int sink(String structureName) {
      return "ellie".equals(structureName) ? 2 : 0;
   }

   Optional<StructureTemplate> portTemplate(ServerLevelAccessor world) {
      StructureTemplateManager templateManager = world.getLevel().getStructureTemplateManager();
      Identifier location = PortIds.of("goonercraft", this.structureName);
      return templateManager.get(location);
   }

   public void generateStructure(ServerLevelAccessor world, BlockPos pos) {
      Optional<StructureTemplate> template = this.portTemplate(world);
      if (template.isPresent()) {
         BlockState state = world.getBlockState(pos);
         if (world instanceof Level level) {
            level.sendBlockUpdated(pos, state, state, 3);
         }

         // unrotated: the shared settings keep whatever rotation the goblin lair left in them (generateStructureRotated)
         template.get().placeInWorld(world, pos, pos, settings.setRotation(Rotation.NONE), world.getRandom(), 2);
         this.fillChests(world, pos, template.get().getSize());
      }
   }

   /// Her chests get her loot table (`loot_table/chests/<girl>_house.json`) when she has one: food, a little iron and
   /// her diaries with hints (Jenny's tell the condom recipe, the horny potion and the lamp in the desert).
   void fillChests(ServerLevelAccessor world, BlockPos pos, net.minecraft.core.Vec3i size) {
      net.minecraft.resources.ResourceKey<net.minecraft.world.level.storage.loot.LootTable> table = net.minecraft.resources.ResourceKey.create(
         net.minecraft.core.registries.Registries.LOOT_TABLE, PortIds.of("goonercraft", "chests/" + this.structureName + "_house"));
      if (world.getServer() == null || world.getServer().reloadableRegistries().lookup().lookup(net.minecraft.core.registries.Registries.LOOT_TABLE)
         .flatMap(lookup -> lookup.get(table)).isEmpty()) {
         return;
      }

      for (BlockPos at : BlockPos.betweenClosed(pos, pos.offset(size.getX() - 1, size.getY() - 1, size.getZ() - 1))) {
         if (world.getBlockEntity(at) instanceof net.minecraft.world.level.block.entity.ChestBlockEntity chest) {
            chest.setLootTable(table, world.getRandom().nextLong());
         }
      }
   }

   public void generateStructureRotated(ServerLevelAccessor world, BlockPos pos, Rotation rotation) {
      Optional<StructureTemplate> template = this.portTemplate(world);
      if (template.isPresent()) {
         BlockState state = world.getBlockState(pos);
         if (world instanceof Level level) {
            level.sendBlockUpdated(pos, state, state, 2);
         }

         template.get().placeInWorld(world, pos, pos, settings.setRotation(rotation), world.getRandom(), 2);
      }
   }

   public boolean generate(ServerLevelAccessor world, RandomSource random, BlockPos pos) {
      this.generateStructure(world, pos.below(sink(this.structureName)));
      return true;
   }
}
