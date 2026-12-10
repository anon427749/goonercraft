package com.goonercraft.porttest;

import com.goonercraft.ClientConfig;
import com.goonercraft.Main;
import com.goonercraft.client.gui.HornyMeterHud;
import com.goonercraft.item.CondomItem;
import com.goonercraft.item.DickSlot;
import com.goonercraft.client.self.SelfActions;
import java.nio.file.Files;
import java.nio.file.Path;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;

/// Dev-only check of the solo actions and the own-dick view (client only, registered from `ForgeEventHandler`). Starts
/// by itself ~5 s after a singleplayer world is joined when `run/selfshots_auto.txt` exists
/// (`tools/run_client.ps1 -SelfShots`), then closes the game. Shots (`run/screenshots/selfshot_*.png`, from the front):
/// masturbating with a condom of 1 load (`stroke`), the finish filling it (`cum`, `cum_late`), the own-dick view with
/// that condom (`owndick`, `owndick_walk` while he walks), then masturbating without a condom and the load landing on
/// the floor (`floor`, `floor_late`). Log lines: `SELFSHOT`.
public class SelfShots {
   private static final String TAG = "SELFSHOT";
   /// The ticks with a shot (each gets its close-up camera 4 ticks before).
   private static final int[] SHOT_TICKS = {70, 84, 110, 180, 196, 262, 300};
   /// The arm pose variants (`animation.self.armv<i>`, sign flips of the stroke pose) shot from tick 360 on, one every 12.
   private static final int VARIANTS = 0;
   private net.minecraft.world.entity.Entity camera;
   private boolean running;
   private int tick;
   private int autoTicks;
   private CameraType cameraBefore;
   private boolean showBefore;
   /// `/selfshots stay`: the game stays open afterwards (the serve client of `run_client.ps1 -Serve`).
   private boolean stay;
   /// The close-up camera's angle round him (0 = in front) and distance, for the arm checks (`pose_*` shots).
   private float aimYaw = 55.0F;
   private double aimDistance = 1.3;
   /// The next close-up from below his hips, looking up.
   private boolean aimLow;

   @SubscribeEvent
   public void onRegisterCommands(net.neoforged.neoforge.client.event.RegisterClientCommandsEvent event) {
      event.getDispatcher().register(net.minecraft.commands.Commands.literal("selfshots")
         .executes(context -> this.begin(false))
         .then(net.minecraft.commands.Commands.literal("stay").executes(context -> this.begin(true))));
   }

   private int begin(boolean stay) {
      if (this.running) {
         return 0;
      }

      this.stay = stay;
      this.running = true;
      this.tick = 0;
      Main.LOGGER.info(TAG + " start");
      return 1;
   }

   @SubscribeEvent
   public void onClientTick(ClientTickEvent.Post event) {
      Minecraft mc = Minecraft.getInstance();
      if (!this.running) {
         this.autoStart(mc);
         return;
      }

      if (mc.player == null || mc.getSingleplayerServer() == null) {
         this.running = false;
         return;
      }

      int t = ++this.tick;
      if (java.util.Arrays.stream(SHOT_TICKS).anyMatch(s -> s == t + 4)) {
         this.aim(mc);
      }

      if (t == 1) {
         this.cameraBefore = mc.options.getCameraType();
         this.showBefore = ClientConfig.SHOW_OWN_DICK.get();
         this.command("time set noon");
         this.command("weather clear");
         this.command("gamemode creative @p");
         // a clear spot: nothing in front of the camera
         this.command("kill @e[type=!player,distance=..24]");
         this.command("execute as @p at @s run tp @s ~ ~ ~ 0 0");
         this.command("item replace entity @p weapon.mainhand with air");   // nothing in his hands in front of the dick
         this.command("item replace entity @p weapon.offhand with air");
         this.wear(CondomItem.withFills(1));
      } else if (t == 30) {
         SelfActions.resetCooldown();
         SelfActions.startMasturbate();
         Main.LOGGER.info(TAG + " started active=" + SelfActions.active());
      } else if (t == 40) {
         mc.options.setCameraType(CameraType.THIRD_PERSON_FRONT);
      } else if (t == 70) {
         this.shot(mc, "stroke");
         HornyMeterHud.meterValue = 0.995;
      } else if (t == 84) {
         this.shot(mc, "cum");
      } else if (t == 110) {
         this.shot(mc, "cum_late");
      } else if (t == 140) {
         Main.LOGGER.info(TAG + " after finish active=" + SelfActions.active() + " dickSlot=" + this.wornServer());
         ClientConfig.SHOW_OWN_DICK.set(true);
      } else if (t == 160) {
         mc.options.setCameraType(CameraType.THIRD_PERSON_FRONT);
      } else if (t == 180) {
         this.shot(mc, "owndick");
         mc.options.keyUp.setDown(true);
      } else if (t == 196) {
         this.shot(mc, "owndick_walk");
         mc.options.keyUp.setDown(false);
      } else if (t == 200) {
         this.wear(new ItemStack(com.goonercraft.item.WardenCondomItem.WARDEN_CONDOM));
      } else if (t == 204) {
         this.aimYaw = -50.0F;
         this.aimDistance = 1.0;
         this.aim(mc);
      } else if (t == 208) {
         this.shot(mc, "owndick_warden");
      } else if (t == 212) {   // the Warden dick from his side and from below (its balls, the base of its shaft)
         this.aimYaw = -90.0F;
         this.aimDistance = 0.8;
         this.aim(mc);
      } else if (t == 216) {
         this.shot(mc, "owndick_warden_side");
      } else if (t == 218) {
         this.aimYaw = -30.0F;
         this.aimLow = true;
         this.aim(mc);
      } else if (t == 222) {
         this.shot(mc, "owndick_warden_low");
         this.aimLow = false;
         this.aimDistance = 1.3;
      } else if (t == 226) {
         ClientConfig.SHOW_OWN_DICK.set(false);
         this.wear(ItemStack.EMPTY);
      } else if (t == 230) {
         SelfActions.resetCooldown();
         SelfActions.startMasturbate();
      } else if (t == 240) {
         mc.options.setCameraType(CameraType.THIRD_PERSON_FRONT);
         HornyMeterHud.meterValue = 0.995;
      } else if (t == 262) {
         this.shot(mc, "floor");
      } else if (t == 300) {
         this.shot(mc, "floor_late");
      } else if (t == 320) {
         SelfActions.resetCooldown();
         SelfActions.startMasturbate();
         this.release(mc);
      } else if (t >= 330 && t <= 400 && (t - 330) % 14 == 0) {   // the arm, close: front, both sides, front again (other moment)
         float[] yaws = {0.0F, 90.0F, -90.0F, 30.0F, -30.0F, 0.0F};
         this.aimYaw = yaws[(t - 330) / 14];
         this.aimDistance = 0.9;
         this.aim(mc);
      } else if (t > 330 && t <= 404 && (t - 334) % 14 == 0) {
         this.shot(mc, "pose_" + (t - 334) / 14);
      } else if (VARIANTS > 0 && t >= 340 && t < 360 + VARIANTS * 12 && (t - 354) % 12 == 0) {
         SelfActions.debugPose = "armv" + (t - 354) / 12;
      } else if (VARIANTS > 0 && t >= 360 && t < 360 + VARIANTS * 12 && (t - 360) % 12 == 0) {
         this.shot(mc, SelfActions.debugPose);
      } else if (t == 410 + VARIANTS * 12) {
         SelfActions.debugPose = null;
         SelfActions.stop();
      } else if (t == 420 + VARIANTS * 12) {
         ClientConfig.SHOW_OWN_DICK.set(this.showBefore);
         mc.options.setCameraType(this.cameraBefore);
         Main.LOGGER.info(TAG + " done");
         this.running = false;
         if (!this.stay) {
            mc.stop();
         }
      }
   }

   private void shot(Minecraft mc, String name) {
      String file = "selfshot_" + name + ".png";
      Screenshot.grab(mc.gameDirectory, file, mc.gameRenderer.mainRenderTarget(), 1, message -> {
      });
      Main.LOGGER.info(TAG + " shot=" + file + " active=" + SelfActions.active() + " meter=" + String.format("%.2f", HornyMeterHud.meterValue));
      this.release(mc);
   }

   /// A close-up for the next shot: the view from an invisible armor stand 1.3 blocks in front of the player at hip
   /// height, looking at his crotch, the HUD hidden (set a few ticks before the shot, so a frame is drawn from there).
   private void aim(Minecraft mc) {
      net.minecraft.world.entity.decoration.ArmorStand stand = net.minecraft.world.entity.EntityTypes.ARMOR_STAND.create(mc.level, net.minecraft.world.entity.EntitySpawnReason.COMMAND);
      if (stand == null) {
         return;
      }

      float yaw = mc.player.yBodyRot + (this.tick + 4 == 262 || this.tick + 4 == 300 ? 0.0F : this.aimYaw);   // three quarters: arm and dick both in view
      boolean floor = this.tick + 4 == 262 || this.tick + 4 == 300;   // the floor shots step back and look down
      net.minecraft.world.phys.Vec3 front = net.minecraft.world.phys.Vec3.directionFromRotation(0.0F, yaw).scale(floor ? 2.2 : this.aimDistance);
      stand.setId(-3000 - mc.player.getId());
      stand.setInvisible(true);
      stand.setNoGravity(true);
      stand.snapTo(mc.player.getX() + front.x, mc.player.getY() + (floor ? 1.5 : this.aimLow ? 0.55 : 1.0) - stand.getEyeHeight(), mc.player.getZ() + front.z,   // eyes at his hips (floor: higher)
         yaw + 180.0F, floor ? 35.0F : this.aimLow ? -25.0F : 15.0F);
      stand.setYHeadRot(yaw + 180.0F);
      mc.level.addEntity(stand);
      this.camera = stand;
      mc.setCameraEntity(stand);
      mc.options.setCameraType(CameraType.FIRST_PERSON);
      if (!mc.gui.hud.isHidden()) {
         mc.gui.hud.toggle();
      }
   }

   private void release(Minecraft mc) {
      if (this.camera != null) {
         mc.level.removeEntity(this.camera.getId(), net.minecraft.world.entity.Entity.RemovalReason.DISCARDED);
         this.camera = null;
      }

      mc.setCameraEntity(mc.player);
      if (mc.gui.hud.isHidden()) {
         mc.gui.hud.toggle();
      }
   }

   private void wear(ItemStack stack) {
      IntegratedServer server = Minecraft.getInstance().getSingleplayerServer();
      server.execute(() -> {
         for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            DickSlot.wear(player, stack.copy());
         }
      });
   }

   private String wornServer() {
      IntegratedServer server = Minecraft.getInstance().getSingleplayerServer();
      ServerPlayer player = server.getPlayerList().getPlayers().isEmpty() ? null : server.getPlayerList().getPlayers().get(0);
      return player == null ? "?" : DickSlot.worn(player) + " fills=" + CondomItem.fills(DickSlot.worn(player));
   }

   private void command(String command) {
      IntegratedServer server = Minecraft.getInstance().getSingleplayerServer();
      server.execute(() -> server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), command));
   }

   private void autoStart(Minecraft mc) {
      if (mc.player == null || mc.getSingleplayerServer() == null || mc.gui.screen() != null) {
         this.autoTicks = 0;
         return;
      }

      if (++this.autoTicks != 100) {
         return;
      }

      Path file = mc.gameDirectory.toPath().resolve("selfshots_auto.txt");
      if (Files.exists(file)) {
         try {
            Files.delete(file);
         } catch (java.io.IOException exception) {
            Main.LOGGER.info(TAG + " auto start failed " + exception);
            return;
         }

         this.begin(false);
      }
   }
}
