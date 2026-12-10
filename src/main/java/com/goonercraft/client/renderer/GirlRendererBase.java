package com.goonercraft.client.renderer;

import com.geckolib.cache.model.GeoQuad;
import com.geckolib.cache.model.GeoVertex;
import com.geckolib.cache.model.cuboid.GeoCube;
import com.geckolib.model.GeoModel;
import com.goonercraft.client.model.PortBone;
import com.goonercraft.entity.Action;
import com.goonercraft.entity.BodyParts;
import com.goonercraft.entity.AbstractNpcOnlyEntity;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.core.Vec3i;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;
import org.joml.Vector4f;

/**
 * Base class for NPC-only girl renderers (goblins etc.): extends
 * {@link GirlRenderer} with per-bone coloring from the girl's model code and
 * the custom-bone render pipeline (held items, trade overlay, model-code bone
 * processing).
 * <p>
 * <b>Coloring.</b> {@link #getCachedBoneColor} resolves each bone's tint via
 * {@link #getBoneColor} and caches it keyed by (bone name hash + entity
 * UUID); {@link #clearBoneColors()} resets the cache (e.g. after a model-code
 * change). {@link #tintBoneColor} is the per-frame hook for lighting.
 * <p>
 * <b>Custom-bone pass.</b> {@link #renderCustomBones} recurses the whole
 * skeleton and, per bone: renders the held item on {@code weapon}, the trade
 * overlay on {@code itemRenderer} while the action is {@code PAYMENT}, applies
 * {@link #onBoneProcessing} hooks, then pushes the bone transform and renders
 * cubes (tinted) and children. Skipped entirely in the {@link SexWorldClient}
 * preload world.
 * <p>
 * CLIENT-side render thread only.
 */
public abstract class GirlRendererBase<G extends AbstractNpcOnlyEntity> extends GirlRenderer<G> {
   protected static final Vec3i defaultColor = new Vec3i(255, 255, 255);
   static HashMap<Integer, Vec3i> boneColorCache = new HashMap<>();

   public GirlRendererBase(EntityRendererProvider.Context ctx, GeoModel<?> model, double shadowSize) {
      super(ctx, model, shadowSize);
   }

   public static void clearBoneColors() {
      boneColorCache.clear();
   }

   /**
    * Bone tint lookup with per-entity caching (bone name hash + entity UUID);
    * recomputed only when absent. Call after any model-code change must go
    * through {@link #clearBoneColors()}.
    */
   protected Vec3i getCachedBoneColor(PortBone bone) {
      String boneName = bone.getName();
      int cacheKey = boneName.hashCode() + this.renderEntity.getUUID().hashCode();
      Vec3i color = boneColorCache.get(cacheKey);
      if (color != null) {
         return color;
      }

      color = this.getBoneColor(boneName);
      boneColorCache.put(cacheKey, color);
      return color;
   }

   protected abstract Vec3i getBoneColor(String boneName);

   /**
    * Renders the girl's held item on the {@code weapon} bone: flushes pending
    * vertices, applies the bone transform, scales by
    * {@link #getDefaultScale()}, rotates by {@link #getItemRenderOffset()},
    * then renders the third-person item and re-binds the entity texture.
    */
   @Override
   protected void renderHeldItem(PortGeoBuffer buffer, PortBone bone) {
      ItemStack heldStack = this.resolveHeldItemStack(null);
      float scale = this.getDefaultScale();
      Vec3 rotation = this.getItemRenderOffset(heldStack);
      if (heldStack != null) {
         PoseStack poseStack = buffer.poseStack();
         poseStack.pushPose();
         buffer.draw();
         MATRIX_STACK.applyTo(poseStack, bone);
         poseStack.scale(scale, scale, scale);
         poseStack.rotateDegrees(Axis.XP, (float)rotation.x);
         poseStack.rotateDegrees(Axis.YP, (float)rotation.y);
         poseStack.rotateDegrees(Axis.ZP, (float)rotation.z);
         buffer.renderItem(this.renderEntity, heldStack, ItemDisplayContext.THIRD_PERSON_RIGHT_HAND);
         buffer.bindTexture(this.getEntityTexture(this.renderEntity));
         buffer.begin(PortGeoBuffer.QUADS);
         poseStack.popPose();
      }
   }

   protected float getDefaultScale() {
      return 1.0F;
   }

   protected Vec3 getItemRenderOffset(ItemStack stack) {
      return new Vec3(-90.0, 0.0, 0.0);
   }

   /**
    * Selects one child of a bone by index: sorts children by pivot Y (stable
    * part order), un-hides the chosen one and hides the rest.
    *
    * @return the chosen child bone
    */
   protected static PortBone getChildBone(PortBone bone, int index) {
      List<PortBone> children = bone.childBones;
      PortBone chosen = null;
      children.sort(Comparator.comparingDouble(PortBone::getPivotY));

      for (int i = 0; i < children.size(); i++) {
         PortBone child = children.get(i);
         if (index == i) {
            chosen = child;
            chosen.setHidden(false);
         } else {
            child.setHidden(true);
         }
      }

      return chosen;
   }

   protected Vec3i tintBoneColor(Vec3i color) {
      return color;
   }

   /**
    * Full custom-bone render pass (see class javadoc). Recurses the skeleton,
    * per bone: held item / trade overlay hooks, {@link #onBoneProcessing},
    * bone transform push, cube + child rendering. Skipped for entities living
    * in the {@link SexWorldClient} preload world.
    */
   @Override
   public void renderCustomBones(PortGeoBuffer buffer, PortBone bone, float r, float g, float b, float a, double overlayAlpha) {
      String boneName = bone.getName();
      if (boneName.equals("weapon")) {
         this.renderHeldItem(buffer, bone);
      }

      if (boneName.equals("itemRenderer") && this.renderEntity.getCurrentAction() == Action.PAYMENT) {
         this.renderTradeOverlay(buffer, bone);
      }

      final float ar = r, ag = g, ab = b, aa = a;
      final double alpha = overlayAlpha;
      this.portRound(buffer, bone, boneName, () -> this.renderCustomBonesInner(buffer, bone, ar, ag, ab, aa, alpha));
   }

   private void renderCustomBonesInner(PortGeoBuffer buffer, PortBone bone, float r, float g, float b, float a, double overlayAlpha) {
      this.onBoneProcessing(buffer, bone.getName(), bone);
      MATRIX_STACK.push();
      MATRIX_STACK.translate(bone);
      MATRIX_STACK.moveToPivot(bone);
      MATRIX_STACK.rotate(bone);
      MATRIX_STACK.scale(bone);
      MATRIX_STACK.moveBackFromPivot(bone);
      if (!bone.isHidden) {
         for (GeoCube cube : bone.childCubes) {
            MATRIX_STACK.push();
            this.currentRenderingBone = bone;
            this.renderCubeGeometry(buffer, cube, bone, r, g, b, a, overlayAlpha);
            MATRIX_STACK.pop();
         }

         this.portOwnCubesDone(buffer, bone);

         for (PortBone childBone : bone.childBones) {
            this.renderCustomBones(buffer, childBone, r, g, b, a, overlayAlpha);
         }
      }

      MATRIX_STACK.pop();
   }

   @Override
   public void renderRecursively(PortGeoBuffer buffer, PortBone bone, float r, float g, float b, float a) {
      this.renderCustomBones(buffer, bone, r, g, b, a, 0.0);
   }

   /**
    * Emits a cube's quads with per-vertex tint from the bone color (cached,
    * then light-tinted) and transformed normals (mirrored on zero-size faces).
    * {@code textureVOffset} shifts the texture V coordinate (used by custom-part texture
    * variants).
    */
   public void renderCubeGeometry(PortGeoBuffer buffer, GeoCube cube, PortBone bone, float r, float g, float b, float a, double textureVOffset) {
      MATRIX_STACK.moveToPivot(cube);
      MATRIX_STACK.rotate(cube);
      MATRIX_STACK.moveBackFromPivot(cube);
      com.goonercraft.client.fluid.BodyFluid.cube(bone.getName(), cube, MATRIX_STACK.getModelMatrix());
      // where each vertex is in her rest pose: the wet pass reads the cum on her there (one stain for her whole body)
      org.joml.Matrix4f rest = this.renderEntity == null ? null : com.goonercraft.client.fluid.Wetness.restMatrix(this.renderEntity, cube);
      org.joml.Vector3f restAt = rest == null ? null : new org.joml.Vector3f();

      for (GeoQuad quad : cube.quads()) {
         if (quad != null) {
            float[] paintUv = this.renderEntity != null
               ? com.goonercraft.client.paint.PaintClient.quad(this.renderEntity, buffer, cube, quad, MATRIX_STACK.getModelMatrix(), textureVOffset) : null;
            int corner = 0;

            Vector3f normal = portQuadNormal(cube, quad);
            Vec3i boneColor = this.getCachedBoneColor(bone);
            boneColor = this.tintBoneColor(boneColor);
            Vec3 worldColor = this.roundInside   // tinted per vertex once rounded (GirlRenderer#portRound)
               ? new Vec3(boneColor.getX() / 255.0F, boneColor.getY() / 255.0F, boneColor.getZ() / 255.0F)
               : BodyParts.getBoneWorldPosition(
               this, bone, new Vec3(boneColor.getX() / 255.0F, boneColor.getY() / 255.0F, boneColor.getZ() / 255.0F), normal
            );

            for (GeoVertex vertex : quad.vertices()) {
               Vector4f matrixPos = new Vector4f(vertex.posX(), vertex.posY(), vertex.posZ(), 1.0F);
               MATRIX_STACK.getModelMatrix().transform(matrixPos);
               if (restAt != null) {
                  com.goonercraft.client.fluid.Wetness.restCoords(rest, vertex.posX(), vertex.posY(), vertex.posZ(), restAt);
                  buffer.rest(restAt.x, restAt.y, restAt.z);
               }

               if (paintUv != null && corner < 4) {
                  buffer.paintUv(paintUv[corner * 2], paintUv[corner * 2 + 1]);
               }

               corner++;

               buffer.pos(matrixPos.x(), matrixPos.y(), matrixPos.z())
                  .tex(vertex.texU() + textureVOffset, vertex.texV())
                  .color((float)worldColor.x, (float)worldColor.y, (float)worldColor.z, a)
                  .normal(normal.x(), normal.y(), normal.z())
                  .endVertex();
            }
         }
      }
   }

}
