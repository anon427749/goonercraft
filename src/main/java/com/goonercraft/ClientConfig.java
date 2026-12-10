package com.goonercraft;

import net.neoforged.neoforge.common.ModConfigSpec;

/// Client settings (`config/goonercraft-client.toml`), shown as toggles in the Settings tab of the UI window ([com.goonercraft.client.gui.ui.SettingsTab]).
public final class ClientConfig {
   private static final ModConfigSpec.Builder BUILDER = new ModConfigSpec.Builder();
   /// Draw the player's own dick in normal play (first and third person), with the worn condom on it.
   public static final ModConfigSpec.BooleanValue SHOW_OWN_DICK = BUILDER
      .comment("Show your own dick in normal play (with the worn condom on it).")
      .define("showOwnDick", true);
   /// Jiggle physics for the player's own dick (it lags behind and swings with his movement).
   public static final ModConfigSpec.BooleanValue SHOW_QUEST = BUILDER
      .comment("The tracked quest on screen (top right).")
      .define("showQuest", true);
   public static final ModConfigSpec.BooleanValue DICK_JIGGLE = BUILDER
      .comment("Jiggle physics for your own dick.")
      .define("dickJiggle", true);
   /// The x-ray cut-away during scenes ([com.goonercraft.client.gui.XrayHud], also toggled with X).
   public static final ModConfigSpec.BooleanValue XRAY = BUILDER
      .comment("Show the x-ray view during scenes.")
      .define("xray", true);
   /// The girls' voice blips while their dialogue types out ([com.goonercraft.client.gui.DialogueBox]).
   public static final ModConfigSpec.BooleanValue VOICE_BLIPS = BUILDER
      .comment("Play the girls' voice blips while their lines type out.")
      .define("voiceBlips", true);
   /// Her bond level after a girl's name tag (` [Lv.3]`, [com.goonercraft.progress.Bond#tag]).
   public static final ModConfigSpec.BooleanValue SHOW_BOND_LEVEL = BUILDER
      .comment("Show your bond level next to a girl's name.")
      .define("showBondLevel", true);
   /// The girls' bodies drawn blocky (every cube catching the light on its own) instead of round shaded
   /// ([com.goonercraft.client.renderer.GirlRenderer]).
   public static final ModConfigSpec.BooleanValue BLOCKY_BODY = BUILDER
      .comment("Draw the girls' bodies blocky instead of round shaded.")
      .define("blockyBody", false);
   /// Galath's futa parts ([com.goonercraft.client.model.GalathNpcModel]; also `/futa true|false`,
   /// [com.goonercraft.command.CommandFuta]). Was the file `goonercraft/futa`.
   public static final ModConfigSpec.BooleanValue FUTA = BUILDER
      .comment("Show Galath's futa parts (also: /futa true or /futa false).")
      .define("futa", true);
   /// Riding a girl in first person: her head left out of view ([com.goonercraft.client.renderer.GirlRenderer]).
   public static final ModConfigSpec.BooleanValue HIDE_MOUNT_HEAD = BUILDER
      .comment("Hide the head of the girl you ride in first person.")
      .define("hideMountHead", false);
   /// Where the ride HUDs (Amalyth's, Galath's) sit ([RideHudSpot]).
   public static final ModConfigSpec.EnumValue<RideHudSpot> RIDE_HUD_SPOT = BUILDER
      .comment("Where the ride HUD sits: TOP (middle), TOP_LEFT, TOP_RIGHT or HOTBAR (above the hotbar).")
      .defineEnum("rideHudSpot", RideHudSpot.TOP);
   /// The mod's menus in the modern look ([com.goonercraft.client.gui.ui.Glass]: see through boxes over the blurred
   /// world) instead of the solid pink one (the legacy look). On by default.
   public static final ModConfigSpec.BooleanValue MODERN_UI = BUILDER
      .comment("Use the modern see through look for the mod's menus instead of the solid one.")
      .define("modernUi", true);
   /// The menus' colour as RGB, -1 for the default rose ([com.goonercraft.client.gui.ui.UiTheme#sync]).
   public static final ModConfigSpec.IntValue UI_TINT = BUILDER
      .comment("The menus' colour as an RGB number (e.g. 3381759 for a light blue), -1 for the default rose.")
      .defineInRange("uiTint", -1, -1, 0xFFFFFF);
   /// Girls can get pregnant from you (and you, as a Gender Fluid girl). The server keeps each player's choice
   /// ([com.goonercraft.networking.PregnancyPrefPacket]); `/unpregnant` ends the ones already going.
   public static final ModConfigSpec.BooleanValue PREGNANCY = BUILDER
      .comment("Girls can get pregnant from you. Off: no new pregnancies (/unpregnant ends the ones already going).")
      .define("pregnancy", true);
   public static final ModConfigSpec SPEC = BUILDER.build();

   private ClientConfig() {
   }

   public static boolean futa() {
      return !SPEC.isLoaded() || FUTA.get();
   }
}
