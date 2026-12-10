package com.goonercraft.client.model;

import com.goonercraft.entity.BaseGirlEntity;
import java.util.Map;
import java.util.WeakHashMap;

/// The enderwoman's model ([OutfitGirlModel] on `geo/ender/ender.geo.json`, Jenny's rig reshaped, tools/ender_model.py).
/// Her jiggle on her own proportions: her bust is Jenny's at 0.74, so the chest spring runs at [#CHEST] (the same
/// lag would look twice as big on the smaller breasts), and her dressed bust (`enderBust`, Jenny's bra domes under the
/// same `boobs` bone) bounces with it; her butt keeps the shared spring. Her bob (the back `hairBack` > its under
/// layer `hairBack2`, and the sides) lags behind her head and swings out a little when it turns, on top of the slow
/// sway her animations key (tools/ender_animations.py).
public class EnderwomanModel extends OutfitGirlModel {
   static final float CHEST = 0.8F;
   static final float HAIR_K = 60.0F, HAIR_C = 5.0F;
   // radians of rotation per pixel (or radian) of lag
   static final float BUST_ROT = 0.09F, BUST_POS = 0.2F, HAIR_LIFT = 0.04F, HAIR_SWING = 0.22F;

   static final class State {
      final PortJiggle.State shared = new PortJiggle.State();
      final PortJiggle.Spring chestY = new PortJiggle.Spring();
      final PortJiggle.Spring hairY = new PortJiggle.Spring();
      final PortJiggle.Spring hairTurn = new PortJiggle.Spring();
      long lastNanos;
   }

   private static final Map<Object, State> STATES = new WeakHashMap<>();

   public EnderwomanModel() {
      super("ender", "enderBust", "enderDress*");   // her pullover dress: shells of her body (tools/ender_model.py)
      this.nudeOnly("boobL", "boobR");
   }

   @Override
   protected void jiggle(BaseGirlEntity entity, GirlAnimationProcessor<BaseGirlEntity> processor) {
      PortJiggle.apply(entity, processor, CHEST);
      State state = STATES.computeIfAbsent(entity, e -> new State());
      long now = System.nanoTime();
      float dt = state.lastNanos == 0L ? 0.0F : Math.min((now - state.lastNanos) / 1.0E9F, 0.05F);
      state.lastNanos = now;

      // drivers like the shared ones: how high her chest / head is (pixels; rotations scaled by their lever) and how far
      // her head is turned (radians)
      float chestY = posY(processor, "body") + 4.0F * (rotX(processor, "upperBody") + rotX(processor, "torso"));
      float headY = chestY + 3.0F * rotX(processor, "head");
      float turn = rotY(processor, "head") + rotZ(processor, "head") + rotY(processor, "upperBody") + rotZ(processor, "upperBody");
      float chestLag = clamp(state.chestY.update(chestY, dt, PortJiggle.CHEST_K, PortJiggle.CHEST_C), 3.0F);
      float hairLag = clamp(state.hairY.update(headY, dt, HAIR_K, HAIR_C), 3.0F);
      float hairTurn = clamp(state.hairTurn.update(turn, dt, HAIR_K, HAIR_C), 0.6F);

      PortBone blush = processor.getBone("blush");
      if (blush != null && entity instanceof com.goonercraft.entity.EnderwomanEntity ender) {   // stared at: she blushes
         PortJiggle.offset(entity, "blush.pz", blush.getPositionZ(), ender.isShy() && ender.getCurrentAction() == com.goonercraft.entity.Action.NULL ? -1.0F : 0.0F,
            blush::setPositionZ);
      }

      if (entity instanceof com.goonercraft.entity.EnderwomanEntity ender) {
         sceneBones(ender, processor);
      }

      PortBone bust = processor.getBone("enderBust");
      if (bust != null && !bust.isHidden()) {
         PortJiggle.add(state.shared, "enderBust.rx", bust.getRotationX(), CHEST * chestLag * BUST_ROT, bust::setRotationX);
         PortJiggle.add(state.shared, "enderBust.py", bust.getPositionY(), CHEST * chestLag * BUST_POS, bust::setPositionY);
      }

      for (String[] hair : new String[][]{{"hairBack", "0.5"}, {"hairBack2", "0.6"}, {"hairSideL", "0.35"}, {"hairSideR", "0.35"}}) {
         PortBone bone = processor.getBone(hair[0]);
         if (bone != null) {
            float scale = Float.parseFloat(hair[1]);
            PortJiggle.add(state.shared, hair[0] + ".rx", bone.getRotationX(), hairLag * HAIR_LIFT * scale, bone::setRotationX);
            PortJiggle.add(state.shared, hair[0] + ".rz", bone.getRotationZ(), -hairTurn * HAIR_SWING * scale, bone::setRotationZ);
         }
      }
   }

   /// Her scenes (tools/ender_scenes.py): the carved pumpkin only in Don't Look (its animations place and scale it),
   /// and not for his own eyes while he wears it (the camera sits inside it: the screen overlay shows it instead);
   /// her whole rig hidden while she has blinked away at a scene's end (until the server moves her).
   static void sceneBones(com.goonercraft.entity.EnderwomanEntity ender, GirlAnimationProcessor<BaseGirlEntity> processor) {
      PortBone body = processor.getBone("body");
      boolean gone = ender.vanishedUntil > ender.level().getGameTime();
      if (body != null) {   // set for every one of them each frame: the bone is shared by all enderwomen (one who
         body.setHidden(gone);   // blinked away left the others hidden when only she cleared it)
      }

      if (!gone) {
         ender.vanishedUntil = 0L;
      }

      PortBone pumpkin = processor.getBone("enderPumpkin");
      if (pumpkin == null) {
         return;
      }

      com.goonercraft.scene.SceneDefinition scene = ender.runningScene();
      com.goonercraft.scene.SceneDefinition.Step step = ender.scenes().step();
      boolean shown = scene != null && step != null && scene.id.getPath().endsWith("/dont_look");
      if (shown) {
         float seconds = com.goonercraft.entity.Action.getActionTickSeconds(ender, 0.0F);
         boolean worn = switch (step.name) {
            case "strip", "slow", "fast", "cum" -> true;
            case "unmask" -> seconds < UNMASK_LIFT;
            case "caught" -> seconds < CAUGHT_LIFT;
            default -> false;
         };
         net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getInstance();
         boolean hisEyes = mc.player != null && mc.player.getUUID().equals(ender.getInteractionPlayerUUID()) && mc.options.getCameraType().isFirstPerson();
         shown = !(worn && hisEyes);
      }

      pumpkin.setHidden(!shown);
   }

   /// When she (`unmask`) or he (`caught`) has lifted the pumpkin off his head (seconds into the step; tools/ender_scenes.py).
   static final float UNMASK_LIFT = 0.65F, CAUGHT_LIFT = 0.6F;

   private static float clamp(float lag, float max) {
      return Math.max(-max, Math.min(max, lag));
   }

   private static float posY(GirlAnimationProcessor<?> p, String name) {
      PortBone bone = p.getBone(name);
      return bone == null ? 0.0F : bone.getPositionY();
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
