package com.goonercraft.client.entity;

import com.goonercraft.entity.GalathEntity;
import com.goonercraft.entity.BaseGirlEntity;
import com.goonercraft.entity.AmalythEntity;
import com.goonercraft.entity.Action;
import com.goonercraft.client.gui.GalathFlightHud;
import com.goonercraft.client.particle.DragonBreathParticleMod;
import com.goonercraft.util.RotationHelper;
import java.util.ConcurrentModificationException;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec2;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.SubmitCustomGeometryEvent;
import net.neoforged.neoforge.common.NeoForge;

/// Client-only helpers of [GalathEntity] and the former Galath player form (old `@SideOnly(Side.CLIENT)` code touching the local player, the
/// camera, particles and world rendering). Only called from client-only code paths; results are typed with common
/// classes so the entity classes never need client classes to verify.
public final class PortFamilyBClient {
   private static boolean portRegistered = false;

   private PortFamilyBClient() {
   }

   /// Registers the client-only event handlers of `GalathEvents` (called from its constructor on the client dist).
   public static void portRegisterHandlers() {
      if (!portRegistered) {
         portRegistered = true;
         NeoForge.EVENT_BUS.register(new PortFamilyBClient.PortBossHandlers());
      }
   }

   /// Old `Minecraft.getMinecraft().getRenderPartialTicks()`.
   public static float partialTick() {
      return Minecraft.getInstance().getDeltaTracker().getGameTimeDeltaPartialTick(false);
   }

   /// Old `player.isSneaking()` of the local player.
   public static boolean localPlayerSneaking() {
      LocalPlayer player = Minecraft.getInstance().player;
      return player != null && player.isShiftKeyDown();
   }

   /// Old `player.sendStatusMessage(text, true)` of the local player.
   public static void statusMessage(Component message) {
      LocalPlayer player = Minecraft.getInstance().player;
      if (player != null) {
         player.sendOverlayMessage(message);
      }
   }

   /// Old `player.rotationYaw = prevRotationYaw = yaw; rotationPitch = prevRotationPitch = pitch` of the local player.
   public static void setLocalRotation(float yaw, float pitch) {
      LocalPlayer player = Minecraft.getInstance().player;
      if (player != null) {
         player.setYRot(yaw);
         player.yRotO = yaw;
         player.setXRot(pitch);
         player.xRotO = pitch;
      }
   }

   /// Old `mc.gameSettings.thirdPersonView = 1`.
   public static void setThirdPersonBack() {
      Minecraft.getInstance().options.setCameraType(CameraType.THIRD_PERSON_BACK);
   }

   /// Old `mc.renderGlobal.loadRenderers()`.
   public static void reloadRenderers() {
      Minecraft.getInstance().levelExtractor.allChanged();
   }

   /// Old `player.movementInput.getMoveVector()` of the local player.
   public static Vec2 moveVector() {
      LocalPlayer player = Minecraft.getInstance().player;
      return player == null ? Vec2.ZERO : player.input.getMoveVector();
   }

   /// Old `DragonBreathParticleMod.BREATH_SCALE = scale`.
   public static void setType996Scale(float scale) {
      DragonBreathParticleMod.BREATH_SCALE = scale;
   }

   /// Old `mc.effectRenderer.addEffect(new DragonBreathParticleMod(world, x, y, z))`.
   public static void addType996(Level world, double x, double y, double z) {
      Minecraft mc = Minecraft.getInstance();
      if (mc.level != null && mc.level == world) {
         mc.particleEngine.add(new DragonBreathParticleMod(mc.level, x, y, z));
      }
   }

   /// Old `renderManager.renderEntity(entity, …)` inside `RenderWorldLastEvent`: extracts and submits `entity` at its
   /// own position (camera-relative) with the event's pose stack / collector.
   static void portRenderEntity(SubmitCustomGeometryEvent event, Entity entity, float partialTicks) {
      EntityRenderDispatcher renderManager = Minecraft.getInstance().getEntityRenderDispatcher();
      Vec3 camera = event.getLevelRenderState().cameraRenderState.pos;
      EntityRenderState state = renderManager.extractEntity(entity, partialTicks);
      renderManager.submit(
         state,
         event.getLevelRenderState().cameraRenderState,
         state.x - camera.x,
         state.y - camera.y,
         state.z - camera.z,
         event.getPoseStack(),
         event.getSubmitNodeCollector()
      );
   }

   /// The 1.12 `@SideOnly(Side.CLIENT)` handlers of `GalathEvents`.
   public static class PortBossHandlers {
      /// Riding Amalyth: left click breathes fire, right click held aims her blink (a ghost of her where she lands),
      /// let go and she blinks there ([AmalythBlinkAim]; her server side does the rest); middle click asks for mile high.
      @SubscribeEvent
      public void onRideClick(InputEvent.InteractionKeyMappingTriggered event) {
         Minecraft mc = Minecraft.getInstance();
         if (mc.player != null && mc.player.getVehicle() instanceof AmalythEntity amalyth && (event.isAttack() || event.isUseItem() || event.isPickBlock())) {
            if (event.isAttack()) {
               amalyth.rideCommand("#breath");
            } else if (event.isPickBlock()) {
               amalyth.rideCommand("#mile");
            } else {
               AmalythBlinkAim.press();
            }

            event.setSwingHand(false);
            event.setCanceled(true);
         }
      }

      @SubscribeEvent
      public void onKeyInput(InputEvent.Key event) {
         Minecraft mc = Minecraft.getInstance();
         if (mc.player == null) {
            return;
         }

         // Galath's ridden boost (Space) is the server's now, as Amalyth's (GalathCompanion#tickBoost)
      }

      @SubscribeEvent
      public void onClientTick(net.neoforged.neoforge.client.event.ClientTickEvent.Post event) {
         com.goonercraft.client.GalathMusic.tick();
         com.goonercraft.client.AmalythMusic.tick();
         AmalythBlinkAim.tick();
      }
   }

}
