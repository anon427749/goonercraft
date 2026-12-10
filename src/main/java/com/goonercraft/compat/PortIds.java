package com.goonercraft.compat;

import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.resources.Identifier;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/// 1.12 `new ResourceLocation(...)` semantics on top of 26.3 [Identifier]: both parts are lower-cased (1.12 did that
/// silently, 26.3 throws on upper case) and a missing namespace means `minecraft`.
/// Use this for every identifier built from an old 1.12 string constant, e.g. `PortIds.of("goonercraft", "textures/gui/girlinventory.png")`.
/// Characters 26.3 doesn't allow at all (1.12 accepted e.g. spaces in saved-data names) become `_`, with a warning.
public final class PortIds {
   private static final Logger LOGGER = LogManager.getLogger("PortIds");
   private static final Set<String> WARNED = ConcurrentHashMap.newKeySet();

   private PortIds() {
   }

   public static Identifier of(String location) {
      String lower = location.toLowerCase(Locale.ROOT);
      int colon = lower.indexOf(':');
      return colon < 0 ? build("minecraft", lower, location) : build(colon == 0 ? "minecraft" : lower.substring(0, colon), lower.substring(colon + 1), location);
   }

   public static Identifier of(String namespace, String path) {
      return build(namespace.toLowerCase(Locale.ROOT), path.toLowerCase(Locale.ROOT), namespace + ":" + path);
   }

   private static Identifier build(String namespace, String path, String original) {
      String ns = clean(namespace, false);
      String p = clean(path, true);
      if ((!ns.equals(namespace) || !p.equals(path)) && WARNED.add(original)) {
         LOGGER.warn("Identifier '{}' has characters 26.3 doesn't allow; using '{}:{}'", original, ns, p);
      }
      return Identifier.fromNamespaceAndPath(ns, p);
   }

   private static String clean(String s, boolean path) {
      StringBuilder out = new StringBuilder(s.length());
      for (int i = 0; i < s.length(); i++) {
         char c = s.charAt(i);
         out.append(path ? (Identifier.validPathChar(c) ? c : '_') : (Identifier.validNamespaceChar(c) ? c : '_'));
      }
      return out.toString();
   }
}
