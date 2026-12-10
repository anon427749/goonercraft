package com.goonercraft.client;

import com.goonercraft.entity.AmalythEntity;
import com.goonercraft.entity.BaseGirlEntity;
import javax.annotation.Nullable;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.util.Util;

/// CLIENT: Amalyth's boss music (`tools/music/amalyth_queen.py`). It follows her synced fight state
/// ([AmalythEntity#MUSIC]): the start plays once when she wakes, then the loop of her phase; a new phase or a stagger
/// crossfades to its own loop; when she is knocked out the ending plays once; when the fight is over it fades. It follows
/// the Music slider, and the game's own music waits while it plays.
public final class AmalythMusic {
   /// Length of `amalyth_start.ogg`: the phase loop starts when it ends.
   static final long START_MILLIS = 10667L;
   private static final int GRACE_TICKS = 200;
   private static final int DEATH_FADE_TICKS = 100;
   private static final int FADE_TICKS = 30;
   private static final double RANGE = 128.0;
   @Nullable
   private static Track playing;
   /// What [#playing] is: "start", "phase1".., "stagger", "end".
   private static String part = "";
   private static long startedAt;
   private static int quietTicks;

   private AmalythMusic() {
   }

   private static final class Track extends AbstractTickableSoundInstance {
      /// The boss theme's loudness (of the Music slider): it was far too loud at full.
      static final float VOLUME = 0.35F;
      private int fading = -1;

      Track(String name, boolean loop) {
         super(SoundEvent.createVariableRangeEvent(Identifier.fromNamespaceAndPath("goonercraft", name)), SoundSource.MUSIC, RandomSource.create());
         this.looping = loop;
         this.delay = 0;
         this.volume = VOLUME;
         this.relative = true;
         this.attenuation = SoundInstance.Attenuation.NONE;
      }

      private int fadeLength = FADE_TICKS;

      void fadeOut() {
         this.fadeOut(FADE_TICKS);
      }

      void fadeOut(int ticks) {
         if (this.fading < 0) {
            this.fading = ticks;
            this.fadeLength = ticks;
         }
      }

      @Override
      public void tick() {
         if (this.fading >= 0) {
            this.volume = VOLUME * this.fading / (float)this.fadeLength;
            if (this.fading-- == 0) {
               this.stop();
            }
         }
      }
   }

   private static void play(String name, boolean loop) {
      fade();
      part = name;
      playing = new Track("music.amalyth_" + name, loop);
      startedAt = Util.getMillis();
      Minecraft.getInstance().getSoundManager().play(playing);
   }

   private static void fade() {
      if (playing != null) {
         playing.fadeOut();
         playing = null;
      }

      part = "";
   }

   /// Her fight's music state as the local player hears it (the nearest wild Amalyth in a fight), 0 for none.
   static int state(Minecraft mc) {
      int best = 0;
      double nearest = RANGE * RANGE;
      for (BaseGirlEntity girl : BaseGirlEntity.getGirlEntityList(true)) {
         if (girl instanceof AmalythEntity amalyth && girl.level() == mc.level && !amalyth.isRemoved()) {
            double d = amalyth.distanceToSqr(mc.player);
            int state = amalyth.getEntityData().get(AmalythEntity.MUSIC);
            if (state > 0 && d < nearest) {
               nearest = d;
               best = state;
            }
         }
      }

      return best;
   }

   /// Called every client tick.
   public static void tick() {
      Minecraft mc = Minecraft.getInstance();
      if (mc.player != null && mc.player.isDeadOrDying()) {   // he died: the music slowly fades away (5 s), nothing new starts
         if (playing != null) {
            playing.fadeOut(DEATH_FADE_TICKS);
            playing = null;
         }

         return;
      }

      if (mc.player == null || mc.level == null) {
         fade();
         return;
      }

      int state = state(mc);
      if (state == 0) {
         if (playing != null && !part.equals("end") && ++quietTicks > GRACE_TICKS) {
            fade();
         }
      } else {
         quietTicks = 0;
         if (state == 5) {
            if (!part.equals("end")) {
               play("end", false);
            }
         } else {
            String loop = state == 4 ? "stagger" : "phase" + state;
            if (playing == null || part.equals("end")) {
               if (!part.equals("end")) {
                  play("start", false);
               } else if (Util.getMillis() - startedAt > 30000L) {   // a new fight after the ending
                  play("start", false);
               }
            } else if (part.equals("start")) {
               if (Util.getMillis() - startedAt >= START_MILLIS || state > 1) {
                  play(loop, true);
               }
            } else if (!part.equals(loop)) {
               play(loop, true);
            }
         }
      }

      if (playing != null) {
         mc.getMusicManager().stopPlaying();
      }
   }
}
