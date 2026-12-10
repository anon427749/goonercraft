package com.goonercraft.entity.ai;

import com.goonercraft.entity.Action;
import com.goonercraft.entity.PortDataManager;
import com.goonercraft.entity.BaseGirlEntity;
import com.goonercraft.util.Reference;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.ai.navigation.PathNavigation;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;

/**
 * <b>Role.</b> Base class for the girl follow goals. Runs while the girl has
 * a master UUID in the {@code MASTER} data key (110); the subclass state
 * machine picks one of {@link GirlFollowAiBaseState#ATTACK}/{@link #FOLLOW}/
 * {@link #IDLE}/{@link #RIDE}/{@link #DOWNED} each tick. Shared helpers:
 * teleport-fallback navigation ({@link #updateNavigation()}), speed/state
 * derivation from the master's sprint state ({@link #getFollowDistance()}).
 * <p>
 * <b>Pitfalls.</b> {@link #resetTask()} clears the master binding and nulls
 * the cached navigator/data-manager — a reset followed by a re-start
 * re-derives them in {@link #startExecuting()}. The
 * {@link #onLivingDeath(LivingDeathEvent)} handler cancels girl deaths while
 * a master is bound. {@code resetTask} sets {@link Action#NULL} via
 * {@code setCurrentAction} — routed through the packet on the client.
 */
public abstract class GirlFollowAiBase extends Goal {
   public BaseGirlEntity girl;
   public Player master;
   public PathNavigation navigator;
   public PortDataManager dataManager;
   public GirlFollowAiBase.GirlFollowAiBaseState state = GirlFollowAiBase.GirlFollowAiBaseState.IDLE;
   public static final double followDistance = 0.5;
   public static final double attackDistance = 0.7;
   public static final int updateTicks = 60;

   public GirlFollowAiBase(BaseGirlEntity girl) {
      this.girl = girl;
      this.navigator = girl.getNavigation();
      this.dataManager = girl.getDataManager();
   }

   /// Old `PathNavigate.getPathSearchRange()` (the follow range attribute).
   protected double portPathSearchRange() {
      return this.girl.getAttributeValue(Attributes.FOLLOW_RANGE);
   }

   /**
    * Teleport-fallback navigation: tries up to 20 random offsets around the
    * master; if none is teleportable the girl snaps onto the master's
    * position. Always zeroes her motion afterwards.
    */
   private net.minecraft.world.entity.Entity portPathTarget;
   private Vec3 portPathTargetPos;
   private int portPathAge;

   /// Follows `target` at `speed`. 1.12 called `clearPath()` + `tryMoveToEntityLiving` every tick; 26.3's navigation
   /// restarts a fresh path at the mob's own block centre, so re-planning every tick made girls twitch left/right
   /// ("can't decide which way to go"). Re-plans only when the path is finished, the target moved more than a block
   /// or every 10 ticks; otherwise just updates the speed.
   protected void portFollow(net.minecraft.world.entity.Entity target, double speed) {
      this.portPathAge++;
      boolean moved = this.portPathTarget != target || this.portPathTargetPos == null || target.position().distanceToSqr(this.portPathTargetPos) > 1.0;
      if (this.navigator.isDone() || moved || this.portPathAge >= 10) {
         this.navigator.moveTo(target, speed);
         this.portPathTarget = target;
         this.portPathTargetPos = target.position();
         this.portPathAge = 0;
      } else {
         this.navigator.setSpeedModifier(speed);
      }
   }

   protected void updateNavigation() {
      int attempts = 0;

      BlockPos targetPos;
      do {
         targetPos = this.master.blockPosition().offset(Reference.RANDOM.nextInt(10), 0, Reference.RANDOM.nextInt(10));
      } while (++attempts < 20 && !this.girl.randomTeleport(targetPos.getX(), targetPos.getY(), targetPos.getZ(), false, state -> false));

      if (attempts >= 20) {
         this.girl.setPos(this.master.getX(), this.master.getY(), this.master.getZ());
      }

      this.girl.setDeltaMovement(Vec3.ZERO);
   }

   protected double getFollowDistance() {
      float dist = this.girl.distanceTo(this.master);
      double followDistance;
      BaseGirlEntity.BaseGirlEntityState state;
      if (this.master.isSprinting()) {
         followDistance = 0.7;
         state = BaseGirlEntity.BaseGirlEntityState.RUN;
      } else {
         followDistance = 0.5;
         state = BaseGirlEntity.BaseGirlEntityState.WALK;
      }

      double extra = Math.floor(dist / 5.0F) * 0.2;
      followDistance += extra;
      if (this.girl.isInWater()) {
         followDistance *= 60.0;
         state = BaseGirlEntity.BaseGirlEntityState.WALK;
      }

      this.navigator.setSpeedModifier(followDistance);
      this.girl.setWalkSpeed(state);
      return followDistance;
   }

   @Override
   public void stop() {
      this.navigator.stop();
      this.state = GirlFollowAiBase.GirlFollowAiBaseState.IDLE;
      this.girl.setCurrentAction(Action.NULL);
      this.dataManager.set(BaseGirlEntity.MASTER, "");
      this.navigator = null;
      this.dataManager = null;
      this.master = null;
   }

   @Override
   public boolean canUse() {
      return !this.girl.getDataManager().get(BaseGirlEntity.MASTER).equals("");
   }

   @Override
   public boolean canContinueToUse() {
      String masterUuid = this.dataManager.get(BaseGirlEntity.MASTER);
      return !masterUuid.equals("") && this.girl.level().getPlayerByUUID(UUID.fromString(masterUuid)) != null;
   }

   @Override
   public void start() {
      this.navigator = this.girl.getNavigation();
      this.dataManager = this.girl.getDataManager();
      this.master = this.girl.level().getPlayerByUUID(UUID.fromString(this.dataManager.get(BaseGirlEntity.MASTER)));
   }

   @Override
   public boolean requiresUpdateEveryTick() {
      return true;
   }

   @Override
   public void tick() {
      this.state = this.getCurrentState();
      if (this.girl.watchClosestGirlGoal != null) {
         this.girl.watchClosestGirlGoal.isWatching = this.state == GirlFollowAiBase.GirlFollowAiBaseState.IDLE;
      }

      this.setState(this.state);
   }

   protected abstract GirlFollowAiBase.GirlFollowAiBaseState getCurrentState();

   protected abstract void setState(GirlFollowAiBase.GirlFollowAiBaseState state);

   @SubscribeEvent
   public void onLivingDeath(LivingDeathEvent event) {
      if (event.getEntity() instanceof BaseGirlEntity) {
         BaseGirlEntity girl = (BaseGirlEntity)event.getEntity();
         if (!girl.getDataManager().get(BaseGirlEntity.MASTER).equals("")) {
            event.setCanceled(true);
         }
      }
   }

   public enum GirlFollowAiBaseState {
      ATTACK,
      FOLLOW,
      IDLE,
      RIDE,
      DOWNED;
   }
}
