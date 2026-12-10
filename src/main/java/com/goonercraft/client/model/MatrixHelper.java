package com.goonercraft.client.model;

import com.geckolib.cache.model.GeoBone;
import com.geckolib.util.RenderUtil;
import com.mojang.blaze3d.vertex.PoseStack;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import org.joml.Matrix4f;

/**
 * Matrix utilities for geckolib bone rendering. Provides the bridge between
 * geckolib's {@link MatrixStack}/{@link GeoBone} transforms and vanilla OpenGL
 * state, used by renderers that must place vanilla-rendered parts (or custom
 * geometry) at a bone's exact pose.
 * <p>
 * <b>CLIENT-side only.</b> The shared static buffer {@code floatBuffer}
 * is overwritten on every call; callers must consume the GL state immediately and
 * must not hold references across renders.
 */
public class MatrixHelper {
   public static final FloatBuffer floatBuffer = ByteBuffer.allocateDirect(16 * Float.BYTES).order(ByteOrder.nativeOrder()).asFloatBuffer();

   /**
    * Applies a bone's model-space transform onto the current OpenGL matrix:
    * the {@link MatrixStack}'s model matrix is transposed, uploaded via
    * {@link GlStateManager#multMatrix}, then translated to the bone's rotation
    * point (pixels converted to blocks, /16).
    * <p>
    * Must be called on the render thread between matrix pushes; the caller is
    * responsible for {@code glPushMatrix}/{@code glPopMatrix} around it. Side
    * effect: clobbers the shared static {@code floatBuffer}.
    */
   public static void applyBoneTransform(PoseStack stack, GeoBone bone) {
      // 1.12 multiplied the GL matrix by the bone's model matrix taken from GeckoLib's own matrix stack and then moved
      // to the bone's rotation point; GeckoLib 5 does both on the PoseStack (bone hierarchy + pivot translation).
      RenderUtil.transformToBone(stack, bone);
   }

   /**
    * Flattens a {@link Matrix4f} into a 16-element column-major float array.
    * {@code target} must have length >= 16.
    */
   public static void toFloatArray(float[] target, Matrix4f matrix) {
      // same row-major order as javax.vecmath's m<row><col>; JOML's mXY() is column X, row Y
      target[0] = matrix.m00();
      target[1] = matrix.m10();
      target[2] = matrix.m20();
      target[3] = matrix.m30();
      target[4] = matrix.m01();
      target[5] = matrix.m11();
      target[6] = matrix.m21();
      target[7] = matrix.m31();
      target[8] = matrix.m02();
      target[9] = matrix.m12();
      target[10] = matrix.m22();
      target[11] = matrix.m32();
      target[12] = matrix.m03();
      target[13] = matrix.m13();
      target[14] = matrix.m23();
      target[15] = matrix.m33();
   }

   public static Matrix4f multiply(Matrix4f left, Matrix4f right) {
      Matrix4f copy = new Matrix4f(right);
      copy.mul(left);
      return copy;
   }
}
