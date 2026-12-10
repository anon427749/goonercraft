package com.goonercraft.entity;

import com.goonercraft.client.entity.PortEntityClient;
import com.goonercraft.compat.PortSide;
import com.goonercraft.compat.TargetPoint;
import com.goonercraft.networking.PacketHandler;
import com.goonercraft.networking.SendChatMessagePacket;
import com.goonercraft.util.SoundHandler;
import com.goonercraft.util.WorldUtils;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

/// What a girl says and the sounds she makes outside scene files: her chat lines (to the players around her, or from
/// her partner's client to the server) and sounds at her position or at the players near her. [BaseGirlEntity] keeps
/// the old method names as delegates (girls override some of them: the snow girl's chat, the kobold's sounds).
public final class GirlVoice {
   private GirlVoice() {
   }

   public static void sendMessageToTrackingPlayers(BaseGirlEntity girl, String message) {
      for (Player player : WorldUtils.getNearbyPlayers(girl)) {
         player.sendSystemMessage(Component.literal(message));
      }
   }

   public static void girlPlaySound(BaseGirlEntity girl, SoundEvent sound, boolean atPlayer) {
      Vec3 pos = girl.position();
      Holder<SoundEvent> holder = BuiltInRegistries.SOUND_EVENT.wrapAsHolder(sound);

      for (Player player : WorldUtils.getNearbyPlayers(girl)) {
         Vec3 soundPos;
         if (!atPlayer) {
            soundPos = pos;
         } else {
            Vec3 playerPos = player.position();
            Vec3 dir = pos.subtract(playerPos).normalize();
            soundPos = playerPos.add(dir);
         }

         if (player instanceof ServerPlayer serverPlayer) {
            serverPlayer.connection
               .send(new ClientboundSoundPacket(holder, SoundSource.AMBIENT, soundPos.x, soundPos.y, soundPos.z, 1.0F, 1.0F, girl.getRandom().nextLong()));
         }
      }
   }

   public static void girlPlaySound(BaseGirlEntity girl, SoundEvent sound) {
      girlPlaySound(girl, sound, false);
   }

   public static void playRandomSound(BaseGirlEntity girl, SoundEvent[] sounds) {
      girlPlaySound(girl, SoundHandler.randomSound(sounds));
   }

   public static void playRandomSound(BaseGirlEntity girl, SoundEvent[] sounds, boolean atPlayer) {
      girlPlaySound(girl, SoundHandler.randomSound(sounds), atPlayer);
   }

   /// Whether she may write in chat now: only in a scene (or getting ready for one: walking to the bed, waiting there).
   /// Walking around, following, at home she says nothing in chat (Jenny chattered while she walked); talking to her
   /// is her dialogue box.
   /// Wild girls never write in chat, not even in scenes: they don't talk, they make short remarks over their heads
   /// (`docs/LORE.md`). Goblins are wild too but do talk in chat (their catch, scene, queen and steal lines).
   static final java.util.Set<String> WILD = java.util.Set.of("slime", "bee", "snow_girl", "manglelie");

   public static boolean wild(BaseGirlEntity girl) {
      return WILD.contains(BuiltInRegistries.ENTITY_TYPE.getKey(girl.getType()).getPath());
   }

   public static boolean mayChat(BaseGirlEntity girl) {
      return !wild(girl) && girl.getCurrentAction() != Action.NULL || girl.getInteractionPlayerUUID() != null || girl.preparing()
         || girl.getEntityData().get(BaseGirlEntity.WALKING_TO_SCENE);
   }

   /// Her name in chat in her own colour (`<Amber>` in orange red, Jenny in gold...).
   public static String tag(BaseGirlEntity girl) {
      String type = net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE.getKey(girl.getType()).getPath();
      String colour = switch (type) {
         case "jenny" -> "6";
         case "ellie" -> "5";
         case "amber" -> "c";
         case "elliot" -> "9";
         case "bia" -> "f";
         case "luna" -> "b";
         case "allie", "manglelie" -> "d";
         case "snow_girl" -> "3";
         case "blaze_girl", "bee" -> "e";
         case "enderwoman" -> "8";
         case "villager_woman" -> "2";
         case "galath", "kobold" -> "4";
         case "amalyth" -> "1";
         case "goblin", "slime" -> "a";
         case "jenny_child" -> "6";
         case "ellie_child" -> "5";
         case "amber_child" -> "c";
         case "bia_child" -> "f";
         case "snow_girl_child" -> "3";
         case "blaze_girl_child" -> "e";
         case "enderwoman_child" -> "8";
         case "villager_woman_child" -> "2";
         case "slime_child" -> "a";
         default -> "d";
      };
      String name = girl.getEffectiveDisplayName();
      if (name == null || name.isBlank()) {   // a kobold not named by a tribe yet
         name = girl.getType().getDescription().getString();
      }

      return "<§" + colour + name + "§r>";
   }

   /** Broadcasts "&lt;name&gt; message" chat to nearby players (both sides). */
   public static void sendGirlChatMessage(BaseGirlEntity girl, String message) {
      if (!mayChat(girl)) {
         return;
      }

      int dimension = PortSide.dimensionId(girl.level());
      if (!girl.level().isClientSide()) {
         PacketHandler.networkWrapper
            .sendToAllAround(
               new SendChatMessagePacket(tag(girl) + " " + message, dimension, girl.getGirlId()),
               new TargetPoint(girl.level(), girl.getX(), girl.getY(), girl.getZ(), 40.0)
            );
      } else if (girl.isControlledByLocalPlayer()) {
         PacketHandler.networkWrapper.sendToServer(new SendChatMessagePacket(tag(girl) + " " + message, dimension, girl.getGirlId()));
      }
   }

   /** Sends the given message as the girl; if not local, additionally calls sendGirlChatMessage. */
   public static void broadcastChatAround(BaseGirlEntity girl, String message, boolean toAll) {
      if (!mayChat(girl)) {
         return;
      }

      if (!toAll) {
         girl.sendGirlChatMessage(message);
      }

      int dimension = PortSide.dimensionId(girl.level());
      if (!girl.level().isClientSide()) {
         PacketHandler.networkWrapper
            .sendToAllAround(
               new SendChatMessagePacket(message, dimension, girl.getGirlId()),
               new TargetPoint(girl.level(), girl.getX(), girl.getY(), girl.getZ(), 40.0)
            );
      } else {
         if (girl.isControlledByLocalPlayer()) {
            PacketHandler.networkWrapper.sendToServer(new SendChatMessagePacket(message, dimension, girl.getGirlId()));
         }
      }
   }

   /// CLIENT: her chat line `key` in one of its wordings, like a scene `say` ([GirlScenes#say]): the key or a
   /// `.v1`..`.v9` variant at random, a `.lover1`.. one once the local player's bond with her is 3 or more, with
   /// `{player}` filled in.
   public static String line(BaseGirlEntity girl, String key) {
      Player local = PortEntityClient.localPlayer();
      String text = com.goonercraft.client.entity.PortFamiliesDClient.variant(key,
         local != null && com.goonercraft.progress.Bond.level(local, girl) >= 3);
      return text.replace("{player}", com.goonercraft.client.entity.PortFamiliesDClient.localPlayerName());
   }

   /// SERVER (no lang there): one of her wordings at random.
   public static String pick(BaseGirlEntity girl, String... texts) {
      return texts[girl.getRandom().nextInt(texts.length)];
   }

   public static void sendChatMessage(BaseGirlEntity girl, String message) {
      if (girl.level().isClientSide() && mayChat(girl)) {
         PortEntityClient.chat(Component.literal(tag(girl) + " " + message));
      }
   }

   public static void sendChatMessageToPlayer(BaseGirlEntity girl, UUID uuid, String message) {
      Player player = girl.level().getPlayerByUUID(uuid);
      if (player == null) {
         System.out.println("Player with UUID " + uuid.toString() + " not found");
      } else {
         if (girl.level().isClientSide()) {
            PortEntityClient.chat(Component.literal("<" + player.getName().getString() + "> " + message));
         }
      }
   }

   /** Plays a sound at the girl's position (world sound event). */
   public static void playSoundAtPosition(BaseGirlEntity girl, SoundEvent sound, float volume, float pitch) {
      // 1.12 World.playSound(x, y, z, ..., distanceDelay): a local (client only) sound, a no-op on the server.
      BlockPos pos = girl.blockPosition();
      girl.level().playLocalSound(pos.getX(), pos.getY(), pos.getZ(), sound, SoundSource.NEUTRAL, volume, pitch, false);
   }

   public static void playRandomSoundOf(BaseGirlEntity girl, SoundEvent[] sounds, int... indices) {
      if (indices.length == 0) {
         girl.playSound(sounds[girl.getRNG().nextInt(sounds.length)]);
      } else {
         girl.playSoundAtPosition(sounds[indices[girl.getRNG().nextInt(indices.length)]], 1.0F, 1.0F);
      }
   }

   public static void playRandomSoundAtVolume(BaseGirlEntity girl, SoundEvent[] sounds, float volume) {
      girl.playSoundAtPosition(sounds[girl.getRNG().nextInt(sounds.length)], volume, 1.0F);
   }

   public static void playSoundAtVolume(BaseGirlEntity girl, SoundEvent sound, float volume) {
      girl.playSoundAtPosition(sound, volume, 1.0F);
   }
}
