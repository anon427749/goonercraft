package com.goonercraft.entity;

import com.goonercraft.boss.BossAttacks;
import com.goonercraft.boss.Telegraph;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.particles.PowerParticleOption;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Mth;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.AreaEffectCloud;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

/// SERVER: Amalyth's boss fight (research_notes/boss_rework_plan.md). Every attack is a [BossAttacks] telegraph: the
/// ground shows exactly where it will hit and when (the fill reaches the outline), the aim is fixed the moment it
/// shows, walls stop it, and after every big attack she recovers - the moment to hit her. Her moves run one at a time
/// on a tick counter (`t`) that her animations are timed to (`AmalythEntity#playMove`, tools/amalyth_moves.py).
///
/// Phase 1, the Queen (above 70%): claw combo, tail sweep, void step, dragon's breath, pounce.
/// Phase 2, Into the sky (above 35%): adds the dive bomb, meteor rain and, while crystals stand, the crystal link.
/// Phase 3, Dragonheart (below): adds void cracks, the chain snare and the breath sweep; everything is a little faster.
final class AmalythFight {
   static final int VOID = 0xFF3CDC;
   static final int BREATH = 0xC9A2FF;
   static final int TAIL = 0xB040FF;
   static final int GOLD = 0xFFC83C;
   static final int METEOR = 0xFF7A3C;

   enum Move {CLAW, TAIL_SWEEP, VOID_STEP, BREATH, POUNCE, DIVE, METEORS, CRYSTAL, CRACKS, SNARE, SWEEP}

   final AmalythEntity queen;
   final BossAttacks attacks;
   Move move;
   Move last;
   int t;
   int recover = 40;
   Player target;
   final List<Telegraph> live = new ArrayList<>();
   // the pounce
   Vec3 dashFrom;
   Vec3 dashTo;
   boolean caught;
   // the dive and the crystal link
   Vec3 landAt;
   EndCrystal crystal;
   int snared;
   final int[] cooldown = new int[Move.values().length];

   AmalythFight(AmalythEntity queen) {
      this.queen = queen;
      this.attacks = new BossAttacks(queen);
   }

   int phase() {
      return Math.max(1, this.queen.phase);
   }

   /// Warnings get shorter as she gets angrier, never under BossAttacks.MIN_WARN.
   int warn(int ticks) {
      return Math.max(BossAttacks.MIN_WARN, this.phase() == 3 ? Math.round(ticks * 0.8F) : this.phase() == 2 ? Math.round(ticks * 0.9F) : ticks);
   }

   float damage(float p1, float p2, float p3) {
      return this.phase() == 3 ? p3 : this.phase() == 2 ? p2 : p1;
   }

   boolean busy() {
      return this.move != null;
   }

   /// Every cast stops (a stagger, a new phase, the target lost): warnings fade, she lands.
   void stop() {
      this.attacks.cancelAll();
      this.live.clear();
      this.move = null;
      this.t = 0;
      if (this.crystal != null) {
         this.crystal.setBeamTarget(null);
         this.crystal = null;
      }
      this.queen.setNoGravity(false);
      this.queen.shielded = false;
      this.queen.playMove("");
   }

   /// Her moves (the entity ticks [#attacks] itself, every tick, so a warning still lands during a roar or a stagger).
   void tick(ServerLevel level, Player target) {
      this.target = target;
      for (int i = 0; i < this.cooldown.length; i++) {
         this.cooldown[i] = Math.max(0, this.cooldown[i] - 1);
      }
      if (this.snared > 0) {
         this.snared--;
      }

      if (this.move == null) {
         if (this.recover > 0) {
            this.recover--;
            this.queen.getNavigation().stop();
            if (this.recover < 10) {
               this.queen.lookAt(target.position());
            }
            return;
         }
         this.choose(level, target);
         if (this.move == null) {
            this.approach(target);
            return;
         }
      }

      this.t++;
      switch (this.move) {
         case CLAW -> this.claw(level);
         case TAIL_SWEEP -> this.tailSweep(level);
         case VOID_STEP -> this.voidStep(level);
         case BREATH -> this.breath(level);
         case POUNCE -> this.pounce(level);
         case DIVE -> this.dive(level);
         case METEORS -> this.meteors(level);
         case CRYSTAL -> this.crystalLink(level);
         case CRACKS -> this.cracks(level);
         case SNARE -> this.snare(level);
         case SWEEP -> this.breathSweep(level);
      }
   }

   void approach(Player target) {
      double distance = this.queen.distanceTo(target);
      this.queen.lookAt(target.position());
      if (distance > 2.8) {
         this.queen.getNavigation().moveTo(target, this.phase() == 3 ? 0.65 : 0.55);
      } else {
         this.queen.getNavigation().stop();
      }
   }

   /// Picks her next move: what fits the distance and her phase, weighted, never the same twice in a row.
   void choose(ServerLevel level, Player target) {
      double distance = this.queen.distanceTo(target);
      boolean sees = this.queen.hasLineOfSight(target);
      List<Move> options = new ArrayList<>();
      List<Integer> weights = new ArrayList<>();
      int phase = this.phase();
      if (distance < 4.5) {
         add(options, weights, Move.CLAW, 6);
         add(options, weights, Move.TAIL_SWEEP, 3);
      }
      if (distance < 11.0 && sees) {
         add(options, weights, Move.BREATH, 3);
      }
      if (distance > 4.0 && distance < 15.0 && sees && this.queen.onGround() && !this.queen.testNoPounce) {
         add(options, weights, Move.POUNCE, phase == 3 ? 3 : 2);
      }
      if (distance > 7.0 || distance < 3.0) {
         add(options, weights, Move.VOID_STEP, 2);
      }
      if (phase >= 2) {
         add(options, weights, Move.DIVE, 3);
         add(options, weights, Move.METEORS, 2);
         if (this.nearestCrystal(level) != null) {
            add(options, weights, Move.CRYSTAL, 2);
         }
      }
      if (phase >= 3) {
         add(options, weights, Move.CRACKS, 3);
         if (sees && distance > 4.0 && distance < 12.0) {
            add(options, weights, Move.SNARE, 3);
         }
         if (distance < 11.0 && sees) {
            add(options, weights, Move.SWEEP, 2);
         }
      }

      int total = 0;
      for (int i = 0; i < options.size(); i++) {
         Move m = options.get(i);
         if (m == this.last || this.cooldown[m.ordinal()] > 0) {
            weights.set(i, 0);
         }
         total += weights.get(i);
      }
      if (total == 0) {
         return;
      }
      int pick = this.queen.getRandom().nextInt(total);
      for (int i = 0; i < options.size(); i++) {
         pick -= weights.get(i);
         if (pick < 0) {
            this.start(options.get(i));
            return;
         }
      }
   }

   static void add(List<Move> options, List<Integer> weights, Move move, int weight) {
      options.add(move);
      weights.add(weight);
   }

   void start(Move move) {
      this.move = move;
      this.last = move;
      this.t = 0;
      this.queen.getNavigation().stop();
   }

   /// The move is over: she recovers `ticks` (her opening), and won't use it again for `again`.
   void done(int ticks, int again) {
      this.cooldown[this.move.ordinal()] = again;
      this.move = null;
      this.recover = ticks;
      this.queen.setNoGravity(false);
      this.queen.playMove("");
   }

   Vec3 ahead(double distance) {
      float yaw = this.queen.getYRot() * Mth.DEG_TO_RAD;
      return this.queen.position().add(-Mth.sin(yaw) * distance, 0.0, Mth.cos(yaw) * distance);
   }

   void sound(net.minecraft.sounds.SoundEvent sound, float volume, float pitch) {
      this.queen.level().playSound(null, this.queen.getX(), this.queen.getY(), this.queen.getZ(), sound, this.queen.getSoundSource(), volume, pitch);
   }

   static void push(Player player, Vec3 from, double strength, double up) {
      Vec3 away = player.position().subtract(from).multiply(1.0, 0.0, 1.0);
      away = away.lengthSqr() < 1.0E-4 ? new Vec3(1.0, 0.0, 0.0) : away.normalize();
      player.push(away.x * strength, up, away.z * strength);
      player.needsSync = true;
   }

   // ---- phase 1 ----------------------------------------------------------------------------------------------------

   /// Three claw swipes, each a wedge in front of her, aimed as it shows; the last one wider and harder. Then she
   /// pants: the opening.
   void claw(ServerLevel level) {
      int w = this.warn(18);
      if (this.t == 1) {
         this.queen.playMove("claw_combo");
      }
      for (int i = 0; i < 3; i++) {
         if (this.t == 1 + i * w) {
            this.queen.lookAt(this.target.position());
            float angle = i == 2 ? 70.0F : 50.0F;
            float length = i == 2 ? 5.0F : 4.2F;
            float dmg = this.damage(9, 11, 13) * (i == 2 ? 1.25F : 1.0F);
            this.attacks.cone(this.queen.position(), this.target.position(), length, angle, VOID, w,
               1, 1, BossAttacks.Hit.of(dmg).then((p, tg) -> push(p, this.queen.position(), 0.5, 0.15))
                  .atImpact(() -> {
                     this.sound(SoundEvents.PLAYER_ATTACK_SWEEP, 1.2F, 0.6F);
                     this.attacks.shake(this.queen.position(), 10.0F, 0.08F, 6);
                  }));
         }
      }
      if (this.t >= 1 + 3 * w) {
         this.done(45, 30);
      }
   }

   /// A spin of her tail: a low ring all round her - jump it or back off.
   void tailSweep(ServerLevel level) {
      int w = this.warn(25);
      if (this.t == 1) {
         this.queen.playMove("tail_sweep");
         this.attacks.ring(this.queen.position(), 0.6F, 5.0F, 0.7F, TAIL, w, BossAttacks.Hit.of(this.damage(10, 12, 14))
            .then((p, tg) -> push(p, tg.a, 0.9, 0.3))
            .atImpact(() -> {
               this.sound(SoundEvents.PLAYER_ATTACK_SWEEP, 1.5F, 0.45F);
               this.attacks.shake(this.queen.position(), 12.0F, 0.12F, 8);
            }));
      }
      if (this.t >= w + 2) {
         this.done(35, 80);
      }
   }

   /// She blinks behind him: a circle marks where she will appear (and hurts whoever still stands on it).
   void voidStep(ServerLevel level) {
      int w = this.warn(22);
      if (this.t == 1) {
         Vec3 spot = this.behind(level, this.target);
         if (spot == null) {
            this.done(10, 60);
            return;
         }
         this.landAt = spot;
         this.queen.playMove("void_step");
         this.queen.addCircle(level, this.queen.position(), w + 10);
         this.attacks.circle(spot, 1.8F, VOID, w, BossAttacks.Hit.of(this.damage(8, 9, 10)).then((p, tg) -> push(p, tg.a, 0.8, 0.25))
            .atImpact(() -> this.queen.blinkTo(level, this.landAt)));
         this.sound(SoundEvents.BEACON_ACTIVATE, 1.0F, 1.6F);
      }
      if (this.t >= w + 18) {
         this.done(25, 120);
      }
   }

   Vec3 behind(ServerLevel level, Player target) {
      Vec3 look = target.getLookAngle().multiply(1.0, 0.0, 1.0);
      look = look.lengthSqr() < 1.0E-4 ? new Vec3(1.0, 0.0, 0.0) : look.normalize();
      for (int attempt = 0; attempt < 12; attempt++) {
         double angle = Math.atan2(-look.z, -look.x) + (this.queen.getRandom().nextDouble() - 0.5) * 1.6;
         double radius = 3.0 + this.queen.getRandom().nextDouble() * 2.0;
         Vec3 found = this.queen.groundNear(level, target.position().add(Math.cos(angle) * radius, 0.0, Math.sin(angle) * radius));
         if (found != null) {
            return found;
         }
      }
      return null;
   }

   /// Dragon's breath: she inhales (her fire face), a wedge shows where it goes, then she breathes for two seconds;
   /// a cloud lingers where it ended.
   void breath(ServerLevel level) {
      int w = this.warn(30);
      if (this.t == 1) {
         this.queen.lookAt(this.target.position());
         this.queen.playMove("breath");
         this.sound(SoundEvents.ENDER_DRAGON_GROWL, 1.5F, 1.5F);
         Telegraph cone = this.attacks.cone(this.queen.position(), this.target.position(), 11.0F, 22.0F, BREATH, w, 40, 10,
            BossAttacks.Hit.of(this.damage(5, 6, 7)).atImpact(() -> this.sound(SoundEvents.ENDER_DRAGON_SHOOT, 2.0F, 0.8F)));
         this.live.add(cone);
      }
      if (this.t == w + 40 && !this.live.isEmpty()) {
         Telegraph cone = this.live.get(0);
         AreaEffectCloud cloud = new AreaEffectCloud(level, cone.b.x, cone.b.y, cone.b.z);
         cloud.setOwner(this.queen);
         cloud.setCustomParticle(PowerParticleOption.create(ParticleTypes.DRAGON_BREATH, 1.0F));
         cloud.setRadius(2.0F);
         cloud.setDuration(80);
         cloud.setRadiusPerTick(-0.01F);
         level.addFreshEntity(cloud);                          // just its look: what it does is the circle under it
         this.attacks.add(Telegraph.CIRCLE, BossAttacks.floor(level, cone.b), Vec3.ZERO, 2.0F, 0.0F, 2.5F, BREATH, 15, 80, 20,
            BossAttacks.Hit.of(this.damage(3, 3, 4)));
      }
      if (this.t >= w + 44) {
         this.live.clear();
         this.done(40, 140);
      }
   }

   /// Her pounce, as Galath's charge: she strips where she stands (`rape_prepare`) with her eyes on him, her lane is
   /// fixed and shown at [#POUNCE_LOCK], and at [#POUNCE_AT] she flies along it, through him and on. He is caught only
   /// when her body reaches his (the lane is just the warning); missed, she skids and stumbles, a long opening.
   static final int POUNCE_LOCK = 30;
   static final int POUNCE_AT = 52;
   static final double POUNCE_SPEED = 0.95;
   static final double POUNCE_OVERSHOOT = 6.0;
   static final double POUNCE_MAX = 18.0;
   int dashTicks;

   void pounce(ServerLevel level) {
      int lock = this.warn(POUNCE_LOCK);
      int w = this.warn(POUNCE_AT);
      if (this.t == 1) {
         this.caught = false;
         this.dashTicks = 0;
         this.queen.playMove("rape_prepare");
         this.sound(SoundEvents.ENDER_DRAGON_GROWL, 1.2F, 1.8F);
      }
      if (this.t == Math.round(22.0F / this.queen.moveSpeed())) {
         this.queen.voice("giggle", 1.0F);
      }
      if (this.t == Math.round(30.0F / this.queen.moveSpeed())) {   // her top is off (her animation flings it): bare for the rest of the fight
         this.queen.strip();
      }
      if (this.t <= lock) {
         this.queen.lookAt(this.target.position());
      }
      if (this.t == lock) {          // her lane, fixed now: through him and on
         this.dashFrom = this.queen.position();
         Vec3 flat = this.target.position().subtract(this.dashFrom).multiply(1.0, 0.0, 1.0);
         Vec3 dir = flat.lengthSqr() < 1.0E-4 ? new Vec3(0.0, 0.0, 1.0) : flat.normalize();
         this.dashTo = this.reach(level, this.dashFrom, dir, Math.min(POUNCE_MAX, flat.length() + POUNCE_OVERSHOOT));
         this.dashTicks = Math.max(1, (int)Math.ceil(this.dashTo.distanceTo(this.dashFrom) / POUNCE_SPEED));
         this.queen.lookAt(this.dashFrom.add(dir));
         this.sound(SoundEvents.ENDER_DRAGON_FLAP, 1.2F, 1.4F);
         this.attacks.line(this.dashFrom, this.dashTo, 0.9F, VOID, w - lock, BossAttacks.Hit.of(0.0F));
      }
      if (this.t <= w || this.dashFrom == null || this.dashTo == null) {
         return;
      }
      int dash = this.dashTicks;
      if (this.t == w + 1) {
         this.queen.playMove("rape_charge");
         this.sound(SoundEvents.ENDER_DRAGON_FLAP, 2.0F, 1.0F);
         this.sound(SoundEvents.BREEZE_WIND_CHARGE_BURST.value(), 1.0F, 0.8F);
      }
      if (this.t <= w + dash) {      // she flies along the lane, exactly
         double f = (this.t - w) / (double)dash;
         Vec3 at = this.dashFrom.add(this.dashTo.subtract(this.dashFrom).scale(f));
         this.queen.setPos(at.x, this.dashFrom.y, at.z);
         this.queen.setDeltaMovement(Vec3.ZERO);
         this.queen.needsSync = true;
         for (Player player : level.getEntitiesOfClass(Player.class, this.queen.getBoundingBox().inflate(0.45))) {
            if (player instanceof ServerPlayer serverPlayer && this.queen.pin(level, serverPlayer)) {
               this.caught = true;
               this.queen.playMove("");
               this.attacks.cancelAll();
               this.move = null;
               this.recover = 20;
               this.cooldown[Move.POUNCE.ordinal()] = 600;
               return;
            }
         }
      }
      if (this.t == w + dash + 1) {
         this.queen.playMove("pounce_miss");
         this.queen.voice("hmph", 1.0F);
      }
      if (this.t >= w + dash + 28) {
         this.done(30, this.phase() == 3 ? 260 : 360);
      }
   }

   /// How far she can dash from `from` along `dir`, up to `length`: she stops before a wall or a drop.
   Vec3 reach(ServerLevel level, Vec3 from, Vec3 dir, double length) {
      Vec3 last = from;
      for (double d = 0.5; d <= length; d += 0.5) {
         Vec3 at = from.add(dir.scale(d));
         if (this.queen.freeAt(level, at) == null || BossAttacks.floor(level, at.add(0.0, 0.5, 0.0)).y < from.y - 2.5) {
            break;
         }
         last = at;
      }
      return last;
   }

   // ---- phase 2 ----------------------------------------------------------------------------------------------------

   /// She rises, a shrinking circle marks where she will crash down (she lands exactly there), and a low shockwave runs
   /// out from it - jump it. Then she is stuck in the ground: the opening.
   void dive(ServerLevel level) {
      int rise = 22;
      int w = this.warn(34);
      if (this.t == 1) {
         this.queen.playMove("dive_rise");
         this.sound(SoundEvents.ENDER_DRAGON_FLAP, 2.0F, 0.8F);
      }
      if (this.t <= rise) {
         this.queen.setNoGravity(true);
         this.queen.setDeltaMovement(0.0, 0.45, 0.0);
         this.queen.needsSync = true;
      }
      if (this.t == rise) {
         this.landAt = BossAttacks.floor(level, this.target.position());
         this.attacks.circle(this.landAt, 2.6F, VOID, w, BossAttacks.Hit.of(this.damage(14, 16, 18)).then((p, tg) -> push(p, tg.a, 1.0, 0.4)));
         this.attacks.ring(this.landAt, 2.6F, 8.0F, 0.6F, TAIL, w + 4, BossAttacks.Hit.of(this.damage(7, 8, 9)).then((p, tg) -> push(p, tg.a, 0.7, 0.25))
            .atImpact(() -> {
               this.sound(SoundEvents.GENERIC_EXPLODE.value(), 1.6F, 0.7F);
               this.attacks.shake(this.landAt, 24.0F, 0.3F, 14);
            }));
      }
      if (this.t > rise && this.t < rise + w - 8) {                         // hangs above the mark
         Vec3 above = this.landAt.add(0.0, 7.0, 0.0);
         this.queen.flyTowards(above, 0.8);
         this.queen.lookAt(this.landAt);
      }
      if (this.t == rise + w - 8) {
         this.queen.playMove("dive_slam");
      }
      if (this.t >= rise + w - 8 && this.t <= rise + w) {                   // the crash, landing on the mark at impact
         double f = (this.t - (rise + w - 8)) / 8.0;
         Vec3 above = this.landAt.add(0.0, 7.0, 0.0);
         Vec3 at = above.add(this.landAt.subtract(above).scale(f * f));
         this.queen.setPos(at.x, at.y, at.z);
         this.queen.setDeltaMovement(Vec3.ZERO);
         this.queen.needsSync = true;
      }
      if (this.t == rise + w + 1) {
         this.queen.setNoGravity(false);
      }
      if (this.t >= rise + w + 60) {                                        // stuck: three seconds to hit her
         this.done(10, 200);
      }
   }

   /// Meteors: circles appear on him and round him one after another, each struck from the sky.
   void meteors(ServerLevel level) {
      int w = this.warn(32);
      if (this.t == 1) {
         this.queen.playMove("meteor_cast");
         this.sound(SoundEvents.EVOKER_PREPARE_ATTACK, 2.0F, 0.7F);
      }
      for (int i = 0; i < 5; i++) {
         if (this.t == 6 + i * 8) {
            Vec3 at = this.target.position();
            if (i > 0) {
               double a = this.queen.getRandom().nextDouble() * Math.PI * 2;
               double r = 1.5 + this.queen.getRandom().nextDouble() * 3.0;
               at = at.add(Math.cos(a) * r, 0.0, Math.sin(a) * r);
            }
            Vec3 spot = at;
            this.attacks.circle(spot, 2.2F, METEOR, w, BossAttacks.Hit.of(this.damage(9, 10, 12))
               .atImpact(() -> {
                  Vec3 floor = BossAttacks.floor(level, spot);
                  level.playSound(null, floor.x, floor.y, floor.z, SoundEvents.GENERIC_EXPLODE.value(), this.queen.getSoundSource(), 1.2F, 1.1F);
                  this.attacks.shake(floor, 12.0F, 0.12F, 6);
               }));
            this.attacks.beam(spot.add(0.0, 26.0, 0.0), BossAttacks.floor(level, spot).add(0.0, 0.1, 0.0), 0.35F, METEOR, w,
               BossAttacks.Hit.of(0.0F).piercing());                       // the meteor's streak, drawn as it falls
         }
      }
      if (this.t >= 6 + 4 * 8 + w + 4) {
         this.done(30, 220);
      }
   }

   /// She flies to an end crystal and its beam shields her: hits only clank off. Break the crystal and she falls
   /// out of the sky, stunned - the biggest opening of the fight. While linked she calls meteors.
   void crystalLink(ServerLevel level) {
      if (this.t == 1) {
         this.crystal = this.nearestCrystal(level);
         if (this.crystal == null) {
            this.done(5, 200);
            return;
         }
         this.queen.playMove("crystal_hover");
         this.queen.announce(level, "amalyth.boss.crystal");
         this.sound(SoundEvents.BEACON_POWER_SELECT, 2.0F, 0.8F);
      }
      if (this.crystal == null) {
         return;
      }
      if (!this.crystal.isAlive()) {                         // broken: she falls
         this.crystal = null;
         this.queen.shielded = false;
         this.queen.setNoGravity(false);
         this.sound(SoundEvents.ENDER_DRAGON_HURT, 3.0F, 0.7F);
         this.attacks.shake(this.queen.position(), 24.0F, 0.25F, 12);
         this.queen.stagger(100);
         this.move = null;
         this.cooldown[Move.CRYSTAL.ordinal()] = 600;
         return;
      }
      this.queen.shielded = true;
      this.crystal.setBeamTarget(this.queen.blockPosition().above());
      Vec3 hover = this.crystal.position().add(0.0, 5.0, 0.0).add(this.target.position().subtract(this.crystal.position()).multiply(1.0, 0.0, 1.0).normalize().scale(4.0));
      this.queen.flyTowards(hover, 0.6);
      this.queen.lookAt(this.target.position());
      if (this.t % 50 == 25) {
         int w = this.warn(30);
         Vec3 spot = this.target.position();
         this.attacks.circle(spot, 2.2F, METEOR, w, BossAttacks.Hit.of(this.damage(9, 10, 12)).atImpact(() -> {
            Vec3 floor = BossAttacks.floor(level, spot);
            level.playSound(null, floor.x, floor.y, floor.z, SoundEvents.GENERIC_EXPLODE.value(), this.queen.getSoundSource(), 1.2F, 1.1F);
         }));
         this.attacks.beam(spot.add(0.0, 26.0, 0.0), BossAttacks.floor(level, spot).add(0.0, 0.1, 0.0), 0.35F, METEOR, w, BossAttacks.Hit.of(0.0F).piercing());
      }
      if (this.t >= 300) {                                   // she tires of it and lands
         this.crystal.setBeamTarget(null);
         this.crystal = null;
         this.queen.shielded = false;
         this.done(40, 500);
      }
   }

   EndCrystal nearestCrystal(ServerLevel level) {
      EndCrystal best = null;
      double distance = 40.0 * 40.0;
      for (EndCrystal c : level.getEntitiesOfClass(EndCrystal.class, this.queen.getBoundingBox().inflate(40.0))) {
         if (c.distanceToSqr(this.queen) < distance) {
            distance = c.distanceToSqr(this.queen);
            best = c;
         }
      }
      return best;
   }

   // ---- phase 3 ----------------------------------------------------------------------------------------------------

   /// She slams the ground: glowing cracks run out from her, one towards him and two to his sides, and erupt.
   void cracks(ServerLevel level) {
      int w = this.warn(28);
      if (this.t == 1) {
         this.queen.lookAt(this.target.position());
         this.queen.playMove("crack_slam");
      }
      if (this.t == 6) {
         Vec3 from = this.queen.position();
         Vec3 dir = this.target.position().subtract(from).multiply(1.0, 0.0, 1.0).normalize();
         for (double turn : new double[]{0.0, -0.5, 0.5}) {
            Vec3 d = dir.yRot((float)turn);
            Vec3 to = from.add(d.scale(15.0));
            this.attacks.line(from, to, 0.85F, VOID, w, BossAttacks.Hit.of(this.damage(10, 11, 12)).then((p, tg) -> p.push(0.0, 0.55, 0.0)));   // the blast: client.renderer.AmalythVfx#impactLine
         }
         this.sound(SoundEvents.WARDEN_SONIC_CHARGE, 1.5F, 1.2F);
         this.attacks.shake(this.queen.position(), 14.0F, 0.15F, 8);
      }
      if (this.t == 6 + w) {
         this.sound(SoundEvents.GENERIC_EXPLODE.value(), 1.4F, 0.9F);
         this.attacks.shake(this.queen.position(), 20.0F, 0.2F, 10);
      }
      if (this.t >= 6 + w + 8) {
         this.done(35, 160);
      }
   }

   /// Her gold chains: a lane shows where they will fly; caught, he is hauled to her and slowed, and she follows with
   /// her claws.
   void snare(ServerLevel level) {
      int w = this.warn(22);
      if (this.t == 1) {
         this.queen.lookAt(this.target.position());
         this.queen.playMove("chain_cast");
         Vec3 from = this.queen.position();
         Vec3 dir = this.target.position().subtract(from).multiply(1.0, 0.0, 1.0).normalize();
         this.attacks.line(from, from.add(dir.scale(12.0)), 0.75F, GOLD, w, BossAttacks.Hit.of(this.damage(4, 5, 6)).then((p, tg) -> {
            Vec3 pull = this.queen.position().subtract(p.position()).multiply(1.0, 0.0, 1.0);
            p.setDeltaMovement(pull.scale(0.22).add(0.0, 0.25, 0.0));
            p.needsSync = true;
            p.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, 50, 2));
            this.snared = 40;
         }).atImpact(() -> this.sound(SoundEvents.CHAIN_BREAK, 2.0F, 0.6F)));
         this.sound(SoundEvents.CHAIN_PLACE, 2.0F, 0.8F);
      }
      if (this.t >= w + 14) {
         boolean hit = this.snared > 0;
         this.done(hit ? 4 : 30, 220);
         if (hit) {
            this.last = null;
            this.start(Move.CLAW);
         }
      }
   }

   /// A sweep of breath: three wedges one after another, turning across in front of her.
   void breathSweep(ServerLevel level) {
      int w = this.warn(24);
      if (this.t == 1) {
         this.queen.playMove("breath");
         this.sound(SoundEvents.ENDER_DRAGON_GROWL, 1.5F, 1.3F);
         this.dashFrom = this.target.position().subtract(this.queen.position()).multiply(1.0, 0.0, 1.0).normalize();
      }
      for (int i = 0; i < 3; i++) {
         if (this.t == 1) {                               // the whole sweep shows at once, each wedge burning in turn
            Vec3 dir = this.dashFrom.yRot((float)Math.toRadians(-40 + i * 40));
            this.attacks.cone(this.queen.position(), this.queen.position().add(dir.scale(10.0)), 10.0F, 20.0F, BREATH, w + i * 12, 12, 6,
               BossAttacks.Hit.of(this.damage(5, 6, 7)).atImpact(() -> this.sound(SoundEvents.ENDER_DRAGON_SHOOT, 1.5F, 0.9F)));
         }
      }
      if (this.t >= 1 + 24 + w + 14) {
         this.done(40, 200);
      }
   }
}
