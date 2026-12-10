package com.goonercraft.item;

import com.geckolib.animatable.GeoItem;
import com.geckolib.animatable.client.GeoRenderProvider;
import com.geckolib.animatable.instance.AnimatableInstanceCache;
import com.geckolib.animatable.manager.AnimatableManager;
import com.geckolib.renderer.GeoItemRenderer;
import com.geckolib.util.GeckoLibUtil;
import com.goonercraft.PortRegistries;
import java.util.Locale;
import java.util.function.Consumer;
import net.minecraft.world.item.Item;

/// 1.12 → 26.3: 26.3 items can only be created during registration, so [#WINCHESTER_ITEM] is assigned by [#register]
/// (like in 1.12, nothing calls `register()`; the field then stays null). The render provider uses [SummonItemRenderer]
/// (item model definition `items/winchester.json`).
/**
 * <b>Role.</b> The Winchester — a placeholder GeckoLib-animated item (registered
 * as {@code goonercraft:winchester}) with no gameplay logic yet.
 */
public class WinchesterItem extends Item implements GeoItem {
   public static WinchesterItem WINCHESTER_ITEM;
   private final AnimatableInstanceCache animationFactory = GeckoLibUtil.createInstanceCache(this);

   public WinchesterItem(Item.Properties properties) {
      super(properties);
   }

   public static void register() {
      // 1.12 translation key "winchester" (26.3: item.goonercraft.<name>); it had no listeners (old EVENT_BUS.register(WinchesterItem.class))
      PortRegistries.ITEMS.registerItem("winchester".toLowerCase(Locale.ROOT), p -> WINCHESTER_ITEM = new WinchesterItem(p));
   }

   @Override
   public void createGeoRenderer(Consumer<GeoRenderProvider> consumer) {
      consumer.accept(com.goonercraft.client.item.ItemRenderProviders.winchester());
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
}
