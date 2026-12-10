package com.goonercraft.client.item;

import com.goonercraft.client.particle.DragonBreathParticleMod;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.Level;

/// Client-only half of [GalathCoinItem] (was its nested `PortClient`): a dedicated server never loads it.
public final class GalathCoinClient {
   private GalathCoinClient() {
   }

   /// Old `DragonBreathParticleMod.BREATH_SCALE = scale; effectRenderer.addEffect(new DragonBreathParticleMod(world, x, y, z))`.
   public static void portAddBreath(Level world, double x, double y, double z, float scale) {
      DragonBreathParticleMod.BREATH_SCALE = scale;
      Minecraft.getInstance().particleEngine.add(new DragonBreathParticleMod(world, x, y, z));
   }

   /// Old `Minecraft.getMinecraft().player.getPersistentID().equals(uuid)`.
   public static boolean portIsLocalPlayer(UUID uuid) {
      return Minecraft.getInstance().player != null && Minecraft.getInstance().player.getUUID().equals(uuid);
   }

   /// Old `Minecraft.getMinecraft().player.getEntityData()`.
   public static CompoundTag portLocalData() {
      return Minecraft.getInstance().player == null ? new CompoundTag() : Minecraft.getInstance().player.getPersistentData();
   }
}
