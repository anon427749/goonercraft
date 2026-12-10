package com.goonercraft.item;

import com.goonercraft.client.item.DragonStaffClient;
import com.geckolib.animatable.GeoItem;
import com.geckolib.animatable.client.GeoRenderProvider;
import com.geckolib.animatable.instance.AnimatableInstanceCache;
import com.geckolib.animatable.manager.AnimatableManager;
import com.geckolib.renderer.GeoItemRenderer;
import com.geckolib.util.GeckoLibUtil;
import com.goonercraft.PortRegistries;
import com.goonercraft.client.gui.StructureCommandScreen;
import com.goonercraft.entity.KoboldEntity;
import com.goonercraft.networking.PacketHandler;
import com.goonercraft.networking.GetTribeUiValuesPacket;
import java.util.Locale;
import java.util.function.Consumer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.ChestBlock;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModLoadingContext;
import net.minecraft.util.TriState;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent.RightClickBlock;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent.RightClickItem;

/// 1.12 → 26.3: the TEISR is the GeckoLib 5 render provider ([DragonStaffRenderer]); item model definition `items/dragon_staff.json`
/// (1.12 model "dragon_staff"). The item instance has no listeners (1.12's were static registry hooks), [Events] keeps its
/// game listeners; the screen call is in [DragonStaffClient].
/**
 * <b>Role.</b> The dragon staff — the tribe-command tool. Right-clicking opens
 * the {@link StructureCommandScreen} (requesting tribe UI values via
 * {@link GetTribeUiValuesPacket}); right-clicking a bed/chest while holding it
 * is blocked so tribe blocks can only be managed through the staff UI. The
 * in-hand model and markers are handled by {@code DragonStaffRenderer} and
 * {@link StructureMarkerRenderer}. Right-click on air/block never places —
 * {@link #onItemRightClick} always fails.
 */
public class DragonStaffItem extends Item implements GeoItem {
   public static DragonStaffItem DRAGON_STAFF;
   private final AnimatableInstanceCache animationFactory = GeckoLibUtil.createInstanceCache(this);

   public DragonStaffItem(Item.Properties properties) {
      // old maxStackSize = 1
      super(properties.stacksTo(1));
   }

   public static void register() {
      // 1.12 translation key "dragon_staff" (26.3: item.goonercraft.<name>)
      PortRegistries.ITEMS.registerItem("dragon_staff".toLowerCase(Locale.ROOT), p -> DRAGON_STAFF = new DragonStaffItem(p));
      // old setCreativeTab(CreativeTabs.TOOLS)
      ModLoadingContext.get().getActiveContainer().getEventBus().addListener((BuildCreativeModeTabContentsEvent event) -> {
         if (event.getTabKey() == CreativeModeTabs.TOOLS_AND_UTILITIES) {
            event.accept(DRAGON_STAFF);
         }
      });
   }

   @Override
   public InteractionResult use(Level world, Player player, InteractionHand hand) {
      return InteractionResult.FAIL;
   }

   /// Old `setTileEntityItemStackRenderer(new DragonStaffRenderer())`.
   @Override
   public void createGeoRenderer(Consumer<GeoRenderProvider> consumer) {
      consumer.accept(com.goonercraft.client.item.ItemRenderProviders.dragonStaff());
   }

   @Override
   public void registerControllers(AnimatableManager.ControllerRegistrar animationData) {
   }

   @Override
   public AnimatableInstanceCache getAnimatableInstanceCache() {
      return this.animationFactory;
   }

   /// Old `getFactory()`.
   public AnimatableInstanceCache getFactory() {
      return this.animationFactory;
   }

   public static class Events {
      @SubscribeEvent
      public void onRightClickItem(RightClickItem event) {
         Level world = event.getLevel();
         if (world.isClientSide()) {
            Player player = event.getEntity();
            if (player.getItemInHand(InteractionHand.MAIN_HAND).getItem() == DragonStaffItem.DRAGON_STAFF
               || player.getItemInHand(InteractionHand.OFF_HAND).getItem() == DragonStaffItem.DRAGON_STAFF) {
               if (!KoboldEntity.tribeUiMembers.isEmpty()) {
                  this.openStructureCommand();
               }
            }
         }
      }

      /// Client only.
      void openStructureCommand() {
         DragonStaffClient.portOpenScreen();
      }

      @SubscribeEvent
      public void onRightClickBlock(RightClickBlock event) {
         Player player = event.getEntity();
         if (player.getItemInHand(InteractionHand.MAIN_HAND).getItem() == DragonStaffItem.DRAGON_STAFF
            || player.getItemInHand(InteractionHand.OFF_HAND).getItem() == DragonStaffItem.DRAGON_STAFF) {
            Block block = event.getLevel().getBlockState(event.getPos()).getBlock();
            if (block instanceof BedBlock) {
               event.setCancellationResult(InteractionResult.FAIL);
               // old setResult(Result.DENY)
               event.setUseBlock(TriState.FALSE);
               event.setCanceled(true);
            }

            if (block instanceof ChestBlock) {
               event.setCancellationResult(InteractionResult.FAIL);
               event.setUseBlock(TriState.FALSE);
               event.setCanceled(true);
            }
         }
      }
   }
}
