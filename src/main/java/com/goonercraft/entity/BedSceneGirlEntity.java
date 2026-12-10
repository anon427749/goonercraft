package com.goonercraft.entity;

import com.goonercraft.scene.SceneDefinition;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/// A data-scene character whose bed scenes (`"bed": true`, a doggy started from Jenny's) play on a real bed: she walks
/// to the nearest one first and starts at its free side, like Jenny; without a bed she says `<dialogue>nobed`.
/// Elliot and Amber.
public abstract class BedSceneGirlEntity extends DataSceneGirlEntity {
   /// Ticks she walks to a bed before she climbs on it wherever she got to (like Jenny).
   static final int BED_WALK_TICKS = 200;
   /// How fast she walks there (a brisk walk, not a stroll).
   static final double WALK_SPEED = 0.55;
   /// Jenny's four bed sides: her facing, where she stands (from the bed block) and the block that must be free.
   static final int[] BED_YAWS = {0, 180, -90, 90};
   static final Vec3[][] BED_SIDES = {
      {new Vec3(0.5, 0.0, -0.5), new Vec3(0.0, 0.0, -1.0)},
      {new Vec3(0.5, 0.0, 1.5), new Vec3(0.0, 0.0, 1.0)},
      {new Vec3(-0.5, 0.0, 0.5), new Vec3(-1.0, 0.0, 0.0)},
      {new Vec3(1.5, 0.0, 0.5), new Vec3(1.0, 0.0, 0.0)}
   };

   /// SERVER: the bed side she walks to for a bed scene (null: none), her facing there and the ticks walked.
   Vec3 bedSpot;
   float bedYaw;
   int bedTicks;
   /// CLIENT: the scene step last seen (`<scene>/<step>`), for [#onClientStep].
   String lastStepKey;

   protected BedSceneGirlEntity(EntityType<? extends BedSceneGirlEntity> type, Level world) {
      super(type, world);
   }

   @Override
   protected boolean readyForScene(SceneDefinition scene, ServerPlayer partner) {
      if (!scene.bed) {
         return true;
      }

      if (this.bedSpot == null) {
         if (!this.findBedSide()) {
            partner.sendSystemMessage(Component.translatable(scene.dialogue + "nobed"));
            this.getEntityData().set(GIRL_HAND_STATES, "");
            this.setInteractionPlayerUUID(null);
            // his menu pick locked him for the scene: no scene, so free him again (he was stuck in place)
            com.goonercraft.networking.PacketHandler.networkWrapper.sendTo(new com.goonercraft.networking.SetPlayerMovementPacket(true), partner);
            return false;
         }

         this.bedTicks = 0;
         this.getNavigation().moveTo(this.bedSpot.x, this.bedSpot.y, this.bedSpot.z, WALK_SPEED);
         if (scene.walkWait != null) {   // like Jenny: he is free while she goes to the bed, and comes to her when he wants
            com.goonercraft.networking.PacketHandler.networkWrapper.sendTo(new com.goonercraft.networking.SetPlayerMovementPacket(true), partner);
         }
      }

      if (this.position().distanceTo(this.bedSpot) > 0.6 && this.bedTicks++ < BED_WALK_TICKS) {
         if (this.bedTicks % 20 == 0 || this.getNavigation().isDone()) {   // re-path often: she doesn't get stuck on a corner
            this.getNavigation().moveTo(this.bedSpot.x, this.bedSpot.y, this.bedSpot.z, WALK_SPEED);
         }

         return false;
      }

      this.teleportTo(this.bedSpot.x, this.bedSpot.y, this.bedSpot.z);
      return true;
   }

   @Override
   protected float sceneYaw(SceneDefinition scene, Player partner) {
      if (this.bedSpot == null) {
         return super.sceneYaw(scene, partner);
      }

      this.bedSpot = null;
      return this.bedYaw;
   }

   /// The free side of the nearest bed closest to her (Jenny's table): [#bedSpot] and [#bedYaw]. False without one.
   boolean findBedSide() {
      BlockPos bed = this.getNearestBed(this.blockPosition());
      if (bed == null) {
         return false;
      }

      Vec3 corner = new Vec3(bed.getX(), bed.getY(), bed.getZ());
      int best = -1;
      for (int i = 0; i < BED_SIDES.length; i++) {
         Vec3 free = corner.add(BED_SIDES[i][1]);
         if (this.level().getBlockState(BlockPos.containing(free.x, free.y, free.z)).isAir()
            && (best < 0 || this.position().distanceToSqr(corner.add(BED_SIDES[i][0])) < this.position().distanceToSqr(corner.add(BED_SIDES[best][0])))) {
            best = i;
         }
      }

      if (best < 0) {
         return false;
      }

      this.bedSpot = corner.add(BED_SIDES[best][0]);
      this.bedYaw = BED_YAWS[best];
      return true;
   }

   /// SERVER: walking to the bed for her partner (her menu is shut for the others meanwhile).
   @Override
   public boolean portWalkingToScene() {
      return this.bedSpot != null || super.portWalkingToScene();
   }

   /// CLIENT: her scene went into `step` (the step's own effects: her finish with his, Amber's facial).
   protected void onClientStep(SceneDefinition scene, SceneDefinition.Step step) {
   }

   @Override
   public void onUpdate() {
      super.onUpdate();
      if (this.level().isClientSide()) {
         SceneDefinition scene = this.scene();
         SceneDefinition.Step step = this.step();
         String key = scene == null || step == null ? null : scene.id + "/" + step.name;
         if (key != null && !key.equals(this.lastStepKey)) {
            this.onClientStep(scene, step);
         }

         this.lastStepKey = key;
      }

      if (!this.level().isClientSide() && this.bedSpot != null && this.getEntityData().get(GIRL_HAND_STATES).isEmpty()) {
         this.bedSpot = null;   // the scene she walked to the bed for was given up
      }
   }
}
