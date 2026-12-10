package com.goonercraft.entity;

import com.geckolib.animation.RawAnimation;
import com.geckolib.animation.object.LoopType;
import com.goonercraft.client.util.HandlePlayerMovement;
import com.goonercraft.entity.anim.GirlAnimationController;
import com.goonercraft.entity.anim.PortAnimationEvent;
import java.util.AbstractMap.SimpleEntry;
import net.minecraft.util.RandomSource;

/// CLIENT: how a girl's animation predicate sets an animation on one of her controllers: her talking face first
/// (`eyes`), her own per-action overrides ([BaseGirlEntity#handleActionAnimationOverrides]), random variants. The
/// girls call these through [BaseGirlEntity]'s `createAnimation` / `playRandomizedAnimation`.
public final class GirlAnimations {
   private GirlAnimations() {
   }

   public static void createAnimation(BaseGirlEntity girl, String animName, boolean loop, PortAnimationEvent event, boolean force) {
      if ("eyes".equals(event.getController().getName()) && girl.level().isClientSide()) {
         // while she talks: her face for the line (and her mouth moving), see GirlFaces
         String face = com.goonercraft.client.model.GirlFaces.override(girl, animName);
         if (face != null) {
            animName = face;
            loop = true;
            force = true;
         }
      }

      if (force || !Action.isActionComplete(girl, event.getPartialTick()) || !girl.handleActionAnimationOverrides(girl.getCurrentAction(), animName, HandlePlayerMovement.isJumping, event)) {
         LoopType loopType = loop ? LoopType.LOOP : LoopType.HOLD_ON_LAST_FRAME;
         event.getController().setAnimation(RawAnimation.begin().then(animName, loopType));
         event.getController().transitionLengthTicks = 0.0;
      }
   }

   public static void playRandomizedAnimation(BaseGirlEntity girl, String animName, int maxVariants, float chance, PortAnimationEvent event, boolean force) {
      if (force || !Action.isActionComplete(girl, event.getPartialTick()) || !girl.handleActionAnimationOverrides(girl.getCurrentAction(), animName, HandlePlayerMovement.isJumping, event)) {
         GirlAnimationController controller = event.getController();
         SimpleEntry<Integer, Integer> variants = girl.animationVariantMap.get(animName);
         if (variants == null) {
            variants = new SimpleEntry<>(0, 0);
         }

         int baseVariant = variants.getKey();
         int maxVariant = variants.getValue();
         if (!Action.isActionComplete(girl, event.getPartialTick())) {
            event.getController().setAnimation(RawAnimation.begin().thenLoop(baseVariant == 0 ? animName : animName + baseVariant));
            event.getController().transitionLengthTicks = 0.0;
         } else {
            int variant = pickRandomVariant(girl, baseVariant, maxVariant, maxVariants, chance);
            // The 1.12 code computed the variant name but always played the base animation; kept as is.
            controller.setAnimation(RawAnimation.begin().thenLoop(animName));
            controller.transitionLengthTicks = 0.0;
            girl.animationVariantMap.put(animName, new SimpleEntry<>(variant, variant == 0 ? maxVariant : variant));
         }
      }
   }

   static int pickRandomVariant(BaseGirlEntity girl, int baseVariant, int exclude, int max, float chance) {
      if (baseVariant != 0) {
         return 0;
      }

      RandomSource random = girl.getRNG();
      if (random.nextFloat() > chance) {
         return 0;
      }

      int variant;
      do {
         variant = random.nextInt(max);
      } while ((variant == exclude || variant == 0) && max > 2);

      return variant;
   }
}
