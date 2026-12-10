package com.goonercraft.entity;

import com.goonercraft.client.entity.PortFamilyFClient;
import com.goonercraft.networking.PacketHandler;
import com.goonercraft.networking.SpawnEnergyBallParticlesPacket2;
import com.goonercraft.util.Reference;
import com.goonercraft.util.RotationHelper;
import com.goonercraft.util.SoundHandler;
import com.goonercraft.util.TrigMath;
import java.util.List;
import java.util.Random;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.particles.PowerParticleOption;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.monster.skeleton.WitherSkeleton;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * <b>Role.</b> The dragon charge projectile fired by Galath's energy-ball
 * attack ({@link GalathFlightData#SUMMON_SKELETON}). A no-clip projectile that
 * flies in a fixed direction; on CLIENT it spawns dragon-breath particles
 * along its path. When it hits a block it converts into a wither skeleton
 * guard (once) or, if charging, explodes on contact with a
 * {@link GalathEntity} and flings her into the knockout state
 * ({@link GalathEntity#setFlightVelocity(Vec3d)}).
 * <p>
 * <b>Pitfalls.</b> {@code attackEntityFrom} by a player turns the charge back
 * onto the attacker ({@code isCharging} + direction = attacker's look);
 * arrows destroy it. Fall/water NBT is intentionally empty
 * ({@code readEntityFromNBT} despawns it).
 */
public class EnergyBallEntity extends Mob {
   /// Old `setSize(0.5F, 0.5F)`.
   private static final EntityDimensions PORT_SIZE = EntityDimensions.scalable(0.5F, 0.5F);
   public double renderScale = 1.0;
   Vec3 direction = Vec3.ZERO;
   boolean isCharging = false;
   boolean shouldSpawnSkeleton = true;
   GalathEntity ownerGalath;
   /// The same attack cast by Amalyth (her boss fight reuses Galath's dragon charges): guards are hers, a charge hit back
   /// at her hurts and staggers her ([AmalythEntity#hitByCharge]).
   AmalythEntity ownerAmalyth;

   public EnergyBallEntity(EntityType<? extends EnergyBallEntity> type, Level world) {
      super(type, world);
      this.refreshDimensions();
   }

   public EnergyBallEntity(Level world) {
      this(GoonerCraftEntities.EnergyBallEntity.get(), world);
   }

   public EnergyBallEntity(Level world, GalathEntity galath) {
      this(world);
      this.ownerGalath = galath;
   }

   public EnergyBallEntity(Level world, GalathEntity galath, Vec3 direction) {
      this(world);
      this.direction = direction;
      this.ownerGalath = galath;
   }

   public EnergyBallEntity(Level world, AmalythEntity amalyth, Vec3 direction) {
      this(world);
      this.direction = direction;
      this.ownerAmalyth = amalyth;
   }

   public static AttributeSupplier.Builder createAttributes() {
      return Mob.createMobAttributes();
   }

   @Override
   protected EntityDimensions getDefaultDimensions(Pose pose) {
      return PORT_SIZE;
   }

   /// Old `canTriggerWalking()`.
   @Override
   protected Entity.MovementEmission getMovementEmission() {
      return Entity.MovementEmission.NONE;
   }

   /// Old empty `collideWithEntity(entity)`.
   @Override
   protected void doPush(Entity entity) {
   }

   /**
    * BOTH sides: no-clip flight along {@code direction} with breath
    * particles; the SERVER charges explode against Galaths
    * ({@link #tickChargeState()}) and block hits trigger
    * {@link #tickDragonLife()} (explode or spawn the skeleton guard).
    */
   @Override
   public void tick() {
      if (!this.isRemoved()) {
         this.noPhysics = true;
         this.setNoGravity(true);
         this.setDeltaMovement(this.direction.x, this.direction.y, this.direction.z);
         super.tick();
         if (this.level().isClientSide() && !com.goonercraft.client.renderer.GalathVfx.drawsBall(this)) {
            this.spawnChargedBreath();   // the old purple trail: not where her new look draws the ball (client only)
         }

         this.tickChargeState();
         if (!this.level().isEmptyBlock(this.blockPosition())) {
            this.tickDragonLife();
            this.discard();
         }
      }
   }

   /**
    * SERVER: the charging hit — when a charged dragon overlaps a Galath it
    * explodes, flings her away ({@link GalathEntity#setFlightVelocity(Vec3d)})
    * and despawns.
    */
   void tickChargeState() {
      if (!this.level().isClientSide()) {
         if (this.isCharging) {
            Vec3 pos = this.position();
            Vec3 min = pos.subtract(0.75, 0.75, 0.75);
            Vec3 max = pos.add(0.75, 0.75, 0.75);
            AABB aabb = new AABB(
               min.x, min.y, min.z, max.x, max.y, max.z
            );
            List<GalathEntity> entities = this.level().getEntitiesOfClass(GalathEntity.class, aabb);
            if (!entities.isEmpty()) {
               // a burst on her, never on the arena's blocks
               this.level().explode(this, this.getX(), this.getY(), this.getZ(), 1.0F, Level.ExplosionInteraction.NONE);

               for (GalathEntity galath : entities) {
                  galath.setFlightVelocity(this.position());
               }

               this.discard();
               return;
            }

            for (AmalythEntity amalyth : this.level().getEntitiesOfClass(AmalythEntity.class, aabb)) {
               this.level().explode(this, this.getX(), this.getY(), this.getZ(), 1.0F, Level.ExplosionInteraction.NONE);
               amalyth.hitByCharge(this);
               this.discard();
               return;
            }
         }
      }
   }

   void spawnChargedBreath() {
      this.spawnBreathParticles(
         RotationHelper.lerpDouble(this.xOld, this.getX(), 0.5),
         RotationHelper.lerpDouble(this.yOld, this.getY(), 0.5),
         RotationHelper.lerpDouble(this.zOld, this.getZ(), 0.5)
      );
      this.spawnBreathParticles(this.getX(), this.getY(), this.getZ());
   }

   void spawnBreathParticles(double x, double y, double z) {
      RandomSource random = this.getRandom();
      this.level()
         .addParticle(
            PowerParticleOption.create(ParticleTypes.DRAGON_BREATH, 1.0F),
            x + random.nextDouble() * 0.3F,
            y + 0.25 + random.nextDouble() * 0.3F,
            z + random.nextDouble() * 0.3F,
            0.0,
            0.0,
            0.0
         );
   }

   /**
    * SERVER: the block-impact outcome — near the Galath's target she spawns
    * a wither-skeleton guard (sword-wielding, tracked in
    * {@code GalathEntity#summonedSkeletons}), otherwise she explodes.
    */
   void tickDragonLife() {
      if (!this.level().isClientSide()) {
         if (!this.isRemoved()) {
            if (this.shouldSpawnSkeleton) {
               Vec3 pos = new Vec3(this.getX(), this.blockPosition().getY() + 1, this.getZ());
               if (!this.isInRangeOfTarget(pos)) {
                  // too far from him to raise a guard: it fizzles out (it used to explode, a hit nobody was warned of)
                  PacketHandler.networkWrapper.sendToAllTracking(new SpawnEnergyBallParticlesPacket2(pos, true), this);
                  this.shouldSpawnSkeleton = false;
               } else {
                  WitherSkeleton skeleton = new WitherSkeleton(EntityTypes.WITHER_SKELETON, this.level());
                  skeleton.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.STONE_SWORD));
                  skeleton.addTag(CompanionAssist.GUARD_TAG);   // hers: never turns on her (CompanionAssist#onTarget)
                  skeleton.teleportTo(pos.x, pos.y, pos.z);
                  if (this.ownerGalath != null) {   // it climbs out of the ground (GalathEntity.tickRising)
                     skeleton.teleportTo(pos.x, pos.y - 2.3, pos.z);
                     skeleton.setNoAi(true);
                     skeleton.noPhysics = true;
                     skeleton.setNoGravity(true);
                     this.ownerGalath.rising.put(skeleton, pos.y);
                  }

                  this.level().addFreshEntity(skeleton);
                  PacketHandler.networkWrapper.sendToAllTracking(new SpawnEnergyBallParticlesPacket2(pos, true), this);
                  if (this.ownerGalath != null) {
                     this.ownerGalath.summonedSkeletons.add(skeleton);
                  } else if (this.ownerAmalyth != null) {
                     this.ownerAmalyth.guards.add(skeleton);
                  }
               }
            }
         }
      }
   }

   boolean isInRangeOfTarget(Vec3 pos) {
      if (this.ownerAmalyth != null) {
         LivingEntity target = this.ownerAmalyth.fightTarget();
         return target == null || Math.sqrt(target.distanceToSqr(pos.x, pos.y, pos.z)) < 15.0;
      }

      if (this.ownerGalath == null) {
         return true;
      }

      LivingEntity target = this.ownerGalath.getTargetEntity();
      return target == null ? true : Math.sqrt(target.distanceToSqr(pos.x, pos.y, pos.z)) < 15.0;
   }

   /**
    * CLIENT: renders a smoke ring burst at the given position (used for the
    * energy-ball despawn effects).
    */
   /// Client only.
   public static void spawnDragonBreath(Vec3 pos) {
      Level world = PortFamilyFClient.clientLevel();
      float step = TrigMath.wrapDegrees(1.8F);
      Random random = Reference.RANDOM;

      for (float angle = 0.0F; angle < Math.PI * 2; angle += step) {
         double sin = Math.sin(angle);
         double cos = Math.cos(angle);
         double x = pos.x + sin * 0.5;
         double vx = sin * 0.15F;
         double z = pos.z + cos * 0.5;
         double vz = cos * 0.15F;
         double y = pos.y;
         double vy = random.nextDouble() * 0.15F;
         world.addParticle(ParticleTypes.SMOKE, x, y, z, vx, vy, vz);
      }
   }

   /// Client only.
   public static void spawnDragonBreathRandom(Vec3 pos) {
      Level world = PortFamilyFClient.clientLevel();
      Random random = Reference.RANDOM;

      for (int i = 0; i < 100; i++) {
         world.addParticle(
            PowerParticleOption.create(ParticleTypes.DRAGON_BREATH, 1.0F),
            pos.x,
            pos.y,
            pos.z,
            random.nextDouble() * 0.15F,
            random.nextDouble() * 0.15F,
            random.nextDouble() * 0.15F
         );
      }

      world.playLocalSound(pos.x, pos.y, pos.z, SoundHandler.MISC_SHATTER[0], SoundSource.HOSTILE, 1.3F, 1.0F, false);   // hostile, not ambient (often turned down)
      world.playLocalSound(pos.x, pos.y, pos.z, net.minecraft.sounds.SoundEvents.GENERIC_EXPLODE.value(), SoundSource.HOSTILE, 0.5F, 1.5F, false);
   }

   /// Old `attackEntityFrom(source, amount)` (server side).
   @Override
   public boolean hurtServer(ServerLevel level, DamageSource source, float amount) {
      return this.portAttackEntityFrom(source);
   }

   /// Old `attackEntityFrom(source, amount)` (client side: 1.12 also ran it for the local player's attacks).
   @Override
   public boolean hurtClient(DamageSource source) {
      return this.portAttackEntityFrom(source);
   }

   private boolean portAttackEntityFrom(DamageSource source) {
      if (source.is(DamageTypes.FELL_OUT_OF_WORLD)) {
         this.setHealth(0.0F);
         this.shouldSpawnSkeleton = false;
         this.discard();
         return true;
      }

      if (!this.level().isClientSide() && source.is(DamageTypes.ARROW)) {
         this.setHealth(0.0F);
         this.shouldSpawnSkeleton = false;
         PacketHandler.networkWrapper.sendToAllTracking(new SpawnEnergyBallParticlesPacket2(this.position(), false), this);
         Entity immediateSource = source.getDirectEntity();
         if (immediateSource != null) {
            immediateSource.discard();
         }

         this.discard();
         return true;
      } else {
         Entity trueSource = source.getEntity();
         if (!(trueSource instanceof Player)) {
            return false;
         }

         this.direction = trueSource.getLookAngle();
         this.isCharging = true;
         return true;
      }
   }

   @Override
   protected void readAdditionalSaveData(ValueInput nbt) {
      this.discard();
   }

}
