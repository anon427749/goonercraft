package com.goonercraft.client.renderer;

import com.goonercraft.util.RotationHelper;
import com.goonercraft.entity.BaseGirlEntity;
import com.goonercraft.entity.api.IGoblin;
import com.goonercraft.entity.Action;
import java.util.ConcurrentModificationException;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec2;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.client.event.RenderHandEvent;
import net.neoforged.neoforge.client.event.RenderPlayerEvent;
import net.neoforged.neoforge.client.event.SubmitCustomGeometryEvent;

/// Client only (registered from [ForgeEventHandler#registerDebugWindow]; 1.12 registered it on both sides, all handlers were client-only).
/**
 * <b>Role.</b> CLIENT-side first-person rendering for the goblin transformation:
 * while the local player is the owner of a goblin girl, the girl is drawn in
 * first person (RenderWorldLast), her pick-up/throw animations replace the
 * vanilla hand and player-body render (RenderHandEvent/Pre cancellation).
 * <p>
 * <b>State.</b> {@code GoblinRenderer.strafeRotation/forwardRotation} are
 * derived from the player's movement input and smoothed with
 * {@link RotationHelper#lerp} — the smoothing must keep using prev/cur fields
 * or the goblin's arms jitter.
 * <p>
 * <b>Pitfall.</b> All list scans tolerate {@link ConcurrentModificationException}
 * and the "yaw -420.69" sentinel forces a render pass for the owner's goblin —
 * do not "clean up" either.
 */
public class GoblinFirstPersonRenderer {
   /// True while [#onRenderWorldLastPlayer] extracts the render state of the entity whose [IGoblin] owner is the local player.
   /// 1.12 passed this to the renderer as the magic yaw -420.69F of `renderEntity`, which 26.3 has no parameter for.
   public static boolean portOwnerView = false;

   // 1.12 RenderWorldLastEvent → SubmitCustomGeometryEvent
   @SubscribeEvent
   public void onRenderWorldLastFirstPerson(SubmitCustomGeometryEvent event) {
      Minecraft minecraft = Minecraft.getInstance();
      if (minecraft.player != null && minecraft.options.getCameraType().isFirstPerson()) {
         UUID playerUuid = minecraft.player.getUUID();
         BaseGirlEntity goblinGirl = null;

         try {
            for (BaseGirlEntity girl : BaseGirlEntity.getGirlEntityList(true)) {
               if (girl != null && !girl.isRemoved() && girl.level().isClientSide() && girl instanceof IGoblin) {
                  IGoblin iGoblin = (IGoblin)girl;
                  if (playerUuid.equals(iGoblin.getOwnerUUID())) {
                     goblinGirl = girl;
                     break;
                  }
               }
            }
         } catch (ConcurrentModificationException exception) {
         }

         if (goblinGirl != null) {
            EntityRenderer<?, ?> renderer = minecraft.getEntityRenderDispatcher().getRenderer(goblinGirl);
            if (renderer != null) {
               float partialTicks = minecraft.getDeltaTracker().getGameTimeDeltaPartialTick(false);
               Vec2 move = minecraft.player.input.getMoveVector();
               float yaw = minecraft.player.getYRot();
               GoblinRenderer.strafeRotation = (float)(move.x * GoblinRenderer.MOVEMENT_DIR_VECTOR.x);
               GoblinRenderer.strafeRotation = GoblinRenderer.strafeRotation + -(yaw - GoblinRenderer.lastPlayerYaw) * 3.0F;
               GoblinRenderer.strafeRotation = RotationHelper.lerp(GoblinRenderer.prevStrafeRotation, GoblinRenderer.strafeRotation, 0.1F);
               float pitch = -minecraft.player.getXRot();
               GoblinRenderer.forwardRotation = (float)(
                  move.y * GoblinRenderer.MOVEMENT_DIR_VECTOR.z
                     + (float)minecraft.player.getDeltaMovement().y * GoblinRenderer.MOVEMENT_DIR_VECTOR.y
               );
               GoblinRenderer.forwardRotation = GoblinRenderer.forwardRotation + -(pitch - GoblinRenderer.lastPlayerPitch) * 3.0F;
               GoblinRenderer.forwardRotation = RotationHelper.lerp(GoblinRenderer.prevForwardRotation, GoblinRenderer.forwardRotation, 0.1F);
               GoblinRenderer.renderEntityInFirstPerson(goblinGirl, partialTicks);
               GoblinRenderer.lastPlayerYaw = yaw;
               GoblinRenderer.prevStrafeRotation = GoblinRenderer.strafeRotation;
               GoblinRenderer.lastPlayerPitch = pitch;
               GoblinRenderer.prevForwardRotation = GoblinRenderer.forwardRotation;
            }
         }
      }
   }

   // 1.12 RenderWorldLastEvent: renderManager.renderEntity(entity, 0, 0, 0, yaw, partialTicks, false)
   @SubscribeEvent
   public void onRenderWorldLastPlayer(SubmitCustomGeometryEvent event) {
      Minecraft minecraft = Minecraft.getInstance();
      if (minecraft.player != null) {
         UUID playerUuid = minecraft.player.getUUID();

         try {
            for (BaseGirlEntity girl : BaseGirlEntity.getGirlEntityList(true)) {
               if (girl.level().isClientSide() && !girl.isRemoved() && girl instanceof IGoblin) {
                  IGoblin iGoblin = (IGoblin)girl;
                  if (girl.getCurrentAction() == Action.START_THROWING) {
                     float partialTicks = minecraft.getDeltaTracker().getGameTimeDeltaPartialTick(false);
                     EntityRenderDispatcher dispatcher = minecraft.getEntityRenderDispatcher();
                     girl.setLocallyRegistered(true);
                     portOwnerView = playerUuid.equals(iGoblin.getOwnerUUID());
                     EntityRenderState state;
                     try {
                        state = dispatcher.extractEntity(girl, partialTicks);
                     } finally {
                        portOwnerView = false;
                        girl.setLocallyRegistered(false);
                     }

                     // 1.12 drew it at the render origin (x, y, z = 0)
                     dispatcher.submit(state, event.getLevelRenderState().cameraRenderState, 0.0, 0.0, 0.0, event.getPoseStack(), event.getSubmitNodeCollector());
                     return;
                  }
               }
            }
         } catch (ConcurrentModificationException exception) {
         }
      }
   }

   // 1.12 RenderHandEvent (both hands) → 26.3 RenderHandEvent fires per hand
   @SubscribeEvent
   public void onRenderHand(RenderHandEvent event) {
      Minecraft minecraft = Minecraft.getInstance();
      UUID playerUuid = minecraft.player.getUUID();

      try {
         for (BaseGirlEntity girl : BaseGirlEntity.getGirlEntityList(true)) {
            if (girl instanceof IGoblin) {
               Action action = girl.getCurrentAction();
               if (action == Action.PICK_UP || action == Action.START_THROWING) {
                  IGoblin iGoblin = (IGoblin)girl;
                  UUID ownerUuid = iGoblin.getOwnerUUID();
                  if (playerUuid.equals(ownerUuid)) {
                     event.setCanceled(true);
                     break;
                  }
               }
            }
         }
      } catch (ConcurrentModificationException exception) {
      }
   }

   @SubscribeEvent
   public void onPre(RenderPlayerEvent.Pre<?> event) {
      Entity player = Minecraft.getInstance().level == null ? null : Minecraft.getInstance().level.getEntity(event.getRenderState().id);
      if (player == null) {
         return;
      }

      UUID playerUuid = player.getUUID();

      try {
         for (BaseGirlEntity girl : BaseGirlEntity.getGirlEntityList(true)) {
            if (girl instanceof IGoblin) {
               IGoblin iGoblin = (IGoblin)girl;
               Action action = girl.getCurrentAction();
               if ((action == Action.PICK_UP || action == Action.START_THROWING) && playerUuid.equals(iGoblin.getOwnerUUID())) {
                  event.setCanceled(true);
                  break;
               }
            }
         }
      } catch (ConcurrentModificationException exception) {
      }
   }

}
