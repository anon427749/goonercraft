package com.goonercraft.compat;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/// Replacement for 1.12's `player.openGui(Main.instance, id, world, x, y, z)` used by network handlers.
/// The GUI side (menus + screens) installs the real implementation into [#opener] during mod construction, e.g.
/// `PortNetGui.opener = (player, id, world, x, y, z) -> ...openMenu(...)`.
public final class PortNetGui {
   private static final Logger LOGGER = LogManager.getLogger();

   @FunctionalInterface
   public interface Opener {
      void open(ServerPlayer player, int id, Level world, int x, int y, int z);
   }

   public static volatile Opener opener = null;
   /// SERVER: the entity the menu being opened is for, when the caller knows it ([#openGui] with an entity) - the
   /// opener then uses it instead of looking for whoever stands at x/y/z (two girls on one block got mixed up: his
   /// screen showed one girl's slots while the server's menu was the other's, and items vanished into her).
   public static net.minecraft.world.entity.Entity target;

   private PortNetGui() {
   }

   /// [#openGui] for this entity (at its block).
   public static void openGui(ServerPlayer player, int id, net.minecraft.world.entity.Entity entity) {
      target = entity;
      try {
         openGui(player, id, entity.level(), entity.blockPosition().getX(), entity.blockPosition().getY(), entity.blockPosition().getZ());
      } finally {
         target = null;
      }
   }

   /// Old `player.openGui(Main.instance, id, world, x, y, z)`.
   public static void openGui(ServerPlayer player, int id, Level world, int x, int y, int z) {
      Opener current = opener;
      if (current == null) {
         LOGGER.warn("No GUI opener installed; cannot open gui {} for {}", id, player.getName().getString());
      } else {
         current.open(player, id, world, x, y, z);
      }
   }
}
