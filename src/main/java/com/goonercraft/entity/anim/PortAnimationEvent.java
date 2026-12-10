package com.goonercraft.entity.anim;

import com.geckolib.animatable.GeoAnimatable;
import com.geckolib.animation.AnimationController;
import com.geckolib.animation.state.AnimationTest;
import com.geckolib.constant.DataTickets;
import com.geckolib.renderer.base.GeoRenderState;
import java.util.ArrayList;
import java.util.List;

/// GeckoLib 3 `AnimationEvent` replacement, used both by the entity animation predicates
/// (`animationPredicate(PortAnimationEvent<E> event)`, built from GeckoLib 5's `AnimationTest`) and by the model hook
/// `GirlModelBase.setLivingAnimations(entity, id, event)`.
///
/// Common code (the entities' predicates are in common classes): the client render state is read by [#stateReader],
/// which the client installs (`client.model.PortRenderStates`), so this class names no client class.
public class PortAnimationEvent<T extends GeoAnimatable> {
   /// Copies what the predicates need from the render state (living entity / girl render states are client classes).
   public interface StateReader {
      void read(GeoRenderState renderState, PortEntityModelData data);
   }

   public static StateReader stateReader = (renderState, data) -> {
   };

   private final T animatable;
   private final GeoRenderState renderState;
   private final AnimationController<T> controller;
   private final List<Object> extraData = new ArrayList<>();
   private final PortEntityModelData modelData;

   public PortAnimationEvent(AnimationTest<T> test) {
      this(test.animatable(), test.renderState(), test.controller());
   }

   public PortAnimationEvent(T animatable, GeoRenderState renderState, AnimationController<T> controller) {
      this.animatable = animatable;
      this.renderState = renderState;
      this.controller = controller;
      PortEntityModelData data = new PortEntityModelData();
      if (renderState != null) {
         stateReader.read(renderState, data);
      }

      this.modelData = data;
      this.extraData.add(data);
   }

   /// The controller being evaluated (all controllers of the base entities are [GirlAnimationController]); null for model hooks.
   public GirlAnimationController<T> getController() {
      return (GirlAnimationController<T>)this.controller;
   }

   public T getAnimatable() {
      return this.animatable;
   }

   public GeoRenderState getRenderState() {
      return this.renderState;
   }

   public float getPartialTick() {
      return this.renderState.getPartialTick();
   }

   /// GeckoLib 3 meaning: `limbSwingAmount` outside (-0.15, 0.15); GeckoLib 5 decides via the walk animation speed.
   public boolean isMoving() {
      return this.renderState.getOrDefaultGeckolibData(DataTickets.IS_MOVING, false);
   }

   public float getLimbSwing() {
      return this.modelData.limbSwing;
   }

   public float getLimbSwingAmount() {
      return this.modelData.limbSwingAmount;
   }

   public List<Object> getExtraData() {
      return this.extraData;
   }

   /// Old `getExtraDataOfType(EntityModelData.class)` → `getExtraDataOfType(PortEntityModelData.class)`.
   public <D> List<D> getExtraDataOfType(Class<D> type) {
      List<D> out = new ArrayList<>();

      for (Object data : this.extraData) {
         if (type.isInstance(data)) {
            out.add(type.cast(data));
         }
      }

      return out;
   }
}
