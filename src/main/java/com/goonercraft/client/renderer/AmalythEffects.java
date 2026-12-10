package com.goonercraft.client.renderer;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.goonercraft.compat.PortIds;
import com.goonercraft.entity.AmalythEntity;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.client.event.SubmitCustomGeometryEvent;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/// CLIENT: Amalyth's spell effects, drawn in the world (game-bus listener, registered in `RenderHandler`):
/// - her magic circle ([AmalythEntity#CIRCLES]): where she casts her teleport and where she will land, flat glowing
///   (translucent, full bright) layers on the ground (`textures/entity/amalyth/circle_*.png`, painted by tools/amalyth_effects.py) - a
///   soft glow, the runed outer ring, the hexagram and the glyph ring, each turning its own way, and a small copy of
///   the glyph ring hovering above, turning against it. It opens over 8 ticks and fades over its last 15;
/// (her attacks' warnings are drawn by BossFxRenderer, from the fight's telegraphs).
/// Circles carry a facing and a size: flat on the ground (her teleport) or upright towards him (her air breath, the
/// small circles of her barrage).
public class AmalythEffects {
   static final Identifier GLOW = PortIds.of("goonercraft", "textures/entity/amalyth/circle_glow.png");
   static final Identifier OUTER = PortIds.of("goonercraft", "textures/entity/amalyth/circle_outer.png");
   static final Identifier MIDDLE = PortIds.of("goonercraft", "textures/entity/amalyth/circle_middle.png");
   static final Identifier INNER = PortIds.of("goonercraft", "textures/entity/amalyth/circle_inner.png");
   static final float RADIUS = 2.6F;
   static final int OPEN = 8;
   static final int FADE = 15;
   static final int CONE_SIDES = 16;

   @SubscribeEvent
   public void onSubmit(SubmitCustomGeometryEvent event) {
      Minecraft mc = Minecraft.getInstance();
      if (mc.level == null) {
         return;
      }

      CameraRenderState camera = event.getLevelRenderState().cameraRenderState;
      float partial = camera.cameraEntityPartialTicks;
      float now = mc.level.getGameTime() + partial;
      for (AmalythEntity amalyth : mc.level.getEntitiesOfClass(AmalythEntity.class, new AABB(camera.pos, camera.pos).inflate(96.0))) {
         for (String circle : amalyth.getEntityData().get(AmalythEntity.CIRCLES).split("\\|")) {
            String[] f = circle.split(";");
            if (f.length == 9) {
               float age = now - Long.parseLong(f[3]);
               int life = Integer.parseInt(f[4]);
               if (age >= 0.0F && age < life) {
                  Vec3 at = new Vec3(Double.parseDouble(f[0]), Double.parseDouble(f[1]), Double.parseDouble(f[2]));
                  Vector3f normal = new Vector3f(Float.parseFloat(f[5]), Float.parseFloat(f[6]), Float.parseFloat(f[7]));
                  this.circle(event, at.subtract(camera.pos), age, life, normal, Float.parseFloat(f[8]));
               }
            }
         }

      }
   }

   void circle(SubmitCustomGeometryEvent event, Vec3 at, float age, int life, Vector3f normal, float scale) {
      float open = Math.min(1.0F, age / OPEN);
      float size = scale * RADIUS * (1.0F - (1.0F - open) * (1.0F - open));            // ease out
      float light = open * Math.min(1.0F, (life - age) / FADE);
      PoseStack poseStack = event.getPoseStack();
      poseStack.pushPose();
      poseStack.translate(at.x, at.y, at.z);
      poseStack.rotate(new Quaternionf().rotationTo(0.0F, 1.0F, 0.0F, normal.x, normal.y, normal.z));   // upright ones face him
      this.layer(event, GLOW, size * 1.15F, 0.0F, 0.0F, light * 0.8F);
      this.layer(event, OUTER, size, age * 2.0F, 0.01F, light);
      this.layer(event, MIDDLE, size * 0.86F, -age * 3.0F, 0.02F, light);
      this.layer(event, INNER, size * 0.55F, age * 5.0F, 0.03F, light);
      if (scale >= 1.0F) {
         this.layer(event, INNER, size * 0.3F, -age * 7.0F, 0.6F + 0.08F * Mth.sin(age * 0.2F), light * 0.7F);   // the hovering ring
      }
      poseStack.popPose();
   }

   /// One flat layer on the ground, `size` blocks from its centre to its edge, turned `degrees`, seen from both sides.
   void layer(SubmitCustomGeometryEvent event, Identifier texture, float size, float degrees, float height, float light) {
      int alpha = Mth.clamp((int)(255 * light), 0, 255);
      float cos = Mth.cos(degrees * Mth.DEG_TO_RAD) * size;
      float sin = Mth.sin(degrees * Mth.DEG_TO_RAD) * size;
      float[][] corners = {{-cos + sin, -sin - cos, 0, 0}, {-cos - sin, -sin + cos, 0, 1}, {cos - sin, sin + cos, 1, 1}, {cos + sin, sin - cos, 1, 0}};
      event.getSubmitNodeCollector().submitCustomGeometry(event.getPoseStack(), RenderTypes.entityTranslucentEmissive(texture), (pose, consumer) -> {
         for (int i = 0; i < 4; i++) {
            vertex(consumer, pose, corners[i], height, alpha);
         }

         for (int i = 3; i >= 0; i--) {
            vertex(consumer, pose, corners[i], height, alpha);
         }
      });
   }

   static void vertex(VertexConsumer consumer, PoseStack.Pose pose, float[] corner, float height, int alpha) {
      consumer.addVertex(pose, corner[0], height, corner[1]).setColor(255, 255, 255, alpha).setUv(corner[2], corner[3])
         .setOverlay(OverlayTexture.NO_OVERLAY).setLight(0xF000F0).setNormal(pose, 0.0F, 1.0F, 0.0F);
   }
}
