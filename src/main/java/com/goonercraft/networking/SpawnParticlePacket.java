package com.goonercraft.networking;

import com.goonercraft.entity.BaseGirlEntity;
import io.netty.buffer.ByteBuf;
import java.util.UUID;
import com.goonercraft.compat.PortIds;
import java.util.Locale;
import java.util.Map;
import net.minecraft.core.particles.ParticleType;
import net.minecraft.core.particles.SimpleParticleType;
import net.minecraft.core.registries.BuiltInRegistries;
import com.goonercraft.compat.ByteBufUtils;
import com.goonercraft.compat.IMessage;
import com.goonercraft.compat.IMessageHandler;
import com.goonercraft.compat.MessageContext;
import com.goonercraft.compat.Side;

/**
 * <b>Role.</b> SERVER->CLIENT particle burst around a girl (used by scenes and
 * item effects, e.g. heart/heal particles).
 * <p>
 * <b>Handler.</b> CLIENT-side. For the client-side entity matching the UUID,
 * spawns {@code count} particles of the named type around her via
 * {@link BaseGirlEntity#spawnParticlesAround}.
 */
public class SpawnParticlePacket implements IMessage {
   boolean isValid = false;
   UUID girlUUID;
   String particleType;
   int count;

   public SpawnParticlePacket() {
   }

   public SpawnParticlePacket(UUID girlUUID, String particleType) {
      this.girlUUID = girlUUID;
      this.particleType = particleType;
      this.count = 1;
   }

   public SpawnParticlePacket(UUID girlUUID, String particleType, int count) {
      this.girlUUID = girlUUID;
      this.particleType = particleType;
      this.count = count;
   }

   public void fromBytes(ByteBuf buf) {
      this.girlUUID = UUID.fromString(ByteBufUtils.readUTF8String(buf));
      this.particleType = ByteBufUtils.readUTF8String(buf);
      this.count = buf.readInt();
      this.isValid = true;
   }

   public void toBytes(ByteBuf buf) {
      ByteBufUtils.writeUTF8String(buf, this.girlUUID.toString());
      ByteBufUtils.writeUTF8String(buf, this.particleType);
      buf.writeInt(this.count);
   }

   public static class Handler implements IMessageHandler<SpawnParticlePacket, IMessage> {
      /// 1.12 particle names whose 26.3 registry path differs.
      static final Map<String, String> PORT_LEGACY_PARTICLE_NAMES = Map.ofEntries(
         Map.entry("explode", "poof"),
         Map.entry("largeexplode", "explosion"),
         Map.entry("hugeexplosion", "explosion_emitter"),
         Map.entry("fireworksspark", "firework"),
         Map.entry("wake", "fishing"),
         Map.entry("suspended", "underwater"),
         Map.entry("magiccrit", "enchanted_hit"),
         Map.entry("largesmoke", "large_smoke"),
         Map.entry("witchmagic", "witch"),
         Map.entry("dripwater", "dripping_water"),
         Map.entry("driplava", "dripping_lava"),
         Map.entry("angryvillager", "angry_villager"),
         Map.entry("happyvillager", "happy_villager"),
         Map.entry("townaura", "mycelium"),
         Map.entry("enchantmenttable", "enchant"),
         Map.entry("snowballpoof", "item_snowball"),
         Map.entry("slime", "item_slime"),
         Map.entry("droplet", "rain"),
         Map.entry("mobappearance", "elder_guardian"),
         Map.entry("endrod", "end_rod"),
         Map.entry("damageindicator", "damage_indicator"),
         Map.entry("sweepattack", "sweep_attack"),
         Map.entry("totem", "totem_of_undying")
      );

      /// Old `EnumParticleTypes.getByName(name)`: accepts a 26.3 particle id ("heart", "minecraft:heart") or a 1.12
      /// particle name. Returns null (like 1.12) when there is no matching parameterless particle.
      static SimpleParticleType portParticleByName(String name) {
         if (name == null) {
            return null;
         }

         String key = name.toLowerCase(Locale.ROOT);
         key = PORT_LEGACY_PARTICLE_NAMES.getOrDefault(key, key);
         try {
            ParticleType<?> type = BuiltInRegistries.PARTICLE_TYPE.getValue(PortIds.of(key));
            return type instanceof SimpleParticleType simple ? simple : null;
         } catch (RuntimeException exception) {
            return null;
         }
      }

      public IMessage onMessage(SpawnParticlePacket packet, MessageContext ctx) {
         if (packet.isValid && ctx.side.equals(Side.CLIENT)) {
            for (BaseGirlEntity girl : BaseGirlEntity.girlList(packet.girlUUID)) {
               if (girl.level().isClientSide()) {
                  for (int i = 0; i < packet.count; i++) {
                     BaseGirlEntity.spawnParticlesAround(portParticleByName(packet.particleType), girl);
                  }
                  break;
               }
            }

            return null;
         } else {
            System.out.println("received an invalid message @SpawnParticle :(");
            return null;
         }
      }

   }
}
