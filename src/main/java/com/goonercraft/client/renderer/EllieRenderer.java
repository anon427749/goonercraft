package com.goonercraft.client.renderer;

import com.geckolib.model.GeoModel;
import com.goonercraft.entity.EllieEntity;
import net.minecraft.client.renderer.entity.EntityRendererProvider;

/**
 * Geckolib renderer for the Ellie NPC ({@link EllieEntity}); all rendering
 * logic lives in {@link GirlRenderer}.
 */
public class EllieRenderer extends GirlRenderer<EllieEntity> {
   public EllieRenderer(EntityRendererProvider.Context ctx, GeoModel<?> model, double shadowSize) {
      super(ctx, model, shadowSize);
   }
}
