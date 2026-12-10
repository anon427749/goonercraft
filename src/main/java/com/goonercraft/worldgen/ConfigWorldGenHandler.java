package com.goonercraft.worldgen;

import com.goonercraft.Main;
import com.goonercraft.entity.GoblinEntity;
import com.goonercraft.util.KoboldManager;
import com.goonercraft.util.WorldUtils;
import com.goonercraft.save.GeneratedHousesData;
import com.mojang.serialization.MapCodec;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.Vec3i;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.FlatLevelSource;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredRegister;

/// 1.12 `IWorldGenerator` (its saved half, the houses placed so far, is [GeneratedHousesData]). It runs from the feature type registered in
/// [#portRegister] ([ConfigWorldGenHandler.PortFeature]), which `data/goonercraft/neoforge/biome_modifier/port_world_generator.json`
/// adds once per newly generated chunk in every biome (1.12 ran the generator for every chunk of every dimension).
/**
 * Forge world-gen event handler that routes structure generation to the
 * configured generators (girl houses etc.) — see GirlHouseGenerator.
 */
public class ConfigWorldGenHandler {
   static final int ELLIE_MIN_DISTANCE = 156;
   static final int DEFAULT_MIN_DISTANCE = 62;
   static final int spacing = 6;
   /// A kobold tribe's camp per chunk: one in about 650 chunks (it was 0.4 %, one in 250: too many tribes).
   final double KOBOBLIN_SPAWN_CHANCE = 0.0015;
   final List<ConfigWorldGenHandler.BiomeRule> girlHouseConfigs = new ArrayList<>();
   private static ConfigWorldGenHandler INSTANCE = null;
   static boolean IS_GENERATING = true;
   static final DeferredRegister<MapCodec<? extends Feature>> PORT_FEATURE_TYPES = com.goonercraft.compat.OldModId.track(DeferredRegister.create(Registries.FEATURE_TYPE, Main.MODID));

   public static ConfigWorldGenHandler getInstance() {
      if (INSTANCE == null) {
         INSTANCE = new ConfigWorldGenHandler();
      }

      return INSTANCE;
   }

   /// Was `GameRegistry.registerWorldGenerator(ConfigWorldGenHandler.getInstance(), 0)`.
   public static void portRegister(IEventBus modBus) {
      PORT_FEATURE_TYPES.register("port_world_generator", () -> ConfigWorldGenHandler.PortFeature.CODEC);
      PORT_FEATURE_TYPES.register(modBus);
   }

   public ConfigWorldGenHandler(String name) {
      this();
   }

   private ConfigWorldGenHandler() {
      INSTANCE = this;
      // 1.12 biomes: REDWOOD_TAIGA, COLD_TAIGA, TAIGA, ROOFED_FOREST / PLAINS, FOREST / MUTATED_BIRCH_FOREST, BIRCH_FOREST / OCEAN, DEEP_OCEAN
      this.girlHouseConfigs
         .add(
            new ConfigWorldGenHandler.BiomeRule(
               "ellie",
               new HashSet<>(Arrays.asList(Biomes.OLD_GROWTH_PINE_TAIGA, Biomes.SNOWY_TAIGA, Biomes.TAIGA, Biomes.DARK_FOREST)),
               new Vec3i(30, 27, 26),
               9,
               true
            )
         );
      this.girlHouseConfigs.add(new ConfigWorldGenHandler.BiomeRule("jenny", new HashSet<>(Arrays.asList(Biomes.PLAINS, Biomes.FOREST)), new Vec3i(9, 4, 9), 3, true));
      this.girlHouseConfigs
         .add(
            new ConfigWorldGenHandler.BiomeRule(
               "ellie",
               new HashSet<>(Arrays.asList(Biomes.OLD_GROWTH_PINE_TAIGA, Biomes.SNOWY_TAIGA, Biomes.TAIGA, Biomes.DARK_FOREST)),
               new Vec3i(30, 27, 26),
               9,
               true
            )
         );
      this.girlHouseConfigs.add(new ConfigWorldGenHandler.BiomeRule("bia", new HashSet<>(Arrays.asList(Biomes.OLD_GROWTH_BIRCH_FOREST, Biomes.BIRCH_FOREST)), new Vec3i(11, 9, 15), 4, true));
      this.girlHouseConfigs.add(new ConfigWorldGenHandler.BiomeRule("luna", new HashSet<>(Arrays.asList(Biomes.OCEAN, Biomes.DEEP_OCEAN)), new Vec3i(3, 7, 10), 0, false));
      // the cottages (tools/elliot_house.py): Amber in the autumn one in the Dappled Forest, Elliot in the cherry one
      this.girlHouseConfigs.add(new ConfigWorldGenHandler.BiomeRule("amber", "amber", new HashSet<>(Arrays.asList(Biomes.DAPPLED_FOREST)), new Vec3i(11, 10, 11), 4, true));
      this.girlHouseConfigs.add(new ConfigWorldGenHandler.BiomeRule("elliot", "elliot", new HashSet<>(Arrays.asList(Biomes.CHERRY_GROVE)), new Vec3i(11, 10, 11), 5, true));
   }

   /// Old `IWorldGenerator.generate`. `world` is the world-generation region of the new chunk; feature placement runs
   /// on worker threads in 26.3, so the generation (and the position list it reads) is serialized here.
   public synchronized void generate(RandomSource random, int chunkX, int chunkZ, WorldGenLevel world, ChunkGenerator chunkGenerator) {
      if (com.goonercraft.LocalConfig.generateBuildings()) {
         if (!(chunkGenerator instanceof FlatLevelSource)) {
            this.spawnStructures(world, random, chunkX, chunkZ);
            this.generateChunk(world, random, chunkX, chunkZ);
            this.generateStructure(random, chunkX, chunkZ, world);
         }
      }
   }

   void generateStructure(RandomSource random, int chunkX, int chunkZ, WorldGenLevel world) {
      if (IS_GENERATING) {
         IS_GENERATING = false;

         for (ConfigWorldGenHandler.BiomeRule rule : this.girlHouseConfigs) {
            this.placeStructure(rule, random, chunkX, chunkZ, world);
         }

         IS_GENERATING = true;
      }
   }

   /// Old `world.canSeeSky(pos)`; the sky light is not computed yet while features are placed, so the 1.12
   /// definition (at or above the height map) is used.
   static boolean portCanSeeSky(WorldGenLevel world, BlockPos pos) {
      return pos.getY() >= world.getHeight(Heightmap.Types.MOTION_BLOCKING, pos.getX(), pos.getZ());
   }

   static boolean portIsInBiome(Holder<Biome> biome, HashSet<ResourceKey<Biome>> biomes) {
      for (ResourceKey<Biome> key : biomes) {
         if (biome.is(key)) {
            return true;
         }
      }

      return false;
   }

   void placeStructure(ConfigWorldGenHandler.BiomeRule rule, RandomSource random, int chunkX, int chunkZ, WorldGenLevel world) {
      for (GeneratedHousesData.House house : GeneratedHousesData.houses()) {   // the houses so far, saved with the world
         int minDistance = house.girl().equals(rule.girlName) ? 156 : 62;
         if (house.distanceTo(chunkX, chunkZ) < minDistance) {
            return;
         }
      }

      int sizeX = rule.size.getX();
      int sizeZ = rule.size.getZ();
      int startX = chunkX * 16 + (16 - sizeX) / 2;
      int startZ = chunkZ * 16 + (16 - sizeZ) / 2;
      // a feature may only touch its chunk and the ones beside it: reading further (the flattening below widens a block
      // a layer) logged thousands of "unsafe terrain read" errors and can freeze world generation ("Loading terrain")
      int minX = (chunkX - 1) * 16, maxX = (chunkX + 2) * 16 - 1, minZ = (chunkZ - 1) * 16, maxZ = (chunkZ + 2) * 16 - 1;
      if (startX - 1 < minX || startZ - 1 < minZ || startX + sizeX > maxX || startZ + sizeZ > maxZ) {
         return;
      }
      Holder<Biome> biome = world.getBiome(new BlockPos(startX, 80, startZ));
      if (!portIsInBiome(biome, rule.biomes)) {
         return;
      }

      if (!rule.flattenGround) {   // Luna's ocean house: as it was, on the sea floor height scan
         GeneratedHousesData.add(new GeneratedHousesData.House(rule.girlName, chunkX, chunkZ));
         rule.generator.generate(world, random, new BlockPos(startX, WorldUtils.getHeightAt(world, startX, startZ), startZ));
         return;
      }

      // the house sits into the land: median floor, the hill cut back, the low side filled (TerrainFit)
      TerrainFit.Spot spot = TerrainFit.survey(world, startX, startZ, sizeX, sizeZ);
      if (spot == null || spot.spread() > rule.maxHeightDiff) {
         return;
      }

      TerrainFit.Bounds bounds = new TerrainFit.Bounds(minX, minZ, maxX, maxZ);
      GeneratedHousesData.add(new GeneratedHousesData.House(rule.girlName, chunkX, chunkZ));
      TerrainFit.build(world, rule.generator, random, startX, startZ, rule.size, spot, bounds);
   }

   void spawnStructures(WorldGenLevel world, RandomSource random, int chunkX, int chunkZ) {
      if (random.nextDouble() < KOBOBLIN_SPAWN_CHANCE) {
         int x = chunkX * 16 + 8;
         int z = chunkZ * 16 + 8;
         int height = WorldUtils.getHeightAt(world, x, z);
         if (!world.getBlockState(new BlockPos(x, height, z)).liquid()) {
            KoboldManager.portSpawnGroup(world, world.getLevel(), new Vec3(x, height, z));
         }
      }
   }

   void generateChunk(WorldGenLevel world, RandomSource random, int chunkX, int chunkZ) {
      int x = 16 * chunkX + 3;
      int z = 16 * chunkZ + 3;
      int y = random.nextInt(255);
      BlockPos origin = new BlockPos(x, y, z);
      ArrayList spots = new ArrayList();

      for (int x2 = 0; x2 <= GoblinEntity.LAIR_SIZE.getX(); x2++) {
         for (int y2 = -1; y2 <= GoblinEntity.LAIR_SIZE.getY(); y2++) {
            for (int z2 = 0; z2 <= GoblinEntity.LAIR_SIZE.getZ(); z2++) {
               BlockPos pos = origin.offset(x2, y2, z2);
               // 1.12 Material.isSolid
               boolean solid = world.getBlockState(pos).isSolid();
               if (!solid && (y2 == -1 || y2 == GoblinEntity.LAIR_SIZE.getY())) {
                  return;
               }

               if ((x2 == 0 || x2 == GoblinEntity.LAIR_SIZE.getX() || z2 == 0 || z2 == GoblinEntity.LAIR_SIZE.getZ())
                  && y2 == 0
                  && world.isEmptyBlock(pos)
                  && world.isEmptyBlock(pos.above())) {
                  spots.add(pos);
               }
            }
         }
      }

      if (spots.size() != 0 && spots.size() <= 4) {
         BlockPos candidate = null;

         for (BlockPos spot : (java.util.Collection<BlockPos>) (spots) ) {
            BlockPos relative = spot;
            BlockPos center = origin.offset(6, 0, 6);
            relative = relative.subtract(center);
            if (Math.abs(relative.getX()) != Math.abs(relative.getZ())
               && Math.abs(relative.getX()) != Math.abs(relative.getZ()) - 1
               && Math.abs(relative.getX()) - 1 != Math.abs(relative.getZ())) {
               candidate = relative;
               break;
            }
         }

         if (candidate != null) {
            Vec3i offset = new Vec3i(0, 0, 0);
            float yaw = 0.0F;
            Rotation rotation;
            Vec3 offsetPos;
            if (candidate.getZ() == -6) {
               rotation = Rotation.NONE;
               offsetPos = GoblinEntity.THRONE_OFFSET_YAW_180;
               yaw = 180.0F;
            } else if (candidate.getX() == 5) {
               rotation = Rotation.CLOCKWISE_90;
               offsetPos = GoblinEntity.THRONE_OFFSET_YAW_NEG90;
               offset = new Vec3i(GoblinEntity.LAIR_SIZE.getX() - 1, 0, 0);
               yaw = -90.0F;
            } else if (candidate.getZ() == 5) {
               rotation = Rotation.CLOCKWISE_180;
               offsetPos = GoblinEntity.THRONE_OFFSET_YAW_0;
               offset = new Vec3i(GoblinEntity.LAIR_SIZE.getX() - 1, 0, GoblinEntity.LAIR_SIZE.getZ() - 1);
            } else {
               rotation = Rotation.COUNTERCLOCKWISE_90;
               offsetPos = GoblinEntity.THROW_OFFSET_U;
               offset = new Vec3i(0, 0, GoblinEntity.LAIR_SIZE.getZ() - 1);
               yaw = 90.0F;
            }

            new GirlHouseGenerator("goblin").generateStructureRotated(world, origin.offset(0, -1, 0).offset(offset), rotation);
            offsetPos.add(offset.getX(), offset.getY(), offset.getZ());
            offsetPos = new Vec3(
               origin.getX() + offsetPos.x + 0.5, origin.getY() + offsetPos.y, origin.getZ() + offsetPos.z + 0.5
            );
            GoblinEntity goblin = new GoblinEntity(world.getLevel(), true, yaw, offsetPos);
            // 1.12 set goblin.forceSpawn = true; adding to the generation region never checks for loaded chunks
            world.addFreshEntity(goblin);
            world.getChunk(chunkX, chunkZ).markUnsaved();
         }
      }
   }

   static class BiomeRule {
      public final String girlName;
      public final GirlHouseGenerator generator;
      public final HashSet<ResourceKey<Biome>> biomes;
      public final Vec3i size;
      public final boolean flattenGround;
      public final int maxHeightDiff;

      public BiomeRule(String name, HashSet<ResourceKey<Biome>> biomes, Vec3i size, int maxHeightDiff, boolean flatten) {
         this(name, name, biomes, size, maxHeightDiff, flatten);
      }

      /// A house of `name` built from another template than her own (`template`, e.g. a biome variant).
      public BiomeRule(String name, String template, HashSet<ResourceKey<Biome>> biomes, Vec3i size, int maxHeightDiff, boolean flatten) {
         this.girlName = name;
         this.biomes = biomes;
         this.size = size;
         this.flattenGround = flatten;
         this.maxHeightDiff = maxHeightDiff;
         this.generator = new GirlHouseGenerator(template);
      }
   }

   /// The 26.3 feature type that runs [#generate] once per new chunk (placed with no placement modifiers, so the
   /// origin is the chunk's minimum corner).
   public record PortFeature() implements Feature {
      public static final MapCodec<ConfigWorldGenHandler.PortFeature> CODEC = MapCodec.unit(ConfigWorldGenHandler.PortFeature::new);

      @Override
      public MapCodec<ConfigWorldGenHandler.PortFeature> codec() {
         return CODEC;
      }

      @Override
      public boolean place(WorldGenLevel level, ChunkGenerator chunkGenerator, RandomSource random, BlockPos origin) {
         ConfigWorldGenHandler.getInstance().generate(random, origin.getX() >> 4, origin.getZ() >> 4, level, chunkGenerator);
         return true;
      }
   }
}
