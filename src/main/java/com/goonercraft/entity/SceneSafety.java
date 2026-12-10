package com.goonercraft.entity;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;

/// No suffocation around scenes (adapted from the 1.21.1 port PooPooWumboDoodyCraft): a girl walks up to the player
/// through walls (no-clip) and scenes put both into furniture, so wall damage is cancelled
///  - for a girl while she is in a scene, on her way into one or gliding with no-clip,
///  - for the player while in a scene and for a few seconds after it - then moved to the nearest free spot beside the
///    scene at the same height (1.12 only lifted, which put the player on the roof), else lifted until the head is clear.
/// Server side, registered on the game bus.
public class SceneSafety {
   /// Ticks after a scene in which the player is still freed from walls.
   static final int AFTER_SCENE_TICKS = 100;
   static final Map<UUID, Long> LAST_SCENE = new HashMap<>();

   @SubscribeEvent
   public void onIncomingDamage(LivingIncomingDamageEvent event) {
      if (!event.getSource().is(DamageTypes.IN_WALL) || event.getEntity().level().isClientSide()) {
         return;
      }

      Entity entity = event.getEntity();
      long now = entity.level().getGameTime();
      if (entity instanceof BaseGirlEntity girl) {
         // only the damage: moving her (as for the player) broke her walk up to the player, she was pulled off her path
         if (girl.noPhysics || girl.getCurrentAction() != Action.NULL || girl.getInteractionPlayerUUID() != null || girl.portWalkingToScene()) {
            event.setCanceled(true);
         }
      } else if (entity instanceof Player player) {
         if (BaseGirlEntity.getActiveSceneInfo(player) != null) {
            LAST_SCENE.put(player.getUUID(), now);
            event.setCanceled(true);
         } else {
            Long last = LAST_SCENE.get(player.getUUID());
            if (last != null && now - last <= AFTER_SCENE_TICKS) {
               event.setCanceled(true);
               free(player);
            }
         }
      }
   }

   /// Moves the entity out of the wall: the nearest free spot beside it at the same height, else up until its feet
   /// and (for a girl) its head are clear.
   static void free(Entity entity) {
      Level level = entity.level();
      Vec3 at = entity.position();
      Vec3 beside = freeSpotBeside(entity, at);
      if (beside != null) {
         entity.teleportTo(beside.x, beside.y, beside.z);
         return;
      }

      while ((!level.getBlockState(BlockPos.containing(at)).isAir()
            || level.getBlockState(BlockPos.containing(at).above()).isSuffocating(level, BlockPos.containing(at).above()))
            && at.y < level.getMaxY()) {
         at = at.add(0.0, 1.0, 0.0);
      }

      entity.teleportTo(at.x, at.y, at.z);
   }

   /// The nearest place within 2 blocks at the same height where the entity fits, standing on something solid.
   static Vec3 freeSpotBeside(Entity entity, Vec3 at) {
      Level level = entity.level();
      Vec3 best = null;
      double bestDistance = Double.MAX_VALUE;
      for (int dx = -2; dx <= 2; dx++) {
         for (int dz = -2; dz <= 2; dz++) {
            if (dx == 0 && dz == 0) {
               continue;
            }

            for (double dy : new double[]{0.0, Math.ceil(at.y) - at.y}) {
               Vec3 spot = new Vec3(Math.floor(at.x) + dx + 0.5, at.y + dy, Math.floor(at.z) + dz + 0.5);
               AABB box = entity.getDimensions(entity.getPose()).makeBoundingBox(spot);
               if (!level.noCollision(entity, box) || level.noCollision(entity, box.move(0.0, -0.5, 0.0).setMaxY(box.minY))) {
                  continue;   // blocked, or nothing to stand on
               }

               double distance = spot.distanceToSqr(at);
               if (distance < bestDistance) {
                  bestDistance = distance;
                  best = spot;
               }
            }
         }
      }

      return best;
   }
}
