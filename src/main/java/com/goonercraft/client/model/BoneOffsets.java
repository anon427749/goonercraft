package com.goonercraft.client.model;

import java.util.HashMap;
import java.util.Map;
import java.util.WeakHashMap;

/// Adds procedural rotation offsets (twitches, jiggle) on top of a bone's animated pose. GeckoLib does not always reset
/// bones an animation leaves alone, so what was added last frame is taken out again when the bone still holds the value
/// written then - the offsets never pile up (same trick as [PortJiggle]).
public final class BoneOffsets {
   private static final Map<Object, Map<String, float[]>> APPLIED = new WeakHashMap<>();

   private BoneOffsets() {
   }

   /// Sets the bone's X and Y rotation to its animated pose plus these offsets (radians); `owner` keys the memory (the
   /// entity).
   public static void addRotation(Object owner, PortBone bone, float dx, float dy) {
      Map<String, float[]> applied = APPLIED.computeIfAbsent(owner, o -> new HashMap<>());
      bone.setRotationX(apply(applied, bone.getName() + "#x", bone.getRotationX(), dx));
      bone.setRotationY(apply(applied, bone.getName() + "#y", bone.getRotationY(), dy));
   }

   /// `{last value written, offset in it}` per channel.
   private static float apply(Map<String, float[]> applied, String channel, float current, float offset) {
      float[] last = applied.computeIfAbsent(channel, c -> new float[]{Float.NaN, 0.0F});
      float base = current == last[0] ? current - last[1] : current;
      float value = base + offset;
      last[0] = value;
      last[1] = offset;
      return value;
   }
}
