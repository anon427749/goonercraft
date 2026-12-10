package com.goonercraft.client.renderer;

import com.geckolib.model.GeoModel;
import com.goonercraft.entity.BaseGirlEntity;
import net.minecraft.client.renderer.entity.EntityRendererProvider;

/**
 * Geckolib renderer for the girls built after the port on {@link com.goonercraft.client.model.OutfitGirlModel}
 * (enderwoman, villager woman, Amalyth); all rendering logic lives in {@link GirlRenderer}.
 */
public class OutfitGirlRenderer<T extends BaseGirlEntity> extends GirlRenderer<T> {
   public OutfitGirlRenderer(EntityRendererProvider.Context ctx, GeoModel<?> model, double shadowSize) {
      super(ctx, model, shadowSize);
   }
}
