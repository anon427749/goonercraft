package com.goonercraft.client.genderfluid;

import com.mojang.brigadier.arguments.StringArgumentType;
import com.goonercraft.Main;
import com.goonercraft.genderfluid.SteveBot;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterClientCommandsEvent;

/// Client half of [SteveBot]: the `/steve_bot` (`/male_bot`) client command (singleplayer) and the id whose default
/// skin is Steve's (the default skin table is client code).
@EventBusSubscriber(modid = Main.MODID, value = Dist.CLIENT)
public final class SteveBotCommands {
   static {
      SteveBot.ID = steveId();
   }

   private SteveBotCommands() {
   }

   static UUID steveId() {
      net.minecraft.world.entity.player.PlayerSkin steve = net.minecraft.client.resources.DefaultPlayerSkin.getDefaultSkin();
      for (int i = 0; i < 1000; i++) {
         UUID id = UUID.nameUUIDFromBytes(("goonercraft:steve_bot" + (i == 0 ? "" : ":" + i)).getBytes());
         if (net.minecraft.client.resources.DefaultPlayerSkin.get(id).equals(steve)) {
            return id;
         }
      }

      return UUID.nameUUIDFromBytes("goonercraft:steve_bot".getBytes());
   }

   @SubscribeEvent
   public static void onCommands(RegisterClientCommandsEvent event) {
      for (String name : new String[]{"steve_bot", "male_bot"}) {
         event.getDispatcher().register(Commands.literal(name)
            .executes(context -> run(""))
            .then(Commands.argument("what", StringArgumentType.word()).executes(context -> run(StringArgumentType.getString(context, "what")))));
      }
   }

   static int run(String what) {
      Minecraft mc = Minecraft.getInstance();
      MinecraftServer server = mc.getSingleplayerServer();
      if (server == null || mc.player == null) {
         return 0;
      }

      UUID me = mc.player.getUUID();
      server.execute(() -> {
         ServerPlayer player = server.getPlayerList().getPlayer(me);
         if ("remove".equals(what)) {
            SteveBot.remove(server);
            player.sendSystemMessage(Component.literal("Steve bot removed."));
         } else {
            SteveBot.spawn(player);
            player.sendSystemMessage(Component.literal("Steve bot is here. As a girl he will ask you for scenes (Y yes, N no). /male_bot remove sends him away."));
         }
      });
      return 1;
   }
}
