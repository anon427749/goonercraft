package com.goonercraft.client.gui;

/// CLIENT: the numbers of the edging meter ([EdgeMeter], [HornyMeterHud]) in one place. Rates are meter per second
/// (the meter runs 0..1). With these an untouched meter empties in 24 s, a slow scene loop alone loses a little (it
/// can't get him there), and holding Shift gains about 0.09 per second: about 10 s from empty to the red zone, then the
/// player keeps it there by letting go and pressing again. Masturbating fills faster: about 8 s with Shift, a slow
/// stroke climbs too (about 25 s).
public final class EdgeTuning {
   /// The constant drain: a full meter empties in 24 s.
   public static final double DRAIN = 1.0 / 24.0;
   /// A slow scene loop: slower than the drain.
   public static final double SLOW_FILL = 0.035;
   /// The fast loop (Shift held, a step reached through `shift`, a step named `fast`): clearly faster than the drain.
   public static final double FAST_FILL = 0.13;
   /// Masturbating: slow strokes, fast strokes (Shift).
   public static final double SOLO_SLOW_FILL = 0.08;
   public static final double SOLO_FAST_FILL = 0.15;
   /// Where the red zone starts (the top 14 % of the shaft).
   public static final double RED_ZONE = 0.86;
   /// A dip below the red zone this short (ticks) still counts as on the edge (the meter saws between thrusts).
   public static final int RED_GRACE_TICKS = 15;
   /// The gain comes in pulses on the scene's thrust markers (or his strokes); without one for this many ticks it
   /// flows in continuously (scenes without such markers).
   public static final int PULSE_TIMEOUT_TICKS = 30;
   /// At most this many seconds of gain wait for the next thrust.
   public static final double MAX_HELD_SECONDS = 2.0;
   /// In the red zone: a wet splash at the contact point every this many ticks, her moan at most every this many.
   public static final int SPLASH_TICKS = 6;
   public static final int MOAN_TICKS = 50;
   /// After going over the top: how long the finish is asked for before giving up (the step can't finish) and
   /// dropping back to the red zone's edge.
   public static final int FINISH_RETRY_TICKS = 60;
   /// Masturbating: the aim window between going over and the first spurt (ticks), the arc and spread of the spurts.
   public static final int AIM_TICKS = 20;
   public static final double SPREAD_DEGREES = 2.5;
   /// The first spurt's speed (blocks per tick) aimed at the crosshair; the later ones are weaker.
   public static final double AIM_SPEED = 0.46;

   private EdgeTuning() {
   }
}
