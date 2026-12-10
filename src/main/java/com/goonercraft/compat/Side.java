package com.goonercraft.compat;

/// Replacement for Forge 1.12's `Side`: which logical side a message is handled on.
public enum Side {
   CLIENT,
   SERVER;

   public boolean isClient() {
      return this == CLIENT;
   }

   public boolean isServer() {
      return this == SERVER;
   }
}
