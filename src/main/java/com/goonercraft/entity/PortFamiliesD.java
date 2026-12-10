package com.goonercraft.entity;

import com.goonercraft.client.entity.PortFamiliesDClient;
import com.goonercraft.compat.PortSide;
import java.util.HashSet;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;

/// Side-safe helpers of the "families D" entities (code shared by the client and the server).
public final class PortFamiliesD {
   private PortFamiliesD() {
   }

   /// Old `I18n.format(key, new Object[0])` on a path that also runs on the server: the server has no language
   /// files (1.12 crashed on a dedicated server there), so the key itself is returned.
   public static String format(String key) {
      return PortSide.isClientDist() ? PortFamiliesDClient.format(key) : key;
   }

   /// Old `entity.setPositionAndUpdate(x, y, z)`: teleport on the server, move directly on the client.
   public static void setPositionAndUpdate(Entity entity, double x, double y, double z) {
      if (entity.level().isClientSide()) {
         entity.snapTo(x, y, z);
      } else {
         entity.teleportTo(x, y, z);
      }
   }

   /// Old `new HashSet<>(Arrays.asList(Biomes.X, ...))` (biomes are registry entries now).
   @SafeVarargs
   public static HashSet<Biome> biomes(Level level, ResourceKey<Biome>... keys) {
      HashSet<Biome> biomes = new HashSet<>();
      var registry = level.registryAccess().lookupOrThrow(Registries.BIOME);

      for (ResourceKey<Biome> key : keys) {
         registry.get(key).map(Holder::value).ifPresent(biomes::add);
      }

      return biomes;
   }
}
