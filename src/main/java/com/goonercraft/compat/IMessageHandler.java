package com.goonercraft.compat;

/// Drop-in replacement for Forge 1.12's `IMessageHandler`. Handlers must keep a public no-arg constructor.
/// Unlike 1.12, NeoForge already calls handlers on the main (game) thread, so scheduling onto the main thread
/// inside a handler is harmless but no longer required. A non-null return value is sent back to the sender.
public interface IMessageHandler<REQ extends IMessage, REPLY extends IMessage> {
   REPLY onMessage(REQ message, MessageContext ctx);
}
