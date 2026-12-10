package com.goonercraft.compat;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/// Replacement for Forge 1.12's `MessageContext`.
/// - `ctx.side` – which side is handling the message
/// - `ctx.getServerHandler().player` – the sending [ServerPlayer] (server side only)
/// - `ctx.player()` – the player on either side (client: the local player)
/// - `ctx.neo` – the underlying NeoForge context
public final class MessageContext {
   public final Side side;
   public final IPayloadContext neo;

   MessageContext(IPayloadContext neo) {
      this.neo = neo;
      this.side = neo.flow().isServerbound() ? Side.SERVER : Side.CLIENT;
   }

   public ServerHandler getServerHandler() {
      return new ServerHandler((ServerPlayer)this.neo.player());
   }

   public Player player() {
      return this.neo.player();
   }

   public static final class ServerHandler {
      public final ServerPlayer player;

      ServerHandler(ServerPlayer player) {
         this.player = player;
      }
   }
}
