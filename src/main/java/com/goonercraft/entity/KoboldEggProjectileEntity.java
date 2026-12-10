package com.goonercraft.entity;

import net.minecraft.advancements.triggers.CriteriaTriggers;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.throwableitemprojectile.ThrownEnderpearl;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.EndGatewayBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.TheEndGatewayBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.portal.TeleportTransition;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.EntityTeleportEvent;

/**
 * <b>Role.</b> The ender-pearl projectile thrown by kobold girls
 * ({@link Action#THROW_PEARL}). Like a vanilla pearl it teleports the thrower
 * to the impact point — but only if the impact is within 5 blocks of the
 * girl's home position (pearls near home), with end-gateway support.
 * <p>
 * <b>Pitfalls.</b> The thrower is expected to be a {@link BaseGirlEntity}
 * (cast directly). The inner class {@code a} clears the girl's active pearl
 * and resets her scene state on every ender-teleport event.
 */
/// Uses the vanilla ender pearl entity type (1.12 did not register it either).
public class KoboldEggProjectileEntity extends ThrownEnderpearl {
   public KoboldEggProjectileEntity(EntityType<? extends ThrownEnderpearl> type, Level world) {
      super(type, world);
   }

   public KoboldEggProjectileEntity(Level world) {
      this(EntityTypes.ENDER_PEARL, world);
   }

   public KoboldEggProjectileEntity(Level world, LivingEntity thrower) {
      super(world, thrower, new ItemStack(Items.ENDER_PEARL));
   }

   /// 1.12 `TileEntityEndGateway.teleportEntity(entity)`: through the gateway unless it is cooling down.
   private static boolean portGatewayTeleport(Level level, BlockPos pos, Entity entity) {
      if (!(level instanceof ServerLevel serverLevel) || !(level.getBlockEntity(pos) instanceof TheEndGatewayBlockEntity gateway)) {
         return false;
      }

      if (!gateway.isCoolingDown()) {
         BlockState state = level.getBlockState(pos);
         if (state.getBlock() instanceof EndGatewayBlock block) {
            TeleportTransition transition = block.getPortalDestination(serverLevel, entity, pos);
            if (transition != null) {
               entity.teleport(transition);
            }
         }

         TheEndGatewayBlockEntity.triggerCooldown(level, pos, state, gateway);
      }

      return true;
   }

   /**
    * SERVER/CLIENT: impact handling — end gateways teleport the thrower
    * directly; otherwise portal particles spawn and (SERVER, only within
    * 5 blocks of the girl's home) the thrower is teleported via the
    * ender-teleport event and dismounted.
    */
   /// Old `onImpact(rayTrace)` (replaces the vanilla pearl impact entirely, like 1.12).
   @Override
   protected void onHit(HitResult rayTrace) {
      Entity owner = this.getOwner();
      LivingEntity thrower = owner instanceof LivingEntity living ? living : null;
      if (thrower != null) {
         if (rayTrace.getType() == HitResult.Type.BLOCK) {
            BlockPos blockPos = ((BlockHitResult)rayTrace).getBlockPos();
            BlockEntity tileEntity = this.level().getBlockEntity(blockPos);
            if (tileEntity instanceof TheEndGatewayBlockEntity) {
               if (thrower instanceof ServerPlayer player) {
                  CriteriaTriggers.ENTER_BLOCK.trigger(player, this.level().getBlockState(blockPos));
               }

               portGatewayTeleport(this.level(), blockPos, thrower);
               this.discard();
               return;
            }
         }

         for (int i = 0; i < 32; i++) {
            this.level()
               .addParticle(
                  ParticleTypes.PORTAL,
                  this.getX(),
                  this.getY() + this.random.nextDouble() * 2.0,
                  this.getZ(),
                  this.random.nextGaussian(),
                  0.0,
                  this.random.nextGaussian()
               );
         }

         if (!this.level().isClientSide()) {
            BaseGirlEntity girl = (BaseGirlEntity)thrower;
            if (girl.homePos.distanceTo(this.position()) < 5.0) {
               // 1.12 EnderTeleportEvent(thrower, x, y, z, 5): NeoForge's living "ender" teleport event
               EntityTeleportEvent.EnderEntity teleportEvent = new EntityTeleportEvent.EnderEntity(thrower, this.getX(), this.getY(), this.getZ());
               if (!NeoForge.EVENT_BUS.post(teleportEvent).isCanceled()) {
                  if (thrower.isPassenger()) {
                     thrower.stopRiding();
                  }

                  thrower.teleportTo(this.getX(), this.getY(), this.getZ());
                  thrower.resetFallDistance();
               }
            }

            this.discard();
         }
      } else {
         if (rayTrace.getType() == HitResult.Type.BLOCK) {
            BlockPos blockPos = ((BlockHitResult)rayTrace).getBlockPos();
            BlockEntity tileEntity = this.level().getBlockEntity(blockPos);
            if (tileEntity instanceof TheEndGatewayBlockEntity) {
               portGatewayTeleport(this.level(), blockPos, this);
               return;
            }
         }

         for (int i = 0; i < 32; i++) {
            this.level()
               .addParticle(
                  ParticleTypes.PORTAL,
                  this.getX(),
                  this.getY() + this.random.nextDouble() * 2.0,
                  this.getZ(),
                  this.random.nextGaussian(),
                  0.0,
                  this.random.nextGaussian()
               );
         }

         if (!this.level().isClientSide()) {
            this.discard();
         }
      }
   }

   public static class TeleportEvents {
      /// Old `EnderTeleportEvent` handler (fired above for BaseGirlEntity throwers).
      @SubscribeEvent
      public void onEnderTeleport(EntityTeleportEvent.EnderEntity event) {
         if (event.getEntityLiving() instanceof BaseGirlEntity) {
            BaseGirlEntity girl = (BaseGirlEntity)event.getEntityLiving();
            girl.activeEnderPearl = null;
            girl.setCurrentAction(Action.NULL);
            girl.getDataManager().set(BaseGirlEntity.IS_ANCHORED, false);
            girl.goHome();
         }
      }
   }
}
