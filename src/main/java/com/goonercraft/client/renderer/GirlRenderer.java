package com.goonercraft.client.renderer;

import com.geckolib.cache.model.cuboid.GeoCube;
import com.geckolib.cache.model.GeoQuad;
import com.geckolib.cache.model.GeoVertex;
import com.geckolib.model.GeoModel;
import com.geckolib.renderer.GeoEntityRenderer;
import com.geckolib.renderer.base.BoneSnapshots;
import com.geckolib.renderer.base.RenderPassInfo;
import com.goonercraft.client.util.SkinFetcher;
import com.goonercraft.client.gui.ClothingScreen;
import com.goonercraft.entity.anim.PortAnimationEvent;
import com.goonercraft.client.model.PortBone;
import com.goonercraft.client.model.PortMatrixStack;
import com.goonercraft.client.model.GirlModel;
import com.goonercraft.client.model.GirlAnimationProcessor;
import com.goonercraft.client.model.GirlModelBase;
import com.goonercraft.client.renderer.api.IGirlRenderer;
import com.goonercraft.compat.PortIds;
import com.goonercraft.entity.Action;
import com.goonercraft.entity.PortArmor;
import com.goonercraft.entity.BaseGirlEntity;
import com.goonercraft.entity.BodyParts;
import com.goonercraft.entity.Genes;
import com.goonercraft.entity.AbstractGirlNpcEntity;
import com.goonercraft.client.ClientProxy;
import com.goonercraft.util.ServerWhitelistManager;
import com.goonercraft.util.ThreadNames;
import com.goonercraft.util.RotationHelper;
import com.goonercraft.util.Vector3fSpecial;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import java.awt.Color;
import java.io.BufferedReader;
import java.io.FileReader;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.UUID;
import javax.annotation.Nullable;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.OrderedSubmitNodeCollector;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.animal.equine.AbstractHorse;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BowItem;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.equipment.EquipmentAssets;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.joml.Vector4f;

/**
 * Core geckolib renderer for every girl entity ({@link BaseGirlEntity} +
 * {@link IAnimatable}): Jenny, Ellie, Bee, Manglelie, and via
 * {@link GirlRendererBase} the NPC-only girls. Owns skin textures, render
 * gating, the custom-bone pass (held items, payment overlay), camera-bone
 * world positions, anchored-scene positioning and armor tinting.
 * <p>
 * <b>Anchored rendering.</b> {@link #getBoneWorldPos(BaseGirlEntity, float, double, double, double)}
 * is where the anchored-scene pose lives: an anchored girl is rendered at
 * {@code getTargetPosition()} (relative to the local player) with her yaw
 * pinned to {@code getYawRotation()} — this is what places the girl correctly
 * during sex scenes. Do NOT remove the anchored offset or yaw-pinning, and
 * keep the {@code lerpVec3dDouble} partial-tick interpolation (PROGRESS lerp,
 * correct for render code).
 * <p>
 * <b>Render gating.</b> {@link #canRenderPlayer} hides the girl when a solid
 * block occludes every corner of her bounding box from the player's eye
 * (first person) so she cannot be seen through walls; {@link #renderModel}
 * additionally skips locally registered / non-renderable entities.
 * <p>
 * <b>Custom bones.</b> {@code weapon} draws the held item
 * ({@link #renderHeldItem}, bow-pull and sword-stab poses), {@code itemRenderer}
 * draws the payment item while the action is {@code PAYMENT}
 * ({@link #renderTradeOverlay}); {@code ballL/ballR/cock} are forced opaque;
 * {@code Head2} is hidden in first person; {@code armor*} bones get armor
 * material tinting ({@link #calculateBoneArmorColor}).
 * <p>
 * <b>Scene hooks.</b> After every render {@link #applyCameraBone} publishes
 * world positions for {@link GirlModel#CAMERA_PLACEMENTS} + tracked bones
 * (read by camera code), and
 * {@link CustomModelRenderer#renderSexSceneEffects} draws scene parts.
 * <p>
 * CLIENT-side render thread only. Skin textures are fetched once per UUID via
 * {@link SkinFetcher} and cached; the {@link SexWorldClient} preload world
 * skips the custom pass entirely.
 */
/// Base GeckoLib 5 renderer of the mod's entities. The 1.12 drawing code is kept almost unchanged on top of the
/// 26.3 pipeline (see PORTING_NOTES "GeckoLib conventions"):
///   - extraction (`extractRenderState`) calls [#doRenderEntity] with the camera-relative position like the old `doRender`;
///   - at submit time the animated bones of the pass are exposed as a [GirlAnimationProcessor] of [PortBone]s, the model's
///     `setLivingAnimations` hook runs, then [#renderModel] → [#renderModelBuffer] → [#renderRecursively] → [#renderCubeGeometry] draw the
///     cubes with [#MATRIX_STACK] into a [PortGeoBuffer] (old Tessellator) which submits custom geometry;
///   - after the model: bone positions ([#applyCameraBone]), `CustomModelRenderer.renderSexSceneEffects`, the line overlay ([#renderGirlColor]), labels.
public abstract class GirlRenderer<T extends BaseGirlEntity> extends GeoEntityRenderer<T, PortGeoEntityState> implements IGirlRenderer {
   protected static final Identifier LINE_TEXTURE = PortIds.of("goonercraft", "textures/line.png");
   /// GeckoLib 3 `IGeoRenderer.MATRIX_STACK` (model space, reset for every pass).
   public static final PortMatrixStack MATRIX_STACK = new PortMatrixStack();
   protected double CACHE_C;
   protected T renderEntity;
   protected static Minecraft mc;
   protected static HashMap<UUID, Identifier> tintedSkinCache = new HashMap<>();
   Color BASE_SKIN_COLOR = new Color(245, 199, 165);
   Color BLUSH_COLOR = new Color(245, 157, 169);
   protected HashSet<String> activeCustomPartBones = new HashSet<>();
   float bowPullProgress = 0.0F;
   /// The buffer of the running pass (old `Tessellator.getInstance().getBuffer()`).
   public static PortGeoBuffer tempBuffer;
   protected PortBone currentRenderingBone = null;
   /// The render state of the running extraction / submit.
   protected PortGeoEntityState portState;
   /// The buffer of the running pass.
   protected PortGeoBuffer portBuffer;

   public GirlRenderer(EntityRendererProvider.Context ctx, GeoModel<?> model, double shadowOffset) {
      super(ctx, (GeoModel<T>)model);
      this.CACHE_C = shadowOffset;
      mc = Minecraft.getInstance();
      this.shadowRadius = 0.2F;
   }

   @Override
   public PortGeoEntityState createRenderState(T animatable, @Nullable Void relatedObject) {
      return new PortGeoEntityState();
   }

   /// The texture of the entity's model (old `getEntityTexture(entity)`); a born girl's is recoloured by her [Genes].
   public Identifier getEntityTexture(T entity) {
      Identifier texture = this.getGeoModel() instanceof GirlModelBase model ? ((GirlModelBase<T>)model).portSkinnedTexture(entity) : LINE_TEXTURE;
      Genes genes = Genes.COLOURS ? Genes.of(entity) : null;
      if (genes == null || !(entity.portClientData instanceof GirlAnimationProcessor<?> processor)) {
         return texture;
      }

      return GeneTextures.texture(texture, genes, processor, entity.getOutfitIndex());
   }

   /// Render type used for the model geometry drawn through [PortGeoBuffer]: opaque texels first, then the see-through
   /// ones blended over them ([PortRenderTypes#body]), so the blush never makes her face see-through.
   protected RenderType portRenderType(Identifier texture) {
      return PortRenderTypes.body(texture);
   }

   // =====================================================================================================
   // Extraction
   // =====================================================================================================

   @Override
   public void extractRenderState(T entity, PortGeoEntityState state, float partialTicks) {
      this.portState = state;
      this.renderEntity = entity;
      state.portEntity = entity;
      state.portPartialTick = partialTicks;
      state.portLabels.clear();
      state.portShouldRender = false;
      Vec3 viewer = portViewerPosition(partialTicks);
      Vec3 lerped = entity.getPosition(partialTicks);
      Vec3 rel = lerped.subtract(viewer);
      state.portRenderOrigin = rel;
      this.doRenderEntity(entity, rel.x, rel.y, rel.z, entity.getYRot(partialTicks), partialTicks);
      super.extractRenderState(entity, state, partialTicks);
      if (state instanceof net.minecraft.client.renderer.entity.state.LivingEntityRenderState living) {
         com.goonercraft.util.DevHooks.renderYaw.accept(entity, living.bodyRot, living.yRot);   // dev scene test
      }
      state.portEntity = entity;
      state.portSitting = entity.getVehicle() != null && entity.getVehicle().shouldRiderSit();
      if (state.portShouldRender) {
         Vec3 world = viewer.add(state.portRenderOrigin);
         state.x = world.x;
         state.y = world.y;
         state.z = world.z;
      }

      if (!this.portShadowAndFire(entity)) {
         state.displayFireAnimation = false;
      }

      state.nameTag = null;
      state.scoreText = null;
   }

   /// Old (empty) `doRenderShadowAndFire` override → return false to hide the shadow and the fire overlay.
   protected boolean portShadowAndFire(T entity) {
      return true;
   }

   @Override
   protected float getShadowRadius(PortGeoEntityState state) {
      return state.portEntity != null && !this.portShadowAndFire((T)state.portEntity) ? 0.0F : super.getShadowRadius(state);
   }

   @Override
   public void addRenderData(T animatable, @Nullable Void relatedObject, PortGeoEntityState renderState, float partialTick) {
      renderState.addGeckolibData(GirlModelBase.PORT_ANIMATABLE, animatable);
   }

   /// Interpolated position of the camera entity (old `renderManager.viewerPosX/Y/Z`).
   protected static Vec3 portViewerPosition(float partialTicks) {
      Entity viewer = Minecraft.getInstance().getCameraEntity();
      return viewer == null ? Vec3.ZERO : viewer.getPosition(partialTicks);
   }

   /// Old `renderLivingLabel(entity, text, x, y, z, maxDistance)` (x/y/z camera-relative like the old render position).
   protected void renderLivingLabel(Entity entity, String text, double x, double y, double z, int maxDistance) {
      Entity viewer = Minecraft.getInstance().getCameraEntity();
      if (viewer == null || this.portState == null || entity.distanceToSqr(viewer) > (double)maxDistance * maxDistance) {
         return;
      }

      this.portState.portLabels.add(new PortGeoEntityState.PortLabel(Component.literal(text), new Vec3(x, y + entity.getBbHeight(), z)));
   }

   /**
    * Skin texture for the girl: the interaction player's cached skin, or a
    * freshly tinted one; in the preload world / without an interaction player
    * the local player's profile id is used. Cache lives in the static map.
    */
   protected Identifier getSkinTexture(T girl) {
      if (girl.getFirstPassenger() instanceof net.minecraft.world.entity.player.Player rider) {
         return TintedSkins.portSkinFor(this, rider.getUUID(), girl.level());   // ridden: her flight pose draws her rider
      }

      return TintedSkins.portSkinFor(this, girl.getInteractionPlayerUUID() != null ? girl.getInteractionPlayerUUID() : mc.getUser().getProfileId(), girl.level());
   }

   /**
    * Yaw for rendering: the pinned scene yaw when anchored, else the
    * interpolated render-yaw-offset (partial ticks).
    */
   protected static float getInterpolatedYaw(BaseGirlEntity girl, float partialTicks) {
      return girl.isAnchored() ? girl.getYawRotation() : RotationHelper.lerp(girl.yBodyRotO, girl.yBodyRot, partialTicks);
   }

   protected void renderLeftEye() {
   }

   protected void renderRightEye() {
   }

   /**
    * The set of bones currently replaced by custom parts: from the
    * {@link ClothingScreen} preview (locally registered) or the girl's own
    * custom-part set; disabled models' bones are added regardless of
    * {@code isNudeOutfit}. Empty while {@code ClientProxy.IS_PRELOADING}.
    */
   HashSet<String> getActiveBones(Boolean isPreview, boolean isNudeOutfit) {
      if (ClientProxy.IS_PRELOADING) {
         return new HashSet<>();
      }

      HashSet<String> boneNameSet;
      if (isPreview) {
         boneNameSet = ClothingScreen.getCustomBoneNames();
      } else {
         boneNameSet = this.renderEntity.getCustomPartsSet();
      }

      HashSet<String> resultSet = new HashSet<>();

      for (String boneName : boneNameSet) {
         ServerWhitelistManager.ModelData modelData = ServerWhitelistManager.getModelDataForGirl(boneName);
         if (modelData != null && (modelData.isDisabled() || !isNudeOutfit)) {
            resultSet.addAll(modelData.getCustomPartBones());
         }
      }

      return resultSet;
   }

   // =====================================================================================================
   // Submit
   // =====================================================================================================

   @Override
   public void submit(PortGeoEntityState state, PoseStack poseStack, SubmitNodeCollector renderTasks, CameraRenderState cameraState) {
      this.portState = state;
      this.renderEntity = (T)state.portEntity;
      if (this.renderEntity == null || !state.portShouldRender) {
         this.portSubmitLabels(state, poseStack, renderTasks, cameraState);
         return;
      }

      super.submit(state, poseStack, renderTasks, cameraState);
   }

   /// Builds the GeckoLib 3 bone view of the pass and runs the model's `setLivingAnimations` hook.
   @Override
   public void adjustModelBonesForRender(RenderPassInfo<PortGeoEntityState> renderPassInfo, BoneSnapshots snapshots) {
      PortGeoEntityState state = renderPassInfo.renderState();
      T entity = (T)state.portEntity;
      if (entity == null || !(this.getGeoModel() instanceof GirlModelBase<?> rawModel)) {
         return;
      }

      GirlModelBase<T> model = (GirlModelBase<T>)rawModel;
      GirlAnimationProcessor<T> processor = model.portBuildProcessor(renderPassInfo.model(), snapshots);
      entity.portClientData = processor;
      model.setLivingAnimations(entity, entity.getId(), new PortAnimationEvent<>(entity, state, null));
      model.portWriteBack(processor, snapshots);
   }

   @Override
   public void submitRenderTasks(RenderPassInfo<PortGeoEntityState> renderPassInfo, OrderedSubmitNodeCollector renderTasks, @Nullable RenderType renderType) {
      PortGeoEntityState state = renderPassInfo.renderState();
      T entity = (T)state.portEntity;
      renderPassInfo.renderPosed(() -> {
         if (entity == null || renderType == null || !(entity.portClientData instanceof GirlAnimationProcessor<?> processor)) {
            return;
         }

         if (entity instanceof com.goonercraft.entity.SelfEntity self && !self.visible) {
            return;   // his own dick view hidden (riding, swimming, flying...): the check below draws locally registered ones anyway
         }

         LocalPlayer player = mc.player;
         // a girl not in the world (a menu's preview at 0 0 0) skips the sight line: in a real world the ground between
         // him and 0 0 0 hid her model and only her name showed
         boolean inWorld = mc.level != null && mc.level.getEntity(entity.getId()) == entity;
         if (player == null || entity.isLocallyRegistered() || !entity.shouldRenderModel() || !inWorld || GirlSightLine.canRenderPlayer(this, entity, player)) {
            int color = renderPassInfo.renderColor();
            float red = (color >> 16 & 0xFF) / 255.0F;
            float green = (color >> 8 & 0xFF) / 255.0F;
            float blue = (color & 0xFF) / 255.0F;
            float alpha = (color >>> 24 & 0xFF) / 255.0F;
            this.portBuffer = new PortGeoBuffer(renderPassInfo.poseStack(), renderTasks, renderPassInfo.packedLight(), renderPassInfo.packedOverlay(), this::portRenderType);
            tempBuffer = this.portBuffer;
            // 1.12 passed (red, blue, green) here; kept.
            if (entity.playerOwned()) {
               TEST_OWNED_STATS[3]++;
            }

            this.renderModel(processor, entity, state.portPartialTick, red, blue, green, alpha);
         }
      });
   }

   /// GeckoLib 3 blending of the action / movement / eyes controllers, see [PortGeckoLib3Blending].
   @Override
   public void applyAnimationControllers(RenderPassInfo<PortGeoEntityState> renderPassInfo, BoneSnapshots boneSnapshots) {
      PortGeckoLib3Blending.apply(
         renderPassInfo.getOrDefaultGeckolibData(com.geckolib.constant.DataTickets.ANIMATION_CONTROLLER_STATES, new com.geckolib.animation.state.ControllerState[0]),
         boneSnapshots);
   }

   @Override
   public void postRenderPass(RenderPassInfo<PortGeoEntityState> renderPassInfo, SubmitNodeCollector renderTasks) {
      PortGeoEntityState state = renderPassInfo.renderState();
      T entity = (T)state.portEntity;
      if (entity != null) {
         this.renderEntity = entity;
         this.applyCameraBone(entity);
         CustomModelRenderer.renderSexSceneEffects(entity, state.portPartialTick);
         Vector3fSpecial overlayColor = this.getAdditionalOverlayColor(entity);
         if (overlayColor != null) {
            PortGeoBuffer buffer = new PortGeoBuffer(renderPassInfo.poseStack(), renderTasks, renderPassInfo.packedLight(), renderPassInfo.packedOverlay(), this::portRenderType);
            this.renderGirlColor(entity, state.portPartialTick, overlayColor, buffer, state);
         }
      }

      super.postRenderPass(renderPassInfo, renderTasks);
      this.portSubmitLabels(state, renderPassInfo.poseStack(), renderTasks, renderPassInfo.cameraState());
   }

   private void portSubmitLabels(PortGeoEntityState state, PoseStack poseStack, SubmitNodeCollector renderTasks, CameraRenderState cameraState) {
      for (PortGeoEntityState.PortLabel label : state.portLabels) {
         renderTasks.submitNameTag(poseStack, label.position().subtract(state.portRenderOrigin), 0, label.text(), !state.isDiscrete, state.lightCoords, cameraState);
      }
   }

   /**
    * Model render entry: gated by {@link #canRenderPlayer} / local-registration
    * / {@code shouldRenderModel()}, then captures the global matrix, binds the
    * entity texture, resolves active custom-part bones, updates custom bones +
    * bone offsets ({@code BodyParts.updateCustomBones/updateBoneOffset}) and
    * renders the buffer with early/late hooks.
    */
   /// Draws the model of the pass (old `renderModel(GeoModel, entity, partialTicks, r, g, b, a)`); `model` holds the bones.
   public void renderModel(GirlAnimationProcessor<?> model, T entity, float partialTicks, float r, float g, float b, float a) {
      this.captureGlobalMatrix(entity, partialTicks, r, g, b, a);
      this.renderLate(entity, partialTicks, r, g, b, a);
      PortGeoBuffer buffer = this.portBuffer;
      MATRIX_STACK.portReset();
      buffer.begin(PortGeoBuffer.QUADS);
      buffer.bindTexture(this.getEntityTexture(this.renderEntity));
      this.activeCustomPartBones.clear();
      this.activeCustomPartBones = this.getActiveBones(entity.isLocallyRegistered(), entity.getOutfitIndex() == 0);
      this.getSkinTexture(this.renderEntity);
      BodyParts.updateCustomBones(model.getModelRendererList(), this.getBlacklistedBones(), this);
      BodyParts.updateBoneOffset(entity, partialTicks);
      // the marker's paint on her skin (PaintClient), under her wetness
      com.goonercraft.client.paint.PaintClient.attach(buffer, entity, buffer.boundTexture(), buffer.poseStack());
      // her wetness and sweat, and the stand-in's wet dick: drawn over the parts with these textures (Wetness)
      com.goonercraft.client.fluid.Wetness.attach(buffer, entity, buffer.boundTexture(), this.getSkinTexture(this.renderEntity), this.wearsCondom());
      // her cube faces and string anchors as drawn, for the cum clinging to her (BodyFluid)
      com.goonercraft.client.fluid.BodyFluid.begin(entity, buffer.poseStack(), partialTicks);
      try {
         this.renderModelBuffer(model, buffer, entity, r, g, b, a, partialTicks);
      } finally {
         buffer.clearOverlays();
         com.goonercraft.client.paint.PaintClient.end(entity);
         com.goonercraft.client.fluid.BodyFluid.end(buffer);
      }

      CondomGarter.render(this, model, buffer);
      this.renderAfter(entity, partialTicks, r, g, b, a);
   }

   /// GeckoLib 3 `renderLate` hook (before the model is drawn).
   public void renderLate(T entity, float partialTicks, float r, float g, float b, float a) {
   }

   /// GeckoLib 3 `renderAfter` hook (after the model is drawn).
   public void renderAfter(T entity, float partialTicks, float r, float g, float b, float a) {
   }

   /**
    * Renders all top-level bones except the {@code steve} bone (the player
    * skin body), flushes, then renders the steve bone in a second pass with
    * the girl's skin texture and {@code getRenderScaleFactor()}.
    */
   protected void renderModelBuffer(GirlAnimationProcessor<?> model, PortGeoBuffer buffer, T entity, float r, float g, float b, float a, float scale) {
      PortBone steveBone = null;
      PortBone joinBone = null;
      PortBone horseBone = null;

      com.goonercraft.client.gui.ui.PreviewFit.begin(entity);   // her own bones only: how big she is (menu previews)
      for (PortBone bone : model.topLevelBones()) {
         if (bone.getName().equals("steve")) {
            steveBone = bone;
         } else if (bone.getName().equals(com.goonercraft.entity.JoinScenes.RIG)) {
            joinBone = bone;   // the second player in her scene: his own skin (below)
         } else if (bone.getName().equals(SceneHorse.BONE)) {
            horseBone = bone;   // only in her horse scene, in that horse's own textures (below)
         } else {
            this.renderRecursively(buffer, bone, r, g, b, a);
         }
      }

      com.goonercraft.client.gui.ui.PreviewFit.end();
      buffer.draw();
      SceneHorse.Look horse = horseBone == null ? null : SceneHorse.look(this.renderEntity);
      // from his own eyes on the horse it rears over her: only its dick is drawn, no body, saddle or him (as vanilla
      // leaves out your own body), or its back would fill his view
      this.horseDickOnly = horse != null && this.povBody();
      if (horse != null) {
         for (int i = 0; i < horse.coat().length; i++) {   // the coat, then its markings over it, then its saddle
            this.horsePass(buffer, horseBone, horse.coat()[i], false, i > 0, r, g, b, a);
         }

         if (horse.saddle() != null && !this.horseDickOnly) {
            this.horsePass(buffer, horseBone, horse.saddle(), true, false, r, g, b, a);
         }
      }

      this.renderRightEye();
      if (steveBone != null && !this.horseDickOnly) {
         buffer.begin(PortGeoBuffer.QUADS);
         buffer.bindTexture(this.getSkinTexture(this.renderEntity));
         this.renderRecursively(buffer, steveBone, r, g, b, this.renderEntity.getRenderScaleFactor());
         buffer.draw();
         this.renderCondom(buffer);
      }

      java.util.UUID joiner = joinBone == null || joinBone.isHidden ? null : com.goonercraft.entity.JoinScenes.joiner(this.renderEntity);
      if (joiner != null) {   // the player who joined her scene ([com.goonercraft.entity.JoinScenes]), in his skin
         buffer.begin(PortGeoBuffer.QUADS);
         buffer.bindTexture(TintedSkins.portSkinFor(this, joiner, this.renderEntity.level()));
         this.renderRecursively(buffer, joinBone, r, g, b, this.renderEntity.getRenderScaleFactor());
         buffer.draw();
      }
   }

   /// The pass drawing her horse scene's horse ([SceneHorse]): null outside it; false its coat (the saddle's bones left
   /// out), true its saddle (only the saddle's bones' cubes; the rest only carries their pose).
   private Boolean saddlePass;
   /// This frame's horse is seen from his own eyes on it: only the bones under [#HORSE_DICK] are drawn.
   private boolean horseDickOnly;
   static final String HORSE_DICK = "horse_sex";

   /// `over`: drawn over the pass before it on the same cubes (markings over the coat).
   private void horsePass(PortGeoBuffer buffer, PortBone horseBone, Identifier texture, boolean saddle, boolean over, float r, float g, float b, float a) {
      this.saddlePass = saddle;
      try {
         buffer.begin(PortGeoBuffer.QUADS);
         buffer.bindTexture(texture);
         this.renderRecursively(buffer, horseBone, r, g, b, a);
         if (over) {
            buffer.drawOver();
         } else {
            buffer.draw();
         }
      } finally {
         this.saddlePass = null;
      }
   }

   private boolean drawsCubesOf(PortBone bone) {
      if (this.saddlePass == null) {
         return true;
      }

      if (this.horseDickOnly) {
         for (PortBone b = bone; b != null; b = b.parent) {
            if (HORSE_DICK.equals(b.getName())) {
               return !this.saddlePass;
            }
         }

         return false;
      }

      return this.saddlePass == bone.getName().startsWith(SceneHorse.SADDLE_BONES);
   }

   /// Depth inside the dick's bones while the steve pass records them (0 = outside / no condom).
   private int latexDepth;

   /// Depth inside the Warden dick's bones (its own colours, [WardenDick]).
   private int wardenDepth;

   protected boolean wearsCondom() {
      int condom = this.renderEntity.getEntityData().get(BaseGirlEntity.CONDOM);
      return condom >= 0 && condom != BaseGirlEntity.CONDOM_WARDEN;   // the Warden condom is no sheath: it is his dick
   }

   /// Whether this bone is the root of the dick: `shaft` (most models), or `cock` when it has no shaft (Ellie's build) or
   /// holds the head (`nut`) next to the shaft - else the head poked out of the condom and missed the Warden's tint.
   protected static boolean isLatexRoot(PortBone bone) {
      if ("shaft".equals(bone.getName())) {
         return bone.parent == null || !"cock".equals(bone.parent.getName()) || !hasChild(bone.parent, "nut");
      }

      if (!"cock".equals(bone.getName())) {
         return false;
      }

      return !hasChild(bone, "shaft") || hasChild(bone, "nut");
   }

   private static boolean hasChild(PortBone bone, String name) {
      for (PortBone child : bone.childBones) {
         if (name.equals(child.getName())) {
            return true;
         }
      }

      return false;
   }

   /// Whether this bone is the entrance he is in for her running scene: her vagina (`vagina` / `fuckhole`), or her ass
   /// in an anal one.
   private boolean isSceneHole(String boneName) {
      com.goonercraft.scene.SceneDefinition scene = this.renderEntity.runningScene();
      if (scene == null || !(scene.vaginal || scene.anal)) {
         return false;
      }

      return scene.anal ? "asshole".equals(boneName) || "asshole2".equals(boneName) : "vagina".equals(boneName) || "fuckhole".equals(boneName);
   }

   /// The worn condom's latex ([CondomLatex]): records the dick in the steve pass, draws the sheath after it.
   protected final CondomLatex latex = new CondomLatex(this);

   /// Draws the condom around the recorded dick (and forgets it).
   protected void renderCondom(PortGeoBuffer buffer) {
      this.latex.renderCondom(buffer);
   }

   String buildModelCode(String path) {
      StringBuilder builder = new StringBuilder();

      try {
         BufferedReader reader = new BufferedReader(new FileReader(path));

         String line;
         while ((line = reader.readLine()) != null) {
            builder.append(line).append("//\n");
         }

         reader.close();
      } catch (IOException e) {
         e.printStackTrace();
      }

      return builder.toString();
   }

   protected void renderNameTag(double x, double y, double z) {
      if (!this.renderEntity.isLocallyRegistered()) {
         // nor in a scene with a player in it: it hung over her face in his view
         if (!this.renderEntity.getCurrentAction().hideNameTag && !this.renderEntity.getCurrentAction().hasPlayer
            && !com.goonercraft.client.gui.GirlInventoryScreen.showsName(this.renderEntity)) {
            if (mc.getCameraEntity() != null && !mc.gui.hud.isHidden() && !com.goonercraft.client.paint.PaintClient.active()) {   // F1 hides name plates, like vanilla's
               this.renderLivingLabel(this.renderEntity, this.renderEntity.getEffectiveDisplayName()
                  + com.goonercraft.progress.Bond.tag(mc.player, this.renderEntity), x, y + this.renderEntity.getScaleFactor(), z, 300);
            }
         }
      }
   }

   /**
    * Render offset while the girl's master rides a saddled horse: positions
    * the girl behind the horse's head (relative to the local player) and
    * copies the ridden entity's yaw onto her.
    */
   Vec3 getRidingOffset(Player player, float partialTicks) {
      Mob ridingEntity = (Mob)player.getVehicle();
      LocalPlayer localPlayer = mc.player;
      Vec3 lookVec = ridingEntity.getLookAngle();
      Vec3 playerPos = RotationHelper.lerpVec3dDouble(new Vec3(player.xOld, player.yOld, player.zOld), player.position(), partialTicks);
      Vec3 localPlayerPos = RotationHelper.lerpVec3dDouble(new Vec3(localPlayer.xOld, localPlayer.yOld, localPlayer.zOld), localPlayer.position(), partialTicks);
      localPlayerPos = playerPos.subtract(localPlayerPos);
      this.renderEntity.yBodyRot = ridingEntity.yBodyRot;
      return new Vec3(localPlayerPos.x + lookVec.x * -0.5, localPlayerPos.y + 0.15F, localPlayerPos.z + lookVec.z * -0.5);
   }

   /**
    * Hook for subclasses to override the final bone world position.
    */
   protected Vec3 getBoneWorldPos(T entity, float partialTicks, Vec3 pos) {
      return pos;
   }

   /**
    * Computes the render position for the girl (CLIENT-side).
    * <p>
    * <b>Anchored girls render at {@code getTargetPosition()},</b> relative to
    * the lerped local player position, with every yaw field pinned to
    * {@code getYawRotation()} — this is the scene pose. Unanchored girls render at
    * their world position. Also: name-tag rendering, horse-riding offset, and
    * a no-op for the {@link SexWorldClient} preload world.
    * <p>
    * <b>Pitfall:</b> the partial-tick lerp here uses
    * {@link RotationHelper#lerpVec3dDouble} (PROGRESS) — correct for render
    * interpolation; do not switch to the INT step variant.
    */
   Vec3 getBoneWorldPos(T entity, float partialTicks, double x, double y, double z) {
      Vec3 pos = new Vec3(x, y, z);
      if (entity.shouldRenderNameTag()) {
         this.renderNameTag(x, y, z);
      }

      SpeechBubbles.submit(this, entity, x, y, z);   // what she just said in passing, over her head

      Player master = entity.getMasterPlayer();
      if (master != null && master.isPassenger() && master.getVehicle() instanceof AbstractHorse horse && horse.isSaddled()) {
         return this.getRidingOffset(master, partialTicks);
      }

      if (!entity.isAnchored()) {
         return pos;
      }

      // relative to the camera's entity (the player, unless the view is on another entity)
      Entity view = mc.getCameraEntity() != null ? mc.getCameraEntity() : mc.player;
      Vec3 lerpedPlayerPos = RotationHelper.lerpVec3dDouble(
         new Vec3(view.xOld, view.yOld, view.zOld), view.position(), partialTicks
      );
      pos = entity.getTargetPosition().subtract(lerpedPlayerPos);

      float yaw = entity.getYawRotation();
      entity.setYRot(yaw);
      entity.yBodyRotO = yaw;
      entity.yBodyRot = yaw;
      entity.yHeadRotO = yaw;
      entity.yHeadRot = yaw;
      return pos;
   }

   protected void onBoneRenderStart(T entity) {
   }

   /**
    * The full girl render pipeline (CLIENT-side): resolves the bone world
    * position (anchored/target-position logic, see {@link #getBoneWorldPos}),
    * draws the leash, then — with lighting off, alpha 0.5, blend on — builds
    * the geckolib {@link AnimationEvent} (head yaw/pitch, limb swing, sitting
    * pose with vanilla riding clamps), renders the model, layers, camera-bone
    * positions, scene effects ({@link CustomModelRenderer#renderSexSceneEffects})
    * and the optional girl overlay color. Restores lighting/blend state.
    * <p>
    * <b>Ordering matters:</b> model -> layers -> camera bone -> scene effects.
    * The camera bone pass must run after the model is drawn so
    * {@code GirlModel.CAMERA_PLACEMENTS} reflect this frame's pose.
    */
   /// Old `doRender` body (now called during render state extraction with the camera-relative position). Overrides
   /// that skip `super.doRenderEntity` prevent the entity from being rendered this frame (labels still show).
   public void doRenderEntity(T entity, double x, double y, double z, float entityYaw, float partialTicks) {
      this.renderEntity = entity;
      Vec3 boneWorldPos = this.getBoneWorldPos(entity, partialTicks, x, y, z);
      boneWorldPos = this.getBoneWorldPos(entity, partialTicks, boneWorldPos);
      this.onBoneRenderStart(entity);
      if (this.portState != null) {
         this.portState.portRenderOrigin = boneWorldPos;
         this.portState.portShouldRender = true;
      }
   }

   /**
    * Publishes the world positions of every camera/attachment bone
    * ({@link GirlModel#CAMERA_PLACEMENTS} + the girl's own tracking list) from
    * the model matrices into the girl's bone-position cache — consumed by the
    * scene camera and effect renderers. Must run after the model render.
    */
   void applyCameraBone(T entity) {
      ArrayList<String> boneNames = new ArrayList<>(GirlModel.CAMERA_PLACEMENTS);
      boneNames.addAll(entity.boneTrackingList);

      for (String boneName : boneNames) {
         PortMatrixStack matrixStack = com.goonercraft.client.entity.PortEntityClient.boneMatrix(entity, boneName, !entity.isLocallyRegistered());
         if (!entity.boneTrackingList.contains(boneName) && !GirlModel.CAMERA_PLACEMENTS.contains(boneName)) {
            entity.forgetBoneWorldPosition(boneName);   // not on her model now (her dressed model lacks her horse): asked again later
            continue;
         }

         Matrix4f modelMatrix = matrixStack.getModelMatrix();
         Vec3 worldPos = new Vec3(-modelMatrix.m30(), modelMatrix.m31(), -modelMatrix.m32());
         entity.setBoneWorldPosition(boneName, worldPos);
      }

      // the x-ray measures her hole on his dick now, while the model's bones still hold her pose (girls share them)
      com.goonercraft.client.gui.XrayHud.afterRender(entity);
   }

   @Nullable
   protected Vector3fSpecial getAdditionalOverlayColor(T entity) {
      return null;
   }

   public Entity getRenderEntity(BaseGirlEntity girl) {
      return girl;
   }

   /**
    * Draws the colored line overlay (e.g. corrupted girl tint) anchored to the
    * girl (target position when anchored, else lerped) relative to the local
    * player, with line width from {@link #getRenderOffset}.
    */
   void renderGirlColor(BaseGirlEntity girl, float partialTicks, Vector3fSpecial overlayColor, PortGeoBuffer buffer, PortGeoEntityState state) {
      overlayColor = new Vector3fSpecial(overlayColor.x / 255.0F, overlayColor.y / 255.0F, overlayColor.z / 255.0F);
      PoseStack poseStack = buffer.poseStack();
      poseStack.pushPose();
      poseStack.translate(0.0, 0.01, 0.0);
      Entity renderEntity = this.getRenderEntity(girl);
      Vec3 girlPos = girl.isAnchored()
         ? girl.getTargetPosition()
         : RotationHelper.lerpVec3dDouble(new Vec3(renderEntity.xOld, renderEntity.yOld, renderEntity.zOld), renderEntity.position(), partialTicks);
      Vec3 offset = girlPos.subtract(new Vec3(state.x, state.y, state.z));
      poseStack.translate(offset.x, offset.y, offset.z);
      buffer.bindTexture(LINE_TEXTURE);
      float lineWidth = getRenderOffset(girl, partialTicks, 1.0F, 5.0F);
      this.drawOverlayLines(buffer, girl, overlayColor, lineWidth);
      poseStack.popPose();
   }

   /**
    * Line width scaled by the girl's distance from the camera (5 blocks = max
    * width, closer = thinner), clamped 0..1 progress.
    */
   protected static float getRenderOffset(BaseGirlEntity girl, float partialTicks, float minWidth, float maxWidth) {
      EntityRenderer<?, ?> render = mc.getEntityRenderDispatcher().getRenderer(girl);
      Entity renderEntity = render instanceof GirlRenderer<?> renderer ? renderer.getRenderEntity(girl) : girl;
      Vec3 girlPos = girl.isAnchored()
         ? girl.getTargetPosition()
         : RotationHelper.lerpVec3dDouble(new Vec3(renderEntity.xOld, renderEntity.yOld, renderEntity.zOld), renderEntity.position(), partialTicks);
      Vec3 cameraPos = mc.gameRenderer.mainCamera().position();
      float distance = (float)cameraPos.distanceTo(girlPos);
      float clampedDistance = Math.abs(distance) / 5.0F;
      return RotationHelper.lerp(maxWidth, minWidth, ThreadNames.clampFloat(clampedDistance, 0.0F, 1.0F));
   }

   /// Line overlay hook (old `drawOverlayLines(Tessellator, BufferBuilder, entity, color, width)`).
   protected void drawOverlayLines(PortGeoBuffer buffer, BaseGirlEntity girl, Vector3fSpecial color, float lineWidth) {
   }

   /**
    * Draws a single colored line segment between two cached bone offsets.
    */
   protected static void renderNameLabel(PortGeoBuffer buffer, BaseGirlEntity girl, String startBone, String endBone, float r, float g, float b, float width) {
      buffer.begin(PortGeoBuffer.LINES);
      buffer.lineWidth(width);
      Vec3 startPos = girl.getCachedBoneOffset(startBone);
      Vec3 endPos = girl.getCachedBoneOffset(endBone);
      buffer.pos(startPos.x, startPos.y, startPos.z)
         .tex(0.0, 0.0)
         .color(r, g, b, 1.0F)
         .endVertex();
      buffer.pos(endPos.x, endPos.y, endPos.z)
         .tex(0.0, 0.0)
         .color(r, g, b, 1.0F)
         .endVertex();
      buffer.draw();
   }

   /**
    * Draws the bra-string tint chain (all {@code braString*} segments) in the
    * given color — used by the corruption/buff overlay renderers.
    */
   protected static void renderGirlTint(PortGeoBuffer buffer, BaseGirlEntity girl, Vector3fSpecial color, float width) {
      renderNameLabel(buffer, girl, "braStringMidStartR", "braStringMidMid1R", color.x, color.y, color.z, width);
      renderNameLabel(buffer, girl, "braStringMidMid1R", "braStringMidMid2R", color.x, color.y, color.z, width);
      renderNameLabel(buffer, girl, "braStringMidMid2R", "braStringMidMid3R", color.x, color.y, color.z, width);
      renderNameLabel(buffer, girl, "braStringMidMid3R", "braStringMidEndR", color.x, color.y, color.z, width);
      renderNameLabel(buffer, girl, "braStringMidEndR", "braStringBackR", color.x, color.y, color.z, width);
      renderNameLabel(buffer, girl, "braStringBackR", "braStringRightEndR", color.x, color.y, color.z, width);
      renderNameLabel(buffer, girl, "braStringRightEndR", "braStringRightStartR", color.x, color.y, color.z, width);
      renderNameLabel(buffer, girl, "braStringRightR", "braStringRightL", color.x, color.y, color.z, width);
      renderNameLabel(buffer, girl, "braStringMidStartL", "braStringMidMid1L", color.x, color.y, color.z, width);
      renderNameLabel(buffer, girl, "braStringMidMid1L", "braStringMidMid2L", color.x, color.y, color.z, width);
      renderNameLabel(buffer, girl, "braStringMidMid2L", "braStringMidMid3L", color.x, color.y, color.z, width);
      renderNameLabel(buffer, girl, "braStringMidMid3L", "braStringMidEndL", color.x, color.y, color.z, width);
      renderNameLabel(buffer, girl, "braStringMidEndL", "braStringBackL", color.x, color.y, color.z, width);
      renderNameLabel(buffer, girl, "braStringBackL", "braStringLeftEndL", color.x, color.y, color.z, width);
      renderNameLabel(buffer, girl, "braStringLeftEndL", "braStringLeftStartL", color.x, color.y, color.z, width);
   }

   protected void onBoneProcessing(PortGeoBuffer buffer, String boneName, PortBone bone) {
   }

   /**
    * Recursive bone render: per bone — held-item / trade-overlay hooks,
    * forced opacity for {@code ballL/ballR/cock}, {@link #onBoneProcessing},
    * armor tinting, and skipping (Head2 in first person, disallowed bones,
    * custom-part-replaced bones). Children switch to {@link #renderCustomBones}
    * when the bone carries an armor overlay (nonzero overlay alpha).
    */
   public void renderRecursively(PortGeoBuffer buffer, PortBone bone, float r, float g, float b, float a) {
      String boneName = bone.getName();
      if (boneName.equals("weapon") && this.renderEntity instanceof com.goonercraft.entity.Companion) {
         this.renderHeldItem(buffer, bone);
      }

      if (boneName.equals("itemRenderer") && this.renderEntity.getCurrentAction() == Action.PAYMENT) {
         this.renderTradeOverlay(buffer, bone);
      }

      if (boneName.equals("ballL") || boneName.equals("ballR") || boneName.equals("cock")) {
         a = 1.0F;
      }

      tempBuffer = buffer;
      // the stand-in's dick and balls: flagged for their wet sheen (Wetness)
      boolean dickPart = this.dickDepth > 0 || isLatexRoot(bone) || boneName.equals("ballL") || boneName.equals("ballR");
      if (dickPart) {
         this.dickDepth++;
         buffer.flag(true);
      }

      boolean latexRoot = this.latexDepth == 0 && isLatexRoot(bone) && this.wearsCondom();
      if (latexRoot || this.latexDepth > 0) {
         this.latexDepth++;
      }

      // a Warden condom: his dick (and balls) are the Warden's - dark slate with a cyan head, glowing and pulsing like
      // its heart, drawn in its own colours (a plain white texture, full bright), and bigger out of her (WardenDick)
      boolean wardenRoot = isLatexRoot(bone) || boneName.equals("ballL") || boneName.equals("ballR");
      boolean warden = this.wardenDepth == 0 && wardenRoot && WardenDick.worn(this.renderEntity);
      boolean dickRoot = warden && isLatexRoot(bone);
      float sx = bone.getScaleX(), sy = bone.getScaleY(), sz = bone.getScaleZ();
      Identifier textureBefore = null;
      int lightBefore = buffer.packedLight();
      if (warden) {
         // the shaft swells out of her; the balls are always the Warden's size (they hung lost under its base before)
         float s = dickRoot ? WardenDick.scale(this.renderEntity) : WardenDick.BALLS_SCALE;
         bone.setScaleX(sx * s);
         bone.setScaleY(sy * s);
         bone.setScaleZ(sz * s);

         textureBefore = buffer.boundTexture();
         buffer.draw();
         buffer.bindTexture(WardenDick.TEXTURE);
         buffer.light(WardenDick.LIGHT);
         buffer.begin(PortGeoBuffer.QUADS);
         float[] colour = WardenDick.colour(dickRoot ? WardenDick.SHAFT : WardenDick.BALLS);
         r = colour[0];
         g = colour[1];
         b = colour[2];
         this.wardenDepth++;
      } else if (this.wardenDepth > 0 && "nut".equals(boneName)) {
         float[] colour = WardenDick.colour(WardenDick.HEAD);
         r = colour[0];
         g = colour[1];
         b = colour[2];
      }

      // an armor piece in a draw of its own: enchanted with the glint, netherite in its own texture (NetheriteArmor)
      boolean styled = false;
      java.util.function.Function<Identifier, net.minecraft.client.renderer.rendertype.RenderType> typeBefore = null;
      Identifier styleTextureBefore = null;
      if (this.armorStyleDepth == 0 && boneName.startsWith("armor")) {
         ItemStack piece = GirlArmorLayer.armorPiece(this, boneName);
         if (!piece.isEmpty()) {
            boolean glint = piece.hasFoil();
            NetheriteArmor.Texture netherite = PortArmor.material(piece) == EquipmentAssets.NETHERITE
               ? NetheriteArmor.of(GeneTextures.baseOf(buffer.boundTexture()), GirlArmorLayer.uvBounds(bone)) : null;   // a lookalike's armor is the base's
            if (glint || netherite != null) {
               // a style switch, not a draw of its own: the piece stays part of the round body part around it
               styled = true;
               styleTextureBefore = buffer.boundTexture();
               typeBefore = buffer.quadType();
               if (netherite != null) {
                  this.uvWindow = netherite.window();
               }

               buffer.style(netherite != null ? netherite.id() : styleTextureBefore,
                  glint ? net.minecraft.client.renderer.rendertype.RenderTypes::armorCutoutNoCullGlint : typeBefore);
               this.armorStyleDepth++;
            }
         }
      }

      try {
         this.renderBoneTree(buffer, bone, boneName, r, g, b, a);
      } finally {
         if (styled) {
            this.armorStyleDepth--;
            buffer.style(styleTextureBefore, typeBefore);
            this.uvWindow = null;
         }

         if (warden) {
            this.wardenDepth--;
            buffer.draw();
            buffer.bindTexture(textureBefore);
            buffer.light(lightBefore);
            buffer.begin(PortGeoBuffer.QUADS);
            bone.setScaleX(sx);
            bone.setScaleY(sy);
            bone.setScaleZ(sz);
         }

         if (this.latexDepth > 0) {
            this.latexDepth--;
         }

         if (dickPart) {
            this.dickDepth--;
            buffer.flag(this.dickDepth > 0);
         }
      }
   }

   /// Depth inside the stand-in's dick bones (and balls) while they are recorded.
   private int dickDepth;

   /// Screenshots only: forces round shading on (true) or off (false); null = the player's setting.
   public static Boolean portRoundShading = null;
   /// Round shading: breasts and butt cheeks are stacks of cubes; their lighting is bent into one smooth round shape
   /// each ([PortGeoBuffer#roundNormals]), unless the player picked the blocky look ([ClientConfig#BLOCKY_BODY]). One
   /// rounded part: a whole breast or cheek, its pieces included (an outfit's own copy may carry a prefix, `villTop_`).
   private static final java.util.regex.Pattern ROUND_PARTS = java.util.regex.Pattern.compile(
      "(\\w+_)?(bra[LR]side\\d*|boobPrevie?w[LR]|preview[LR]|boob[LR]|cheek[LR])");
   /// The bone holding both breasts and the piece between them ([#ROUND_MIDDLE]).
   private static final java.util.regex.Pattern ROUND_PAIR = java.util.regex.Pattern.compile("(\\w+_)?(armorBoobs|bra)");
   private static final java.util.regex.Pattern ROUND_MIDDLE = java.util.regex.Pattern.compile("(\\w+_)?midsection\\d*");
   /// Inside a [#ROUND_PAIR]: the breasts' ellipsoids and the middle pieces' vertex ranges, bent once both are known.
   private java.util.List<float[]> roundShapes;
   private java.util.List<int[]> roundMiddles;
   /// Inside a rounded part (its own pieces are part of its shape).
   protected boolean roundInside;
   private static final float ROUND_STRENGTH = 1.0F;

   static boolean roundShading() {
      if (portRoundShading != null) {
         return portRoundShading;
      }

      try {
         return !com.goonercraft.ClientConfig.BLOCKY_BODY.get();
      } catch (IllegalStateException notLoaded) {
         return true;
      }
   }

   private void renderBoneTree(PortGeoBuffer buffer, PortBone bone, String boneName, float r, float g, float b, float a) {
      this.portRound(buffer, bone, boneName, () -> this.renderBoneTreeInner(buffer, bone, boneName, r, g, b, a));
   }

   /// A rounded part made of its own cubes only (its children are rounded on their own): a goblin's thick thigh holds
   /// her shin. Only when built from many cubes ([#ROUND_OWN_MIN_CUBES]): a plain box leg stays a box.
   private static final java.util.regex.Pattern ROUND_OWN = java.util.regex.Pattern.compile(
      "(\\w+_)?((meat|armor)?(Leg|Shin)[LR]|shin[LR]|meatCheek[LR]|fuckhole|[LR]side)");   // Galath's pussy, Manglelie's lips (Lside, Rside): own cubes rounded
   private static final int ROUND_OWN_MIN_CUBES = 20;
   /// Rounded along their own axes ([PortGeoBuffer#roundOriented]): the dick's shaft and head, the balls.
   private static final java.util.regex.Pattern ROUND_TURNING = java.util.regex.Pattern.compile("(\\w+_)?(shaft|nut|ball[LR]|futaCock|futaBall(LL|LR)|caule|BOLA[LR])(_j)?");   // Elliot: caule (shaft and head), BOLAL, BOLAR. Galath's futa dick and balls too; _j: the joiner's (JoinScenes)
   private PortBone roundOwnBone;
   private int roundOwnFrom = -1;

   /// After a bone's own cubes, before its children: rounds them when it is a [#ROUND_OWN] part.
   protected final void portOwnCubesDone(PortGeoBuffer buffer, PortBone bone) {
      if (bone != this.roundOwnBone || this.roundOwnFrom < 0) {
         return;
      }

      this.roundInside = false;
      if (buffer.vertexCount() > this.roundOwnFrom) {
         buffer.roundNormals(this.roundOwnFrom, ROUND_STRENGTH);
         if (BodyParts.isCustomBone(this, bone)) {
            buffer.tintRange(this.roundOwnFrom, BodyParts.OFFSET_VEC);
         }
      }

      this.roundOwnFrom = -1;
   }

   private static final int KIND_OWN = 1;
   private static final int KIND_TURNING = 2;
   private static final int KIND_PART = 4;
   private static final int KIND_PAIR = 8;
   private static final int KIND_MIDDLE = 16;
   /// Bone name → which round patterns it matches (KIND_* bits): matching them for every bone every frame showed up
   /// in the profile.
   private static final java.util.Map<String, Integer> ROUND_KINDS = new java.util.concurrent.ConcurrentHashMap<>();

   private static int roundKind(String boneName) {
      return ROUND_KINDS.computeIfAbsent(boneName, name -> (ROUND_OWN.matcher(name).matches() ? KIND_OWN : 0)
         | (ROUND_TURNING.matcher(name).matches() ? KIND_TURNING : 0) | (ROUND_PARTS.matcher(name).matches() ? KIND_PART : 0)
         | (ROUND_PAIR.matcher(name).matches() ? KIND_PAIR : 0) | (ROUND_MIDDLE.matcher(name).matches() ? KIND_MIDDLE : 0));
   }

   /// Draws one bone with its children (`draw`) and rounds its shading when it is a breast or butt cheek ([#ROUND_PARTS])
   /// or the bone holding both breasts ([#ROUND_PAIR]). Shared by every girl renderer's bone recursion.
   protected final void portRound(PortGeoBuffer buffer, PortBone bone, String boneName, Runnable draw) {
      if (this.roundInside || !roundShading()) {
         draw.run();
         return;
      }

      int kind = roundKind(boneName);
      if (bone.childCubes.size() >= ROUND_OWN_MIN_CUBES && (kind & KIND_OWN) != 0) {
         PortBone ownBefore = this.roundOwnBone;
         int fromBefore = this.roundOwnFrom;
         this.roundOwnBone = bone;
         this.roundOwnFrom = buffer.vertexCount();
         this.roundInside = true;   // until its own cubes are done (#portOwnCubesDone)
         try {
            draw.run();
         } finally {
            this.roundInside = false;
            this.roundOwnBone = ownBefore;
            this.roundOwnFrom = fromBefore;
         }

         return;
      }

      if ((kind & KIND_TURNING) != 0) {
         int from = buffer.vertexCount();
         this.roundInside = true;
         try {
            draw.run();
         } finally {
            this.roundInside = false;
         }

         buffer.roundOriented(from, ROUND_STRENGTH);
         if (BodyParts.isCustomBone(this, bone)) {
            buffer.tintRange(from, BodyParts.OFFSET_VEC);
         }

         return;
      }

      if ((kind & KIND_PART) != 0) {
         int from = buffer.vertexCount();
         this.roundInside = true;
         try {
            draw.run();
         } finally {
            this.roundInside = false;
         }

         if (buffer.vertexCount() > from) {
            float[] shape = buffer.roundNormals(from, ROUND_STRENGTH);
            if (shape != null && this.roundShapes != null) {
               this.roundShapes.add(shape);
            }

            if (BodyParts.isCustomBone(this, bone)) {
               buffer.tintRange(from, BodyParts.OFFSET_VEC);
            }
         }

         return;
      }

      boolean pair = (kind & KIND_PAIR) != 0;
      java.util.List<float[]> shapesBefore = this.roundShapes;
      java.util.List<int[]> middlesBefore = this.roundMiddles;
      if (pair) {
         this.roundShapes = new java.util.ArrayList<>();
         this.roundMiddles = new java.util.ArrayList<>();
      }

      int from = buffer.vertexCount();
      draw.run();
      int to = buffer.vertexCount();
      if (to > from && this.roundMiddles != null && (kind & KIND_MIDDLE) != 0) {
         this.roundMiddles.add(new int[]{from, to});
      }

      if (pair) {
         for (int[] range : this.roundMiddles) {
            buffer.bendNormals(range[0], range[1], this.roundShapes, ROUND_STRENGTH);
         }

         this.roundShapes = shapesBefore;
         this.roundMiddles = middlesBefore;
      }
   }

   private void renderBoneTreeInner(PortGeoBuffer buffer, PortBone bone, String boneName, float r, float g, float b, float a) {
      this.onBoneProcessing(buffer, boneName, bone);
      MATRIX_STACK.push();
      MATRIX_STACK.translate(bone);
      MATRIX_STACK.moveToPivot(bone);
      MATRIX_STACK.rotate(bone);
      MATRIX_STACK.scale(bone);
      if (this.latexDepth == 1) {
         this.latex.recordLatexBase();
      }

      if (this.isSceneHole(boneName)) {
         Vector4f hole = MATRIX_STACK.getModelMatrix().transform(new Vector4f(0.0F, 0.0F, 0.0F, 1.0F));
         this.latex.latexHole = new Vector3f(hole.x(), hole.y(), hole.z());
      }

      com.goonercraft.client.fluid.BodyFluid.bone(boneName, MATRIX_STACK.getModelMatrix(), bone.isHidden);

      MATRIX_STACK.moveBackFromPivot(bone);
      if ("Head2".equals(boneName) && !this.shouldRenderHead2()
            || this.povBody() && POV_ARMS.contains(boneName)) {   // (his arms too: they hung in front of his eyes)
         MATRIX_STACK.pop();
      } else if (!this.isBoneAllowedForRender(boneName)) {
         MATRIX_STACK.pop();
      } else {
         if (!bone.isHidden) {
            Vector4f armorColor = GirlArmorLayer.calculateBoneArmorColor(this, boneName, r, g, b);
            r = armorColor.x;
            g = armorColor.y;
            b = armorColor.z;
            double armorAlpha = armorColor.w;
            boolean ownChest = "Torso2".equals(boneName) && this.povBody()   // his chest from his own eyes: left out (his dick hangs under it)
               || ("Torso2_j".equals(boneName) || "Head2_j".equals(boneName)) && this.joinerFirstPerson();   // the joiner's too, and
               // his head (only its cubes: its place is still kept, his eyes are put there, JoinClient)
            if (!ownChest && !this.activeCustomPartBones.contains(boneName) && (TEST_BARE_BONES.isEmpty() || !TEST_BARE_BONES.contains(boneName))
                  && this.drawsCubesOf(bone)) {
               for (GeoCube cube : bone.childCubes) {
                  MATRIX_STACK.push();
                  this.currentRenderingBone = bone;
                  this.renderCubeGeometry(buffer, cube, r, g, b, a, armorAlpha);
                  MATRIX_STACK.pop();
                  if (this.latexDepth > 0) {
                     this.latex.recordLatexCube(cube);
                  }
               }
            }

            this.portOwnCubesDone(buffer, bone);

            for (PortBone childBone : bone.childBones) {
               if (armorAlpha == 0.0) {
                  this.renderRecursively(buffer, childBone, r, g, b, a);
               } else {
                  this.renderCustomBones(buffer, childBone, r, g, b, a, armorAlpha);
               }
            }
         }

         try {
            MATRIX_STACK.pop();
         } catch (IllegalStateException e) {
         }
      }
   }

   protected Vector4f createOverlayColor(float r, float g, float b) {
      return new Vector4f(r, g, b, 0.0F);
   }

   /**
    * Armor bones only render on NPC girls (the player's own armor is drawn by
    * the vanilla player renderer).
    */
   /// Dev-only: bones the scene test hides for a close-up (the stand-in's arms in front of his dick); empty otherwise.
   public static final java.util.Set<String> TEST_HIDDEN_BONES = new java.util.HashSet<>();
   /// Dev-only: bones whose own cubes the scene test hides, their children still drawn (his torso, the dick on it).
   public static final java.util.Set<String> TEST_BARE_BONES = new java.util.HashSet<>();
   public static int testHiddenCount;

   boolean isBoneAllowedForRender(String boneName) {
      if (!TEST_HIDDEN_BONES.isEmpty() && TEST_HIDDEN_BONES.contains(boneName)) {
         testHiddenCount++;
         return false;
      }

      if (RIDER_PRIVATES.contains(boneName) && this.renderEntity.getFirstPassenger() instanceof net.minecraft.world.entity.player.Player) {
         return false;   // flying her: his dick stays out of the way
      }

      if ("steve".equals(boneName) && this.localRiderFirstPerson()) {
         return false;
      }

      if ("head".equals(boneName) && this.localRiderFirstPerson() && com.goonercraft.ClientConfig.HIDE_MOUNT_HEAD.get()) {
         return false;   // the setting: her head out of his view while he rides her
      }

      return !boneName.startsWith("armor") ? true : this.renderEntity instanceof com.goonercraft.entity.Companion;
   }

   /// The rider's dick and balls in her flight pose (the steve bone), hidden while he rides her.
   static final java.util.Set<String> RIDER_PRIVATES = java.util.Set.of("cock", "ballL", "ballR");

   /// Depth inside an armor piece drawn in its own render state (glint / netherite), and the netherite texture's
   /// window in her texture (null when none): UVs are moved into it ([#renderCubeGeometry]).
   private int armorStyleDepth;
   float[] uvWindow;

   /**
    * Captures the current model matrix for custom-part world-position
    * computation later in the frame.
    */
   public void captureGlobalMatrix(T entity, float partialTicks, float r, float g, float b, float a) {
   }

   /**
    * Custom-bone recursion (used for armor-overlay children and by
    * {@link GirlRendererBase}): like {@link #renderRecursively} minus the
    * armor tinting, with per-cube GL pushes and forced opacity on the genital
    * bones. Skipped in the {@link SexWorldClient} preload world.
    */
   public void renderCustomBones(PortGeoBuffer buffer, PortBone bone, float r, float g, float b, float a, double overlayAlpha) {
      // an armor piece's own breasts / cheeks are rounded like the body's (Jenny's `armorBoobs` holds `braLside`)
      this.portRound(buffer, bone, bone.getName(), () -> GirlArmorLayer.renderArmorBones(this, buffer, bone, r, g, b, a, overlayAlpha));
   }

   /// His own idle girl body is not drawn for him in first person (Gender Fluid).
   @Override
   public boolean shouldRender(T entity, net.minecraft.client.renderer.culling.Frustum frustum, double x, double y, double z, float partialTicks) {
      if (com.goonercraft.client.genderfluid.GenderFluidClient.hideOwnBody(entity)) {
         if (entity.playerOwned()) {
            TEST_OWNED_STATS[0]++;
         }

         return false;
      }

      // his girl body in her scene: never culled (from her eyes her bounding box, left at her feet while the scene pose
      // carries her body forward, is behind the camera: she wasn't drawn and her animation, so her scene, froze)
      boolean render = entity.playerOwned() && com.goonercraft.genderfluid.GenderFluid.busy(entity)
         || entity instanceof com.goonercraft.entity.AmalythEntity && entity.getCurrentAction().hasPlayer   // her scenes fly high over her bounding box
         || super.shouldRender(entity, frustum, x, y, z, partialTicks);
      if (entity.playerOwned()) {
         TEST_OWNED_STATS[render ? 1 : 2]++;
      }

      return render;
   }

   /// Test harness: a player girl body's frames skipped as his own / drawn / culled, and her model passes.
   public static final int[] TEST_OWNED_STATS = new int[4];

   /**
    * The {@code Head2} bone is hidden in first person while the girl is
    * controlled by the local player (it would clip into the view).
    */
   /// The stand-in's arms, left out with his head while the camera is at his eyes ([#shouldRenderHead2]).
   private static final java.util.Set<String> POV_ARMS = java.util.Set.of("RightArm", "LeftArm");

   /// His camera rides the stand-in's head ([com.goonercraft.client.util.PositionData#standInCamera]) in first person:
   /// his chest and arms are left out (from inside his head they filled the view).
   private boolean povBody() {
      return !this.shouldRenderHead2() && com.goonercraft.client.util.PositionData.standInCamera(this.renderEntity);
   }

   /// The local player joined her scene and looks from his own eyes (his rig's head is left out then).
   private boolean joinerFirstPerson() {
      return mc.player != null && mc.options.getCameraType().isFirstPerson()
         && mc.player.getUUID().equals(com.goonercraft.entity.JoinScenes.joiner(this.renderEntity));
   }

   protected boolean shouldRenderHead2() {
      return !this.renderEntity.isControlledByLocalPlayer() || !mc.options.getCameraType().isFirstPerson();
   }

   /// Flying her in first person: his whole body in her flight pose (the steve bone) is left out, as vanilla never
   /// draws your own body in first person (his head sat right in the camera, his back in front of it).
   protected boolean localRiderFirstPerson() {
      return mc.player != null && this.renderEntity.getFirstPassenger() == mc.player && mc.options.getCameraType().isFirstPerson();
   }

   /// Transformed normal of a quad (shared by the cube renderers). A flat cube (a face's blush, mouth, eyes) keeps its
   /// own: GeckoLib turned a flat cube's normal positive after the pose, so a face looking down (her head tipped onto
   /// him) lit its blush and mouth as if they faced the sky, bright on her shaded face.
   protected static Vector3f portQuadNormal(GeoCube cube, GeoQuad quad) {
      Vector3f normal = new Vector3f(quad.normalX(), quad.normalY(), quad.normalZ());
      MATRIX_STACK.getNormalMatrix().transform(normal);
      return normal;
   }

   public void renderCubeGeometry(PortGeoBuffer buffer, GeoCube cube, float r, float g, float b, float a, double textureVOffset) {
      MATRIX_STACK.moveToPivot(cube);
      MATRIX_STACK.rotate(cube);
      MATRIX_STACK.moveBackFromPivot(cube);
      if (this.currentRenderingBone != null) {
         com.goonercraft.client.fluid.BodyFluid.cube(this.currentRenderingBone.getName(), cube, MATRIX_STACK.getModelMatrix());
      }

      // where each vertex is in her rest pose: the wet pass reads the cum on her there (one stain for her whole body)
      org.joml.Matrix4f rest = this.renderEntity == null ? null : com.goonercraft.client.fluid.Wetness.restMatrix(this.renderEntity, cube);
      org.joml.Vector3f restAt = rest == null ? null : new org.joml.Vector3f();

      for (GeoQuad quad : cube.quads()) {
         if (quad != null) {
            float[] paintUv = this.uvWindow == null && this.renderEntity != null
               ? com.goonercraft.client.paint.PaintClient.quad(this.renderEntity, buffer, cube, quad, MATRIX_STACK.getModelMatrix(), textureVOffset) : null;
            int corner = 0;

            Vector3f normal = portQuadNormal(cube, quad);
            Vec3 worldColor = this.roundInside ? new Vec3(r, g, b)   // tinted per vertex once rounded (#renderBoneTree)
               : BodyParts.getBoneWorldPosition(this, this.currentRenderingBone, new Vec3(r, g, b), normal);

            for (GeoVertex vertex : quad.vertices()) {
               Vector4f matrixPos = new Vector4f(vertex.posX(), vertex.posY(), vertex.posZ(), 1.0F);
               MATRIX_STACK.getModelMatrix().transform(matrixPos);
               com.goonercraft.client.gui.ui.PreviewFit.add(matrixPos.x, matrixPos.y, matrixPos.z);
               double u = vertex.texU() + textureVOffset;
               double v = vertex.texV();
               if (this.uvWindow != null) {   // a netherite piece: into its own texture
                  u = (u - this.uvWindow[0]) / this.uvWindow[2];
                  v = (v - this.uvWindow[1]) / this.uvWindow[3];
               }

               if (restAt != null) {
                  com.goonercraft.client.fluid.Wetness.restCoords(rest, vertex.posX(), vertex.posY(), vertex.posZ(), restAt);
                  buffer.rest(restAt.x, restAt.y, restAt.z);
               }

               if (paintUv != null && corner < 4) {
                  buffer.paintUv(paintUv[corner * 2], paintUv[corner * 2 + 1]);
               }

               corner++;
               buffer.pos(matrixPos.x(), matrixPos.y(), matrixPos.z())
                  .tex(u, v)
                  .color((float)worldColor.x, (float)worldColor.y, (float)worldColor.z, a)
                  .normal(normal.x(), normal.y(), normal.z())
                  .endVertex();
            }
         }
      }
   }

   /**
    * Payment item shown on the {@code itemRenderer} bone during a
    * {@code PAYMENT} action, keyed by the girl's current hand state:
    * doggy=2 diamonds, blowjob=3 emeralds, strip=1 gold ingot,
    * boobjob=2 ender pearls, touch_boobs=2 fish(1), sex=3 fish, else none.
    */
   protected ItemStack getPaymentItemStack() {
      // a data-scene girl (the village woman) shows what her running scene costs (her service price), up to three
      if (this.renderEntity instanceof com.goonercraft.entity.DataSceneGirlEntity girl && girl.runningScene() != null) {
         ItemStack price = girl.scenePrice(girl.runningScene());
         return price == null || price.isEmpty() ? null : new ItemStack(price.getItem(), Math.min(3, price.getCount()));
      }

      switch (this.renderEntity.scenes().baseName(this.renderEntity.getDataManager().get(BaseGirlEntity.GIRL_HAND_STATES))) {   // a pack scene pays like its base
         case "doggy":
            return new ItemStack(Items.DIAMOND, 2);
         case "blowjob":
            return new ItemStack(Items.EMERALD, 3);
         case "strip":
            return new ItemStack(Items.GOLD_INGOT, 1);
         case "boobjob":
            return new ItemStack(Items.EMERALD, 3);
         case "touch_boobs":
            return new ItemStack(Items.SALMON, 2);
         case "sex":
            return new ItemStack(Items.COD, 3);
         default:
            return null;
      }
   }

   /**
    * Renders the payment items fanned in front of the girl on the
    * {@code itemRenderer} bone: per item, flush pending vertices, apply the
    * bone transform + rotations, fan 2nd/3rd items sideways, then re-bind the
    * entity texture and restart the buffer.
    */
   protected void renderTradeOverlay(PortGeoBuffer buffer, PortBone bone) {
      ItemStack paymentStack = this.getPaymentItemStack();
      if (paymentStack != null) {
         for (int i = 0; i < paymentStack.getCount(); i++) {
            PoseStack poseStack = buffer.poseStack();
            poseStack.pushPose();
            buffer.draw();
            MATRIX_STACK.applyTo(poseStack, bone);
            poseStack.mulPose(new Matrix4f().rotation((float)Math.toRadians(bone.getRotationX() + 2.5), 0.0F, 0.0F, 1.0F));
            poseStack.mulPose(new Matrix4f().rotation((float)Math.toRadians(bone.getRotationY()), 0.0F, 1.0F, 0.0F));
            poseStack.mulPose(new Matrix4f().rotation((float)Math.toRadians(bone.getRotationZ()), 1.0F, 0.0F, 0.0F));
            switch (i) {
               case 1:
                  poseStack.rotateDegrees(Axis.ZP, -15.0F);
                  poseStack.translate(0.0, 0.0, -0.025);
                  break;
               case 2:
                  poseStack.rotateDegrees(Axis.ZP, 15.0F);
                  poseStack.translate(0.0, 0.0, 0.025);
            }

            poseStack.scale(this.renderEntity.scaleFactor, this.renderEntity.scaleFactor, this.renderEntity.scaleFactor);
            buffer.renderItem(this.renderEntity, new ItemStack(paymentStack.getItem(), 1), ItemDisplayContext.THIRD_PERSON_RIGHT_HAND);
            buffer.bindTexture(this.getEntityTexture(this.renderEntity));
            buffer.begin(PortGeoBuffer.QUADS);
            poseStack.popPose();
         }
      }
   }

   /// Amber's bow (made on first use).
   ItemStack amberBow;

   protected ItemStack resolveHeldItemStack(@Nullable ItemStack stack) {
      return stack;
   }

   /**
    * Renders the held weapon/bow on the {@code weapon} bone for NPC girls:
    * weapon (attack mode 1) or bow (mode 2); a drawn bow gets an increasing
    * pull progress (item-use count) and bow-hold rotation, attacks get stab
    * (thrust offset + rotation) or slash rotations from the entity's swing
    * state. Resets the buffer + texture binding afterwards.
    */
   protected void renderHeldItem(PortGeoBuffer buffer, PortBone bone) {
      if (this.renderEntity instanceof com.goonercraft.entity.AmberEntity amber) {
         ItemStack bow = amber.getDataManager().get(BaseGirlEntity.BOW);
         int mode = amber.getDataManager().get(BaseGirlEntity.ATTACK_MODE);
         ItemStack held = mode == 1 ? amber.getDataManager().get(BaseGirlEntity.WEAPON) : amber.aiming() ? bow : ItemStack.EMPTY;
         if (amber.aiming() && held.isEmpty()) {
            if (this.amberBow == null) {
               this.amberBow = new ItemStack(Items.BOW);   // not at class load: items are bound later
            }

            held = this.amberBow;
         }

         if (!held.isEmpty()) {   // the archer: her bow while she aims (its string back as she draws), else her blade
            PoseStack poseStack = buffer.poseStack();
            poseStack.pushPose();
            buffer.draw();
            MATRIX_STACK.applyTo(poseStack, bone);
            if (held.getItem() instanceof BowItem) {
               poseStack.rotateDegrees(Axis.XP, 140.0F);   // upright in her hand, Jenny's turn (same rig)
               poseStack.translate(0.0F, 0.22F, 0.0F);
               amber.setHeldItemOverride(held);
               amber.setItemUseCount(Math.round(held.getUseDuration(amber) - amber.drawProgress(0.0F) * 20.0F));
            }

            buffer.renderItem(this.renderEntity, held, ItemDisplayContext.THIRD_PERSON_RIGHT_HAND);
            buffer.bindTexture(this.getEntityTexture(this.renderEntity));
            buffer.begin(PortGeoBuffer.QUADS);
            poseStack.popPose();
         }

         return;
      }

      if (this.renderEntity != null) {
         if (this.renderEntity instanceof AbstractGirlNpcEntity) {
            AbstractGirlNpcEntity girl = (AbstractGirlNpcEntity)this.renderEntity;
            int attackMode = girl.getDataManager().get(AbstractGirlNpcEntity.ATTACK_MODE);
            if (girl.getCurrentAction() != Action.BOW) {
               this.bowPullProgress = 0.0F;
            }

            ItemStack heldStack = null;
            if (attackMode == 1) {
               heldStack = girl.getDataManager().get(AbstractGirlNpcEntity.WEAPON);
            } else if (attackMode == 2) {
               heldStack = girl.getDataManager().get(AbstractGirlNpcEntity.BOW);
            }

            heldStack = this.resolveHeldItemStack(heldStack);
            if (heldStack != null) {
               if (heldStack.getItem().equals(Items.BOW) && girl.getCurrentAction() == Action.BOW) {
                  this.bowPullProgress += 0.015F;
                  girl.setItemUseCount(Math.round(-this.bowPullProgress * 20.0F + heldStack.getUseDuration(girl)));
                  girl.setHeldItemOverride(heldStack);
               }

               PoseStack poseStack = buffer.poseStack();
               poseStack.pushPose();
               buffer.draw();
               MATRIX_STACK.applyTo(poseStack, bone);
               if (heldStack.getItem() instanceof BowItem) {
                  poseStack.rotateDegrees(Axis.XP, girl.holdBowRot);
               } else if (girl.getCurrentAction() == Action.ATTACK && girl.nextAttack == 0) {
                  poseStack.translate(girl.swordOffsetStab.x, girl.swordOffsetStab.y, girl.swordOffsetStab.z);
                  poseStack.rotateDegrees(Axis.XP, girl.stabSwordRot);
               } else {
                  poseStack.rotateDegrees(Axis.XP, girl.slashSwordRot);
               }

               buffer.renderItem(this.renderEntity, heldStack, ItemDisplayContext.THIRD_PERSON_RIGHT_HAND);
               buffer.bindTexture(this.getEntityTexture(this.renderEntity));
               buffer.begin(PortGeoBuffer.QUADS);
               poseStack.popPose();
            }
         }
      }
   }

}
