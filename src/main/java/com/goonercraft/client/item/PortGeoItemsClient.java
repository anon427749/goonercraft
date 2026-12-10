package com.goonercraft.client.item;

import com.goonercraft.item.GalathCoinItem;
import com.goonercraft.item.AlliesLampItem;
import com.goonercraft.Main;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

/// Client only. 1.12 called `Item.onUpdate` on both sides (the client ticked the local player's inventory); 26.3's
/// `inventoryTick` is server only, so this replays the client half for [AlliesLampItem] and [GalathCoinItem] once per tick of the
/// local player, over the same slots as 1.12 (main inventory, armor, off hand).
@EventBusSubscriber(modid = Main.MODID, value = Dist.CLIENT)
public final class PortGeoItemsClient {
   private PortGeoItemsClient() {
   }

   @SubscribeEvent
   public static void portPlayerTick(PlayerTickEvent.Post event) {
      LocalPlayer player = Minecraft.getInstance().player;
      if (player == null || event.getEntity() != player || !player.level().isClientSide()) {
         return;
      }

      int selected = player.getInventory().getSelectedSlot();
      int i = 0;

      for (ItemStack stack : player.getInventory().getNonEquipmentItems()) {
         portTick(stack, player, i, i == selected);
         i++;
      }

      for (EquipmentSlot slot : EquipmentSlot.values()) {
         if (slot != EquipmentSlot.MAINHAND) {
            portTick(player.getItemBySlot(slot), player, slot.getIndex(), false);
         }
      }
   }

   private static void portTick(ItemStack stack, LocalPlayer player, int slot, boolean selected) {
      if (stack.isEmpty()) {
         return;
      }

      if (stack.getItem() instanceof AlliesLampItem item) {
         item.onUpdate(stack, player.level(), player, slot, selected);
      } else if (stack.getItem() instanceof GalathCoinItem item) {
         item.onUpdate(stack, player.level(), player, slot, selected);
      }
   }
}
