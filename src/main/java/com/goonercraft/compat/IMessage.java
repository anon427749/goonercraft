package com.goonercraft.compat;

import io.netty.buffer.ByteBuf;

/// Drop-in replacement for Forge 1.12's `IMessage`. Messages keep their old `fromBytes`/`toBytes` and a public no-arg
/// constructor; [SimpleNetworkWrapper] wraps them in NeoForge payloads. The `ByteBuf` passed in is always a
/// `RegistryFriendlyByteBuf`, so [ByteBufUtils] can read/write item stacks too.
public interface IMessage {
   void fromBytes(ByteBuf buf);

   void toBytes(ByteBuf buf);
}
