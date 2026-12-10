package com.goonercraft.entity;

import static com.goonercraft.entity.GoblinEntity.*;
import com.goonercraft.client.entity.PortFamilyCClient;
import java.util.List;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.ai.navigation.PathNavigation;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.pathfinder.Node;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/// The wild goblin: stealing gold and running off with it (giving it back), and the queen's throne room (her
/// guards, catching a player who walks in, the timer before her scene). `self` is the goblin.
final class GoblinWild {
   private GoblinWild() {
   }

   /**
    * SERVER: queen breeding — scans the throne zone in front of the queen
    * (per throne rotation) for a grounded player; when found (and not
    * pregnant) locks them in and starts the breeding intro
    * ({@link Action#JUMP_0}, guards get JUMP_1/JUMP_2).
    */
   static void catchPlayerInThroneZone(GoblinEntity self) {
      if (self.isQueen) {
         if (self.getInteractionPlayerUUID() == null) {
            Vec3 basePos = null;
            switch ((int)self.throneYaw) {
               case -90:
                  basePos = THRONE_OFFSET_YAW_NEG90;
                  break;
               case 0:
                  basePos = THRONE_OFFSET_YAW_0;
                  break;
               case 90:
                  basePos = THROW_OFFSET_U;
                  break;
               case 180:
                  basePos = THRONE_OFFSET_YAW_180;
            }

            if (basePos != null) {
               Vec3 offset = self.thronePos.subtract(0.5, 0.0, 0.5).subtract(basePos);
               AABB aabb = GoblinThrow.createThrowHitbox(self, offset, offset.add(LAIR_SIZE.getX(), LAIR_SIZE.getY(), LAIR_SIZE.getZ()));
               List players = self.world.getEntitiesOfClass(Player.class, aabb);
               if (!players.isEmpty()) {
                  Player player = (Player)players.get(0);
                  if (player.onGround()) {
                     if (self.entityDataManager.get(IS_QUEEN_PREGNANT)) {
                        if (self.lastPregnantNoticeTick + 1200L < self.world.getGameTime()) {
                           player.sendOverlayMessage(Component.literal("The queen is still pregnant. Come back later."));
                           self.lastPregnantNoticeTick = self.world.getGameTime();
                        }
                     } else {
                        self.startBreeding(player);
                     }
                  }
               }
            }
         }
      }
   }

   /**
    * SERVER: returns the queen's two guard goblins, respawning them (same
    * model part, her girl id as queen key) when fewer than two exist.
    */
   static List<GoblinEntity> getOrRespawnGuards(GoblinEntity self) {
      if (self.guardGoblins.size() > 1) {
         return self.guardGoblins;
      }

      for (GoblinEntity goblin : self.guardGoblins) {
         goblin.discard();
      }

      self.guardGoblins.clear();
      GoblinEntity goblin = new GoblinEntity(self.world, self.getGirlId().toString(), self.getModelPartIndex());
      goblin.setPosition(self.getX(), self.getY(), self.getZ());
      self.world.addFreshEntity(goblin);
      self.guardGoblins.add(goblin);
      GoblinEntity goblin2 = new GoblinEntity(self.world, self.getGirlId().toString(), self.getModelPartIndex());
      goblin2.setPosition(self.getX(), self.getY(), self.getZ());
      self.world.addFreshEntity(goblin2);
      self.guardGoblins.add(goblin2);
      return self.guardGoblins;
   }

   static void fleeFromNearestPlayer(GoblinEntity self) {
      if (self.onGround()) {
         if (self.getCurrentAction() == Action.RUN) {
            Player player = self.world.getNearestPlayer(self, 100.0);
            if (player != null) {
               double distance = 20.0;

               while (!(distance <= 0.0)) {
                  Vec3 delta = self.getPositionVector().subtract(player.position());
                  Vec3 absDelta = new Vec3(Math.abs(delta.x), Math.abs(delta.y), Math.abs(delta.z));
                  double xWeight = absDelta.x / (absDelta.x + absDelta.z);
                  double zWeight = absDelta.z / (absDelta.x + absDelta.z);
                  Vec3 targetPos = self.getPositionVector()
                     .add(new Vec3((delta.x > 0.0 ? 1 : -1) * xWeight * distance, 0.0, (delta.z > 0.0 ? 1 : -1) * zWeight * distance));
                  PathNavigation navigator = self.getNavigator();
                  navigator.stop();
                  boolean moved = navigator.moveTo(targetPos.x, targetPos.y, targetPos.z, 0.825F);
                  distance--;
                  if (moved) {
                     return;
                  }
               }
            }
         }
      }
   }

   static boolean hasValidPath(GoblinEntity self) {
      PathNavigation navigator = self.getNavigator();
      Path path = navigator.getPath();
      if (path == null) {
         return true;
      } else {
         int currentIndex = path.getNextNodeIndex();
         int length = path.getNodeCount();
         if (length != currentIndex && length - 1 != currentIndex) {
            Node currentPoint = path.getNode(currentIndex);
            Node nextPoint = path.getNode(currentIndex + 1);
            return nextPoint.y - currentPoint.y == 1;
         } else {
            return true;
         }
      }
   }

   /**
    * SERVER: the queen's gold-steal cycle — every 32000 ticks while sitting
    * and unowned she spawns a RUN goblin that grabs a random gold item from
    * the nearest grounded player's inventory and brings it home.
    */
   static void tickGoldTheft(GoblinEntity self) {
      if (self.isQueen) {
         if (!self.entityDataManager.get(IS_TAMED)) {
            if (!self.entityDataManager.get(IS_QUEEN_PREGNANT)) {
               if (self.getCurrentAction() == Action.SIT) {
                  if (++self.robTicks >= 32000) {
                     Player player = self.world.getNearestPlayer(self, 3000.0);
                     if (player != null) {
                        if (player.onGround()) {
                           // old `isAirBorne`
                           if (!player.needsSync) {
                              Integer slotIndex = GoblinThrow.findThrowTarget(self, player);
                              if (slotIndex != null) {
                                 Vec3 playerPos = player.position();
                                 Vec3 selfPos = self.getPositionVector();
                                 Vec3 delta = playerPos.subtract(selfPos);
                                 double dist = Math.sqrt(delta.x * delta.x + delta.z * delta.z);
                                 if (!(dist > 100.0)) {
                                    ItemStack stolenStack = player.getInventory().getItem(slotIndex).copy();
                                    GoblinEntity goblin = new GoblinEntity(self.world, self.getGirlId().toString(), self.getModelPartIndex());
                                    Vec3 offset = rotateVectorYaw(new Vec3(0.0, 0.0, -0.2F), player.yHeadRot);
                                    goblin.setPosition(player.getX() + offset.x, player.getY(), player.getZ() + offset.z);
                                    goblin.setCurrentAction(Action.RUN);
                                    self.world.addFreshEntity(goblin);
                                    goblin.entityDataManager.set(STOLEN_ITEM, stolenStack);
                                    player.sendSystemMessage(
                                       Component.literal(String.format("<%s> " + com.goonercraft.entity.GirlVoice.pick(goblin, "Hehe~ your %s is mine now!", "Finders keepers! Thanks for the %s~", "Ooh, a %s! Mine now, hehe~"), goblin.getDisplayNameText(), stolenStack.getHoverName().getString()))
                                    );
                                    player.getInventory().removeItemNoUpdate(slotIndex);
                                    self.robTicks = 0;
                                 }
                              }
                           }
                        }
                     }
                  }
               }
            }
         }
      }
   }

   /// Client only.
   static void tickNelsonStartTimer(GoblinEntity self) {
      if (self.nelsonStartTimer != -1) {
         if (++self.nelsonStartTimer == 15) {
            self.nelsonStartTimer = -1;
            self.scenes().start("nelson");
            PortFamilyCClient.closeScreen();
            PortFamilyCClient.setThirdPersonView(2);
         }
      }
   }

   /**
    * SERVER: returns the stolen item stack to the interaction player's
    * inventory and clears the stolen-item key.
    */
   static void returnStolenItem(GoblinEntity self) {
      ItemStack heldItem = self.entityDataManager.get(STOLEN_ITEM);
      if (!heldItem.isEmpty()) {
         Player player = self.interactionPlayer();
         if (player != null) {
            player.getInventory().add(heldItem.copy());
            self.entityDataManager.set(STOLEN_ITEM, ItemStack.EMPTY);
         }
      }
   }
}
