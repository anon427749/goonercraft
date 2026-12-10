package com.goonercraft.compat;

/// Replacement for 1.12's `CommandException`; its message is shown to the sender in red.
public class CommandException extends Exception {
   public CommandException(String message, Object... args) {
      super(args.length == 0 ? message : String.format(message, args));
   }
}
