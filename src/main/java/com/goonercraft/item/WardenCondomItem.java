package com.goonercraft.item;

import com.goonercraft.PortRegistries;
import com.goonercraft.entity.BaseGirlEntity;
import java.util.function.Consumer;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.TooltipDisplay;
import net.minecraft.world.level.Level;

/// The Warden condom (crafted from a condom and an echo shard): put on like a condom (into the [DickSlot]), it makes his
/// dick the Warden's in any girl's penetration scene - teal, glowing, bigger out of her - and the x-ray shows the
/// Warden's. It holds nothing: at the finish the load goes into her (she can get pregnant) and it is used up
/// ([com.goonercraft.entity.Pregnancy]; her condom state is [BaseGirlEntity#CONDOM_WARDEN]).
/// Unlike the Warden potion (the player as a Warden, only the girls with Warden scenes) it works on every girl.
public class WardenCondomItem extends Item {
   public static WardenCondomItem WARDEN_CONDOM;

   public WardenCondomItem(Item.Properties properties) {
      super(properties);
   }

   public static void register() {
      PortRegistries.ITEMS.registerItem("warden_condom", p -> WARDEN_CONDOM = new WardenCondomItem(p.stacksTo(16)));
   }

   public static boolean is(ItemStack stack) {
      return WARDEN_CONDOM != null && stack.is(WARDEN_CONDOM);
   }

   /// Right-click: it goes on (into the dick slot, whatever was worn back into the inventory).
   @Override
   public InteractionResult use(Level level, Player player, InteractionHand hand) {
      if (BaseGirlEntity.getActiveSceneInfo(player) != null) {
         return InteractionResult.PASS;
      }

      InteractionResult result = DickSlot.putOn(player, hand);   // both sides, like an armor swap
      if (result == InteractionResult.FAIL) {
         return result;
      }

      if (!level.isClientSide()) {
         player.sendOverlayMessage(Component.translatable("goonercraft.warden_condom.equipped"));
      }

      level.playSound(player, player.getX(), player.getY(), player.getZ(), SoundEvents.SCULK_CLICKING, SoundSource.PLAYERS, 1.0F, 0.8F);
      return result;
   }

   @Override
   public void appendHoverText(ItemStack stack, Item.TooltipContext context, TooltipDisplay display, Consumer<Component> tooltip, TooltipFlag flag) {
      tooltip.accept(Component.translatable("goonercraft.warden_condom.tooltip").withStyle(ChatFormatting.DARK_AQUA));
   }
}
