package com.goonercraft.client.particle;

import com.goonercraft.Main;
import javax.annotation.Nullable;
import net.minecraft.client.particle.DragonBreathParticle;
import net.minecraft.client.particle.SpriteSet;
import net.minecraft.core.particles.ParticleTypes;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterParticleProvidersEvent;

/// Client only. 26.3 particles need the [SpriteSet] of their particle type, which vanilla does not expose; the vanilla
/// dragon breath provider is registered again (same provider class, so vanilla behaviour is unchanged) to capture its
/// sprite set for [DragonBreathParticleMod], which 1.12 created directly with `new`.
@EventBusSubscriber(modid = Main.MODID, value = Dist.CLIENT)
public final class PortParticleSprites {
   @Nullable
   private static SpriteSet dragonBreath;

   private PortParticleSprites() {
   }

   @SubscribeEvent
   public static void portRegisterProviders(RegisterParticleProvidersEvent event) {
      event.registerSpriteSet(com.goonercraft.PortRegistries.HORNY_PARTICLE.get(), net.minecraft.client.particle.HeartParticle.Provider::new);
      event.registerSpriteSet(ParticleTypes.DRAGON_BREATH, sprites -> {
         dragonBreath = sprites;
         return new DragonBreathParticle.Provider(sprites);
      });
   }

   /// The sprites of `minecraft:dragon_breath`.
   public static SpriteSet dragonBreath() {
      if (dragonBreath == null) {
         throw new IllegalStateException("Dragon breath sprites are not registered yet");
      }

      return dragonBreath;
   }
}
