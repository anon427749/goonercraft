package com.goonercraft.entity;

import static com.goonercraft.entity.GoblinEntity.*;
import com.goonercraft.client.entity.PortFamilyCClient;
import com.goonercraft.networking.PacketHandler;
import com.goonercraft.networking.SetPlayerMovementPacket;
import com.goonercraft.util.WorldUtils;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.NonNullList;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/// The goblin on a player's shoulder: picked up and held, riding his shoulder, thrown (the throw arc, landing,
/// hitting what she lands on), standing up again, and the hold / throw cooldowns. `self` is the goblin.
final class GoblinThrow {
   private GoblinThrow() {
   }

   static void handleStandUp(GoblinEntity self) {
      if (self.getCurrentAction() == Action.STAND_UP) {
         if (++self.standUpTicks >= 37) {
            self.standUpTicks = 0;
            self.setCurrentAction(Action.NULL);
         }
      }
   }

   static double getThrowRange(GoblinEntity self) {
      return Math.sqrt(800.0);
   }

   static void handleHeldState(GoblinEntity self) {
      if (self.entityDataManager.get(IS_TAMED)) {
         if (self.getInteractionPlayerUUID() == null) {
            if (self.getCurrentAction() == Action.NULL) {
               Player player = self.world.getNearestPlayer(self, 15.0);
               if (player != null && player.distanceTo(self) < 2.0F) {
                  self.handleGoblinOwner(player);
                  self.getNavigator().stop();
               } else {
                  if (self.guardPost == null
                     || self.getDistance(self.guardPost.getX(), self.guardPost.getY(), self.guardPost.getZ()) > getThrowRange(self)
                     || self.guardPostTicks > 100) {
                     int xOffset = (self.getRNG().nextBoolean() ? 1 : -1) * self.getRNG().nextInt(5);
                     int zOffset = (self.getRNG().nextBoolean() ? 1 : -1) * self.getRNG().nextInt(5);
                     int height = WorldUtils.getHeightAt(self.world, self.getPosition().getX() + xOffset, self.getPosition().getZ() + zOffset);
                     self.guardPost = new BlockPos(self.getPosition().getX() + xOffset, height, self.getPosition().getZ() + zOffset);
                     self.guardPostTicks = 0;
                  }

                  if (Math.sqrt(self.guardPost.distSqr(self.getPosition())) > 2.0) {
                     self.getNavigator().moveTo(self.guardPost.getX(), self.guardPost.getY(), self.guardPost.getZ(), 0.3F);
                     self.tickPathVelocity();
                  } else {
                     self.guardPostTicks++;
                  }
               }
            }
         }
      }
   }

   static void handleHoldCooldown(GoblinEntity self) {
      if (self.isQueen) {
         if (self.breedingPlacementTicks != -1) {
            if (++self.breedingPlacementTicks >= 205) {
               self.breedingPlacementTicks = -1;
               UUID uuid = self.getInteractionPlayerUUID();
               if (uuid != null) {
                  Player player = self.world.getPlayerByUUID(uuid);
                  if (player != null) {
                     Vec3 pos = rotateVectorYaw(new Vec3(0.0, 0.15625 - player.getEyeHeight(), -0.8859375), self.throneYaw - 180.0F);
                     pos = pos.add(self.getTargetPosition());
                     player.teleportTo(pos.x, pos.y, pos.z);
                  }
               }
            }
         }
      }
   }

   /**
    * SERVER: ends the breeding — after 100 ticks the queen unbinds the
    * player, releases both guards anchored as AWAIT_PICK_UP (rewards) and
    * restores the player's physics.
    */
   static void handleThrowCooldown(GoblinEntity self) {
      if (self.isQueen) {
         if (self.throwCooldown != -1) {
            if (++self.throwCooldown >= 100) {
               self.throwCooldown = -1;
               UUID uuid = self.getInteractionPlayerUUID();
               if (uuid == null) {
                  self.resetCameraAndPhysics();
               } else {
                  Player player = self.world.getPlayerByUUID(uuid);
                  if (player == null) {
                     self.resetCameraAndPhysics();
                  } else {
                     self.setInteractionPlayerUUID(null);

                     for (GoblinEntity goblin : self.guardGoblins) {
                        goblin.setInteractionPlayerUUID(null);
                     }

                     List positions = GoblinWild.getOrRespawnGuards(self);
                     float yaw = self.throneYaw + 180.0F;
                     Vec3 leftPos = self.thronePos.add(rotateVectorYaw(LEFT_GUARD_RELEASE_OFFSET, yaw));
                     Vec3 rightPos = self.thronePos.add(rotateVectorYaw(RIGHT_GUARD_RELEASE_OFFSET, yaw));
                     Vec3 playerPos = self.thronePos.add(rotateVectorYaw(PLAYER_RELEASE_OFFSET, yaw));
                     GoblinEntity leftGoblin = (GoblinEntity)positions.get(0);
                     GoblinEntity rightGoblin = (GoblinEntity)positions.get(1);
                     leftGoblin.setTargetPosition(leftPos);
                     rightGoblin.setTargetPosition(rightPos);
                     leftGoblin.setYawRotation(0.0F);
                     rightGoblin.setYawRotation(0.0F);
                     leftGoblin.setAnchored(true);
                     rightGoblin.setAnchored(true);
                     leftGoblin.setCurrentAction(Action.AWAIT_PICK_UP);
                     rightGoblin.setCurrentAction(Action.AWAIT_PICK_UP);
                     leftGoblin.setNoGravity(false);
                     rightGoblin.setNoGravity(false);
                     player.setNoGravity(false);
                     leftGoblin.noPhysics = false;
                     rightGoblin.noPhysics = false;
                     player.noPhysics = false;
                     player.setYRot(yaw);
                     player.setXRot(30.0F);
                     player.teleportTo(playerPos.x, playerPos.y, playerPos.z);
                     PacketHandler.networkWrapper.sendTo(new SetPlayerMovementPacket(true), (ServerPlayer)player);
                     self.sendGirlChatMessage(
                        com.goonercraft.entity.GirlVoice.pick(self, "My clan thanks you, knight. One of my guards is your prize. Choose wisely~", "Fine work, knight! Pick a guard, she's yours now. Choose wisely~", "The throne is pleased. Take a guard as your reward. Choose wisely~")
                     );
                  }
               }
            }
         }
      }
   }

   static void handleHeldParticles(GoblinEntity self) {
      if (self.isQueen) {
         if (!self.guardGoblins.isEmpty()) {
            boolean particlesSpawned = false;

            for (GoblinEntity goblin : self.guardGoblins) {
               if (goblin.getDataManager().get(IS_TAMED)) {
                  particlesSpawned = true;
               }
            }

            if (particlesSpawned) {
               self.sendGirlChatMessage(com.goonercraft.entity.GirlVoice.pick(self, "Farewell, my knight. Come back when the throne calls again~", "Off you go, knight. The throne will send for you~", "Farewell. Come back later, I'll be ready again~"));

               for (GoblinEntity goblin : self.guardGoblins) {
                  if (!goblin.getDataManager().get(IS_TAMED)) {
                     goblin.setCurrentAction(Action.VANISH);
                  }
               }

               self.guardGoblins.clear();
               self.setInteractionPlayerUUID(null);
            }
         }
      }
   }

   static void handleHeldThrow(GoblinEntity self) {
      if (self.isQueen) {
         if (self.entityDataManager.get(IS_QUEEN_PREGNANT)) {
            if (self.impregnationTick + 8400L < self.world.getGameTime()) {
               self.entityDataManager.set(IS_QUEEN_PREGNANT, false);
            }
         }
      }
   }

   static void handleThrownLand(GoblinEntity self) {
      if (self.getCurrentAction() == Action.THROWN) {
         if (self.onGround()) {
            int throwTick = self.getThrowTickCount() + 1;
            self.setThrowTickCount(throwTick);
            if (throwTick >= 30) {
               self.setThrowTickCount(0);
               self.setCurrentAction(Action.STAND_UP);
            }
         }
      }
   }

   static AABB createThrowHitbox(GoblinEntity self, Vec3 min, Vec3 max) {
      return new AABB(min.x, min.y, min.z, max.x, max.y, max.z);
   }

   /**
    * SERVER: throws the guards onto the breeding player — after 26 ticks in
    * {@link Action#JUMP_0} the queen repositions (per throne rotation) and
    * starts the breeding intro for herself and both guards; the 205-tick hold
    * cooldown ({@code breedingPlacementTicks}) then positions the player.
    */
   static void handleJumpThrow(GoblinEntity self) {
      if (self.isQueen) {
         if (self.getCurrentAction() == Action.JUMP_0) {
            if (++self.jumpTicks >= 26) {
               self.jumpTicks = 0;
               Vec3 throwPos;
               switch ((int)self.throneYaw) {
                  case -90:
                     throwPos = self.thronePos.add(BREEDING_OFFSET_YAW_NEG90);
                     break;
                  case 90:
                     throwPos = self.thronePos.add(BREEDING_OFFSET_YAW_90);
                     break;
                  case 180:
                     throwPos = self.thronePos.add(THROW_OFFSET_W);
                     break;
                  default:
                     throwPos = self.thronePos.add(BREEDING_OFFSET_YAW_0);
               }

               UUID uuid = self.getInteractionPlayerUUID();
               if (uuid != null) {
                  Player player = self.world.getPlayerByUUID(uuid);
                  if (player != null) {
                     self.setTargetPosition(throwPos);
                     self.setYawRotation(self.throneYaw);
                     self.setCurrentAction(Action.BREEDING_INTRO_0);
                     self.noPhysics = true;
                     self.setNoGravity(true);
                     Vec3 pos = rotateVectorYaw(new Vec3(0.0, 0.44375 - player.getEyeHeight(), -0.7875), self.throneYaw - 180.0F);
                     player.noPhysics = true;
                     player.setNoGravity(true);
                     player.teleportTo(
                        pos.x + throwPos.x, pos.y + throwPos.y, pos.z + throwPos.z
                     );
                     List goblins = GoblinWild.getOrRespawnGuards(self);
                     if (goblins.size() >= 1) {
                        GoblinEntity goblin = (GoblinEntity)goblins.get(0);
                        goblin.setTargetPosition(throwPos);
                        goblin.setYawRotation(self.throneYaw);
                        goblin.setCurrentAction(Action.BREEDING_INTRO_1);
                        goblin.noPhysics = true;
                        goblin.setNoGravity(true);
                     }

                     if (goblins.size() >= 2) {
                        GoblinEntity goblin2 = (GoblinEntity)goblins.get(1);
                        goblin2.setTargetPosition(throwPos);
                        goblin2.setYawRotation(self.throneYaw);
                        goblin2.setCurrentAction(Action.BREEDING_INTRO_2);
                        goblin2.noPhysics = true;
                        goblin2.setNoGravity(true);
                     }

                     self.breedingPlacementTicks = 0;
                  }
               }
            }
         }
      }
   }

   static void handleGravity(GoblinEntity self) {
      if (!self.physicsResetDone) {
         self.noPhysics = false;
         self.setNoGravity(false);
         if (!self.isQueen && !self.entityDataManager.get(IS_TAMED) && !self.entityDataManager.get(QUEEN_ID).equals("") && self.getCurrentAction() == Action.NULL) {
            self.discard();
         }

         self.physicsResetDone = true;
      }
   }

   /**
    * SERVER: throw flight — advances the throw progress; at tick 15 the
    * goblin is launched from the owner's eye with the owner's aim
    * (pitch/yaw), at tick 39 she lands (THROWN) and unbinds owner +
    * interaction player.
    */
   static void updateThrowProgress(GoblinEntity self) {
      GoblinEntity goblin = self;
      int progress = goblin.getThrowProgress();
      if (progress != -1) {
         goblin.setThrowProgress(++progress);
         if (progress == 15) {
            Vec3 pos = getGoblinThrowPos(self);
            float pitch = getGoblinThrowHeight(self);
            float yaw = getGoblinThrowDistance(self);
            self.setPositionAndUpdate(pos.x, pos.y, pos.z);
            Vec3 vec = rotateVectorPitchYaw(new Vec3(0.0, 0.0, 1.5), pitch, yaw);
            self.setDeltaMovement(vec.x, vec.y, vec.z);
            if (!self.world.isClientSide()) {
               self.setYawRotation(yaw);
            }
         }

         self.noPhysics = false;
         self.setNoGravity(false);

         if (progress == 39) {
            self.setThrowProgress(-1);
            self.setCurrentAction(Action.THROWN);
            self.setInteractionPlayerUUID(null);
            self.setOwnerUUID(null);
         }
      }
   }

   static void handleThrowState(GoblinEntity self) {
      if (self.isQueen) {
         if (self.getInteractionPlayerUUID() == null) {
            self.setTargetPosition(self.thronePos);
            self.setYawRotation(self.throneYaw);
            self.setAnchored(true);
            self.setNoGravity(true);
            self.setCurrentAction(Action.SIT);
         }
      }
   }

   @Nullable
   static Integer findThrowTarget(GoblinEntity self, Player player) {
      NonNullList inventory = player.getInventory().getNonEquipmentItems();
      ArrayList validSlots = new ArrayList();

      for (int i = 0; i < inventory.size(); i++) {
         ItemStack stack = (ItemStack)inventory.get(i);
         if (!stack.isEmpty() && GOLD_ITEMS.contains(stack.getItem())) {
            validSlots.add(i);
         }
      }

      return validSlots.isEmpty() ? null : (Integer)validSlots.get(self.getRNG().nextInt(validSlots.size()));
   }

   /// Client only.
   static void handleHoldTick(GoblinEntity self) {
      if (self.paizuriStartTimer != -1) {
         if (++self.paizuriStartTimer == 15) {
            self.paizuriStartTimer = -1;
            self.scenes().start("paizuri");
            PortFamilyCClient.closeScreen();
         }
      }
   }

   static void tickThrownFadeOut(GoblinEntity self) {
      if (!self.entityDataManager.get(IS_TAMED)) {
         if (self.getCurrentAction() == Action.THROWN) {
            if (self.onGround() || self.isInWater()) {
               self.fadeAlpha = (float)(self.fadeAlpha - 0.05);
               if (!(self.fadeAlpha > 0.0F)) {
                  if (!self.world.isClientSide()) {
                     self.setCurrentAction(Action.NULL);
                     self.setInteractionPlayerUUID(null);
                     self.setOwnerUUID(null);
                     self.discard();
                  }
               }
            }
         }
      }
   }

   static void handleShoulderIdle(GoblinEntity self) {
      if (self.getCurrentAction() == Action.SHOULDER_IDLE) {
         UUID uuid = self.getOwnerUUID();
         if (uuid != null) {
            Player player = self.world.getPlayerByUUID(uuid);
            if (player != null) {
               self.setPosition(player.getX(), player.getY(), player.getZ());
               self.noPhysics = true;
               self.setNoGravity(true);
            }
         }
      }
   }

   static void tickRide(GoblinEntity self) {
      self.rideBounceOld = self.rideBounce;
      self.ridePitchOld = self.ridePitch;
      self.rideRollOld = self.rideRoll;
      Player owner = self.getCurrentAction() == Action.SHOULDER_IDLE && self.getOwnerUUID() != null
         ? self.world.getPlayerByUUID(self.getOwnerUUID()) : null;
      float bounceForce = 0.0F;
      float pitchForce = 0.0F;
      float rollForce = 0.0F;
      if (owner != null) {
         Vec3 move = owner.position().subtract(owner.xo, owner.yo, owner.zo);
         Vec3 accel = self.rideLastMove == null ? Vec3.ZERO : move.subtract(self.rideLastMove);
         self.rideLastMove = move;
         float yaw = owner.getYRot();
         float turn = net.minecraft.util.Mth.wrapDegrees(yaw - self.rideLastYaw);
         self.rideLastYaw = yaw;
         double sin = Math.sin(Math.toRadians(yaw));
         double cos = Math.cos(Math.toRadians(yaw));
         double forward = -accel.x * sin + accel.z * cos;
         double side = accel.x * cos + accel.z * sin;
         double speed = Math.sqrt(move.x * move.x + move.z * move.z);
         bounceForce = (float)(-accel.y * 7.0);   // jumping up she sinks into his shoulder, landing too
         if (owner.onGround() && speed > 0.02) {   // his steps: a little hop each
            self.rideStep += speed * 3.2;
            bounceForce -= (float)(Math.max(0.0, Math.sin(self.rideStep)) * speed * 2.5);
         }

         pitchForce = (float)(-forward * 45.0);
         rollForce = (float)(side * 45.0 - Math.max(-12.0F, Math.min(12.0F, turn)) * 0.35F);
      } else {
         self.rideLastMove = null;
      }

      self.rideBounceSpeed += -RIDE_STIFFNESS * self.rideBounce - RIDE_DAMPING * self.rideBounceSpeed + bounceForce;
      self.ridePitchSpeed += -RIDE_STIFFNESS * self.ridePitch - RIDE_DAMPING * self.ridePitchSpeed + pitchForce;
      self.rideRollSpeed += -RIDE_STIFFNESS * self.rideRoll - RIDE_DAMPING * self.rideRollSpeed + rollForce;
      self.rideBounce = Math.max(-5.0F, Math.min(4.0F, self.rideBounce + self.rideBounceSpeed));
      self.ridePitch = Math.max(-25.0F, Math.min(25.0F, self.ridePitch + self.ridePitchSpeed));
      self.rideRoll = Math.max(-25.0F, Math.min(25.0F, self.rideRoll + self.rideRollSpeed));
   }
}
