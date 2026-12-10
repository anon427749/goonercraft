package com.goonercraft.entity;

import com.goonercraft.entity.ai.WatchClosestGirlGoal;
import com.goonercraft.scene.SceneDefinition;
import com.goonercraft.util.SoundHandler;
import java.util.UUID;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.goal.WaterAvoidingRandomStrollGoal;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;

/// Elliot, Ellie's brother (ROADMAP 12): a femboy on Jenny's rig, from A2's Elliot skins (voice by JeeJoLeeL;
/// tools/elliot_import.py). He wears his base outfit; the Hooters waiter and the cat pajamas are skin packs
/// for the skins folder like any girl's. His scenes are scene files (`data/goonercraft/scenes/elliot/`):
/// a blowjob, Hardcore Anal (the packs' own name for Jenny's boobjob slot) and doggy as anal, on a bed (BedSceneGirlEntity).
/// He lives in a cottage in the Dappled Forest (worldgen.ConfigWorldGenHandler).
/// Name, animation group and prices: `data/goonercraft/characters/elliot.json`.
public class ElliotEntity extends BedSceneGirlEntity {
   /// His look: 0 the base outfit, 1 Hooters, 2 pajamas (-1: not rolled yet). Model files: client.model.ElliotModel.
   public static final EntityDataAccessor<Integer> LOOK = SynchedEntityData.defineId(ElliotEntity.class, EntityDataSerializers.INT);
   public static final String[] LOOKS = {"elliot"};   // his Hooters and Pajama outfits are skin packs now

   public ElliotEntity(EntityType<? extends ElliotEntity> type, Level world) {
      super(type, world);
      this.setSize(0.49F, 1.95F);
   }

   public ElliotEntity(Level world) {
      this(com.goonercraft.girl.GirlTypes.ELLIOT.get(), world);
   }

   public static AttributeSupplier.Builder createAttributes() {
      return BaseGirlEntity.createAttributes();
   }

   @Override
   protected void entityInit() {
      super.entityInit();
      this.entityDataManager.register(LOOK, -1);
   }

   @Override
   protected void initEntityAI() {
      this.tasks.addTask(5, new WaterAvoidingRandomStrollGoal(this, 0.35));
      this.tasks.addTask(6, new WatchClosestGirlGoal(this, Player.class, 4.0F, 1.0F));
   }

   /// His animation file is `elliot` (character file); also before the client has the character files.
   @Override
   protected String animationGroup() {
      return this.character() != null ? super.animationGroup() : com.goonercraft.girl.GirlTypes.ELLIOT.assetFolder;
   }

   /// His look (0 to 2; the base outfit until one is rolled).
   public int look() {
      int look = this.entityDataManager.get(LOOK);
      return look >= 0 && look < LOOKS.length ? look : 0;
   }

   public void setLook(int look) {
      this.entityDataManager.set(LOOK, Math.floorMod(look, LOOKS.length));
   }

   /// Port screenshots: one look per shot (`variant=elliot|hooters|pajama`).
   public void portVariant(String variant) {
      for (int i = 0; i < LOOKS.length; i++) {
         if (LOOKS[i].equals(variant)) {
            this.setLook(i);
         }
      }
   }

   /// Idle now and then: a soft breath or a hum (nothing during scenes: their markers voice him).
   @Override
   protected SoundEvent getAmbientSound() {
      if (this.getCurrentAction() != Action.NULL || this.random.nextInt(4) != 0) {
         return null;
      }

      return SoundHandler.randomSound(this.random.nextInt(3) == 0 ? SoundHandler.GIRLS_ELLIOT_MMM : SoundHandler.GIRLS_ELLIOT_LIGHTBREATHING);
   }

   @Override
   public void onUpdate() {
      super.onUpdate();
      if (this.level().isClientSide()) {
         return;
      }

      if (this.entityDataManager.get(LOOK) != 0) {   // always his own look (an old save may have rolled another)
         this.setLook(0);
      }
   }

   /// His dick (`Pau`/`caule`/`cabea`: his rig's dick, the tip is `cabea`).
   @Override
   public String[] dickBones() {
      return new String[]{"cabea", "caule"};
   }

   /// He comes with you: when you finish (any scene of his goes to its `cum` step, his blowjob too: he is hard
   /// while he sucks you), his own dick spurts too.
   @Override
   protected void onClientStep(SceneDefinition scene, SceneDefinition.Step step) {
      if ("cum".equals(step.name) && step.action != com.goonercraft.entity.Action.SOLO_CUM) {   // (his solo: the scene's own `soloSquirt` markers)
         com.goonercraft.client.fluid.GirlCum.fromDick(this, 5);   // out of his dick as drawn (his rig scales it)
      }
   }

   /// A thank-you after a scene: a giggle, and now and then something from his sister's woods (sweet berries, a
   /// pumpkin pie).
   @Override
   protected void onSceneEnded(SceneDefinition scene, UUID partner) {
      if (this.level() instanceof ServerLevel level) {
         this.playSound(SoundHandler.randomSound(SoundHandler.GIRLS_ELLIOT_GIGGLE), 0.8F, 1.0F);
         if (this.random.nextInt(3) == 0) {
            this.spawnAtLocation(level, new ItemStack(this.random.nextBoolean() ? Items.SWEET_BERRIES : Items.PUMPKIN_PIE, 1 + this.random.nextInt(3)));
         }
      }
   }

   @Override
   public void writeEntityToNBT(ValueOutput nbt) {
      super.writeEntityToNBT(nbt);
      nbt.putInt("goonercraft:elliotLook", this.entityDataManager.get(LOOK));
   }

   @Override
   public void readEntityFromNBT(ValueInput nbt) {
      super.readEntityFromNBT(nbt);
      this.entityDataManager.set(LOOK, nbt.getIntOr("goonercraft:elliotLook", -1));
   }
}
