package com.goonercraft.genderfluid;

import com.mojang.authlib.GameProfile;
import com.goonercraft.entity.BaseGirlEntity;
import com.goonercraft.scene.SceneDefinition;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoRemovePacket;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoUpdatePacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.GameType;
import net.neoforged.neoforge.common.util.FakePlayer;

/// TEMPORARY test partner for the Gender Fluid potion (singleplayer): `/steve_bot` puts a Steve bot (a fake player)
/// next to you, `/steve_bot remove` takes him away. While you are a girl and free he asks you for one of her scenes
/// every [#ASK_EVERY] ticks (the prompt: Y yes, N no); in the scene he goes slow, faster, slow again and finishes
/// ([GenderFluidClient#driveBot], run on your client). He is in creative (her heat or cold never hurts him).
/// Server side only: the client command and the Steve skin id are in client.genderfluid.SteveBotCommands.
public final class SteveBot {
   /// His id: one whose default skin is Steve's (the default skin is picked from the id; the first one gave Alex).
   /// The skin table is client code: SteveBotCommands sets the real one when the client starts.
   public static UUID ID = UUID.nameUUIDFromBytes("goonercraft:steve_bot".getBytes());
   static final int ASK_EVERY = 400;
   static FakePlayer bot;
   static int askIn = 100;
   /// The test harness asks itself (the bot waits).
   public static boolean quiet;

   private SteveBot() {
   }

   /// SERVER: the bot three blocks in front of this player, facing him, shown to every client.
   public static FakePlayer spawn(ServerPlayer near) {
      MinecraftServer server = near.level().getServer();
      remove(server);
      ServerLevel level = (ServerLevel)near.level();
      FakePlayer fake = new FakePlayer(level, new GameProfile(ID, "Steve_Bot"));
      double yaw = Math.toRadians(near.getYRot());
      fake.snapTo(near.getX() - Math.sin(yaw) * 3.0, near.getY(), near.getZ() + Math.cos(yaw) * 3.0, near.getYRot() + 180.0F, 0.0F);
      fake.setYHeadRot(near.getYRot() + 180.0F);
      fake.setGameMode(GameType.CREATIVE);
      server.getPlayerList().broadcastAll(ClientboundPlayerInfoUpdatePacket.createPlayerInitializing(List.of(fake)));
      level.addNewPlayer(fake);
      GenderFluid.BOTS.add(fake.getUUID());
      bot = fake;
      askIn = 100;
      return fake;
   }

   public static void remove(MinecraftServer server) {
      if (bot == null) {
         return;
      }

      GenderFluid.turn(bot, null);
      ((ServerLevel)bot.level()).removePlayerImmediately(bot, Entity.RemovalReason.DISCARDED);
      server.getPlayerList().broadcastAll(new ClientboundPlayerInfoRemovePacket(List.of(bot.getUUID())));
      GenderFluid.BOTS.remove(bot.getUUID());
      bot = null;
   }

   public static FakePlayer bot() {
      return bot;
   }

   /// SERVER, every tick: now and then he asks the nearest girl player who is free for one of her scenes.
   static void tick(MinecraftServer server) {
      if (bot == null || bot.isRemoved() || quiet) {
         return;
      }

      if (--askIn > 0) {
         return;
      }

      askIn = ASK_EVERY;
      for (ServerPlayer player : server.getPlayerList().getPlayers()) {
         BaseGirlEntity girl = GenderFluid.girlOf(player);
         if (girl == null || GenderFluid.busy(girl) || player.level() != bot.level() || player.distanceToSqr(bot) > 24.0 * 24.0
            || GenderFluid.INVITES.containsKey(player.getUUID())) {
            continue;
         }

         List<String> menus = new ArrayList<>();
         for (SceneDefinition scene : girl.scenes().all()) {
            if (scene.menu != null && scene.form == null && !menus.contains(scene.menu)) {
               menus.add(scene.menu);
            }
         }

         if (!menus.isEmpty()) {
            bot.snapTo(bot.getX(), bot.getY(), bot.getZ(), (float)Math.toDegrees(Math.atan2(-(player.getX() - bot.getX()), player.getZ() - bot.getZ())), 0.0F);
            GenderFluid.botInvite(bot, girl, menus.get(bot.getRandom().nextInt(menus.size())));
            return;
         }
      }
   }
}
