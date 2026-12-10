package com.goonercraft.item;

import com.goonercraft.client.item.PortItemsClient;
import com.goonercraft.PortRegistries;
import com.goonercraft.compat.PortSide;
import com.goonercraft.entity.LunaEntity;
import com.goonercraft.entity.LunaHookEntity;
import java.util.Locale;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.FishingRodItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.SwingAnimation;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.fml.ModLoadingContext;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;

/// The 1.12 "cast" model property (true while a [LunaEntity] holding the rod has `IS_ROD_CAST` set) is the client item
/// model property `goonercraft:port_rod_cast` ([PortItemsClient]); 1.12 ModelLoader mapped the rod to the model "fishing_rod".
/**
 * <b>Role.</b> The Luna rod — a fishing rod for the cat-girl Luna with a
 * {@code cast} model override driven by her data manager. {@link #castFishingRod}
 * is invoked by {@link CatActivateFishingPacket} server-side: it retrieves the
 * existing {@code LunaHookEntity} bobber or spawns a new one aimed at her fishing
 * target, applying fishing-speed/luck enchantments from the rod.
 */
public class LunaRodItem extends FishingRodItem {
   public static LunaRodItem LUNA_ROD;

   public LunaRodItem(Item.Properties properties) {
      // old setMaxDamage(64) + setMaxStackSize(1)
      super(properties.durability(64));
   }

   public static void register() {
      // 1.12 translation key "luna_rod" (26.3: item.goonercraft.<name>)
      PortRegistries.ITEMS.registerItem("luna_rod".toLowerCase(Locale.ROOT), p -> LUNA_ROD = new LunaRodItem(p));
      // 1.12 ItemFishingRod put itself into CreativeTabs.TOOLS
      ModLoadingContext.get().getActiveContainer().getEventBus().addListener((BuildCreativeModeTabContentsEvent event) -> {
         if (event.getTabKey() == CreativeModeTabs.TOOLS_AND_UTILITIES) {
            event.accept(LUNA_ROD);
         }
      });
      if (PortSide.isClientDist()) {
         PortItemsClient.portRegister(ModLoadingContext.get().getActiveContainer().getEventBus());
      }
   }

   public InteractionResult castFishingRod(Level world, LunaEntity luna, InteractionHand hand) {
      ItemStack stack = luna.getItemInHand(hand);
      if (luna.fishingHook != null) {
         int catchResult = luna.fishingHook.getCatchResult();
         stack.hurtAndBreak(catchResult, luna, hand);
         luna.swing(hand, SwingAnimation.DEFAULT, false);
         world.playSound(
            (Player)null,
            luna.getX(),
            luna.getY(),
            luna.getZ(),
            SoundEvents.FISHING_BOBBER_RETRIEVE,
            SoundSource.NEUTRAL,
            1.0F,
            0.4F / (world.getRandom().nextFloat() * 0.4F + 0.8F)
         );
      } else {
         world.playSound(
            (Player)null,
            luna.getX(),
            luna.getY(),
            luna.getZ(),
            SoundEvents.FISHING_BOBBER_THROW,
            SoundSource.NEUTRAL,
            0.5F,
            0.4F / (world.getRandom().nextFloat() * 0.4F + 0.8F)
         );
         if (!world.isClientSide()) {
            LunaHookEntity.ownerLuna = luna;
            double distance = luna.position().distanceTo(new Vec3(luna.fishingSpot.getX(), luna.fishingSpot.getY(), luna.fishingSpot.getZ()));
            LunaHookEntity sexEntity = new LunaHookEntity(world, luna, distance * 0.01);
            if (world instanceof ServerLevel serverLevel) {
               // 1.12 returned the lure level; 26.3 returns the time reduction in seconds (5 per level)
               int speedBonus = (int)(EnchantmentHelper.getFishingTimeReduction(serverLevel, stack, luna) / 5.0F);
               if (speedBonus > 0) {
                  sexEntity.setFishingLevel(speedBonus);
               }

               int luckBonus = EnchantmentHelper.getFishingLuckBonus(serverLevel, stack, luna);
               if (luckBonus > 0) {
                  sexEntity.setPhase(luckBonus);
               }
            }

            world.addFreshEntity(sexEntity);
         }

         luna.swing(hand, SwingAnimation.DEFAULT, false);
      }

      return InteractionResult.SUCCESS;
   }
}
