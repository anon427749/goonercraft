package com.goonercraft.entity;

import com.goonercraft.scene.AnimationTimeline;
import com.goonercraft.scene.SceneDefinition;
import com.goonercraft.scene.ServerScenes;
import com.goonercraft.util.Reference;

/// SERVER, server scenes ([ServerScenes]): the clock of one girl's running scene step. It plays her step the way her
/// clients' animation controllers do (the `intro` once, then the step's animation, looped or held on its last frame),
/// counted in her ticks from the marker times of the animation json ([AnimationTimeline]), and hands each marker it
/// passes to [GirlScenes#onServerMarker], which makes the step's state changes. Nobody has to draw her.
///
/// What the clock decides and every client must play alike goes into the synced [BaseGirlEntity#SCENE_CLOCK]: the
/// step's variant (`reroll`), the jump pose (`restart_if_jumping` / `jump_pose`: the step's `jump_animation`), and a
/// counter of loop restarts. Clients follow it in [GirlScenes#animate].
///
/// Timing as on the client: a marker at second t fires on the first tick at or past t; a looping animation restarts
/// at its length (the rest carried over, so the server doesn't fall behind), its markers at 0 fire again; a held one
/// fires up to its last frame and then waits for a state change. The animation picked is the one the client plays,
/// except a girl's own `sceneAnimation` swap (the kobold's left / right blowjob, same timing): the server uses the
/// step's animation, its variant or jump animation.
final class SceneClock {
   private final BaseGirlEntity girl;
   private final GirlScenes scenes;
   /// The step running (null: none), the one before (for `intro_from`), whether its intro plays.
   private Action stepAction;
   private String stepName;
   private boolean intro;
   /// The animation timed now, its timing, seconds into it, and up to which second its markers have fired.
   private String animation;
   private AnimationTimeline.Anim timing;
   private double time;
   private double done = -1.0;
   /// Raised whenever the animation starts over or changes: markers of the old one stop firing.
   private int generation;
   /// Her partner holds "faster" (Shift) now ([ServerScenes#FAST]): `if_jumping` / `unless_jumping`, the jump pose.
   boolean fastHeld;
   /// Ticks a waiting loop has run ([#tickWait]).
   private int waitTicks;
   /// Shared with the clients (synced): the variant, the step that took the jump pose, loop restarts (never reset).
   private int variant;
   private Action jumpedIn;
   private int restarts;

   SceneClock(BaseGirlEntity girl, GirlScenes scenes) {
      this.girl = girl;
      this.scenes = scenes;
   }

   void tick() {
      SceneDefinition.Step step = this.girl.getCurrentAction() == Action.NULL ? null : this.scenes.step();
      if (step == null) {
         this.reset();
         return;
      }

      if (!ServerScenes.timed(this.girl, step)) {   // an animation only a resource pack has: her partner's client runs it
         this.stepAction = null;
         return;
      }

      if (step.action != this.stepAction) {
         this.begin(step);
      } else {
         this.advance(step);
      }

      if (this.girl.getCurrentAction() == this.stepAction) {   // (not if a marker just moved her on)
         this.tickWait(step);
      }

      this.sync();
   }

   /// No step runs (any more): her scene state is forgotten, ready for the next scene.
   private void reset() {
      if (this.stepAction == null && this.stepName == null && this.variant == 0 && this.jumpedIn == null && !this.fastHeld) {
         return;
      }

      this.stepAction = null;
      this.stepName = null;
      this.animation = null;
      this.timing = null;
      this.variant = 0;
      this.jumpedIn = null;
      this.fastHeld = false;
      this.scenes.finishing = false;
      this.sync();
   }

   private void begin(SceneDefinition.Step step) {
      String previous = this.stepName;
      this.stepAction = step.action;
      this.stepName = step.name;
      this.jumpedIn = null;
      this.waitTicks = 0;
      this.intro = step.introAfter(previous);
      this.start(this.intro ? step.intro : this.main(step));
   }

   /// The step's own animation as the client picks it: its variant, or the jump animation once the jump pose is on.
   private String main(SceneDefinition.Step step) {
      if (this.jumpedIn == step.action && step.jumpAnimation != null) {
         return step.jumpAnimation;
      }

      return step.variants.isEmpty() ? step.animation : step.variants.get(this.variant % step.variants.size());
   }

   /// Plays `name` from its start; its markers at 0 fire on the next tick (as the client's next frame).
   private void start(String name) {
      this.animation = name;
      this.timing = AnimationTimeline.get().find(this.girl.animationFolder(), name);
      this.time = 0.0;
      this.done = -1.0;
      this.generation++;
   }

   private void advance(SceneDefinition.Step step) {
      if (this.timing == null) {
         return;
      }

      this.time += 1.0 / 20.0;
      double length = this.timing.length();
      if (!this.intro && step.loop && length > 0.0) {
         while (this.time >= length) {   // the loop comes round: the rest of this round, then again from 0
            if (!this.fire(length, false)) {
               return;
            }

            this.time -= length;
            this.done = -1.0;
         }

         this.fire(this.time, true);
         return;
      }

      if (!this.fire(Math.min(this.time, length), true)) {
         return;
      }

      if (this.intro && this.time >= length) {   // the intro has played: the step's own animation
         this.intro = false;
         this.start(this.main(step));
         return;
      }

      // a step that plays once and names its `next`: on to it when its animation is over (the solo's start went on
      // standing there: nothing followed `next`)
      if (!this.intro && !step.loop && step.next != null && !step.action.name().contains("WAIT")   // (a waiting step waits: her code moves her on)
            && length > 0.0 && this.time >= length && this.girl.getCurrentAction() == step.action) {
         SceneDefinition scene = this.scenes.scene();
         SceneDefinition.Step then = scene == null ? null : scene.steps.get(step.next);
         if (then != null) {
            this.girl.setCurrentAction(then.action);
         }
      }

      // the last step of a scene with nobody in it (a solo) is over: she is done ([GirlScenes#endAlone])
      if (!this.intro && !step.loop && step.next == null && (step.exit || step.last) && length > 0.0 && this.time >= length
            && this.girl.getInteractionPlayerUUID() == null && this.girl.getCurrentAction() == step.action) {
         this.scenes.endAlone();
      }
   }

   /// Fires the markers after [#done] up to `until` (inclusive or not). False if one of them changed her step or
   /// started her animation over (the rest are not this animation's any more).
   private boolean fire(double until, boolean inclusive) {
      int generation = this.generation;
      Action action = this.stepAction;
      for (AnimationTimeline.Marker marker : this.timing.markers()) {
         double at = marker.time();
         if (at <= this.done || (inclusive ? at > until : at >= until)) {
            continue;
         }

         this.scenes.onServerMarker(marker.name());
         if (this.generation != generation || this.girl.getCurrentAction() != action || this.girl.isRemoved()) {
            return false;
         }
      }

      this.done = until;
      return true;
   }

   /// A waiting loop that only Shift leaves moves on after [BaseGirlEntity#SCENE_WAIT_TICKS] as if Shift was pressed
   /// (the client did this before, [BaseGirlEntity#tickSceneWait]); only while she has a partner, as then.
   private void tickWait(SceneDefinition.Step step) {
      if (!step.loop || step.shift == null || step.finish != null || this.girl.interactionPlayer() == null) {
         return;
      }

      if (++this.waitTicks == BaseGirlEntity.SCENE_WAIT_TICKS) {
         Action next = this.scenes.shiftAction(step.action);
         if (next != null) {
            this.girl.setCurrentAction(next);
         }
      }
   }

   /// `restart_if_jumping` (the loop starts over now, a faster rhythm) / `jump_pose`: the step's jump animation from
   /// here on. Clients restart / switch when the synced state says so.
   void jump(SceneDefinition.Step step, boolean restart) {
      boolean pose = this.jumpedIn != step.action;
      this.jumpedIn = step.action;
      if (restart) {
         this.restartLoop();
      }

      if (pose && !this.intro && step.jumpAnimation != null && !step.jumpAnimation.equals(this.animation)) {
         this.start(step.jumpAnimation);
      }
   }

   /// Her loop starts over now (`restart_if_jumping`, the goblin's `restart_loop` hook).
   void restartLoop() {
      this.time = 0.0;
      this.done = -1.0;
      this.generation++;
      this.restarts++;
   }

   /// `reroll`: another of the step's variants (never the same one), from its start.
   void reroll(SceneDefinition.Step step) {
      if (step.variants.size() < 2) {
         return;
      }

      int old = this.variant % step.variants.size();
      do {
         this.variant = Reference.RANDOM.nextInt(step.variants.size());
      } while (this.variant == old);

      if (!this.intro && step.action == this.stepAction) {
         String next = this.main(step);
         if (!next.equals(this.animation)) {
            this.start(next);
         }
      }
   }

   /// What the clients must play alike, into the synced field when it changed.
   void sync() {
      String state = this.variant + ";" + (this.jumpedIn == null ? "" : this.jumpedIn.name()) + ";" + this.restarts;
      if (!state.equals(this.girl.getEntityData().get(BaseGirlEntity.SCENE_CLOCK))) {
         this.girl.getEntityData().set(BaseGirlEntity.SCENE_CLOCK, state);
      }
   }
}
