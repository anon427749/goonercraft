package com.goonercraft.client.entity;

import com.goonercraft.entity.AmalythEntity;
import java.util.Locale;
import javax.annotation.Nullable;
import net.minecraft.client.Minecraft;
import net.minecraft.world.phys.Vec3;

/// CLIENT: riding Amalyth, her blink is aimed: hold the use button and a ghost of her shows where she will land
/// (client.renderer.AmalythVfx draws it), let go and she blinks there (AmalythEntity#rideBlink checks the spot again).
public final class AmalythBlinkAim {
   private static boolean aiming;

   private AmalythBlinkAim() {
   }

   /// The use button went down (or repeats while held) on her back.
   public static void press() {
      aiming = true;
   }

   /// The Amalyth the local player is aiming a blink with, else null.
   @Nullable
   public static AmalythEntity aimingWith() {
      Minecraft mc = Minecraft.getInstance();
      return aiming && mc.player != null && mc.player.getVehicle() instanceof AmalythEntity amalyth ? amalyth : null;
   }

   /// Where the ghost goes right now (null: no room, or her blink is cooling down).
   @Nullable
   public static Vec3 target(AmalythEntity amalyth, float partial) {
      Minecraft mc = Minecraft.getInstance();
      if (mc.player == null || AmalythEntity.hudBlink(amalyth.getEntityData().get(AmalythEntity.RIDE_HUD)) > 0.0F) {
         return null;
      }

      return AmalythEntity.blinkSpot(amalyth, mc.player.getViewVector(partial));
   }

   /// Every client tick: the button let go ends the aim and sends the blink to the ghost's spot.
   public static void tick() {
      Minecraft mc = Minecraft.getInstance();
      if (!aiming) {
         return;
      }

      if (mc.player == null || !(mc.player.getVehicle() instanceof AmalythEntity amalyth)) {
         aiming = false;
         return;
      }

      if (mc.options.keyUse.isDown()) {
         return;
      }

      aiming = false;
      Vec3 to = target(amalyth, 1.0F);
      amalyth.rideCommand(to == null ? "#blink" : String.format(Locale.ROOT, "#blink %.3f %.3f %.3f", to.x, to.y, to.z));
   }
}
