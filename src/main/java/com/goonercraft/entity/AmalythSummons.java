package com.goonercraft.entity;

import com.goonercraft.save.ModSavedData;
import com.goonercraft.save.WorldSaves;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.particles.PowerParticleOption;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.saveddata.SavedDataType;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.level.storage.TagValueOutput;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;

/// SERVER: Amalyth and her crystal ([com.goonercraft.item.AmalythCrystalItem]), Galath's coin done the way
/// her ride is done: one record per master (saved data `amalyth_crystal`, server wide, keyed by his UUID) that knows
/// which Amalyth is his, whether she is out in the world or inside the crystal, her whole entity NBT (so bond, name,
/// health, outfit and everything else come back with her: the bond is keyed by her entity UUID, which the NBT keeps)
/// and whether he got the crystal yet (it is handed over once per player, ever).
///
/// **Out or in.** She is out while her entity is loaded somewhere on the server. When her chunk unloads (he walked
/// away, logged off, the server stopped) she counts as back in the crystal: her NBT is refreshed as she unloads, and a
/// summon brings her back from it. Nothing can duplicate her: every summon raises the record's summon number, the
/// entity carries the number it was summoned with, and a copy that loads with an old number (the one left behind in
/// that unloaded chunk) or while the record says she is inside the crystal is refused as it joins the level. If she
/// dies (only the void can kill her, she falls instead of dying) she returns to the crystal healed.
public final class AmalythSummons {
   /// Blocks in front of him she appears.
   static final double SUMMON_DISTANCE = 2.5;
   /// Her summon animation (`animation.amalyth.summon`, 2.725 s: she grows out of the circle in its first 0.75 s and
   /// ends standing, as Galath's: tools/amalyth_summon_end.py).
   static final int SUMMON_TICKS = 55;
   /// Her de-summon (`animation.amalyth.desummon`): she shrinks into the crystal in its first second, played a little
   /// slower than that so the shrink reads, then she is removed (the rest of the 7 s animation is her gone).
   static final int DISMISS_TICKS = 30;

   private AmalythSummons() {
   }

   // ---- the API ---------------------------------------------------------------------------------------------------

   /// Where she appears: in front of him, at his feet's height.
   public static Vec3 summonSpot(ServerPlayer player) {
      Vec3 look = player.getLookAngle().multiply(1.0, 0.0, 1.0);
      look = look.lengthSqr() < 1.0E-4 ? new Vec3(0.0, 0.0, 1.0) : look.normalize();
      return player.position().add(look.scale(SUMMON_DISTANCE));
   }

   /// Whether the crystal can call her now: she is his and inside it; in creative, also when he has bound none (a new
   /// one answers, his from then on).
   public static boolean canSummon(ServerPlayer player) {
      return hasBound(player) ? !isOut(player) : player.isCreative();
   }

   /// SERVER: a new Amalyth, his at once (the crystal used in creative without having bound one): her record, as if she
   /// waited inside.
   private static Record newBound(ServerPlayer player) {
      ServerLevel level = (ServerLevel)player.level();
      AmalythEntity amalyth = new AmalythEntity(level);
      amalyth.getEntityData().set(BaseGirlEntity.MASTER, player.getUUID().toString());
      amalyth.setHealth(amalyth.getMaxHealth());
      SlaveName.give(amalyth, player);
      Record record = data(player).records.computeIfAbsent(player.getUUID(), uuid -> new Record());
      record.girl = amalyth.getUUID();
      record.saved = snapshot(amalyth);
      record.saved.putIntArray("UUID", net.minecraft.core.UUIDUtil.uuidToIntArray(record.girl));
      record.crystalGiven = true;   // he has one in his hand
      int toFriend = com.goonercraft.progress.Bond.THRESHOLDS[2] - com.goonercraft.progress.Bond.points(player, amalyth);
      if (toFriend > 0) {   // bound boss girls start at bond level 2
         com.goonercraft.progress.Bond.add(player, amalyth, toFriend);
      }

      return record;
   }

   /// If he has a bound Amalyth inside her crystal, she rises in front of him (her circle, she grows out of it) as she was
   /// when she went in. False if she is out (loaded anywhere) or he has none.
   public static boolean summon(ServerPlayer player) {
      if (!canSummon(player)) {
         return false;
      }

      Record record = data(player).records.get(player.getUUID());
      if (record == null || record.girl == null) {
         record = newBound(player);
      }

      if (record.saved == null) {
         return false;
      }

      AmalythEntity loaded = loaded(player.level().getServer(), record.girl);
      if (loaded != null) {
         if (!loaded.dismissing()) {
            return false;
         }

         loaded.discard();   // still fading into the crystal: she comes straight back out
      }

      ServerLevel level = (ServerLevel)player.level();
      AmalythEntity amalyth = new AmalythEntity(level);
      amalyth.load(TagValueInput.create(ProblemReporter.DISCARDING, level.registryAccess(), record.saved));
      Vec3 at = amalyth.spotNear(level, summonSpot(player), player.position());
      float yaw = player.getYRot() + 180.0F;   // facing him
      amalyth.snapTo(at.x, at.y, at.z, yaw, 0.0F);
      amalyth.setYHeadRot(yaw);
      amalyth.setYBodyRot(yaw);
      amalyth.setDeltaMovement(Vec3.ZERO);
      amalyth.fallDistance = 0.0;
      if (amalyth.getHealth() <= 0.0F) {
         amalyth.setHealth(amalyth.getMaxHealth());
      }

      amalyth.getEntityData().set(BaseGirlEntity.MASTER, player.getUUID().toString());
      record.out = true;
      amalyth.summonId = ++record.summon;
      if (!level.addFreshEntity(amalyth)) {
         record.out = false;
         return false;
      }

      amalyth.summoned();
      level.sendParticles(PowerParticleOption.create(ParticleTypes.DRAGON_BREATH, 1.0F), at.x, at.y + 1.0, at.z, 100, 0.1, 0.1, 0.1, 0.12);   // the stream bursts: she is there
      level.playSound(null, at.x, at.y, at.z, SoundEvents.ENDERMAN_TELEPORT, SoundSource.NEUTRAL, 0.8F, 0.7F);
      level.playSound(null, at.x, at.y, at.z, SoundEvents.ENDER_DRAGON_FLAP, SoundSource.NEUTRAL, 1.2F, 0.9F);
      return true;
   }

   /// Her master sends her back into the crystal: her de-summon (she shrinks into it), then her NBT is saved and she is
   /// removed. Refused (false) for anyone else, and while she is busy with something she can't just drop (a scene, the
   /// crystal hand-over, already going back).
   public static boolean dismiss(ServerPlayer player, AmalythEntity amalyth) {
      if (!player.getUUID().equals(amalyth.getMasterUUID()) || amalyth.isRemoved() || amalyth.dismissing() || amalyth.busyForDismiss()) {
         return false;
      }

      Record record = record(player.getUUID(), amalyth);
      record.saved = snapshot(amalyth);
      record.out = false;
      record.summon++;   // the leaving copy is stale from now on: if the chunk saves her mid fade, she won't come back from it
      amalyth.startDismiss();
      ServerLevel level = (ServerLevel)amalyth.level();
      level.playSound(null, player.getX(), player.getY(), player.getZ(), com.goonercraft.util.SoundHandler.MISC_WEOWEO[0], SoundSource.PLAYERS, 1.0F, 1.0F);   // Galath's
      return true;
   }

   /// Whether his bound Amalyth is out in the world right now (her entity loaded somewhere on the server).
   public static boolean isOut(ServerPlayer player) {
      Record record = data(player).records.get(player.getUUID());
      if (record == null || record.girl == null || !record.out) {
         return false;
      }

      AmalythEntity loaded = loaded(player.level().getServer(), record.girl);
      return loaded != null && !loaded.dismissing();
   }

   /// Whether he has a bound Amalyth at all (out or inside the crystal).
   public static boolean hasBound(ServerPlayer player) {
      Record record = data(player).records.get(player.getUUID());
      return record != null && record.girl != null;
   }

   /// Dev only (porttest.AmalythRideCheck): forgets his record, so a check can bind afresh.
   public static void forget(ServerLevel level, UUID master) {
      data(level).records.remove(master);
   }

   /// Dev only: the records written out and read back (the save file's round trip) give the same NBT.
   public static boolean roundTrips(ServerLevel level) {
      CompoundTag written = new CompoundTag();
      data(level).write(written);
      Data copy = new Data();
      copy.read(written.copy());
      CompoundTag again = new CompoundTag();
      copy.write(again);
      return !written.isEmpty() && written.equals(again);
   }

   // ---- what AmalythEntity tells us ---------------------------------------------------------------------------------

   /// She was just bound to `master` (she is out, right there): her record, and whether he still has a crystal coming.
   static boolean bound(AmalythEntity amalyth, UUID master) {
      Record record = record(master, amalyth);
      record.girl = amalyth.getUUID();
      record.out = true;
      amalyth.summonId = ++record.summon;
      record.saved = snapshot(amalyth);
      return !record.crystalGiven;
   }

   /// The crystal is in his hands (or at his feet): never again for him.
   static void crystalGiven(ServerLevel level, UUID master) {
      Record record = data(level).records.get(master);
      if (record != null) {
         record.crystalGiven = true;
      }
   }

   static boolean crystalOwed(ServerLevel level, UUID master) {
      Record record = data(level).records.get(master);
      return record != null && !record.crystalGiven;
   }

   /// Now and then while she is out: her saved NBT kept fresh (a crash or a stopped server loses at most a little).
   static void refresh(AmalythEntity amalyth) {
      UUID master = amalyth.getMasterUUID();
      if (master != null && amalyth.level() instanceof ServerLevel level) {
         Record record = data(level).records.get(master);
         if (record != null && amalyth.getUUID().equals(record.girl) && record.out && record.summon == amalyth.summonId) {
            record.saved = snapshot(amalyth);
         }
      }
   }

   /// She leaves her level: unloaded (back in the crystal, her NBT refreshed), killed or discarded by something that
   /// isn't us (back in the crystal, healed on her next summon). A dimension change keeps her out (the copy in the new
   /// dimension carries her summon number).
   static void removed(AmalythEntity amalyth, Entity.RemovalReason reason) {
      UUID master = amalyth.getMasterUUID();
      if (master == null || reason == Entity.RemovalReason.CHANGED_DIMENSION || amalyth.dismissing() || !(amalyth.level() instanceof ServerLevel level)) {
         return;
      }

      Record record = data(level).records.get(master);
      if (record == null || !amalyth.getUUID().equals(record.girl) || record.summon != amalyth.summonId || !record.out) {
         return;   // a stale copy, or another Amalyth of his
      }

      record.saved = snapshot(amalyth);
      if (reason.shouldDestroy()) {
         record.out = false;   // died (the void) or was removed: she is back in the crystal
         record.summon++;
         record.saved.putFloat("Health", amalyth.getMaxHealth());
      }
   }

   /// SERVER, as she joins a level: false for a copy that must not exist (stale summon number, or she is inside the
   /// crystal). An Amalyth bound before the crystal existed gets her record here (and her crystal, once he is near).
   static boolean mayJoin(AmalythEntity amalyth, ServerLevel level) {
      UUID master = amalyth.getMasterUUID();
      if (master == null) {
         return true;
      }

      Data data = data(level);
      Record record = data.records.get(master);
      if (record == null) {
         record = new Record();
         record.girl = amalyth.getUUID();
         record.out = true;
         record.summon = amalyth.summonId;
         data.records.put(master, record);
         return true;
      }

      if (!amalyth.getUUID().equals(record.girl)) {
         return true;   // not the one his crystal holds: leave her be
      }

      return record.out && record.summon == amalyth.summonId;
   }

   // ---- helpers ------------------------------------------------------------------------------------------------------

   static Record record(UUID master, AmalythEntity amalyth) {
      Data data = data((ServerLevel)amalyth.level());
      Record record = data.records.computeIfAbsent(master, uuid -> new Record());
      if (record.girl == null || !record.girl.equals(amalyth.getUUID())) {
         record.girl = amalyth.getUUID();   // a new queen for him: the crystal holds her now (his crystal stays given)
      }

      return record;
   }

   static AmalythEntity loaded(MinecraftServer server, UUID girl) {
      for (ServerLevel level : server.getAllLevels()) {
         if (level.getEntity(girl) instanceof AmalythEntity amalyth && !amalyth.isRemoved()) {
            return amalyth;
         }
      }

      return null;
   }

   /// Her whole entity NBT (no passengers: the rider is never stored with her).
   static CompoundTag snapshot(AmalythEntity amalyth) {
      TagValueOutput out = TagValueOutput.createWithContext(ProblemReporter.DISCARDING, amalyth.registryAccess());
      amalyth.saveWithoutId(out);
      CompoundTag tag = out.buildResult();
      tag.remove("Passengers");
      return tag;
   }

   static Data data(ServerPlayer player) {
      return data((ServerLevel)player.level());
   }

   static Data data(ServerLevel level) {
      return WorldSaves.get(level.getServer(), Data.TYPE);   // also data/sexmod/amalyth_crystal.dat of old worlds
   }

   static final class Record {
      UUID girl;
      boolean out;
      int summon;
      boolean crystalGiven;
      CompoundTag saved;
   }

   /// The records, in `data/goonercraft/amalyth_crystal.dat`.
   public static final class Data extends ModSavedData {
      static final SavedDataType<Data> TYPE = ModSavedData.type("amalyth_crystal", Data::new);
      final Map<UUID, Record> records = new HashMap<>();

      @Override
      public void read(CompoundTag nbt) {
         this.records.clear();
         for (String key : nbt.keySet()) {
            CompoundTag tag = nbt.getCompoundOrEmpty(key);
            try {
               Record record = new Record();
               String girl = tag.getStringOr("girl", "");
               record.girl = girl.isEmpty() ? null : UUID.fromString(girl);
               record.out = tag.getBooleanOr("out", false);
               record.summon = tag.getIntOr("summon", 0);
               record.crystalGiven = tag.getBooleanOr("crystalGiven", false);
               record.saved = tag.contains("saved") ? tag.getCompoundOrEmpty("saved") : null;
               this.records.put(UUID.fromString(key), record);
            } catch (IllegalArgumentException ignored) {
            }
         }
      }

      @Override
      public void write(CompoundTag nbt) {
         for (Map.Entry<UUID, Record> entry : this.records.entrySet()) {
            Record record = entry.getValue();
            CompoundTag tag = new CompoundTag();
            tag.putString("girl", record.girl == null ? "" : record.girl.toString());
            tag.putBoolean("out", record.out);
            tag.putInt("summon", record.summon);
            tag.putBoolean("crystalGiven", record.crystalGiven);
            if (record.saved != null) {
               tag.put("saved", record.saved);
            }

            nbt.put(entry.getKey().toString(), tag);
         }
      }
   }

   /// Game-bus listener (registered in `ForgeEventHandler`): stale copies of her are refused as they join; her rider and
   /// her master never get hurt by her own breath clouds, and riding her he takes no fall or wall damage.
   public static class Events {
      @SubscribeEvent
      public void onJoin(EntityJoinLevelEvent event) {
         if (event.getEntity() instanceof AmalythEntity amalyth && event.getLevel() instanceof ServerLevel level && !mayJoin(amalyth, level)) {
            event.setCanceled(true);
         }
      }

      @SubscribeEvent
      public void onDamage(LivingIncomingDamageEvent event) {
         LivingEntity victim = event.getEntity();
         DamageSource source = event.getSource();
         if (victim.getVehicle() instanceof AmalythEntity mount && (source.is(DamageTypes.FALL) || source.is(DamageTypes.IN_WALL)
            || source.is(DamageTypes.FLY_INTO_WALL) || source.getEntity() == mount)) {
            event.setCanceled(true);
            return;
         }

         if (source.getEntity() instanceof AmalythEntity amalyth && victim.getUUID().equals(amalyth.getMasterUUID())) {
            event.setCanceled(true);   // her breath cloud he flew back through
         }
      }
   }
}
