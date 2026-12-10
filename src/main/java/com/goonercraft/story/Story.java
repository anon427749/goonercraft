package com.goonercraft.story;

import com.goonercraft.Main;
import com.goonercraft.entity.BaseGirlEntity;
import com.goonercraft.item.LewdHeartItem;
import com.goonercraft.progress.PlayerProgress;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.monster.Blaze;
import net.minecraft.world.entity.monster.Enderman;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.Heightmap;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.entity.EntityTravelToDimensionEvent;
import net.neoforged.neoforge.event.entity.living.FinalizeSpawnEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent.PlayerLoggedInEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent.RightClickBlock;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent.RightClickItem;
import net.neoforged.neoforge.event.level.BlockEvent.PortalSpawnEvent;

/// The main line of STORY.md, in the game: per-player story flags, the LewdHearts, the portal seal, the blind eyes,
/// the gone blazes and endermen, and Jenny's house beside a new world's spawn.
///
/// Flags (`story:<flag>` in [PlayerProgress]): `seal_broken` (he lit a Nether portal with the Ember Lighter),
/// `galath_bound`, `eyes_awakened` (Galath opened his eyes of ender), `amalyth_bound` (the game is beaten). Dialogue sets
/// and checks them too (effect `story`, conditions `story` / `not_story`).
///
/// Chapter 1: Jenny sends him to Ellie, Ellie to her friend Amber or her brother Elliot, Amber to Luna (the cat
/// pirate), Elliot to Allie (the lamp in the desert); Bia is on the side. No Nether portal lights for him and none takes
/// him to the Nether until the seal is broken; the Lewd Lighter (flint and steel and Lewd Hearts of five different
/// girls, [#HEARTS_NEEDED]) breaks it. A Devoted girl gives her Lewd Heart when she becomes Devoted and after every
/// service ([#heartFor]); the kobolds and goblins are tribes and give none.
/// Chapter 2: blazes and endermen don't spawn (Blaze Girl and the Enderwoman are the ones left); eyes of ender come out of
/// the crafting grid sealed (item.SealedEyeItem) and stay that way until Galath, beaten, opens them.
/// Creative players are never stopped.
public final class Story {
   public static final String PREFIX = "story:";
   public static final String SEAL_BROKEN = "seal_broken";
   public static final String GALATH_BOUND = "galath_bound";
   public static final String EYES_AWAKENED = "eyes_awakened";
   public static final String AMALYTH_BOUND = "amalyth_bound";
   /// The girls who give a Lewd Heart (their type's [com.goonercraft.girl.GirlType#heart]): Jenny, Ellie, Bia, Luna,
   /// Allie, Elliot, Amber. Any five different ones make the Lewd Lighter.
   public static final List<String> STORY_GIRLS = com.goonercraft.girl.GirlTypes.storyGirls();

   private Story() {
   }

   public static boolean has(Player player, String flag) {
      return PlayerProgress.of(player).isUnlocked(PREFIX + flag);
   }

   /// SERVER: sets a story flag (once).
   public static void set(ServerPlayer player, String flag) {
      if (!has(player, flag)) {
         PlayerProgress.update(player, progress -> progress.unlock(PREFIX + flag));
         Main.LOGGER.info("[story] {} reached {}", player.getName().getString(), flag);
         if (flag.equals(EYES_AWAKENED)) {
            awakenEyes(player, true);
         }
      }
   }

   /// His sealed eyes become eyes of ender (Galath opened them, or one crafted after that): every stack in his
   /// inventory, with her sound the first time.
   public static void awakenEyes(ServerPlayer player, boolean withSound) {
      int opened = 0;
      for (int i = 0; i < player.getInventory().getContainerSize(); i++) {
         ItemStack stack = player.getInventory().getItem(i);
         if (LewdHeartItem.SEALED_EYE != null && stack.is(LewdHeartItem.SEALED_EYE)) {
            opened += stack.getCount();
            player.getInventory().setItem(i, new ItemStack(Items.ENDER_EYE, stack.getCount()));
         }
      }

      if (withSound) {
         player.level().playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.END_PORTAL_FRAME_FILL, SoundSource.PLAYERS, 1.0F, 0.8F);
         player.level().playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.ENDER_EYE_LAUNCH, SoundSource.PLAYERS, 1.0F, 1.2F);
         player.sendSystemMessage(Component.translatable("goonercraft.story.eyes_opened", opened).withStyle(ChatFormatting.LIGHT_PURPLE));
      }
   }

   /// SERVER: a Devoted girl's spark: her LewdHeart into his inventory (girls without one give nothing).
   public static void heartFor(ServerPlayer player, BaseGirlEntity girl) {
      Item heart = LewdHeartItem.HEARTS.get(girl.sceneFolder());
      if (heart == null) {
         return;
      }

      set(player, "heart_" + girl.sceneFolder());   // the index shows her heart as earned
      ItemStack stack = new ItemStack(heart);
      if (!player.getInventory().add(stack)) {
         player.spawnAtLocation(player.level(), stack);
      }

      player.sendSystemMessage(Component.translatable("goonercraft.story.heart", girl.getName()).withStyle(ChatFormatting.GOLD));
      player.level().playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.PLAYERS, 1.0F, 1.4F);
   }

   /// Jenny's house beside him now (the new-world start; also for the story check).
   public static void placeIntroHouse(ServerLevel level, ServerPlayer player) {
      IntroHouse.place(level, player);
   }

   static boolean carries(Player player, Item item) {
      return player.getMainHandItem().is(item) || player.getOffhandItem().is(item);
   }

   /// How many different girls' hearts the Lewd Lighter takes (item.LewdLighterRecipe).
   public static final int HEARTS_NEEDED = 5;

   /// Why the portal stays cold, and whose hearts he has: into his chat.
   static void explainSeal(ServerPlayer player) {
      List<String> have = new ArrayList<>();
      for (String girl : STORY_GIRLS) {
         if (player.getInventory().countItem(LewdHeartItem.HEARTS.get(girl)) > 0) {
            have.add(name(girl));
         }
      }

      player.sendSystemMessage(Component.translatable("goonercraft.story.seal").withStyle(ChatFormatting.LIGHT_PURPLE));
      player.sendSystemMessage(Component.translatable("goonercraft.story.seal.recipe", HEARTS_NEEDED).withStyle(ChatFormatting.GRAY));
      player.sendSystemMessage(Component.translatable("goonercraft.story.seal.hearts",
         have.isEmpty() ? Component.translatable("goonercraft.story.seal.none").getString() : String.join(", ", have),
         Math.max(0, HEARTS_NEEDED - have.size())).withStyle(ChatFormatting.GRAY));
   }

   static String name(String girl) {
      return girl.substring(0, 1).toUpperCase() + girl.substring(1);
   }

   /// The game's own events for the story; registered on the NeoForge bus.
   public static class Events {
      /// Who just used a fire maker on a block, and when: the portal that spawns from it is his.
      private ServerPlayer lighting;
      private long lightingTick;
      private Item lightingItem;

      @SubscribeEvent
      public void onRightClickBlock(RightClickBlock event) {
         Player player = event.getEntity();
         ItemStack stack = event.getItemStack();
         if (player.isCreative()) {
            return;
         }

         // blind eyes don't fit a portal frame
         if (stack.is(Items.ENDER_EYE) && event.getLevel().getBlockState(event.getPos()).is(Blocks.END_PORTAL_FRAME) && !has(player, EYES_AWAKENED)) {
            event.setCanceled(true);
            if (player instanceof ServerPlayer server) {
               server.sendOverlayMessage(Component.translatable("goonercraft.story.eye_blind_frame"));
            }

            return;
         }

         if (player instanceof ServerPlayer server && (stack.is(Items.FLINT_AND_STEEL) || stack.is(Items.FIRE_CHARGE) || stack.is(LewdHeartItem.LEWD_LIGHTER))) {
            this.lighting = server;
            this.lightingTick = server.level().getGameTime();
            this.lightingItem = stack.getItem();
         }
      }

      @SubscribeEvent
      public void onPortalSpawn(PortalSpawnEvent event) {
         if (!(event.getLevel() instanceof ServerLevel level) || level.dimension() != Level.OVERWORLD) {
            return;
         }

         BlockPos pos = event.getPos();
         ServerPlayer player = this.lighting != null && this.lighting.level() == level && level.getGameTime() - this.lightingTick <= 1
            && this.lighting.blockPosition().distSqr(pos) < 100 ? this.lighting : null;
         if (player != null) {
            if (player.isCreative() || has(player, SEAL_BROKEN)) {
               return;
            }

            if (this.lightingItem == LewdHeartItem.LEWD_LIGHTER) {
               set(player, SEAL_BROKEN);
               player.sendSystemMessage(Component.translatable("goonercraft.story.seal_broken").withStyle(ChatFormatting.GOLD));
               level.playSound(null, pos, SoundEvents.END_PORTAL_SPAWN, SoundSource.BLOCKS, 0.7F, 1.4F);
               return;
            }

            event.setCanceled(true);
            explainSeal(player);
            level.playSound(null, pos, SoundEvents.FIRE_EXTINGUISH, SoundSource.BLOCKS, 0.8F, 0.7F);
            return;
         }

         // lava, spreading fire, a dispenser: only near someone the seal let through
         boolean freed = level.players().stream().anyMatch(p -> p.blockPosition().distSqr(pos) < 64 * 64 && (p.isCreative() || has(p, SEAL_BROKEN)));
         if (!freed) {
            event.setCanceled(true);
         }
      }

      @SubscribeEvent
      public void onTravel(EntityTravelToDimensionEvent event) {
         if (event.getEntity() instanceof ServerPlayer player && event.getDimension() == Level.NETHER && !player.isCreative() && !has(player, SEAL_BROKEN)) {
            event.setCanceled(true);
            player.sendOverlayMessage(Component.translatable("goonercraft.story.portal_cold"));
         }
      }

      /// A blind eye doesn't fly: it just drops back into his hand.
      @SubscribeEvent
      public void onUseItem(RightClickItem event) {
         Player player = event.getEntity();
         if (LewdHeartItem.SEALED_EYE != null && event.getItemStack().is(LewdHeartItem.SEALED_EYE)) {   // shut tight: who can open it
            if (player instanceof ServerPlayer server) {
               server.sendOverlayMessage(Component.translatable(has(player, GALATH_BOUND) ? "goonercraft.story.eye_blind_galath" : "goonercraft.story.eye_sealed"));
            }

            return;
         }

         if (event.getItemStack().is(Items.ENDER_EYE) && !player.isCreative() && !has(player, EYES_AWAKENED)) {
            event.setCanceled(true);
            if (player instanceof ServerPlayer server) {
               server.sendOverlayMessage(Component.translatable(has(player, GALATH_BOUND) ? "goonercraft.story.eye_blind_galath" : "goonercraft.story.eye_blind"));
               server.level().playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.ENDER_EYE_DEATH, SoundSource.PLAYERS, 0.8F, 0.6F);
            }
         }
      }

      /// Sealed eyes crafted after Galath opened his are opened too (checked once a second).
      @SubscribeEvent
      public void onPlayerTick(net.neoforged.neoforge.event.tick.PlayerTickEvent.Post event) {
         if (event.getEntity() instanceof ServerPlayer player && player.tickCount % 20 == 0 && LewdHeartItem.SEALED_EYE != null
            && has(player, EYES_AWAKENED) && player.getInventory().countItem(LewdHeartItem.SEALED_EYE) > 0) {
            awakenEyes(player, false);
         }
      }

      /// The blazes burned out and the endermen followed Amalyth: neither spawns in the world any more (commands and
      /// spawn eggs still make them). The Enderwoman and the Blaze Girl take their places.
      @SubscribeEvent
      public void onFinalizeSpawn(FinalizeSpawnEvent event) {
         if ((event.getEntity() instanceof Blaze || event.getEntity() instanceof Enderman)
            && event.getSpawnType() != EntitySpawnReason.COMMAND && event.getSpawnType() != EntitySpawnReason.SPAWN_ITEM_USE) {
            event.setSpawnCancelled(true);
            if (event.getSpawnType() == EntitySpawnReason.NATURAL) {
               com.goonercraft.worldgen.GirlSpawns.inPlaceOf(event.getEntity(), event.getLevel().getLevel());
            }
         }
      }

      /// A brand new world: Jenny's house beside the spawn, so the first thing he sees is her door (STORY.md, the
      /// tutorial). Only in the first minute of the world, so old worlds are left alone.
      @SubscribeEvent
      public void onLogin(PlayerLoggedInEvent event) {
         if (!(event.getEntity() instanceof ServerPlayer player) || !(player.level() instanceof ServerLevel level) || level.dimension() != Level.OVERWORLD) {
            return;
         }

         if (level.getGameTime() > 1200 || has(player, "intro_house")) {
            return;
         }

         set(player, "intro_house");
         IntroHouse.place(level, player);
      }
   }

   /// Puts Jenny's house a few blocks from the player and Jenny in front of it (the house template has no girl in it).
   static final class IntroHouse {
      static void place(ServerLevel level, ServerPlayer player) {
         BlockPos spawn = player.blockPosition();
         // look for flat ground in a ring around him, 14 to 26 blocks away
         // the flattest spot (real ground under trees and plants, never water), set into the land like the
         // generated houses: median floor, the hill cut back, the low side filled (worldgen.TerrainFit)
         BlockPos best = null;
         int bestSpread = Integer.MAX_VALUE;
         for (int ring = 14; ring <= 26 && bestSpread > 1; ring += 4) {
            for (int step = 0; step < 16; step++) {
               double angle = Math.PI * 2.0 * step / 16.0;
               int x = spawn.getX() + (int)Math.round(Math.cos(angle) * ring);
               int z = spawn.getZ() + (int)Math.round(Math.sin(angle) * ring);
               com.goonercraft.worldgen.TerrainFit.Spot spot = com.goonercraft.worldgen.TerrainFit.survey(level, x, z, 9, 9);
               if (spot != null && spot.spread() < bestSpread) {
                  bestSpread = spot.spread();
                  best = new BlockPos(x, spot.floor(), z);
               }
            }
         }

         if (best == null) {
            Main.LOGGER.warn("[story] no ground for Jenny's house near {}", spawn);
            return;
         }

         BlockPos origin = best;
         com.goonercraft.worldgen.TerrainFit.build(level, new com.goonercraft.worldgen.GirlHouseGenerator("jenny"), level.getRandom(),
            origin.getX(), origin.getZ(), new net.minecraft.core.Vec3i(9, 4, 9), new com.goonercraft.worldgen.TerrainFit.Spot(origin.getY(), bestSpread), null);

         boolean jennyThere = !level.getEntitiesOfClass(com.goonercraft.entity.JennyEntity.class,
            new net.minecraft.world.phys.AABB(origin).inflate(16.0), net.minecraft.world.entity.Entity::isAlive).isEmpty();   // a dying one doesn't count
         if (!jennyThere) {
            BlockPos door = new BlockPos(origin.getX() + 4, level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, origin.getX() + 4, origin.getZ() - 2), origin.getZ() - 2);
            com.goonercraft.entity.JennyEntity jenny = com.goonercraft.girl.GirlTypes.JENNY.get().create(level, EntitySpawnReason.STRUCTURE);
            if (jenny != null) {
               jenny.setPos(door.getX() + 0.5, door.getY(), door.getZ() + 0.5);
               boolean added = level.addFreshEntity(jenny);
               Main.LOGGER.info("[story] Jenny at her door {}: added={} alive={}", door, added, jenny.isAlive());
            } else {
               Main.LOGGER.warn("[story] Jenny could not be made");
            }
         }

         Main.LOGGER.info("[story] Jenny's house placed at {} for {}", origin, player.getName().getString());
      }
   }
}
