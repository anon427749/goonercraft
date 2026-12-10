package com.goonercraft.client.renderer;

import com.geckolib.renderer.base.GeoRenderState;
import com.goonercraft.entity.BaseGirlEntity;
import java.util.ArrayList;
import java.util.List;
import javax.annotation.Nullable;
import net.minecraft.network.chat.Component;
import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;
import net.minecraft.world.phys.Vec3;

/// Render state of every [GirlRenderer] renderer. GeckoLib's mixin supplies the [GeoRenderState] data map on
/// `EntityRenderState` at runtime; the explicit `implements` only makes it visible to javac.
///
/// The renderers keep the 1.12 "render with the entity at hand" structure: [#portEntity] is the entity this state
/// was extracted from (only valid during the same frame, on the render thread).
public class PortGeoEntityState extends LivingEntityRenderState implements GeoRenderState {
   @Nullable
   public BaseGirlEntity portEntity;
   /// Old `EntityModelData.isSitting`.
   public boolean portSitting;
   /// Camera-relative render position the 1.12 code worked with (after `getBoneWorldPos` adjustments).
   public Vec3 portRenderOrigin = Vec3.ZERO;
   public float portPartialTick;
   /// False when the renderer's `doRenderEntity` did not reach `GirlRenderer.doRenderEntity` (the entity is not drawn this frame).
   public boolean portShouldRender;
   /// Labels requested with `renderLivingLabel` (camera-relative positions, like 1.12).
   public final List<PortLabel> portLabels = new ArrayList<>();

   public record PortLabel(Component text, Vec3 position) {
   }
}
