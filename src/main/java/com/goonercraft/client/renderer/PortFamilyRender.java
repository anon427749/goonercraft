package com.goonercraft.client.renderer;

import com.mojang.blaze3d.vertex.PoseStack;
import javax.annotation.Nullable;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.client.event.SubmitCustomGeometryEvent;
import net.neoforged.neoforge.common.NeoForge;
import org.joml.Matrix4f;
import org.joml.Quaternionf;

/// Client-only helpers of [GoblinRenderer] and the former player goblin renderer:
///   - the old GL matrix calls those renderers made around `super.doRenderEntity` (`GlStateManager.pushMatrix/translate/
///     rotate/popMatrix`) are recorded here during extraction and applied to the pose stack at submit time;
///   - the old "magic yaw" (-420.69F) that `renderManager.renderEntity(entity, 0, 0, 0, -420.69F, …)` passed;
///   - renders made from inside `SubmitCustomGeometryEvent` (old `RenderWorldLastEvent`) are detected so that they
///     can be placed relative to the camera like the old render origin.
public final class PortFamilyRender {
   /// The old magic yaw value.
   public static final float MAGIC_YAW = -420.69F;
   private static final Matrix4f IDENTITY = new Matrix4f();
   private static PoseStack pose = new PoseStack();
   private static int depth = 0;
   private static boolean magicYaw = false;
   private static boolean listening = false;
   @Nullable
   private static SubmitCustomGeometryEvent currentEvent = null;

   private PortFamilyRender() {
   }

   /// Registers the `SubmitCustomGeometryEvent` bracket listeners once (called from the renderer constructors).
   public static void ensureListeners() {
      if (!listening) {
         listening = true;
         NeoForge.EVENT_BUS.addListener(EventPriority.HIGHEST, SubmitCustomGeometryEvent.class, event -> currentEvent = event);
         NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, SubmitCustomGeometryEvent.class, event -> currentEvent = null);
         // safety net in case a handler in between threw
         NeoForge.EVENT_BUS.addListener(EventPriority.HIGHEST, RenderFrameEvent.Pre.class, event -> currentEvent = null);
      }
   }

   /// Whether extraction currently runs inside a `SubmitCustomGeometryEvent` handler.
   public static boolean inCustomPass() {
      return currentEvent != null;
   }

   /// Old render offset of `renderManager.renderEntity(entity, 0, 0, 0, …)` from `RenderWorldLastEvent`: inside a
   /// `SubmitCustomGeometryEvent` the old doRender received x/y/z = 0 instead of the camera-relative entity position.
   public static Vec3 origin(double x, double y, double z) {
      return inCustomPass() ? Vec3.ZERO : new Vec3(x, y, z);
   }

   /// The yaw the old `doRender` would have received (the magic value for the special first person passes).
   public static float yaw(float entityYaw) {
      return magicYaw || GoblinFirstPersonRenderer.portOwnerView ? MAGIC_YAW : entityYaw;
   }

   // ---- old GL matrix (recorded, relative to the old render origin) ----

   /// Starts recording for one `doRenderEntity` call.
   public static void begin() {
      pose = new PoseStack();
      depth = 0;
   }

   /// Old `GlStateManager.pushMatrix()`.
   public static void pushMatrix() {
      pose.pushPose();
      depth++;
   }

   /// Old `GlStateManager.popMatrix()`.
   public static void popMatrix() {
      if (depth > 0) {
         pose.popPose();
         depth--;
      }
   }

   /// Old `GlStateManager.translate(x, y, z)`.
   public static void translate(double x, double y, double z) {
      pose.translate(x, y, z);
   }

   /// Old `GlStateManager.rotate(angle, x, y, z)` (degrees around a not necessarily normalised axis, like GL).
   public static void rotate(float angle, float x, float y, float z) {
      float length = (float)Math.sqrt(x * x + y * y + z * z);
      if (length > 0.0F && angle != 0.0F) {
         pose.rotate(new Quaternionf().rotationAxis((float)Math.toRadians(angle), x / length, y / length, z / length));
      }
   }

   /// Old `GlStateManager.scale(x, y, z)`.
   public static void scale(float x, float y, float z) {
      pose.scale(x, y, z);
   }

   /// The recorded matrix (null if nothing changed).
   @Nullable
   public static Matrix4f capture() {
      Matrix4f matrix = new Matrix4f(pose.last().pose());
      return matrix.equals(IDENTITY, 1.0E-7F) ? null : matrix;
   }

   /// Stores the extraction values every family renderer needs in its state.
   public static void store(@Nullable PortGeoEntityState state) {
      if (state instanceof PortFamilyRenderState familyState) {
         familyState.portPreTransform = capture();
         familyState.portCustomPass = inCustomPass();
      }
   }

   /// Applies the recorded transforms at submit time (call between `pushPose` and the renderer's `super.submit`).
   public static void apply(PortGeoEntityState state, PoseStack poseStack, CameraRenderState camera) {
      if (!(state instanceof PortFamilyRenderState familyState) || !state.portShouldRender) {
         return;
      }

      if (familyState.portCustomPass) {
         // the dispatcher was called with x/y/z = 0 (pose at the camera): move to the render position
         Vec3 cameraPos = camera.pos;
         poseStack.translate(state.x - cameraPos.x, state.y - cameraPos.y, state.z - cameraPos.z);
         // the dispatcher would draw these at the camera, not at the render position
         state.shadowPieces.clear();
         state.displayFireAnimation = false;
      }

      if (familyState.portPreTransform != null) {
         // old order: GL matrix change at the old render origin, then translate(x, y, z) to the entity
         Vec3 origin = state.portRenderOrigin;
         poseStack.translate(-origin.x, -origin.y, -origin.z);
         poseStack.mulPose(familyState.portPreTransform);
         poseStack.translate(origin.x, origin.y, origin.z);
      }
   }

   /// Old `renderManager.renderEntity(entity, 0, 0, 0, -420.69F, partialTicks, false)` from a `RenderWorldLastEvent`
   /// handler; only works while a `SubmitCustomGeometryEvent` is being posted.
   public static void renderMagic(Entity entity, float partialTicks) {
      SubmitCustomGeometryEvent event = currentEvent;
      if (event == null || entity == null) {
         return;
      }

      EntityRenderDispatcher dispatcher = Minecraft.getInstance().getEntityRenderDispatcher();
      EntityRenderState state;
      magicYaw = true;

      try {
         state = dispatcher.extractEntity(entity, partialTicks);
      } finally {
         magicYaw = false;
      }

      dispatcher.submit(state, event.getLevelRenderState().cameraRenderState, 0.0, 0.0, 0.0, event.getPoseStack(), event.getSubmitNodeCollector());
   }
}
