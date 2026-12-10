package com.goonercraft.client.renderer;

import com.geckolib.model.GeoModel;
import com.goonercraft.entity.SelfEntity;
import java.util.HashSet;
import net.minecraft.client.renderer.entity.EntityRendererProvider;

/// Geckolib renderer for the player's own body in solo actions ([SelfEntity]); all rendering (tinted skin, condom, cum)
/// lives in [GirlRenderer]. In dick-only mode the torso's own cubes are skipped (its children - the dick - still draw).
public class SelfRenderer extends GirlRenderer<SelfEntity> {
   public SelfRenderer(EntityRendererProvider.Context ctx, GeoModel<?> model, double shadowSize) {
      super(ctx, model, shadowSize);
   }

   /// The player's own body has no name tag.
   @Override
   protected void renderNameTag(double x, double y, double z) {
   }

   /// His head only stays out of his own first-person view (not when another camera, e.g. a screenshot, looks at him).
   @Override
   protected boolean shouldRenderHead2() {
      return this.renderEntity instanceof SelfEntity self && self.skinOf != null   // another player's: always
         || mc.getCameraEntity() != mc.player || !mc.options.getCameraType().isFirstPerson();
   }

   /// Another player's body ([SelfEntity#skinOf]) wears his skin; the local player's own, the local player's.
   @Override
   protected net.minecraft.resources.Identifier getSkinTexture(SelfEntity self) {
      return self.skinOf != null ? TintedSkins.portSkinFor(this, self.skinOf, self.level()) : super.getSkinTexture(self);
   }

   @Override
   HashSet<String> getActiveBones(Boolean isPreview, boolean isNudeOutfit) {
      HashSet<String> bones = super.getActiveBones(isPreview, isNudeOutfit);
      if (this.renderEntity instanceof SelfEntity self && self.dickOnly) {
         bones.add("Torso2");
      }

      return bones;
   }
}
