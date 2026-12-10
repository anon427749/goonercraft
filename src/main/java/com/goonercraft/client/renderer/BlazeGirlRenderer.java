package com.goonercraft.client.renderer;

import com.geckolib.model.GeoModel;
import com.goonercraft.entity.BlazeGirlEntity;
import net.minecraft.client.renderer.entity.EntityRendererProvider;

/**
 * Geckolib renderer for the blaze girl ({@link BlazeGirlEntity}); all rendering logic lives in {@link GirlRenderer}.
 */
public class BlazeGirlRenderer extends GirlRenderer<BlazeGirlEntity> {
   public BlazeGirlRenderer(EntityRendererProvider.Context ctx, GeoModel<?> model, double shadowSize) {
      super(ctx, model, shadowSize);
   }
}
