package com.goonercraft.porttest;

import com.goonercraft.Main;
import com.goonercraft.entity.Action;
import com.goonercraft.entity.GoblinEntity;
import java.util.UUID;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.server.level.ServerLevel;

/// Dev-only: the goblin throw (job `goblinthrow`, [PortJobs]). A tamed goblin is put on his shoulder and thrown, once in
/// first person and once from behind; shots through the wind-up and the flight:
/// `run/screenshots/portshot_gthrow_<1st|3rd>_<tick>.png`. Logs `GTHROW done`.
public final class GoblinThrowCheck {
   private static final int[] SHOTS = {2, 8, 13, 16, 20, 26, 34};
   private static int tick = -1;
   private static int round;
   private static int goblinId = -1;

   private GoblinThrowCheck() {
   }

   public static void start() {
      tick = 0;
      round = 0;
   }

   public static void tick(Minecraft mc) {
      if (mc.player == null) {
         return;
      }

      uiTick(mc);
      rideTick(mc);
      if (tick < 0) {
         return;
      }

      int t = tick++;
      UUID me = mc.player.getUUID();
      if (t == 0) {
         if (!mc.gui.hud.isHidden()) { mc.gui.hud.toggle(); }
         mc.options.setCameraType(round == 0 ? CameraType.FIRST_PERSON : CameraType.THIRD_PERSON_BACK);
         mc.player.setXRot(round == 0 ? -10.0F : 5.0F);
         server(mc, level -> {
            for (GoblinEntity old : level.getEntitiesOfClass(GoblinEntity.class, level.getPlayerByUUID(me).getBoundingBox().inflate(30.0))) {
               old.discard();
            }

            var player = level.getPlayerByUUID(me);
            GoblinEntity goblin = com.goonercraft.girl.GirlTypes.GOBLIN.get().create(level, net.minecraft.world.entity.EntitySpawnReason.COMMAND);
            goblin.snapTo(player.getX(), player.getY(), player.getZ(), 0.0F, 0.0F);
            level.addFreshEntity(goblin);
            goblin.getEntityData().set(GoblinEntity.IS_TAMED, true);
            goblin.setOwnerUUID(me);
            goblin.setCurrentAction(Action.SHOULDER_IDLE);
            goblinId = goblin.getId();
         });
      } else if (t == 60) {
         server(mc, level -> {
            if (level.getEntity(goblinId) instanceof GoblinEntity goblin) {
               goblin.setCurrentAction(Action.START_THROWING);
            }
         });
      } else if (t > 60) {
         int since = t - 61;
         for (int shot : SHOTS) {
            if (since == shot) {
               String file = "portshot_gthrow_" + (round == 0 ? "1st" : "3rd") + "_" + shot + ".png";
               Screenshot.grab(mc.gameDirectory, file, mc.gameRenderer.mainRenderTarget(), 1, message -> {
               });
               Main.LOGGER.info("GTHROW shot " + file + " action=" + (mc.level.getEntity(goblinId) instanceof GoblinEntity g
                  ? g.getCurrentAction() + " progress=" + g.getThrowProgress() + " pos=" + g.position() : "gone"));
            }
         }

         if (since > SHOTS[SHOTS.length - 1] + 5) {
            if (round == 0) {
               round = 1;
               tick = 0;
            } else {
               tick = -1;
               uiShots(mc, me);
            }
         }
      }
   }

   /// Then her pad (G, on his shoulder) and her offer after a catch ([com.goonercraft.client.entity.PortEntityClient#goblinOffer]).
   private static int uiTick = -1;

   private static void uiShots(Minecraft mc, UUID me) {
      mc.options.setCameraType(CameraType.FIRST_PERSON);
      server(mc, level -> {
         var player = level.getPlayerByUUID(me);
         GoblinEntity goblin = com.goonercraft.girl.GirlTypes.GOBLIN.get().create(level, net.minecraft.world.entity.EntitySpawnReason.COMMAND);
         goblin.snapTo(player.getX(), player.getY(), player.getZ(), 0.0F, 0.0F);
         level.addFreshEntity(goblin);
         goblin.getEntityData().set(GoblinEntity.IS_TAMED, true);
         goblin.setOwnerUUID(me);
         goblin.setCurrentAction(Action.SHOULDER_IDLE);
         goblinId = goblin.getId();
      });
      uiTick = 0;
   }

   public static void uiTick(Minecraft mc) {
      if (uiTick < 0) {
         return;
      }

      int t = uiTick++;
      if (t == 40) {
         com.goonercraft.client.entity.PortFamilyCClient.openMenu(mc.player.getUUID());
      } else if (t == 60) {
         Screenshot.grab(mc.gameDirectory, "portshot_gthrow_pad.png", mc.gameRenderer.mainRenderTarget(), 1, message -> {
         });
      } else if (t == 65) {
         if (mc.gui.screen() instanceof com.goonercraft.client.gui.GesturePadScreen pad) {
            pad.portSkipAction = true;
         }

         mc.gui.setScreen(null);
         if (mc.level.getEntity(goblinId) instanceof GoblinEntity goblin) {
            com.goonercraft.client.entity.PortEntityClient.goblinOffer(goblin, mc.player,
               new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.GOLD_INGOT));
         }
      } else if (t == 110) {   // her second beat, with the choices
         com.goonercraft.client.gui.DialogueBox.advance(goblinId);
      } else if (t == 160) {
         Screenshot.grab(mc.gameDirectory, "portshot_gthrow_offer.png", mc.gameRenderer.mainRenderTarget(), 1, message -> {
         });
      } else if (t == 165) {
         mc.gui.setScreen(null);
         if (mc.gui.hud.isHidden()) { mc.gui.hud.toggle(); }
         uiTick = -1;
         Main.LOGGER.info("GTHROW done");
      }
   }

   // --- `goblinride`: her ride on his shoulder (idle, a jump, walking; front view and first person),  ---
   private static int rideTick = -1;

   public static void startRide() {
      rideTick = 0;
   }

   static void rideShot(Minecraft mc, String name) {
      String file = "portshot_gride_" + name + ".png";
      Screenshot.grab(mc.gameDirectory, file, mc.gameRenderer.mainRenderTarget(), 1, message -> {
      });
      Main.LOGGER.info("GRIDE shot " + file + (mc.level.getEntity(goblinId) instanceof GoblinEntity g
         ? String.format(" bounce=%.2f pitch=%.2f roll=%.2f ground=%s fly=%s", g.rideBounce, g.ridePitch, g.rideRoll, mc.player.onGround(),
            mc.player.getAbilities().flying) : ""));
   }

   public static void rideTick(Minecraft mc) {
      if (rideTick < 0) {
         return;
      }

      int t = rideTick++;
      UUID me = mc.player.getUUID();
      if (t == 0) {
         if (!mc.gui.hud.isHidden()) { mc.gui.hud.toggle(); }
         mc.options.setCameraType(CameraType.THIRD_PERSON_FRONT);
         mc.player.setXRot(10.0F);
         mc.player.connection.sendCommand("gamemode creative");   // not the screenshots' spectator: on his feet
         mc.player.getAbilities().flying = false;
         server(mc, level -> {
            for (GoblinEntity old : level.getEntitiesOfClass(GoblinEntity.class, level.getPlayerByUUID(me).getBoundingBox().inflate(30.0))) {
               old.discard();
            }

            var player = level.getPlayerByUUID(me);
            GoblinEntity goblin = com.goonercraft.girl.GirlTypes.GOBLIN.get().create(level, net.minecraft.world.entity.EntitySpawnReason.COMMAND);
            goblin.snapTo(player.getX(), player.getY(), player.getZ(), 0.0F, 0.0F);
            level.addFreshEntity(goblin);
            goblin.getEntityData().set(GoblinEntity.IS_TAMED, true);
            goblin.setOwnerUUID(me);
            goblin.setCurrentAction(Action.SHOULDER_IDLE);
            goblinId = goblin.getId();
         });
      } else if (t == 40) {
         rideShot(mc, "front_idle");
      } else if (t == 41) {
         mc.player.jumpFromGround();
      } else if (t == 43 || t == 46 || t == 50 || t == 55 || t == 62) {
         rideShot(mc, "front_jump_" + (t - 41));
      } else if (t == 70) {
         mc.player.getAbilities().flying = false;
         mc.options.keyDown.setDown(true);   // he walks toward the camera (front view)
      } else if (t == 76 || t == 79 || t == 82 || t == 85) {
         rideShot(mc, "front_walk_" + (t - 70));
      } else if (t == 88) {
         mc.options.keyDown.setDown(false);
      } else if (t == 90 || t == 93) {
         rideShot(mc, "front_stop_" + (t - 88));
      } else if (t == 100) {
         mc.options.setCameraType(CameraType.FIRST_PERSON);
         mc.player.setXRot(0.0F);
      } else if (t == 110) {
         rideShot(mc, "first_idle");
      } else if (t == 111) {
         mc.player.jumpFromGround();
      } else if (t == 115) {
         rideShot(mc, "first_jump_4");
      } else if (t == 125) {
         server(mc, level -> {
            for (GoblinEntity old : level.getEntitiesOfClass(GoblinEntity.class, level.getPlayerByUUID(me).getBoundingBox().inflate(30.0))) {
               old.discard();
            }
         });
         mc.player.setXRot(0.0F);
         if (mc.gui.hud.isHidden()) { mc.gui.hud.toggle(); }
         rideTick = -1;
         Main.LOGGER.info("GRIDE done");
      }
   }

   private static void server(Minecraft mc, java.util.function.Consumer<ServerLevel> task) {
      var server = mc.getSingleplayerServer();
      var dimension = mc.level.dimension();
      server.execute(() -> task.accept(server.getLevel(dimension)));
   }
}
