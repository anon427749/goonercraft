package com.goonercraft.porttest;

import com.goonercraft.Main;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.world.Difficulty;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;

/// `/porttest newworld`: leaves the test world and makes a brand new survival world (random seed, default settings),
/// like the Create World screen; logs how long until the player is in it, or that it hung (a stuck "Loading terrain").
@EventBusSubscriber(modid = Main.MODID, value = Dist.CLIENT)
public final class NewWorldTest {
   static int stage;
   static long startedAt;
   static String name;
   /// `newworld open <save>`: opens that save (folder name in saves) instead of making a new one.
   static String open;
   /// `newworld flat <name>`: a creative flat test world (the game's own test world dimensions) named `name`: the
   /// template the test clients copy (tools/run_client.ps1 run/templates).
   static boolean flat;

   private NewWorldTest() {
   }

   public static int start(String args) {
      Minecraft mc = Minecraft.getInstance();
      String[] parts = args.trim().split("\s+");
      open = parts.length > 2 && parts[1].equals("open") ? parts[2] : null;
      flat = parts.length > 2 && parts[1].equals("flat");
      name = open != null ? open : flat ? parts[2] : "porttest_new_" + (System.currentTimeMillis() % 100000L);
      log("leaving the world, making " + name);
      stage = 1;
      startedAt = System.currentTimeMillis();
      mc.execute(() -> mc.disconnect(new TitleScreen(), false));
      return 1;
   }

   static void log(String line) {
      Main.LOGGER.info("PORTTEST newworld {}", line);
   }

   @SubscribeEvent
   public static void onTick(ClientTickEvent.Post event) {
      Minecraft mc = Minecraft.getInstance();
      if (stage == 1 && mc.level == null && mc.getSingleplayerServer() == null) {
         stage = 2;
         startedAt = System.currentTimeMillis();
         log((open != null ? "opening " : "creating ") + name);
         if (open != null) {
            mc.createWorldOpenFlows().openWorld(open, () -> log("open cancelled"));
            return;
         }

         LevelSettings settings = new LevelSettings(name, flat ? GameType.CREATIVE : GameType.SURVIVAL,
            new LevelSettings.DifficultySettings(Difficulty.NORMAL, false, false), true, WorldDataConfiguration.DEFAULT);
         mc.createWorldOpenFlows().createFreshLevel(name, settings, WorldOptions.defaultWithRandomSeed(),
            flat ? WorldPresets::createTestWorldDimensions : WorldPresets::createNormalWorldDimensions, new TitleScreen());
      } else if (stage == 2) {
         long seconds = (System.currentTimeMillis() - startedAt) / 1000L;
         if (mc.player != null && mc.level != null && mc.gui.screen() == null) {
            log("in the world after " + seconds + " s at " + mc.player.blockPosition());
            Main.LOGGER.info("PORTTEST summary newworld result=LOADED after {} s", seconds);
            stage = 0;
         } else if (seconds > 0 && seconds % 15 == 0 && mc.level == null) {
            log("still loading after " + seconds + " s, screen=" + mc.gui.screen());
         }

         if (seconds > 240) {
            Main.LOGGER.info("PORTTEST summary newworld result=HUNG after {} s screen={}", seconds, mc.gui.screen());
            stage = 0;
         }
      }
   }
}
