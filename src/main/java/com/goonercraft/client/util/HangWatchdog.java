package com.goonercraft.client.util;

import com.goonercraft.Main;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.server.MinecraftServer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/// Hang watchdog (every client, the play copy too; was part of the dev bridge): when the client or server thread
/// hasn't ticked for 10 s it writes both threads' stacks to `<game folder>/hang.txt` and logs `PORTDEV hang`, again every
/// 10 s while it lasts. The dev bridge's `/status` and `/threads` read its tick times and [#stacks].
public final class HangWatchdog {
   public static volatile long lastClientTick = System.currentTimeMillis();
   public static volatile long lastServerTick;
   public static volatile int clientTicks;
   private static boolean started;
   private static Path gameDir;

   /// Starts the watchdog once, from the first client tick.
   @SubscribeEvent
   public void onClientTick(ClientTickEvent.Post event) {
      lastClientTick = System.currentTimeMillis();
      clientTicks++;
      if (!started) {
         started = true;
         gameDir = Minecraft.getInstance().gameDirectory.toPath().toAbsolutePath().normalize();   // "run/." -> "run"
         startWatchdog();
      }
   }

   @SubscribeEvent
   public void onServerTick(ServerTickEvent.Post event) {
      lastServerTick = System.currentTimeMillis();
   }

   private static void startWatchdog() {
      Thread thread = new Thread(() -> {
         long lastDump = 0;
         while (true) {
            try {
               Thread.sleep(1000);
            } catch (InterruptedException exception) {
               return;
            }

            long now = System.currentTimeMillis();
            long client = now - lastClientTick;
            MinecraftServer server = Minecraft.getInstance().getSingleplayerServer();
            long serverAge = server != null && lastServerTick > 0 ? now - lastServerTick : 0;
            // a world loading or being left stops the client thread for seconds (networking setup, saving): not a hang
            boolean inWorld = Minecraft.getInstance().level != null && Minecraft.getInstance().player != null;
            if (inWorld && (client > 10000 || serverAge > 10000) && now - lastDump > 10000) {
               lastDump = now;
               String dump = "hang at " + java.time.LocalTime.now() + ": client thread silent " + client + " ms, server thread "
                  + serverAge + " ms\n\n" + stacks("Render thread") + "\n" + stacks("Server thread");
               Main.LOGGER.info("PORTDEV hang client={}ms server={}ms (stacks in hang.txt)", client, serverAge);
               try {
                  Files.writeString(gameDir.resolve("hang.txt"), dump);
               } catch (IOException ignored) {
               }
            }
         }
      }, "dev-watchdog");
      thread.setDaemon(true);
      thread.start();
   }

   /// Stack traces of the threads whose name contains `name` (all threads for null or empty).
   public static String stacks(String name) {
      StringBuilder out = new StringBuilder();
      for (Map.Entry<Thread, StackTraceElement[]> entry : Thread.getAllStackTraces().entrySet()) {
         Thread thread = entry.getKey();
         if (name != null && !name.isEmpty() && !thread.getName().toLowerCase(Locale.ROOT).contains(name.toLowerCase(Locale.ROOT))) {
            continue;
         }

         out.append('"').append(thread.getName()).append("\" ").append(thread.getState()).append('\n');
         StackTraceElement[] stack = entry.getValue();
         for (int i = 0; i < Math.min(stack.length, 60); i++) {
            out.append("    at ").append(stack[i]).append('\n');
         }

         out.append('\n');
      }

      return out.toString();
   }
}
