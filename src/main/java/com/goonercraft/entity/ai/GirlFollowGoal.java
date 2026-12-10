package com.goonercraft.entity.ai;

import com.goonercraft.entity.Action;
import com.goonercraft.entity.BaseGirlEntity;
import com.goonercraft.entity.AbstractGirlNpcEntity;
import com.goonercraft.entity.Companion;
import com.goonercraft.util.Reference;
import com.goonercraft.util.VectorMath;
import java.util.List;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Mth;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.animal.equine.AbstractHorse;
import net.minecraft.world.entity.monster.Creeper;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.projectile.arrow.AbstractArrow;
import net.minecraft.world.entity.projectile.arrow.Arrow;
import net.minecraft.world.item.BowItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.living.LivingHealEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;

/**
 * <b>Role.</b> The combat follow goal for the NPC girls
 * ({@link AbstractGirlNpcEntity}) — the girl's full companion behaviour:
 * follows the master, rides the master's mount, attacks hostile mobs and
 * anything that attacked the girl or her master (melee with her weapon, or a
 * charged bow shot from the bow slot), wanders near the master when idle and
 * enters the downed state at 0 HP.
 * <p>
 * <b>Flow.</b> {@link #getCurrentState()} evaluates the world each tick
 * (ride -&gt; target -&gt; attacker -&gt; master's target -&gt; nearby mobs -
 * &gt; follow/idle); {@link #setState(...)} executes the chosen state.
 * Combat data is mirrored into {@code ATTACK_MODE} (0 idle, 1 melee, 2 bow)
 * and the weapon damage is computed from the held item's attribute modifiers
 * ({@link #startAttack()}).
 * <p>
 * <b>Pitfalls.</b> The inner class {@code a} owns the downed mechanic: damage
 * that would kill a bound girl instead downs her (action DOWNED, 1 HP
 * remaining), healing to full revives her, and death drops the inventory.
 * {@code updateTask} force-clears the BOW action each tick.
 */
public class GirlFollowGoal extends GirlFollowAiBase {
   BaseGirlEntity girl;
   /// The same girl, for her gear and her downed state.
   Companion companion;
   LivingEntity target;
   Entity mountEntity;
   double lastDistance = Float.MAX_VALUE;
   Vec3 masterPos = Vec3.ZERO;
   int wanderTimer = 0;
   int attackCooldown = 0;
   int attackTimer = 0;
   int bowTimer = 0;
   int checkTimer = 0;

   public <T extends BaseGirlEntity & Companion> GirlFollowGoal(T girl) {
      super(girl);
      this.girl = girl;
      this.companion = girl;
   }

   @Override
   public void tick() {
      super.tick();
      this.lastDistance = this.girl.distanceTo(this.master);
      this.masterPos = this.master.position();
      if (this.girl.getCurrentAction() == Action.BOW) {
         this.girl.setCurrentAction(Action.NULL);
      }
   }

   boolean isTargetVisible(LivingEntity target) {
      Vec3 girlPos = this.girl.position();
      return !(target instanceof BaseGirlEntity)
         && this.attackCooldown <= 0
         && target != null
         && target.level() != null
         && !this.girl.equals(target)
         && target.isAlive()
         && girlPos.distanceTo(this.master.position()) < 15.0
         && girlPos.distanceTo(target.position()) < 20.0
         && !target.equals(this.master);
   }

   /**
    * ATTACK/FOLLOW/IDLE/RIDE/DOWNED execution: melee lunge + swing, bow
    * charge + shot (32-tick cycle), follow/navigate, wander, ride
    * positioning on the master's mount, or stop.
    */
   @Override
   protected void setState(GirlFollowAiBase.GirlFollowAiBaseState state) {
      switch (state) {
         case ATTACK:
            this.girl.getLookControl().setLookAt(this.target, 30.0F, 30.0F);
            double dist = this.girl.distanceTo(this.target);
            this.navigator.stop();
            if (dist < 1.9 && --this.attackTimer <= 0) {
               this.startAttack();
            } else {
               if (this.hasRanged() && this.hasArrows() && this.girl.getSensing().hasLineOfSight(this.target) && ++this.bowTimer > 0 && dist > 6.0) {
                  this.dataManager.set(AbstractGirlNpcEntity.ATTACK_MODE, 2);
                  this.girl.setCurrentAction(Action.BOW);
                  boolean crossbow = this.companion.inventory().getStackInSlot(1).getItem() instanceof net.minecraft.world.item.CrossbowItem;
                  if (crossbow && this.bowTimer == 2) {   // the crossbow cranks before it fires
                     this.girl.level().playSound(null, this.girl.getX(), this.girl.getY(), this.girl.getZ(), net.minecraft.sounds.SoundEvents.CROSSBOW_LOADING_START.value(), this.girl.getSoundSource(), 0.8F, 1.0F);
                  }

                  if (++this.bowTimer >= (crossbow ? 40 : 32)) {
                     this.bowTimer = crossbow ? -10 : -20;
                     this.shootArrow();
                     this.girl.setCurrentAction(Action.NULL);
                  }

                  this.lastDistance = this.girl.distanceTo(this.master);
                  this.masterPos = this.master.position();
                  return;
               }

               if (dist < 2.0) {
                  this.dataManager.set(AbstractGirlNpcEntity.ATTACK_MODE, 1);
                  this.portFollow(this.target, 0.5);
                  this.girl.setWalkSpeed(BaseGirlEntity.BaseGirlEntityState.WALK);
               } else {
                  this.dataManager.set(AbstractGirlNpcEntity.ATTACK_MODE, 1);
                  this.portFollow(this.target, 0.7);
                  this.girl.setWalkSpeed(BaseGirlEntity.BaseGirlEntityState.RUN);
               }
            }
            break;
         case FOLLOW:
            this.dataManager.set(AbstractGirlNpcEntity.ATTACK_MODE, 0);
            double followDist = this.girl.distanceTo(this.master);
            if (this.portPathSearchRange() > followDist) {
               if (!this.companion.isDowned()) {
                  this.portFollow(this.master, 0.5);
                  this.handleKnockback();
               } else {
                  this.navigator.stop();
               }
            } else {
               this.updateNavigation();
            }

            this.wanderTimer = 300;
            this.getFollowDistance();
            break;
         case IDLE:
            this.dataManager.set(AbstractGirlNpcEntity.ATTACK_MODE, 0);
            if (!this.companion.isDowned()) {
               if (++this.wanderTimer > 200 + Reference.RANDOM.nextInt(100)) {
                  this.wanderTimer = 0;
                  Vec3 masterPos = this.master.position();
                  Vec3 targetPos = new Vec3(
                     masterPos.x + 1.0 + Reference.RANDOM.nextFloat() * 3.0F, masterPos.y, masterPos.z + 1.0 + Reference.RANDOM.nextFloat() * 3.0F
                  );
                  this.navigator.stop();
                  this.navigator.moveTo(targetPos.x, targetPos.y, targetPos.z, 0.5);
               }

               this.getFollowDistance();
            } else if (this.girl.distanceTo(this.master) > 10.0F) {
               this.updateNavigation();
            }
            break;
         case RIDE:
            if (this.girl.isPassenger()) {
               this.girl.setCurrentAction(Action.SIT);
            } else {
               this.girl.setNoGravity(true);
               this.girl.noPhysics = true;
               Vec3 look = this.mountEntity.getLookAngle();
               Vec3 ridePos = this.master.position().subtract(look.x * 0.5, 0.0, look.z * 0.5);
               this.girl.absSnapTo(ridePos.x, ridePos.y, ridePos.z, 0.0F, 0.0F);
               this.girl.setDeltaMovement(Vec3.ZERO);
               this.girl.setCurrentAction(Action.RIDE);
            }
            break;
         case DOWNED:
            this.navigator.stop();
      }
   }

   private static LivingEntity portLiving(DamageSource source) {
      return source != null && source.getEntity() instanceof LivingEntity living ? living : null;
   }

   @Override
   protected GirlFollowAiBase.GirlFollowAiBaseState getCurrentState() {
      this.attackCooldown--;
      if (!this.companion.isDowned() && this.girl.getInteractionPlayerUUID() == null) {
         if (this.master.isPassenger()) {
            Entity mount = this.master.getVehicle();
            if (this.girl.isPassenger() || this.girl.startRiding(mount) || mount instanceof AbstractHorse && ((AbstractHorse)mount).isSaddled()) {
               this.mountEntity = mount;
               return GirlFollowAiBase.GirlFollowAiBaseState.RIDE;
            }
         } else if (!this.master.isPassenger() && this.girl.isPassenger() || this.state == GirlFollowAiBase.GirlFollowAiBaseState.RIDE && !this.master.isPassenger()) {
            this.girl.setCurrentAction(Action.NULL);
            this.girl.stopRiding();
            this.girl.noPhysics = false;
            this.girl.setNoGravity(false);
         }

         if (this.isTargetVisible(this.target)) {
            return GirlFollowAiBase.GirlFollowAiBaseState.ATTACK;
         }

         DamageSource source = this.girl.getLastDamageSource();
         if (source != null) {
            LivingEntity attacker = portLiving(source);
            if (this.isTargetVisible(attacker)) {
               this.target = attacker;
               return GirlFollowAiBase.GirlFollowAiBaseState.ATTACK;
            }
         }

         LivingEntity attacked = this.master.getLastHurtMob();
         if (this.master.tickCount - this.master.getLastHurtMobTimestamp() < 140 && this.isTargetVisible(attacked)) {
            this.target = attacked;
            return GirlFollowAiBase.GirlFollowAiBaseState.ATTACK;
         }

         if (this.state != GirlFollowAiBase.GirlFollowAiBaseState.FOLLOW) {
            source = this.master.getLastDamageSource();
            if (source != null) {
               attacked = portLiving(source);
               if (this.isTargetVisible(attacked)) {
                  this.target = attacked;
                  return GirlFollowAiBase.GirlFollowAiBaseState.ATTACK;
               }
            }

            Vec3 pos = this.girl.position();
            double range = this.scanRange();
            AABB aabb = new AABB(
               pos.x - range,
               pos.y - 2.0,
               pos.z - range,
               pos.x + range,
               pos.y + 2.0,
               pos.z + range
            );
            // every hostile mob (slimes, phantoms, ghasts too, not only Monster), nearest first; creepers only when
            // she can shoot them from a safe distance
            List<net.minecraft.world.entity.Mob> mobs = this.girl.level().getEntitiesOfClass(net.minecraft.world.entity.Mob.class, aabb,
               mob -> mob instanceof net.minecraft.world.entity.monster.Enemy);
            mobs.sort(java.util.Comparator.comparingDouble(mob -> mob.distanceTo(this.girl)));
            boolean ranged = this.hasRanged() && this.hasArrows();
            for (net.minecraft.world.entity.Mob mob : mobs) {
               if (this.isTargetVisible(mob) && (!(mob instanceof Creeper) || ranged && mob.distanceTo(this.girl) > 6.0F)) {
                  this.target = mob;
                  return GirlFollowAiBase.GirlFollowAiBaseState.ATTACK;
               }
            }
         }

         float followDist = this.girl.distanceTo(this.master);
         boolean tooFar = followDist > 5.0F;
         if (!tooFar && this.state == GirlFollowAiBase.GirlFollowAiBaseState.FOLLOW) {
            if (++this.checkTimer > 60) {
               tooFar = false;
               this.checkTimer = 0;
            } else {
               tooFar = true;
            }
         }

         if (tooFar && this.state == GirlFollowAiBase.GirlFollowAiBaseState.ATTACK) {
            this.attackCooldown = 60;
         }

         return tooFar ? GirlFollowAiBase.GirlFollowAiBaseState.FOLLOW : GirlFollowAiBase.GirlFollowAiBaseState.IDLE;
      } else {
         return GirlFollowAiBase.GirlFollowAiBaseState.DOWNED;
      }
   }

   /**
    * SERVER: fires the arrow at the current target with drop compensation,
    * skeleton-style shooting sound and 4.5 base damage.
    */
   public void shootArrow() {
      AbstractArrow arrow = this.createArrow();
      double dx = this.target.getX() - this.girl.getX();
      double dy = this.target.getBoundingBox().minY + this.target.getBbHeight() / 3.0F - arrow.getY();
      double dz = this.target.getZ() - this.girl.getZ();
      double followDist = Mth.sqrt((float)(dx * dx + dz * dz));
      boolean crossbow = this.companion.inventory().getStackInSlot(1).getItem() instanceof net.minecraft.world.item.CrossbowItem;
      // a crossbow bolt flies faster and flatter
      arrow.shoot(dx, dy + followDist * (crossbow ? 0.12F : 0.2F), dz, crossbow ? 3.15F : 1.6F, crossbow ? 1.0F : 2.0F);
      this.girl.level().playSound(null, this.girl.getX(), this.girl.getY(), this.girl.getZ(), crossbow ? SoundEvents.CROSSBOW_SHOOT : SoundEvents.SKELETON_SHOOT,
         this.girl.getSoundSource(), 1.0F, 1.0F / (this.girl.getRNG().nextFloat() * 0.4F + 0.8F));
      this.girl.level().addFreshEntity(arrow);
      arrow.setBaseDamage(4.5);
   }

   /// How far around her (blocks, sideways) she looks for hostile mobs to fight on her own.
   protected double scanRange() {
      return 5.0;
   }

   /// A bow or crossbow in her bow slot.
   protected boolean hasRanged() {
      net.minecraft.world.item.Item item = this.companion.inventory().getStackInSlot(1).getItem();
      return item instanceof BowItem || item instanceof net.minecraft.world.item.CrossbowItem;
   }

   /// Arrows in her quiver ([AbstractGirlNpcEntity#ARROW_SLOT]): without them she fights with her weapon.
   protected boolean hasArrows() {
      return AbstractGirlNpcEntity.ARROW_SLOT < this.companion.inventory().getSlots()
         && !this.companion.inventory().getStackInSlot(AbstractGirlNpcEntity.ARROW_SLOT).isEmpty();
   }

   /// The bow's enchantments (power, punch, flame) are applied by the 26.3 enchantment system from the weapon stack.
   /// The arrow is the next one from her quiver (tipped and spectral ones too), used up unless the bow has Infinity
   /// and it is a plain arrow (as for a player).
   protected AbstractArrow createArrow() {
      ItemStack stack = this.companion.inventory().getStackInSlot(1);
      ItemStack quiver = this.hasArrows() ? this.companion.inventory().getStackInSlot(AbstractGirlNpcEntity.ARROW_SLOT) : new ItemStack(Items.ARROW);
      ItemStack ammo = quiver.copyWithCount(1);
      AbstractArrow arrow = ammo.getItem() instanceof net.minecraft.world.item.ArrowItem arrowItem
         ? arrowItem.createArrow(this.girl.level(), ammo, this.girl, stack.isEmpty() ? null : stack.copy())
         : new Arrow(this.girl.level(), this.girl, new ItemStack(Items.ARROW), stack.isEmpty() ? null : stack.copy());
      boolean infinite = ammo.is(Items.ARROW) && this.portLevel(net.minecraft.world.item.enchantment.Enchantments.INFINITY, stack) > 0;
      if (infinite) {
         arrow.pickup = AbstractArrow.Pickup.CREATIVE_ONLY;
      } else if (this.hasArrows()) {
         ItemStack left = quiver.copy();
         left.shrink(1);
         this.companion.inventory().setStackInSlot(AbstractGirlNpcEntity.ARROW_SLOT, left);
      }

      return arrow;
   }

   private int portLevel(ResourceKey<Enchantment> key, ItemStack stack) {
      return EnchantmentHelper.getItemEnchantmentLevel(this.girl.level().registryAccess().lookupOrThrow(Registries.ENCHANTMENT).getOrThrow(key), stack);
   }

   /**
    * SERVER: the melee swing — computes damage from the held weapon's
    * attack-damage/speed modifiers plus enchantments (sharpness, knockback,
    * fire aspect, sweeping), applies knockback and hits the target (and
    * sweep-adjacent enemies).
    */
   void startAttack() {
      this.girl.setCurrentAction(Action.ATTACK);
      this.dataManager.set(AbstractGirlNpcEntity.ATTACK_MODE, 1);
      if (!(this.girl.level() instanceof ServerLevel level)) {
         return;
      }

      ItemStack weapon = this.companion.inventory().getStackInSlot(0);
      float[] values = new float[]{0.0F, 0.0F};
      weapon.forEachModifier(EquipmentSlot.MAINHAND, (attribute, modifier) -> {
         if (attribute.is(Attributes.ATTACK_DAMAGE)) {
            values[0] = (float)modifier.amount();
         } else if (attribute.is(Attributes.ATTACK_SPEED)) {
            values[1] = (float)modifier.amount();
         }
      });
      float damage = 1.0F + values[0];   // like a player: 1 bare-handed, plus the weapon's bonus (she did 0 unarmed)
      float speed = values[1];
      speed = Math.max(speed, 0.5F);
      DamageSource damageSource = this.girl.damageSources().mobAttack(this.girl);
      // old `damage + EnchantmentHelper.getModifierForCreature(...)`
      float enchantDamage = EnchantmentHelper.modifyDamage(level, weapon, this.target, damageSource, damage) - damage;
      int knockback = this.portLevel(Enchantments.KNOCKBACK, weapon);
      int fireAspect = this.portLevel(Enchantments.FIRE_ASPECT, weapon);
      int sweeping = this.portLevel(Enchantments.SWEEPING_EDGE, weapon);
      this.target
         .knockback(
            knockback * 0.5F,
            Mth.sin(this.girl.getYRot() * (float) (Math.PI / 180.0)),
            -Mth.cos(this.girl.getYRot() * (float) (Math.PI / 180.0)),
            damageSource,
            damage
         );
      this.target.igniteForSeconds(fireAspect * 4);
      if (sweeping != 0) {
         float sweepMod = 0.5F;
         if (sweeping == 2) {
            sweepMod = 0.67F;
         } else if (sweeping == 3) {
            sweepMod = 0.75F;
         }

         for (LivingEntity entity : level.getEntitiesOfClass(LivingEntity.class, this.target.getBoundingBox().inflate(1.0, 0.25, 1.0))) {
            if (entity != this.girl && entity != this.master && entity != this.target && !this.girl.isAlliedTo(entity) && this.girl.distanceToSqr(entity) < 9.0) {
               entity.knockback(
                  0.4F,
                  Mth.sin(this.girl.getYRot() * (float) (Math.PI / 180.0)),
                  -Mth.cos(this.girl.getYRot() * (float) (Math.PI / 180.0)),
                  damageSource,
                  (damage + enchantDamage) * sweepMod
               );
               entity.hurtServer(level, damageSource, (damage + enchantDamage) * sweepMod);
            }
         }
      }

      this.target.hurtServer(level, damageSource, damage + enchantDamage);
      this.attackTimer = Math.round(Math.abs(speed) / 3.373494F * 20.0F);
   }

   @Override
   protected double getFollowDistance() {
      double followDistance = super.getFollowDistance();
      if (this.companion.isDowned()) {
         followDistance = 0.0;
      }

      this.navigator.setSpeedModifier(followDistance);
      this.girl.setWalkSpeed(this.girl.getWalkType());
      return followDistance;
   }

   @Override
   public void stop() {
      super.stop();
      this.girl.getDataManager().set(AbstractGirlNpcEntity.ATTACK_MODE, 0);
   }

   void handleKnockback() {
      Vec3 motion = this.girl.getDeltaMovement();
      if (!this.girl.onGround() && !this.girl.isInWater() && motion.x + motion.z == 0.0 && !(motion.y <= 0.0)) {
         Vec3 vec = new Vec3(0.0, 0.0, 0.1F);
         vec = VectorMath.rotateByYaw(vec, this.girl.getYRot());
         this.girl.setDeltaMovement(vec.x, motion.y, vec.z);
      }
   }

   /**
    * Combat event handlers: lethal damage downs a bound girl instead of
    * killing her ({@code downed} + {@link Action#DOWNED}), full heal revives
    * her, and death drops her inventory (SERVER).
    */
   /// Registered on `NeoForge.EVENT_BUS` (instance). 1.12 `LivingHurtEvent` → `LivingIncomingDamageEvent`.
   public static class DownedEvents {
      /// A companion's arrows fly through players and girls (Amber shot her master dead when he stood between her and
      /// the mob): only what she aims at gets hit.
      @SubscribeEvent
      public void onArrowHit(net.neoforged.neoforge.event.entity.ProjectileImpactEvent event) {
         if (event.getProjectile().getOwner() instanceof Companion
            && event.getRayTraceResult() instanceof net.minecraft.world.phys.EntityHitResult hit
            && (hit.getEntity() instanceof net.minecraft.world.entity.player.Player || hit.getEntity() instanceof BaseGirlEntity)) {
            event.setCanceled(true);
         }
      }

      @SubscribeEvent
      public void onLivingHurt(LivingIncomingDamageEvent event) {
         if (event.getEntity() instanceof BaseGirlEntity girl && girl instanceof Companion companion) {
            if (companion.isDowned()) {
               event.setCanceled(true);
            } else if (girl.getHealth() - event.getAmount() < 0.0F && !girl.getDataManager().get(BaseGirlEntity.MASTER).equals("")) {
               companion.setDowned(true);
               girl.setCurrentAction(Action.DOWNED);
               event.setAmount(girl.getHealth() - 1.0F);
               girl.getNavigation().stop();
            }
         }
      }

      @SubscribeEvent
      public void onLivingHeal(LivingHealEvent event) {
         if (event.getEntity() instanceof BaseGirlEntity girl && girl instanceof Companion companion) {
            if (companion.isDowned() && girl.getHealth() + event.getAmount() >= girl.getMaxHealth()) {
               companion.setDowned(false);
               girl.setCurrentAction(Action.NULL);
            }
         }
      }

      @SubscribeEvent
      public void onLivingDeath(LivingDeathEvent event) {
         if (event.getEntity() instanceof BaseGirlEntity girl && girl instanceof Companion companion) {
            if (!(girl.level() instanceof ServerLevel level)) {
               return;
            }

            for (int i = 0; i < 6; i++) {
               Item item = companion.inventory().getStackInSlot(i).getItem();
               if (item != Items.AIR) {
                  girl.spawnAtLocation(level, item);
               }
            }
         }
      }

   }
}
