package com.goonercraft.client.renderer;

import com.geckolib.model.GeoModel;
import com.goonercraft.entity.BeeEntity;
import net.minecraft.client.renderer.entity.EntityRendererProvider;

/**
 * Geckolib renderer for the bee girl ({@link BeeEntity}); all rendering logic
 * lives in {@link GirlRenderer}. Registered per entity type in the client
 * proxy with its {@code BeeNpcModel} and shadow radius.
 */
public class BeeRenderer extends GirlRenderer<BeeEntity> {
   public BeeRenderer(EntityRendererProvider.Context ctx, GeoModel<?> model, double shadowSize) {
      super(ctx, model, shadowSize);
   }
}
