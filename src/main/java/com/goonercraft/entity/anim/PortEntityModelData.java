package com.goonercraft.entity.anim;

/// GeckoLib 3 `EntityModelData` (head angles in degrees, GeckoLib 3 signs: `netHeadYaw = -(headYaw - bodyYaw)`,
/// `headPitch = -pitch`). Obtained with `event.getExtraDataOfType(PortEntityModelData.class).get(0)`.
public class PortEntityModelData {
   public boolean isSitting = false;
   public boolean isChild = false;
   public float headPitch;
   public float netHeadYaw;
   /// Living render state `walkAnimationPos` / `min(walkAnimationSpeed, 1)`; 0 for other render states.
   public float limbSwing;
   public float limbSwingAmount;
}
