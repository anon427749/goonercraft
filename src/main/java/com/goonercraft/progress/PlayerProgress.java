package com.goonercraft.progress;

import com.goonercraft.compat.OldModId;
import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import com.goonercraft.Main;
import com.goonercraft.entity.BaseGirlEntity;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.UnaryOperator;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.attachment.AttachmentType;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.NeoForgeRegistries;

/// What one player has done in the mod - the save data behind the index, quests, reputation and unlocked services
/// (roadmap 1-3). Stored on the player (survives death), synced to that player's client for the UI.
///
/// - `discovered`: index entries the player has unlocked, e.g. `girl:snow_girl` (set on the first right-click).
/// - `reputation`: per girl entity id, e.g. `jenny -> 3`.
/// - `unlocked`: services/scenes unlocked for the player, e.g. `goonercraft:snow_girl/spoon`.
/// - `quests`: quest id -> state (`active`, `done`, or a step name).
///
/// Immutable: change it with [#update], which stores the new value and syncs it.
public record PlayerProgress(Set<String> discovered, Map<String, Integer> reputation, Set<String> unlocked, Map<String, String> quests) {
   public static final PlayerProgress EMPTY = new PlayerProgress(Set.of(), Map.of(), Set.of(), Map.of());

   // OldModId.STRING: ids saved before the rename (`sexmod:snow_girl/spoon`, `scene:sexmod:jenny/blowjob`) read as goonercraft
   static final Codec<Set<String>> STRING_SET = OldModId.STRING.listOf().xmap(list -> Set.copyOf(new LinkedHashSet<>(list)), List::copyOf);
   public static final MapCodec<PlayerProgress> CODEC = RecordCodecBuilder.mapCodec(instance -> instance.group(
      STRING_SET.optionalFieldOf("discovered", Set.of()).forGetter(PlayerProgress::discovered),
      Codec.unboundedMap(OldModId.STRING, Codec.INT).optionalFieldOf("reputation", Map.of()).forGetter(PlayerProgress::reputation),
      STRING_SET.optionalFieldOf("unlocked", Set.of()).forGetter(PlayerProgress::unlocked),
      Codec.unboundedMap(OldModId.STRING, Codec.STRING).optionalFieldOf("quests", Map.of()).forGetter(PlayerProgress::quests)
   ).apply(instance, PlayerProgress::new));

   static final DeferredRegister<AttachmentType<?>> ATTACHMENTS = com.goonercraft.compat.OldModId.track(DeferredRegister.create(NeoForgeRegistries.Keys.ATTACHMENT_TYPES, Main.MODID));
   public static final DeferredHolder<AttachmentType<?>, AttachmentType<PlayerProgress>> TYPE = ATTACHMENTS.register("progress",
      () -> AttachmentType.builder(() -> EMPTY)
         .serialize(CODEC, progress -> !progress.equals(EMPTY))
         .copyOnDeath()
         .sync((holder, player) -> holder == player, ByteBufCodecs.fromCodecWithRegistries(CODEC.codec()))
         .build());

   public static void register(IEventBus modBus) {
      ATTACHMENTS.register(modBus);
   }

   public static PlayerProgress of(Player player) {
      return player.getData(TYPE);
   }

   /// SERVER: changes the player's progress (stored and synced to their client).
   public static void update(ServerPlayer player, UnaryOperator<PlayerProgress> change) {
      PlayerProgress before = of(player);
      PlayerProgress after = change.apply(before);
      if (!after.equals(before)) {
         player.setData(TYPE, after);
         questSounds(player, before, after);
      }
   }

   /// A new quest chimes in, a finished one rings out (only the player hears it).
   private static void questSounds(ServerPlayer player, PlayerProgress before, PlayerProgress after) {
      boolean started = false;
      boolean done = false;
      for (java.util.Map.Entry<String, String> quest : after.quests.entrySet()) {
         String was = before.quests.get(quest.getKey());
         if (java.util.Objects.equals(was, quest.getValue())) {
            continue;
         }

         if ("done".equals(quest.getValue())) {
            done = true;
         } else if (was == null) {
            started = true;
         }
      }

      if (done) {
         notify(player, net.minecraft.sounds.SoundEvents.UI_TOAST_CHALLENGE_COMPLETE, 0.6F, 1.0F);
      } else if (started) {
         notify(player, net.minecraft.sounds.SoundEvents.UI_TOAST_IN, 1.0F, 1.0F);
         notify(player, net.minecraft.sounds.SoundEvents.AMETHYST_BLOCK_CHIME, 1.0F, 1.3F);
      }
   }

   private static void notify(ServerPlayer player, Object sound, float volume, float pitch) {
      net.minecraft.core.Holder<net.minecraft.sounds.SoundEvent> holder = sound instanceof net.minecraft.core.Holder<?> h
         ? (net.minecraft.core.Holder<net.minecraft.sounds.SoundEvent>)h : net.minecraft.core.Holder.direct((net.minecraft.sounds.SoundEvent)sound);
      player.connection.send(new net.minecraft.network.protocol.game.ClientboundSoundPacket(holder, net.minecraft.sounds.SoundSource.PLAYERS,
         player.getX(), player.getY(), player.getZ(), volume, pitch, player.getRandom().nextLong()));
   }

   public boolean hasDiscovered(String entry) {
      return this.discovered.contains(entry);
   }

   public PlayerProgress discover(String entry) {
      if (this.discovered.contains(entry)) {
         return this;
      }

      Set<String> discovered = new LinkedHashSet<>(this.discovered);
      discovered.add(entry);
      return new PlayerProgress(Set.copyOf(discovered), this.reputation, this.unlocked, this.quests);
   }

   public int reputationWith(String girl) {
      return this.reputation.getOrDefault(girl, 0);
   }

   public PlayerProgress addReputation(String girl, int amount) {
      Map<String, Integer> reputation = new HashMap<>(this.reputation);
      reputation.merge(girl, amount, Integer::sum);
      return new PlayerProgress(this.discovered, Map.copyOf(reputation), this.unlocked, this.quests);
   }

   public boolean isUnlocked(String id) {
      return this.unlocked.contains(id);
   }

   public PlayerProgress unlock(String id) {
      if (this.unlocked.contains(id)) {
         return this;
      }

      Set<String> unlocked = new LinkedHashSet<>(this.unlocked);
      unlocked.add(id);
      return new PlayerProgress(this.discovered, this.reputation, Set.copyOf(unlocked), this.quests);
   }

   /// Locks again every unlocked id `which` matches (`/skins clear`).
   public PlayerProgress lock(java.util.function.Predicate<String> which) {
      Set<String> unlocked = new LinkedHashSet<>(this.unlocked);
      unlocked.removeIf(which);
      return new PlayerProgress(this.discovered, this.reputation, Set.copyOf(unlocked), this.quests);
   }

   public String questState(String quest) {
      return this.quests.get(quest);
   }

   public PlayerProgress withQuest(String quest, String state) {
      Map<String, String> quests = new HashMap<>(this.quests);
      if (state == null) {
         quests.remove(quest);
      } else {
         quests.put(quest, state);
      }

      return new PlayerProgress(this.discovered, this.reputation, this.unlocked, Map.copyOf(quests));
   }

   /// The index entry of a girl: `girl:<entity id path>`.
   public static String girlEntry(BaseGirlEntity girl) {
      return "girl:" + BuiltInRegistries.ENTITY_TYPE.getKey(girl.getType()).getPath();
   }

   /// Game-bus listener (registered in `ForgeEventHandler`): the first right-click on a girl unlocks her index entry.
   public static final class Events {
      @SubscribeEvent
      public void onInteract(PlayerInteractEvent.EntityInteract event) {
         if (event.getEntity() instanceof ServerPlayer player && event.getTarget() instanceof BaseGirlEntity girl) {
            update(player, progress -> progress.discover(girlEntry(girl)));
            if (!com.goonercraft.entity.BondLock.blocks(girl, player)) {
               girl.attend(player);   // she comes over to him (talking is her menu's "Talk" now)
            }
         }
      }
   }
}
