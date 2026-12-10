package com.goonercraft.client.entity;

import net.minecraft.client.resources.language.I18n;

/// Client-only helpers of the "families E" entities (old `I18n.format` calls of client-only code paths).
/// Only call it from code that runs on the client.
public final class PortFamiliesEClient {
   private PortFamiliesEClient() {
   }

   /// Old `I18n.format(key, new Object[0])`.
   public static String format(String key) {
      return I18n.get(key);
   }
}
