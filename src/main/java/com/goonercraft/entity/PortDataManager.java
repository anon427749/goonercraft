package com.goonercraft.entity;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.world.entity.Entity;

/// 1.12 `EntityDataManager` call shapes on top of 26.3 [SynchedEntityData].
///
///   - `register(key, default)` only works while the entity defines its synced data (inside `entityInit()`, which
///     [BaseGirlEntity] calls from `defineSynchedData`); it forwards to `SynchedEntityData.Builder.define`.
///   - `get` / `set` / `setDirty` forward to the entity's built `SynchedEntityData`.
public final class PortDataManager {
   private final Entity entity;
   private SynchedEntityData.Builder builder;
   private final List<EntityDataAccessor<?>> registered = new ArrayList<>();

   PortDataManager(Entity entity) {
      this.entity = entity;
   }

   void portBegin(SynchedEntityData.Builder builder) {
      this.builder = builder;
   }

   void portEnd() {
      this.builder = null;
   }

   /// Old `EntityDataManager.register` (only valid during `entityInit()`).
   public <T> void register(EntityDataAccessor<T> key, T value) {
      if (this.builder == null) {
         throw new IllegalStateException("Synced data can only be registered from entityInit()");
      }

      this.builder.define(key, value);
      this.registered.add(key);
   }

   public <T> T get(EntityDataAccessor<T> key) {
      return this.entity.getEntityData().get(key);
   }

   public <T> void set(EntityDataAccessor<T> key, T value) {
      this.entity.getEntityData().set(key, value);
   }

   /// Old `EntityDataManager.setDirty(key)`: re-sends the current value.
   public <T> void setDirty(EntityDataAccessor<T> key) {
      SynchedEntityData data = this.entity.getEntityData();
      data.set(key, data.get(key), true);
   }

   /// Every value registered through [#register], for the full sync in `BaseGirlEntity.startSeenByPlayer`.
   ///
   /// 1.12 sent all synced values when an entity started being tracked; 26.3 only sends values that differ from their
   /// registered default. Several defaults are rolled per side (`UUID.randomUUID()`, `getRNG()` colours and genes), so
   /// without the full sync client and server kept different values forever (e.g. the girl UUID that every
   /// client→server packet uses to find the girl).
   public List<SynchedEntityData.DataValue<?>> portPackAll() {
      List<SynchedEntityData.DataValue<?>> values = new ArrayList<>(this.registered.size());
      for (EntityDataAccessor<?> key : this.registered) {
         values.add(this.portPack(key));
      }

      return values;
   }

   private <T> SynchedEntityData.DataValue<T> portPack(EntityDataAccessor<T> key) {
      return SynchedEntityData.DataValue.create(key, this.entity.getEntityData().get(key));
   }

   /// The real 26.3 synced data of the entity.
   public SynchedEntityData unwrap() {
      return this.entity.getEntityData();
   }
}
