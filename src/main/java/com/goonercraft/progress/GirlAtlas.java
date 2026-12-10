package com.goonercraft.progress;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import com.goonercraft.Main;
import com.goonercraft.entity.BaseGirlEntity;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.attachment.AttachmentType;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.NeoForgeRegistries;

/// Every girl a player has met and where she was last seen (the "Girls" tab: a list and a map). Stored on the player,
/// synced to his own client. A girl is added when he right-clicks her; while she is loaded her spot is refreshed every
/// few seconds; when she dies she is taken off.
public record GirlAtlas(Map<String, GirlAtlas.Entry> girls) {
   public static final GirlAtlas EMPTY = new GirlAtlas(Map.of());

   /// One girl: her name, her kind (entity id path), where and in which dimension she was last seen, and when (game time).
   public record Entry(String name, String type, double x, double y, double z, String dimension, long seen) {
      public static final Codec<Entry> CODEC = RecordCodecBuilder.create(instance -> instance.group(
         Codec.STRING.fieldOf("name").forGetter(Entry::name),
         Codec.STRING.fieldOf("type").forGetter(Entry::type),
         Codec.DOUBLE.fieldOf("x").forGetter(Entry::x),
         Codec.DOUBLE.fieldOf("y").forGetter(Entry::y),
         Codec.DOUBLE.fieldOf("z").forGetter(Entry::z),
         Codec.STRING.fieldOf("dimension").forGetter(Entry::dimension),
         Codec.LONG.fieldOf("seen").forGetter(Entry::seen)
      ).apply(instance, Entry::new));
   }

   public static final Codec<GirlAtlas> CODEC = Codec.unboundedMap(Codec.STRING, Entry.CODEC).xmap(GirlAtlas::new, GirlAtlas::girls);

   static final DeferredRegister<AttachmentType<?>> ATTACHMENTS = com.goonercraft.compat.OldModId.track(DeferredRegister.create(NeoForgeRegistries.Keys.ATTACHMENT_TYPES, Main.MODID));
   public static final DeferredHolder<AttachmentType<?>, AttachmentType<GirlAtlas>> TYPE = ATTACHMENTS.register("girl_atlas",
      () -> AttachmentType.builder(() -> EMPTY)
         .serialize(CODEC.fieldOf("girls"), atlas -> !atlas.girls.isEmpty())
         .copyOnDeath()
         .sync((holder, player) -> holder == player, ByteBufCodecs.fromCodecWithRegistries(CODEC))
         .build());
   /// Ticks between two refreshes of the loaded girls' spots.
   static final int REFRESH = 60;

   public static void register(IEventBus modBus) {
      ATTACHMENTS.register(modBus);
   }

   public static GirlAtlas of(net.minecraft.world.entity.player.Player player) {
      return player.getData(TYPE);
   }

   static Entry entryOf(BaseGirlEntity girl) {
      return new Entry(girl.getDisplayName().getString(), BuiltInRegistries.ENTITY_TYPE.getKey(girl.getType()).getPath(), girl.getX(), girl.getY(),
         girl.getZ(), girl.level().dimension().identifier().toString(), girl.level().getGameTime());
   }

   /// SERVER: notes (or moves) her in his atlas.
   public static void saw(ServerPlayer player, BaseGirlEntity girl) {
      GirlAtlas atlas = of(player);
      Entry now = entryOf(girl);
      Entry was = atlas.girls.get(girl.getUUID().toString());
      if (was != null && was.name.equals(now.name) && was.dimension.equals(now.dimension)
         && Math.abs(was.x - now.x) + Math.abs(was.y - now.y) + Math.abs(was.z - now.z) < 2.0) {
         return;
      }

      Map<String, Entry> girls = new LinkedHashMap<>(atlas.girls);
      girls.put(girl.getUUID().toString(), now);
      player.setData(TYPE, new GirlAtlas(Map.copyOf(girls)));
   }

   static void forget(ServerPlayer player, UUID girl) {
      GirlAtlas atlas = of(player);
      if (atlas.girls.containsKey(girl.toString())) {
         Map<String, Entry> girls = new LinkedHashMap<>(atlas.girls);
         girls.remove(girl.toString());
         player.setData(TYPE, new GirlAtlas(Map.copyOf(girls)));
      }
   }

   public static final class Events {
      @SubscribeEvent
      public void onInteract(PlayerInteractEvent.EntityInteract event) {
         if (event.getEntity() instanceof ServerPlayer player && event.getTarget() instanceof BaseGirlEntity girl) {
            saw(player, girl);
         }
      }

      @SubscribeEvent
      public void onTick(PlayerTickEvent.Post event) {
         if (!(event.getEntity() instanceof ServerPlayer player) || player.tickCount % REFRESH != 0 || !(player.level() instanceof ServerLevel level)) {
            return;
         }

         for (String id : of(player).girls.keySet()) {
            Entity entity;
            try {
               entity = level.getEntity(UUID.fromString(id));
            } catch (IllegalArgumentException e) {
               continue;
            }

            if (entity instanceof BaseGirlEntity girl && girl.isAlive()) {
               saw(player, girl);
            }
         }
      }

      @SubscribeEvent
      public void onDeath(LivingDeathEvent event) {
         if (event.getEntity() instanceof BaseGirlEntity girl && girl.level() instanceof ServerLevel level) {
            for (ServerPlayer player : level.getServer().getPlayerList().getPlayers()) {
               forget(player, girl.getUUID());
            }
         }
      }
   }
}
