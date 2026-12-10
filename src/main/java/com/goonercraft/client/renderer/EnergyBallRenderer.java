package com.goonercraft.client.renderer;

import com.goonercraft.util.RgbaColor;
import com.goonercraft.compat.PortIds;
import com.goonercraft.entity.EnergyBallEntity;
import com.goonercraft.util.RotationHelper;
import com.mojang.blaze3d.vertex.PoseStack;
import javax.annotation.Nullable;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.Identifier;
import net.minecraft.util.LightCoordsUtil;

/**
 * Billboard renderer for the {@link EnergyBallEntity} energy ball: a translucent
 * cyan/magenta quad pair (outer + inner core) that always faces the player.
 * <p>
 * <b>Color animation.</b> At full scale (SCALE_1_0 == 1) the outer/inner
 * colors continuously lerp between cyan and magenta (sine of world time);
 * while shrinking (scale < 1, e.g. when the ball is consumed) both layers fade
 * from white-tinted to cyan, tracking the scale.
 * <p>
 * CLIENT-side render thread only. Position interpolation uses
 * {@link RotationHelper#lerpVec3dDouble} (PROGRESS lerp — correct for render
 * interpolation).
 */
public class EnergyBallRenderer extends EntityRenderer<EnergyBallEntity, EnergyBallRenderer.PortDragonState> {
   public static EnergyBallRenderer instance;
   static final RgbaColor COLOR_CYAN = new RgbaColor(0, 255, 251, 255);
   static final RgbaColor COLOR_MAGENTA = new RgbaColor(255, 0, 236, 255);
   static final RgbaColor COLOR_WHITE_ALPHA = new RgbaColor(255, 255, 255, 0);
   Minecraft mc = Minecraft.getInstance();

   public EnergyBallRenderer(EntityRendererProvider.Context ctx) {
      super(ctx);
      instance = this;
   }

   @Nullable
   protected Identifier getEntityTexture(EnergyBallEntity dragon) {
      return PortIds.of("goonercraft", "textures/entity/galath/energy_ball.png");
   }

   @Override
   public PortDragonState createRenderState() {
      return new PortDragonState();
   }

   @Override
   public void extractRenderState(EnergyBallEntity dragon, PortDragonState state, float partialTicks) {
      super.extractRenderState(dragon, state, partialTicks);
      state.portScale = dragon.renderScale;
      state.portTexture = GalathVfx.drawsBall(dragon) ? null : this.getEntityTexture(dragon);
      state.portTime = this.mc.level == null ? 0.0F : (float)this.mc.level.getGameTime() + partialTicks;
   }

   /**
    * Draws the energy ball relative to the local player: full-bright, 50%
    * alpha, billboarded against the player's view, two-layer quad with
    * animated colors (see class javadoc). Restores lighting/alpha state after.
    */
   /// Old `doRender`. 1.12 translated to `lerp(dragon) - lerp(player)` from the viewer, i.e. to the entity's own render
   /// position, which is where `poseStack` already is. Lighting off + full-bright lightmap → full-bright light coords.
   @Override
   public void submit(PortDragonState dragon, PoseStack poseStack, SubmitNodeCollector submitNodeCollector, CameraRenderState camera) {
      super.submit(dragon, poseStack, submitNodeCollector, camera);
      if (dragon.portTexture == null) {
         return;
      }

      poseStack.pushPose();
      // old rotate(180 - playerViewY, Y) + rotate(-playerViewX, X): face the camera
      poseStack.rotate(camera.orientation);
      poseStack.scale((float)dragon.portScale, (float)dragon.portScale, (float)dragon.portScale);
      PortGeoBuffer buffer = new PortGeoBuffer(poseStack, submitNodeCollector, LightCoordsUtil.FULL_BRIGHT, OverlayTexture.NO_OVERLAY, RenderTypes::entityCutout);
      buffer.bindTexture(dragon.portTexture);
      RgbaColor outerColor;
      RgbaColor innerColor;
      if (dragon.portScale == 1.0) {
         float time = dragon.portTime;
         double lerpProgress = 0.5 * Math.sin(time * 0.5) + 0.5;
         outerColor = RotationHelper.lerpColor(COLOR_CYAN, COLOR_MAGENTA, lerpProgress);
         innerColor = RotationHelper.lerpColor(COLOR_MAGENTA, COLOR_CYAN, lerpProgress);
      } else {
         outerColor = RotationHelper.lerpColor(COLOR_WHITE_ALPHA, COLOR_CYAN, dragon.portScale);
         innerColor = RotationHelper.lerpColor(COLOR_WHITE_ALPHA, COLOR_CYAN, dragon.portScale);
      }

      buffer.begin(PortGeoBuffer.QUADS);
      this.renderDragonColor(buffer, outerColor, 0.0F);
      buffer.draw();
      buffer.begin(PortGeoBuffer.QUADS);
      poseStack.scale(0.75F, 0.75F, 0.75F);
      poseStack.translate(0.0F, 0.075F, 0.0F);
      this.renderDragonColor(buffer, innerColor, 0.001F);
      buffer.draw();
      poseStack.popPose();
   }

   /**
    * Emits one billboard quad (0.5x0.5) with the given color and a tiny z
    * offset to avoid z-fighting between the two layers.
    */
   void renderDragonColor(PortGeoBuffer buffer, RgbaColor color, float zOffset) {
      buffer.pos(-0.25, 0.0, zOffset).tex(0.0, 0.0).color(color.red, color.green, color.blue, color.alpha).endVertex();
      buffer.pos(0.25, 0.0, zOffset).tex(1.0, 0.0).color(color.red, color.green, color.blue, color.alpha).endVertex();
      buffer.pos(0.25, 0.5, zOffset).tex(1.0, 1.0).color(color.red, color.green, color.blue, color.alpha).endVertex();
      buffer.pos(-0.25, 0.5, zOffset).tex(0.0, 1.0).color(color.red, color.green, color.blue, color.alpha).endVertex();
   }

   public static class PortDragonState extends EntityRenderState {
      double portScale = 1.0;
      float portTime;
      @Nullable
      Identifier portTexture;
   }

}
