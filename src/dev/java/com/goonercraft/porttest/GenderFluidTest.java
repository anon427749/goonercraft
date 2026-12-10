package com.goonercraft.porttest;

import com.mojang.authlib.GameProfile;
import com.goonercraft.Main;
import com.goonercraft.entity.Action;
import com.goonercraft.entity.BaseGirlEntity;
import com.goonercraft.genderfluid.GenderFluid;
import com.goonercraft.client.genderfluid.GenderFluidClient;
import com.goonercraft.networking.ResetGirlPacket;
import com.goonercraft.scene.SceneDefinition;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoRemovePacket;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoUpdatePacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.common.util.FakePlayer;

/// Dev-only test of the Gender Fluid potion with a Steve bot (`/porttest genderfluid [girl] [girl2]`, run_client.ps1
/// `-Test genderfluid`): a fake player in the world as the second player.
///  - Case 1, the bot is the girl (`girl`, default the enderwoman): the bot turns into her, the test player books one of
///    her scenes from her menu, the bot says yes, the scene plays from his eyes.
///  - Case 2, the test player is the girl (`girl2`, default the blaze girl): he turns into her, the bot asks for one of
///    her scenes, the test player says yes on the prompt, the scene plays from her eyes.
/// Logs `PORTTEST genderfluid ...` lines and `PORTTEST summary`; screenshots `porttest_genderfluid_*.png`.
@EventBusSubscriber(modid = Main.MODID, value = Dist.CLIENT)
public final class GenderFluidTest {
   static final String TAG = "PORTTEST";
   static boolean running;
   static int tick;
   static int stage;
   static int stageAt;
   static String girlA = "enderwoman";
   static String girlB = "blaze_girl";
   static String wantMenu;
   static int freeFor;
   static FakePlayer bot;
   static String menu;
   static final List<String> results = new ArrayList<>();
   static CameraType camera;
   static Action lastAction = Action.NULL;
   static final StringBuilder steps = new StringBuilder();

   private GenderFluidTest() {
   }

   /// From `/porttest genderfluid ...`.
   public static int start(String args) {
      Minecraft mc = Minecraft.getInstance();
      if (running || mc.getSingleplayerServer() == null || mc.player == null) {
         return 0;
      }

      String[] parts = args.trim().split("\\s+");
      girlA = parts.length > 1 && !parts[1].equals("stay") ? parts[1] : "enderwoman";
      girlB = parts.length > 2 && !parts[2].equals("stay") ? parts[2] : "blaze_girl";
      wantMenu = parts.length > 3 && !parts[3].equals("stay") ? parts[3] : null;   // her scene for case 2 (menu key part)
      results.clear();
      steps.setLength(0);
      lastAction = Action.NULL;
      running = true;
      tick = 0;
      stage = 0;
      stageAt = 0;
      camera = mc.options.getCameraType();
      log("start girl=" + girlA + " girl2=" + girlB);
      return 1;
   }

   static void log(String line) {
      Main.LOGGER.info("{} genderfluid {}", TAG, line);
   }

   static void next() {
      stage++;
      stageAt = tick;
   }

   static int since() {
      return tick - stageAt;
   }

   static void shot(String name) {
      Minecraft mc = Minecraft.getInstance();
      Screenshot.grab(mc.gameDirectory, "porttest_genderfluid_" + name + ".png", mc.gameRenderer.mainRenderTarget(), 1, message -> {
      });
      log("shot " + name);
   }

   static void server(java.util.function.Consumer<MinecraftServer> task) {
      MinecraftServer server = Minecraft.getInstance().getSingleplayerServer();
      server.execute(() -> {
         try {
            task.accept(server);
         } catch (RuntimeException ex) {
            log("server error " + ex);
            Main.LOGGER.error("[genderfluid test]", ex);
         }
      });
   }

   static ServerPlayer me(MinecraftServer server) {
      return server.getPlayerList().getPlayer(Minecraft.getInstance().player.getUUID());
   }

   /// SERVER: the Steve bot of `/steve_bot` ([SteveBot]), quiet: the test asks for scenes itself.
   static void spawnBot(MinecraftServer server) {
      com.goonercraft.genderfluid.SteveBot.quiet = true;
      bot = com.goonercraft.genderfluid.SteveBot.spawn(me(server));
      log("bot spawned at " + bot.position());
   }

   static void removeBot(MinecraftServer server) {
      com.goonercraft.genderfluid.SteveBot.remove(server);
      com.goonercraft.genderfluid.SteveBot.quiet = false;
      bot = null;
   }

   /// The first scene of hers with a menu entry (her menu's first option).
   static String firstMenu(BaseGirlEntity girl) {
      for (SceneDefinition scene : girl.scenes().all()) {
         if (scene.menu != null && scene.form == null && (wantMenu == null || scene.menu.contains(wantMenu))) {
            return scene.menu;
         }
      }

      return null;
   }

   static BaseGirlEntity clientGirlOf(UUID owner) {
      for (BaseGirlEntity girl : BaseGirlEntity.getGirlEntityList()) {
         if (!girl.isRemoved() && girl.level().isClientSide() && owner.equals(girl.playerOwner())) {
            return girl;
         }
      }

      return null;
   }

   static void lookAt(Entity target) {
      Minecraft mc = Minecraft.getInstance();
      double dx = target.getX() - mc.player.getX();
      double dz = target.getZ() - mc.player.getZ();
      double dy = target.getY() + 1.2 - mc.player.getEyeY();
      float yaw = (float)(Math.toDegrees(Math.atan2(dz, dx)) - 90.0);
      float pitch = (float)-Math.toDegrees(Math.atan2(dy, Math.sqrt(dx * dx + dz * dz)));
      mc.player.setYRot(yaw);
      mc.player.setXRot(pitch);
   }

   @SubscribeEvent
   public static void onTick(ClientTickEvent.Post event) {
      if (!running) {
         return;
      }

      Minecraft mc = Minecraft.getInstance();
      if (mc.player == null || mc.level == null) {
         running = false;
         return;
      }

      tick++;
      UUID botId = com.goonercraft.genderfluid.SteveBot.ID;
      switch (stage) {
         case 0 -> {   // away from the test world's crowd of girls, onto open ground
            server(server -> {
               ServerPlayer me = me(server);
               ServerLevel level = (ServerLevel)me.level();
               int x = (int)me.getX() + 96;
               int z = (int)me.getZ() + 16;
               level.getChunk(x >> 4, z >> 4);
               int y = level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING, x, z);
               me.teleportTo(level, x + 0.5, y, z + 0.5, java.util.Set.of(), 0.0F, 10.0F, false);
               // a bed for her bed scenes (doggy: she walks to it), a few blocks to the side
               net.minecraft.core.BlockPos foot = new net.minecraft.core.BlockPos(x + 4, y, z);
               net.minecraft.world.level.block.state.BlockState bed = net.minecraft.world.level.block.Blocks.BED.pick(net.minecraft.world.item.DyeColor.RED).defaultBlockState()
                  .setValue(net.minecraft.world.level.block.BedBlock.FACING, net.minecraft.core.Direction.SOUTH);
               level.setBlock(foot, bed.setValue(net.minecraft.world.level.block.BedBlock.PART, net.minecraft.world.level.block.state.properties.BedPart.FOOT), 3);
               level.setBlock(foot.south(), bed.setValue(net.minecraft.world.level.block.BedBlock.PART, net.minecraft.world.level.block.state.properties.BedPart.HEAD), 3);
               log("moved to " + x + " " + y + " " + z);
            });
            next();
         }
         case 1 -> {
            if (since() == 10) {   // the rainbow splash potion in hand, the picker (it crashed on its previews)
               server(server -> {
                  ServerPlayer me = me(server);
                  me.getInventory().setItem(0, net.minecraft.world.item.alchemy.PotionContents.createItemStack(
                     net.minecraft.world.item.Items.SPLASH_POTION, GenderFluid.POTION_TYPE));
               });
               mc.player.getInventory().setSelectedSlot(0);
            } else if (since() == 20) {
               shot("00a_potion_rainbow");
            } else if (since() == 30) {
               shot("00b_potion_rainbow_later");
               mc.gui.setScreen(new com.goonercraft.client.genderfluid.GenderFluidScreen());
            } else if (since() == 45) {
               shot("00c_picker");
               mc.gui.setScreen(null);
            } else if (since() == 60) {
               server(GenderFluidTest::spawnBot);
               stage = 15;
               stageAt = tick;
            }
         }
         case 15 -> {
            if (since() == 20) {
               shot("0_bot");
               server(server -> GenderFluid.turn(bot, girlA));
               stage = 2;
               stageAt = tick;
            }
         }
         // ---------------------------------------------------------------- case 1: the bot is the girl
         case 2 -> {
            BaseGirlEntity girl = clientGirlOf(botId);
            if (girl != null && since() > 30) {
               lookAt(girl);
               mc.options.setCameraType(CameraType.FIRST_PERSON);
               log("case=1 bot became " + girl.sceneFolder() + " owned=" + girl.playerOwned());
               menu = firstMenu(girl);
               next();
            } else if (since() > 200) {
               results.add("case=1 result=NO_GIRL");
               log("case=1 result=NO_GIRL");
               stage = 10;
               stageAt = tick;
            }
         }
         case 3 -> {
            if (since() == 10) {
               shot("1_bot_is_" + girlA);
               BaseGirlEntity girl = clientGirlOf(botId);
               boolean asked = girl != null && menu != null && GenderFluidClient.inviteInstead(girl, menu);   // what her menu's button does
               log("case=1 invite menu=" + menu + " sent=" + asked);
               next();
            }
         }
         case 4 -> {
            BaseGirlEntity girl = clientGirlOf(botId);
            if (girl != null && girl.getCurrentAction() != Action.NULL) {
               log("case=1 scene started action=" + girl.getCurrentAction() + " partner=" + girl.getInteractionPlayerUUID());
               next();
            } else if (since() > 300) {
               results.add("case=1 result=NOT_STARTED");
               log("case=1 result=NOT_STARTED action=" + (girl == null ? "-" : girl.getCurrentAction() + " partner=" + girl.getInteractionPlayerUUID()));
               stage = 6;
               stageAt = tick;
            }
         }
         case 5 -> {
            if (since() == 60) {
               shot("2_case1_his_view");
            } else if (since() == 66) {
               mc.options.setCameraType(CameraType.THIRD_PERSON_FRONT);
            } else if (since() == 72) {
               shot("3_case1_3p");
               mc.options.setCameraType(CameraType.FIRST_PERSON);
            } else if (since() == 120) {
               BaseGirlEntity girl = clientGirlOf(botId);
               results.add("case=1 result=PLAYED action=" + (girl == null ? "-" : girl.getCurrentAction()));
               log("case=1 result=PLAYED action=" + (girl == null ? "-" : girl.getCurrentAction()));
               next();
            }
         }
         case 6 -> {   // end the scene the way the reset key does, the bot back to Steve
            server(server -> ResetGirlPacket.Handler.resetGirls(me(server)));
            com.goonercraft.client.util.HandlePlayerMovement.setMovementLock(true);
            server(server -> GenderFluid.turn(bot, null));
            next();
         }
         case 7 -> {
            if (since() == 60) {
               shot("4_bot_back");
               BaseGirlEntity girl = clientGirlOf(botId);
               log("case=1 after: bot girl " + (girl == null ? "gone" : "still there"));
               server(server -> GenderFluid.turn(me(server), girlB));   // case 2: the test player turns
               next();
            }
         }
         // ---------------------------------------------------------------- case 2: the test player is the girl
         case 8 -> {
            BaseGirlEntity girl = GenderFluid.girlOf(mc.player);
            if (girl != null && since() > 30) {
               log("case=2 became " + girl.sceneFolder());
               mc.options.setCameraType(CameraType.THIRD_PERSON_BACK);
               next();
            } else if (since() > 200) {
               results.add("case=2 result=NO_GIRL");
               log("case=2 result=NO_GIRL");
               stage = 10;
               stageAt = tick;
            }
         }
         case 9 -> {
            if (since() == 10) {
               shot("5_me_as_" + girlB + "_3p");
               mc.options.setCameraType(CameraType.FIRST_PERSON);
               mc.player.getInventory().setSelectedSlot(8);   // an empty hand: her arm
            } else if (since() == 20) {
               shot("5b_her_hand");
               log("case=2 idle pov " + GenderFluidClient.povDebug(GenderFluid.girlOf(mc.player)));
               mc.gui.setScreen(new net.minecraft.client.gui.screens.inventory.InventoryScreen(mc.player));
            } else if (since() == 30) {
               shot("5c_inventory");
               mc.gui.setScreen(null);
            } else if (since() == 40) {
               server(server -> {
                  BaseGirlEntity girl = GenderFluid.girlOf(me(server));
                  String wanted = girl == null ? null : firstMenu(girl);
                  log("case=2 bot asks menu=" + wanted);
                  if (girl != null && wanted != null) {
                     GenderFluid.botInvite(bot, girl, wanted);
                  }
               });
            } else if (since() == 70) {
               shot("6_case2_invite_prompt");
               log("case=2 answered=" + GenderFluidClient.answerForTest(true));
               stage = 11;
               stageAt = tick;
            }
         }
         case 11 -> {
            BaseGirlEntity girl = GenderFluid.girlOf(mc.player);
            if (girl != null && girl.getCurrentAction() != Action.NULL) {
               log("case=2 scene started action=" + girl.getCurrentAction() + " partner=" + girl.getInteractionPlayerUUID());
               stage = 12;
               stageAt = tick;
            } else if (since() > 300) {
               results.add("case=2 result=NOT_STARTED");
               log("case=2 result=NOT_STARTED action=" + (girl == null ? "-" : girl.getCurrentAction() + " partner=" + girl.getInteractionPlayerUUID()));
               stage = 13;
               stageAt = tick;
            }
         }
         case 12 -> {
            BaseGirlEntity girl = GenderFluid.girlOf(mc.player);
            Action now = girl == null ? Action.NULL : girl.getCurrentAction();
            if (now != lastAction) {
               steps.append(' ').append(now).append('@').append(since() / 20);
               lastAction = now;
            }

            if (girl != null && (since() == 59 || since() == 239 || since() == 399)) {
               log("case=2 scene pov at " + since() + " " + now + " " + GenderFluidClient.povDebug(girl));
            }

            if (since() == 60) {
               shot("7_case2_her_view");
            } else if (since() == 66) {
               mc.options.setCameraType(CameraType.THIRD_PERSON_FRONT);
            } else if (since() == 72) {
               shot("8_case2_3p");
               mc.options.setCameraType(CameraType.FIRST_PERSON);
            } else if (since() == 240) {
               shot("8b_case2_her_view_later");
            } else if (since() == 400) {
               shot("8c_case2_her_view_fast");
            }

            boolean free = now == Action.NULL && (girl == null || !GenderFluid.busy(girl));   // walking to her bed is busy, no step
            freeFor = free ? freeFor + 1 : 0;
            if (since() > 40 && freeFor > 40) {   // free for 2 s: between her undressing and her walk there's a free tick or two
               results.add("case=2 result=ENDED_BY_ITSELF after " + since() / 20 + "s steps:" + steps);
               log("case=2 result=ENDED_BY_ITSELF steps:" + steps);
               stage = 14;
               stageAt = tick;
            } else if (since() > 1600) {
               results.add("case=2 result=STILL_RUNNING steps:" + steps);
               log("case=2 result=STILL_RUNNING steps:" + steps);
               stage = 13;
               stageAt = tick;
            }
         }
         case 13 -> {   // end it, back to himself
            server(server -> {
               if (bot != null) {
                  ResetGirlPacket.Handler.resetGirls(bot);
               }
            });
            next();
         }
         case 14 -> {
            if (since() == 40) {
               server(server -> GenderFluid.turn(me(server), null));
            } else if (since() == 100) {
               shot("9_me_back");
               log("case=2 after: my girl " + (GenderFluid.girlOf(mc.player) == null ? "gone" : "still there") + " moveFree="
                  + com.goonercraft.client.util.HandlePlayerMovement.isSneakingState());
               stage = 10;
               stageAt = tick;
            }
         }
         case 10 -> {
            server(GenderFluidTest::removeBot);
            mc.options.setCameraType(camera);
            for (String result : results) {
               log("result " + result);
            }

            Main.LOGGER.info("{} summary genderfluid {}", TAG, String.join(" | ", results));
            running = false;
         }
         default -> {
         }
      }
   }
}
