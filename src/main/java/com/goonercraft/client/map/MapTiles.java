package com.goonercraft.client.map;

import com.goonercraft.Main;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.Identifier;

/// CLIENT: the explored map ([ExploredMap]) as textures, so drawing it costs one blit per region instead of a fill per
/// block. A region is [#CHUNKS] x [#CHUNKS] chunks, one texture of [#SIZE] px (a pixel per block; unexplored pixels are
/// clear). Textures are made the first time the map shows a region, refreshed when one of its chunks gets new colours
/// (uploads spread over frames) and dropped again when the map hasn't shown them for a while.
public final class MapTiles {
   public static final int CHUNKS = 8;
   public static final int SIZE = CHUNKS * 16;
   /// Uploads per frame (a fresh region and changed regions alike).
   static final int UPLOADS_PER_FRAME = 12;
   /// More textures than this and the ones not shown for [#UNUSED_FRAMES] frames are released.
   static final int KEEP = 384;
   static final int UNUSED_FRAMES = 600;
   private static final Map<Long, Tile> TILES = new HashMap<>();
   private static int made;
   private static int uploads;
   private static long frame;

   private static final class Tile {
      final Identifier id;
      final DynamicTexture texture;
      boolean dirty = true;
      boolean uploaded;
      long used;

      Tile(Identifier id, DynamicTexture texture) {
         this.id = id;
         this.texture = texture;
      }
   }

   private MapTiles() {
   }

   /// Call once per frame the map is drawn: resets the upload budget and releases old textures.
   public static void beginFrame() {
      frame++;
      uploads = 0;
      if (TILES.size() > KEEP && frame % 60 == 0) {
         Iterator<Tile> it = TILES.values().iterator();
         while (it.hasNext()) {
            Tile tile = it.next();
            if (frame - tile.used > UNUSED_FRAMES) {
               Minecraft.getInstance().getTextureManager().release(tile.id);
               it.remove();
            }
         }
      }
   }

   /// The texture of region (`rx`, `rz`), or null when nothing there is explored (or it isn't uploaded yet).
   public static Identifier tile(int rx, int rz) {
      long key = ExploredMap.key(rx, rz);
      Tile tile = TILES.get(key);
      if (tile == null) {
         if (!ExploredMap.hasRegion(rx, rz) || uploads >= UPLOADS_PER_FRAME) {
            return null;
         }

         String name = "map_tile_" + made++;
         Identifier id = Identifier.fromNamespaceAndPath(Main.MODID, "dynamic/" + name);
         DynamicTexture texture = new DynamicTexture(() -> name, SIZE, SIZE, true);
         Minecraft.getInstance().getTextureManager().register(id, texture);
         tile = new Tile(id, texture);
         TILES.put(key, tile);
         for (int z = 0; z < CHUNKS; z++) {
            for (int x = 0; x < CHUNKS; x++) {
               int[] colours = ExploredMap.chunk(rx * CHUNKS + x, rz * CHUNKS + z);
               if (colours != null) {
                  write(tile, x, z, colours);
               }
            }
         }
      }

      tile.used = frame;
      if (tile.dirty && uploads < UPLOADS_PER_FRAME) {
         tile.texture.upload();
         tile.dirty = false;
         tile.uploaded = true;
         uploads++;
      }

      return tile.uploaded ? tile.id : null;
   }

   /// New colours for a chunk: written into its region's texture if that exists.
   static void chunkChanged(int cx, int cz, int[] colours) {
      Tile tile = TILES.get(ExploredMap.key(Math.floorDiv(cx, CHUNKS), Math.floorDiv(cz, CHUNKS)));
      if (tile != null) {
         write(tile, Math.floorMod(cx, CHUNKS), Math.floorMod(cz, CHUNKS), colours);
      }
   }

   private static void write(Tile tile, int x, int z, int[] colours) {
      var pixels = tile.texture.getPixels();
      for (int i = 0; i < 256; i++) {
         pixels.setPixel(x * 16 + (i & 15), z * 16 + (i >> 4), colours[i]);
      }

      tile.dirty = true;
   }

   /// Drops every texture (another world or dimension).
   static void clear() {
      for (Tile tile : TILES.values()) {
         Minecraft.getInstance().getTextureManager().release(tile.id);
      }

      TILES.clear();
   }
}
