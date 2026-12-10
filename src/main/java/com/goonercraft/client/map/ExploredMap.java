package com.goonercraft.client.map;

import com.goonercraft.Main;
import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.renderer.BiomeColors;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.ARGB;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/// CLIENT: the land you have explored, for the map tab ([com.goonercraft.client.gui.ui.MapTab]). Like the
/// map mods it only shows what you have seen: every chunk your game has had loaded around you is coloured once (16 x 16
/// block colours: map colour of the top block, grass, leaves and water in their biome colours, slopes lit from the
/// north west, water darker the deeper it is) and kept, so the map still shows it when you are far away.
///
/// Scanning runs on the client tick: new chunks around you first (a few per tick, nearest first), and a slow sweep that
/// colours known loaded chunks again so built or broken blocks show up. One store per world and dimension, saved to
/// `<game dir>/goonercraft_map/<world>/<dimension>.dat` (gzip: chunk position + 256 colours each) every minute while it
/// changed, when you change dimension and when you leave. All file work runs on one background thread in order.
@EventBusSubscriber(modid = Main.MODID, value = Dist.CLIENT)
public final class ExploredMap {
   private static final Logger LOGGER = LoggerFactory.getLogger("goonercraft map");
   static final int MAGIC = 0x534D4D50;
   static final int VERSION = 1;
   /// Explored chunks are at most this far (chunks) from you; the render distance caps it further.
   static final int MAX_RADIUS = 32;
   static final int NEW_PER_TICK = 6;
   static final int AGAIN_PER_TICK = 2;
   static final long SAVE_EVERY_MS = 60_000L;
   /// A column with nothing in it (the End's void): explored, but empty.
   public static final int VOID = 0xFF07050A;
   /// Offsets around you, ring by ring (so the first (2r+1)^2 are the square of radius r), nearest first in a ring.
   private static final int[][] SPIRAL = spiral(MAX_RADIUS);
   private static final ExecutorService IO = Executors.newSingleThreadExecutor(runnable -> {
      Thread thread = new Thread(runnable, "goonercraft map io");
      thread.setDaemon(true);
      return thread;
   });

   private static final Map<Long, int[]> CHUNKS = new HashMap<>();
   /// Regions ([MapTiles#CHUNKS] chunks square) with at least one explored chunk, so the map skips empty ones fast.
   private static final Set<Long> REGIONS = new HashSet<>();
   private static String open;
   private static Path file;
   private static boolean dirty;
   private static long savedAt;
   private static int again;

   private ExploredMap() {
   }

   public static long key(int x, int z) {
      return (long)x & 0xFFFFFFFFL | (long)z << 32;
   }

   /// The 256 colours (index z * 16 + x) of an explored chunk, or null.
   public static int[] chunk(int cx, int cz) {
      return CHUNKS.get(key(cx, cz));
   }

   public static boolean hasRegion(int rx, int rz) {
      return REGIONS.contains(key(rx, rz));
   }

   public static int explored() {
      return CHUNKS.size();
   }

   // ---- store ------------------------------------------------------------------------------------------------------

   @SubscribeEvent
   public static void onTick(ClientTickEvent.Post event) {
      Minecraft mc = Minecraft.getInstance();
      ClientLevel level = mc.level;
      if (level == null || mc.player == null) {
         close(true);
         return;
      }

      String store = worldId(mc) + "/" + safe(level.dimension().identifier().toString());
      if (!store.equals(open)) {
         close(false);
         load(mc, store);
      }

      scan(mc, level);
      long now = System.currentTimeMillis();
      if (dirty && now - savedAt > SAVE_EVERY_MS) {
         save(false);
      }
   }

   @SubscribeEvent
   public static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
      close(true);
   }

   /// A folder name for this world: the save folder in single player, the server address otherwise.
   static String worldId(Minecraft mc) {
      MinecraftServer server = mc.getSingleplayerServer();
      if (server != null) {
         Path root = server.getWorldPath(LevelResource.ROOT).toAbsolutePath().normalize();
         return "local_" + safe(root.getFileName() == null ? "world" : root.getFileName().toString());
      }

      ServerData data = mc.getCurrentServer();
      return data == null ? "unknown" : "server_" + safe(data.ip);
   }

   static String safe(String name) {
      String clean = name.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9._]+", "_");
      return clean.isEmpty() ? "_" : clean;
   }

   private static void load(Minecraft mc, String store) {
      open = store;
      file = mc.gameDirectory.toPath().resolve("goonercraft_map").resolve(store + ".dat");
      CHUNKS.clear();
      REGIONS.clear();
      MapTiles.clear();
      dirty = false;
      savedAt = System.currentTimeMillis();
      Path from = file;
      Map<Long, int[]> read;
      try {
         // behind any save still writing (leaving and joining the same world quickly)
         read = IO.submit(() -> read(from)).get();
      } catch (Exception e) {
         LOGGER.warn("Couldn't read the explored map {}", from, e);
         read = Map.of();
      }

      for (Map.Entry<Long, int[]> entry : read.entrySet()) {
         put(entry.getKey(), entry.getValue());
      }
   }

   private static void close(boolean wait) {
      if (open == null) {
         return;
      }

      if (dirty) {
         save(wait);
      }

      open = null;
      file = null;
      CHUNKS.clear();
      REGIONS.clear();
      MapTiles.clear();
   }

   private static void save(boolean wait) {
      dirty = false;
      savedAt = System.currentTimeMillis();
      Path to = file;
      Map<Long, int[]> snapshot = new HashMap<>(CHUNKS);   // the arrays are never changed once stored
      var task = IO.submit(() -> write(to, snapshot));
      if (wait) {
         try {
            task.get();
         } catch (Exception e) {
            LOGGER.warn("Couldn't save the explored map {}", to, e);
         }
      }
   }

   private static Map<Long, int[]> read(Path from) throws IOException {
      Map<Long, int[]> chunks = new HashMap<>();
      if (!Files.isRegularFile(from)) {
         return chunks;
      }

      try (InputStream raw = Files.newInputStream(from);
           DataInputStream in = new DataInputStream(new BufferedInputStream(new GZIPInputStream(raw)))) {
         if (in.readInt() != MAGIC || in.readInt() != VERSION) {
            return chunks;
         }

         int count = in.readInt();
         for (int i = 0; i < count; i++) {
            long pos = in.readLong();
            int[] colours = new int[256];
            for (int j = 0; j < 256; j++) {
               colours[j] = in.readInt();
            }

            chunks.put(pos, colours);
         }
      }

      return chunks;
   }

   private static void write(Path to, Map<Long, int[]> chunks) {
      try {
         Files.createDirectories(to.getParent());
         Path temp = to.resolveSibling(to.getFileName() + ".tmp");
         try (OutputStream raw = Files.newOutputStream(temp);
              DataOutputStream out = new DataOutputStream(new BufferedOutputStream(new GZIPOutputStream(raw)))) {
            out.writeInt(MAGIC);
            out.writeInt(VERSION);
            out.writeInt(chunks.size());
            for (Map.Entry<Long, int[]> entry : chunks.entrySet()) {
               out.writeLong(entry.getKey());
               for (int colour : entry.getValue()) {
                  out.writeInt(colour);
               }
            }
         }

         Files.move(temp, to, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
      } catch (IOException e) {
         LOGGER.warn("Couldn't save the explored map {}", to, e);
      }
   }

   private static void put(long pos, int[] colours) {
      CHUNKS.put(pos, colours);
      int cx = (int)pos;
      int cz = (int)(pos >> 32);
      REGIONS.add(key(Math.floorDiv(cx, MapTiles.CHUNKS), Math.floorDiv(cz, MapTiles.CHUNKS)));
      MapTiles.chunkChanged(cx, cz, colours);
   }

   // ---- scanning ---------------------------------------------------------------------------------------------------

   private static int[][] spiral(int radius) {
      int side = 2 * radius + 1;
      int[][] offsets = new int[side * side][];
      int i = 0;
      for (int dz = -radius; dz <= radius; dz++) {
         for (int dx = -radius; dx <= radius; dx++) {
            offsets[i++] = new int[]{dx, dz};
         }
      }

      Arrays.sort(offsets, (a, b) -> {
         int ring = Integer.compare(Math.max(Math.abs(a[0]), Math.abs(a[1])), Math.max(Math.abs(b[0]), Math.abs(b[1])));
         return ring != 0 ? ring : Integer.compare(a[0] * a[0] + a[1] * a[1], b[0] * b[0] + b[1] * b[1]);
      });
      return offsets;
   }

   private static void scan(Minecraft mc, ClientLevel level) {
      int radius = Math.min(MAX_RADIUS, mc.options.getEffectiveRenderDistance());
      int count = (2 * radius + 1) * (2 * radius + 1);
      int pcx = mc.player.getBlockX() >> 4;
      int pcz = mc.player.getBlockZ() >> 4;
      int startY = mc.player.getBlockY() + 2;

      // chunks you have never seen first, nearest first
      int made = 0;
      for (int i = 0; i < count && made < NEW_PER_TICK; i++) {
         int cx = pcx + SPIRAL[i][0];
         int cz = pcz + SPIRAL[i][1];
         if (CHUNKS.containsKey(key(cx, cz))) {
            continue;
         }

         LevelChunk chunk = level.getChunkSource().getChunk(cx, cz, ChunkStatus.FULL, false);
         if (chunk != null && !chunk.isEmpty()) {
            colour(level, chunk, cx, cz, startY);
            made++;
         }
      }

      // then a slow sweep over the known ones, for blocks that changed
      for (int step = 0; step < AGAIN_PER_TICK; step++) {
         again = (again + 1) % count;
         int cx = pcx + SPIRAL[again][0];
         int cz = pcz + SPIRAL[again][1];
         LevelChunk chunk = CHUNKS.containsKey(key(cx, cz)) ? level.getChunkSource().getChunk(cx, cz, ChunkStatus.FULL, false) : null;
         if (chunk != null && !chunk.isEmpty()) {
            colour(level, chunk, cx, cz, startY);
         }
      }
   }

   /// Colours one chunk (and stores it when it changed).
   private static void colour(ClientLevel level, LevelChunk chunk, int cx, int cz, int startY) {
      boolean ceiling = level.dimensionType().hasCeiling();
      int minY = level.getMinY();
      int baseX = cx << 4;
      int baseZ = cz << 4;
      // surface heights of this chunk plus the row north and the column west of it (for the slope light)
      int[] heights = new int[17 * 17];
      BlockState[] tops = new BlockState[256];
      int[] depths = new int[256];
      BlockState[] floors = new BlockState[256];
      BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
      LevelChunk north = level.getChunkSource().getChunk(cx, cz - 1, ChunkStatus.FULL, false);
      LevelChunk west = level.getChunkSource().getChunk(cx - 1, cz, ChunkStatus.FULL, false);
      LevelChunk northWest = level.getChunkSource().getChunk(cx - 1, cz - 1, ChunkStatus.FULL, false);
      for (int z = 0; z < 16; z++) {
         for (int x = 0; x < 16; x++) {
            int bx = baseX + x;
            int bz = baseZ + z;
            int y = ceiling ? startY : chunk.getHeight(Heightmap.Types.WORLD_SURFACE, bx, bz);
            BlockState state;
            if (!ceiling && y <= minY) {
               state = null;
            } else {
               pos.set(bx, y, bz);
               state = chunk.getBlockState(pos);
               while (y > minY && state.getMapColor(level, pos) == MapColor.NONE) {
                  pos.setY(--y);
                  state = chunk.getBlockState(pos);
               }

               if (y <= minY) {
                  state = null;
               } else if (!state.getFluidState().isEmpty()) {
                  int depth = 0;
                  BlockState below;
                  int by = y;
                  do {
                     pos.setY(--by);
                     below = chunk.getBlockState(pos);
                     depth++;
                  } while (by > minY && !below.getFluidState().isEmpty());

                  depths[z * 16 + x] = depth;
                  floors[z * 16 + x] = below;
               }
            }

            tops[z * 16 + x] = state;
            heights[(z + 1) * 17 + x + 1] = y;
         }
      }

      // the neighbours' edge (their heightmap; your own edge where they aren't loaded)
      for (int i = 0; i < 16; i++) {
         heights[i + 1] = north != null && !ceiling ? north.getHeight(Heightmap.Types.WORLD_SURFACE, baseX + i, baseZ - 1) - 1 : heights[17 + i + 1];
         heights[(i + 1) * 17] = west != null && !ceiling ? west.getHeight(Heightmap.Types.WORLD_SURFACE, baseX - 1, baseZ + i) - 1 : heights[(i + 1) * 17 + 1];
      }

      heights[0] = northWest != null && !ceiling ? northWest.getHeight(Heightmap.Types.WORLD_SURFACE, baseX - 1, baseZ - 1) - 1 : heights[18];
      if (!ceiling) {
         // inner heights the same way as the edge (heightmap top block), so slopes match across chunk borders
         for (int z = 0; z < 16; z++) {
            for (int x = 0; x < 16; x++) {
               heights[(z + 1) * 17 + x + 1] = chunk.getHeight(Heightmap.Types.WORLD_SURFACE, baseX + x, baseZ + z) - 1;
            }
         }
      }

      int[] colours = new int[256];
      for (int z = 0; z < 16; z++) {
         for (int x = 0; x < 16; x++) {
            int i = z * 16 + x;
            BlockState state = tops[i];
            if (state == null) {
               colours[i] = VOID;
               continue;
            }

            int h = heights[(z + 1) * 17 + x + 1];
            pos.set(baseX + x, h, baseZ + z);
            MapColor map = state.getMapColor(level, pos);
            int colour;
            if (depths[i] > 0 && map == MapColor.WATER) {
               int water = BiomeColors.getAverageWaterColor(level, pos);
               int floor = floors[i] == null ? water : base(level, floors[i], floors[i].getMapColor(level, pos), pos);
               int depth = depths[i];
               float see = depth <= 1 ? 0.45F : depth <= 3 ? 0.28F : depth <= 6 ? 0.12F : 0.0F;
               colour = ARGB.srgbLerp(see, ARGB.opaque(water), floor);
               colour = ARGB.scaleRGB(colour, 0.95F - Math.min(depth, 24) * 0.018F);
            } else {
               int slope = (h - heights[z * 17 + x + 1]) + (h - heights[(z + 1) * 17 + x]);
               float light = 0.94F + Math.max(-4, Math.min(4, slope)) * 0.065F;
               colour = ARGB.scaleRGB(base(level, state, map, pos), light);
            }

            colours[i] = ARGB.opaque(colour);
         }
      }

      long key = key(cx, cz);
      int[] was = CHUNKS.get(key);
      if (was == null || !Arrays.equals(was, colours)) {
         put(key, colours);
         dirty = true;
      }
   }

   /// A block's own colour: grass and leaves in their biome's colours, everything else its map colour at full light.
   private static int base(ClientLevel level, BlockState state, MapColor map, BlockPos pos) {
      if (map == MapColor.GRASS) {
         return ARGB.scaleRGB(ARGB.opaque(BiomeColors.getAverageGrassColor(level, pos)), 0.9F);
      }

      if (map == MapColor.PLANT) {
         return ARGB.scaleRGB(ARGB.opaque(BiomeColors.getAverageFoliageColor(level, pos)), 0.78F);
      }

      if (map == MapColor.WATER) {
         return ARGB.opaque(BiomeColors.getAverageWaterColor(level, pos));
      }

      return map == MapColor.NONE ? VOID : ARGB.opaque(map.calculateARGBColor(MapColor.Brightness.HIGH));
   }
}
