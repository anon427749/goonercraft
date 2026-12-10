package com.goonercraft.client.renderer;

import com.geckolib.cache.model.GeoQuad;
import com.geckolib.cache.model.GeoVertex;
import com.geckolib.cache.model.cuboid.GeoCube;
import com.goonercraft.client.model.SummonItemModel;
import com.goonercraft.entity.BodyParts;
import com.goonercraft.item.WinchesterItem;
import com.goonercraft.client.util.DebugMode;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;
import org.joml.Vector4f;

/// 1.12 → 26.3: the GL lighting toggle around the draw is dropped (26.3 entity render types always shade by normal);
/// the manual tint of [#renderCube] is kept.
/**
 * Item renderer for the Winchester summoning staff ({@link WinchesterItem}):
 * geckolib model with a custom cube pass that (in non-debug mode) offsets each
 * cube's tint by its normal direction via
 * {@link BodyParts#offsetBonePosition}, creating a fake "depth shading" on the
 * model, and disables GL lighting so the shading reads as the only lighting.
 * <p>
 * CLIENT-side render thread only. Lighting is disabled per-render and
 * re-enabled afterwards — the GL light state must not leak into other
 * renders.
 */
public class SummonItemRenderer extends PortGeoItemRenderer<WinchesterItem> {
   static final Vec3 offsetVec = new Vec3(0.0, 1.0, 0.0);

   public SummonItemRenderer() {
      super(new SummonItemModel());
   }

   @Override
   public void render(WinchesterItem item, ItemStack stack) {
      this.renderSummonItem(item, stack);
   }

   public void renderSummonItem(WinchesterItem item, ItemStack stack) {
      // old: if (the first DebugMode debug value == 0.0F) GlStateManager.disableLighting(); ... enableLighting()
      super.render(item, stack);
   }

   /**
    * Cube pass: transforms normals (mirroring them for zero-size cube faces)
    * and emits tinted vertices. Tint = the render color offset by the normal
    * (fake lighting) when {@code DebugMode.devFloats[0] == 0}, else the plain render
    * color.
    */
   @Override
   public void renderCube(PortGeoBuffer buffer, GeoCube cube, float r, float g, float b, float alpha) {
      MATRIX_STACK.moveToPivot(cube);
      MATRIX_STACK.rotate(cube);
      MATRIX_STACK.moveBackFromPivot(cube);

      for (GeoQuad quad : cube.quads()) {
         if (quad != null) {
            Vector3f normal = portQuadNormal(cube, quad);
            Vec3 tint = DebugMode.devFloats[0] == 0.0F ? BodyParts.offsetBonePosition(new Vec3(r, g, b), normal, offsetVec) : new Vec3(r, g, b);

            for (GeoVertex vertex : quad.vertices()) {
               Vector4f matrixPos = new Vector4f(vertex.posX(), vertex.posY(), vertex.posZ(), 1.0F);
               MATRIX_STACK.getModelMatrix().transform(matrixPos);
               buffer.pos(matrixPos.x(), matrixPos.y(), matrixPos.z())
                  .tex(vertex.texU(), vertex.texV())
                  .color((float)tint.x, (float)tint.y, (float)tint.z, alpha)
                  .normal(normal.x(), normal.y(), normal.z())
                  .endVertex();
            }
         }
      }
   }
}
