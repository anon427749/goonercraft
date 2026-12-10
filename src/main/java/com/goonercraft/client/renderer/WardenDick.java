package com.goonercraft.client.renderer;

import com.goonercraft.client.gui.XrayHud;
import com.goonercraft.entity.BaseGirlEntity;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.world.phys.Vec3;

/// CLIENT: the Warden dick of the player stand-in while he wears a Warden condom in a scene ([BaseGirlEntity#CONDOM]
/// = [BaseGirlEntity#CONDOM_WARDEN]): the Warden's colours, glowing, and bigger - but only out of her. In each
/// stroke it shrinks to his normal size the deeper he goes and swells again as he pulls back, so the scene animations
/// (made for a normal dick) never clip while it still reads as big. How deep he is comes from the distance between
/// her hole and the root of his dick over the last strokes, as the x-ray measures it.
public final class WardenDick {
   /// Size out of her (1 = his normal dick).
   static final float BIG = 1.35F;
   /// The balls' size (1 = his normal ones): big enough to sit under the swollen shaft's base and close it off.
   static final float BALLS_SCALE = 1.7F;
   /// Its colours (drawn on a plain white texture, so these are the colours): the shaft dark slate like the Warden's
   /// body, the head bright cyan like its soul spots, the balls a shade darker than the shaft - all lit full bright,
   /// and pulsing toward cyan with the Warden's heartbeat ([#colour]). Matches the Warden x-ray sheets.
   static final float[] SHAFT = {0.20F, 0.32F, 0.38F};
   static final float[] HEAD = {0.36F, 0.86F, 0.90F};
   static final float[] BALLS = {0.15F, 0.25F, 0.31F};
   static final float[] GLOW = {0.30F, 0.95F, 1.0F};
   static final float HEARTBEAT_SECONDS = 1.4F;
   public static final net.minecraft.resources.Identifier TEXTURE = com.goonercraft.compat.PortIds.of("goonercraft", "textures/entity/warden_dick.png");
   /// Full bright: it glows in the dark.
   public static final int LIGHT = 0xF000F0;

   /// A colour of it now: pulled toward the glow by the heartbeat (a quick beat, then a slow fade; the head most).
   public static float[] colour(float[] base) {
      float t = (System.currentTimeMillis() % (long)(HEARTBEAT_SECONDS * 1000.0F)) / (HEARTBEAT_SECONDS * 1000.0F);
      float beat = (float)Math.exp(-t * 6.0) + 0.5F * (float)Math.exp(-Math.max(0.0F, t - 0.18F) * 8.0) * (t > 0.18F ? 1.0F : 0.0F);
      float amount = Math.min(1.0F, beat) * (base == HEAD ? 0.45F : 0.22F);
      return new float[]{base[0] + (GLOW[0] - base[0]) * amount, base[1] + (GLOW[1] - base[1]) * amount, base[2] + (GLOW[2] - base[2]) * amount};
   }
   /// Seconds of samples that make up a stroke.
   static final double WINDOW = 2.0;
   static final Map<BaseGirlEntity, Track> TRACKS = new WeakHashMap<>();

   private WardenDick() {
   }

   static final class Track {
      double min = Double.MAX_VALUE;
      double max = -Double.MAX_VALUE;
      double since;
      float shown = BIG;
   }

   public static boolean worn(BaseGirlEntity girl) {
      return girl.getEntityData().get(BaseGirlEntity.CONDOM) == BaseGirlEntity.CONDOM_WARDEN;
   }

   /// His dick's size this frame: [#BIG] out of her (or before strokes show), 1 at the deepest point of a stroke.
   public static float scale(BaseGirlEntity girl) {
      Track track = TRACKS.computeIfAbsent(girl, g -> new Track());
      Vec3 hole = XrayHud.boneOffset(girl, XrayHud.HOLES);
      Vec3 root = XrayHud.boneOffset(girl, XrayHud.DICK_ROOTS);
      double now = System.nanoTime() / 1.0E9;
      float target = BIG;
      if (hole != null && root != null) {
         double distance = hole.distanceTo(root);
         if (now - track.since > WINDOW) {   // forget old strokes slowly: start a new window from the current range
            track.min = track.max = distance;
            track.since = now;
         }

         track.min = Math.min(track.min, distance);
         track.max = Math.max(track.max, distance);
         if (track.max - track.min > 0.05) {
            float deep = (float)((track.max - distance) / (track.max - track.min));
            target = BIG - (BIG - 1.0F) * Math.max(0.0F, Math.min(1.0F, deep));
         }
      }

      track.shown += (target - track.shown) * 0.35F;
      return track.shown;
   }
}
