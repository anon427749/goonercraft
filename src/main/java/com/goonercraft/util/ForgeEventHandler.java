package com.goonercraft.util;

import com.goonercraft.Main;
import com.goonercraft.entity.GalathEntity;
import com.goonercraft.entity.GoblinEntity;
import com.goonercraft.entity.KoboldEggProjectileEntity;
import com.goonercraft.entity.KoboldEntity;
import com.goonercraft.entity.LunaEntity;
import com.goonercraft.entity.ManglelieEntity;
import com.goonercraft.entity.ai.GirlFollowGoal;
import com.goonercraft.item.AlliesLampItem;
import com.goonercraft.item.DragonStaffItem;
import com.goonercraft.item.GalathCoinItem;
import com.goonercraft.item.NpcEditorWandItem;
import com.goonercraft.item.WinchesterItem;
import com.goonercraft.potion.HornyPotion;
import javax.annotation.Nullable;
import net.neoforged.neoforge.common.NeoForge;

/**
 * Central Forge event registration hub (entity spawn, ticks, interactions).
 * RegisterB(true/false) sets up the event bus subscriptions; the mod's
 * handlers (HandlePlayerMovement, HornyMeterHud,
 * WorldSaves, PlayerIds, ...) are registered here.
 */
public class ForgeEventHandler {
   /// Registers one event listener object. NeoForge throws for objects without `@SubscribeEvent` instance methods
   /// (1.12 silently ignored them), so such a failure is logged instead of aborting the whole list.
   public static void portRegister(Object listener) {
      if (listener == null) {
         Main.LOGGER.warn("Skipping null event listener");
         return;
      }

      try {
         NeoForge.EVENT_BUS.register(listener);
      } catch (IllegalArgumentException exception) {
         Main.LOGGER.warn("Could not register event listener {}: {}", listener.getClass().getName(), exception.getMessage());
      }
   }

   /// Registers the game-bus listeners. `client` is null on a dedicated server; on a client it adds the client-only
   /// listeners (`client.ClientListeners`) before and after the common ones, in the order they always had.
   public static void registerB(@Nullable ClientSide client) {
      if (client != null) {
         client.early();
      }
      portRegister(new GirlCombatProtection());
      portRegister(new com.goonercraft.entity.VillagerWomanEntity.Events());
      portRegister(new com.goonercraft.entity.SnowGolemConversion());
      portRegister(new com.goonercraft.entity.AmalythEntity.EndQueen());
      portRegister(new com.goonercraft.entity.AmalythSummons.Events());   // her crystal: no stale copies, her rider safe
      portRegister(new com.goonercraft.scene.SceneDefinitions());
      portRegister(new com.goonercraft.progress.PlayerProgress.Events());
      portRegister(new com.goonercraft.progress.GirlAtlas.Events());
      portRegister(new com.goonercraft.dialogue.Awareness());
      portRegister(new com.goonercraft.entity.CompanionAssist());
      portRegister(new LivingDeathHandler());
      portRegister(new com.goonercraft.entity.SceneSafety());
      // portRegister(new com.goonercraft.potion.WardenForm());   // the Warden potion is out of the game for now
      portRegister(new com.goonercraft.genderfluid.GenderFluid());   // the Gender Fluid potion: players as girls
      portRegister(new PlayerIds());
      portRegister(new HornyPotion());
      portRegister(new DamageCalculation());
      portRegister(new KoboldEggProjectileEntity.TeleportEvents());
      portRegister(new GirlFollowGoal.DownedEvents());
      portRegister(AlliesLampItem.ALLIES_LAMP);
      portRegister(DragonStaffItem.DRAGON_STAFF);
      portRegister(NpcEditorWandItem.EDITOR_WAND);
      portRegister(new com.goonercraft.story.Story.Events());
      portRegister(new com.goonercraft.story.GalathArena.Events());
      // 1.12 also registered `new LunaRodItem()`, `SexFireBlock.FIRE` and `new KoboldEggItem()`: they only had static (registry)
      // handlers, which 1.12 ignores for instances, so those registrations did nothing.
      portRegister(new LunaEntity.CreeperEvents());
      portRegister(new GirlBedInteraction());
      portRegister(new com.goonercraft.entity.KoboldEvents());
      portRegister(new DragonStaffItem.Events());
      portRegister(new KoboldManager.TribeEvents());
      portRegister(new com.goonercraft.entity.GoblinEvents());
      portRegister(new AlliesLampItem.Events());
      portRegister(new com.goonercraft.entity.GalathEvents());
      portRegister(new com.goonercraft.entity.BeeGirlSpawns());   // bee girls come from the bees
      portRegister(new com.goonercraft.save.WorldSaves.Events());   // the world-wide saved data: load, reset
      portRegister(new com.goonercraft.save.GalathOwnersData.Events());
      portRegister(GalathCoinItem.GALATH_COIN);
      portRegister(WinchesterItem.WINCHESTER_ITEM);
      portRegister(new ManglelieEntity.ArrowEvents());
      portRegister(new NameTagInteractHandler());
      if (client != null) {
         client.late();
      }
   }

   /// The client's listeners, implemented in the client package (`client.ClientListeners`).
   public interface ClientSide {
      void early();

      void late();
   }

}
