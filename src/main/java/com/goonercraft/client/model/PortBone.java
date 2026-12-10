package com.goonercraft.client.model;

import com.geckolib.animation.state.BoneSnapshot;
import com.geckolib.cache.model.GeoBone;
import com.geckolib.cache.model.cuboid.CuboidGeoBone;
import com.geckolib.cache.model.cuboid.GeoCube;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import javax.annotation.Nullable;

/// Mutable per-render-pass bone with the GeckoLib 3 `GeoBone` / `IBone` API (`getRotationX()`, `setHidden(..)`,
/// `childBones`, `childCubes`, `parent`, `isHidden`, pivots `rotationPointX/Y/Z`...).
///
/// A [GirlAnimationProcessor] builds one tree of these per render pass from the GeckoLib 5 baked model plus the animation result
/// of that pass, so the values mean exactly what they meant in GeckoLib 3:
///   - rotation = model base rotation + animation (radians), position = animation offset (pixels), scale = animation scale;
///   - hidden flags and pivot changes persist on the model (shared by every entity using it), like GeckoLib 3's bones.
public class PortBone {
   /// The GeckoLib 5 bone this one mirrors.
   public final GeoBone geoBone;
   public final String name;
   @Nullable
   public PortBone parent;
   public final List<PortBone> childBones = new ArrayList<>();
   /// GeckoLib 5 cubes (`cube.quads()`, `quad.normalX()`, `vertex.posX()`, `vertex.texU()`, `cube.size().x` ...).
   public final List<GeoCube> childCubes;
   public float rotationPointX;
   public float rotationPointY;
   public float rotationPointZ;
   public float rotationX;
   public float rotationY;
   public float rotationZ;
   public float positionX;
   public float positionY;
   public float positionZ;
   public float scaleX = 1.0F;
   public float scaleY = 1.0F;
   public float scaleZ = 1.0F;
   public boolean isHidden;
   private final GirlAnimationProcessor<?> processor;

   PortBone(GirlAnimationProcessor<?> processor, GeoBone bone, @Nullable PortBone parent, @Nullable BoneSnapshot snapshot) {
      this.processor = processor;
      this.geoBone = bone;
      this.name = bone.name();
      this.parent = parent;
      this.childCubes = bone instanceof CuboidGeoBone cuboid ? new ArrayList<>(Arrays.asList(cuboid.cubes)) : new ArrayList<>();
      float[] pivot = processor.portPivotOverride(this.name);
      this.rotationPointX = pivot != null ? pivot[0] : bone.pivotX();
      this.rotationPointY = pivot != null ? pivot[1] : bone.pivotY();
      this.rotationPointZ = pivot != null ? pivot[2] : bone.pivotZ();
      this.rotationX = bone.baseRotX();
      this.rotationY = bone.baseRotY();
      this.rotationZ = bone.baseRotZ();
      Boolean hidden = processor.portHiddenOverride(this.name);
      if (snapshot != null) {
         this.rotationX += snapshot.getRotX();
         this.rotationY += snapshot.getRotY();
         this.rotationZ += snapshot.getRotZ();
         this.positionX = snapshot.getTranslateX();
         this.positionY = snapshot.getTranslateY();
         this.positionZ = snapshot.getTranslateZ();
         this.scaleX = snapshot.getScaleX();
         this.scaleY = snapshot.getScaleY();
         this.scaleZ = snapshot.getScaleZ();
         this.isHidden = snapshot.isHidden();
      }

      if (hidden != null) {
         this.isHidden = hidden;
      }
   }

   /// Writes the current values back into the GeckoLib 5 snapshot (so GeckoLib layers see the same pose).
   void portWriteTo(BoneSnapshot snapshot) {
      snapshot.setRotation(this.rotationX - this.geoBone.baseRotX(), this.rotationY - this.geoBone.baseRotY(), this.rotationZ - this.geoBone.baseRotZ());
      snapshot.setTranslation(this.positionX, this.positionY, this.positionZ);
      snapshot.setScale(this.scaleX, this.scaleY, this.scaleZ);
      snapshot.skipRender(this.isHidden);
      snapshot.skipChildrenRender(this.isHidden);
   }

   public String getName() {
      return this.name;
   }

   public void setHidden(boolean hidden) {
      this.isHidden = hidden;
      this.processor.portRememberHidden(this.name, hidden);
   }

   public boolean isHidden() {
      return this.isHidden;
   }

   public float getRotationX() {
      return this.rotationX;
   }

   public float getRotationY() {
      return this.rotationY;
   }

   public float getRotationZ() {
      return this.rotationZ;
   }

   public void setRotationX(float value) {
      this.rotationX = value;
   }

   public void setRotationY(float value) {
      this.rotationY = value;
   }

   public void setRotationZ(float value) {
      this.rotationZ = value;
   }

   public float getPositionX() {
      return this.positionX;
   }

   public float getPositionY() {
      return this.positionY;
   }

   public float getPositionZ() {
      return this.positionZ;
   }

   public void setPositionX(float value) {
      this.positionX = value;
   }

   public void setPositionY(float value) {
      this.positionY = value;
   }

   public void setPositionZ(float value) {
      this.positionZ = value;
   }

   public float getScaleX() {
      return this.scaleX;
   }

   public float getScaleY() {
      return this.scaleY;
   }

   public float getScaleZ() {
      return this.scaleZ;
   }

   public void setScaleX(float value) {
      this.scaleX = value;
   }

   public void setScaleY(float value) {
      this.scaleY = value;
   }

   public void setScaleZ(float value) {
      this.scaleZ = value;
   }

   public float getPivotX() {
      return this.rotationPointX;
   }

   public float getPivotY() {
      return this.rotationPointY;
   }

   public float getPivotZ() {
      return this.rotationPointZ;
   }

   public void setPivotX(float value) {
      this.rotationPointX = value;
      this.processor.portRememberPivot(this);
   }

   public void setPivotY(float value) {
      this.rotationPointY = value;
      this.processor.portRememberPivot(this);
   }

   public void setPivotZ(float value) {
      this.rotationPointZ = value;
      this.processor.portRememberPivot(this);
   }

   /// GeckoLib 3 `GeoBone.childBones` order matters for some renderers; sorting it is allowed (per pass).
   public List<PortBone> getChildBones() {
      return this.childBones;
   }

   @Override
   public String toString() {
      return "PortBone{" + this.name + "}";
   }
}
