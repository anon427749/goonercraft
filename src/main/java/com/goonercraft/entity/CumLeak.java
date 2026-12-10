package com.goonercraft.entity;

import com.goonercraft.client.model.GirlAnimationProcessor;
import com.goonercraft.scene.SceneDefinition;
import java.util.ArrayList;
import java.util.ConcurrentModificationException;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.world.phys.Vec3;

/// CLIENT: what happens to his loads in her. A load he finishes inside (a penetration scene, `vaginal` / `anal`,
/// leaving its `last` step with no condom, a torn one, or a Warden one: three loads) stays inside: nothing on her
/// skin. Each hole holds [#LIMIT] loads (the x-ray counts the same, [com.goonercraft.client.gui.XrayHud]); from the one
/// that fills her, pulling out lets it ooze out of that hole: drops that cling to her and run down her thigh, now and
/// then one dripping off, longer the more loads past full. Left alone for [#RESET_TICKS] (no load, no scene with her)
/// she is empty again. The string between his tip and her hole as he pulls out is FluidStrings'. Scenes with their own
/// `creampie` hook (Galath) are left to it.
public final class CumLeak {
   /// Loads a hole holds before it runs out of her.
   public static final int LIMIT = 3;
   /// Loads of one finish of Ellie's horse (the x-ray's too, `XrayCfg.applyHorse`): she runs over at once, and longer.
   static final int HORSE_LOADS = 6;
   /// Five minutes without him and she holds none again (the x-ray's RESET_SECONDS).
   static final long RESET_TICKS = 20 * 300;
   /// How long one load past full oozes out, and how often a drop comes.
   static final int OOZE_TICKS = 70, OOZE_EVERY = 6;
   /// How far below her hole (blocks, at her size) the drops start: under the hem of her shorts.
   static final double OOZE_DROP = 0.3;
   private static final Map<BaseGirlEntity, State> STATES = new WeakHashMap<>();
   private static final String[] VAGINAL = {"vagina", "fuckhole"};
   private static final String[] ANAL = {"asshole", "asshole2", "fuckhole", "vagina"};

   private CumLeak() {
   }

   /// A girl's scene as followed tick by tick.
   static final class State {
      SceneDefinition scene;
      boolean finishing;
      /// Her [BaseGirlEntity#CONDOM] state during the finish.
      int condom = -1;
      /// Loads in her (0 vaginal, 1 anal), and the game time she last had him in her.
      final int[] loads = new int[2];
      long lastTouched;
      /// Ticks left of cum oozing out of her, and from which hole.
      int ooze;
      boolean oozeAnal;
   }

   /// CLIENT: the loads she holds in that hole now.
   public static int loads(BaseGirlEntity girl, boolean anal) {
      State state = STATES.get(girl);
      return state == null ? 0 : state.loads[anal ? 1 : 0];
   }

   /// Whether a condom caught the load: she wears an intact one (both sides).
   public static boolean condomCaughtIt(BaseGirlEntity girl) {
      int condom = girl.getEntityData().get(BaseGirlEntity.CONDOM);
      return condom >= 0 && condom != BaseGirlEntity.CONDOM_TORN && condom != BaseGirlEntity.CONDOM_WARDEN;
   }

   /// Every client tick ([CumTrails#onClientTick]).
   public static void tick() {
      List<BaseGirlEntity> girls;
      try {
         girls = new ArrayList<>(BaseGirlEntity.getGirlEntityList(true));
      } catch (ConcurrentModificationException e) {
         return;
      }

      for (BaseGirlEntity girl : girls) {
         if (girl.isRemoved() || !girl.level().isClientSide()) {
            continue;
         }

         State state = STATES.computeIfAbsent(girl, g -> new State());
         SceneDefinition scene = girl.runningScene();
         boolean penetration = scene != null && (scene.vaginal || scene.anal);
         SceneDefinition.Step step = penetration ? scene.stepOf(girl.getCurrentAction()) : null;
         boolean finishing = step != null && step.last;
         if (penetration) {
            String hole = hole(girl, scene.anal);
            if (hole != null) {
               // tracked from the start, so its place is known by the time he pulls out
               girl.getCachedBoneOffset(hole);
            }
         }

         long now = girl.level().getGameTime();
         if (penetration) {
            state.lastTouched = now;
         } else if (now - state.lastTouched > RESET_TICKS) {
            state.loads[0] = state.loads[1] = 0;   // five minutes alone: empty again
         }

         if (finishing) {
            state.condom = girl.getEntityData().get(BaseGirlEntity.CONDOM);
         } else if (state.finishing && state.scene != null && !hasHook(state.scene, "creampie")
            && (EllieEntity.isHorseScene(state.scene) || state.condom < 0 || state.condom == BaseGirlEntity.CONDOM_TORN
               || state.condom == BaseGirlEntity.CONDOM_WARDEN)) {
            boolean horse = EllieEntity.isHorseScene(state.scene);   // Ellie's horse: six loads, no condom on it
            int h = state.scene.anal ? 1 : 0;
            state.loads[h] += horse ? HORSE_LOADS : state.condom == BaseGirlEntity.CONDOM_WARDEN ? 3 : 1;
            if (state.loads[h] >= LIMIT) {   // full: this one comes back out as he pulls out
               state.ooze = OOZE_TICKS * Math.min(horse ? HORSE_LOADS : 3, state.loads[h] - LIMIT + 1);
               state.oozeAnal = state.scene.anal;
            }
         }

         if (state.ooze > 0) {
            ooze(girl, state);
         }

         state.finishing = finishing;
         state.scene = scene;
      }
   }

   /// A drop out of her hole onto her (it clings and runs down her thigh, BodyFluid), now and then one dripping off.
   private static void ooze(BaseGirlEntity girl, State state) {
      state.ooze--;
      String hole = hole(girl, state.oozeAnal);
      if (hole == null || Vec3.ZERO.equals(girl.getCachedBoneOffset(hole)) || state.ooze % OOZE_EVERY != 0) {
         return;
      }

      Vec3 hole0 = girl.getCachedBoneOffset(hole).add(girl.position());
      // she is dressed again by now: it comes out from under her clothes onto her inner thighs, a little below her
      // hole (on her shorts it sat on the cloth), and runs down them
      Vec3 at = hole0.add(0.0, -OOZE_DROP * girl.scaleFactor, 0.0);
      double volume = com.goonercraft.client.fluid.FluidDrops.REF_VOLUME * (1.0 + girl.getRandom().nextDouble() * 0.6);
      com.goonercraft.client.fluid.BodyFluid.splash(girl, at, 0.08, 1, volume);
      if (state.ooze % (OOZE_EVERY * 4) == 0) {
         com.goonercraft.client.fluid.FluidDrops.emit(at.add(0.0, -0.03, 0.0), new Vec3(0.0, -0.01, 0.0), volume * 0.8, girl, 8);
      }
   }

   /// The bone of her hole in her model (the first of the names it has), or null.
   private static String hole(BaseGirlEntity girl, boolean anal) {
      GirlAnimationProcessor<?> processor = girl.getAnimationProcessor();
      if (processor == null) {
         return null;
      }

      for (String name : anal ? ANAL : VAGINAL) {
         if (processor.getBone(name) != null) {
            return name;
         }
      }

      return null;
   }

   private static boolean hasHook(SceneDefinition scene, String hook) {
      for (List<SceneDefinition.Effect> effects : scene.markers.values()) {
         for (SceneDefinition.Effect effect : effects) {
            if (hook.equals(effect.hook)) {
               return true;
            }
         }
      }

      return false;
   }
}
