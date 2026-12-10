package com.goonercraft.entity;

import javax.annotation.Nullable;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerEntity;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import net.neoforged.neoforge.entity.PartEntity;

/**
 * <b>Role.</b> A multi-part hitbox part for multi-part entities — used by
 * {@link GalathEntity} for its two energy-ball hitboxes. Collidable only
 * while {@link #isActive} is set, so the hitboxes exist exactly during the
 * summon charge window.
 */
/// 1.12 `MultiPartEntityPart` → NeoForge [PartEntity]. The parent implements [SexEntityPart.PortMultiPart] (old
/// `IEntityMultiPart`) and returns its parts from `getParts()` with `isMultipartEntity() == true`.
/// The 1.12 parent-less `(World)` constructor cannot exist (a PartEntity needs its parent).
public class SexEntityPart extends PartEntity<Entity> {
   public boolean isActive = false;
   /// Old `MultiPartEntityPart.parent`.
   public final PortMultiPart parent;
   /// Old `MultiPartEntityPart.partName`.
   public final String partName;
   private EntityDimensions portSize;

   public <P extends Entity & PortMultiPart> SexEntityPart(P parent, String name, float width, float height) {
      super(parent);
      this.parent = parent;
      this.partName = name;
      this.portSize = EntityDimensions.scalable(width, height);
      this.refreshDimensions();
   }

   /// Old `setSize(w, h)`.
   public void setSize(float width, float height) {
      this.portSize = EntityDimensions.scalable(width, height);
      this.refreshDimensions();
   }

   /// Old `canBeCollidedWith()` (ray-trace pickable).
   public boolean canBeCollidedWith() {
      return this.isActive;
   }

   @Override
   public boolean isPickable() {
      return this.canBeCollidedWith();
   }

   @Override
   protected void defineSynchedData(SynchedEntityData.Builder entityData) {
   }

   @Override
   protected void readAdditionalSaveData(ValueInput input) {
   }

   @Override
   protected void addAdditionalSaveData(ValueOutput output) {
   }

   @Override
   @Nullable
   public ItemStack getPickResult() {
      return this.getParent().getPickResult();
   }

   /// Old `attackEntityFrom` → `parent.attackEntityFromPart(this, source, amount)`.
   @Override
   public boolean hurtServer(ServerLevel level, DamageSource source, float damage) {
      return !this.isInvulnerableToBase(source) && this.parent.attackEntityFromPart(this, source, damage);
   }

   /// Old `isEntityEqual(entity)`.
   @Override
   public boolean is(Entity other) {
      return this == other || this.getParent() == other;
   }

   @Override
   public Packet<ClientGamePacketListener> getAddEntityPacket(ServerEntity serverEntity) {
      throw new UnsupportedOperationException();
   }

   @Override
   public EntityDimensions getDimensions(Pose pose) {
      return this.portSize == null ? super.getDimensions(pose) : this.portSize;
   }

   @Override
   public boolean shouldBeSaved() {
      return false;
   }

   /// Old 1.12 `IEntityMultiPart`.
   public interface PortMultiPart {
      Level getWorld();

      boolean attackEntityFromPart(SexEntityPart part, DamageSource source, float damage);
   }
}
