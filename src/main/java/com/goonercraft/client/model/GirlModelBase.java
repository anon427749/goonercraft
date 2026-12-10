package com.goonercraft.client.model;

import com.goonercraft.entity.anim.PortAnimationEvent;
import com.geckolib.animatable.GeoAnimatable;
import com.geckolib.cache.model.BakedGeoModel;
import com.geckolib.constant.dataticket.DataTicket;
import com.geckolib.model.GeoModel;
import com.geckolib.renderer.base.BoneSnapshots;
import com.geckolib.renderer.base.GeoRenderState;
import com.goonercraft.compat.PortGeo;
import com.goonercraft.entity.BaseGirlEntity;
import com.goonercraft.util.ServerWhitelistManager;
import java.util.HashMap;
import java.util.Map;
import javax.annotation.Nullable;
import net.minecraft.resources.Identifier;

/**
 * Base class for geckolib girl models. Replaces geckolib's default animation
 * processor with the caching {@link GirlAnimationProcessor} (via reflection on
 * the private {@code animationProcessor} field — keep the field name in sync
 * with the geckolib version) and re-registers all top-level bones after each
 * model load so the name-based bone cache stays correct.
 * <p>
 * CLIENT-side only. {@link #getModel} throws {@link GeoModelException} when
 * the geo file is missing — model files must exist.
 */
/// GeckoLib 5 `GeoModel` keeping the GeckoLib 3 `AnimatedGeoModel` API:
///   - implement `getModelLocation(T)`, `getTextureLocation(T)`, `getAnimationFileLocation(T)` returning the OLD 1.12
///     locations (`PortIds.of("goonercraft", path)`); model/animation ids are converted with `PortGeo` here;
///   - override `setLivingAnimations(entity, uniqueID, event)` to change bones per frame through
///     `getAnimationProcessor().getBone(name)` ([PortBone], GeckoLib 3 semantics). It is called by the renderer
///     (`GirlRenderer`) at render time after the animations of the frame were applied.
public abstract class GirlModelBase<T extends GeoAnimatable> extends GeoModel<T> {
   /// Render data ticket holding the animatable of the pass (filled by `GirlRenderer`).
   public static final DataTicket<GeoAnimatable> PORT_ANIMATABLE = DataTicket.create("port_animatable", GeoAnimatable.class);
   private final Map<String, Boolean> portHidden = new HashMap<>();
   private final Map<String, float[]> portPivots = new HashMap<>();
   private GirlAnimationProcessor<T> portProcessor = new GirlAnimationProcessor<>();

   protected GirlModelBase() {
   }

   /// Old `getModelLocation(entity)` (1.12 path, e.g. `"goonercraft:geo/x.geo.json"`).
   public abstract Identifier getModelLocation(T entity);

   /// Old `getTextureLocation(entity)`.
   public abstract Identifier getTextureLocation(T entity);

   /// Old `getAnimationFileLocation(entity)` (1.12 path, e.g. `"goonercraft:animations/x.animation.json"`).
   public abstract Identifier getAnimationFileLocation(T entity);

   /// Old `setLivingAnimations(entity, uniqueID, event)`: per-frame bone changes (no-op by default).
   public void setLivingAnimations(T entity, Integer uniqueID, PortAnimationEvent event) {
   }

   @SuppressWarnings("unchecked")
   @Nullable
   protected T portAnimatable(GeoRenderState renderState) {
      return (T)renderState.getGeckolibData(PORT_ANIMATABLE);
   }

   /// Her resource in the skin she wears ([com.goonercraft.client.reskin.GirlSkinCache]), else `location`.
   protected Identifier portSkinned(T entity, Identifier location) {
      return entity instanceof com.goonercraft.entity.BaseGirlEntity girl ? com.goonercraft.client.reskin.GirlSkinCache.remap(girl, location) : location;
   }

   /// Her texture, in the skin she wears ([#portSkinned]).
   public Identifier portSkinnedTexture(T entity) {
      return this.portSkinned(entity, this.getTextureLocation(entity));
   }

   @Override
   public Identifier getModelResource(GeoRenderState renderState) {
      T entity = this.portAnimatable(renderState);
      Identifier location = this.portSkinned(entity, this.getModelLocation(entity));
      // Run-time models (ServerWhitelistManager) are looked up by their own id; asset models by their GeckoLib 5 id.
      return ServerWhitelistManager.portBakedModel(location) != null ? location : PortGeo.model(location.toString());
   }

   /// Her baked model as it is now (her outfit, her skin), without a render pass: the first person hand draws her arm
   /// while her body isn't drawn, and the last pass's model is stale after she strips or dresses.
   public BakedGeoModel portCurrentBakedModel(T entity) {
      Identifier location = this.portSkinned(entity, this.getModelLocation(entity));
      return this.getBakedModel(ServerWhitelistManager.portBakedModel(location) != null ? location : PortGeo.model(location.toString()));
   }

   /// Run-time models registered by [ServerWhitelistManager] first (GeckoLib 5's own cache is immutable), then GeckoLib's cache.
   @Override
   public BakedGeoModel getBakedModel(Identifier location) {
      BakedGeoModel runtime = ServerWhitelistManager.portBakedModel(location);
      return runtime != null ? runtime : super.getBakedModel(location);
   }

   @Override
   public Identifier getTextureResource(GeoRenderState renderState) {
      return this.portSkinnedTexture(this.portAnimatable(renderState));
   }

   @Override
   public Identifier getAnimationResource(T animatable) {
      return PortGeo.animation(this.portSkinned(animatable, this.getAnimationFileLocation(animatable)).toString());
   }

   /// The bones of the last render pass done with this model (GeckoLib 3: the shared processor's bones).
   public GirlAnimationProcessor<T> getAnimationProcessor() {
      return this.portProcessor;
   }

   /// The bones of the last render pass of `entity` (falls back to the model's last pass).
   @SuppressWarnings("unchecked")
   public GirlAnimationProcessor<T> getAnimationProcessor(Object entity) {
      if (entity instanceof BaseGirlEntity girl && girl.portClientData instanceof GirlAnimationProcessor<?> processor) {
         return (GirlAnimationProcessor<T>)processor;
      }

      return this.portProcessor;
   }

   /// Builds the bones of a render pass from the baked model and the animated snapshots; becomes the current processor.
   public GirlAnimationProcessor<T> portBuildProcessor(BakedGeoModel model, BoneSnapshots snapshots) {
      this.portProcessor = new GirlAnimationProcessor<>(model, snapshots, this.portHidden, this.portPivots);
      return this.portProcessor;
   }

   /// Writes the processor's bone values back into the GeckoLib snapshots of the pass.
   public void portWriteBack(GirlAnimationProcessor<?> processor, BoneSnapshots snapshots) {
      processor.portWriteBack(snapshots);
   }
}
