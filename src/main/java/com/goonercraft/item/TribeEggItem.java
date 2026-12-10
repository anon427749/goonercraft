package com.goonercraft.item;

import com.goonercraft.PortRegistries;
import com.goonercraft.util.KoboldManager;
import java.util.Locale;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.fml.ModLoadingContext;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;

/// 1.12 ModelLoader mapped this item to the model "tribe_egg".
/**
 * <b>Role.</b> Tribe egg — right-clicking spawns a whole new kobold tribe
 * (4 kobolds, random color) at the targeted block via
 * {@link KoboldManager#spawnKoboldAt}. Consumed on use unless creative.
 */
public class TribeEggItem extends Item {
   public static TribeEggItem TRIBE_EGG;

   public TribeEggItem(Item.Properties properties) {
      super(properties.stacksTo(1));
   }

   /// Was `onItemRightClick` (ActionResult → InteractionResult).
   @Override
   public InteractionResult use(Level world, Player player, InteractionHand hand) {
      ItemStack stack = player.getItemInHand(hand);
      Vec3 eyes = player.getEyePosition(0.0F);
      Vec3 look = player.getViewVector(0.0F);
      Vec3 end = eyes.add(look.x * 5.0, look.y * 5.0, look.z * 5.0);
      BlockHitResult rayTrace = world.clip(new ClipContext(eyes, end, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, player));
      if (rayTrace == null) {
         return InteractionResult.FAIL;
      }

      if (rayTrace.getType() == HitResult.Type.MISS) {
         return InteractionResult.FAIL;
      }

      if (!player.getAbilities().instabuild) {
         stack.shrink(1);
      }

      if (!world.isClientSide()) {
         KoboldManager.spawnKoboldAt(world, rayTrace.getLocation());
      }

      return InteractionResult.SUCCESS;
   }

   public static void register() {
      // 1.12 translation key "tribe_egg" (26.3: item.goonercraft.<name>)
      PortRegistries.ITEMS.registerItem("tribe_egg".toLowerCase(Locale.ROOT), p -> TRIBE_EGG = new TribeEggItem(p));
      // 1.12 CreativeTabs.MISC; 26.3 has no misc tab, its items went to INGREDIENTS
      ModLoadingContext.get().getActiveContainer().getEventBus().addListener((BuildCreativeModeTabContentsEvent event) -> {
         if (event.getTabKey() == CreativeModeTabs.INGREDIENTS) {
            event.accept(TRIBE_EGG);
         }
      });
   }

}
