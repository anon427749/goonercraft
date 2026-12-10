package com.goonercraft.compat;

/// Marker for commands that 1.12 registered with `ClientCommandHandler`; they go to `RegisterClientCommandsEvent`.
public interface IClientCommand {
   default boolean allowUsageWithoutPrefix(ICommandSender sender, String message) {
      return false;
   }
}
