package com.goonercraft.client.renderer;

import com.geckolib.model.GeoModel;
import com.goonercraft.entity.JennyEntity;
import net.minecraft.client.renderer.entity.EntityRendererProvider;

/**
 * Geckolib renderer for the Jenny NPC ({@link JennyEntity}); all rendering
 * logic lives in {@link GirlRenderer}.
 */
public class JennyRenderer extends GirlRenderer<JennyEntity> {
   public JennyRenderer(EntityRendererProvider.Context ctx, GeoModel<?> model, double shadowSize) {
      super(ctx, model, shadowSize);
   }
}