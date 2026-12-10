package com.goonercraft.porttest;

import com.goonercraft.Main;
import com.goonercraft.entity.Action;
import com.goonercraft.entity.AmalythEntity;
import com.goonercraft.entity.AmalythSummons;
import com.goonercraft.item.AmalythCrystalItem;
import java.util.Locale;
import java.util.UUID;
import java.util.function.Consumer;
import net.minecraft.client.CameraType;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.entity.AreaEffectCloud;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.projectile.hurtingprojectile.DragonFireball;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.level.storage.TagValueOutput;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/// Dev-only check of riding Amalyth and of her crystal (`/portshots amalythride`, `tools/run_client.ps1 -Shots
/// amalythride`). One timeline on a cleared arena, the player in survival (no resistance: any damage he takes shows):
/// - `crystal`: binding her hands him the crystal (her give_coin moment plays), `crystal_once`: binding again gives none;
/// - `mount`: her menu's ride (through the real client action) puts him on her back, flying;
/// - `fly`: W with the camera south and a little up: she goes south and climbs; `turn`: he turns 90 degrees, she
///   follows (and banks, client side); `wings`: her wing tip moves while she flies (her flight animation plays);
/// - `boost`: six Space presses spend five boosts (the sixth does nothing) and make her fast; `regen`: one comes back;
/// - `breath`: a left click shoots one fireball (a second click in its cooldown none) that leaves a breath cloud, and
///   he is not hurt by it;
/// - `blink_open` / `blink_wall`: right click held shows her ghost (`blink_ghost` shot), let go blinks her up to 32 blocks
///   forward, through a wall too, never into one; `wall`: flying into
///   the wall leaves both stuck nowhere;
/// - `dismount`: Shift high up: he floats down unhurt, she glides down and lands;
/// - `dismiss`, `stale_in_crystal`, `summon`, `unload_reload`, `stale_number`, `persist`: her crystal (AmalythSummons).
/// One `PORTSHOT ride case=<name> ... OK|FAIL` line per case and screenshots `portshot_amalyth_ride_*.png`.
final class AmalythRideCheck {
   private static final String TAG = "PORTSHOT ride";

   private final Vec3 home;
   private int t = -1;
   private int failures;
   private int cases;
   private volatile int girlId = -1;
   private volatile UUID girlUuid;
   // what the server saw
   private volatile Vec3 mark = Vec3.ZERO;
   private volatile double maxSpeed;
   private volatile boolean stuck;
   private volatile float startHealth = 20.0F;
   private volatile int bondBefore;
   private volatile CompoundTag stale;
   private float maxBank;
   private double wingMin = Double.MAX_VALUE;
   private double wingMax = -Double.MAX_VALUE;
   private boolean hudWasHidden;

   /// High in the sky (everything around is air, so long boosts never meet terrain), over a platform for what needs ground.
   AmalythRideCheck(Vec3 home) {
      this.home = new Vec3(home.x, 200.0, home.z);
   }

   /// One client tick; true when the check is done.
   boolean tick(Minecraft mc) {
      this.t++;
      int t = this.t;
      if (t == 0) {
         this.setup(mc);
      }

      if (t == 50) {
         this.server(level -> this.log("handover_plays", this.girl(level) != null && this.girl(level).handingCrystal(), "move="
            + (this.girl(level) == null ? "-" : this.girl(level).getEntityData().get(AmalythEntity.MOVE))));
      }

      if (t == 115) {
         this.server(level -> {
            int count = this.crystals(level);
            this.log("crystal", count == 1, "crystals=" + count + " bound=" + AmalythSummons.hasBound(this.player(level)) + " out=" + AmalythSummons.isOut(this.player(level)));
            this.girl(level).bind(level, this.player(level).getUUID());   // bound again: no second crystal
         });
      }

      if (t == 230) {
         this.server(level -> this.log("crystal_once", this.crystals(level) == 1, "crystals=" + this.crystals(level)));
      }

      if (t == 235) {
         mc.options.setCameraType(CameraType.THIRD_PERSON_BACK);
         this.hudWasHidden = mc.gui.hud.isHidden();
         if (this.hudWasHidden) {
            mc.gui.hud.toggle();
         }

         this.look(mc, 0.0F, 0.0F);
         Entity client = mc.level.getEntity(this.girlId);
         if (client instanceof AmalythEntity amalyth) {
            amalyth.doAction(AmalythEntity.RIDE, mc.player.getUUID());
         }

         this.server(level -> this.mark = this.girl(level).position());
      }

      if (t == 255) {
         this.server(level -> {
            AmalythEntity girl = this.girl(level);
            ServerPlayer player = this.player(level);
            this.log("mount", player.getVehicle() == girl && girl.getCurrentAction() == Action.CONTROLLED_FLIGHT && girl.getY() > this.mark.y + 0.5,
               String.format(Locale.ROOT, "vehicle=%s action=%s rose=%.2f height=%.2f", player.getVehicle() == girl, girl.getCurrentAction(), girl.getY() - this.mark.y, girl.getBbHeight()));
            this.mark = girl.position();
         });
      }

      // fly: south (+Z), camera a little up
      if (t >= 256 && t < 300) {
         this.look(mc, 0.0F, -10.0F);
         mc.options.keyUp.setDown(true);
         this.sample();
         if (mc.level.getEntity(this.girlId) instanceof AmalythEntity amalyth) {   // her wing tip, as her model last drew it
            double y = amalyth.getCachedBoneOffset("wingLV13").subtract(amalyth.getCachedBoneOffset("torso")).length();   // the tip against her torso: the flap, not her lean
            this.wingMin = Math.min(this.wingMin, y);
            this.wingMax = Math.max(this.wingMax, y);
         }
      }

      if (t >= 257 && t < 282) {   // a side camera on her, moved with her each tick, chat hidden
         DevProbe.client("chat off");
         DevProbe.client("cam 90 6 1.2");
      }

      if (t == 282) {
         DevProbe.client("cam off");
         DevProbe.client("chat on");
      }

      if (t == 258) {   // frames of her flight from the side (DevBridge#onRenderFrame)
         DevBridge.recordIndex = 0;
         DevBridge.recordFrame = 0;
         DevBridge.recordEvery = 4;
         DevBridge.recordLeft = 24;
         DevBridge.recordName = "amalyth_fly";
      }

      if (t == 280) {
         this.shot(mc, "fly");
         mc.options.setCameraType(CameraType.FIRST_PERSON);
      }

      if (t == 284) {
         this.shot(mc, "first_person");   // her back and wings ahead, his own body left out
      }

      if (t == 286) {
         mc.options.setCameraType(CameraType.THIRD_PERSON_BACK);
      }

      if (t == 450) {   // hovering, the ride's chat faded
         mc.options.setCameraType(CameraType.THIRD_PERSON_FRONT);
      }

      if (t == 453) {
         this.shot(mc, "rider_front");   // him in her flight pose, his own skin, no dick out
         mc.options.setCameraType(CameraType.THIRD_PERSON_BACK);
      }

      if (t == 300) {
         double wings = this.wingMax - this.wingMin;
         this.log("wings", wings > 0.2, String.format(Locale.ROOT, "tipRange=%.2f", wings));
         this.server(level -> {
            Vec3 moved = this.girl(level).position().subtract(this.mark);
            this.log("fly", moved.z > 15.0 && Math.abs(moved.x) < 3.0 && moved.y > 0.5 && !this.stuck,
               String.format(Locale.ROOT, "moved=%.1f,%.1f,%.1f speed=%.2f", moved.x, moved.y, moved.z, this.girl(level).getDeltaMovement().length()));
         });
      }

      // turn: 90 degrees over 15 ticks, still flying forward
      if (t >= 300 && t < 330) {
         float yaw = Math.min(90.0F, (t - 300) * 6.0F);
         this.look(mc, yaw, 0.0F);
         mc.options.keyUp.setDown(true);
         if (mc.level.getEntity(this.girlId) instanceof AmalythEntity amalyth) {
            this.maxBank = Math.max(this.maxBank, Math.abs(amalyth.bank));
         }
         this.sample();
      }

      if (t == 309) {
         this.shot(mc, "bank");
      }

      if (t == 330) {
         float bank = this.maxBank;
         this.server(level -> {
            float diff = Math.abs(Mth.wrapDegrees(this.girl(level).getYRot() - 90.0F));
            this.log("turn", diff < 15.0F && bank > 5.0F, String.format(Locale.ROOT, "yawOff=%.1f maxBank=%.1f", diff, bank));
         });
         mc.options.keyUp.setDown(false);
      }

      // boost: six presses, ten ticks apart
      if (t >= 335 && t < 400) {
         this.look(mc, 90.0F, 0.0F);
         int k = (t - 335) % 10;
         mc.options.keyJump.setDown(t < 395 && k < 3);
         this.sample();
      }

      if (t == 339) {
         this.shot(mc, "boost");
      }

      if (t == 400) {
         mc.options.keyJump.setDown(false);
         this.server(level -> {
            int boosts = AmalythEntity.hudBoosts(this.girl(level).getEntityData().get(AmalythEntity.RIDE_HUD));
            this.log("boost", boosts == 0 && this.maxSpeed > 1.5 && !this.stuck, String.format(Locale.ROOT, "left=%d maxSpeed=%.2f", boosts, this.maxSpeed));
         });
      }

      if (t == 490) {
         this.server(level -> {
            int boosts = AmalythEntity.hudBoosts(this.girl(level).getEntityData().get(AmalythEntity.RIDE_HUD));
            this.log("regen", boosts >= 1, "boosts=" + boosts);
            this.startHealth = this.player(level).getHealth();
         });
      }

      if (t == 485) {   // back over the platform, 8 up, for the breath to land on it
         this.server(level -> this.park(level, 8.0));
      }

      // breath: down at the floor ahead, two clicks (the second in its cooldown)
      if (t >= 488 && t < 545) {
         this.look(mc, 90.0F, 45.0F);
      }

      if (t == 492 || t == 496) {
         KeyMapping.click(mc.options.keyAttack.getKey());
      }

      if (t == 503) {
         this.shot(mc, "breath");
      }

      if (t == 506) {
         this.server(level -> {
            int balls = level.getEntitiesOfClass(DragonFireball.class, this.girl(level).getBoundingBox().inflate(40.0)).size();
            this.log("breath_shot", balls == 1, "fireballs=" + balls);
         });
      }

      if (t == 540) {
         this.server(level -> {
            AmalythEntity girl = this.girl(level);
            long clouds = level.getEntitiesOfClass(AreaEffectCloud.class, girl.getBoundingBox().inflate(60.0)).stream().filter(c -> c.getOwner() == girl).count();
            float health = this.player(level).getHealth();
            this.log("breath", clouds >= 1 && health >= this.startHealth, String.format(Locale.ROOT, "clouds=%d health=%.1f/%.1f", clouds, health, this.startHealth));
         });
      }

      // blink in the open: west (yaw 90)
      if (t >= 545 && t < 700) {
         this.look(mc, t >= 625 ? -90.0F : 90.0F, t >= 547 && t < 552 ? 6.0F : 0.0F);   // after the blink through it, back at the wall
      }

      if (t == 546) {
         this.server(level -> this.mark = this.girl(level).position());
      }

      if (t == 547) {
         mc.options.setCameraType(CameraType.FIRST_PERSON);   // the ghost seen from her back, his own head out of the way
         mc.options.keyUse.setDown(true);
         KeyMapping.click(mc.options.keyUse.getKey());
      }

      if (t == 551) {
         this.shot(mc, "blink_ghost");
         AmalythEntity aimer = com.goonercraft.client.entity.AmalythBlinkAim.aimingWith();
         Vec3 ghost = aimer == null ? null : com.goonercraft.client.entity.AmalythBlinkAim.target(aimer, 1.0F);
         this.log("blink_aim", ghost != null, "aiming=" + (aimer != null) + " ghost=" + ghost);
      }

      if (t == 553) {
         mc.options.setCameraType(CameraType.THIRD_PERSON_BACK);
      }

      if (t == 552) {
         this.server(level -> this.log("blink_held", this.girl(level).position().distanceTo(this.mark) < 3.0, "no blink while held"));
         mc.options.keyUse.setDown(false);
      }

      if (t == 555) {
         this.shot(mc, "blink");
      }

      if (t == 558) {
         this.server(level -> {
            double moved = this.girl(level).position().distanceTo(this.mark);
            this.log("blink_open", moved > 25.0 && level.noCollision(this.girl(level)), String.format(Locale.ROOT, "moved=%.1f", moved));
         });
      }

      // a wall 5 blocks ahead (west), then a blink at it: she comes out on its far side
      if (t == 560) {
         this.server(level -> {
            AmalythEntity girl = this.girl(level);
            int wx = Mth.floor(girl.getX()) - 5;
            int y = Mth.floor(girl.getY());
            int z = Mth.floor(girl.getZ());
            this.command(String.format(Locale.ROOT, "fill %d %d %d %d %d %d stone", wx, y - 6, z - 6, wx, y + 8, z + 6));
            this.mark = girl.position();
         });
      }

      if (t == 618) {
         mc.options.keyUse.setDown(true);
         KeyMapping.click(mc.options.keyUse.getKey());
      }

      if (t == 620) {
         mc.options.keyUse.setDown(false);
      }

      if (t == 624) {
         this.server(level -> {
            AmalythEntity girl = this.girl(level);
            int wx = Mth.floor(this.mark.x) - 5;
            boolean beyond = girl.getBoundingBox().maxX <= wx + 1.0E-3;
            this.log("blink_wall", beyond && level.noCollision(girl), String.format(Locale.ROOT, "x=%.2f wall=%d moved=%.1f", girl.getX(), wx, girl.position().distanceTo(this.mark)));
         });
      }

      // fly straight into the wall
      if (t >= 628 && t < 660) {
         mc.options.keyUp.setDown(true);
         this.sample();
      }

      if (t == 660) {
         mc.options.keyUp.setDown(false);
         this.server(level -> this.log("wall", !this.stuck && this.player(level).getHealth() >= this.startHealth,
            String.format(Locale.ROOT, "stuck=%s health=%.1f", this.stuck, this.player(level).getHealth())));
      }

      // high over the platform, then get off
      if (t == 662) {
         this.server(level -> this.park(level, 18.0));
      }

      if (t == 705) {
         mc.options.keyUp.setDown(false);
         this.server(level -> this.mark = this.girl(level).position());
      }

      if (t >= 706 && t < 712) {
         mc.options.keyShift.setDown(true);
      }

      if (t == 712) {
         mc.options.keyShift.setDown(false);
      }

      if (t == 716) {   // high up off her back: he drops (no slow falling), the landing won't hurt (`dismount`)
         this.server(level -> {
            ServerPlayer player = this.player(level);
            boolean slow = player.hasEffect(net.minecraft.world.effect.MobEffects.SLOW_FALLING);
            this.log("no_slow_falling", !player.isPassenger() && !slow, "slowFalling=" + slow);
         });
      }

      if (t == 830) {
         this.server(level -> {
            AmalythEntity girl = this.girl(level);
            ServerPlayer player = this.player(level);
            this.log("dismount", !player.isPassenger() && player.onGround() && player.getHealth() >= this.startHealth && girl.onGround()
               && girl.getCurrentAction() == Action.NULL, String.format(Locale.ROOT, "passenger=%s height=%.1f health=%.1f herGround=%s action=%s",
               player.isPassenger(), this.mark.y - this.home.y, player.getHealth(), girl.onGround(), girl.getCurrentAction()));
         });
         mc.options.setCameraType(CameraType.FIRST_PERSON);
      }

      // her crystal
      if (t == 835) {
         this.server(level -> {
            AmalythEntity girl = this.girl(level);
            ServerPlayer player = this.player(level);
            girl.setCustomName(net.minecraft.network.chat.Component.literal("Queenie"));
            girl.setHealth(321.0F);
            this.bondBefore = com.goonercraft.progress.Bond.points(player, girl);
            boolean ok = AmalythSummons.dismiss(player, girl);
            this.stale = this.save(girl);
            this.log("dismiss_call", ok && !AmalythSummons.isOut(player) && AmalythSummons.hasBound(player), "ok=" + ok);
         });
      }

      if (t == 870) {
         this.server(level -> this.log("dismiss", level.getEntity(this.girlUuid) == null && !AmalythSummons.isOut(this.player(level)) && AmalythSummons.hasBound(this.player(level)),
            "gone=" + (level.getEntity(this.girlUuid) == null)));
      }

      if (t == 872) {
         this.server(level -> {
            boolean added = this.addCopy(level, this.stale);
            this.log("stale_in_crystal", !added && level.getEntity(this.girlUuid) == null, "added=" + added);
         });
      }

      if (t == 875) {
         this.server(level -> {
            ServerPlayer player = this.player(level);
            boolean ok = AmalythSummons.summon(player);
            AmalythEntity girl = this.girl(level);
            boolean again = AmalythSummons.summon(player);
            boolean same = girl != null && girl.getCustomName() != null && girl.getCustomName().getString().equals("Queenie") && Math.abs(girl.getHealth() - 321.0F) < 0.5F
               && player.getUUID().equals(girl.getMasterUUID()) && com.goonercraft.progress.Bond.points(player, girl) == this.bondBefore;
            this.log("summon", ok && !again && same && AmalythSummons.isOut(player) && girl.position().distanceTo(player.position()) < 4.0,
               String.format(Locale.ROOT, "ok=%s again=%s same=%s bond=%d dist=%.1f", ok, again, same, girl == null ? -1 : com.goonercraft.progress.Bond.points(player, girl),
                  girl == null ? -1.0 : girl.position().distanceTo(player.position())));
            if (girl != null) {
               this.girlId = girl.getId();
            }
         });
      }

      if (t == 880) {
         this.shot(mc, "summon");
      }

      // which way her bank and lean turn her (forced on the client copy): from the front, then from her left side
      if (t == 900 || t == 908) {
         boolean front = t == 900;
         this.server(level -> {
            AmalythEntity girl = this.girl(level);
            girl.setYRot(0.0F);   // facing south (+Z)
            girl.setYBodyRot(0.0F);
            girl.setYHeadRot(0.0F);
            this.command(front ? String.format(Locale.ROOT, "tp @p %.2f %.2f %.2f 180 10", girl.getX(), girl.getY(), girl.getZ() + 3.5)
               : String.format(Locale.ROOT, "tp @p %.2f %.2f %.2f 90 10", girl.getX() + 3.5, girl.getY(), girl.getZ()));
         });
      }

      if (t >= 903 && t < 916 && mc.level.getEntity(this.girlId) instanceof AmalythEntity amalyth) {
         boolean front = t < 908;
         amalyth.bank = amalyth.bankO = front ? 30.0F : 0.0F;
         amalyth.lean = amalyth.leanO = front ? 0.0F : 30.0F;
      }

      if (t == 906) {
         this.shot(mc, "bank_front");
      }

      if (t == 914) {
         this.shot(mc, "lean_side");
      }

      if (t == 930) {
         this.server(level -> {
            ServerPlayer player = this.player(level);
            AmalythEntity girl = this.girl(level);
            CompoundTag before = this.save(girl);
            girl.remove(Entity.RemovalReason.UNLOADED_TO_CHUNK);   // her chunk unloads
            boolean outAfterUnload = AmalythSummons.isOut(player);
            boolean back = this.addCopy(level, before);           // and loads again
            this.log("unload_reload", !outAfterUnload && back && AmalythSummons.isOut(player), "outAfterUnload=" + outAfterUnload + " back=" + back);
         });
      }

      if (t == 935) {
         this.server(level -> {
            ServerPlayer player = this.player(level);
            AmalythEntity girl = this.girl(level);
            CompoundTag old = this.save(girl);
            girl.remove(Entity.RemovalReason.UNLOADED_TO_CHUNK);   // unloaded far away...
            boolean recalled = AmalythSummons.summon(player);     // ...he calls her out of the crystal here
            AmalythEntity fresh = this.girl(level);
            fresh.remove(Entity.RemovalReason.UNLOADED_TO_CHUNK);
            boolean staleBack = this.addCopy(level, old);          // the copy left in that old chunk loads: refused
            boolean again = AmalythSummons.summon(player);
            this.log("stale_number", recalled && !staleBack && again && AmalythSummons.isOut(player), "recalled=" + recalled + " staleBack=" + staleBack + " again=" + again);
            AmalythEntity now = this.girl(level);
            if (now != null) {
               this.girlId = now.getId();
            }
         });
      }

      if (t == 940) {
         this.server(level -> this.log("persist", AmalythSummons.roundTrips(level), ""));
      }

      if (t == 945) {
         mc.options.keyUp.setDown(false);
         mc.options.keyJump.setDown(false);
         mc.options.keyShift.setDown(false);
         if (mc.gui.hud.isHidden() != this.hudWasHidden) {
            mc.gui.hud.toggle();
         }

         this.command("gamemode creative @p");
         this.server(level -> {
            AmalythEntity girl = this.girl(level);
            if (girl != null) {
               girl.discard();
            }

            AmalythSummons.forget(level, this.player(level).getUUID());
            Main.LOGGER.info(TAG + " summary cases=" + this.cases + " failed=" + this.failures);
         });
         return true;
      }

      return false;
   }

   /// Arena: a stone platform 20 blocks around at y 199, open sky everywhere else; him in survival at full health; a
   /// fresh Amalyth 3 blocks north, bound to him (a clean record: no crystal handed over yet).
   private void setup(Minecraft mc) {
      BlockPos h = BlockPos.containing(this.home);
      this.command(String.format(Locale.ROOT, "fill %d %d %d %d %d %d stone", h.getX() - 20, h.getY() - 1, h.getZ() - 20, h.getX() + 20, h.getY() - 1, h.getZ() + 20));
      this.command(String.format(Locale.ROOT, "fill %d %d %d %d %d %d air", h.getX() - 20, h.getY(), h.getZ() - 20, h.getX() + 20, h.getY() + 18, h.getZ() + 20));

      this.command("kill @e[type=!player,distance=..60]");
      this.command("clear @p goonercraft:amalyth_crystal");
      this.command("effect clear @p");
      this.command("gamemode survival @p");
      this.command(String.format(Locale.ROOT, "tp @p %.2f %.2f %.2f 180 0", this.home.x, this.home.y, this.home.z));
      this.server(level -> {
         ServerPlayer player = this.player(level);
         player.setHealth(player.getMaxHealth());
         AmalythSummons.forget(level, player.getUUID());
         AmalythEntity girl = new AmalythEntity(level);
         girl.snapTo(this.home.x, this.home.y, this.home.z - 3.0, 0.0F, 0.0F);
         level.addFreshEntity(girl);
         this.girlId = girl.getId();
         this.girlUuid = girl.getUUID();
         girl.bind(level, player.getUUID());
         Main.LOGGER.info(TAG + " start girl=" + this.girlUuid);
      });
   }

   /// Server: her (and him on her back) still in the air `up` blocks over the platform's middle.
   private void park(ServerLevel level, double up) {
      AmalythEntity girl = this.girl(level);
      if (girl != null) {
         girl.teleportTo(this.home.x, this.home.y + up, this.home.z);
         girl.setDeltaMovement(Vec3.ZERO);
      }
   }

   /// Server, each tick of a flying stretch: her top speed, and whether she (or he) ever sat inside a block.
   private void sample() {
      this.server(level -> {
         AmalythEntity girl = this.girl(level);
         if (girl == null) {
            return;
         }

         this.maxSpeed = Math.max(this.maxSpeed, girl.getDeltaMovement().length());
         if (!level.noCollision(girl) || this.player(level).isInWall()) {
            this.stuck = true;
         }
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
      Screenshot.grab(mc.gameDirectory, "portshot_amalyth_ride_" + name + ".png", mc.gameRenderer.mainRenderTarget(), 1, message -> {
      });
   }

   private int crystals(ServerLevel level) {
      ServerPlayer player = this.player(level);
      int count = player.getInventory().countItem(AmalythCrystalItem.CRYSTAL);
      count += level.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class, player.getBoundingBox().inflate(8.0),
         item -> item.getItem().is(AmalythCrystalItem.CRYSTAL)).size();
      return count;
   }

   private CompoundTag save(AmalythEntity girl) {
      TagValueOutput out = TagValueOutput.createWithContext(ProblemReporter.DISCARDING, girl.registryAccess());
      girl.saveWithoutId(out);
      return out.buildResult();
   }

   /// A copy of her from saved NBT joining the level (as a chunk load would): whether it was let in.
   private boolean addCopy(ServerLevel level, CompoundTag tag) {
      AmalythEntity copy = new AmalythEntity(level);
      copy.load(TagValueInput.create(ProblemReporter.DISCARDING, level.registryAccess(), tag));
      level.addFreshEntity(copy);
      Entity found = level.getEntity(copy.getUUID());
      if (found == copy) {
         this.girlId = copy.getId();
         return true;
      }

      return false;
   }

   private AmalythEntity girl(ServerLevel level) {
      return this.girlUuid != null && level.getEntity(this.girlUuid) instanceof AmalythEntity amalyth && !amalyth.isRemoved() ? amalyth : null;
   }

   private ServerPlayer player(ServerLevel level) {
      return level.getServer().getPlayerList().getPlayers().get(0);
   }

   private void log(String name, boolean ok, String detail) {
      this.cases++;
      if (!ok) {
         this.failures++;
      }

      Main.LOGGER.info(String.format(Locale.ROOT, "%s case=%s %s %s", TAG, name, detail, ok ? "OK" : "FAIL"));
   }

   private void server(Consumer<ServerLevel> task) {
      Minecraft mc = Minecraft.getInstance();
      IntegratedServer server = mc.getSingleplayerServer();
      net.minecraft.resources.ResourceKey<net.minecraft.world.level.Level> dimension = mc.level.dimension();
      server.execute(() -> {
         try {
            task.accept(server.getLevel(dimension));
         } catch (RuntimeException exception) {
            this.log("exception", false, exception.toString());
            Main.LOGGER.info(TAG + " exception", exception);
         }
      });
   }

   private void command(String command) {
      IntegratedServer server = Minecraft.getInstance().getSingleplayerServer();
      server.execute(() -> server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), command));
   }
}
