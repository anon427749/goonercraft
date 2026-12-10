package com.goonercraft.client.renderer;

import com.geckolib.GeckoLibConstants;
import com.geckolib.animation.AnimationProcessor;
import com.geckolib.animation.state.AnimationPoint;
import com.geckolib.animation.state.BoneSnapshot;
import com.geckolib.animation.state.ControllerState;
import com.geckolib.cache.animation.BoneAnimation;
import com.geckolib.cache.animation.Keyframe;
import com.geckolib.cache.animation.KeyframeStack;
import com.geckolib.renderer.base.BoneSnapshots;
import java.util.HashMap;
import java.util.Map;

/// Applies the animation controllers of a render pass with GeckoLib 3's blending rules.
///
/// GeckoLib 3 only wrote the transforms (scale / rotation / position) an animation actually had keyframes for. GeckoLib 5
/// writes all three transforms of every bone an animation lists, using the default value for transforms without
/// keyframes. The girls run three controllers (`action`, `movement`, `eyes`), so the later ones reset what the action
/// animation did to the shared bones: the face features (`heart`, `blush`, `eyes`, `iris*`, tears) flickered, stuck or
/// vanished. Here every controller is applied by GeckoLib, then the transforms its animation (and, while
/// transitioning, its previous animation) has no keyframes for are put back to what the earlier controllers produced.
public final class PortGeckoLib3Blending {
   private static final int SCALE = 1;
   private static final int ROTATION = 2;
   private static final int POSITION = 4;

   private PortGeckoLib3Blending() {
   }

   public static void apply(ControllerState[] controllerStates, BoneSnapshots snapshots) {
      try {
         for (ControllerState state : controllerStates) {
            applyOne(state, snapshots);
         }
      } catch (Exception exception) {
         GeckoLibConstants.LOGGER.error("Encountered an error while animating (GeckoLib 3 blending)", exception);
      }
   }

   private static void applyOne(ControllerState state, BoneSnapshots snapshots) {
      Map<String, Integer> keyed = new HashMap<>();
      collect(state.animationPoint(), keyed);
      if (state.transitionTime() >= 0 && state.prevAnimationPoint() != null) {
         // a transition blends from the previous animation: its keyed transforms move too (GeckoLib 3 reset them)
         collect(state.prevAnimationPoint(), keyed);
      }

      Map<BoneSnapshot, float[]> before = new HashMap<>();
      for (String boneName : keyed.keySet()) {
         snapshots.get(boneName).ifPresent(snapshot -> before.put(snapshot, save(snapshot)));
      }

      AnimationProcessor.createBoneSnapshots(state, snapshots);
      if (state.transitionTime() < 0 && !state.additive()) {
         holdFirstKeyframes(state, snapshots);
      }

      for (Map.Entry<BoneSnapshot, float[]> entry : before.entrySet()) {
         BoneSnapshot snapshot = entry.getKey();
         float[] old = entry.getValue();
         int mask = keyed.get(snapshot.getBone().name());
         if ((mask & SCALE) == 0) {
            snapshot.setScale(old[0], old[1], old[2]);
         }

         if ((mask & ROTATION) == 0) {
            snapshot.setRotation(old[3], old[4], old[5]);
         }

         if ((mask & POSITION) == 0) {
            snapshot.setTranslation(old[6], old[7], old[8]);
         }
      }
   }

   /// Before an axis' first keyframe GeckoLib 5 interpolates between its first two keyframes with a negative delta, i.e.
   /// it extrapolates backwards (Jenny's blowjob-intro heart: scale keys 0.75 at 29.84 s and 0 at 30.16 s give a
   /// scale of ~70 at the start of the animation). GeckoLib 3 held the first keyframe's value until then.
   private static void holdFirstKeyframes(ControllerState state, BoneSnapshots snapshots) {
      AnimationPoint point = state.animationPoint();
      double time = point.animTime();
      for (BoneAnimation bone : point.animation().boneAnimations()) {
         BoneSnapshot snapshot = snapshots.get(bone.boneName()).orElse(null);
         if (snapshot == null) {
            continue;
         }

         for (AnimationPoint.Transform transform : AnimationPoint.Transform.values()) {
            KeyframeStack stack = transform.keyframeStack(bone);
            for (AnimationPoint.Axis axis : AnimationPoint.Axis.values()) {
               Keyframe[] keyframes = axis.keyframes(stack);
               if (keyframes.length < 2 || time >= keyframes[0].startTime()) {
                  continue;
               }

               float value = (float)keyframes[0].endValue().get(state);
               switch (transform) {
                  case SCALE -> {
                     switch (axis) {
                        case X -> snapshot.setScaleX(value);
                        case Y -> snapshot.setScaleY(value);
                        case Z -> snapshot.setScaleZ(value);
                     }
                  }
                  case ROTATION -> {
                     switch (axis) {
                        case X -> snapshot.setRotX(value);
                        case Y -> snapshot.setRotY(value);
                        case Z -> snapshot.setRotZ(value);
                     }
                  }
                  case TRANSLATION -> {
                     switch (axis) {
                        case X -> snapshot.setTranslateX(value);
                        case Y -> snapshot.setTranslateY(value);
                        case Z -> snapshot.setTranslateZ(value);
                     }
                  }
               }
            }
         }
      }
   }

   private static void collect(AnimationPoint point, Map<String, Integer> keyed) {
      for (BoneAnimation bone : point.animation().boneAnimations()) {
         int mask = (hasKeyframes(bone.scaleKeyFrames()) ? SCALE : 0)
            | (hasKeyframes(bone.rotationKeyFrames()) ? ROTATION : 0)
            | (hasKeyframes(bone.positionKeyFrames()) ? POSITION : 0);
         keyed.merge(bone.boneName(), mask, (a, b) -> a | b);
      }
   }

   private static boolean hasKeyframes(KeyframeStack stack) {
      return stack.xKeyframes().length > 0 || stack.yKeyframes().length > 0 || stack.zKeyframes().length > 0;
   }

   private static float[] save(BoneSnapshot snapshot) {
      return new float[]{
         snapshot.getScaleX(), snapshot.getScaleY(), snapshot.getScaleZ(),
         snapshot.getRotX(), snapshot.getRotY(), snapshot.getRotZ(),
         snapshot.getTranslateX(), snapshot.getTranslateY(), snapshot.getTranslateZ()
      };
   }
}
