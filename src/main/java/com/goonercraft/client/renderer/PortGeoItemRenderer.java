package com.goonercraft.client.renderer;

import com.geckolib.animatable.GeoAnimatable;
import com.geckolib.cache.model.GeoQuad;
import com.geckolib.cache.model.GeoVertex;
import com.geckolib.cache.model.cuboid.GeoCube;
import com.geckolib.constant.DataTickets;
import com.geckolib.constant.dataticket.DataTicket;
import com.geckolib.model.GeoModel;
import com.geckolib.renderer.GeoItemRenderer;
import com.geckolib.renderer.base.BoneSnapshots;
import com.geckolib.renderer.base.GeoRenderState;
import com.geckolib.renderer.base.RenderPassInfo;
import com.goonercraft.entity.anim.PortAnimationEvent;
import com.goonercraft.client.model.PortBone;
import com.goonercraft.client.model.PortMatrixStack;
import com.goonercraft.client.model.GirlAnimationProcessor;
import com.goonercraft.client.model.GirlModelBase;
import javax.annotation.Nullable;
import net.minecraft.client.renderer.OrderedSubmitNodeCollector;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import org.joml.Vector3f;
import org.joml.Vector4f;

/// GeckoLib 5 item renderer keeping the GeckoLib 3 `GeoItemRenderer` drawing API of the 1.12 item renderers.
///
/// GeckoLib 5 hooks it through the item's `GeoRenderProvider` (`createGeoRenderer`) and an item model definition
/// `{"type": "minecraft:special", "model": {"type": "geckolib:geckolib"}}`. At submit time the animated bones of the
/// pass become a [GirlAnimationProcessor] of [PortBone]s (the model's `setLivingAnimations` hook runs first), then the old chain
/// [#render(Item, ItemStack)] → [#render(GirlAnimationProcessor, Item, float, float, float, float, float)] → [#renderRecursively]
/// → [#renderCube] draws the cubes with [#MATRIX_STACK] into a [PortGeoBuffer] (old Tessellator), whose pose stack is
/// the old GL matrix (already moved by GeckoLib's `translate(0.5, 0.51, 0.5)`, like GeckoLib 3).
/// GL state toggles (cull, rescale normal, lighting) are dropped.
public abstract class PortGeoItemRenderer<T extends Item & GeoAnimatable> extends GeoItemRenderer<T> {
   /// GeckoLib 3 `IGeoRenderer.MATRIX_STACK` of the item renderers (separate from the entity one: items are drawn in
   /// the middle of entity passes).
   public static final PortMatrixStack MATRIX_STACK = new PortMatrixStack();
   /// The stack being rendered (filled at extraction).
   public static final DataTicket<ItemStack> PORT_ITEM_STACK = DataTicket.create("port_item_stack", ItemStack.class);
   /// The buffer of the running pass (old `Tessellator.getInstance().getBuffer()`).
   public static PortGeoBuffer tempBuffer;
   /// GeckoLib 3 `currentItemStack`.
   protected ItemStack currentItemStack = ItemStack.EMPTY;
   /// The buffer of the running pass.
   protected PortGeoBuffer portBuffer;
   /// The bones of the running pass.
   protected GirlAnimationProcessor<T> portProcessor = new GirlAnimationProcessor<>();
   @Nullable
   protected RenderPassInfo<GeoRenderState> portPass;

   protected PortGeoItemRenderer(GeoModel<T> model) {
      super(model);
   }

   @Override
   public void addRenderData(T animatable, @Nullable GeoItemRenderer.RenderData renderData, GeoRenderState renderState, float partialTick) {
      renderState.addGeckolibData(GirlModelBase.PORT_ANIMATABLE, animatable);
      if (renderData != null) {
         renderState.addGeckolibData(PORT_ITEM_STACK, renderData.itemStack());
      }
   }

   @Override
   public @Nullable RenderType getRenderType(GeoRenderState renderState, Identifier texture) {
      return this.portRenderType(texture);
   }

   /// Render type of the geometry drawn through [PortGeoBuffer] (1.12 drew items without culling, with blending).
   protected RenderType portRenderType(Identifier texture) {
      return PortRenderTypes.entityTranslucent(texture);   // no OIT: keeps depth writes like 1.12
   }

   /// The model's texture (old `getTextureLocation(animatable)`).
   @SuppressWarnings("unchecked")
   public Identifier getTextureLocation(T animatable) {
      return ((GirlModelBase<T>)this.getGeoModel()).getTextureLocation(animatable);
   }

   /// Old `bindTexture(location)`: texture of the next `draw()` of the running buffer.
   protected void bindTexture(Identifier location) {
      this.portBuffer.bindTexture(location);
   }

   @SuppressWarnings("unchecked")
   @Override
   public void adjustModelBonesForRender(RenderPassInfo<GeoRenderState> renderPassInfo, BoneSnapshots snapshots) {
      if (!(this.getGeoModel() instanceof GirlModelBase<?> rawModel)) {
         this.portProcessor = new GirlAnimationProcessor<>();
         return;
      }

      GirlModelBase<T> model = (GirlModelBase<T>)rawModel;
      GeoRenderState state = renderPassInfo.renderState();
      T animatable = (T)state.getGeckolibData(GeoItemRenderer.CURRENT_ITEM);
      this.portProcessor = model.portBuildProcessor(renderPassInfo.model(), snapshots);
      Long id = state.getGeckolibData(DataTickets.ANIMATABLE_INSTANCE_ID);
      model.setLivingAnimations(animatable, id == null ? 0 : id.intValue(), new PortAnimationEvent<>(animatable, state, null));
      model.portWriteBack(this.portProcessor, snapshots);
   }

   @SuppressWarnings("unchecked")
   @Override
   public void submitRenderTasks(RenderPassInfo<GeoRenderState> renderPassInfo, OrderedSubmitNodeCollector renderTasks, @Nullable RenderType renderType) {
      if (renderType == null) {
         return;
      }

      GeoRenderState state = renderPassInfo.renderState();
      T animatable = (T)state.getGeckolibData(GeoItemRenderer.CURRENT_ITEM);
      ItemStack stack = state.getOrDefaultGeckolibData(PORT_ITEM_STACK, ItemStack.EMPTY);
      renderPassInfo.renderPosed(() -> {
         if (animatable == null) {
            return;
         }

         this.portPass = renderPassInfo;
         this.portBuffer = new PortGeoBuffer(renderPassInfo.poseStack(), renderTasks, renderPassInfo.packedLight(), renderPassInfo.packedOverlay(), this::portRenderType);
         tempBuffer = this.portBuffer;
         this.render(animatable, stack);
         this.portPass = null;
      });
   }

   /// Old GeckoLib 3 `render(animatable, itemStack)` (the TEISR entry point): binds the model texture and draws the
   /// bones of the pass. GeckoLib 3 drew items with partial tick 0 and the item's render colour (white).
   public void render(T animatable, ItemStack itemStack) {
      this.currentItemStack = itemStack;
      MATRIX_STACK.portReset();
      this.bindTexture(this.getTextureLocation(animatable));
      int color = this.portPass == null ? -1 : this.portPass.renderColor();
      this.render(
         this.portProcessor,
         animatable,
         0.0F,
         (color >> 16 & 0xFF) / 255.0F,
         (color >> 8 & 0xFF) / 255.0F,
         (color & 0xFF) / 255.0F,
         (color >>> 24 & 0xFF) / 255.0F
      );
   }

   /// Old `IGeoRenderer.render(model, animatable, partialTicks, red, green, blue, alpha)`.
   public void render(GirlAnimationProcessor<?> model, T animatable, float partialTicks, float red, float green, float blue, float alpha) {
      this.renderEarly(animatable, partialTicks, red, green, blue, alpha);
      this.renderLate(animatable, partialTicks, red, green, blue, alpha);
      PortGeoBuffer buffer = this.portBuffer;
      buffer.begin(PortGeoBuffer.QUADS);

      for (PortBone bone : model.topLevelBones()) {
         this.renderRecursively(buffer, bone, red, green, blue, alpha);
      }

      buffer.draw();
      this.renderAfter(animatable, partialTicks, red, green, blue, alpha);
   }

   /// GeckoLib 3 `renderEarly` hook.
   public void renderEarly(T animatable, float partialTicks, float red, float green, float blue, float alpha) {
   }

   /// GeckoLib 3 `renderLate` hook.
   public void renderLate(T animatable, float partialTicks, float red, float green, float blue, float alpha) {
   }

   /// GeckoLib 3 `renderAfter` hook.
   public void renderAfter(T animatable, float partialTicks, float red, float green, float blue, float alpha) {
   }

   /// GeckoLib 3 `renderRecursively(buffer, bone, r, g, b, a)`.
   public void renderRecursively(PortGeoBuffer buffer, PortBone bone, float red, float green, float blue, float alpha) {
      MATRIX_STACK.push();
      MATRIX_STACK.translate(bone);
      MATRIX_STACK.moveToPivot(bone);
      MATRIX_STACK.rotate(bone);
      MATRIX_STACK.scale(bone);
      MATRIX_STACK.moveBackFromPivot(bone);
      if (!bone.isHidden) {
         for (GeoCube cube : bone.childCubes) {
            MATRIX_STACK.push();
            this.renderCube(buffer, cube, red, green, blue, alpha);
            MATRIX_STACK.pop();
         }

         for (PortBone child : bone.childBones) {
            this.renderRecursively(buffer, child, red, green, blue, alpha);
         }
      }

      MATRIX_STACK.pop();
   }

   /// GeckoLib 3 `renderCube(buffer, cube, r, g, b, a)`.
   public void renderCube(PortGeoBuffer buffer, GeoCube cube, float red, float green, float blue, float alpha) {
      MATRIX_STACK.moveToPivot(cube);
      MATRIX_STACK.rotate(cube);
      MATRIX_STACK.moveBackFromPivot(cube);

      for (GeoQuad quad : cube.quads()) {
         if (quad != null) {
            Vector3f normal = portQuadNormal(cube, quad);

            for (GeoVertex vertex : quad.vertices()) {
               Vector4f pos = new Vector4f(vertex.posX(), vertex.posY(), vertex.posZ(), 1.0F);
               MATRIX_STACK.getModelMatrix().transform(pos);
               buffer.pos(pos.x(), pos.y(), pos.z())
                  .tex(vertex.texU(), vertex.texV())
                  .color(red, green, blue, alpha)
                  .normal(normal.x(), normal.y(), normal.z())
                  .endVertex();
            }
         }
      }
   }

   /// Transformed quad normal with the GeckoLib 3 fix for flat cubes (normals of zero-thickness faces point outwards).
   protected static Vector3f portQuadNormal(GeoCube cube, GeoQuad quad) {
      Vector3f normal = new Vector3f(quad.normalX(), quad.normalY(), quad.normalZ());
      MATRIX_STACK.getNormalMatrix().transform(normal);
      if ((cube.size().y == 0.0 || cube.size().z == 0.0) && normal.x() < 0.0F) {
         normal.x *= -1.0F;
      }

      if ((cube.size().x == 0.0 || cube.size().z == 0.0) && normal.y() < 0.0F) {
         normal.y *= -1.0F;
      }

      if ((cube.size().x == 0.0 || cube.size().y == 0.0) && normal.z() < 0.0F) {
         normal.z *= -1.0F;
      }

      return normal;
   }
}
