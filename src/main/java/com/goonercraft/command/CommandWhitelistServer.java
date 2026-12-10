package com.goonercraft.command;

import com.goonercraft.util.ServerWhitelistManager;
import com.goonercraft.compat.CommandBase;
import com.goonercraft.compat.ICommandSender;
import net.minecraft.server.MinecraftServer;
import net.minecraft.network.chat.Component;
import net.minecraft.ChatFormatting;
import com.goonercraft.compat.IClientCommand;

/**
 * <b>Role.</b> {@code /whitelistserver [confirm]} — client-side opt-in for a
 * server to push custom models: adds the current server IP to
 * {@code goonercraft/custom_models/whitelisted_servers.txt} and requests the model
 * download. The two-step confirm is a security gate (only whitelist servers you
 * trust).
 */
public class CommandWhitelistServer extends CommandBase implements IClientCommand {
   public static final CommandWhitelistServer WHITELIST_SERVER_COMMAND = new CommandWhitelistServer();

   public String getName() {
      return "whitelistserver";
   }

   public String getUsage(ICommandSender sender) {
      return "/whitelistserver";
   }

   public boolean allowUsageWithoutPrefix(ICommandSender sender, String args) {
      return false;
   }

   public boolean checkPermission(MinecraftServer server, ICommandSender sender) {
      return true;
   }

   public void execute(MinecraftServer server, ICommandSender sender, String[] args) {
      String key = ServerWhitelistManager.getCustomModelsKey();
      if (key == null) {
         sender.sendMessage(Component.literal(ChatFormatting.YELLOW + "This is a multiplayer feature only"));
      } else if (ServerWhitelistManager.isModelWhitelisted(key)) {
         sender.sendMessage(Component.literal(ChatFormatting.GREEN + "Server is already whitelisted :)"));
      } else {
         boolean confirmed = args.length > 0 && "confirm".equals(args[0]);
         if (!confirmed) {
            sender.sendMessage(
               Component.literal(
                  ChatFormatting.YELLOW + "By whitelisting this server, you allow the server to send you the custom models that are used on it"
               )
            );
            sender.sendMessage(Component.literal(ChatFormatting.RED + "ONLY WHITELIST SERVERS, WHOSE SERVER OWNER YOU KNOW AND TRUST"));
            sender.sendMessage(Component.literal(ChatFormatting.YELLOW + "to confirm your decision type:"));
            sender.sendMessage(Component.literal(ChatFormatting.GREEN + "/whitelistserver confirm"));
         } else {
            ServerWhitelistManager.initWhitelistFile(key);
            sender.sendMessage(Component.literal(ChatFormatting.GREEN + "confirmed :)"));
            ServerWhitelistManager.reloadCustomModels();
         }
      }
   }
}
