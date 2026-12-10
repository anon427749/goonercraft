package com.goonercraft.client.compat;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;
import net.minecraft.world.entity.LivingEntity;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/// Replacement for the 1.12 "draw an entity on a GUI" idiom
/// (`translate(x, y); scale(-s, s, s); rotate(180, Z); ... rotate(spin, Y); renderManager.renderEntity(e, 0, 0, 0, 0, partialTicks)`
/// with the entity's yaw / pitch zeroed). 26.3 draws entities into a picture-in-picture texture through
/// [GuiGraphicsExtractor#entity]; the old transform maps onto it with body yaw 180 (see [InventoryScreen]).
public final class PortGuiEntity {
   /// Preview girls are made only for drawing and never join a level, so they have no entity ID; 26.3's item model
   /// code reads it (`Entity.getId` throws when unassigned). They get unique negative IDs instead - never a real one.
   private static int nextPreviewId = -1_000_000;
   private PortGuiEntity() {
   }

   /// Draws `entity` with its feet at gui position (`x`, `y`), `scale` gui pixels per block, spun `spinDegrees`
   /// around the vertical axis and tilted `tiltDegrees` around X (both applied like the old `GlStateManager.rotate`).
   /// `partialTicks` is handed to the renderer unchanged (the mod passes marker values through it).
   public static void draw(GuiGraphicsExtractor g, int x, int y, float scale, LivingEntity entity, float partialTicks, float spinDegrees, float tiltDegrees) {
      if (entity == null || scale == 0.0F) {
         return;
      }

      float bodyRot = entity.yBodyRot;
      float bodyRotO = entity.yBodyRotO;
      float yaw = entity.getYRot();
      float yawO = entity.yRotO;
      float pitch = entity.getXRot();
      float pitchO = entity.xRotO;
      float headRot = entity.yHeadRot;
      float headRotO = entity.yHeadRotO;
      entity.yBodyRot = 0.0F;
      entity.yBodyRotO = 0.0F;
      entity.setYRot(0.0F);
      entity.yRotO = 0.0F;
      entity.setXRot(0.0F);
      entity.xRotO = 0.0F;
      entity.yHeadRot = 0.0F;
      entity.yHeadRotO = 0.0F;

      try {
         try {
            entity.getId();
         } catch (IllegalStateException unassigned) {
            entity.setId(nextPreviewId--);
         }

         EntityRenderDispatcher dispatcher = Minecraft.getInstance().getEntityRenderDispatcher();
         EntityRenderer<? super LivingEntity, ?> renderer = dispatcher.getRenderer(entity);
         EntityRenderState state = renderer.createRenderState(entity, partialTicks);
         state.shadowPieces.clear();
         state.outlineColor = 0;
         if (state instanceof LivingEntityRenderState living) {
            living.bodyRot = 180.0F;
            living.yRot = 0.0F;
            living.xRot = 0.0F;
         }

         float size = Math.abs(scale);
         int half = (int)Math.ceil(size * 2.0F) + 8;
         int x0 = x - half;
         int x1 = x + half;
         int y0 = y - half * 2;
         int y1 = y + half / 2;
         float centerX = (x0 + x1) / 2.0F;
         float centerY = (y0 + y1) / 2.0F;
         // old order: rotate(180, Z) ... rotate(spin, Y), rotate(tilt, X); body yaw 0 → 180 flips the X tilt
         Quaternionf rotation = new Quaternionf()
            .rotateZ((float)Math.PI)
            .rotateY(spinDegrees * ((float)Math.PI / 180.0F))
            .rotateX(-tiltDegrees * ((float)Math.PI / 180.0F));
         Vector3f translation = new Vector3f((x - centerX) / size, (y - centerY) / size, 0.0F);
         g.entity(state, size, translation, rotation, null, x0, y0, x1, y1);
      } finally {
         entity.yBodyRot = bodyRot;
         entity.yBodyRotO = bodyRotO;
         entity.setYRot(yaw);
         entity.yRotO = yawO;
         entity.setXRot(pitch);
         entity.xRotO = pitchO;
         entity.yHeadRot = headRot;
         entity.yHeadRotO = headRotO;
      }
   }
}
