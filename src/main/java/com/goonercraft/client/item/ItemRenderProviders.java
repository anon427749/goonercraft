package com.goonercraft.client.item;

import com.geckolib.animatable.client.GeoRenderProvider;
import com.geckolib.renderer.GeoItemRenderer;
import com.goonercraft.client.renderer.AlliesLampRenderer;
import com.goonercraft.client.renderer.AmalythCrystalRenderer;
import com.goonercraft.client.renderer.DragonStaffRenderer;
import com.goonercraft.client.renderer.GalathCoinRenderer;
import com.goonercraft.client.renderer.KoboldEggItemRenderer;
import com.goonercraft.client.renderer.SummonItemRenderer;
import java.util.function.Supplier;

/// The GeckoLib item render providers of the mod's items (their `createGeoRenderer`): kept here so the common item
/// classes never name a renderer. Each provider makes its renderer on first use.
public final class ItemRenderProviders {
   private ItemRenderProviders() {
   }

   /// [com.goonercraft.item.AlliesLampItem]
   public static GeoRenderProvider alliesLamp() {
      return lazy(AlliesLampRenderer::new);
   }

   /// [com.goonercraft.item.AmalythCrystalItem]
   public static GeoRenderProvider amalythCrystal() {
      return lazy(AmalythCrystalRenderer::new);
   }

   /// [com.goonercraft.item.DragonStaffItem]
   public static GeoRenderProvider dragonStaff() {
      return lazy(DragonStaffRenderer::new);
   }

   /// [com.goonercraft.item.GalathCoinItem]
   public static GeoRenderProvider galathCoin() {
      return lazy(GalathCoinRenderer::new);
   }

   /// [com.goonercraft.item.KoboldEggItem]
   public static GeoRenderProvider koboldEgg() {
      return lazy(KoboldEggItemRenderer::new);
   }

   /// [com.goonercraft.item.WinchesterItem]
   public static GeoRenderProvider winchester() {
      return lazy(SummonItemRenderer::new);
   }

   private static GeoRenderProvider lazy(Supplier<? extends GeoItemRenderer<?>> factory) {
      return new GeoRenderProvider() {
         private GeoItemRenderer<?> renderer;

         @Override
         public GeoItemRenderer<?> getGeoItemRenderer() {
            if (this.renderer == null) {
               this.renderer = factory.get();
            }

            return this.renderer;
         }
      };
   }
}
