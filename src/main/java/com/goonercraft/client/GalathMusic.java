package com.goonercraft.client;

import com.goonercraft.entity.BaseGirlEntity;
import com.goonercraft.entity.GalathEntity;
import javax.annotation.Nullable;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.util.Util;

/// CLIENT: Galath's boss music. When a wild Galath turns on the local player her start plays once, then the fight loop until she
/// is beaten (the ending plays) or the fight is over (it fades). It follows the Music slider, and the game's own music waits.
public final class GalathMusic {
   private static final long INTRO_MILLIS = 20210L;
   private static final int GRACE_TICKS = 200;
   private static final int DEATH_FADE_TICKS = 100;
   private static final int FADE_TICKS = 40;
   @Nullable
   private static Track playing;
   private static long introStart;
   private static int quietTicks;
   private static boolean inIntro;
   private static boolean finished;

   private GalathMusic() {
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
      playing = new Track(name, loop);
      Minecraft.getInstance().getSoundManager().play(playing);
   }

   private static void fade() {
      if (playing != null) {
         playing.fadeOut();
         playing = null;
      }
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
         inIntro = false;
         finished = false;
         return;
      }

      GalathEntity boss = null;
      for (BaseGirlEntity girl : BaseGirlEntity.getGirlEntityList(true)) {
         if (girl instanceof GalathEntity galath && girl.level().isClientSide() && !galath.hasMaster() && !galath.isRemoved()
            && (galath.getTargetEntity() == mc.player || mc.player.getUUID().equals(galath.getInteractionPlayerUUID()))) {
            boss = galath;
            break;
         }
      }

      if (boss != null && boss.getDataManager().get(GalathEntity.DEFEATED)) {
         if (playing != null && !finished) {   // beaten: the ending, once
            fade();
            finished = true;
            inIntro = false;
            play("music.galath_end", false);
         }

         return;
      }

      if (boss != null) {
         quietTicks = 0;
         finished = false;
         if (playing == null) {
            play("music.galath_start", false);
            introStart = Util.getMillis();
            inIntro = true;
         } else if (inIntro && Util.getMillis() - introStart >= INTRO_MILLIS) {
            inIntro = false;
            play("music.galath_loop", true);
         }
      } else if (playing != null && ++quietTicks > GRACE_TICKS) {
         fade();
         inIntro = false;
         finished = false;
      }

      if (playing != null) {
         mc.getMusicManager().stopPlaying();
      }
   }
}
