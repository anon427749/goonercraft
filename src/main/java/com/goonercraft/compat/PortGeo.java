package com.goonercraft.compat;

import net.minecraft.resources.Identifier;

/// Converts the old GeckoLib 3 resource strings to GeckoLib 5 ids.
///
/// 1.12 kept models in `assets/<ns>/geo/**.geo.json` and animations in `assets/<ns>/animations/**.animation.json` and
/// referenced them by full path (e.g. `"<ns>:geo/foo.geo.json"`). The asset converter moves them to
/// `assets/<ns>/geckolib/models/**` and `assets/<ns>/geckolib/animations/**`, where GeckoLib 5 indexes them by the path
/// relative to that folder without suffix (`<ns>:foo`). Pass the old string unchanged.
public final class PortGeo {
   private PortGeo() {
   }

   /// Old `"<ns>:geo/x.geo.json"` → GeckoLib 5 model id `<ns>:x`.
   public static Identifier model(String oldPath) {
      return strip(oldPath, "geo/");
   }

   /// Old `"<ns>:animations/x.animation.json"` → GeckoLib 5 animation id `<ns>:x`.
   public static Identifier animation(String oldPath) {
      return strip(oldPath, "animations/");
   }

   /// Textures keep their 1.12 location (only lower-cased).
   public static Identifier texture(String oldPath) {
      return PortIds.of(oldPath);
   }

   private static Identifier strip(String oldPath, String folder) {
      Identifier id = PortIds.of(oldPath);
      String path = id.getPath();
      if (path.startsWith("geckolib/")) {
         path = path.substring("geckolib/".length());
      }
      if (path.startsWith("models/") && folder.equals("geo/")) {
         path = path.substring("models/".length());
      }
      if (path.startsWith(folder)) {
         path = path.substring(folder.length());
      }
      path = path.replaceFirst("((\\.geo)|((\\.animation)s?))?(\\.json)$", "");
      return id.withPath(path);
   }
}
