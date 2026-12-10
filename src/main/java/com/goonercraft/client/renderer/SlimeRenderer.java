package com.goonercraft.client.renderer;

import com.geckolib.model.GeoModel;
import java.util.HashSet;
import net.minecraft.client.renderer.entity.EntityRendererProvider;

/**
 * Renderer for the Slime NPC.
 */
public class SlimeRenderer extends GirlRenderer {
   public SlimeRenderer(EntityRendererProvider.Context ctx, GeoModel<?> geoModel, double scaleFactor) {
      super(ctx, geoModel, scaleFactor);
   }

   @Override
   public HashSet<String> getBlacklistedBones() {
      HashSet blacklisted = super.getBlacklistedBones();
      blacklisted.add("figure");
      return blacklisted;
   }
}
