package com.goonercraft.save;

import com.goonercraft.Main;
import com.goonercraft.entity.BaseGirlEntity;
import com.goonercraft.entity.GalathEntity;
import com.goonercraft.entity.ManglelieEntity;
import com.goonercraft.networking.InformOfOwnershipPacket;
import com.goonercraft.networking.PacketHandler;
import com.goonercraft.util.BiDirectionalMap;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.UUIDUtil;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.saveddata.SavedDataType;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/// SERVER: who owns a Galath (her coin's master), when each owner last got her cum dosage, and which owners also have a
/// Manglelie. `data/goonercraft/goonercraft_galath_owner_ship.dat` (the 1.12 name).
///
/// File: `owners` (player, galath, last_cum) and `manglelie_owners`. Worlds saved before phase 8 have the 1.12 indexed
/// keys (`goonercraft:ownershipdata` with `master<i>` / `galath<i>` / `lastcumdosage<i>`, `goonercraft:mangownershipdata`
/// with `mang<i>`) and the girls' originals ([OriginalsData]) in the same file: both are still read.
///
/// The ownership is dropped (and the owner told, [InformOfOwnershipPacket]) when he is online and his Galath is gone
/// ([Events]).
public final class GalathOwnersData extends ModSavedData {
   public static final SavedDataType<GalathOwnersData> TYPE = ModSavedData.type("goonercraft_galath_owner_ship", GalathOwnersData::new);
   public static final float CUM_TIMEOUT = 60.0F;
   /// player -> his Galath.
   static final BiDirectionalMap<UUID, UUID> galathOwners = new BiDirectionalMap<>();
   /// player -> game time of his last cum dosage.
   static final HashMap<UUID, Long> lastCumTimes = new HashMap<>();
   /// Players whose Galath has a Manglelie.
   static final HashSet<UUID> mangOwnershipSet = new HashSet<>();
   /// Players whose bound Galath died: her horn is empty until he beats and binds a new one.
   static final HashSet<UUID> lost = new HashSet<>();

   record Owner(UUID player, UUID galath, long lastCum) {
      static final Codec<Owner> CODEC = RecordCodecBuilder.create(i -> i.group(
         UUIDUtil.CODEC.fieldOf("player").forGetter(Owner::player),
         UUIDUtil.CODEC.fieldOf("galath").forGetter(Owner::galath),
         Codec.LONG.optionalFieldOf("last_cum", 0L).forGetter(Owner::lastCum)
      ).apply(i, Owner::new));
   }

   public static void clearAll() {
      mangOwnershipSet.clear();
      galathOwners.clear();
      lastCumTimes.clear();
      lost.clear();
      hornPregnancy.clear();
   }

   /// His bound Galath died: her horn calls no one now.
   public static void markLost(UUID playerUuid) {
      if (playerUuid != null) {
         lost.add(playerUuid);
      }
   }

   public static boolean isLost(UUID playerUuid) {
      return lost.contains(playerUuid);
   }

   /// A new Galath is bound to him (her horn handed over): it works again.
   public static void clearLost(UUID playerUuid) {
      lost.remove(playerUuid);
   }

   public static void markAsManglelieOwned(UUID girlUuid) {
      UUID ownerId = getManglelieOwnerId(girlUuid);
      if (ownerId != null) {
         mangOwnershipSet.add(ownerId);
      }
   }

   /// He has a Manglelie for his Galath (her horn brings her out with her).
   public static void markManglelieOwnedBy(UUID ownerId) {
      mangOwnershipSet.add(ownerId);
   }

   /// His Galath's Manglelie died: her horn brings her back no more.
   public static void unmarkManglelieOwned(UUID girlUuid) {
      UUID ownerId = getManglelieOwnerId(girlUuid);
      if (ownerId != null) {
         mangOwnershipSet.remove(ownerId);
      }
   }

   public static boolean isManglelieOwned(UUID girlUuid) {
      return mangOwnershipSet.contains(girlUuid);
   }

   public static boolean isOwnerNearby(GalathEntity galath) {
      UUID ownerId = galathOwners.getByValue(galath.getGirlId());
      if (ownerId == null) {
         return false;
      } else {
         Level world = galath.level();
         Player owner = world.getPlayerByUUID(ownerId);
         if (owner == null) {
            return true;
         } else {
            return owner.level().dimension() != galath.level().dimension() ? false : !(owner.distanceTo(galath) > 60.0F);
         }
      }
   }

   public static boolean isOwnerOf(Player player, GalathEntity galath) {
      return galath.getGirlId().equals(galathOwners.getByKey(player.getUUID()));
   }

   /// Her pregnancy while she is in her horn (her owner -> her PREGNANCY value and loads inside): she leaves the world
   /// and comes back as a new entity, so it is kept here and given back when she is called ([#restorePregnancy]).
   static final java.util.HashMap<UUID, String[]> hornPregnancy = new java.util.HashMap<>();

   /// SERVER: a Galath of his just called from her horn: still pregnant if she was when she went in.
   public static void restorePregnancy(UUID ownerId, GalathEntity galath) {
      String[] kept = ownerId == null ? null : hornPregnancy.remove(ownerId);
      if (kept != null) {
         galath.getEntityData().set(com.goonercraft.entity.BaseGirlEntity.PREGNANCY, kept[0]);
         galath.loadsInside = Integer.parseInt(kept[1]);
      }
   }

   public static void updateMangleliePartner(GalathEntity galath) {
      UUID keeper = galathOwners.getByValue(galath.getGirlId());
      String pregnancy = galath.getEntityData().get(com.goonercraft.entity.BaseGirlEntity.PREGNANCY);
      if (keeper != null && (!pregnancy.isEmpty() || galath.loadsInside > 0)) {
         hornPregnancy.put(keeper, new String[]{pregnancy, String.valueOf(galath.loadsInside)});
      }

      ManglelieEntity partner = galath.getMangleliePartner(true);
      if (partner != null) {
         partner.discard();
      }

      UUID ownerId = galathOwners.getByValue(galath.getGirlId());
      if (ownerId == null) {
         galath.discard();
      } else {
         Level world = galath.level();
         Player owner = world.getPlayerByUUID(ownerId);
         galath.discard();
         galathOwners.removeByKey(ownerId);
         if (owner != null) {
            PacketHandler.networkWrapper.sendTo(new InformOfOwnershipPacket(false), (ServerPlayer)owner);
         }
      }
   }

   public static boolean hasOwner(UUID uuid) {
      return galathOwners.getByKey(uuid) != null;
   }

   public static UUID getManglelieOwnerId(UUID uuid) {
      return galathOwners.getByValue(uuid);
   }

   public static UUID getManglelieOwnerOf(GalathEntity galath) {
      return galath == null ? null : getManglelieOwnerId(galath.getGirlId());
   }

   public static UUID getOwnerId(UUID uuid) {
      return galathOwners.getByKey(uuid);
   }

   public static UUID getOwnerOf(Player player) {
      return player == null ? null : getOwnerId(player.getUUID());
   }

   public static void setOwnerShip(UUID playerUuid, UUID girlUuid) {
      galathOwners.put(playerUuid, girlUuid);
   }

   public static void grantOwnership(Player player, GalathEntity galath) {
      if (player != null) {
         if (galath != null) {
            setOwnerShip(player.getUUID(), galath.getGirlId());
         }
      }
   }

   public static void removeOwner(UUID uuid) {
      galathOwners.removeByKey(uuid);
   }

   public static void removeOwnerOf(Player player) {
      if (player != null) {
         removeOwner(player.getUUID());
      }
   }

   public static boolean shouldDespawn(UUID girlUuid, Level world) {
      Long lastCumTime = lastCumTimes.get(girlUuid);
      if (!isManglelieOwned(girlUuid)) {
         return false;
      } else {
         // jar-intent: only despawn within the CUM_TIMEOUT window; the original
         // compared against 0L, making the 60s constant dead and the check
         // always-true after any cum
         return lastCumTime == null ? true : world.getGameTime() - lastCumTime > CUM_TIMEOUT;
      }
   }

   public static void saveCumTime(UUID playerUuid, Long time) {
      if (playerUuid == null) {
         Main.LOGGER.warn("tried to save last cum dosage time on NULL player");
      } else {
         lastCumTimes.put(playerUuid, time);
      }
   }

   @Override
   public void read(CompoundTag tag) {
      OriginalsData.readOld(tag);   // before phase 8 the originals were saved in this file
      if (tag.contains("owners") || tag.contains("manglelie_owners")) {
         for (Owner owner : tag.read("owners", Owner.CODEC.listOf()).orElse(List.of())) {
            galathOwners.put(owner.player(), owner.galath());
            lastCumTimes.put(owner.player(), owner.lastCum());
         }

         mangOwnershipSet.addAll(tag.read("manglelie_owners", UUIDUtil.CODEC.listOf()).orElse(List.of()));
         lost.addAll(tag.read("lost", UUIDUtil.CODEC.listOf()).orElse(List.of()));
         CompoundTag pregnant = tag.getCompoundOrEmpty("horn_pregnancy");
         for (String key : pregnant.keySet()) {
            CompoundTag entry = pregnant.getCompoundOrEmpty(key);
            hornPregnancy.put(UUID.fromString(key), new String[]{entry.getStringOr("state", ""), String.valueOf(entry.getIntOr("loads", 0))});
         }
         return;
      }

      // 1.12 layout
      CompoundTag owners = tag.getCompoundOrEmpty("goonercraft:ownershipdata");
      int count = owners.getIntOr("amount", 0);
      for (int i = 0; i < count; i++) {
         UUID master = owners.read("master" + i, UUIDUtil.CODEC).orElse(null);
         UUID galath = owners.read("galath" + i, UUIDUtil.CODEC).orElse(null);
         if (master != null && galath != null) {
            galathOwners.put(master, galath);
            lastCumTimes.put(master, owners.getLongOr("lastcumdosage" + i, 0L));
         } else {
            Main.LOGGER.error("[save] Galath owner {} of {} is unreadable", i, count);
         }
      }

      CompoundTag mang = tag.getCompoundOrEmpty("goonercraft:mangownershipdata");
      for (int i = 0; mang.read("mang" + i, UUIDUtil.CODEC).isPresent(); i++) {
         mangOwnershipSet.add(mang.read("mang" + i, UUIDUtil.CODEC).get());
      }
   }

   @Override
   public void write(CompoundTag tag) {
      List<Owner> owners = new ArrayList<>();
      for (Map.Entry<UUID, UUID> entry : galathOwners.entrySet()) {
         Long lastCum = lastCumTimes.get(entry.getKey());
         owners.add(new Owner(entry.getKey(), entry.getValue(), lastCum == null ? 0L : lastCum));
      }

      tag.store("owners", Owner.CODEC.listOf(), owners);
      tag.store("manglelie_owners", UUIDUtil.CODEC.listOf(), List.copyOf(mangOwnershipSet));
      tag.store("lost", UUIDUtil.CODEC.listOf(), List.copyOf(lost));
      CompoundTag pregnant = new CompoundTag();
      for (Map.Entry<UUID, String[]> entry : hornPregnancy.entrySet()) {
         CompoundTag one = new CompoundTag();
         one.putString("state", entry.getValue()[0]);
         one.putInt("loads", Integer.parseInt(entry.getValue()[1]));
         pregnant.put(entry.getKey().toString(), one);
      }
      tag.put("horn_pregnancy", pregnant);
   }

   /// Game-bus listener (registered in `ForgeEventHandler`).
   public static class Events {
      /// An owner online whose Galath is gone loses her.
      @SubscribeEvent
      public void onServerTick(ServerTickEvent.Post event) {
         Level world = event.getServer().overworld();
         List<Player> playersToNotify = new ArrayList<>();
         for (Map.Entry<UUID, UUID> entry : galathOwners.entrySet()) {
            Player owner = world.getPlayerByUUID(entry.getKey());
            if (owner != null && BaseGirlEntity.getServerGirlEntity(entry.getValue()) == null) {
               playersToNotify.add(owner);
            }
         }

         for (Player player : playersToNotify) {
            galathOwners.removeByKey(player.getUUID());
            PacketHandler.networkWrapper.sendTo(new InformOfOwnershipPacket(false), (ServerPlayer)player);
         }
      }
   }
}
