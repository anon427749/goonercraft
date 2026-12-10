package com.goonercraft.item;

import com.goonercraft.PortRegistries;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

/// The marker: with it in his inventory, the drawing button by a Devoted girl's bond bar opens the drawing mode
/// ([com.goonercraft.client.paint.PaintScreen]): free lines and stamps on her skin ([com.goonercraft.paint.Paint]).
/// Crafted from paper, a stick and black dye.
public class MarkerItem extends Item {
   public static Item MARKER;

   public MarkerItem(Item.Properties properties) {
      super(properties.stacksTo(1));
   }

   public static void register() {
      PortRegistries.ITEMS.registerItem("marker", p -> MARKER = new MarkerItem(p));
   }

   /// Whether he can draw: a marker anywhere in his inventory, or creative.
   public static boolean has(Player player) {
      if (player == null) {
         return false;
      }

      if (player.isCreative()) {
         return true;
      }

      for (int i = 0; i < player.getInventory().getContainerSize(); i++) {
         ItemStack stack = player.getInventory().getItem(i);
         if (!stack.isEmpty() && stack.getItem() instanceof MarkerItem) {
            return true;
         }
      }

      return false;
   }
}
