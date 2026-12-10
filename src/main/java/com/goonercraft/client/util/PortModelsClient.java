package com.goonercraft.client.util;

import com.goonercraft.util.ServerWhitelistManager;
import com.goonercraft.Main;
import com.mojang.blaze3d.platform.NativeImage;
import java.io.IOException;
import java.io.InputStream;
import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import org.apache.logging.log4j.Level;

/// Client-only half of [ServerWhitelistManager] (textures, chat output, server address, update notice). Only called from
/// [ServerWhitelistManager] behind `PortSide.isClientDist()` or from client-only code.
public final class PortModelsClient {
   private static final AtomicInteger TEXTURE_COUNTER = new AtomicInteger();

   private PortModelsClient() {
   }

   /// Old `renderEngine.getDynamicTextureLocation(name, new DynamicTexture(ImageIO.read(...)))`
   /// (1.12 named it `dynamic/<name>_<n>`). Returns null when the image cannot be read.
   public static Identifier loadTexture(String name, InputStream in) throws IOException {
      NativeImage image;
      try {
         image = NativeImage.read(in);
      } finally {
         in.close();
      }

      Identifier location = ServerWhitelistManager.portId("dynamic/" + name + "_" + TEXTURE_COUNTER.incrementAndGet());
      Minecraft.getInstance().getTextureManager().register(location, new DynamicTexture(location::toString, image));
      return location;
   }

   /// Old `renderEngine.deleteTexture(location)`.
   public static void releaseTexture(Identifier location) {
      Minecraft.getInstance().getTextureManager().release(location);
   }

   /// Old `ServerWhitelistManager.logInfo`: the message goes to the local player's chat when in a world, else to the log.
   public static void logInfo(Level level, String message) {
      LocalPlayer player = Minecraft.getInstance().player;
      if (player == null) {
         Main.LOGGER.log(level, message);
      } else {
         ChatFormatting color;
         if (Level.DEBUG.equals(level)) {
            color = ChatFormatting.DARK_GREEN;
         } else if (Level.ERROR.equals(level)) {
            color = ChatFormatting.RED;
         } else {
            color = ChatFormatting.WHITE;
         }

         player.sendSystemMessage(Component.literal(color.toString() + message));
      }
   }

   /// Old `ServerWhitelistManager.getCustomModelsKey`: host of the current multiplayer server, without the port.
   public static String serverAddress() {
      Minecraft minecraft = Minecraft.getInstance();
      ServerData serverData = minecraft.getCurrentServer();
      if (serverData == null) {
         return null;
      }

      String serverIp = serverData.ip;
      int portIndex = serverIp.indexOf(":");
      if (portIndex != -1) {
         serverIp = serverIp.substring(0, portIndex);
      }

      return serverIp;
   }

   /// Body of the old `ServerWhitelistManager.checkForUpdatesOnce` (update notice thread).
   public static void startUpdateCheck() {
      if (Boolean.TRUE) {
         return;                  // GoonerCraft has no release feed (yet): no update check
      }
      Thread t = new Thread(() -> {
         try {
            String latest = com.goonercraft.reskin.UpdateChecker.fetchLatestTag();
            if (latest == null) return; // offline / no release — silent
            final int localBuild = ServerWhitelistManager.localBuild();
            boolean outdated = com.goonercraft.reskin.UpdateChecker.isOutdatedBuild(localBuild, latest);
            if (outdated) {
               if (!com.goonercraft.reskin.UpdateChecker.alreadyNotified("build" + localBuild, latest)) {
                  com.goonercraft.reskin.UpdateChecker.markNotified("build" + localBuild, latest);
                  String body = com.goonercraft.reskin.UpdateChecker.fetchLatestBody();
                  final String change = com.goonercraft.reskin.UpdateChecker.summarizeBody(body, 5);
                  StringBuilder msg = new StringBuilder();
                  msg.append("§eYour GoonerCraft is outdated! (installed build ").append(localBuild).append(", latest ").append(latest).append(")");
                  msg.append("§7\nDownload: §bhttps://github.com/anon427749/goonercraft/releases");
                  if (change != null && !change.isEmpty()) {
                     msg.append("\n§7What's new in ").append(latest).append(":\n").append(change);
                  }
                  Minecraft.getInstance().execute(() -> {
                     if (Minecraft.getInstance().player != null) {
                        Minecraft.getInstance().player.sendSystemMessage(Component.literal(msg.toString()));
                     }
                  });
               }
            }
         } catch (Throwable ex) {
            // silent — update check must never crash the game
         }
      }, "goonercraft-update-check");
      t.setDaemon(true);
      t.start();
   }
}
