package com.goonercraft.entity;

import com.goonercraft.client.entity.PortFamilyAClient;
import com.goonercraft.compat.PortSide;
import com.goonercraft.networking.GetTribeUiValuesPacket;
import com.goonercraft.networking.PacketHandler;
import com.goonercraft.util.KoboldManager;
import java.util.ConcurrentModificationException;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.level.LevelEvent;

public class KoboldEvents {
   int tickCounter = 0;

   public KoboldEvents() {
      // 1.12 had a @SideOnly(CLIENT) ClientTickEvent handler here; the client tick listener is added separately so
      // this class never refers to client-only event types.
      if (PortSide.isClientDist()) {
         PortFamilyAClient.registerClientTick(this);
      }
   }

   @SubscribeEvent
   public void onLivingDeath(LivingDeathEvent event) {
      if (event.getEntity() instanceof KoboldEntity) {
         KoboldEntity kobold = (KoboldEntity)event.getEntity();
         if (kobold.world.isClientSide()) {
            return;
         }

         for (int slot = 0; slot < kobold.inventory.getSlots(); slot++) {
            ItemStack stack = kobold.inventory.getStackInSlot(slot);
            if (stack.getItem() != Items.AIR) {
               // 1.12 dropItem(item, count): a plain stack of the item (no metadata / tag).
               kobold.spawnAtLocation((ServerLevel)kobold.world, new ItemStack(stack.getItem(), stack.getCount()), 0.0F);
            }
         }
      }
   }

   /// Old `LivingHurtEvent` handler (26.3: the damage event fired where 1.12 fired LivingHurtEvent).
   @SubscribeEvent
   public void onLivingHurtPlayer(LivingDamageEvent.Pre event) {
      Entity entity = event.getEntity();
      Level world = entity.level();
      if (!world.isClientSide()) {
         if (entity instanceof KoboldEntity) {
            KoboldEntity kobold = (KoboldEntity)entity;
            Optional tribeOpt = (Optional)kobold.getDataManager().get(KoboldEntity.TRIBE_ID);
            if (tribeOpt.isPresent()) {
               Entity attacker = event.getSource().getEntity();
               if (attacker != null) {
                  if (attacker instanceof LivingEntity) {
                     if (attacker instanceof Player) {
                        Player player = (Player)attacker;
                        if (player.getAbilities().instabuild) {
                           return;
                        }

                        if (player.equals(kobold.getMasterPlayer())) {
                           return;
                        }
                     }

                     Player master = kobold.getMasterPlayer();
                     if (master != null) {
                        master.sendOverlayMessage(Component.literal(ChatFormatting.RED + "Your Tribe is under Attack!"));
                     }

                     KoboldManager.addCombatant((UUID)tribeOpt.get(), (LivingEntity)attacker);
                  }
               }
            }
         }
      }
   }

   @SubscribeEvent
   public void onWorldUnload(LevelEvent.Unload event) {
      try {
         for (BaseGirlEntity girl : BaseGirlEntity.getGirlEntityList(event.getLevel().isClientSide())) {
            if (girl instanceof KoboldEntity) {
               KoboldEntity kobold = (KoboldEntity)girl;
               Optional tribeOpt = (Optional)kobold.getDataManager().get(KoboldEntity.TRIBE_ID);
               if (tribeOpt.isPresent() && KoboldManager.isTribeMember((UUID)tribeOpt.get(), kobold)) {
                  KoboldTribe.teleportToHome(kobold, (UUID)tribeOpt.get());
               }
            }
         }
      } catch (ConcurrentModificationException ex) {
      }
   }

   /// Old `LivingHurtEvent` handler; 1.12 cancelled the event (no health loss), which is a damage of 0 now.
   @SubscribeEvent
   public void onLivingHurtCancel(LivingDamageEvent.Pre event) {
      if (event.getSource().is(DamageTypes.IN_WALL)) {
         Entity entity = event.getEntity();
         if (entity instanceof KoboldEntity) {
            entity.setPos(entity.getX(), entity.getY() + 1.0, entity.getZ());
            event.setNewDamage(0.0F);
         }
      }
   }

   /// Client only: old `ClientTickEvent` handler (1.12 fired it at the start and the end of every tick; the client
   /// helper calls this for both phases).
   public void onClientTick() {
      if (PortFamilyAClient.hasClientLevel()) {
         if (++this.tickCounter % 20 == 0) {
            PacketHandler.networkWrapper.sendToServer(new GetTribeUiValuesPacket());
         }
      }
   }

}
