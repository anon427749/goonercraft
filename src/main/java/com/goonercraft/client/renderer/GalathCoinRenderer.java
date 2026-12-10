package com.goonercraft.client.renderer;

import com.geckolib.cache.model.GeoQuad;
import com.geckolib.cache.model.GeoVertex;
import com.geckolib.cache.model.cuboid.GeoCube;
import com.goonercraft.client.model.PortBone;
import com.goonercraft.client.model.GalathCoinModel;
import com.goonercraft.client.model.GirlAnimationProcessor;
import com.goonercraft.item.GalathCoinItem;
import com.goonercraft.util.RotationHelper;
import com.goonercraft.util.Vector3fSpecial;
import net.minecraft.client.Minecraft;
import net.minecraft.nbt.CompoundTag;
import org.joml.Vector3f;
import org.joml.Vector4f;

/// 1.12 → 26.3: the second pass (bone "pentagram", drawn without normals and lighting with the lightmap set to
/// [#getCoinScale]) is submitted through its own [PortGeoBuffer] whose packed light is that lightmap value (same
/// `block | sky << 16` format as `OpenGlHelper.setLightmapTextureCoords`); its vertices keep the default up normal.
/// When `com.goonercraft.item.GalathCoinItem.clientOwned` the pass uses the normal light like 1.12.
/**
 * Item renderer for the Galath coin: renders the geckolib coin model with a
 * red tint, a special "pentagram" bone, and animation states driven by the
 * player's persistent NBT timestamps.
 * <p>
 * <b>Animation.</b> While held, the coin alternates between an activation
 * spin-up and a deactivation fade over 2-second windows (timestamps
 * {@code goonercraft:galath_coin_activation_time}/{@code _deactivation_time}):
 * during spin the lightmap/scale value is 240 -> 120 and the tint goes
 * bright -> dark; during fade it reverses. Idle (not held) coins bob with a
 * sine and stay bright red.
 * <p>
 * CLIENT-side render thread only. The pentagram bone is drawn in a separate
 * full-bright pass with per-vertex tint; the rest uses normal lighting.
 */
public class GalathCoinRenderer extends PortGeoItemRenderer<GalathCoinItem> {
   /// Her horn's ember veins (they were the coin's pink pentagram).
   public static final Vector3fSpecial COIN_COLOR = new Vector3fSpecial(1.0F, 0.38F, 0.1F);
   public static final Vector3fSpecial COIN_COLOR_DARK = new Vector3fSpecial(0.44705883F, 0.44705883F, 0.44705883F);
   public static final float ROTATION_SPEED = 240.0F;
   public static final float ROTATION_AMPLITUDE = 120.0F;
   static final float BOB_SPEED = 0.05F;
   static final Minecraft mc = Minecraft.getInstance();
   boolean isFlipping = false;
   Vector3fSpecial currentTint;

   public GalathCoinRenderer() {
      super(new GalathCoinModel());
   }

   /**
    * Custom render pass: draws all bones except the pentagram with normal
    * lighting, then draws the pentagram bone full-bright in a separate tinted
    * pass (lightmap + color from {@link #getCoinColor()}), driven by the
    * current spin/fade state. Resets culling/lighting state afterwards.
    */
   /// Old `render(model, animatable, partialTicks, red, green, blue, alpha)` (the 1.12 parameter names were shifted).
   @Override
   public void render(GirlAnimationProcessor<?> model, GalathCoinItem coin, float r, float g, float b, float a, float ticks) {
      PortGeoBuffer buffer = this.portBuffer;
      buffer.begin(PortGeoBuffer.QUADS);
      PortBone pentagramBone = null;
      this.isFlipping = false;
      PortBone topBone = model.topLevelBones().get(0);
      MATRIX_STACK.push();
      MATRIX_STACK.translate(topBone);
      MATRIX_STACK.moveToPivot(topBone);
      MATRIX_STACK.rotate(topBone);
      MATRIX_STACK.scale(topBone);
      MATRIX_STACK.moveBackFromPivot(topBone);

      for (PortBone bone : topBone.childBones) {
         if ("pentagram".equals(bone.getName())) {
            pentagramBone = bone;
         } else {
            this.renderRecursively(buffer, bone, g, b, a, ticks);
         }
      }

      buffer.draw();
      float lightmapValue = this.getCoinScale(r);
      this.currentTint = this.getCoinColor();
      int light = buffer.packedLight();
      if (!com.goonercraft.item.GalathCoinItem.clientOwned) {
         // old OpenGlHelper.setLightmapTextureCoords(lightmapTexUnit, lightmapValue, lightmapValue) + disableLighting
         light = (int)lightmapValue & 0xFFFF | ((int)lightmapValue & 0xFFFF) << 16;
      }

      PortGeoBuffer glow = new PortGeoBuffer(buffer.poseStack(), buffer.collector(), light, buffer.packedOverlay(), this::portRenderType);
      glow.bindTexture(buffer.boundTexture());
      glow.begin(PortGeoBuffer.QUADS);
      this.isFlipping = true;
      if (pentagramBone != null) {
         this.renderRecursively(glow, pentagramBone, g, b, a, ticks);
      }

      glow.draw();
      MATRIX_STACK.pop();
   }

   /**
    * Resolves the coin's scale/brightness value: 120 (full-bright) while
    * spinning up, 240 (dim) while fading, else a sine bob for idle coins; in
    * debug mode it is pinned to 120.
    */
   float getCoinScale(float partialTicks) {
      if (mc.player.getMainHandItem() != this.currentItemStack && mc.player.getOffhandItem() != this.currentItemStack) {
         return this.getCoinBob(partialTicks);
      } else {
         long now = System.currentTimeMillis();
         CompoundTag nbt = mc.player.getPersistentData();
         long activationTime = nbt.getLongOr("goonercraft:galath_coin_activation_time", 0L);
         long deactivationTime = nbt.getLongOr("goonercraft:galath_coin_deactivation_time", 0L);
         if (activationTime != 0L) {
            return this.getCoinSpin(now, activationTime, partialTicks);
         } else if (deactivationTime != 0L) {
            return this.getCoinFade(now, deactivationTime, partialTicks);
         } else {
            return com.goonercraft.item.GalathCoinItem.clientOwned ? 120.0F : this.getCoinBob(partialTicks);
         }
      }
   }

   float getCoinFade(long now, long start, float partialTicks) {
      float elapsed = (float)(now - start);
      if (elapsed < 1000.0F) {
         return 120.0F;
      } else {
         return elapsed <= 3000.0F ? RotationHelper.lerp(120.0F, 240.0F, (elapsed - 1000.0F) / 2000.0F) : 240.0F;
      }
   }

   float getCoinSpin(long now, long start, float partialTicks) {
      float elapsed = (float)(now - start);
      if (elapsed < 1000.0F) {
         return 240.0F;
      } else {
         return elapsed <= 3000.0F ? RotationHelper.lerp(240.0F, 120.0F, (elapsed - 1000.0F) / 2000.0F) : 120.0F;
      }
   }

   /**
    * Resolves the coin's tint color: dark while spinning up (lerping back to
    * bright over 2s), bright while fading, static bright when idle.
    */
   Vector3fSpecial getCoinColor() {
      if (mc.player.getMainHandItem() != this.currentItemStack && mc.player.getOffhandItem() != this.currentItemStack) {
         return COIN_COLOR;
      } else {
         long now = System.currentTimeMillis();
         CompoundTag nbt = mc.player.getPersistentData();
         long activationTime = nbt.getLongOr("goonercraft:galath_coin_activation_time", 0L);
         long deactivationTime = nbt.getLongOr("goonercraft:galath_coin_deactivation_time", 0L);
         if (activationTime != 0L) {
            return this.getCoinColorDark(activationTime, now);
         } else if (deactivationTime != 0L) {
            return this.getCoinColor(deactivationTime, now);
         } else {
            return com.goonercraft.item.GalathCoinItem.clientOwned ? COIN_COLOR_DARK : COIN_COLOR;
         }
      }
   }

   Vector3fSpecial getCoinColor(long start, long now) {
      float elapsed = (float)(now - start);
      if (elapsed < 1000.0F) {
         return COIN_COLOR_DARK;
      } else {
         return elapsed <= 3000.0F ? RotationHelper.lerpVector3f(COIN_COLOR_DARK, COIN_COLOR, (elapsed - 1000.0F) / 2000.0F) : COIN_COLOR;
      }
   }

   Vector3fSpecial getCoinColorDark(long start, long now) {
      float elapsed = (float)(now - start);
      if (elapsed < 1000.0F) {
         return COIN_COLOR;
      } else {
         return elapsed <= 3000.0F ? RotationHelper.lerpVector3f(COIN_COLOR, COIN_COLOR_DARK, (elapsed - 1000.0F) / 2000.0F) : COIN_COLOR_DARK;
      }
   }

   float getCoinBob(float partialTicks) {
      return (float)(60.0 * Math.sin((mc.player.tickCount + partialTicks) * 0.05F) + 180.0);
   }

   void renderCoinQuads(PortGeoBuffer buffer, GeoCube cube) {
      for (GeoQuad quad : cube.quads()) {
         if (quad != null) {
            for (GeoVertex vertex : quad.vertices()) {
               Vector4f pos = new Vector4f(vertex.posX(), vertex.posY(), vertex.posZ(), 1.0F);
               MATRIX_STACK.getModelMatrix().transform(pos);
               buffer.pos(pos.x(), pos.y(), pos.z())
                  .tex(vertex.texU(), vertex.texV())
                  .color(this.currentTint.x, this.currentTint.y, this.currentTint.z, 1.0F)
                  .endVertex();
            }
         }
      }
   }

   /**
    * Cube pass: transforms vertices by the model matrix and emits them. In
    * flipping mode (pentagram pass) it emits tinted vertices without normals;
    * otherwise it computes and mirrors normals for zero-size cube faces (the
    * coin's flat quads) and emits lit vertices.
    */
   @Override
   public void renderCube(PortGeoBuffer buffer, GeoCube cube, float r, float g, float b, float alpha) {
      MATRIX_STACK.moveToPivot(cube);
      MATRIX_STACK.rotate(cube);
      MATRIX_STACK.moveBackFromPivot(cube);
      if (this.isFlipping) {
         this.renderCoinQuads(buffer, cube);
      } else {
         for (GeoQuad quad : cube.quads()) {
            if (quad != null) {
               Vector3f normal = portQuadNormal(cube, quad);

               for (GeoVertex vertex : quad.vertices()) {
                  Vector4f pos = new Vector4f(vertex.posX(), vertex.posY(), vertex.posZ(), 1.0F);
                  MATRIX_STACK.getModelMatrix().transform(pos);
                  buffer.pos(pos.x(), pos.y(), pos.z())
                     .tex(vertex.texU(), vertex.texV())
                     .color(r, g, b, alpha)
                     .normal(normal.x(), normal.y(), normal.z())
                     .endVertex();
               }
            }
         }
      }
   }
}
