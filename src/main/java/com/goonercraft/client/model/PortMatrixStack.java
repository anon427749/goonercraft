package com.goonercraft.client.model;

import com.geckolib.cache.model.cuboid.GeoCube;
import com.mojang.blaze3d.vertex.PoseStack;
import java.util.ArrayDeque;
import java.util.Deque;
import org.joml.Matrix3f;
import org.joml.Matrix4f;

/// GeckoLib 3 `software.bernie.geckolib3.util.MatrixStack` (CPU-side model/normal matrix stack used by the old
/// renderers), on JOML. Units and order are GeckoLib 3's: `translate(bone)` = -posX/16, posY/16, posZ/16;
/// `rotate(bone)` = Z, then Y, then X (radians); pivots in pixels (/16).
///
/// Old `javax.vecmath.Matrix4f` element `mRC` (row R, column C) is JOML `mCR()`: translation `m03/m13/m23` →
/// `getModelMatrix().m30()/m31()/m32()`.
public class PortMatrixStack {
   private final Deque<Matrix4f> model = new ArrayDeque<>();
   private final Deque<Matrix3f> normal = new ArrayDeque<>();

   public PortMatrixStack() {
      this.model.push(new Matrix4f());
      this.normal.push(new Matrix3f());
   }

   public void push() {
      this.model.push(new Matrix4f(this.model.peek()));
      this.normal.push(new Matrix3f(this.normal.peek()));
   }

   /// Throws `IllegalStateException` when popping the last entry (like GeckoLib 3).
   public void pop() {
      if (this.model.size() <= 1) {
         throw new IllegalStateException("Matrix stack underflow");
      }

      this.model.pop();
      this.normal.pop();
   }

   public Matrix4f getModelMatrix() {
      return this.model.peek();
   }

   public Matrix3f getNormalMatrix() {
      return this.normal.peek();
   }

   public void translate(float x, float y, float z) {
      this.model.peek().translate(x, y, z);
   }

   public void rotateX(float radians) {
      this.model.peek().rotateX(radians);
      this.normal.peek().rotateX(radians);
   }

   public void rotateY(float radians) {
      this.model.peek().rotateY(radians);
      this.normal.peek().rotateY(radians);
   }

   public void rotateZ(float radians) {
      this.model.peek().rotateZ(radians);
      this.normal.peek().rotateZ(radians);
   }

   public void scale(float x, float y, float z) {
      this.model.peek().scale(x, y, z);
      if (x != 0.0F && y != 0.0F && z != 0.0F) {
         this.normal.peek().scale(1.0F / x, 1.0F / y, 1.0F / z);
      }
   }

   public void translate(PortBone bone) {
      this.translate(-bone.getPositionX() / 16.0F, bone.getPositionY() / 16.0F, bone.getPositionZ() / 16.0F);
   }

   public void moveToPivot(PortBone bone) {
      this.translate(bone.rotationPointX / 16.0F, bone.rotationPointY / 16.0F, bone.rotationPointZ / 16.0F);
   }

   public void moveBackFromPivot(PortBone bone) {
      this.translate(-bone.rotationPointX / 16.0F, -bone.rotationPointY / 16.0F, -bone.rotationPointZ / 16.0F);
   }

   public void rotate(PortBone bone) {
      if (bone.getRotationZ() != 0.0F) {
         this.rotateZ(bone.getRotationZ());
      }

      if (bone.getRotationY() != 0.0F) {
         this.rotateY(bone.getRotationY());
      }

      if (bone.getRotationX() != 0.0F) {
         this.rotateX(bone.getRotationX());
      }
   }

   public void scale(PortBone bone) {
      this.scale(bone.getScaleX(), bone.getScaleY(), bone.getScaleZ());
   }

   public void moveToPivot(GeoCube cube) {
      this.translate((float)cube.pivot().x / 16.0F, (float)cube.pivot().y / 16.0F, (float)cube.pivot().z / 16.0F);
   }

   public void moveBackFromPivot(GeoCube cube) {
      this.translate((float)-cube.pivot().x / 16.0F, (float)-cube.pivot().y / 16.0F, (float)-cube.pivot().z / 16.0F);
   }

   public void rotate(GeoCube cube) {
      if (cube.rotation().z != 0.0) {
         this.rotateZ((float)cube.rotation().z);
      }

      if (cube.rotation().y != 0.0) {
         this.rotateY((float)cube.rotation().y);
      }

      if (cube.rotation().x != 0.0) {
         this.rotateX((float)cube.rotation().x);
      }
   }

   /// Full GeckoLib 3 bone step: translate, pivot, rotate, scale, back from pivot.
   public void portApplyBone(PortBone bone) {
      this.translate(bone);
      this.moveToPivot(bone);
      this.rotate(bone);
      this.scale(bone);
      this.moveBackFromPivot(bone);
   }

   /// Old `MatrixHelper.applyBoneTransform(MATRIX_STACK, bone)` (multiply the current GL matrix by this stack, then move to the bone
   /// pivot): applies the current model matrix to `poseStack`, then translates to `bone`'s pivot.
   public void applyTo(PoseStack poseStack, PortBone bone) {
      poseStack.mulPose(this.getModelMatrix());
      poseStack.translate(bone.rotationPointX / 16.0F, bone.rotationPointY / 16.0F, bone.rotationPointZ / 16.0F);
   }

   /// Applies the current model matrix to `poseStack`.
   public void applyTo(PoseStack poseStack) {
      poseStack.mulPose(this.getModelMatrix());
   }

   /// Resets to a single identity entry.
   public void portReset() {
      this.model.clear();
      this.normal.clear();
      this.model.push(new Matrix4f());
      this.normal.push(new Matrix3f());
   }
}
