package com.goonercraft.client.model;

import com.goonercraft.entity.BaseGirlEntity;
import java.util.Map;
import java.util.WeakHashMap;

/// The villager woman's model ([OutfitGirlModel] on `geo/villager/villager.geo.json`, Bia's rig made human). Bia's rig
/// has no `boobL/boobR` and no tails, so the shared jiggle ([PortJiggle]) only moves her butt; her breasts and braid get
/// their own springs here, on top of what her animations key (Bia's `boobs` bounce, the braid sway of
/// `tools/villager_animations.py`):
/// - breasts: `braLside/braRside` (nude) and the blouse cups over them (`villTop_braLside/R`, siblings, so they get the
///   same offset) lag behind her upper body and bounce back; a bit stronger than the 1.12 girls' since her bust is
///   fuller (1.08);
/// - braid: the lower two segments lag behind the head's height and swing out when she turns.
public class VillagerWomanModel extends OutfitGirlModel {
   static final float CHEST_K = 170.0F, CHEST_C = 8.0F;
   static final float BRAID_K = 60.0F, BRAID_C = 5.0F;
   /// How much of the front leg's swing the apron takes (it rests on the thigh).
   static final float APRON_FOLLOW = 0.85F;
   // radians of rotation (or pixels) per pixel of lag
   static final float CHEST_ROT = 0.12F, CHEST_POS = 0.22F, CHEST_SIDE = 0.04F, BRAID_LIFT = 0.06F, BRAID_SWING = 0.45F;

   static final class State {
      final PortJiggle.State shared = new PortJiggle.State();
      final PortJiggle.Spring chestY = new PortJiggle.Spring();
      final PortJiggle.Spring chestZ = new PortJiggle.Spring();
      final PortJiggle.Spring braidY = new PortJiggle.Spring();
      final PortJiggle.Spring braidTurn = new PortJiggle.Spring();
      final PortJiggle.Spring apron = new PortJiggle.Spring();
      long lastNanos;
   }

   private static final Map<Object, State> STATES = new WeakHashMap<>();

   public VillagerWomanModel(String... outfit) {
      super("villager", outfit);
   }

   /// Her blouse cups (`villTop_*`) hang on her breast bones, outside the outfit root: shown only while dressed.
   @Override
   public void setLivingAnimations(BaseGirlEntity entity, Integer uniqueID, com.goonercraft.entity.anim.PortAnimationEvent event) {
      super.setLivingAnimations(entity, uniqueID, event);
      boolean dressed = entity.getEntityData().get(BaseGirlEntity.OUTFIT_INDEX) != 0;
      for (PortBone bone : this.getAnimationProcessor().getModelRendererList()) {
         if (bone.getName().startsWith("villTop_")) {
            bone.setHidden(!dressed);
         }
      }
   }

   @Override
   protected void jiggle(BaseGirlEntity entity, GirlAnimationProcessor<BaseGirlEntity> processor) {
      PortJiggle.apply(entity, processor);
      State state = STATES.computeIfAbsent(entity, e -> new State());
      long now = System.nanoTime();
      float dt = state.lastNanos == 0L ? 0.0F : Math.min((now - state.lastNanos) / 1.0E9F, 0.05F);
      state.lastNanos = now;

      // drivers: the height and depth of her chest (pixels; rotations scaled by their lever), the head's height and turn
      float bodyY = posY(processor, "body");
      float chestY = bodyY + posY(processor, "upperBody") + 4.0F * (rotX(processor, "body") + rotX(processor, "upperBody") + rotX(processor, "torso"));
      float chestZ = posZ(processor, "body") + posZ(processor, "upperBody");
      float headY = chestY + 3.0F * rotX(processor, "head");
      float turn = rotY(processor, "head") + rotY(processor, "upperBody") + rotZ(processor, "upperBody") + rotY(processor, "body");
      float lagY = clamp(state.chestY.update(chestY, dt, CHEST_K, CHEST_C), 3.0F);
      float lagZ = clamp(state.chestZ.update(chestZ, dt, CHEST_K, CHEST_C), 3.0F);
      float braidLag = clamp(state.braidY.update(headY, dt, BRAID_K, BRAID_C), 3.0F);
      float braidTurn = clamp(state.braidTurn.update(turn, dt, BRAID_K, BRAID_C), 0.6F);

      for (String[] side : new String[][]{{"braLside", "1"}, {"braRside", "-1"}}) {   // her blouse cups hang on these
         PortBone bone = processor.getBone(side[0]);
         if (bone != null) {
            float sign = Float.parseFloat(side[1]);
            PortJiggle.add(state.shared, side[0] + ".rx", bone.getRotationX(), lagY * CHEST_ROT + lagZ * CHEST_SIDE, bone::setRotationX);
            PortJiggle.add(state.shared, side[0] + ".rz", bone.getRotationZ(), sign * lagY * CHEST_SIDE, bone::setRotationZ);
            PortJiggle.add(state.shared, side[0] + ".py", bone.getPositionY(), lagY * CHEST_POS, bone::setPositionY);
         }
      }

      // the apron hangs down and the leg in front pushes it out (walking, sitting), instead of a stiff board
      PortBone apron = processor.getBone("villApron");
      if (apron != null) {
         float front = Math.max(0.0F, Math.max(rotX(processor, "legL"), rotX(processor, "legR")));
         float sway = clamp(state.apron.update(chestZ + bodyY, dt, BRAID_K, BRAID_C), 2.0F);
         PortJiggle.add(state.shared, "villApron.rx", apron.getRotationX(), front * APRON_FOLLOW * 0.6F + Math.abs(sway) * 0.05F, apron::setRotationX);
         // the lower half, hinged, swings further: it lags her and the knee pushes it
         PortBone lower = processor.getBone("villApron2");
         if (lower != null) {
            PortJiggle.add(state.shared, "villApron2.rx", lower.getRotationX(), front * APRON_FOLLOW * 0.5F + Math.abs(sway) * 0.1F, lower::setRotationX);
         }
      }

      for (String[] braid : new String[][]{{"hairBraid2", "1"}, {"hairBraid3", "1.5"}, {"hairBraid4", "1.8"}}) {
         PortBone bone = processor.getBone(braid[0]);
         if (bone != null) {
            float scale = Float.parseFloat(braid[1]);
            PortJiggle.add(state.shared, braid[0] + ".rx", bone.getRotationX(), braidLag * BRAID_LIFT * scale, bone::setRotationX);
            PortJiggle.add(state.shared, braid[0] + ".rz", bone.getRotationZ(), -braidTurn * BRAID_SWING * scale, bone::setRotationZ);
         }
      }
   }

   private static float clamp(float lag, float max) {
      return Math.max(-max, Math.min(max, lag));
   }

   private static float posY(GirlAnimationProcessor<?> p, String name) {
      PortBone bone = p.getBone(name);
      return bone == null ? 0.0F : bone.getPositionY();
   }

   private static float posZ(GirlAnimationProcessor<?> p, String name) {
      PortBone bone = p.getBone(name);
      return bone == null ? 0.0F : bone.getPositionZ();
   }

   private static float rotX(GirlAnimationProcessor<?> p, String name) {
      PortBone bone = p.getBone(name);
      return bone == null ? 0.0F : bone.getRotationX();
   }

   private static float rotY(GirlAnimationProcessor<?> p, String name) {
      PortBone bone = p.getBone(name);
      return bone == null ? 0.0F : bone.getRotationY();
   }

   private static float rotZ(GirlAnimationProcessor<?> p, String name) {
      PortBone bone = p.getBone(name);
      return bone == null ? 0.0F : bone.getRotationZ();
   }
}
