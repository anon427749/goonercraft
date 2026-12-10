package com.goonercraft.client.renderer;

import com.geckolib.cache.GeckoLibResources;
import com.geckolib.cache.model.BakedGeoModel;
import com.geckolib.cache.model.GeoQuad;
import com.geckolib.cache.model.GeoVertex;
import com.geckolib.cache.model.cuboid.GeoCube;
import com.goonercraft.api.LightingType;
import com.goonercraft.client.gui.ClothingScreen;
import com.goonercraft.client.model.PortBone;
import com.goonercraft.client.model.PortMatrixStack;
import com.goonercraft.client.model.GirlAnimationProcessor;
import com.goonercraft.client.model.GirlModelBase;
import com.goonercraft.compat.PortGeo;
import com.goonercraft.compat.PortIds;
import com.goonercraft.entity.BaseGirlEntity;
import com.goonercraft.entity.BodyParts;
import com.goonercraft.entity.BoneType;
import com.goonercraft.entity.CustomModelEntity;
import com.goonercraft.networking.PacketHandler;
import com.goonercraft.networking.UploadModelStringPacket;
import com.goonercraft.util.RotationHelper;
import com.goonercraft.util.ServerWhitelistManager;
import com.goonercraft.util.ThreadNames;
import com.goonercraft.util.WorldUtils;
import com.goonercraft.util.GirlRegistry;
import com.goonercraft.util.TrigMath;
import com.goonercraft.util.IBoneRotationSupplier;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import java.util.AbstractMap.SimpleEntry;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map.Entry;
import java.util.UUID;
import javax.annotation.Nullable;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.OrderedSubmitNodeCollector;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.util.LightCoordsUtil;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.SubmitCustomGeometryEvent;
import net.neoforged.neoforge.common.NeoForge;
import org.joml.Vector3f;
import org.joml.Vector4f;

/**
 * Renders {@link CustomModelEntity} — the custom model parts (dildos, outfits,
 * scene props) attached to a girl's bones. Used in three places: the
 * {@link ClothingScreen} preview, the {@code ClothingScreen} customization
 * list previews, and — critically — {@link #renderSexSceneEffects}, which
 * renders the girl's active custom parts at scene render time.
 * <p>
 * <b>Attachment.</b> A part model's root bone is replaced by the girl's bone
 * matrix stack for the mapped bone ({@link #renderBoneEffect}: custom leg/arm
 * names map to the girl's vanilla bone names via {@link #initBoneMaps}), so
 * the part follows the girl's animation. Item models additionally rotate with
 * {@code ClothingScreen.currentModelYaw}.
 * <p>
 * <b>Sentinel angles.</b> The render yaw sentinels 1.876945 and
 * 2.876945 select "render at world
 * position" (free-standing preview) instead of bone attachment; {@code isCustom}
 * flags the per-part scene-effect renders. Anchored girls render the part at
 * their target position with their yaw. Do not change these sentinels.
 * <p>
 * <b>Lighting.</b> {@link ServerWhitelistManager.ModelData} may declare
 * SEXMOD lighting (fake shading from the entity look vector) or FULLBRIGHT
 * (GL lighting off); otherwise the part is tinted by the host girl's block
 * light level.
 * <p>
 * CLIENT-side render thread only.
 */
/// Renderer of the attached model parts ([CustomModelEntity]). They never exist in the world: [GirlRenderer] calls [#renderSexSceneEffects] after
/// every pass of a mod entity, which renders each part of that entity through this renderer like 1.12's
/// `renderManager.renderEntity(part, ...)`; GUIs draw single parts through the normal entity pipeline with the marker
/// "partial ticks" `1.876945` / `2.876945`.
///
/// The 1.12 drawing code is kept: the old `doRender` body ([#doRenderScene]) runs at render state extraction and records the
/// model's vertices (transformed by the part's `matrixStack`); `submit` replays them with the old GL transform
/// (host offset, GeckoLib's `180 - body yaw` rotation, `0.01` lift). Parts of entities rendered in the world are
/// submitted with the level's custom geometry ([SubmitCustomGeometryEvent]); parts of entities rendered with a marker
/// value (GUI previews) are submitted right away at the host's pose.
public class CustomModelRenderer extends EntityRenderer<CustomModelEntity, CustomModelRenderer.PortPartState> {
   Minecraft mc;
   CustomModelEntity sceneEntity = null;
   ServerWhitelistManager.ModelData modelData = null;
   HashMap<String, String> legBoneMap = new HashMap<>();
   HashMap<String, String> bodyBoneMap = new HashMap<>();
   HashMap<String, IBoneRotationSupplier> boneRotations = new HashMap<>();
   public static boolean isCustom = false;
   Vec3 colorScale = new Vec3(1.0, 1.0, 1.0);
   Vec3 lightingPos;
   private final GirlModelBase<CustomModelEntity> portModel;
   /// Parts of world-rendered entities waiting for the level's custom geometry submission of this frame.
   private static final List<Entry<CustomModelRenderer, PortPartState>> PORT_WORLD_PARTS = new ArrayList<>();
   private static boolean portListening = false;

   public Identifier getEntityTexture(CustomModelEntity sceneEntity) {
      return PortIds.of("goonercraft", "textures/entity/kobold/egg.png");
   }

   @SuppressWarnings("unchecked")
   public CustomModelRenderer(EntityRendererProvider.Context ctx, GirlModelBase<?> model) {
      super(ctx);
      this.portModel = (GirlModelBase<CustomModelEntity>)(GirlModelBase)model;
      this.mc = Minecraft.getInstance();
      this.initBoneMaps();
      portListen();
   }

   private static synchronized void portListen() {
      if (!portListening) {
         portListening = true;
         NeoForge.EVENT_BUS.addListener(CustomModelRenderer::portSubmitWorldParts);
      }
   }

   /**
    * Maps custom part bone names onto the girl's vanilla bone names
    * (customLegL->legL, customArmL->armL, top->upperBody, ...) and registers
    * the lower-arm rotation suppliers (the parts' forearm bends follow the
    * girl's arm angles).
    */
   void initBoneMaps() {
      this.legBoneMap.put("customLegL", "legL");
      this.legBoneMap.put("customShinL", "shinL");
      this.legBoneMap.put("customLegR", "legR");
      this.legBoneMap.put("customShinR", "shinR");
      this.bodyBoneMap.put("top", "upperBody");
      this.bodyBoneMap.put("customArmL", "armL");
      this.bodyBoneMap.put("customLowerArmL", "lowerArmL");
      this.bodyBoneMap.put("customArmR", "armR");
      this.bodyBoneMap.put("customLowerArmR", "lowerArmR");
      this.boneRotations.put("lowerArmR", girl -> TrigMath.wrapDegrees(girl.getRightArmAngle()));
      this.boneRotations.put("lowerArmL", girl -> TrigMath.wrapDegrees(girl.getLeftArmAngle()));
   }

   /**
    * Whether the part model should be drawn at all: item models and disabled
    * models are skipped; when no server whitelist exists yet, the part is
    * removed from the girl's custom-part set (and the new set uploaded to the
    * server) so stale parts don't linger client-side.
    */
   boolean shouldRenderItemModel(CustomModelEntity sceneEntity) {
      String modelCode = sceneEntity.getModelCode();
      if (sceneEntity.isItemModel) {
         return false;
      }

      if (ServerWhitelistManager.isModelDisabled(modelCode)) {
         return false;
      }

      if (ServerWhitelistManager.getCustomModelsKey() != null) {
         return true;
      }

      UUID girlUuid = sceneEntity.getGirlIdFromCode();
      BaseGirlEntity girl = BaseGirlEntity.getClientGirlEntity(girlUuid);
      if (girl == null) {
         return true;
      }

      HashSet customParts = girl.getCustomPartsSet();
      customParts.remove(modelCode);
      String encodedParts = BaseGirlEntity.encodeCustomParts(customParts);
      PacketHandler.networkWrapper.sendToServer(new UploadModelStringPacket(encodedParts, sceneEntity.getGirlIdFromCode()));
      return true;
   }

   /// Whether a GeckoLib model is known under `res` (run-time models of [ServerWhitelistManager] or GeckoLib's own cache).
   private static boolean portModelExists(Identifier res) {
      return ServerWhitelistManager.portBakedModel(res) != null || GeckoLibResources.getBakedModels().cache().containsKey(PortGeo.model(res.toString()));
   }

   /**
    * Static hook called from {@link GirlRenderer#doRenderEntity} after each
    * girl render: spawns a temporary {@link CustomModelEntity} per active custom
    * part and renders it at the origin (bone attachment happens via the
    * sentinel-angle path). The temporary entities must never be added to the
    * world — they exist only for the render call. CLIENT-side.
    */
   /// Client only. Called by [GirlRenderer] after each render pass of `girl`.
   public static void renderSexSceneEffects(BaseGirlEntity girl, float partialTicks) {
      if (!girl.isRemoved()) {
         if (girl.level().isClientSide()) {
            if (girl.hasCustomParts()) {
               // A full-girl reskin replaces the base model; rendering legacy
               // bone-attached parts on top would double-layer the textures
               // (the "texture mashup"). Skip legacy parts for reskinned girls.
               if (com.goonercraft.client.reskin.ReskinManager.INSTANCE.isGirlReskinned(girl)) {
                  return;
               }
               EntityRenderDispatcher renderManager = Minecraft.getInstance().getEntityRenderDispatcher();

               for (String partCode : girl.getCustomPartsSet()) {
                  // CRASH GUARD: a legacy part whose model isn't registered in
                  // GeckoLibCache (e.g. after a resource reload wiped the cache)
                  // throws GeoModelException and kills the whole client. Skip any
                  // part whose ModelData / geo model is missing, and never let a
                  // single bad part take down the frame.
                  ServerWhitelistManager.ModelData md = ServerWhitelistManager.getModelDataForGirl(partCode);
                  if (md == null) {
                     logMissingLegacy(partCode, girl, "no ModelData");
                     clearStaleLegacy(girl, partCode);
                     continue;
                  }
                  Identifier res = md.getFallbackTexture();
                  if (res == null || !portModelExists(res)) {
                     logMissingLegacy(partCode, girl, res == null ? "null geo resource" : "geo not in cache: " + res);
                     clearStaleLegacy(girl, partCode);
                     continue;
                  }
                  try {
                     CustomModelEntity scenePart = new CustomModelEntity(girl.level(), girl.getGirlId(), partCode);
                     isCustom = true;
                     if (renderManager.getRenderer(scenePart) instanceof CustomModelRenderer renderer) {
                        renderer.portRenderFromHost(scenePart, partialTicks);
                     }
                  } catch (Throwable t) {
                     // never let a bad custom part crash rendering
                     if (!(t instanceof java.util.ConcurrentModificationException)) {
                        System.out.println("[goonercraft] skipped malformed custom part '" + partCode + "' on " + girl.getDisplayName()
                           + ": " + t.getClass().getSimpleName() + ": " + t.getMessage());
                     }
                     clearStaleLegacy(girl, partCode);
                  }
               }
            }
         }
      }
   }

   /// Old `renderManager.renderEntity(part, 0, 0, 0, 0, partialTicks, false)` from [#renderSexSceneEffects].
   void portRenderFromHost(CustomModelEntity part, float partialTicks) {
      PortPartState state = this.createRenderState(part, partialTicks);
      if (!state.portDraw) {
         return;
      }

      if (state.portWorld) {
         synchronized (PORT_WORLD_PARTS) {
            if (PORT_WORLD_PARTS.size() < 4096) {
               PORT_WORLD_PARTS.add(new SimpleEntry<>(this, state));
            }
         }
      } else {
         PortGeoBuffer host = GirlRenderer.tempBuffer;
         if (host != null) {
            this.portSubmit(state, host.poseStack(), host.collector(), Vec3.ZERO, host.packedLight());
         }
      }
   }

   /// Submits the parts of the entities rendered in the world this frame (after all entities were submitted).
   private static void portSubmitWorldParts(SubmitCustomGeometryEvent event) {
      List<Entry<CustomModelRenderer, PortPartState>> parts;
      synchronized (PORT_WORLD_PARTS) {
         parts = new ArrayList<>(PORT_WORLD_PARTS);
         PORT_WORLD_PARTS.clear();
      }

      Vec3 camera = event.getLevelRenderState().cameraRenderState.pos;
      for (Entry<CustomModelRenderer, PortPartState> part : parts) {
         PortPartState state = part.getValue();
         part.getKey().portSubmit(state, event.getPoseStack(), event.getSubmitNodeCollector(), state.portOrigin.subtract(camera), state.portLight);
      }
   }

   /** Logs a missing legacy part (one line, throttled-ish) so malformed/legacy models are auditable. */
   private static void logMissingLegacy(String partCode, BaseGirlEntity girl, String why) {
      String girlName = girl.getDisplayName() == null ? "?" : girl.getDisplayName().getString();
      System.out.println("[goonercraft] skipping missing legacy custom model '" + partCode + "' on " + girlName + " (" + why + ")");
   }

   /** Removes a stale/broken legacy part code from the girl's custom set (client-side). */
   private static void clearStaleLegacy(BaseGirlEntity girl, String partCode) {
      try {
         java.util.HashSet<String> parts = girl.getCustomPartsSet();
         if (parts == null || parts.isEmpty()) return;
         if (!parts.remove(partCode)) return;
         girl.setCustomModelCode(BaseGirlEntity.encodeCustomParts(parts));
      } catch (Throwable t) {
         // best-effort cleanup
      }
   }

   @Override
   public boolean shouldRender(CustomModelEntity entity, Frustum camera, double x, double y, double z, float partialTicks) {
      return super.shouldRender(entity, camera, x, y, z, partialTicks);
   }

   @Override
   protected AABB getBoundingBoxForCulling(CustomModelEntity entity, float partialTicks) {
      return entity.getRenderBoundingBox();
   }

   /**
    * The sentinel-angle gate: yaws 2.876945/1.876945 and the one-shot
    * {@code isCustom} flag (consumed on read) admit the render — all other
    * angles are ignored. See class javadoc for the sentinel semantics.
    */
   boolean isRenderAngle(float yaw) {
      if (yaw == 2.876945F) {
         return true;
      } else if (yaw == 1.876945F) {
         return true;
      } else if (isCustom) {
         isCustom = false;
         return true;
      } else {
         return false;
      }
   }

   /**
    * Resolves the part's lighting mode from its {@link LightingType}:
    * SEXMOD lights the part from the entity's look vector (fake shading),
    * FULLBRIGHT disables GL lighting, DEFAULT keeps world lighting.
    */
   /// The 1.12 `disableLighting()` for non-default parts is dropped (26.3 entity shading is part of the render type).
   void renderModelData(ServerWhitelistManager.ModelData modelData, CustomModelEntity sceneEntity, float partialTicks) {
      if (modelData != null && modelData.getLightingType() != LightingType.DEFAULT) {
         this.lightingPos = modelData.getLightingType() == LightingType.SEXMOD ? WorldUtils.getEntityLookVector(sceneEntity, partialTicks) : null;
      } else {
         this.lightingPos = null;
      }
   }

   @Override
   public PortPartState createRenderState() {
      return new PortPartState();
   }

   /// Old `doRender(entity, x, y, z, yaw, partialTicks)`.
   @Override
   public void extractRenderState(CustomModelEntity entity, PortPartState state, float partialTicks) {
      super.extractRenderState(entity, state, partialTicks);
      state.nameTag = null;
      state.portDraw = false;
      state.portVertexCount = 0;
      this.doRenderScene(entity, state, partialTicks);
   }

   /**
    * Main dispatch: gated by {@link #isRenderAngle} and the global rendering
    * switch. Bone-attached parts are rendered relative to the host girl (or
    * her owner player) with the anchored yaw rotation; free-standing parts
    * (sentinel angles) render at their world position. Tint = the host's
    * block light level (clamped 10..15).
    */
   public void doRenderScene(CustomModelEntity entity, PortPartState state, float partialTicks) {
      if (this.isRenderAngle(partialTicks)) {
         if (!ServerWhitelistManager.isGlobalRenderingDisabled) {
            if (!this.shouldRenderItemModel(entity)) {
               entity.matrixStack = new PortMatrixStack();
               ServerWhitelistManager.ModelData modelData = ServerWhitelistManager.getModelDataForGirl(entity.getModelCode());
               this.sceneEntity = entity;
               this.modelData = modelData;
               this.renderModelData(modelData, entity, partialTicks);
               if (partialTicks != 1.876945F && partialTicks != 2.876945F) {
                  UUID girlUuid = entity.getGirlIdFromCode();
                  if (girlUuid != null) {
                     BaseGirlEntity girl = BaseGirlEntity.getClientGirlEntity(girlUuid);
                     if (girl != null) {
                        if (modelData == null || modelData.isDisabled() || girl.getOutfitIndex() != 0) {
                           LivingEntity host = girl;
                           Vec3 transformPos = girl.renderCustomModelTransform(this.mc, entity, host, partialTicks);
                           BlockPos lightPos = BlockPos.containing(Math.floor(host.getX()), Math.floor(host.getY()), Math.floor(host.getZ()));
                           int lightLevel = host.level().getMaxLocalRawBrightness(lightPos);
                           Vec3 whiteColor = new Vec3(1.0, 1.0, 1.0);
                           float lightScale = ThreadNames.clampFloat(lightLevel, 10.0F, 15.0F) / 15.0F;
                           this.colorScale = new Vec3(whiteColor.x * lightScale, whiteColor.y * lightScale, whiteColor.z * lightScale);
                           // old GL: translate(transformPos) from the viewer (the local player), rotate(getYawRotation) when isAnchored
                           state.portWorld = true;
                           state.portOrigin = portPlayerPosition(this.mc, partialTicks).add(transformPos);
                           state.portHostYaw = girl.isAnchored() ? girl.getYawRotation() : Float.NaN;
                           state.portLight = this.entityRenderDispatcher.getRenderer(host).getPackedLightCoords(host, partialTicks);
                           this.portDoRender(entity, state, partialTicks);
                        }
                     }
                  }
               } else {
                  this.colorScale = new Vec3(1.0, 1.0, 1.0);
                  state.portWorld = false;
                  state.portOrigin = Vec3.ZERO;
                  state.portHostYaw = Float.NaN;
                  state.portLight = LightCoordsUtil.FULL_BRIGHT;
                  this.portDoRender(entity, state, partialTicks);
               }
            }
         }
      }
   }

   /// Interpolated position of the local player (the 1.12 render origin [#getSceneEntityPosition] is relative to).
   private static Vec3 portPlayerPosition(Minecraft mc, float partialTicks) {
      LocalPlayer localPlayer = mc.player;
      return localPlayer == null ? Vec3.ZERO : RotationHelper.lerpVec3dDouble(new Vec3(localPlayer.xOld, localPlayer.yOld, localPlayer.zOld), localPlayer.position(), partialTicks);
   }

   /// GeckoLib 3 `GeoEntityRenderer.doRender` part kept for the parts: body yaw of the pass, then the model.
   private void portDoRender(CustomModelEntity entity, PortPartState state, float partialTicks) {
      Identifier modelLocation = this.portModel.getModelLocation(entity);
      if (modelLocation == null) {
         return;
      }

      Identifier resolved = ServerWhitelistManager.portBakedModel(modelLocation) != null ? modelLocation : PortGeo.model(modelLocation.toString());
      BakedGeoModel baked = this.portModel.getBakedModel(resolved);
      if (baked == null || baked.isMissingno()) {
         return;
      }

      Identifier texture = this.portModel.getTextureLocation(entity);
      state.portTexture = texture != null ? texture : this.getEntityTexture(entity);
      state.portBodyYaw = Mth.rotLerp(partialTicks, entity.yBodyRotO, entity.yBodyRot);
      GirlAnimationProcessor<CustomModelEntity> model = this.portModel.portBuildProcessor(baked, null);
      this.render(model, entity, state, partialTicks, 1.0F, 1.0F, 1.0F, 1.0F);
      state.portDraw = state.portVertexCount > 0;
   }

   /**
    * Computes the part's render position relative to the local player:
    * anchored girls pin the part to their target position + yaw (all pos/yaw
    * fields of the temp entity are overwritten — the entity code tolerates
    * this); otherwise the host entity's lerped position is used.
    */
   public static Vec3 getSceneEntityPosition(Minecraft mc, CustomModelEntity sceneEntity, LivingEntity host, BaseGirlEntity girl, float partialTicks) {
      Vec3 result;
      if (girl.isAnchored()) {
         Vec3 targetPos = girl.getTargetPosition();
         float yaw = girl.getYawRotation();
         sceneEntity.xo = targetPos.x;
         sceneEntity.yo = targetPos.y;
         sceneEntity.zo = targetPos.z;
         sceneEntity.xOld = targetPos.x;
         sceneEntity.yOld = targetPos.y;
         sceneEntity.zOld = targetPos.z;
         sceneEntity.setPosRaw(targetPos.x, targetPos.y, targetPos.z);
         sceneEntity.setYRot(yaw);
         sceneEntity.yRotO = yaw;
         sceneEntity.yHeadRot = yaw;
         sceneEntity.yHeadRotO = yaw;
         sceneEntity.yBodyRot = yaw;
         sceneEntity.yBodyRotO = yaw;
         sceneEntity.setXRot(yaw);
         sceneEntity.xRotO = yaw;
         result = targetPos;
      } else {
         sceneEntity.setYRot(host.getYRot());
         sceneEntity.yRotO = host.yRotO;
         sceneEntity.yHeadRot = host.yHeadRot;
         sceneEntity.yHeadRotO = host.yHeadRotO;
         sceneEntity.yBodyRot = host.yBodyRot;
         sceneEntity.yBodyRotO = host.yBodyRotO;
         sceneEntity.setXRot(host.getXRot());
         sceneEntity.xRotO = host.xRotO;
         sceneEntity.xo = host.xo;
         sceneEntity.yo = host.yo;
         sceneEntity.zo = host.zo;
         sceneEntity.xOld = host.xOld;
         sceneEntity.yOld = host.yOld;
         sceneEntity.zOld = host.zOld;
         sceneEntity.setPosRaw(host.getX(), host.getY(), host.getZ());
         result = RotationHelper.lerpVec3dDouble(new Vec3(host.xOld, host.yOld, host.zOld), host.position(), partialTicks);
      }

      LocalPlayer localPlayer = mc.player;
      Vec3 localPlayerPos = RotationHelper.lerpVec3dDouble(new Vec3(localPlayer.xOld, localPlayer.yOld, localPlayer.zOld), localPlayer.position(), partialTicks);
      return result.subtract(localPlayerPos);
   }

   /**
    * Renders the part model: bone-attach pass (unless the yaw sentinel
    * 1.876945, which is world-space), then the normal geckolib recursion with
    * the entity's own matrix stack.
    */
   /// Old `render(GeoModel, entity, partialTicks, r, g, b, a)`: records the vertices of the part into `state`.
   public void render(GirlAnimationProcessor<CustomModelEntity> model, CustomModelEntity entity, PortPartState state, float partialTicks, float r, float g, float b, float a) {
      for (PortBone bone : model.topLevelBones()) {
         if (partialTicks != 1.876945F) {
            this.renderBone(entity, bone, partialTicks);
         }

         entity.matrixStack.translate(-bone.getPivotX() / 16.0F, -bone.getPivotY() / 16.0F, -bone.getPivotZ() / 16.0F);
         this.renderRecursively(state, bone, r, g, b, a);
      }
   }

   /// Replays the recorded vertices with the old GL transform at `poseStack` (positioned at `offset` from it).
   void portSubmit(PortPartState state, PoseStack poseStack, OrderedSubmitNodeCollector collector, Vec3 offset, int light) {
      poseStack.pushPose();
      poseStack.translate(offset.x, offset.y, offset.z);
      if (!Float.isNaN(state.portHostYaw)) {
         poseStack.rotateDegrees(Axis.YP, state.portHostYaw);
      }

      // GeckoLib 3 doRender: rotate(180 - body yaw), lift by 0.01
      poseStack.rotateDegrees(Axis.YP, 180.0F - state.portBodyYaw);
      poseStack.translate(0.0F, 0.01F, 0.0F);
      PortGeoBuffer buffer = new PortGeoBuffer(poseStack, collector, light, OverlayTexture.NO_OVERLAY, RenderTypes::entityTranslucent);
      buffer.bindTexture(state.portTexture);
      buffer.begin(PortGeoBuffer.QUADS);
      float[] v = state.portVertices;
      for (int i = 0; i < state.portVertexCount; i++) {
         int o = i * 12;
         buffer.pos(v[o], v[o + 1], v[o + 2]).tex(v[o + 3], v[o + 4]).color(v[o + 5], v[o + 6], v[o + 7], v[o + 8]).normal(v[o + 9], v[o + 10], v[o + 11]).endVertex();
      }

      buffer.draw();
      poseStack.popPose();
   }

   @Override
   public void submit(PortPartState state, PoseStack poseStack, SubmitNodeCollector submitNodeCollector, CameraRenderState camera) {
      if (state.portDraw && !state.portWorld) {
         this.portSubmit(state, poseStack, submitNodeCollector, Vec3.ZERO, state.portLight);
      }

      super.submit(state, poseStack, submitNodeCollector, camera);
   }

   /**
    * The host entity whose pose the part follows: the girl itself.
    */
   LivingEntity getRenderEntityLiving(CustomModelEntity sceneEntity) {
      BaseGirlEntity girl = this.getRenderGirl(sceneEntity);
      if (girl == null) {
         return null;
      }

      return girl;
   }

   /**
    * The host girl for the part (registry lookup, fallback to the client girl
    * list).
    */
   BaseGirlEntity getRenderGirl(CustomModelEntity sceneEntity) {
      UUID girlUuid = sceneEntity.getGirlIdFromCode();
      BaseGirlEntity girl = GirlRegistry.getGirl(girlUuid);
      return girl != null ? girl : BaseGirlEntity.getClientGirlEntity(girlUuid);
   }

   void renderBone(CustomModelEntity sceneEntity, PortBone bone, float partialTicks) {
      String boneName = this.getBoneName(sceneEntity);
      if (boneName != null) {
         this.renderBoneEffect(sceneEntity, bone, partialTicks, boneName);
      }
   }

   /**
    * Attaches the part to the girl's bone: the part's root matrix is replaced
    * by the girl's bone matrix stack for the mapped bone name; item models
    * are scaled 0.5 and rotated by {@code ClothingScreen.currentModelYaw}.
    */
   void renderBoneEffect(CustomModelEntity sceneEntity, PortBone bone, float partialTicks, String boneName) {
      BaseGirlEntity girl = this.getRenderGirl(sceneEntity);
      if (girl == null) {
         return;
      }

      this.getRenderEntityLiving(sceneEntity);
      sceneEntity.matrixStack = com.goonercraft.client.entity.PortEntityClient.boneMatrix(girl, boneName, false);
      if (sceneEntity.isItemModel && partialTicks == 2.876945F) {
         sceneEntity.matrixStack.scale(0.5F, 0.5F, 0.5F);
         sceneEntity.matrixStack.rotateY((float)Math.toRadians(-ClothingScreen.currentModelYaw));
      }
   }

   String getBoneName(CustomModelEntity sceneEntity) {
      if (sceneEntity.isItemModel) {
         return sceneEntity.boneType.boneName;
      } else {
         ServerWhitelistManager.ModelData modelData = ServerWhitelistManager.getModelDataForGirl(sceneEntity.getModelCode());
         if (modelData == null) {
            return null;
         } else {
            return BoneType.CUSTOM_BONE.equals(modelData.getBoneType()) ? modelData.getModelName() : modelData.getBoneType().boneName;
         }
      }
   }

   /**
    * Bone recursion with the entity's matrix stack: transform push, cube
    * render, children (unless hidden), pop (with IllegalStateException guard).
    */
   public void renderRecursively(PortPartState state, PortBone bone, float r, float g, float b, float a) {
      this.sceneEntity.matrixStack.push();
      this.sceneEntity.matrixStack.translate(bone);
      this.sceneEntity.matrixStack.moveToPivot(bone);
      this.sceneEntity.matrixStack.rotate(bone);
      this.sceneEntity.matrixStack.scale(bone);
      this.sceneEntity.matrixStack.moveBackFromPivot(bone);
      if (!bone.isHidden()) {
         for (GeoCube cube : bone.childCubes) {
            this.sceneEntity.matrixStack.push();
            this.renderCube(state, cube, r, g, b, a);
            this.sceneEntity.matrixStack.pop();
         }
      }

      for (PortBone childBone : bone.childBones) {
         this.renderRecursively(state, childBone, r, g, b, a);
      }

      try {
         this.sceneEntity.matrixStack.pop();
      } catch (IllegalStateException e) {
      }
   }

   /**
    * Cube pass for the part: transformed normals (mirrored on zero-size
    * faces), optional SEXMOD fake lighting applied to the tint, and vertices
    * emitted through the entity matrix stack.
    */
   public void renderCube(PortPartState state, GeoCube cube, float r, float g, float b, float a) {
      this.sceneEntity.matrixStack.moveToPivot(cube);
      this.sceneEntity.matrixStack.rotate(cube);
      this.sceneEntity.matrixStack.moveBackFromPivot(cube);
      if (cube.quads() == null) {
         return;
      }

      for (GeoQuad quad : cube.quads()) {
         if (quad != null) {
            Vector3f normal = new Vector3f(quad.normalX(), quad.normalY(), quad.normalZ());
            this.sceneEntity.matrixStack.getNormalMatrix().transform(normal);
            if ((cube.size().y == 0.0 || cube.size().z == 0.0) && normal.x() < 0.0F) {
               normal.x *= -1.0F;
            }

            if ((cube.size().x == 0.0 || cube.size().z == 0.0) && normal.y() < 0.0F) {
               normal.y *= -1.0F;
            }

            if ((cube.size().x == 0.0 || cube.size().y == 0.0) && normal.z() < 0.0F) {
               normal.z *= -1.0F;
            }

            if (this.lightingPos != null) {
               this.colorScale = BodyParts.offsetBonePosition(this.colorScale, normal, this.lightingPos);
            }

            for (GeoVertex vertex : quad.vertices()) {
               Vector4f matrixPos = new Vector4f(vertex.posX(), vertex.posY(), vertex.posZ(), 1.0F);
               this.sceneEntity.matrixStack.getModelMatrix().transform(matrixPos);
               state.portAddVertex(
                  matrixPos.x(), matrixPos.y(), matrixPos.z(), vertex.texU(), vertex.texV(),
                  (float)this.colorScale.x, (float)this.colorScale.y, (float)this.colorScale.z, a,
                  normal.x(), normal.y(), normal.z()
               );
            }
         }
      }
   }

   /// Render state of a part: the recorded model vertices plus the old GL transform values.
   public static class PortPartState extends EntityRenderState {
      boolean portDraw;
      /// Parts of world-rendered entities are submitted with the level geometry at [#portOrigin] (world position).
      boolean portWorld;
      Vec3 portOrigin = Vec3.ZERO;
      float portHostYaw = Float.NaN;
      float portBodyYaw;
      int portLight = LightCoordsUtil.FULL_BRIGHT;
      Identifier portTexture;
      float[] portVertices = new float[12 * 64];
      int portVertexCount;

      void portAddVertex(float x, float y, float z, float u, float v, float r, float g, float b, float a, float nx, float ny, float nz) {
         if (this.portVertexCount * 12 + 12 > this.portVertices.length) {
            float[] grown = new float[this.portVertices.length * 2];
            System.arraycopy(this.portVertices, 0, grown, 0, this.portVertices.length);
            this.portVertices = grown;
         }

         int o = this.portVertexCount * 12;
         float[] d = this.portVertices;
         d[o] = x;
         d[o + 1] = y;
         d[o + 2] = z;
         d[o + 3] = u;
         d[o + 4] = v;
         d[o + 5] = r;
         d[o + 6] = g;
         d[o + 7] = b;
         d[o + 8] = a;
         d[o + 9] = nx;
         d[o + 10] = ny;
         d[o + 11] = nz;
         this.portVertexCount++;
      }
   }

}
