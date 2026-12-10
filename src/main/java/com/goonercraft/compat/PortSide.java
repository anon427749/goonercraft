package com.goonercraft.compat;

import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.neoforge.server.ServerLifecycleHooks;

/// Side / server helpers replacing `FMLCommonHandler` and the old int dimension ids.
public final class PortSide {
   private PortSide() {
   }

   /// True on the physical client (old `FMLCommonHandler.instance().getSide() == Side.CLIENT`).
   public static boolean isClientDist() {
      return FMLEnvironment.getDist() == Dist.CLIENT;
   }

   /// The running server (integrated or dedicated), or null when none is running.
   /// Old `FMLCommonHandler.instance().getMinecraftServerInstance()`.
   public static MinecraftServer server() {
      return ServerLifecycleHooks.getCurrentServer();
   }

   /// True on the running server's own thread (integrated or dedicated); replaces the thread-name guess of the old
   /// `ClientServerCheck` for code without a level at hand.
   public static boolean onServerThread() {
      MinecraftServer server = server();
      return server != null && server.isSameThread();
   }

   /// Old `server.addScheduledTask(task)`; runs immediately when there is no server.
   public static void runOnServer(Runnable task) {
      MinecraftServer server = server();
      if (server == null) {
         task.run();
      } else {
         server.execute(task);
      }
   }

   /// Old 1.12 int dimension id → dimension key (0 overworld, -1 nether, 1 end).
   public static ResourceKey<Level> dimensionKey(int id) {
      return switch (id) {
         case -1 -> Level.NETHER;
         case 1 -> Level.END;
         default -> Level.OVERWORLD;
      };
   }

   /// Dimension key → old 1.12 int id (0 for anything that isn't the nether or the end).
   public static int dimensionId(ResourceKey<Level> key) {
      if (key == Level.NETHER) {
         return -1;
      }
      return key == Level.END ? 1 : 0;
   }

   /// Old `entity.dimension` / `world.provider.getDimension()`.
   public static int dimensionId(Level level) {
      return dimensionId(level.dimension());
   }

   /// Old `DimensionManager.getWorld(id)` / `server.getWorld(id)`.
   public static ServerLevel level(int id) {
      MinecraftServer server = server();
      return server == null ? null : server.getLevel(dimensionKey(id));
   }
}
