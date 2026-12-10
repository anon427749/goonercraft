package com.goonercraft.porttest;

import com.goonercraft.Main;
import com.goonercraft.boss.BossAttacks;
import com.goonercraft.boss.Telegraph;
import com.goonercraft.entity.AmalythEntity;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.AreaEffectCloud;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;

/// Dev-only check of Amalyth's boss fight (`/portshots fight`, `tools/run_client.ps1 -Shots fight`). The player is in
/// survival (resistance III so nothing kills him), one fresh wild Amalyth per case.
///
/// Every move runs twice:
/// - `<move>_still`: he stands still where she aims - the move must hit him (or catch him, for the pounce);
/// - `<move>_dodge`: he reads only the warnings ([BossAttacks#live]): 6 ticks after a warning shows he starts to move out
///   of its shape at sprint speed, and jumps a low shockwave - the move must not hit him.
/// In every case all damage he takes must come from one of her telegraphs, at its impact, inside its shape
/// ([BossAttacks#LOG]); anything else is logged as `OTHER` and fails the case. Each hit is logged with its damage.
/// Then the fight itself: `phases` (roars at 70 % and 35 %), `stagger` (40 damage quickly), `crystal` (her shield,
/// broken by breaking the crystal), `knockout` and `reset` (back only to the top of her phase).
/// One `PORTSHOT fight case=<name> ... OK|FAIL` line per case, a screenshot of each move mid warning
/// (`portshot_amalyth_<move>.png`).
final class AmalythFightCheck {
   private static final String TAG = "PORTSHOT fight";
   /// move, distance he stands from her, whether it needs phase 2+, how long the case runs (ticks)
   private static final Object[][] MOVES = {
      {"claw", 2.5, 1, 110}, {"tail_sweep", 2.5, 1, 80}, {"void_step", 6.0, 1, 80}, {"breath", 6.0, 1, 120}, {"pounce", 8.0, 1, 110},
      {"dive", 6.0, 2, 160}, {"meteors", 6.0, 2, 140}, {"cracks", 6.0, 3, 90}, {"snare", 7.0, 3, 80}, {"sweep", 6.0, 3, 110}};
   private static final double SPRINT = 0.28;
   private static final int REACTION = 6;

   private final Vec3 home;
   private final List<String> cases = new ArrayList<>();
   private final List<Integer> lengths = new ArrayList<>();
   private int index = -1;
   private int ticks;
   private volatile int girlId = -1;
   private int failures;
   // what the case saw (server side)
   private volatile int hits;
   private volatile float maxHit;
   private volatile int other;
   private volatile boolean caught;
   private volatile int maxPhase;
   private volatile boolean staggered;
   private volatile boolean shielded;
   private volatile String lastState = "";
   private volatile boolean jumping;
   /// Low shockwaves that hit the dodging (frozen) test player, and whether each would miss a body at mid-jump height.
   private volatile int jumped;
   private volatile boolean jumpable = true;

   AmalythFightCheck(Vec3 home) {
      this.home = home;
      for (Object[] m : MOVES) {
         for (String run : new String[]{"still", "dodge"}) {
            this.cases.add(m[0] + "_" + run);
            this.lengths.add((Integer)m[3]);
         }
      }
      for (Object[] c : new Object[][]{{"phases", 260}, {"stagger", 100}, {"crystal", 260}, {"knockout", 100}, {"reset", 300}}) {
         this.cases.add((String)c[0]);
         this.lengths.add((Integer)c[1]);
      }
      BossAttacks.LOG = line -> {
         Main.LOGGER.info(TAG + " hit " + line);
         java.util.regex.Matcher m = java.util.regex.Pattern.compile("damage=([0-9.]+)").matcher(line);
         java.util.regex.Matcher low = java.util.regex.Pattern.compile("shape=1 .*height=(0[.][0-9]|1[.][0-5])").matcher(line);
         if (low.find() && this.cases.get(this.index).endsWith("_dodge")) {
            this.jumped++;                                  // a low shockwave: the test player can't jump (frozen), see #jumpable
         } else if (m.find() && Float.parseFloat(m.group(1)) > 0.0F) {      // a push without damage (her roar) is no hit
            this.hits++;
            this.maxHit = Math.max(this.maxHit, Float.parseFloat(m.group(1)));
         }
      };
      NeoForge.EVENT_BUS.register(this);
   }

   /// SERVER: any damage to the player that is not one of her telegraph hits.
   @SubscribeEvent
   public void onDamage(LivingIncomingDamageEvent event) {
      if (event.getEntity() instanceof ServerPlayer && this.girlId >= 0 && !BossAttacks.hitting) {
         this.other++;
         Main.LOGGER.info(TAG + " OTHER damage " + event.getSource().getMsgId() + " amount=" + event.getAmount());
      }
   }

   static Object[] move(String name) {
      for (Object[] m : MOVES) {
         if (name.startsWith((String)m[0] + "_")) {
            return m;
         }
      }
      return null;
   }

   /// One client tick; true when every case is done.
   boolean tick(Minecraft mc) {
      if (this.index < 0 || this.ticks >= this.lengths.get(this.index)) {
         if (this.index >= 0) {
            this.report();
         }
         if (++this.index >= this.cases.size()) {
            if (mc.gui.hud.isHidden()) {
               mc.gui.hud.toggle();
            }
            this.command("gamemode creative @p");
            this.command("effect clear @p");
            this.server(this::discard);
            this.server(level -> Main.LOGGER.info(TAG + " summary cases=" + this.cases.size() + " failed=" + this.failures));
            BossAttacks.LOG = null;
            NeoForge.EVENT_BUS.unregister(this);
            return true;
         }
         this.ticks = 0;
         this.begin();
         return false;
      }

      this.ticks++;
      if (!mc.gui.hud.isHidden()) {
         mc.gui.hud.toggle();
      }
      String name = this.cases.get(this.index);
      Entity girl = this.girlId < 0 ? null : mc.level.getEntity(this.girlId);
      if (girl != null) {                     // look at her, a little down so the ground warnings show
         Vec3 eye = mc.player.getEyePosition();
         double dx = girl.getX() - eye.x, dz = girl.getZ() - eye.z, dy = girl.getY() - eye.y;
         mc.player.setYRot((float)(Mth.atan2(dz, dx) * (180.0 / Math.PI)) - 90.0F);
         mc.player.setXRot((float)(-(Mth.atan2(dy, Math.sqrt(dx * dx + dz * dz)) * (180.0 / Math.PI))) + 12.0F);
         mc.player.yHeadRot = mc.player.getYRot();
      }

      this.server(this::watch);
      Object[] move = move(name);
      if (move != null && this.ticks == 30) {
         this.server(level -> {
            if (level.getEntity(this.girlId) instanceof AmalythEntity amalyth) {
               amalyth.castForTest((String)move[0], level.getServer().getPlayerList().getPlayers().get(0));
            }
         });
      }
      if (girl instanceof AmalythEntity seen && (this.ticks == 34 || this.ticks == 48 || this.ticks == 70)) {    // which animation plays
         com.goonercraft.entity.anim.GirlAnimationController.PortAnimation playing = seen.actionController == null ? null
            : seen.actionController.getCurrentAnimation();
         Main.LOGGER.info(TAG + " anim case=" + name + " tick=" + this.ticks + " move=" + seen.getEntityData().get(AmalythEntity.MOVE)
            + " action=" + seen.getCurrentAction() + " playing=" + (playing == null ? "none" : playing.animationName));
      }
      if (move != null && name.endsWith("_still") && this.ticks == 48) {
         this.shot(mc, (String)move[0]);
      }
      if (move != null && name.endsWith("_dodge") && this.ticks > 30) {
         this.server(this::dodge);
      }

      switch (name) {
         case "phases" -> {
            if (this.ticks == 60) {
               this.server(level -> this.setHealth(level, 340.0F));
            } else if (this.ticks == 150) {
               this.server(level -> this.setHealth(level, 170.0F));
            } else if (this.ticks == 70) {
               this.shot(mc, "roar");
            }
         }
         case "stagger" -> {
            if (this.ticks == 40 || this.ticks == 52 || this.ticks == 64) {      // three hard blows, past her hurt pause
               this.server(level -> {
                  ServerPlayer player = level.getServer().getPlayerList().getPlayers().get(0);
                  if (level.getEntity(this.girlId) instanceof AmalythEntity amalyth) {
                     amalyth.hurtServer(level, level.damageSources().playerAttack(player), 18.0F);
                  }
               });
            } else if (this.ticks == 70) {
               this.shot(mc, "stagger");
            }
         }
         case "crystal" -> {
            if (this.ticks == 5) {
               this.server(level -> {
                  this.setHealth(level, 300.0F);
                  EndCrystal crystal = new EndCrystal(level, this.home.x + 6.0, this.home.y + 2.0, this.home.z - 10.0);
                  crystal.setShowBottom(false);
                  level.addFreshEntity(crystal);
               });
            } else if (this.ticks == 40) {
               this.server(level -> {
                  if (level.getEntity(this.girlId) instanceof AmalythEntity amalyth) {
                     amalyth.castForTest("crystal", level.getServer().getPlayerList().getPlayers().get(0));
                  }
               });
            } else if (this.ticks == 120) {
               this.shot(mc, "crystal");
            } else if (this.ticks == 160) {          // break the crystal: she must fall, stunned
               this.server(level -> {
                  for (EndCrystal crystal : level.getEntitiesOfClass(EndCrystal.class, new net.minecraft.world.phys.AABB(this.home, this.home).inflate(40.0))) {
                     crystal.discard();
                  }
               });
            }
         }
         case "knockout" -> {
            if (this.ticks == 40) {
               this.server(level -> {
                  ServerPlayer player = level.getServer().getPlayerList().getPlayers().get(0);
                  if (level.getEntity(this.girlId) instanceof AmalythEntity amalyth) {
                     amalyth.setHealth(10.0F);
                     amalyth.hurtServer(level, level.damageSources().playerAttack(player), 20.0F);
                  }
               });
            } else if (this.ticks == 90) {
               this.shot(mc, "knockout");
            }
         }
         case "reset" -> {
            if (this.ticks == 30) {
               this.server(level -> this.setHealth(level, 300.0F));
            } else if (this.ticks == 60) {
               this.command("gamemode creative @p");
            }
         }
         default -> {
         }
      }
      return false;
   }

   private void shot(Minecraft mc, String name) {
      Screenshot.grab(mc.gameDirectory, "portshot_amalyth_" + name + ".png", mc.gameRenderer.mainRenderTarget(), 1, message -> {
      });
   }

   private void begin() {
      String name = this.cases.get(this.index);
      Object[] move = move(name);
      double distance = move == null ? 8.0 : (Double)move[1];
      int phase = move == null ? 1 : (Integer)move[2];
      Vec3 at = this.home.add(0.0, 0.0, -distance);
      this.hits = 0;
      this.maxHit = 0.0F;
      this.other = 0;
      this.caught = false;
      this.maxPhase = 0;
      this.staggered = false;
      this.shielded = false;
      this.jumping = false;
      this.jumped = 0;
      this.jumpable = true;
      this.command("gamemode survival @p");
      this.command("effect give @p minecraft:resistance 60 2 true");
      this.command("effect give @p minecraft:regeneration 60 4 true");
      this.command("effect give @p minecraft:instant_health 1 4 true");
      this.command(String.format(Locale.ROOT, "tp @p %.3f %.3f %.3f 180 0", this.home.x, this.home.y, this.home.z));
      this.server(level -> {
         this.discard(level);
         for (AmalythEntity stray : level.getEntitiesOfClass(AmalythEntity.class, net.minecraft.world.phys.AABB.ofSize(this.home, 256.0, 1024.0, 256.0))) {
            stray.discard();   // left over from tests by hand: she would fight him too
         }

         AmalythEntity girl = new AmalythEntity(level);
         girl.snapTo(at.x, at.y, at.z, 0.0F, 0.0F);
         level.addFreshEntity(girl);
         this.girlId = girl.getId();
         girl.testNoPounce = move == null;
         if (phase >= 2) {
            girl.setHealth(phase == 3 ? 160.0F : 320.0F);      // the phase starts (its roar is over before the cast)
         }
      });
   }

   /// SERVER: what she does this tick.
   private void watch(ServerLevel level) {
      if (!(level.getEntity(this.girlId) instanceof AmalythEntity girl)) {
         return;
      }
      this.maxPhase = Math.max(this.maxPhase, girl.bossPhase());
      String state = girl.bossState();
      this.lastState = state;
      this.staggered |= !state.contains("stagger=0");
      this.shielded |= state.contains("shielded=true");
      this.caught |= girl.step() != null;
   }

   /// SERVER: the dodging player: out of every shape he has seen for REACTION ticks, at sprint speed; a low shockwave
   /// he jumps.
   private void dodge(ServerLevel level) {
      if (!(level.getEntity(this.girlId) instanceof AmalythEntity girl)) {
         return;
      }
      ServerPlayer player = level.getServer().getPlayerList().getPlayers().get(0);
      long now = level.getGameTime();
      Vec3 pos = player.position();
      List<Telegraph> threats = new ArrayList<>();
      boolean jump = false;
      for (Telegraph t : girl.bossAttacks().live()) {
         if (now - t.start < REACTION || now > t.end()) {
            continue;
         }
         boolean low = t.shape == Telegraph.RING && t.height <= 1.5;
         if (low) {                                     // a low shockwave: a jump must clear it (feet 0.9 up, mid jump)
            if (t.contains(player.getBoundingBox()) && t.contains(player.getBoundingBox().move(0.0, 0.9, 0.0))) {
               this.jumpable = false;
            }
            continue;
         }
         threats.add(t);
      }
      double floor = this.home.y;
      double y = pos.y;                                   // his jumps are his own (client side, in tick)
      Vec3 best = pos;
      int bestSteps = Integer.MAX_VALUE;
      if (threats.stream().anyMatch(t -> t.contains(player.getBoundingBox().inflate(0.4)))) {
         for (int d = 0; d < 16; d++) {                // the quickest way out of every shape he can see
            double a = Math.PI * 2 * d / 16;
            Vec3 dir = new Vec3(Math.cos(a), 0.0, Math.sin(a));
            for (int k = 1; k <= 40 && k < bestSteps; k++) {
               Vec3 at = pos.add(dir.scale(SPRINT * k));
               net.minecraft.world.phys.AABB box = player.getBoundingBox().move(at.subtract(pos)).inflate(0.4);
               if (threats.stream().noneMatch(t -> t.contains(box))) {
                  bestSteps = k;
                  best = pos.add(dir.scale(SPRINT));
                  break;
               }
            }
         }
      }
      if (best != pos) {
         if (bestSteps > 0 && this.ticks % 5 == 0) {
            Main.LOGGER.info(String.format(Locale.ROOT, "%s dodge steps=%d at=%.2f,%.2f", TAG, bestSteps, pos.x, pos.z));
         }
         this.command(level, String.format(Locale.ROOT, "tp @p %.3f %.3f %.3f", best.x, y, best.z));
      }
   }

   private void report() {
      String name = this.cases.get(this.index);
      int hits = this.hits;
      int jumped = this.jumped;
      boolean jumpable = this.jumpable;
      float maxHit = this.maxHit;
      int other = this.other;
      boolean caught = this.caught;
      int maxPhase = this.maxPhase;
      boolean staggered = this.staggered;
      boolean shielded = this.shielded;
      String state = this.lastState;
      this.server(level -> {
         AmalythEntity girl = level.getEntity(this.girlId) instanceof AmalythEntity amalyth ? amalyth : null;
         float health = girl == null ? -1.0F : girl.getHealth();
         int phase = girl == null ? -1 : girl.bossPhase();
         boolean knocked = girl != null && girl.isKnockedOut();
         Object[] move = move(name);
         boolean ok;
         if (move != null) {
            String m = (String)move[0];
            boolean still = name.endsWith("_still");
            boolean expectsHit = !m.equals("void_step");
            ok = other == 0 && maxHit <= BossAttacks.MAX_DAMAGE;
            if (m.equals("pounce")) {
               ok &= still ? caught : !caught;
            } else if (still) {
               ok &= !expectsHit || hits > 0;
            } else {
               ok &= hits == 0 && jumpable;
            }
         } else {
            ok = switch (name) {
               case "phases" -> maxPhase >= 3;
               case "stagger" -> staggered;
               case "crystal" -> shielded && staggered;
               case "knockout" -> knocked && girl.isAlive();
               case "reset" -> phase == 0 && health >= 349.0F && health <= 351.0F;      // the top of phase 2 (70 % of 500)
               default -> false;
            };
         }
         if (!ok) {
            this.failures++;
         }
         Main.LOGGER.info(String.format(Locale.ROOT, "%s case=%s jumped=%d jumpable=%s hits=%d maxHit=%.1f other=%d caught=%s maxPhase=%d staggered=%s shielded=%s health=%.0f phase=%d knocked=%s state=[%s] %s",
            TAG, name, jumped, jumpable, hits, maxHit, other, caught, maxPhase, staggered, shielded, health, phase, knocked, state, ok ? "OK" : "FAIL"));
      });
   }

   private void setHealth(ServerLevel level, float health) {
      if (level.getEntity(this.girlId) instanceof AmalythEntity girl) {
         girl.setHealth(health);
      }
   }

   private void discard(ServerLevel level) {
      Entity girl = this.girlId < 0 ? null : level.getEntity(this.girlId);
      if (girl != null) {
         girl.discard();
      }
      this.girlId = -1;
      for (Entity entity : level.getEntitiesOfClass(Entity.class, new net.minecraft.world.phys.AABB(this.home, this.home).inflate(40.0),
         entity -> entity instanceof AreaEffectCloud || entity instanceof EndCrystal || entity instanceof com.goonercraft.entity.EnergyBallEntity
            || entity instanceof net.minecraft.world.entity.monster.skeleton.WitherSkeleton)) {
         entity.discard();
      }
   }

   private void server(java.util.function.Consumer<ServerLevel> task) {
      Minecraft mc = Minecraft.getInstance();
      IntegratedServer server = mc.getSingleplayerServer();
      net.minecraft.resources.ResourceKey<net.minecraft.world.level.Level> dimension = mc.level.dimension();
      server.execute(() -> task.accept(server.getLevel(dimension)));
   }

   private void command(String command) {
      IntegratedServer server = Minecraft.getInstance().getSingleplayerServer();
      server.execute(() -> server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), command));
   }

   private void command(ServerLevel level, String command) {
      level.getServer().getCommands().performPrefixedCommand(level.getServer().createCommandSourceStack(), command);
   }
}
