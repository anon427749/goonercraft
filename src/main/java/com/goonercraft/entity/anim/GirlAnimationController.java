package com.goonercraft.entity.anim;

import com.geckolib.animatable.GeoAnimatable;
import com.geckolib.animatable.manager.AnimatableManager;
import com.geckolib.animation.AnimationController;
import com.geckolib.animation.object.EasingType;
import com.geckolib.animation.object.PlayState;
import com.geckolib.animation.state.AnimationPoint;
import com.geckolib.animation.state.KeyFrameEvent;
import com.geckolib.cache.animation.keyframeevent.CustomInstructionKeyframeData;
import com.geckolib.cache.animation.keyframeevent.SoundKeyframeData;
import com.geckolib.model.GeoModel;
import com.geckolib.renderer.base.GeoRenderState;
import java.util.function.Function;
import javax.annotation.Nullable;

/**
 * Geckolib {@link AnimationController} subclass used by all girl models. The
 * animation predicates registered through these controllers are where scene
 * transitions happen (see {@code registerControllers} in the girl models and
 * the {@code animationPredicate} switch on {@code Action}).
 * <p>
 * CLIENT-side only; the constructors mirror geckolib's own signatures (no
 * custom logic) — keep them in sync if geckolib's API changes.
 */
/// GeckoLib 5 controller with the GeckoLib 3 API the mod uses:
///   - `transitionLengthTicks` (public field, read when the next animation starts),
///   - `tickOffset` (animatable age in ticks at which the current animation started playing after its transition;
///     setting it, e.g. `tickOffset = 0.0`, moves the playing animation to `age - tickOffset` like GeckoLib 3),
///   - `registerSoundListener(sound -> ... sound.sound ...)`, `registerCustomInstructionListener`,
///   - `clearAnimationCache()` (restart the next `setAnimation`), `getCurrentAnimation()` (`animationName`,
///     `animationLength` in ticks), `getAnimationState()`.
/// The predicate receives a [PortAnimationEvent] whose `getController()` is this controller.
public class GirlAnimationController<T extends GeoAnimatable> extends AnimationController<T> {
   public double transitionLengthTicks;
   public double tickOffset = 0.0;
   private double portWrittenTickOffset = 0.0;
   private double portLastAge = 0.0;
   private boolean portStarted = false;

   public GirlAnimationController(T animatable, String name, float transitionLengthTicks, GirlAnimationController.IAnimationPredicate<T> animationPredicate) {
      super(name, Math.round(transitionLengthTicks), test -> {
         PlayState state = animationPredicate.test(new PortAnimationEvent<>(test));
         return state == null ? PlayState.STOP : state;
      });
      this.transitionLengthTicks = transitionLengthTicks;
   }

   public GirlAnimationController(T animatable, String name, float transitionLengthTicks, EasingType easingType, GirlAnimationController.IAnimationPredicate<T> animationPredicate) {
      this(animatable, name, transitionLengthTicks, animationPredicate);
      this.setOverrideEasingType(easingType);
   }

   public GirlAnimationController(T animatable, String name, float transitionLengthTicks, Function<Double, Double> easingFunction, GirlAnimationController.IAnimationPredicate<T> animationPredicate) {
      this(animatable, name, transitionLengthTicks, animationPredicate);
      this.setOverrideEasingType(easingArg -> value -> easingFunction.apply(value));
   }

   /// Old `registerSoundListener` (sound keyframes of the animation json).
   public void registerSoundListener(GirlAnimationController.ISoundListener<T> listener) {
      this.setSoundKeyframeHandler(event -> listener.playSound(new GirlAnimationController.PortSoundEvent<>(event)));
   }

   /// Old `registerCustomInstructionListener`.
   public void registerCustomInstructionListener(GirlAnimationController.ICustomInstructionListener<T> listener) {
      this.setCustomInstructionKeyframeHandler(event -> listener.executeInstruction(new GirlAnimationController.PortInstructionEvent<>(event)));
   }

   /// Old `clearAnimationCache()`: the next `setAnimation` (re)starts its animation even if it is the same one.
   public void clearAnimationCache() {
      this.currentRawAnimation = null;
   }

   /// Old `getCurrentAnimation()`, or null when nothing plays.
   @Nullable
   public GirlAnimationController.PortAnimation getCurrentAnimation() {
      AnimationPoint point = this.getCurrentAnimationPoint();
      return point == null ? null : new GirlAnimationController.PortAnimation(point.animation().name(), point.animation().length() * 20.0);
   }

   /// Old `getAnimationState()`.
   public GirlAnimationController.PortAnimationState getAnimationState() {
      if (this.isTransitioning()) {
         return GirlAnimationController.PortAnimationState.Transitioning;
      }

      return this.getPlayState() == PlayState.STOP ? GirlAnimationController.PortAnimationState.Stopped : GirlAnimationController.PortAnimationState.Running;
   }

   /// Animatable age (ticks, incl. partial tick) seen by this controller in its last evaluation.
   public double portLastAge() {
      return this.portLastAge;
   }

   /// Ticks since the current animation started playing (old `tick - tickOffset`).
   public double portTicksPlayed(double offset) {
      return this.portLastAge + offset - this.tickOffset;
   }

   @Override
   protected boolean checkControllerState(T animatable, GeoRenderState renderState, AnimatableManager<T> manager, GeoModel<T> geoModel) {
      double age = renderState.getAnimatableAge();
      if (this.tickOffset != this.portWrittenTickOffset) {
         if (this.timeline != null && this.animationPoint != null) {
            double played = Math.max(0.0, (age - this.tickOffset) / 20.0 * this.getAnimationSpeed());
            // GeckoLib 3: a time past the animation's end restarted it from 0 on the next frame. The scenes rely on
            // that ("tickOffset = 0" = restart the loop now, e.g. Jenny's thrust while Shift is held); jumping to
            // `age / 20` instead landed at a random point of the loop (thrust twice, pause, continue).
            double length = this.animationPoint.animation().length();
            if (length > 0.0 && played >= length) {
               this.tickOffset = age;
               played = 0.0;
            }

            this.setAnimationTime(played);
         }

         this.portWrittenTickOffset = this.tickOffset;
      }

      this.portLastAge = age;
      this.portStarted = false;
      boolean animating = super.checkControllerState(animatable, renderState, manager, geoModel);
      if (this.portStarted) {
         this.tickOffset = age + this.transitionTicks;
         this.portWrittenTickOffset = this.tickOffset;
      }

      return animating;
   }

   @Override
   protected void initializeNewAnimation(T animatable, GeoRenderState renderState, GeoModel<T> geoModel, double prevAnimSpeed, int prevTransitionTicks) {
      this.transitionTicks = (int)Math.round(this.transitionLengthTicks);
      super.initializeNewAnimation(animatable, renderState, geoModel, prevAnimSpeed, this.transitionTicks);
      this.portStarted = true;
   }

   @FunctionalInterface
   public interface IAnimationPredicate<P extends GeoAnimatable> {
      PlayState test(PortAnimationEvent<P> event);
   }

   @FunctionalInterface
   public interface ISoundListener<A extends GeoAnimatable> {
      void playSound(GirlAnimationController.PortSoundEvent<A> event);
   }

   @FunctionalInterface
   public interface ICustomInstructionListener<A extends GeoAnimatable> {
      void executeInstruction(GirlAnimationController.PortInstructionEvent<A> event);
   }

   /// Old `SoundKeyframeEvent` (`sound` = the sound string of the keyframe).
   public static class PortSoundEvent<A extends GeoAnimatable> {
      public final String sound;
      public final A animatable;
      public final AnimationController<A> controller;

      PortSoundEvent(KeyFrameEvent<A, SoundKeyframeData> event) {
         this.sound = event.keyframeData().getSound();
         this.animatable = event.animatable();
         this.controller = event.controller();
      }

      public A getEntity() {
         return this.animatable;
      }
   }

   /// Old `CustomInstructionKeyframeEvent` (`instructions` = the instruction string of the keyframe).
   public static class PortInstructionEvent<A extends GeoAnimatable> {
      public final String instructions;
      public final A animatable;

      PortInstructionEvent(KeyFrameEvent<A, CustomInstructionKeyframeData> event) {
         this.instructions = event.keyframeData().getInstructions();
         this.animatable = event.animatable();
      }

      public A getEntity() {
         return this.animatable;
      }
   }

   /// Old GeckoLib 3 `Animation` info (`animationLength` in ticks).
   public static class PortAnimation {
      public final String animationName;
      public final double animationLength;

      PortAnimation(String animationName, double animationLength) {
         this.animationName = animationName;
         this.animationLength = animationLength;
      }
   }

   public enum PortAnimationState {
      Running,
      Transitioning,
      Stopped;
   }
}
