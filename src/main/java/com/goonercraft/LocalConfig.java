package com.goonercraft;

import net.neoforged.neoforge.common.ModConfigSpec;

/// This game's own settings (`config/goonercraft-local.toml`, a NeoForge LOCAL config: read on a client and on a
/// dedicated server alike, never synced). A singleplayer world uses the client's file, a server its own. This NeoForge
/// has no COMMON config type: LOCAL is the one for settings of the game's server side.
public final class LocalConfig {
   private static final ModConfigSpec.Builder BUILDER = new ModConfigSpec.Builder();
   /// Who advances scene steps ([com.goonercraft.scene.ServerScenes]).
   public static final ModConfigSpec.BooleanValue CLIENT_SCENES = BUILDER
      .comment("Scene steps advanced by the clients that draw the girl (the old way) instead of by the server.",
         "Also: the system property goonercraft.clientScenes=true. The server's setting is used by every player on it.")
      .define("clientScenes", false);
   /// The girls' houses, goblin lairs and kobold camps in new chunks ([com.goonercraft.worldgen.ConfigWorldGenHandler]).
   /// Was `shouldGenBuildings` in `config/goonercraft.json`.
   public static final ModConfigSpec.BooleanValue GENERATE_BUILDINGS = BUILDER
      .comment("Generate the girls' houses, goblin lairs and kobold camps in newly generated chunks.")
      .define("generateBuildings", true);
   public static final ModConfigSpec SPEC = BUILDER.build();

   private LocalConfig() {
   }

   public static boolean generateBuildings() {
      return !SPEC.isLoaded() || GENERATE_BUILDINGS.get();
   }
}
