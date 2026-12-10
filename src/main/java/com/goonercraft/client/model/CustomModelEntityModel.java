package com.goonercraft.client.model;

import com.goonercraft.entity.anim.PortAnimationEvent;
import com.goonercraft.compat.PortIds;
import com.goonercraft.entity.CustomModelEntity;
import com.goonercraft.util.ServerWhitelistManager;
import javax.annotation.Nullable;
import net.minecraft.resources.Identifier;

/**
 * Geckolib model for {@link CustomModelEntity} (custom model parts). The model/
 * texture resolve per-part from the server whitelist
 * ({@link ServerWhitelistManager}); item-model parts use the built-in
 * {@code cross} geo/texture instead. Animations are not used
 * ({@code setLivingAnimations} is empty) — the pose comes from the bone
 * attachment logic in {@code CustomModelRenderer}.
 * <p>
 * CLIENT-side render thread only.
 */
public class CustomModelEntityModel extends GirlModelBase<CustomModelEntity> {
   @Override
   public Identifier getModelLocation(CustomModelEntity sceneEntity) {
      return sceneEntity.isItemModel ? PortIds.of("goonercraft", "geo/cross.geo.json") : ServerWhitelistManager.getModelResource(sceneEntity.getModelCode());
   }

   @Override
   public Identifier getTextureLocation(CustomModelEntity sceneEntity) {
      return sceneEntity.isItemModel ? PortIds.of("goonercraft", "textures/cross.png") : ServerWhitelistManager.getModelTexture(sceneEntity.getModelCode());
   }

   @Override
   public Identifier getAnimationFileLocation(CustomModelEntity sceneEntity) {
      return PortIds.of("goonercraft", "animations/slime/slime.animation.json");
   }

   @Override
   public void setLivingAnimations(CustomModelEntity sceneEntity, Integer uniqueID, @Nullable PortAnimationEvent event) {
   }

}
