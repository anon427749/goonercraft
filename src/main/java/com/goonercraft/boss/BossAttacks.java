package com.goonercraft.boss;

import com.goonercraft.networking.BossFxPacket;
import com.goonercraft.networking.PacketHandler;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.function.BiConsumer;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/// SERVER: a boss's attacks in flight. Each is a [Telegraph] sent to every nearby player at once (the warning) and
/// resolved here at its impact tick against the same shape: who is inside, and has no block between him and its source,
/// is hit. One per boss; `tick` it every server tick.
///
/// Fair by rule (research_notes/boss_design.md):
/// - never under [#MIN_WARN] ticks from warning to hit;
/// - the aim is fixed when the warning is made, nothing follows him after;
/// - no more than [#MAX_DAMAGE] per hit, and armour counts (a mob attack, not magic);
/// - walls block it unless the attack says it pierces.
public final class BossAttacks {
   public static final int MIN_WARN = 15;
   public static final float MAX_DAMAGE = 20.0F;
   static int nextId = 1;
   /// Dev only (porttest.AmalythFightCheck): told of every hit (`id shape damage`); and whether a telegraph's hit is
   /// being dealt right now (any other damage to a player in a fight check is a bug).
   public static java.util.function.Consumer<String> LOG;
   public static boolean hitting;

   final Mob boss;
   final List<Pending> pending = new ArrayList<>();

   public BossAttacks(Mob boss) {
      this.boss = boss;
   }

   /// What an attack does to whoever is in it at impact: `damage` (0 for none) and `onHit` for the rest (knockback,
   /// slowness, starting her scene). `pierces`: blocks do not stop it.
   public static final class Hit {
      public float damage;
      public boolean pierces;
      public BiConsumer<Player, Telegraph> onHit = (p, t) -> {};
      public Runnable onImpact = () -> {};
      public Predicate<Player> who = p -> true;
      /// A raised shield facing where it comes from stops it (a clank and sparks).
      public boolean blockable;

      public static Hit of(float damage) {
         Hit hit = new Hit();
         hit.damage = damage;
         return hit;
      }

      public Hit then(BiConsumer<Player, Telegraph> onHit) {
         this.onHit = onHit;
         return this;
      }

      public Hit atImpact(Runnable onImpact) {
         this.onImpact = onImpact;
         return this;
      }

      public Hit piercing() {
         this.pierces = true;
         return this;
      }

      public Hit blockable() {
         this.blockable = true;
         return this;
      }
   }

   record Pending(Telegraph telegraph, Hit hit) {
   }

   /// Makes an attack and sends its warning. Returns the telegraph (its id cancels it).
   public Telegraph add(int shape, Vec3 a, Vec3 b, float r1, float r2, float height, int colour, int warn, int active, int interval, Hit hit) {
      Level level = this.boss.level();
      Telegraph t = new Telegraph(nextId++, shape, a, b, r1, r2, height, colour, level.getGameTime(), Math.max(MIN_WARN, warn), active, interval);
      this.pending.add(new Pending(t, hit));
      PacketHandler.networkWrapper.sendToAllTracking(BossFxPacket.telegraph(t), this.boss);
      return t;
   }

   public Telegraph circle(Vec3 centre, float radius, int colour, int warn, Hit hit) {
      return this.add(Telegraph.CIRCLE, floor(this.boss.level(), centre), Vec3.ZERO, radius, 0.0F, 3.0F, colour, warn, 1, 1, hit);
   }

   /// A shockwave: dangerous between `inner` and `outer`, only `height` high (jump it).
   public Telegraph ring(Vec3 centre, float inner, float outer, float height, int colour, int warn, Hit hit) {
      return this.add(Telegraph.RING, floor(this.boss.level(), centre), Vec3.ZERO, inner, outer, height, colour, warn, 1, 1, hit);
   }

   public Telegraph line(Vec3 from, Vec3 to, float halfWidth, int colour, int warn, Hit hit) {
      Vec3 a = floor(this.boss.level(), from);
      return this.add(Telegraph.LINE, a, new Vec3(to.x, a.y, to.z), halfWidth, 0.0F, 3.0F, colour, warn, 1, 1, hit);
   }

   public Telegraph cone(Vec3 from, Vec3 towards, float length, float halfAngle, int colour, int warn, int active, int interval, Hit hit) {
      Vec3 a = floor(this.boss.level(), from);
      Vec3 dir = new Vec3(towards.x - a.x, 0.0, towards.z - a.z).normalize();
      return this.add(Telegraph.CONE, a, a.add(dir.scale(length)), halfAngle, 0.0F, 3.5F, colour, warn, active, interval, hit);
   }

   public Telegraph beam(Vec3 from, Vec3 to, float radius, int colour, int warn, Hit hit) {
      Vec3 end = to;
      if (!hit.pierces) {           // a beam stops at the first block: it is drawn to there, and hits only to there
         HitResult clip = this.boss.level().clip(new ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, this.boss));
         if (clip.getType() != HitResult.Type.MISS) {
            end = clip.getLocation();
         }
      }
      return this.add(Telegraph.BEAM, from, end, radius, 0.0F, 0.0F, colour, warn, 1, 1, hit);
   }

   /// Calls one off before it hits (she was staggered): its warning fades on every client.
   public void cancel(Telegraph t) {
      if (t != null && this.pending.removeIf(p -> p.telegraph == t)) {
         PacketHandler.networkWrapper.sendToAllTracking(BossFxPacket.cancel(t.id), this.boss);
      }
   }

   public void cancelAll() {
      for (Pending p : List.copyOf(this.pending)) {
         this.cancel(p.telegraph);
      }
   }

   /// The attacks not over yet (the fight check's dodging player reads them like a player reads the ground).
   public List<Telegraph> live() {
      return this.pending.stream().map(Pending::telegraph).toList();
   }

   public boolean busy() {
      return !this.pending.isEmpty();
   }

   public void tick() {
      if (!(this.boss.level() instanceof ServerLevel level)) {
         return;
      }

      long now = level.getGameTime();
      Iterator<Pending> it = this.pending.iterator();
      List<Runnable> later = new ArrayList<>();
      while (it.hasNext()) {
         Pending p = it.next();
         Telegraph t = p.telegraph;
         if (now < t.impact()) {
            continue;
         }

         if (now == t.impact()) {
            later.add(p.hit.onImpact);
         }

         if (now < t.end() && (now - t.impact()) % t.interval == 0) {
            AABB reach = new AABB(t.a, t.b.equals(Vec3.ZERO) ? t.a : t.b).inflate(Math.max(t.r1, t.r2) + 4.0, t.height + 4.0, Math.max(t.r1, t.r2) + 4.0);
            if (t.shape == Telegraph.CONE) {
               reach = reach.inflate(t.a.distanceTo(t.b));
            }
            for (LivingEntity mob : level.getEntitiesOfClass(LivingEntity.class, reach, this::hitsMob)) {   // hostile mobs in it
               if (t.contains(mob.getBoundingBox()) && (p.hit.pierces || !blocked(level, t, mob)) && p.hit.damage > 0.0F) {
                  hurt(level, this.boss, mob, p.hit.damage);
               }
            }

            for (Player player : level.getEntitiesOfClass(Player.class, reach, p.hit.who)) {
               if (!this.hurtsPlayers() || player.isSpectator() || player.isCreative() || !t.contains(player.getBoundingBox())) {
                  continue;
               }
               if (!p.hit.pierces && blocked(level, t, player)) {
                  continue;
               }
               if (p.hit.blockable && shielded(t, player)) {
                  level.playSound(null, player.getX(), player.getY(), player.getZ(), net.minecraft.sounds.SoundEvents.SHIELD_BLOCK.value(),
                     player.getSoundSource(), 1.0F, 0.9F);
                  this.spark(player.getEyePosition().add(player.getViewVector(1.0F).scale(0.6)), 0xE8E8F0, 8);
                  continue;
               }
               hitting = true;
               try {
                  if (p.hit.damage > 0.0F) {
                     hurt(level, this.boss, player, p.hit.damage);
                  }
                  p.hit.onHit.accept(player, t);
               } finally {
                  hitting = false;
               }
               if (LOG != null) {
                  LOG.accept(String.format(java.util.Locale.ROOT, "id=%d shape=%d tick=%d impact=%d damage=%.1f feet=%.2f ground=%.2f height=%.1f", t.id, t.shape, now, t.impact(), Math.min(MAX_DAMAGE, p.hit.damage), player.getY(), t.a.y, t.height));
               }
            }
         }

         if (now >= t.end()) {
            it.remove();
         }
      }

      later.forEach(Runnable::run);
   }

   /// A bound girl (Galath with her master) fights for him: her attacks spare every player.
   boolean hurtsPlayers() {
      return !(this.boss instanceof com.goonercraft.entity.BaseGirlEntity girl && girl.hasMaster());
   }

   /// Mobs her attacks hurt as well: hostile ones and the one she fights, never a girl or herself.
   boolean hitsMob(LivingEntity mob) {
      if (mob == this.boss || mob instanceof Player || mob instanceof com.goonercraft.entity.BaseGirlEntity || !mob.isAlive()) {
         return false;
      }

      LivingEntity target = this.boss instanceof com.goonercraft.entity.GalathEntity galath ? galath.getTargetEntity() : this.boss.getTarget();
      return mob == target || mob instanceof net.minecraft.world.entity.monster.Enemy;
   }

   /// Whether he holds up a shield towards where it comes from.
   static boolean shielded(Telegraph t, Player player) {
      if (!player.isBlocking()) {
         return false;
      }
      Vec3 from = t.shape == Telegraph.CIRCLE || t.shape == Telegraph.RING ? t.a : t.a;
      Vec3 to = from.subtract(player.position()).multiply(1.0, 0.0, 1.0);
      return to.lengthSqr() < 1.0E-4 || to.normalize().dot(player.getViewVector(1.0F).multiply(1.0, 0.0, 1.0).normalize()) > 0.2;
   }

   static boolean blocked(Level level, Telegraph t, LivingEntity player) {
      if (t.shape == Telegraph.CIRCLE || t.shape == Telegraph.RING) {
         return false;                                        // a ground hit rises from under his feet
      }
      Vec3 from = t.source();
      Vec3 to = player.getBoundingBox().getCenter();
      return level.clip(new ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player)).getType() != HitResult.Type.MISS;
   }

   /// Damage from a boss: a mob attack (his armour counts), never more than [#MAX_DAMAGE].
   public static boolean hurt(ServerLevel level, Mob boss, LivingEntity target, float damage) {
      DamageSource source = boss.damageSources().mobAttack(boss);
      return target.hurtServer(level, source, Math.min(MAX_DAMAGE, damage));
   }

   /// Shakes every nearby player's camera: `strength` about 0.1 for a swing, 0.3 for a slam.
   public void shake(Vec3 at, float radius, float strength, int ticks) {
      PacketHandler.networkWrapper.sendToAllTracking(BossFxPacket.shake(at, radius, strength, ticks), this.boss);
   }

   public void spark(Vec3 at, int colour, int count) {
      PacketHandler.networkWrapper.sendToAllTracking(BossFxPacket.spark(at, colour, count), this.boss);
   }

   /// The top of the ground under `at` (up to 12 blocks down, or `at` itself when there is none): where a ground
   /// warning is drawn and where it hits.
   public static Vec3 floor(Level level, Vec3 at) {
      BlockPos.MutableBlockPos pos = BlockPos.containing(at.x, at.y + 0.5, at.z).mutable();
      for (int i = 0; i < 12; i++) {
         if (!level.getBlockState(pos).getCollisionShape(level, pos).isEmpty()) {
            double top = pos.getY() + level.getBlockState(pos).getCollisionShape(level, pos).max(net.minecraft.core.Direction.Axis.Y);
            return new Vec3(at.x, top, at.z);
         }
         pos.move(0, -1, 0);
      }
      return at;
   }
}
