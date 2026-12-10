package com.goonercraft.client.renderer;

import com.goonercraft.compat.PortIds;
import com.goonercraft.entity.LunaEntity;
import com.goonercraft.entity.LunaHookEntity;
import com.goonercraft.util.RotationHelper;
import com.mojang.blaze3d.vertex.PoseStack;
import javax.annotation.Nullable;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.item.FishingRodItem;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Renderer for {@link LunaHookEntity} — the small "heart/particle" marker entity
 * spawned around Luna during her scenes (e.g. her fishing-rod job). Renders a
 * particle-sprite quad plus, while Luna holds a non-air item, the held item
 * itself; also draws the fishing-line/leash curve from Luna's hand to the
 * particle when her main hand is empty.
 * <p>
 * <b>Luna coupling.</b> The particle glides from its spawn position to
 * Luna's hand via a progress flag on Luna ({@code zFlag}, advanced per real
 * frame) and Luna's position/yaw fields are overwritten with her target
 * position during the render — the yaw is what the fishing line math uses.
 * The whole pass is skipped while Luna is missing or her zFlag is 1 (already
 * arrived).
 * <p>
 * CLIENT-side render thread only. Position interpolation uses
 * {@link RotationHelper#lerpVec3dDouble} (PROGRESS lerp — correct here).
 */
/// [#doRenderSexEntity] has exactly the 1.12 `doRender` signature: the recovered source lost the override's name, so the compiled
/// 1.12 mod drew with it. It is called from [#submit] again, with the 1.12 conventions (pose at the camera, x/y/z =
/// entity position relative to the camera).
public class LunaHookRenderer extends EntityRenderer<LunaHookEntity, LunaHookRenderer.PortState> {
   private static final Identifier PARTICLE_TEXTURE = PortIds.of("textures/entity/fishing/fishing_hook.png");   // 1.12: the hook cell (1, 2) of textures/particle/particles.png

   public LunaHookRenderer(EntityRendererProvider.Context ctx) {
      super(ctx);
   }

   /// 26.3 renders from a state snapshot; this one keeps what the old `doRender` needs.
   public static class PortState extends EntityRenderState {
      LunaHookEntity portEntity;
      float portPartialTick;
      float portYaw;
   }

   @Override
   public PortState createRenderState() {
      return new PortState();
   }

   @Override
   public void extractRenderState(LunaHookEntity entity, PortState state, float partialTick) {
      super.extractRenderState(entity, state, partialTick);
      state.portEntity = entity;
      state.portPartialTick = partialTick;
      state.portYaw = entity.getYRot(partialTick);
   }

   @Override
   public void submit(PortState state, PoseStack poseStack, SubmitNodeCollector collector, CameraRenderState camera) {
      if (state.portEntity != null && Minecraft.getInstance().player != null) {
         double x = state.x - camera.pos.x;
         double y = state.y - camera.pos.y;
         double z = state.z - camera.pos.z;
         poseStack.pushPose();
         poseStack.translate(-x, -y, -z);
         this.doRenderSexEntity(state.portEntity, x, y, z, state.portYaw, state.portPartialTick, poseStack, collector, camera, state.lightCoords);
         poseStack.popPose();
      }
      super.submit(state, poseStack, collector, camera);
   }

   @Override
   protected AABB getBoundingBoxForCulling(LunaHookEntity entity, float partialTicks) {
      return entity.getRenderBoundingBox();
   }

   @Override
   protected boolean affectedByCulling(LunaHookEntity entity) {
      return !entity.ignoreFrustumCheck;
   }

   /**
    * Main render (see class javadoc): billboarded particle quad (with optional
    * held-item and outline-mode support), then the fishing line from Luna's
    * hand (anchored at her target position) to the particle when her hand is
    * empty. Temporarily rewrites Luna's pos/yaw fields and restores nothing —
    * the entity code tolerates the overwrite, do not "fix" it.
    */
   /// Old drawing code (GL matrix → `poseStack`, Tessellator → [PortGeoBuffer]).
   public void doRenderSexEntity(
      LunaHookEntity entity, double x, double y, double z, float entityYaw, float partialTicks, PoseStack poseStack, SubmitNodeCollector collector,
      CameraRenderState camera, int light
   ) {
      LunaEntity luna = entity.getOwnerLuna();
      if (luna != null && luna.zFlag != 1.0F) {
         luna.fishingHook = entity;
         ItemStack heldItem = luna.getEntityData().get(LunaEntity.CAUGHT_ITEM);
         if (!heldItem.getItem().equals(Items.AIR)) {
            float fps = Minecraft.getInstance().getFps();
            if (fps == 0.0F) {
               fps = 0.1F;
            }

            luna.zFlag += 60.0F / fps * 0.01666F * 2.0F;
            luna.zFlag = Math.min(1.0F, luna.zFlag);
            LocalPlayer localPlayer = Minecraft.getInstance().player;
            Vec3 localPlayerPos = RotationHelper.lerpVec3dDouble(new Vec3(localPlayer.xOld, localPlayer.yOld, localPlayer.zOld), localPlayer.position(), partialTicks);
            Vec3 entityPos = new Vec3(x, y, z);
            Vec3 lunaPos = RotationHelper.lerpVec3dDouble(
               new Vec3(luna.xOld, luna.yOld + 0.875, luna.zOld), luna.position().add(0.0, 0.875, 0.0), partialTicks
            );
            lunaPos = lunaPos.subtract(localPlayerPos);
            entityPos = RotationHelper.lerpVec3dDouble(entityPos, lunaPos, luna.zFlag);
            x = entityPos.x;
            y = entityPos.y;
            z = entityPos.z;
         } else {
            luna.zFlag = 0.0F;
         }

         PortGeoBuffer buffer = new PortGeoBuffer(poseStack, collector, light, OverlayTexture.NO_OVERLAY, RenderTypes::entityCutout);
         poseStack.pushPose();
         poseStack.translate((float)x, (float)y, (float)z);
         poseStack.scale(0.5F, 0.5F, 0.5F);
         buffer.bindTexture(PARTICLE_TEXTURE);
         // old rotate(180 - playerViewY, Y) + rotate(-playerViewX, X): face the camera
         poseStack.rotate(camera.orientation);
         if (!heldItem.getItem().equals(Items.AIR)) {
            poseStack.scale(2.0F, 2.0F, 2.0F);
            poseStack.translate(0.0F, -0.2F, 0.0F);
            buffer.renderItem(luna, heldItem, ItemDisplayContext.THIRD_PERSON_RIGHT_HAND);
            poseStack.translate(0.0F, 0.2F, 0.0F);
            poseStack.scale(0.5F, 0.5F, 0.5F);
         }

         buffer.bindTexture(PARTICLE_TEXTURE);
         buffer.begin(PortGeoBuffer.QUADS);
         buffer.pos(-0.5, -0.5, 0.0).tex(0.0, 1.0).normal(0.0F, 1.0F, 0.0F).endVertex();
         buffer.pos(0.5, -0.5, 0.0).tex(1.0, 1.0).normal(0.0F, 1.0F, 0.0F).endVertex();
         buffer.pos(0.5, 0.5, 0.0).tex(1.0, 0.0).normal(0.0F, 1.0F, 0.0F).endVertex();
         buffer.pos(-0.5, 0.5, 0.0).tex(0.0, 0.0).normal(0.0F, 1.0F, 0.0F).endVertex();
         buffer.draw();
         poseStack.popPose();
         int handSide = luna.getMainArm() == HumanoidArm.RIGHT ? 1 : -1;
         ItemStack mainhandItem = luna.getMainHandItem();
         if (!(mainhandItem.getItem() instanceof FishingRodItem)) {
            handSide = -handSide;
         }

         luna.setYRot(luna.getYawRotation());
         luna.yBodyRot = luna.getYawRotation();
         Vec3 target = luna.getTargetPosition();
         luna.setPosRaw(target.x, target.y, target.z);
         luna.xo = target.x;
         luna.yo = target.y;
         luna.zo = target.z;
         float yawRadians = (luna.yBodyRotO + (luna.yBodyRot - luna.yBodyRotO) * partialTicks) * (float) (Math.PI / 180.0);
         double sinYaw = Mth.sin(yawRadians);
         double cosYaw = Mth.cos(yawRadians);
         double handOffset = handSide * 0.35;
         double handX = luna.xo + (luna.getX() - luna.xo) * partialTicks - cosYaw * handOffset - sinYaw * 0.8;
         double handY = luna.yo + luna.getEyeHeight() + (luna.getY() - luna.yo) * partialTicks - 0.45;
         double handZ = luna.zo + (luna.getZ() - luna.zo) * partialTicks - sinYaw * handOffset + cosYaw * 0.8;
         double sneakOffset = luna.isShiftKeyDown() ? -0.1875 : 0.0;
         double particleX = entity.xo
            + (entity.getX() - entity.xo) * partialTicks
            - Math.sin((luna.getYawRotation() + 90.0F) * (Math.PI / 180.0)) * 0.1896224320030116
            - Math.sin(luna.getYawRotation().floatValue() * (Math.PI / 180.0)) * 0.08742380916962415;
         double particleY = entity.yo + (entity.getY() - entity.yo) * partialTicks + 0.25 + -0.5;
         double particleZ = entity.zo
            + (entity.getZ() - entity.zo) * partialTicks
            + Math.cos((luna.getYawRotation() + 90.0F) * (Math.PI / 180.0)) * 0.1896224320030116
            + Math.cos(luna.getYawRotation().floatValue() * (Math.PI / 180.0)) * 0.08742380916962415;
         double lineDx = (float)(handX - particleX);
         double lineDy = (float)(handY - particleY) + sneakOffset;
         double lineDz = (float)(handZ - particleZ);
         if (heldItem.getItem().equals(Items.AIR)) {
            // old line strip (mode 3) as line pairs
            buffer.begin(PortGeoBuffer.LINES);
            Vec3 previous = null;

            for (int segment = 0; segment <= 16; segment++) {
               float progress = segment / 16.0F;
               Vec3 point = new Vec3(x + lineDx * progress, y + lineDy * (progress * progress + progress) * 0.5 + 0.25, z + lineDz * progress);
               if (previous != null) {
                  buffer.pos(previous.x, previous.y, previous.z).color(0, 0, 0, 255).endVertex();
                  buffer.pos(point.x, point.y, point.z).color(0, 0, 0, 255).endVertex();
               }

               previous = point;
            }

            buffer.draw();
         }
      }
   }

   @Nullable
   protected Identifier getEntityTexture(LunaHookEntity entity) {
      return PARTICLE_TEXTURE;
   }

}
