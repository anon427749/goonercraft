package com.goonercraft.client.particle;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.DragonBreathParticle;
import net.minecraft.world.level.Level;

/// Client only. 1.12 `ParticleDragonBreath` subclass; add it with `Minecraft.getInstance().particleEngine.add(...)`
/// (old `effectRenderer.addEffect`). Uses the vanilla dragon breath sprites ([PortParticleSprites]).
///
/// 1.12 → 26.3: the old `renderParticle` override only replaced the (growing) dragon breath size by the fixed
/// `0.1 * BREATH_SCALE` half size and otherwise drew the default camera-facing quad (texture, colour, lightmap, roll);
/// 26.3's [net.minecraft.client.particle.SingleQuadParticle] draws the same quad, so only [#getQuadSize] is overridden.
/**
 * Dragon-breath particle for the dragon staff's breath effect: a
 * {@link ParticleDragonBreath} whose scale is pinned to the static
 * {@link #BREATH_SCALE} (so callers can tune the breath size globally) and
 * whose quad is rendered with the standard billboard math.
 * <p>
 * CLIENT-side render thread only (vanilla particle system).
 */
public class DragonBreathParticleMod extends DragonBreathParticle {
   public static float BREATH_SCALE = 0.2F;

   public DragonBreathParticleMod(Level world, double x, double y, double z) {
      super((ClientLevel)world, x, y, z, 0.0, 0.0, 0.0, PortParticleSprites.dragonBreath());
   }

   /**
    * Renders the camera-facing quad at the interpolated position with the
    * current particle texture frame (copied from vanilla so the breath scale
    * override stays applied). CLIENT-side render thread.
    */
   @Override
   public float getQuadSize(float partialTicks) {
      return 0.1F * BREATH_SCALE;
   }
}
