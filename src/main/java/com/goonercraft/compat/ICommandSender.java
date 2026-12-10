package com.goonercraft.compat;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;

/// Replacement for 1.12's `ICommandSender`, wrapping a Brigadier [CommandSourceStack].
public final class ICommandSender {
   public final CommandSourceStack source;

   public ICommandSender(CommandSourceStack source) {
      this.source = source;
   }

   public void sendMessage(Component message) {
      this.source.sendSystemMessage(message);
   }

   public Entity getCommandSenderEntity() {
      return this.source.getEntity();
   }

   public BlockPos getPosition() {
      return BlockPos.containing(this.source.getPosition());
   }

   public Level getEntityWorld() {
      return this.source.getLevel();
   }

   public MinecraftServer getServer() {
      return this.source.getServer();
   }

   public String getName() {
      return this.source.getTextName();
   }
}
