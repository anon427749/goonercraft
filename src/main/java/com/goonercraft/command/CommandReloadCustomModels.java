package com.goonercraft.command;

import com.goonercraft.networking.PacketHandler;
import com.goonercraft.networking.UnknownPacket;
import com.goonercraft.util.ServerWhitelistManager;
import com.goonercraft.compat.CommandBase;
import com.goonercraft.compat.ICommandSender;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.MinecraftServer;

/**
 * <b>Role.</b> {@code /reloadcustommodels} (op level 2) — reloads the server's
 * custom-model registry and pushes the fresh model scales to every connected
 * player via {@link UnknownPacket} so client-side rendering matches the new
 * registry without a rejoin.
 */
public class CommandReloadCustomModels extends CommandBase {
   public static final CommandReloadCustomModels RELOAD_CUSTOM_MODELS_COMMAND = new CommandReloadCustomModels();

   public String getName() {
      return "reloadcustommodels";
   }

   public String getUsage(ICommandSender sender) {
      return "/reloadcustommodels";
   }

   public int getRequiredPermissionLevel() {
      return 2;
   }

   public void execute(MinecraftServer server, ICommandSender sender, String[] args) {
      ServerWhitelistManager.getModelCount(false);

      for (ServerPlayer player : server.getPlayerList().getPlayers()) {
         server.execute(() -> PacketHandler.networkWrapper.sendTo(new UnknownPacket(ServerWhitelistManager.getModelScales()), player));
      }
   }
}
