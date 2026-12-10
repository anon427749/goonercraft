package com.goonercraft.client.gui;

import com.goonercraft.client.fluid.BodyFluid;
import com.goonercraft.client.fluid.FluidDrops;
import com.goonercraft.client.util.HandlePlayerMovement;
import com.goonercraft.entity.Action;
import com.goonercraft.entity.BaseGirlEntity;
import com.goonercraft.entity.SelfEntity;
import com.goonercraft.scene.SceneDefinition;
import com.goonercraft.scene.SceneDefinitions;
import net.minecraft.client.Minecraft;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;

/// CLIENT: the edging meter behind [HornyMeterHud#meterValue]. It drains all the time ([EdgeTuning#DRAIN]); while a
/// looping scene step runs it fills, slowly in a slow loop (slower than the drain), clearly faster in the fast loop
/// (Shift held, the step reached through `shift`, a step named `fast`). The gain comes in pulses on the scene's thrust
/// markers (their `horny` amounts only time it, [#thrust]) and flows in continuously when a scene has none. Inside the
/// red zone (the top of the shaft) the HUD glows, it splashes at the contact point and she moans more; going over the
/// top finishes by itself ([BaseGirlEntity#triggerCumAction], as the old Space key did). Masturbating
/// ([com.goonercraft.client.self.SelfActions]) drives the same meter with [#advance] and its strokes as thrusts.
///
/// Only her partner's client finishes; the player who is her (Gender Fluid) sees the meter while the bot finishes.
public final class EdgeMeter {
   private static final double TICK = 1.0 / 20.0;
   /// Gain waiting for the next thrust, ticks since the last one.
   private static double held;
   private static int sinceThrust = 1000;
   /// Went over the top: the finish is asked for (the meter stays full), how long ago, from which step.
   private static boolean over;
   private static int overTicks;
   private static Action overFrom;
   /// Ticks inside the red zone (0 outside; short dips between thrusts count as inside, [EdgeTuning#RED_GRACE_TICKS]
   /// left of them), and a running tick count for the HUD's pulse.
   private static int redTicks;
   private static int redGrace;
   private static int ticks;
   /// A lang key shown under the meter instead of the red zone's line (masturbating: the aim window), or null.
   public static String hint;

   /// A new meter (scene start / end, [HornyMeterHud#resetHornyMeter]).
   public static void reset() {
      held = 0.0;
      sinceThrust = 1000;
      over = false;
      overTicks = 0;
      overFrom = null;
      redTicks = 0;
      redGrace = 0;
   }

   public static boolean over() {
      return over;
   }

   public static boolean inRed() {
      return !over && redTicks > 0;
   }

   /// Ticks spent in the red zone so far (0 outside it).
   public static int redTicks() {
      return redTicks;
   }

   public static int ticks() {
      return ticks;
   }

   /// A thrust (a scene marker with a `horny` amount, a stroke): the gain held since the last one goes in now.
   public static void thrust() {
      sinceThrust = 0;
      if (!over) {   // (it may go past the top here: the next tick of [#advance] sees it)
         HornyMeterHud.meterValue = Math.min(1.5, HornyMeterHud.meterValue + held);
      }

      held = 0.0;
   }

   /// One tick of the meter: `fill` (per second) collects while `filling`, the drain always. True on the tick it goes
   /// over the top (from then on [#over] until [#reset] or [#dropBack]).
   public static boolean advance(double fill, boolean filling) {
      if (over) {
         HornyMeterHud.meterValue = 1.0;
         redTicks = 0;
         return false;
      }

      if (filling) {
         held = Math.min(held + fill * TICK, fill * EdgeTuning.MAX_HELD_SECONDS);
      } else {
         held = 0.0;
      }

      if (++sinceThrust > EdgeTuning.PULSE_TIMEOUT_TICKS) {   // no thrust markers: it flows in
         HornyMeterHud.meterValue += held;
         held = 0.0;
      }

      double value = HornyMeterHud.meterValue;
      if (value < 1.0) {
         value -= EdgeTuning.DRAIN * TICK;
      }

      if (value >= 1.0) {
         HornyMeterHud.meterValue = 1.0;
         over = true;
         overTicks = 0;
         overFrom = null;
         redTicks = 0;
         return true;
      }

      HornyMeterHud.meterValue = Math.max(0.0, value);
      if (HornyMeterHud.meterValue >= EdgeTuning.RED_ZONE) {
         redTicks++;
         redGrace = EdgeTuning.RED_GRACE_TICKS;
      } else if (redGrace > 0) {   // a dip between two thrusts: still on the edge
         redGrace--;
         redTicks++;
      } else {
         redTicks = 0;
      }

      return false;
   }

   /// The finish didn't come (the step can't finish): back to the red zone's edge.
   public static void dropBack() {
      over = false;
      overTicks = 0;
      held = 0.0;
      HornyMeterHud.meterValue = EdgeTuning.RED_ZONE - 0.03;
   }

   @SubscribeEvent
   public void onClientTick(ClientTickEvent.Post event) {
      ticks++;
      Minecraft mc = Minecraft.getInstance();
      if (mc.player == null || mc.level == null || !HornyMeterHud.isVisible || com.goonercraft.client.self.SelfActions.active() || mc.isPaused()) {
         return;
      }

      try {
         this.tickScene(mc);
      } catch (RuntimeException ex) {   // cosmetic: never let it take the client down
         com.goonercraft.Main.LOGGER.warn("edging meter: {}", ex.toString());
      }
   }

   private void tickScene(Minecraft mc) {
      BaseGirlEntity girl = null;
      boolean partner = false;
      for (BaseGirlEntity g : BaseGirlEntity.getGirlEntityList()) {
         if (g instanceof SelfEntity || g.isRemoved() || !g.level().isClientSide()) {
            continue;
         }

         if (g.isControlledByLocalPlayer()) {
            girl = g;
            partner = true;
            break;
         }

         if (BaseGirlEntity.LOCAL_OWNER.test(g) && g.getInteractionPlayerUUID() != null) {
            girl = g;
         }
      }

      boolean joiner = false;
      if (girl == null) {   // joined someone's scene (JoinScenes): his own meter, on her loop like her partner's
         girl = com.goonercraft.client.JoinClient.joined();
         joiner = girl != null;
      }

      if (girl == null) {
         advance(0.0, false);
         return;
      }

      SceneDefinition.Step step = girl.scenes().step();
      // her own code runs the scene (no scene file): it fills while her thrust markers come
      boolean loop = step != null ? step.loop : sinceThrust < EdgeTuning.PULSE_TIMEOUT_TICKS;
      loop &= !joiner || com.goonercraft.entity.JoinScenes.rigShows(girl);   // he waits at his spot: nothing yet
      boolean fast = loop && (partner && HandlePlayerMovement.isJumping || BaseGirlEntity.BOT_FAST.test(girl) || girl.scenes().fastStep());
      if (!over) {
         advance(fast ? EdgeTuning.FAST_FILL : EdgeTuning.SLOW_FILL, loop);
      }

      if (over && joiner) {   // he finishes in her mouth (once; nothing if her own finish is already playing)
         if (overTicks++ == 0) {
            com.goonercraft.client.JoinClient.finish(girl);
         }
      } else if (over) {
         this.finish(mc, girl, step, partner);
      } else if (inRed()) {
         redZone(girl, step);
      }
   }

   /// Over the top: her partner asks for the finish (every few ticks while her step still loops, like holding the old
   /// key); if nothing comes of it the meter drops back.
   private void finish(Minecraft mc, BaseGirlEntity girl, SceneDefinition.Step step, boolean partner) {
      Action current = girl.getCurrentAction();
      if (overTicks++ == 0) {
         overFrom = current;
      }

      boolean waiting = step == null ? current == overFrom : step.loop && !girl.scenes().finishing();
      if (!waiting) {
         return;
      }

      if (partner && overTicks % 5 == 1) {
         BaseGirlEntity.triggerCumAction(mc.player.getUUID());
      }

      if (overTicks > EdgeTuning.FINISH_RETRY_TICKS) {
         dropBack();
      }
   }

   /// In the red zone: his heart pounds (faster the longer he holds on) and she moans more often. No drops: nothing
   /// leaks before he cums (it used to splash wet drops at the contact point, read as precum).
   private static void redZone(BaseGirlEntity girl, SceneDefinition.Step step) {
      int beat = Math.max(8, 16 - redTicks / 20);
      if (redTicks % beat == 0) {
         Minecraft.getInstance().getSoundManager().play(net.minecraft.client.resources.sounds.SimpleSoundInstance.forUI(
            net.minecraft.sounds.SoundEvents.WARDEN_HEARTBEAT, 1.15F, 0.55F));
      }

      if (redTicks % EdgeTuning.MOAN_TICKS == 10 && girl.getRandom().nextFloat() < 0.6F) {
         SoundEvent sound = moan(girl, step);
         if (sound != null) {
            girl.playSoundAtVolume(sound, 0.9F);
         }
      }
   }

   /// Where they touch: the tip of the stand-in's dick, else her mouth or her hole, as last drawn (null when not
   /// drawn just now).
   static Vec3 contact(BaseGirlEntity girl) {
      for (String name : new String[]{"nut", "fuckhole", "vagina", "mouth"}) {
         Vec3 at = BodyFluid.anchor(girl, name);
         if (at != null && at.distanceToSqr(girl.position()) < 9.0) {
            return at;
         }
      }

      return null;
   }

   /// A few small wet drops flung out from `at` (volume in normal drops each).
   public static void splash(Vec3 at, Object source, int count, double volume) {
      java.util.Random random = new java.util.Random();
      for (int i = 0; i < count; i++) {
         Vec3 velocity = new Vec3(random.nextGaussian() * 0.035, 0.02 + random.nextDouble() * 0.04, random.nextGaussian() * 0.035);
         FluidDrops.emit(at, velocity, FluidDrops.REF_VOLUME * volume * (0.6 + random.nextDouble() * 0.8), source, 4);
      }
   }

   /// Her moan for this step (her blowjob moan when her mouth is busy), null if she has none.
   private static SoundEvent moan(BaseGirlEntity girl, SceneDefinition.Step step) {
      String folder = girl.sceneFolder();
      String animation = step == null || step.animation == null ? "" : step.animation;
      boolean oral = animation.contains("blowjob") || animation.contains("deepthroat") || animation.contains("suck");
      SoundEvent sound = oral ? SceneDefinitions.sound("goonercraft:girls." + folder + ".bjmoan") : null;
      return sound != null ? sound : SceneDefinitions.sound("goonercraft:girls." + folder + ".moan");
   }
}
