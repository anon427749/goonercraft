package com.goonercraft.porttest;

import com.goonercraft.Main;
import com.goonercraft.entity.Action;
import com.goonercraft.entity.GalathEntity;
import com.goonercraft.save.GalathOwnersData;
import java.util.Locale;
import java.util.UUID;
import java.util.function.Consumer;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

/// Dev-only check of riding a bound Galath (`/portshots galathride`, `tools/run_client.ps1 -Shots galathride`): she flies
/// as Amalyth does (entity.RiddenFlight), high in the sky over a platform:
/// - `mount`: her menu's ride puts him on her back, in her controlled flight;
/// - `fly`: W with the camera south and a little up: she goes south and climbs, at a steady speed (no surge on each
///   wing beat: `jerk` is the largest change of speed from one tick to the next while cruising);
/// - `wings`: her wing tip moves while she flies (her flight animation plays);
/// - `boost`: a boost kicks her fast and she carries it, capped;
/// - `glide`: keys let go, she slows down smoothly instead of stopping dead;
/// - `dismount`: Shift: he is off her back, dropping (no slow falling);
/// - `follow`: he walks off, she flies along beside him; `land`: he stands still, she lands by him; `walks_along`: he
///   walks, she follows on foot; `flies_along`: he sprints, she takes off and flies along.
/// One `PORTSHOT galathride case=<name> ... OK|FAIL` line per case and screenshots `portshot_galath_ride_*.png`.
final class GalathRideCheck {
   private static final String TAG = "PORTSHOT galathride";

   private final Vec3 home;
   private int t = -1;
   private int failures;
   private int cases;
   private volatile UUID girlUuid;
   private volatile int girlId = -1;
   private volatile Vec3 mark = Vec3.ZERO;
   private volatile double maxSpeed;
   private volatile double lastSpeed = -1.0;
   private volatile double jerk;
   private volatile net.minecraft.world.entity.LivingEntity foe;
   private double wingMin = Double.MAX_VALUE;
   private double wingMax = -Double.MAX_VALUE;
   private boolean hudWasHidden;

   GalathRideCheck(Vec3 home) {
      this.home = new Vec3(home.x, 200.0, home.z);
   }

   /// One client tick; true when the check is done.
   boolean tick(Minecraft mc) {
      this.t++;
      int t = this.t;
      if (t == 0) {
         this.setup();
      }

      if (t == 30) {
         mc.options.setCameraType(CameraType.THIRD_PERSON_BACK);
         this.hudWasHidden = mc.gui.hud.isHidden();
         if (this.hudWasHidden) {
            mc.gui.hud.toggle();
         }

         this.look(mc, 0.0F, 0.0F);
         if (mc.level.getEntity(this.girlId) instanceof GalathEntity galath) {
            galath.doAction("ride", mc.player.getUUID());
         }

         this.server(level -> this.mark = this.girl(level).position());
      }

      if (t == 50) {
         this.server(level -> {
            GalathEntity girl = this.girl(level);
            ServerPlayer player = this.player(level);
            this.log("mount", player.getVehicle() == girl && girl.getCurrentAction() == Action.CONTROLLED_FLIGHT,
               String.format(Locale.ROOT, "vehicle=%s action=%s", player.getVehicle() == girl, girl.getCurrentAction()));
            this.mark = girl.position();
         });
      }

      // fly: south (+Z), camera a little up; jerk measured once she is up to speed
      if (t >= 51 && t < 100) {
         this.look(mc, 0.0F, -10.0F);
         mc.options.keyUp.setDown(true);
         this.sample(t >= 70);
         if (mc.level.getEntity(this.girlId) instanceof GalathEntity galath) {
            double y = galath.getCachedBoneOffset("wingLV13").subtract(galath.getCachedBoneOffset("torso")).length();   // the tip against her torso: the flap, not her lean
            this.wingMin = Math.min(this.wingMin, y);
            this.wingMax = Math.max(this.wingMax, y);
         }
      }

      if (t == 60) {   // frames of her flight from behind (DevBridge#onRenderFrame)
         DevBridge.recordIndex = 0;
         DevBridge.recordFrame = 0;
         DevBridge.recordEvery = 4;
         DevBridge.recordLeft = 24;
         DevBridge.recordName = "galath_fly";
      }

      if (t == 80) {
         this.shot(mc, "fly");
      }

      if (t == 85) {
         mc.options.setCameraType(CameraType.FIRST_PERSON);
      }

      if (t == 90) {
         this.shot(mc, "first_person");
         mc.options.setCameraType(CameraType.THIRD_PERSON_BACK);
      }

      if (t == 100) {
         double wings = this.wingMax - this.wingMin;
         this.log("wings", wings > 0.2, String.format(Locale.ROOT, "tipRange=%.2f", wings));
         this.server(level -> {
            Vec3 moved = this.girl(level).position().subtract(this.mark);
            double speed = this.girl(level).getDeltaMovement().length();
            this.log("fly", moved.z > 15.0 && moved.y > 0.5 && this.jerk < 0.08 && speed > 0.5 && speed < 0.75,
               String.format(Locale.ROOT, "moved=%.1f,%.1f,%.1f speed=%.2f jerk=%.3f", moved.x, moved.y, moved.z, speed, this.jerk));
         });
      }

      // boost: what the Space key does on her back (PortFamilyBClient: a flight HUD charge, her boost action)
      if (t == 102) {
         if (mc.level.getEntity(this.girlId) instanceof GalathEntity galath) {
            galath.setCurrentAction(Action.BOOST);
         }
      }

      if (t >= 102 && t < 150) {
         mc.options.keyUp.setDown(true);
         this.sample(false);
      }

      if (t == 118) {
         this.shot(mc, "boost");
      }

      if (t == 150) {
         this.server(level -> this.log("boost", this.maxSpeed > 1.5 && this.maxSpeed <= 2.61,
            String.format(Locale.ROOT, "maxSpeed=%.2f", this.maxSpeed)));
      }

      // glide: keys off, she slows down over a second or two
      if (t == 151) {
         mc.options.keyUp.setDown(false);
         this.server(level -> this.mark = new Vec3(this.girl(level).getDeltaMovement().length(), 0.0, 0.0));
      }

      if (t == 156) {
         this.server(level -> {
            double before = this.mark.x;
            double now = this.girl(level).getDeltaMovement().length();
            this.log("glide", now < before && now > before * 0.4, String.format(Locale.ROOT, "speed=%.2f->%.2f", before, now));
         });
      }

      if (t == 157) {   // back over the platform, 3 up, to get off there
         this.server(level -> {
            GalathEntity girl = this.girl(level);
            girl.teleportTo(this.home.x, this.home.y + 3.0, this.home.z);
            girl.setDeltaMovement(Vec3.ZERO);
         });
      }

      if (t >= 160 && t < 166) {
         mc.options.keyShift.setDown(true);
      }

      if (t == 166) {
         mc.options.keyShift.setDown(false);
      }

      if (t == 170) {
         this.server(level -> {
            ServerPlayer player = this.player(level);
            boolean slow = player.hasEffect(net.minecraft.world.effect.MobEffects.SLOW_FALLING);
            this.log("dismount", !player.isPassenger() && !slow, "passenger=" + player.isPassenger() + " slowFalling=" + slow);
            this.mark = player.position();
         });
      }

      // she follows him in the air: he walks off east, she comes along beside him
      if (t >= 175 && t < 260) {
         this.look(mc, -90.0F, 0.0F);
         mc.options.keyUp.setDown(t >= 200);
      }

      if (t == 240) {
         this.shot(mc, "follow");
      }

      if (t == 260) {
         mc.options.keyUp.setDown(false);
         this.server(level -> {
            GalathEntity girl = this.girl(level);
            ServerPlayer player = this.player(level);
            double dist = girl.distanceTo(player);
            this.log("follow", dist < 5.0 && !girl.onGround() && player.position().distanceTo(this.mark) > 8.0,
               String.format(Locale.ROOT, "dist=%.1f air=%s action=%s walked=%.1f", dist, !girl.onGround(), girl.getCurrentAction(), player.position().distanceTo(this.mark)));
         });
      }

      // he stands still: she lands next to him
      if (t == 400) {
         this.server(level -> {
            GalathEntity girl = this.girl(level);
            this.log("land", girl.onGround() && girl.distanceTo(this.player(level)) < 5.0,
               String.format(Locale.ROOT, "ground=%s dist=%.1f action=%s", girl.onGround(), girl.distanceTo(this.player(level)), girl.getCurrentAction()));
         });
         this.shot(mc, "landed");
      }

      // he walks back west: she follows on foot, in his area
      if (t >= 405 && t < 470) {
         this.look(mc, 90.0F, 0.0F);
         mc.options.keyUp.setDown(true);
      }

      if (t == 470) {
         this.server(level -> {
            GalathEntity girl = this.girl(level);
            double dist = girl.distanceTo(this.player(level));
            this.log("walks_along", girl.onGround() && dist < 10.0, String.format(Locale.ROOT, "ground=%s dist=%.1f", girl.onGround(), dist));
         });
         this.shot(mc, "walks_along");
      }

      // he sprints on: she takes off and flies along
      if (t >= 470 && t < 515) {
         this.look(mc, 90.0F, 0.0F);
         mc.options.keyUp.setDown(true);
         mc.options.keySprint.setDown(true);
      }

      if (t == 512) {
         this.server(level -> {
            GalathEntity girl = this.girl(level);
            double dist = girl.distanceTo(this.player(level));
            this.log("flies_along", !girl.onGround() && dist < 12.0, String.format(Locale.ROOT, "air=%s dist=%.1f action=%s", !girl.onGround(), dist, girl.getCurrentAction()));
         });
         this.shot(mc, "flies_along");
      }

      if (t == 515) {
         mc.options.keyUp.setDown(false);
         mc.options.keySprint.setDown(false);
      }

      // a hostile mob near him: she fights it, and her attacks hurt it
      if (t == 530) {
         this.server(level -> {
            ServerPlayer player = this.player(level);
            net.minecraft.world.entity.monster.zombie.Husk husk = new net.minecraft.world.entity.monster.zombie.Husk(net.minecraft.world.entity.EntityTypes.HUSK, level);
            husk.snapTo(player.getX() + 5.0, player.getY(), player.getZ(), 0.0F, 0.0F);
            level.addFreshEntity(husk);
            this.foe = husk;
         });
      }

      if (t == 700) {
         this.server(level -> {
            var foe = this.foe;
            boolean hurt = foe == null || !foe.isAlive() || foe.getHealth() < foe.getMaxHealth();
            this.log("fights_mobs", hurt && !this.player(level).isDeadOrDying(), String.format(Locale.ROOT, "foeHealth=%s target=%s",
               foe == null ? "-" : String.format(Locale.ROOT, "%.1f", foe.getHealth()), this.girl(level).getTargetEntity()));
            if (foe != null) {
               foe.discard();
            }
         });
         this.shot(mc, "fight");
      }

      if (t == 720) {
         if (mc.gui.hud.isHidden() != this.hudWasHidden) {
            mc.gui.hud.toggle();
         }

         this.server(level -> {
            GalathEntity girl = this.girl(level);
            if (girl != null) {
               girl.discard();
            }

            GalathOwnersData.removeOwner(this.player(level).getUUID());
            Main.LOGGER.info(TAG + " summary cases=" + this.cases + " failed=" + this.failures);
         });
         return true;
      }

      return false;
   }

   /// A stone platform at y 199 under open sky, him in creative, a bound Galath (summoned by her coin) 3 blocks north.
   private void setup() {
      BlockPos h = BlockPos.containing(this.home);
      this.command(String.format(Locale.ROOT, "fill %d %d %d %d %d %d stone", h.getX() - 20, h.getY() - 1, h.getZ() - 20, h.getX() + 20, h.getY() - 1, h.getZ() + 20));
      this.command(String.format(Locale.ROOT, "fill %d %d %d %d %d %d air", h.getX() - 20, h.getY(), h.getZ() - 20, h.getX() + 20, h.getY() + 18, h.getZ() + 20));
      this.command("kill @e[type=!player,distance=..60]");
      this.command(String.format(Locale.ROOT, "tp @p %.2f %.2f %.2f 180 0", this.home.x, this.home.y, this.home.z));
      this.server(level -> {
         ServerPlayer player = this.player(level);
         GalathEntity girl = new GalathEntity(level, player, this.home, false);
         girl.snapTo(this.home.x, this.home.y, this.home.z - 3.0, 0.0F, 0.0F);
         level.addFreshEntity(girl);
         GalathOwnersData.setOwnerShip(player.getUUID(), girl.getGirlId());
         this.girlUuid = girl.getUUID();
         this.girlId = girl.getId();
         Main.LOGGER.info(TAG + " start girl=" + this.girlUuid);
      });
   }

   /// Server, each tick of a flying stretch: her top speed and (when `jerk`) the largest tick to tick change of it.
   private void sample(boolean jerk) {
      this.server(level -> {
         GalathEntity girl = this.girl(level);
         if (girl == null) {
            return;
         }

         double speed = girl.getDeltaMovement().length();
         this.maxSpeed = Math.max(this.maxSpeed, speed);
         if (jerk && this.lastSpeed >= 0.0) {
            this.jerk = Math.max(this.jerk, Math.abs(speed - this.lastSpeed));
         }

         this.lastSpeed = speed;
      });
   }

   private void look(Minecraft mc, float yaw, float pitch) {
      mc.player.setYRot(yaw);
      mc.player.setXRot(pitch);
      mc.player.yHeadRot = yaw;
      mc.player.yRotO = yaw;
      mc.player.xRotO = pitch;
   }

   private void shot(Minecraft mc, String name) {
      Screenshot.grab(mc.gameDirectory, "portshot_galath_ride_" + name + ".png", mc.gameRenderer.mainRenderTarget(), 1, message -> {
      });
   }

   private GalathEntity girl(ServerLevel level) {
      Entity entity = this.girlUuid == null ? null : level.getEntity(this.girlUuid);
      return entity instanceof GalathEntity galath && !galath.isRemoved() ? galath : null;
   }

   private ServerPlayer player(ServerLevel level) {
      return level.getServer().getPlayerList().getPlayers().get(0);
   }

   private void log(String name, boolean ok, String detail) {
      this.cases++;
      if (!ok) {
         this.failures++;
      }

      Main.LOGGER.info(TAG + " case=" + name + " " + detail + (ok ? " OK" : " FAIL"));
   }

   private void server(Consumer<ServerLevel> task) {
      IntegratedServer server = Minecraft.getInstance().getSingleplayerServer();
      if (server != null) {
         server.execute(() -> {
            try {
               task.accept(server.overworld());
            } catch (RuntimeException e) {
               this.log("exception", false, e.toString());
            }
         });
      }
   }

   private void command(String command) {
      IntegratedServer server = Minecraft.getInstance().getSingleplayerServer();
      if (server != null) {
         server.execute(() -> server.getCommands().performPrefixedCommand(server.createCommandSourceStack().withSuppressedOutput(), command));
      }
   }
}
