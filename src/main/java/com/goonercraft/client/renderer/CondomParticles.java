package com.goonercraft.client.renderer;

import com.goonercraft.entity.BaseGirlEntity;
import net.minecraft.client.Minecraft;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;

/// CLIENT: particles at the condom of a girl's partner ([BaseGirlEntity#CONDOM_LOOK] / [BaseGirlEntity#CONDOM]):
/// little flames around a fire condom, snowflakes around an ice one; while a plain one burns up in the blaze girl
/// flames and smoke, while it freezes and shatters in the snow girl a burst of snow.
public class CondomParticles {
   @SubscribeEvent
   public void onClientTick(ClientTickEvent.Post event) {
      Minecraft mc = Minecraft.getInstance();
      if (mc.level == null || mc.isPaused()) {
         return;
      }

      for (BaseGirlEntity girl : BaseGirlEntity.getGirlEntityList(true)) {
         if (girl.level() != mc.level || girl.isRemoved()) {
            continue;
         }

         int state = girl.getEntityData().get(BaseGirlEntity.CONDOM);
         if (state < 0 || state == BaseGirlEntity.CONDOM_WARDEN) {
            continue;
         }

         Vec3 offset = girl.getCachedBoneOffset("shaft");
         if (Vec3.ZERO.equals(offset)) {
            continue;
         }

         Vec3 at = girl.position().add(offset);
         String kind = girl.getEntityData().get(BaseGirlEntity.CONDOM_LOOK).split("[|]", -1)[0];
         if (state == BaseGirlEntity.CONDOM_BURNING) {
            this.puff(mc, at, ParticleTypes.FLAME, 2, 0.01);
            this.puff(mc, at, ParticleTypes.SMOKE, 1, 0.02);
         } else if (state == BaseGirlEntity.CONDOM_FREEZING) {
            this.puff(mc, at, ParticleTypes.SNOWFLAKE, 3, 0.04);
         } else if ("fire".equals(kind) && girl.getRandom().nextInt(4) == 0) {
            this.puff(mc, at, ParticleTypes.SMALL_FLAME, 1, 0.005);
         } else if ("ice".equals(kind) && girl.getRandom().nextInt(4) == 0) {
            this.puff(mc, at, ParticleTypes.SNOWFLAKE, 1, 0.01);
         }
      }
   }

   private void puff(Minecraft mc, Vec3 at, ParticleOptions particle, int count, double speed) {
      var random = mc.level.getRandom();
      for (int i = 0; i < count; i++) {
         mc.level.addParticle(particle, at.x + (random.nextDouble() - 0.5) * 0.15, at.y + (random.nextDouble() - 0.5) * 0.15,
            at.z + (random.nextDouble() - 0.5) * 0.15, (random.nextDouble() - 0.5) * speed, random.nextDouble() * speed, (random.nextDouble() - 0.5) * speed);
      }
   }
}
