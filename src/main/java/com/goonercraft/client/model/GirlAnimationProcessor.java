package com.goonercraft.client.model;

import com.geckolib.animatable.GeoAnimatable;
import com.geckolib.animation.state.BoneSnapshot;
import com.geckolib.cache.model.BakedGeoModel;
import com.geckolib.cache.model.GeoBone;
import com.geckolib.renderer.base.BoneSnapshots;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import javax.annotation.Nullable;

/**
 * Geckolib {@link AnimationProcessor} that caches registered bones in a map
 * for O(1) lookup by name. The girl renderers/pose code access bones by name
 * every frame (e.g. hair-follow and skirt-follow logic), so this cache is
 * what makes that cheap.
 * <p>
 * CLIENT-side only. The cache must be cleared together with the renderer list
 * (done in {@link #clearModelRendererList}) or stale bone references survive
 * model reloads.
 */
/// GeckoLib 3 `AnimationProcessor` view of one render pass: `getBone(name)` returns the [PortBone] of that pass
/// (animated values already applied), `getModelRendererList()` all bones. Built by [GirlModelBase] for every render pass.
public class GirlAnimationProcessor<T extends GeoAnimatable> {
   HashMap<String, PortBone> boneCache = new HashMap<>();
   private final List<PortBone> portAllBones = new ArrayList<>();
   private final List<PortBone> portTopBones = new ArrayList<>();
   private final Map<String, Boolean> portHidden;
   private final Map<String, float[]> portPivots;
   @Nullable
   private final BakedGeoModel portModel;

   /// An empty processor (nothing rendered yet).
   public GirlAnimationProcessor() {
      this(null, null, new HashMap<>(), new HashMap<>());
   }

   GirlAnimationProcessor(@Nullable BakedGeoModel model, @Nullable BoneSnapshots snapshots, Map<String, Boolean> hidden, Map<String, float[]> pivots) {
      this.portModel = model;
      this.portHidden = hidden;
      this.portPivots = pivots;
      if (model != null) {
         for (GeoBone bone : model.topLevelBones()) {
            this.portTopBones.add(this.portAdd(bone, null, snapshots));
         }
      }
   }

   private PortBone portAdd(GeoBone bone, @Nullable PortBone parent, @Nullable BoneSnapshots snapshots) {
      BoneSnapshot snapshot = snapshots == null ? null : snapshots.get(bone);
      PortBone portBone = new PortBone(this, bone, parent, snapshot);
      this.registerModelRenderer(portBone);

      for (GeoBone child : bone.children()) {
         portBone.childBones.add(this.portAdd(child, portBone, snapshots));
      }

      return portBone;
   }

   @Nullable
   public PortBone getBone(String boneName) {
      return this.boneCache.get(boneName);
   }

   public void registerModelRenderer(PortBone bone) {
      this.portAllBones.add(bone);
      this.boneCache.put(bone.getName(), bone);
   }

   public void clearModelRendererList() {
      this.portAllBones.clear();
      this.boneCache.clear();
   }

   /// Every bone of the model (old `getModelRendererList()`).
   public List<PortBone> getModelRendererList() {
      return this.portAllBones;
   }

   /// The root bones (old `GeoModel.topLevelBones`).
   public List<PortBone> topLevelBones() {
      return this.portTopBones;
   }

   @Nullable
   public BakedGeoModel portBakedModel() {
      return this.portModel;
   }

   /// Copies the (possibly changed) bone values back into the GeckoLib 5 snapshots of the pass.
   void portWriteBack(BoneSnapshots snapshots) {
      for (PortBone bone : this.portAllBones) {
         bone.portWriteTo(snapshots.get(bone.geoBone));
      }
   }

   @Nullable
   Boolean portHiddenOverride(String name) {
      return this.portHidden.get(name);
   }

   @Nullable
   float[] portPivotOverride(String name) {
      return this.portPivots.get(name);
   }

   void portRememberHidden(String name, boolean hidden) {
      this.portHidden.put(name, hidden);
   }

   void portRememberPivot(PortBone bone) {
      this.portPivots.put(bone.getName(), new float[]{bone.rotationPointX, bone.rotationPointY, bone.rotationPointZ});
   }
}
