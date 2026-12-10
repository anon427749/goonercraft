package com.goonercraft.porttest;

import com.goonercraft.Main;
import java.nio.file.Files;
import java.nio.file.Path;
import net.minecraft.client.Minecraft;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;

/// Dev-only: the job inbox of a dev client that stays open (`tools/run_client.ps1 -Serve`). Once a second it looks for
/// `run/jobs/now.cmd` (written by the runner while it holds the shared lock), deletes it and runs its one line: `reload`
/// reloads the resources (new models, animations, textures without a restart), anything else is run as a client
/// command (`porttest ... stay`, `portshots ... stay`, `selfshots stay`). Logs `PORTJOB start <line>` and, for a
/// reload, `PORTJOB done`; the tests log their own end line (`PORTTEST summary`, `PORTSHOT done`, `SELFSHOT done`),
/// which the runner waits for.
public class PortJobs {
   private int ticks;

   @SubscribeEvent
   public void onClientTick(ClientTickEvent.Post event) {
      Minecraft mc = Minecraft.getInstance();
      GoblinThrowCheck.tick(mc);
      if (mc.player == null || mc.getSingleplayerServer() == null || ++this.ticks % 20 != 0) {
         return;
      }

      if (this.ticks == 100) {
         Main.LOGGER.info("PORTJOB ready");   // the runner waits for this before it sends the first job
      }

      Path file = mc.gameDirectory.toPath().resolve("jobs").resolve("now.cmd");
      if (!Files.exists(file)) {
         return;
      }

      String line;
      try {
         line = Files.readString(file).trim();
         Files.delete(file);
      } catch (java.io.IOException exception) {
         Main.LOGGER.info("PORTJOB failed to read " + exception);
         return;
      }

      Main.LOGGER.info("PORTJOB start " + line);
      if (line.equals("reload")) {
         mc.reloadResourcePacks().thenRun(() -> Main.LOGGER.info("PORTJOB done reload"));
      } else if (line.equals("datareload")) {   // the data packs (scenes, characters): `/reload`, done when they log
         mc.player.connection.sendCommand("reload");
      } else if (line.equals("goblinride")) {
         GoblinThrowCheck.startRide();
      } else if (line.equals("goblinthrow")) {
         GoblinThrowCheck.start();
      } else if (line.startsWith("lag ")) {   // `lag creative` or `lag <command>`: samples the client thread while it runs
         String what = line.substring(4);
         sample(Thread.currentThread(), what);
         if (what.startsWith("creative")) {   // `creative` or `creative <tab number>`
            if (what.contains(" ")) {   // the tab it opens on (the last one picked, a static)
               try {
                  var tab = what.endsWith("mod") ? com.goonercraft.PortRegistries.PORT_TAB.get()
                     : net.minecraft.core.registries.BuiltInRegistries.CREATIVE_MODE_TAB.stream().toList().get(Integer.parseInt(what.substring(9).trim()));
                  var field = net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen.class.getDeclaredField("selectedTab");
                  field.setAccessible(true);
                  field.set(null, tab);
               } catch (Exception exception) {
                  Main.LOGGER.info("PORTLAG no tab " + exception);
               }
            }

            mc.gui.setScreen(new net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen(
               mc.player, mc.player.connection.enabledFeatures(), mc.options.operatorItemsTab().get()));
         } else {
            mc.player.connection.sendCommand(what);
         }
      } else if (!line.isEmpty()) {
         if (mc.gui.screen() != null) {
            mc.gui.setScreen(null);
         }

         mc.player.connection.sendCommand(line);
      }
   }

   /// Samples a thread's stack every 2 ms for 5 s and logs where it spent its time (`PORTLAG` lines, then `PORTLAG done`).
   private static void sample(Thread target, String what) {
      Thread sampler = new Thread(() -> {
         java.util.Map<String, Integer> leaf = new java.util.HashMap<>();
         java.util.Map<String, Integer> mod = new java.util.HashMap<>();
         java.util.Map<String, Integer> chain = new java.util.HashMap<>();
         long end = System.nanoTime() + 5_000_000_000L;
         int samples = 0;
         while (System.nanoTime() < end) {
            StackTraceElement[] stack = target.getStackTrace();
            samples++;
            if (stack.length > 0) {
               leaf.merge(stack[0].getClassName() + "." + stack[0].getMethodName(), 1, Integer::sum);
               StringBuilder key = new StringBuilder();
               for (int i = 0; i < Math.min(14, stack.length); i++) {
                  key.append(" < ").append(stack[i].getClassName().replaceAll(".*\\.", "")).append('.').append(stack[i].getMethodName());
               }

               chain.merge(key.toString(), 1, Integer::sum);
               for (StackTraceElement frame : stack) {
                  if (frame.getClassName().startsWith("com.goonercraft") && !frame.getClassName().contains("porttest")) {
                     mod.merge(frame.getClassName().replaceAll(".*\\.", "") + "." + frame.getMethodName(), 1, Integer::sum);
                     break;
                  }
               }
            }

            try {
               Thread.sleep(2);
            } catch (InterruptedException exception) {
               return;
            }
         }

         Main.LOGGER.info("PORTLAG " + what + " samples " + samples);
         log("leaf", leaf, 15);
         log("mod", mod, 15);
         log("chain", chain, 12);
         Main.LOGGER.info("PORTLAG done");
      }, "port-lag-sampler");
      sampler.setDaemon(true);
      sampler.start();
   }

   private static void log(String kind, java.util.Map<String, Integer> counts, int top) {
      counts.entrySet().stream().sorted(java.util.Map.Entry.<String, Integer>comparingByValue().reversed()).limit(top)
         .forEach(entry -> Main.LOGGER.info("PORTLAG " + kind + " " + entry.getValue() + " " + entry.getKey()));
   }
}
