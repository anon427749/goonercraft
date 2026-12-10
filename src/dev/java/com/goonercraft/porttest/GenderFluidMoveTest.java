package com.goonercraft.porttest;

import com.goonercraft.Main;
import com.goonercraft.entity.BaseGirlEntity;
import com.goonercraft.genderfluid.GenderFluid;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderFrameEvent;

/// `/porttest genderfluid move [girl]`: walking as a girl. You turn into her (survival, on the ground), stand still,
/// walk forward, stop, turn; every tick it logs how far you moved and how far her body (as drawn) is from you and her
/// legs' walk speed. Standing still nothing may move; her body must sit on you every frame.
@EventBusSubscriber(modid = Main.MODID, value = Dist.CLIENT)
public final class GenderFluidMoveTest {
   static boolean running;
   static String result = "";
   /// The cursor the inventory's model box follows during the shots (screen pixels), null: the real one.
   static int tick;
   static String girl = "jenny";
   static Vec3 last;
   /// Per phase: how far you moved, the farthest her drawn body was from you, her largest leg speed.
   static double[] moved = new double[4], apart = new double[4], legs = new double[4];
   static final String[] PHASES = {"stand", "walk", "stopped", "turning"};

   private GenderFluidMoveTest() {
   }

   public static int start(String args) {
      String[] parts = args.trim().split("\\s+");
      girl = parts.length > 2 && !parts[2].equals("stay") && !parts[2].equals("push") ? parts[2] : "jenny";
      BaseGirlEntity.OWNED_PUSH_TEST = args.contains(" push");
      running = true;
      tick = 0;
      last = null;
      moved = new double[4];
      apart = new double[4];
      legs = new double[4];
      log("start girl=" + girl);
      return 1;
   }

   static void log(String line) {
      Main.LOGGER.info("PORTTEST genderfluid move {}", line);
   }

   static void server(java.util.function.Consumer<MinecraftServer> task) {
      MinecraftServer server = Minecraft.getInstance().getSingleplayerServer();
      server.execute(() -> task.accept(server));
   }

   static int phase() {
      return tick < 100 ? -1 : tick < 160 ? 0 : tick < 200 ? 1 : tick < 260 ? 2 : tick < 300 ? 3 : 4;
   }

   @SubscribeEvent
   public static void onTick(ClientTickEvent.Post event) {
      if (!running) {
         return;
      }

      Minecraft mc = Minecraft.getInstance();
      if (mc.player == null) {
         running = false;
         return;
      }

      tick++;
      if (tick == 1) {
         mc.options.setCameraType(CameraType.FIRST_PERSON);
         mc.player.getInventory().setSelectedSlot(0);
         mc.player.setXRot(-15.0F);
         server(server -> {
            ServerPlayer me = server.getPlayerList().getPlayers().get(0);
            // open flat ground, away from the test world's houses and girls (it walks 8 blocks north)
            net.minecraft.server.level.ServerLevel level = (net.minecraft.server.level.ServerLevel)me.level();
            int x = (int)me.getX() + 96;
            int z = (int)me.getZ() + 40;
            level.getChunk(x >> 4, z >> 4);
            int y = level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING, x, z);
            me.teleportTo(level, x + 0.5, y, z + 0.5, java.util.Set.of(), 90.0F, 10.0F, false);
            me.setGameMode(GameType.CREATIVE);   // the test world has slimes (survival: their knockback)
            me.getAbilities().flying = false;
            me.onUpdateAbilities();
            GenderFluid.turn(me, girl);
            // the striped things in the hotbar: rainbow condoms (unused, 2 and 4 loads), the potions
            me.getInventory().setItem(0, net.minecraft.world.item.ItemStack.EMPTY);
            for (net.minecraft.world.entity.monster.cubemob.Slime slime : level.getEntitiesOfClass(net.minecraft.world.entity.monster.cubemob.Slime.class,
               me.getBoundingBox().inflate(48.0))) {   // the test world's slimes kept walking into the shots
               slime.discard();
            }
            me.getInventory().setItem(1, com.goonercraft.item.CondomItem.withFills(0, "rainbow|-1"));
            me.getInventory().setItem(2, com.goonercraft.item.CondomItem.withFills(2, "rainbow|-1"));
            me.getInventory().setItem(3, com.goonercraft.item.CondomItem.withFills(4, "rainbow|-1"));
            for (int i = 0; i < 3; i++) {
               me.getInventory().setItem(4 + i, net.minecraft.world.item.alchemy.PotionContents.createItemStack(
                  new net.minecraft.world.item.Item[]{net.minecraft.world.item.Items.POTION, net.minecraft.world.item.Items.SPLASH_POTION,
                     net.minecraft.world.item.Items.LINGERING_POTION}[i], GenderFluid.POTION_TYPE));
            }

            me.getInventory().setItem(7, net.minecraft.world.item.alchemy.PotionContents.createItemStack(net.minecraft.world.item.Items.POTION,
               GenderFluid.IRIDESCENT));
            me.getInventory().setItem(8, net.minecraft.world.item.alchemy.PotionContents.createItemStack(net.minecraft.world.item.Items.POTION,
               net.minecraft.world.item.alchemy.Potions.HEALING));
         });
      } else if (tick == 30) {
         mc.gui.setScreen(new com.goonercraft.client.genderfluid.GenderFluidScreen());
      } else if (tick == 40) {
         Screenshot.grab(mc.gameDirectory, "porttest_genderfluid_move_picker.png", mc.gameRenderer.mainRenderTarget(), 1, m -> {
         });
      } else if (tick == 45) {
         mc.gui.setScreen(null);
      } else if (tick == 55) {   // the survival inventory, for its model box (creative opens the creative one)
         server(server -> server.getPlayerList().getPlayers().get(0).setGameMode(GameType.SURVIVAL));
      } else if (tick == 70) {
         mc.player.getInventory().setSelectedSlot(0);
         mc.gui.setScreen(new net.minecraft.client.gui.screens.inventory.InventoryScreen(mc.player));
      } else if (tick == 76) {   // the cursor over the slots below her, where it mostly is
         if (mc.gui.screen() instanceof net.minecraft.client.gui.screens.inventory.AbstractContainerScreen<?> inv) {
            com.goonercraft.util.DevHooks.boxMouse = new float[]{inv.getLeftPos() + 120, inv.getTopPos() + 120};
         }
      } else if (tick == 80) {
         Screenshot.grab(mc.gameDirectory, "porttest_genderfluid_move_inventory_low.png", mc.gameRenderer.mainRenderTarget(), 1, m -> {
         });
         if (mc.gui.screen() instanceof net.minecraft.client.gui.screens.inventory.AbstractContainerScreen<?> inv) {
            com.goonercraft.util.DevHooks.boxMouse = new float[]{inv.getLeftPos() + 52, inv.getTopPos() + 10};   // above her head
         }
      } else if (tick == 85) {
         Screenshot.grab(mc.gameDirectory, "porttest_genderfluid_move_inventory.png", mc.gameRenderer.mainRenderTarget(), 1, m -> {
         });
         com.goonercraft.util.DevHooks.boxMouse = null;
      } else if (tick == 87) {
         mc.gui.setScreen(new net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen(mc.player,
            mc.player.connection.enabledFeatures(), mc.options.operatorItemsTab().get()));
      } else if (tick == 88) {
         server(server -> server.getPlayerList().getPlayers().get(0).setGameMode(GameType.CREATIVE));
      } else if (tick == 94) {
         Screenshot.grab(mc.gameDirectory, "porttest_genderfluid_move_creative.png", mc.gameRenderer.mainRenderTarget(), 1, m -> {
         });
      } else if (tick == 97) {
         mc.gui.setScreen(null);
         mc.player.getInventory().setSelectedSlot(0);
         mc.player.setXRot(-15.0F);
      } else if (tick == 99) {   // her hand, the swap's sparkles gone
         Screenshot.grab(mc.gameDirectory, "porttest_genderfluid_move_hand_" + girl + ".png", mc.gameRenderer.mainRenderTarget(), 1, m -> {
         });
         com.goonercraft.client.genderfluid.GirlHand.DEBUG_VANILLA = true;
      } else if (tick == 102) {   // and the vanilla arm drawn by the same code: where it lands against his real one
         Screenshot.grab(mc.gameDirectory, "porttest_genderfluid_move_hand_debug.png", mc.gameRenderer.mainRenderTarget(), 1, m -> {
         });
      } else if (tick == 103) {
         com.goonercraft.client.genderfluid.GirlHand.DEBUG_VANILLA = false;
         // strip her with no screen open (her body isn't drawn in first person): the hand must lose its sleeve too
         server(server -> GenderFluid.strip(server.getPlayerList().getPlayers().get(0)));
      } else if (tick == 112) {
         Screenshot.grab(mc.gameDirectory, "porttest_genderfluid_move_hand_stripped.png", mc.gameRenderer.mainRenderTarget(), 1, m -> {
         });
      }

      int phase = phase();
      if (phase == 1) {   // walking speed straight ahead (a key pressed from code doesn't move him)
         double yaw = Math.toRadians(mc.player.getYRot());
         Vec3 v = mc.player.getDeltaMovement();
         mc.player.setDeltaMovement(-Math.sin(yaw) * 0.216, v.y, Math.cos(yaw) * 0.216);
      }
      if (phase == 3) {
         mc.player.setYRot(mc.player.getYRot() + 6.0F);
      }

      Vec3 now = mc.player.position();
      BaseGirlEntity her = GenderFluid.girlOf(mc.player);
      if (phase >= 0 && phase < 4 && last != null) {
         double step = now.distanceTo(last);
         moved[phase] += step;
         float leg = her == null ? -1.0F : her.walkAnimation.speed();
         legs[phase] = Math.max(legs[phase], leg);
         if (tick % 5 == 0) {
            log("t=" + tick + " " + PHASES[phase] + " step=" + String.format("%.4f", step) + " v=" + mc.player.getDeltaMovement()
               + " onGround=" + mc.player.onGround() + " herTick=" + (her == null ? "none" : String.format("%.3f", her.position().distanceTo(now)))
               + " legs=" + String.format("%.3f", leg));
         }
      }

      last = now;
      if (tick == 140) {
         mc.options.setCameraType(CameraType.THIRD_PERSON_BACK);
      } else if (tick == 150) {
         Screenshot.grab(mc.gameDirectory, "porttest_genderfluid_move_stand.png", mc.gameRenderer.mainRenderTarget(), 1, m -> {
         });
      } else if (tick == 190) {
         Screenshot.grab(mc.gameDirectory, "porttest_genderfluid_move_walk.png", mc.gameRenderer.mainRenderTarget(), 1, m -> {
         });
      } else if (tick == 300) {
         mc.options.setCameraType(CameraType.FIRST_PERSON);
         StringBuilder out = new StringBuilder();
         for (int i = 0; i < 4; i++) {
            out.append(' ').append(PHASES[i]).append("[moved=").append(String.format("%.3f", moved[i])).append(" apart=")
               .append(String.format("%.3f", apart[i])).append(" legs=").append(String.format("%.3f", legs[i])).append(']');
         }

         log("result" + out + " push=" + BaseGirlEntity.OWNED_PUSH_TEST);
         BaseGirlEntity.OWNED_PUSH_TEST = false;
         result = out.toString();
         server(server -> GenderFluid.turn(server.getPlayerList().getPlayers().get(0), null));
      } else if (tick == 330) {   // himself again, standing still: his own empty hand, the same view as hers
         mc.player.getInventory().setSelectedSlot(0);
         mc.player.setXRot(-15.0F);
      } else if (tick == 350) {
         Screenshot.grab(mc.gameDirectory, "porttest_genderfluid_move_hand_steve.png", mc.gameRenderer.mainRenderTarget(), 1, m -> {
         });
      } else if (tick == 355) {
         Main.LOGGER.info("PORTTEST summary genderfluid move{}", result);
         running = false;
      }
   }

   /// Where her body is drawn this frame against where you are drawn (both at this frame's partial tick).
   @SubscribeEvent
   public static void onFrame(RenderFrameEvent.Post event) {
      Minecraft mc = Minecraft.getInstance();
      int phase = phase();
      if (!running || mc.player == null || phase < 0 || phase >= 4) {
         return;
      }

      BaseGirlEntity her = GenderFluid.girlOf(mc.player);
      if (her != null) {
         float partial = event.getPartialTick().getGameTimeDeltaPartialTick(false);
         apart[phase] = Math.max(apart[phase], her.getPosition(partial).distanceTo(mc.player.getPosition(partial)));
      }
   }
}
