package com.goonercraft.client.renderer;

import com.geckolib.cache.model.cuboid.GeoCube;
import com.geckolib.model.GeoModel;
import com.geckolib.renderer.base.RenderPassInfo;
import com.goonercraft.util.RgbaColor;
import com.goonercraft.client.model.PortBone;
import com.goonercraft.client.model.GalathNpcModel;
import com.goonercraft.client.model.ManglelieNpcModel;
import com.goonercraft.client.model.GirlAnimationProcessor;
import com.goonercraft.client.renderer.api.IGirlRenderer;
import com.goonercraft.compat.PortIds;
import com.goonercraft.entity.BaseGirlEntity;
import com.goonercraft.entity.BodyParts;
import com.goonercraft.entity.GalathEntity;
import com.goonercraft.entity.api.IGalath;
import com.goonercraft.entity.Action;
import com.goonercraft.util.RotationHelper;
import com.goonercraft.util.ThreadNames;
import com.goonercraft.util.Vector2f;
import com.goonercraft.util.VectorMath;
import com.goonercraft.util.Vector3fSpecial;
import com.goonercraft.util.TrigMath;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import java.util.Collections;
import java.util.HashSet;
import java.util.Objects;
import java.util.Set;
import java.util.WeakHashMap;
import javax.annotation.Nullable;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;

/**
 * Renderer for Galath (the demon/dragon girl). Beyond the standard girl
 * pipeline it renders: a flight dash trajectory
 * ({@link #getDashPosition} + first-person dash POV), animated wing meshes and
 * star rings, hair ribbons, the coin on the coin bone during GIVE_COIN, sword
 * / pussy-licking / morning-blowjob ribbon effects, and Manglelie interaction
 * poses.
 * <p>
 * <b>Dash.</b> {@link #doRenderGalath} resolves the dash target position
 * (lerped to the target entity, 24..32 ticks of approach then a hold at 1.5
 * blocks) and pins it as the render target before the normal render; the POV
 * wing meshes are drawn in a second pass. This is what makes the rape/dash
 * scene look like Galath flying at the player.
 * <p>
 * <b>Custom passes.</b> {@link #renderModelBuffer} renders body, coin
 * (GIVE_COIN effect), steve (player skin) and body2 (Manglelie texture) bones
 * in separate buffer flushes; wing meshes are built from cached
 * {@code wingRV...}/{@code wingLV...} bone offsets with the mod's line texture.
 * <p>
 * <b>Pose bones.</b> {@link #onBoneProcessing} adds hair-follow, blowjob
 * oscillation, rape-charge arm aim and sword/tongue ribbons (see the ribbon
 * helpers). Position interpolation uses {@link RotationHelper#lerpVec3dDouble}
 * (PROGRESS lerp — correct here).
 * <p>
 * CLIENT-side render thread only.
 */
/// The 1.12 overrides of [GirlRenderer]'s hooks are declared under other names here (`getWingColor`, `renderMasterbateEffect`, `doRenderGalath`,
/// `getBoneWorldPosGalath`); the `@Override` methods marked "Port bridge" route the base hooks to them.
public class GalathRenderer extends GirlRenderer<GalathEntity> implements IGirlRenderer {
   public static final int WING_VERTICES_COUNT = 14;
   public static final HashSet<String> BLACKLISTED_BONES = new HashSet<String>() {
      {
         this.add("static");
         this.add("turnable");
         this.add("slip");
         this.add("boobs");
         this.add("booty");
         this.add("vagina");
         this.add("fuckhole");
         this.add("futaBallLR");
         this.add("futaBallLL");
         this.add("coin");
         this.add("pentagram");
      }
   };
   public static final Vector3fSpecial ZERO_OFFSET = new Vector3fSpecial(0.0F, 0.0F, 0.0F);
   static final RgbaColor RIBBON_COLOR_A = new RgbaColor(152, 45, 62, 255);
   static final RgbaColor RIBBON_COLOR_B = new RgbaColor(84, 66, 88, 255);
   static final Vector2f TEXTURE_UV_A = new Vector2f(0.25F, 0.125F);
   static final Vector2f TEXTURE_UV_B = new Vector2f(0.375F, 0.125F);
   static final float TEXTURE_UV_HEIGHT = 0.125F;
   static final Identifier STAR_TEXTURE = PortIds.of("goonercraft", "textures/star.png");
   static final RibbonRenderer.RibbonConfig RIBBON_CONFIG_A = new RibbonRenderer.RibbonConfig(
      RIBBON_COLOR_A,
      0.1F,
      12,
      0.035F,
      (progress, time) -> (float)(Math.sin(time * 0.3 + -0.2 * progress) * 15.0),
      (progress, time) -> (float)(Math.sin(time * -0.15 + -0.2 * progress) * 3.0),
      (progress, time) -> 0.0F,
      0.03F,
      0.005F
   );
   static final RibbonRenderer.RibbonConfig RIBBON_CONFIG_B = new RibbonRenderer.RibbonConfig(
      RIBBON_COLOR_A,
      0.0F,
      12,
      0.0F,
      (progress, time) -> (float)(Math.sin(time * 0.3 + -0.2 * progress) * 15.0),
      (progress, time) -> (float)(Math.sin(time * -0.15 + -0.2 * progress) * 3.0),
      (progress, time) -> 0.0F,
      0.03F,
      0.005F
   );
   /// Entities whose overlay ([#renderDashPov]) was requested during this frame's extraction; drawn in the post render pass.
   static final Set<BaseGirlEntity> PORT_OVERLAY = Collections.newSetFromMap(new WeakHashMap<>());
   boolean initialized = false;
   float animationProgress = 0.0F;

   public GalathRenderer(EntityRendererProvider.Context ctx, GeoModel<?> model, double shadowSize) {
      super(ctx, model, shadowSize);
   }

   /// Old `Minecraft.getMinecraft().getRenderPartialTicks()`.
   static float portPartialTicks() {
      return mc.getDeltaTracker().getGameTimeDeltaPartialTick(false);
   }

   /// Her model while the summon rebuilds it or the desummon takes it apart ([GalathVfx#cube]).
   @Override
   public void renderCubeGeometry(PortGeoBuffer buffer, GeoCube cube, float r, float g, float b, float a, double textureVOffset) {
      float[] tint = GalathVfx.cube(this.renderEntity, cube);
      if (tint == null) {
         super.renderCubeGeometry(buffer, cube, r, g, b, a, textureVOffset);
      } else if (tint.length == 3) {
         super.renderCubeGeometry(buffer, cube, r * tint[0], g * tint[1], b * tint[2], a, textureVOffset);
      }
   }

   /// Port bridge: base hook `getAdditionalOverlayColor` → `getWingColor`.
   @Nullable
   @Override
   protected Vector3fSpecial getAdditionalOverlayColor(GalathEntity entity) {
      return this.getWingColor(entity);
   }

   /// Port bridge: base hook `onBoneRenderStart` → `renderMasterbateEffect`.
   @Override
   protected void onBoneRenderStart(GalathEntity entity) {
      this.renderMasterbateEffect(entity);
   }

   /// Port bridge: base hook `doRenderEntity` (old `doRender` body) → `doRenderGalath`.
   @Override
   public void doRenderEntity(GalathEntity entity, double x, double y, double z, float entityYaw, float partialTicks) {
      this.doRenderGalath(entity, x, y, z, entityYaw, partialTicks);
   }

   /// Port bridge: base hook `getBoneWorldPos` → `getBoneWorldPosGalath`.
   @Override
   protected Vec3 getBoneWorldPos(GalathEntity entity, float partialTicks, Vec3 pos) {
      return this.getBoneWorldPosGalath(entity, partialTicks, pos);
   }

   /**
    * Wing color while Galath is corrupted ({@code nude} flag): {@code null} in
    * the preload world or when corrupted (use default), else black
    * ({@link #ZERO_OFFSET}).
    */
   @Nullable
   protected Vector3fSpecial getWingColor(GalathEntity galath) {
      return galath.nude ? null : ZERO_OFFSET;
   }

   /**
    * Merges the mod's custom-part bones + Manglelie's blacklist into the
    * static blacklist once (single-init guard), so no bone is drawn twice.
    */
   @Override
   public HashSet<String> getBlacklistedBones() {
      if (!this.initialized) {
         BLACKLISTED_BONES.addAll(BodyParts.CUSTOM_PART_BONES);
         BLACKLISTED_BONES.addAll(ManglelieRenderer.BLACKLISTED_BONES);
         this.initialized = true;
      }

      return BLACKLISTED_BONES;
   }

   @Override
   protected void drawOverlayLines(PortGeoBuffer buffer, BaseGirlEntity girl, Vector3fSpecial color, float lineWidth) {
      renderGirlTint(buffer, girl, color, lineWidth);
   }

   protected void renderMasterbateEffect(GalathEntity galath) {
      if (galath.getCurrentAction() == Action.MASTERBATE) {
         float yaw = galath.getYawRotation();
         galath.setYRot(yaw);
         galath.yBodyRotO = yaw;
         galath.yBodyRot = yaw;
         galath.yHeadRotO = yaw;
         galath.yHeadRot = yaw;
      }
   }

   /**
    * Main render: resolves the dash target position (see
    * {@link #getDashPosition}) and flight/rape-charge yaw effects, then runs
    * the normal girl pipeline followed by the dash POV (wing meshes + Galath
    * geometry) and, while hugging Manglelie, her POV render.
    */
   public void doRenderGalath(GalathEntity galath, double x, double y, double z, float entityYaw, float partialTicks) {
      Vec3 dashPos = getDashPosition(galath, partialTicks);
      if (dashPos != null) {
         galath.setTargetPositionDirect(dashPos);
      }

      galath.dashTargetPos = dashPos;
      GalathEntity.getAimYaw(galath, partialTicks);
      this.renderFlightEffect(galath);
      this.renderRapeCharge(galath);
      super.doRenderEntity(galath, x, y, z, entityYaw, partialTicks);
      renderDashPov(galath, partialTicks);
      // `ManglelieRenderer.renderMangleliePov` (draws into `tempBuffer`) runs right after the overlay in the post render pass ([#portDrawOverlay]).
   }

   void renderRapeCharge(GalathEntity galath) {
      if (galath.getCurrentAction() == Action.RAPE_CHARGE) {
         galath.yBodyRot = galath.getYawRotation();
         galath.yBodyRotO = galath.yBodyRot;
      }
   }

   /**
    * Flight yaw effect: when the flight flag is set and Galath is moving, the
    * yaw follows her movement direction (atan2 of the delta); when hovering
    * it holds the last direction, so she doesn't spin while bobbing.
    */
   void renderFlightEffect(GalathEntity galath) {
      if (galath.getDataManager().get(GalathEntity.KNOCKED_DOWN)) {
         Vec3 lastPos = new Vec3(galath.xOld, galath.yOld, galath.zOld);
         Vec3 motion = galath.getPositionVector().subtract(lastPos);
         boolean isHovering = Math.abs(motion.x) + Math.abs(motion.z) < 0.05F;
         if (isHovering) {
            galath.yBodyRot = this.animationProgress;
            galath.yBodyRotO = this.animationProgress;
         } else {
            float yaw = (float)(TrigMath.sinDegrees(Math.atan2(motion.z, motion.x)) - 90.0);
            galath.yBodyRot = yaw;
            galath.yBodyRotO = yaw;
            this.animationProgress = yaw;
         }
      }
   }

   /**
    * Dash trajectory: for dash progress 24..32 lerps from the current position
    * to a point 3 blocks behind the target's eyes (8-tick window), for 32..54
    * holds 1.5 blocks behind the target; otherwise {@code null}. Also arms
    * the dash timing fields. {@code getSwordAttackTick()} == -1 resets and disables the dash.
    */
   @Nullable
   public static Vec3 getDashPosition(GalathEntity galath, float partialTicks) {
      float dashProgress = galath.getSwordAttackTick();
      if (dashProgress == -1.0F) {
         return null;
      }

      LivingEntity target = galath.getTargetEntity();
      if (target == null) {
         return null;
      }

      return null;   // her sword dash moves her for real now ([GalathFlightData#ATTACK_SWORD]): nothing pins her to the target
   }

   /**
    * First-person dash POV: draws the Galath geometry, wing effect, wing
    * geometry and wing mesh at the local player (culling/lighting disabled
    * around the pass). This is what the player sees during the dash scene.
    */
   /// Old immediate draw right after the model. The 26.3 renderers can only draw while submitting, so this marks
   /// `girl`; the overlay is drawn by [#portDrawOverlay] from the post render pass of the entity's renderer.
   public static void renderDashPov(BaseGirlEntity girl, float partialTicks) {
      PORT_OVERLAY.add(girl);
   }

   /// Draws the overlay requested with [#renderDashPov] for the entity of this pass (renderers call it from `postRenderPass`).
   public static void portDrawOverlay(GirlRenderer<?> renderer, RenderPassInfo<PortGeoEntityState> renderPassInfo, SubmitNodeCollector renderTasks) {
      PortGeoEntityState state = renderPassInfo.renderState();
      BaseGirlEntity girl = state.portEntity;
      if (girl != null && PORT_OVERLAY.remove(girl)) {
         PortGeoBuffer buffer = new PortGeoBuffer(
            renderPassInfo.poseStack(), renderTasks, renderPassInfo.packedLight(), renderPassInfo.packedOverlay(), renderer::portRenderType
         );
         renderDashPov(buffer, new Vec3(state.x, state.y, state.z), girl, state.portPartialTick);
         if (girl instanceof GalathEntity galath && galath.isHuggingManglelie()) {
            PortGeoBuffer previous = tempBuffer;
            tempBuffer = buffer;
            ManglelieRenderer.renderMangleliePov(galath, state.portPartialTick);
            tempBuffer = previous;
         }
      }
   }

   @Override
   public void postRenderPass(RenderPassInfo<PortGeoEntityState> renderPassInfo, SubmitNodeCollector renderTasks) {
      portDrawOverlay(this, renderPassInfo, renderTasks);
      PortGeoEntityState vfxState = renderPassInfo.renderState();
      if (vfxState.portEntity instanceof GalathEntity galath) {
         GalathVfx.render(new PortGeoBuffer(renderPassInfo.poseStack(), renderTasks, renderPassInfo.packedLight(), renderPassInfo.packedOverlay(), this::portRenderType), galath);
      }

      super.postRenderPass(renderPassInfo, renderTasks);
   }

   /// The body of the old `renderDashPov` (`origin` = world position of the pose stack's origin).
   public static void renderDashPov(PortGeoBuffer buffer, Vec3 origin, BaseGirlEntity girl, float partialTicks) {
      LocalPlayer player = mc.player;
      if (player != null) {
         PoseStack poseStack = buffer.poseStack();
         poseStack.pushPose();
         // GalathGeometryRender.renderGalathGeometry translates from the player's position (the old GL origin) to the entity.
         Vec3 cameraPos = RotationHelper.lerpVec3dDouble(new Vec3(player.xOld, player.yOld, player.zOld), player.position(), partialTicks);
         Vec3 toPlayer = cameraPos.subtract(origin);
         poseStack.translate(toPlayer.x, toPlayer.y, toPlayer.z);
         GalathGeometryRender.renderGalathGeometry(poseStack, mc, girl, partialTicks);
         buffer.bindTexture(LINE_TEXTURE);
         if (!GalathVfx.hidesOverlay(girl)) {
            // her hair down to her breasts is cubes of her model now (tools/galath_hair.py)
            renderWingGeometry(girl, buffer, partialTicks);
            // her wing skin is cubes of her model now (tools/galath_wings.py): no drawn skin
         }

         poseStack.popPose();
      }
   }

   /**
    * Renders the wing star ring (line circle + star quads at the {@code stars}
    * bone) rotating with world time — the visual effect of the wing
    * animation. Skipped when the effects flag is hidden.
    */
   static void renderWingGeometry(BaseGirlEntity girl, PortGeoBuffer buffer, float partialTicks) {
      if (girl instanceof GalathEntity) {
         if (girl.getDataManager().get(GalathEntity.KNOCKED_DOWN)) {
            if (!girl.getDataManager().get(GalathEntity.DEFEATED)) {
               PoseStack poseStack = buffer.poseStack();
               poseStack.pushPose();
               Vec3 starsOffset = girl.getCachedBoneOffset("stars");
               poseStack.translate(starsOffset.x, starsOffset.y, starsOffset.z);
               float time = (float)mc.level.getGameTime() + partialTicks;
               float rotX = (float)(Math.sin(time * 0.2) * 5.0);
               float rotZ = (float)(Math.cos(time * 0.2) * 5.0);
               float rotY = (float)(time * 3.0);
               poseStack.rotateDegrees(Axis.XP, rotX);
               poseStack.rotateDegrees(Axis.YP, rotY);
               poseStack.rotateDegrees(Axis.ZP, rotZ);
               float step = TrigMath.toRadians(9.0);
               Vector3fSpecial starColor = GalathEntity.STAR_COLOR;
               buffer.bindTexture(LINE_TEXTURE);
               // 1.12 GL_LINE_STRIP: consecutive points joined as line segments.
               buffer.begin(PortGeoBuffer.LINES);
               buffer.lineWidth(getRenderOffset(girl, partialTicks, 1.0F, 3.0F));
               boolean first = true;
               double lastX = 0.0;
               double lastZ = 0.0;

               for (float angle = 0.0F; angle < Math.PI * 2; angle += step) {
                  double sinAngle = Math.sin(angle) * 0.3F;
                  double cosAngle = Math.cos(angle) * 0.3F;
                  if (!first) {
                     buffer.pos(lastX, 0.0, lastZ).tex(0.0, 0.0).color(starColor.x, starColor.y, starColor.z, 1.0F).endVertex();
                     buffer.pos(sinAngle, 0.0, cosAngle).tex(0.0, 0.0).color(starColor.x, starColor.y, starColor.z, 1.0F).endVertex();
                  }

                  first = false;
                  lastX = sinAngle;
                  lastZ = cosAngle;
               }

               buffer.draw();
               buffer.bindTexture(STAR_TEXTURE);
               buffer.begin(PortGeoBuffer.QUADS);
               step = TrigMath.toRadians(60.0);

               for (float angle2 = 0.0F; angle2 < Math.PI * 2; angle2 += step) {
                  double sinAngle2 = Math.sin(angle2) * 0.3F;
                  double cosAngle2 = Math.cos(angle2) * 0.3F;
                  buffer.pos(sinAngle2 - 0.1F, 0.1F, cosAngle2).tex(0.0, 0.0).color(1.0F, 1.0F, 1.0F, 1.0F).endVertex();
                  buffer.pos(sinAngle2 + 0.1F, 0.1F, cosAngle2).tex(1.0, 0.0).color(1.0F, 1.0F, 1.0F, 1.0F).endVertex();
                  buffer.pos(sinAngle2 + 0.1F, -0.1F, cosAngle2).tex(1.0, 1.0).color(1.0F, 1.0F, 1.0F, 1.0F).endVertex();
                  buffer.pos(sinAngle2 - 0.1F, -0.1F, cosAngle2).tex(0.0, 1.0).color(1.0F, 1.0F, 1.0F, 1.0F).endVertex();
               }

               buffer.draw();
               poseStack.popPose();
            }
         }
      }
   }

   /**
    * Renders the animated wing mesh: two 14-point line strips built from the
    * cached {@code wingRV<0..13>}/{@code wingLV<0..13>} bone offsets, drawn
    * with the Galath texture. Only when wings are animated.
    */
   public static void renderWingMesh(BaseGirlEntity girl, PortGeoBuffer buffer) {
      // Port: 1.12 cast unconditionally; ManglelieEntity (no IGalath) reaches this when drawn on its own → ClassCastException
      if (girl instanceof IGalath winged && winged.areWingsAnimated()) {
         buffer.bindTexture(GalathNpcModel.GALATH_TEXTURE);
         Vec3[] rightWing = new Vec3[14];
         Vec3[] leftWing = new Vec3[14];

         for (int i = 0; i < 14; i++) {
            rightWing[i] = girl.getCachedBoneOffset("wingRV" + i);
            leftWing[i] = girl.getCachedBoneOffset("wingLV" + i);
         }

         renderLineStrip(buffer, rightWing);
         renderLineStrip(buffer, leftWing);
      }
   }

   /// One vertex of [#renderLineStrip] (old `buffer.pos(p).tex(u, v).color(255, 255, 255, 255).endVertex()`).
   static void portVertex(PortGeoBuffer buffer, Vec3 point, double u, double v) {
      buffer.pos(point.x, point.y, point.z)
         .tex(u, v)
         .color(255, 255, 255, 255)
         .endVertex();
   }

   /**
    * Emits the two wing strip triangles (quads 0-1-2-11-12-13 and 3..10) with
    * the ribbon texture UVs.
    */
   /// Her wing skin between the fingers: the triangles at the wing's root (0-1-2, 11-12-13) and the quad strip between
   /// the fingers (3..10), from a solid patch of her membrane texture (the 1.12 mapping took a patch with a curved cut out
   /// of it, so the skin showed jagged notches and holes), on both faces.
   static final float SKIN_U0 = 0.40F, SKIN_V0 = 0.135F, SKIN_U1 = 0.44F, SKIN_V1 = 0.175F;

   static void renderLineStrip(PortGeoBuffer buffer, Vec3[] points) {
      int[][] quads = {{0, 1, 2, 2}, {11, 12, 13, 13}, {3, 4, 5, 6}, {7, 8, 9, 10}};
      double[][] uv = {{SKIN_U0, SKIN_V1}, {SKIN_U0, SKIN_V0}, {SKIN_U1, SKIN_V0}, {SKIN_U1, SKIN_V1}};
      buffer.begin(PortGeoBuffer.QUADS);
      for (int[] q : quads) {
         for (int j = 0; j < 4; j++) {
            portVertex(buffer, points[q[j]], uv[j][0], uv[j][1]);
         }
         for (int j = 3; j >= 0; j--) {
            portVertex(buffer, points[q[j]], uv[j][0], uv[j][1]);
         }
      }
      buffer.draw();
   }

   /**
    * Galath's model pass: renders body, then the coin bone effect (GIVE_COIN),
    * then the steve (skin) bone and the body2 bone with Manglelie's texture —
    * each in its own buffer flush.
    */
   @Override
   protected void renderModelBuffer(GirlAnimationProcessor<?> model, PortGeoBuffer buffer, GalathEntity galath, float r, float g, float b, float a, float scale) {
      PortBone topBone = model.topLevelBones().get(0);
      PortBone bodyBone = null;
      PortBone coinBone = null;
      PortBone steveBone = null;
      PortBone body2Bone = null;

      for (PortBone bone : topBone.childBones) {
         switch (bone.getName()) {
            case "steve":
               steveBone = bone;
               break;
            case "body":
               bodyBone = bone;
               break;
            case "coin":
               coinBone = bone;
               break;
            case "body2":
               body2Bone = bone;
         }
      }

      MATRIX_STACK.push();
      MATRIX_STACK.translate(topBone);
      MATRIX_STACK.moveToPivot(topBone);
      MATRIX_STACK.rotate(topBone);
      MATRIX_STACK.scale(topBone);
      MATRIX_STACK.moveBackFromPivot(topBone);
      this.renderRecursively(buffer, bodyBone, r, g, b, a);
      buffer.draw();
      this.renderBoneEffect(buffer, coinBone, galath, scale);
      buffer.begin(PortGeoBuffer.QUADS);

      buffer.bindTexture(this.getSkinTexture(this.renderEntity));

      this.renderRecursively(buffer, steveBone, r, g, b, this.renderEntity.getRenderScaleFactor());
      buffer.draw();
      this.renderCondom(buffer);
      if (body2Bone != null) {
         buffer.begin(PortGeoBuffer.QUADS);
         buffer.bindTexture(ManglelieNpcModel.MANGLELIE_TEXTURE);
         this.renderRecursively(buffer, body2Bone, r, g, b, this.renderEntity.getRenderScaleFactor());
         buffer.draw();
      }

      MATRIX_STACK.pop();
   }

   /**
    * Pose-bone processing: hair follows the head pitch (hairBack,
    * hairDownSideL/R), blowjob/morning-pose oscillations on head/head3/iris
    * bones, the sword held during sword actions ({@code weapon} bone when
    * {@code renderSword}), tongue/mangTongue ribbon effects, rape-charge arm aim at the
    * target, and — while hugging Manglelie — her skirt-follow transform.
    */
   @Override
   protected void onBoneProcessing(PortGeoBuffer buffer, String boneName, PortBone bone) {
      switch (boneName) {
         case "hairBack":
            if (!mc.isPaused()) {
               PortBone headBone2 = this.renderEntity.getAnimationProcessor().getBone("head");
               float headPitchDegrees2 = TrigMath.toDegrees(headBone2.getRotationX());
               if (headPitchDegrees2 < 0.0F) {
                  bone.setRotationX(TrigMath.wrapDegrees(-headPitchDegrees2));
               } else {
                  float tiltProgress = Math.min(1.0F, headPitchDegrees2 / 45.0F);
                  bone.setRotationX(TrigMath.wrapDegrees(-headPitchDegrees2));
                  bone.setPositionY(bone.getPositionY() + tiltProgress * 1.5F);
               }
            }
            break;
         case "hairDownSideL":
         case "hairDownSideR":
            if (!mc.isPaused()) {
               PortBone headBone = this.renderEntity.getAnimationProcessor().getBone("head");
               float headPitchDegrees = TrigMath.toDegrees(headBone.getRotationX());
               if (headPitchDegrees < 0.0F) {
                  bone.setRotationX(TrigMath.wrapDegrees(-headPitchDegrees / 2.0F));
               } else {
                  float tiltProgress2 = Math.min(1.0F, headPitchDegrees / 45.0F);
                  bone.setRotationX(TrigMath.wrapDegrees(-headPitchDegrees));
                  bone.setPositionY(bone.getPositionY() + tiltProgress2);
               }
            }
            break;
         case "head":
            this.handleBlowjobBone(bone);
            Action action = this.renderEntity.getCurrentAction();
            if (action == Action.FLY || action == Action.ATTACK_SWORD) {
               LivingEntity target2 = this.renderEntity.getTargetEntity();
               if (target2 != null) {
                  float partialTicks = portPartialTicks();
                  Vec3 girlPos = RotationHelper.lerpVec3dDouble(new Vec3(this.renderEntity.xOld, this.renderEntity.yOld, this.renderEntity.zOld), this.renderEntity.getPositionVector(), partialTicks);
                  Vec3 targetPos = RotationHelper.lerpVec3dDouble(new Vec3(target2.xOld, target2.yOld, target2.zOld), this.renderEntity.getPositionVector(), partialTicks);
                  Vec3 delta2 = girlPos.subtract(targetPos);
                  float forwardZ = (float)VectorMath.rotateByYaw(delta2, this.renderEntity.yBodyRot).z;
                  float unusedAimPitch = (float)Math.atan2(delta2.y, forwardZ);
               }
            }
            break;
         case "tongue":
            this.renderPussyLickingBone(buffer, bone);
            break;
         case "mangTongue":
            this.renderMorningBlowjobBone(buffer, bone);
            break;
         case "head3":
            this.handleMorningPose(bone);
            break;
         case "irisL":
         case "irisR":
            this.handleMorningBlowjob(bone);
            break;
         case "irsisFaceR2":
         case "irsisFaceR3":
            this.handleBlowjobState(bone);
            break;
         case "armL":
         case "armR":
            if (this.renderEntity.getCurrentAction() == Action.RAPE_CHARGE) {
               LivingEntity target = this.renderEntity.getTargetEntity();
               if (target != null) {
                  float yaw = this.renderEntity.yBodyRot;
                  Vec3 delta = target.position().subtract(this.renderEntity.getPositionVector());
                  delta = VectorMath.rotateByYaw(delta, yaw);
                  double clampedX = -ThreadNames.clampDouble(delta.x, -1.0, 1.0);
                  bone.setRotationZ(bone.getRotationZ() + TrigMath.toRadians(45.0 * clampedX));
               }
            }
      }

      if (this.renderEntity.isHuggingManglelie()) {
         ManglelieRenderer.applyBoneTransform(this.renderEntity, boneName, bone, true);
      }
   }

   /**
    * Tongue-bone effect: pussy-licking/masturbating actions draw the sword
    * ribbon; the morning-blowjob draws its own ribbon (with fade-out while
    * {@code morningSoftIntro()} is active).
    */
   void renderPussyLickingBone(PortGeoBuffer buffer, PortBone bone) {
      if (Action.isAnyAction(this.renderEntity, Action.PUSSY_LICKING, Action.MASTERBATE_SITTING)) {
         this.renderSwordBone(buffer, bone);
      } else if (Action.isAnyAction(this.renderEntity, Action.MORNING_BLOWJOB_SLOW)) {
         this.renderBoneBlowjob(buffer, bone);
      }
   }

   /// The morning blowjob's slow -> fast intro (`bed_soft`) is playing: Manglelie's head fades out of the scene.
   boolean morningSoftIntro() {
      return Action.isAnyAction(this.renderEntity, Action.MORNING_BLOWJOB_FAST) && this.renderEntity.scenes().playingIntro();
   }

   void renderMorningBlowjobBone(PortGeoBuffer buffer, PortBone bone) {
      if (Action.isAnyAction(this.renderEntity, Action.MORNING_BLOWJOB_SLOW) || this.morningSoftIntro()) {
         float fade = this.morningSoftIntro() ? 1.0F - Math.min(0.29F, Action.getActionTickSeconds(this.renderEntity, portPartialTicks())) / 0.29F : 1.0F;
         this.renderBoneAction(buffer, bone, fade);
         buffer.bindTexture(ManglelieNpcModel.MANGLELIE_TEXTURE);
      }
   }

   /**
    * Sway for the morning-blowjob head pose: slow sine on yaw/pitch, scaled
    * down while the intro ({@code morningSoftIntro()}) fades in.
    */
   void handleMorningPose(PortBone bone) {
      if (Action.isAnyAction(this.renderEntity, Action.MORNING_BLOWJOB_SLOW, Action.MORNING_BLOWJOB_FAST)) {
         if (!mc.isPaused()) {
            float time = mc.player.tickCount + portPartialTicks();
            float yawSway = (float)(Math.sin(time * 0.1F) * 0.1F) + 0.2F;
            float pitchSway = (float)Math.sin(time * 0.1F) * 0.1F;
            if (Action.isAnyAction(this.renderEntity, Action.MORNING_BLOWJOB_SLOW)) {
               bone.setRotationY(bone.getRotationY() + yawSway);
               bone.setRotationZ(bone.getRotationZ() + pitchSway);
            } else if (this.morningSoftIntro()) {
               float fade = 1.0F - Math.min(0.5F, Action.getActionTickSeconds(this.renderEntity, portPartialTicks())) / 0.5F;
               bone.setRotationY(bone.getRotationY() + yawSway * fade);
               bone.setRotationZ(bone.getRotationZ() + pitchSway * fade);
            }
         }
      }
   }

   /**
    * Head sway for the morning-blowjob (counter-sine to the head3 pose).
    */
   void handleBlowjobBone(PortBone bone) {
      if (Action.isAnyAction(this.renderEntity, Action.MORNING_BLOWJOB_SLOW, Action.MORNING_BLOWJOB_FAST)) {
         if (!mc.isPaused()) {
            float time = mc.player.tickCount + portPartialTicks();
            float yawSway = (float)Math.sin(time * -0.1F) * 0.1F;
            float pitchSway = (float)Math.sin(time * 0.1F) * 0.1F;
            if (Action.isAnyAction(this.renderEntity, Action.MORNING_BLOWJOB_SLOW)) {
               bone.setRotationY(bone.getRotationY() + yawSway);
               bone.setRotationZ(bone.getRotationZ() + pitchSway);
            } else if (this.morningSoftIntro()) {
               float fade = Math.min(0.5F, Action.getActionTickSeconds(this.renderEntity, portPartialTicks())) / 0.5F;
               bone.setRotationY(bone.getRotationY() + yawSway * fade);
               bone.setRotationZ(bone.getRotationZ() + pitchSway * fade);
            }
         }
      }
   }

   void handleMorningBlowjob(PortBone bone) {
      if (Action.isAnyAction(this.renderEntity, Action.MORNING_BLOWJOB_SLOW)) {
         if (!mc.isPaused()) {
            float time = mc.player.tickCount + portPartialTicks();
            bone.setPositionX((float)(bone.getPositionX() + Math.sin(time * 0.1F) * -0.1F));
         }
      }
   }

   void handleBlowjobState(PortBone bone) {
      if (Action.isAnyAction(this.renderEntity, Action.MORNING_BLOWJOB_SLOW)) {
         if (!mc.isPaused()) {
            float time = mc.player.tickCount + portPartialTicks();
            bone.setPositionX((float)(bone.getPositionX() + Math.sin(time * 0.1F) * -0.15F));
         }
      }
   }

   /**
    * Ribbon animation driven by the action's time scale: length/width pulse
    * with a phase-offset cosine (used for the sword/licking effects).
    */
   void renderBoneAction(PortGeoBuffer buffer, PortBone bone, float fadeScale) {
      float timeScale = Action.getActionTimeScale(this.renderEntity, portPartialTicks());
      float pulseWidth = fadeScale * (float)(0.02F * (-0.4F * Math.cos((Math.PI * 2) * timeScale + 1.05) + 0.6F));
      RibbonRenderer.RibbonConfig config = new RibbonRenderer.RibbonConfig(
         RIBBON_COLOR_A,
         0.0F,
         12,
         pulseWidth,
         (progress, time) -> fadeScale * (float)(Math.cos((Math.PI * 2) * timeScale + 0.35F + -0.2F * progress) * -10.0),
         (progress, time) -> 0.0F,
         (progress, time) -> fadeScale * (float)(Math.cos((Math.PI * 2) * timeScale + 1.25 + -0.1F * progress) * -5.0),
         0.03F,
         0.005F
      );
      this.renderBoneRibbon(buffer, bone, config);
   }

   void renderBoneBlowjob(PortGeoBuffer buffer, PortBone bone) {
      float timeScale = Action.getActionTimeScale(this.renderEntity, portPartialTicks());
      RibbonRenderer.RibbonConfig config = new RibbonRenderer.RibbonConfig(
         RIBBON_COLOR_A,
         0.0F,
         12,
         0.02F,
         (progress, time) -> (float)(Math.cos((Math.PI * 2) * timeScale + -0.2F * progress) * 15.0),
         (progress, time) -> (float)(Math.cos((Math.PI * 2) * timeScale + -0.2F * progress) * 5.0),
         (progress, time) -> 0.0F,
         0.03F,
         0.005F
      );
      this.renderBoneRibbon(buffer, bone, config);
   }

   /**
    * Sword ribbon: full config at progress 0, shrunk to nothing at progress 1,
    * interpolated in between — matches the sword attack swing.
    */
   void renderSwordBone(PortGeoBuffer buffer, PortBone bone) {
      float progress = this.renderEntity.getSwordAttackProgress(portPartialTicks());
      if (progress == 0.0F) {
         this.renderBoneRibbon(buffer, bone, RIBBON_CONFIG_A);
      } else if (progress == 1.0F) {
         this.renderBoneRibbon(buffer, bone, RIBBON_CONFIG_B);
      } else {
         RibbonRenderer.RibbonConfig config = RIBBON_CONFIG_A.copy();
         config.length = RotationHelper.lerp(RIBBON_CONFIG_A.length, 0.0F, progress);
         config.width = RotationHelper.lerp(RIBBON_CONFIG_A.width, 0.0F, progress);
         this.renderBoneRibbon(buffer, bone, config);
      }
   }

   /**
    * Renders a ribbon at the bone: flush pending vertices, apply the bone
    * transform, disable culling, draw the ribbon mesh, restore texture/buffer.
    */
   void renderBoneRibbon(PortGeoBuffer buffer, PortBone bone, RibbonRenderer.RibbonConfig config) {
      PoseStack poseStack = buffer.poseStack();
      poseStack.pushPose();
      buffer.draw();
      MATRIX_STACK.applyTo(poseStack, bone);
      buffer.collector().submitCustomGeometry(poseStack, RenderTypes.debugQuads(), (pose, consumer) -> RibbonRenderer.renderRibbon(pose, consumer, mc, config));
      buffer.bindTexture(Objects.requireNonNull(this.getEntityTexture(this.renderEntity)));
      buffer.begin(PortGeoBuffer.QUADS);
      poseStack.popPose();
   }

   /**
    * GIVE_COIN effect on the coin bone: renders the coin cubes, then its child
    * with a full-bright lightmap that lerps 120->240 over the action's
    * 105..125-tick window while the coin color lerps dark->bright, then
    * restores the lightmap.
    */
   void renderBoneEffect(PortGeoBuffer buffer, PortBone coinBone, GalathEntity galath, float partialTicks) {
      if (galath.getCurrentAction() == Action.GIVE_COIN) {
         tempBuffer = buffer;
         buffer.begin(PortGeoBuffer.QUADS);
         MATRIX_STACK.push();
         MATRIX_STACK.translate(coinBone);
         MATRIX_STACK.moveToPivot(coinBone);
         MATRIX_STACK.rotate(coinBone);
         MATRIX_STACK.scale(coinBone);
         MATRIX_STACK.moveBackFromPivot(coinBone);
         if (!this.activeCustomPartBones.contains(coinBone.getName())) {
            for (GeoCube cube : coinBone.childCubes) {
               MATRIX_STACK.push();
               this.currentRenderingBone = coinBone;
               this.renderCubeGeometry(buffer, cube, 1.0F, 1.0F, 1.0F, 1.0F, (double)0.0);
               MATRIX_STACK.pop();
            }
         }

         buffer.draw();
         PortBone childBone = coinBone.childBones.get(0);
         float coinTicks = ThreadNames.clampFloat(galath.actionTicks() + partialTicks, 105.0F, 125.0F);
         float progress = (coinTicks - 105.0F) / 20.0F;
         float lightmap = RotationHelper.lerp(120.0F, 240.0F, progress);
         Vector3fSpecial coinColor = RotationHelper.lerpVector3f(GalathCoinRenderer.COIN_COLOR_DARK, GalathCoinRenderer.COIN_COLOR, progress);
         // 1.12 OpenGlHelper.setLightmapTextureCoords(lightmap, lightmap) → a buffer with that packed light.
         int packedLight = (int)lightmap & 0xFFFF | ((int)lightmap & 0xFFFF) << 16;
         PortGeoBuffer litBuffer = new PortGeoBuffer(buffer.poseStack(), buffer.collector(), packedLight, buffer.packedOverlay(), this::portRenderType);
         litBuffer.bindTexture(buffer.boundTexture() == null ? this.getEntityTexture(this.renderEntity) : buffer.boundTexture());
         litBuffer.begin(PortGeoBuffer.QUADS);
         tempBuffer = litBuffer;
         MATRIX_STACK.push();
         MATRIX_STACK.translate(childBone);
         MATRIX_STACK.moveToPivot(childBone);
         MATRIX_STACK.rotate(childBone);
         MATRIX_STACK.scale(childBone);
         MATRIX_STACK.moveBackFromPivot(childBone);
         if (!this.activeCustomPartBones.contains(childBone.getName())) {
            for (GeoCube cube2 : childBone.childCubes) {
               MATRIX_STACK.push();
               this.currentRenderingBone = childBone;
               this.renderCubeGeometry(litBuffer, cube2, coinColor.x, coinColor.y, coinColor.z, 1.0F, (double)0.0);
               MATRIX_STACK.pop();
            }
         }

         MATRIX_STACK.pop();
         MATRIX_STACK.pop();
         litBuffer.draw();
         tempBuffer = buffer;
      }
   }

   /**
    * Pins all yaw fields to the movement yaw while running, so Galath faces
    * her travel direction.
    */
   protected Vec3 getBoneWorldPosGalath(GalathEntity galath, float partialTicks, Vec3 pos) {
      if (galath.getCurrentAction() == Action.RUN) {
         float yaw = galath.getYawRotation();
         galath.setYRot(yaw);
         galath.yBodyRotO = yaw;
         galath.yBodyRot = yaw;
         galath.yHeadRotO = yaw;
         galath.yHeadRot = yaw;
      }

      return pos;
   }

}
