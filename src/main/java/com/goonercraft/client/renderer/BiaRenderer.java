package com.goonercraft.client.renderer;

import com.geckolib.model.GeoModel;
import java.util.HashSet;
import net.minecraft.client.renderer.entity.EntityRendererProvider;

/**
 * Renderer for the Bia NPC.
 */
public class BiaRenderer extends GirlRenderer {
   public BiaRenderer(EntityRendererProvider.Context ctx, GeoModel<?> geoModel, double scaleFactor) {
      super(ctx, geoModel, scaleFactor);
   }

   @Override
   public HashSet<String> getBlacklistedBones() {
      return new HashSet<String>() {
         {
            this.add("boobs");
            this.add("booty");
            this.add("vagina");
            this.add("fuckhole");
            this.add("leaf7");
            this.add("leaf8");
         }
      };
   }
}
