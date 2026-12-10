package com.goonercraft.client.renderer;

import com.goonercraft.client.model.AmalythCrystalModel;
import com.goonercraft.client.model.GirlAnimationProcessor;
import com.goonercraft.client.model.PortBone;
import com.goonercraft.item.AmalythCrystalItem;

/// Item renderer of Amalyth's crystal: the plinth and claws lit like any item, the crystal itself (`glow`: its core
/// and both wire frames) full bright, so it glows in the dark like an end crystal; brighter still while he holds it up.
public class AmalythCrystalRenderer extends PortGeoItemRenderer<AmalythCrystalItem> {
   static final int FULL_BRIGHT = 0xF000F0;

   public AmalythCrystalRenderer() {
      super(new AmalythCrystalModel());
   }

   @Override
   public void render(GirlAnimationProcessor<?> model, AmalythCrystalItem crystal, float partialTicks, float r, float g, float b, float a) {
      if (model.topLevelBones().isEmpty()) {
         return;
      }

      PortGeoBuffer buffer = this.portBuffer;
      PortBone top = model.topLevelBones().get(0);
      PortBone glow = null;
      buffer.begin(PortGeoBuffer.QUADS);
      MATRIX_STACK.push();
      MATRIX_STACK.translate(top);
      MATRIX_STACK.moveToPivot(top);
      MATRIX_STACK.rotate(top);
      MATRIX_STACK.scale(top);
      MATRIX_STACK.moveBackFromPivot(top);
      for (PortBone bone : top.childBones) {
         if ("glow".equals(bone.getName())) {
            glow = bone;
         } else {
            this.renderRecursively(buffer, bone, r, g, b, a);
         }
      }

      buffer.draw();
      if (glow != null) {
         PortGeoBuffer lit = new PortGeoBuffer(buffer.poseStack(), buffer.collector(), FULL_BRIGHT, buffer.packedOverlay(), this::portRenderType);
         lit.bindTexture(buffer.boundTexture());
         lit.begin(PortGeoBuffer.QUADS);
         this.renderRecursively(lit, glow, r, g, b, a);
         lit.draw();
      }

      MATRIX_STACK.pop();
   }
}
