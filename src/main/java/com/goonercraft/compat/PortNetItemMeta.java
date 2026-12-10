package com.goonercraft.compat;

import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;

/// 1.12 item metadata (`new ItemStack(item, count, meta)` / `stack.getMetadata()`) for items that used it as a
/// variant index. 26.3 has no metadata, so the value is kept as an int in the stack's custom data.
/// Writers and readers of such a stack must both go through this class.
public final class PortNetItemMeta {
   public static final String KEY = "PortMeta";

   private PortNetItemMeta() {
   }

   /// Old `new ItemStack(item, count, meta)` → `PortNetItemMeta.set(new ItemStack(item, count), meta)`.
   public static ItemStack set(ItemStack stack, int meta) {
      CustomData.update(DataComponents.CUSTOM_DATA, stack, tag -> tag.putInt(KEY, meta));
      return stack;
   }

   /// Old `stack.getMetadata()`; 0 when never set (1.12 default).
   public static int get(ItemStack stack) {
      CustomData data = stack.get(DataComponents.CUSTOM_DATA);
      return data == null ? 0 : data.copyTag().getIntOr(KEY, 0);
   }
}
