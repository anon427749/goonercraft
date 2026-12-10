package com.goonercraft.client.renderer;

import com.goonercraft.client.model.PortBone;
import com.goonercraft.client.model.DragonStaffModel;
import com.goonercraft.client.model.GalathModel;
import com.goonercraft.compat.PortIds;
import com.goonercraft.entity.KoboldEntity;
import com.goonercraft.item.DragonStaffItem;
import com.goonercraft.util.VectorMath;
import com.goonercraft.util.RotationHelper;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector2f;
import org.joml.Vector3f;
import org.joml.Vector4d;

/// 1.12 → 26.3: GL matrix calls go to the pass's pose stack (`portBuffer.poseStack()`), the glass model is submitted
/// as model parts, `itemRenderer.renderItem(..., TransformType.NONE)` → [PortGeoBuffer#renderItem]; the 1.12 wool
/// metadata colours are the 26.3 coloured wool items.
/**
 * Item renderer for the dragon staff: renders the geckolib staff model plus a
 * spinning end-crystal on the {@code staff} bone, with a bob animation, a
 * screen-space sway from the holder's movement, and an orbiting
 * colored-wool-particle ring driven by {@link KoboldEntity#tribeUiMembers} bone data.
 * <p>
 * <b>Dual mode.</b> When {@code isRendering} (toggled from the
 * {@code StructureCommandScreen}) the particles are spread in the player's
 * view direction (ease-in-out toward the eye); otherwise they animate along
 * the bone chain. Wool colors encode particle ids.
 * <p>
 * CLIENT-side render thread only. {@link #renderRecursively} interrupts the
 * vanilla geckolib buffer (draws pending vertices) before applying the custom
 * bone transform — do not reorder the push/draw/transform sequence.
 */
public class DragonStaffRenderer extends PortGeoItemRenderer<DragonStaffItem> {
   private static final Identifier CRYSTAL_TEXTURE = PortIds.of("textures/entity/end_crystal/end_crystal.png");   // 1.12 path was endercrystal/endercrystal.png
   /// Old `GlStateManager.rotate(a, 1, 1, 1)` (GL normalises the axis).
   private static final Axis PORT_DIAGONAL = Axis.of(new Vector3f(1.0F, 1.0F, 1.0F).normalize());
   private final GalathModel crystalModel = new GalathModel();
   static boolean isRendering = false;
   Minecraft mc;
   Vector2f screenPos;
   double animationTicks = 0.0;
   Player player;
   ItemStack heldItem;
   static HashMap<ItemStack, Vector3f> n = new HashMap<>();

   public DragonStaffRenderer() {
      super(new DragonStaffModel());
      this.mc = Minecraft.getInstance();
   }

   public static boolean isRenderingStaff() {
      return isRendering;
   }

   public static void toggleStaffRendering() {
      isRendering = !isRendering;
   }

   @Override
   public void render(DragonStaffItem item, ItemStack stack) {
      this.renderStaffItem(item, stack);
   }

   /**
    * Entry point: locates the player holding this exact staff stack (main or
    * off hand), computes his screen-space movement vector, advances the
    * animation clock (paused when the game is paused) and delegates to the
    * geckolib pipeline. Stores the holder/stack for the recursive pass.
    */
   public void renderStaffItem(DragonStaffItem item, ItemStack stack) {
      Player holder = null;

      for (AbstractClientPlayer player : this.mc.level.players()) {
         if (player.getInventory().getNonEquipmentItems().contains(stack)) {
            holder = player;
            break;
         }

         if (player.getOffhandItem() == stack) {
            holder = player;
            break;
         }
      }

      if (holder != null) {
         double deltaX = holder.getX() - holder.xOld;
         double deltaZ = holder.getZ() - holder.zOld;
         double yawRadians = (Math.PI / 180.0) * holder.getYRot();
         this.screenPos = new Vector2f((float)(deltaX * Math.cos(yawRadians) + deltaZ * Math.sin(yawRadians)), (float)(-deltaX * Math.sin(yawRadians) + deltaZ * Math.cos(yawRadians)));
      } else {
         this.screenPos = new Vector2f(0.0F, 0.0F);
      }

      if (!Minecraft.getInstance().isPaused()) {
         this.animationTicks = Minecraft.getInstance().player.tickCount + this.portPartialTicks();
      }

      this.heldItem = stack;
      this.player = holder;
      super.render(item, stack);
   }

   /// Old `mc.getRenderPartialTicks()`.
   float portPartialTicks() {
      return this.mc.getDeltaTracker().getGameTimeDeltaPartialTick(false);
   }

   /**
    * Custom pass for the {@code staff} bone: flush pending geckolib vertices,
    * apply the bone transform, then draw the bobbing crystal (rotation
    * accumulates the holder's movement per frame in the static map {@code n}
    * keyed by ItemStack) and the orbiting wool particles. Re-binds the staff
    * texture and restarts the buffer for the remaining bones.
    */
   @Override
   public void renderRecursively(PortGeoBuffer buffer, PortBone bone, float r, float g, float b, float a) {
      if ("staff".equals(bone.getName())) {
         PoseStack poseStack = buffer.poseStack();
         poseStack.pushPose();
         buffer.draw();
         MATRIX_STACK.applyTo(poseStack, bone);
         poseStack.translate(0.0, 1.5 + 0.001 * Math.sin(0.005 * this.animationTicks) + 0.001, 0.0);
         Vector3f storedSway = n.get(this.heldItem);
         poseStack.scale((float)this.getBobOffset(), (float)this.getBobOffset(), (float)this.getBobOffset());
         if (storedSway == null) {
            storedSway = new Vector3f(0.0F, 0.0F, 0.0F);
         }

         storedSway.add(new Vector3f(this.screenPos.x, this.player == null ? 0.0F : (float)(this.player.getY() - this.player.yOld), this.screenPos.y));
         poseStack.rotate(Axis.XP.rotationDegrees(storedSway.z * 10.0F));
         poseStack.rotate(Axis.YP.rotationDegrees(storedSway.x * 10.0F));
         poseStack.rotate(Axis.ZP.rotationDegrees(-storedSway.y * 10.0F));
         poseStack.rotate(PORT_DIAGONAL.rotationDegrees((float)(this.animationTicks * 0.1F)));
         n.put(this.heldItem, storedSway);
         // old bindTexture(CRYSTAL_TEXTURE) + crystalModel.render(player, 0, 0, 0, 0, 0, 0.0625F)
         this.crystalModel.render(poseStack, buffer.collector(), RenderTypes.entityTranslucent(CRYSTAL_TEXTURE), buffer.packedLight(), 0.0F, 0.0625F);
         poseStack.popPose();
         if (this.player != null) {
            this.collectAnimationBones();
         }

         this.bindTexture(new DragonStaffModel().getTextureLocation((DragonStaffItem) null));
         buffer.begin(PortGeoBuffer.QUADS);
      }

      super.renderRecursively(buffer, bone, r, g, b, a);
   }

   /**
    * Reads the particle chain from {@link KoboldEntity#tribeUiMembers} (id + position
    * tuples) and either spreads the particles toward the player's view
    * (rendering mode, {@link #renderParticles}) or staggers them along the
    * bone order (animation mode, {@link #animateBones}).
    */
   void collectAnimationBones() {
      ArrayList<Integer> particleIds = new ArrayList<>();
      ArrayList<Vec3> particlePositions = new ArrayList<>();

      for (Vector4d particleData : KoboldEntity.tribeUiMembers) {
         particleIds.add((int)particleData.w);
         particlePositions.add(new Vec3(particleData.x, particleData.y, particleData.z));
      }

      if (particleIds.size() != 0) {
         if (isRendering) {
            this.renderParticles(particleIds, particlePositions);
         } else {
            this.animateBones(particleIds);
         }
      }
   }

   /**
    * Rendering-mode particle placement: for each chain particle, rotates its
    * offset into the holder's head-view space and eases each axis
    * ({@code easeInOut}) so the wool cubes stream toward the player's eye,
    * scaled by 1.3.
    */
   void renderParticles(List<Integer> particleIds, List<Vec3> particlePositions) {
      for (int i = 0; i < particleIds.size(); i++) {
         float headYaw = RotationHelper.lerp(this.player.yHeadRotO, this.player.yHeadRot, this.portPartialTicks());
         float headPitch = RotationHelper.lerp(this.player.xRotO, this.player.getXRot(), this.portPartialTicks());
         Vec3 eyePos = RotationHelper.lerpVec3dDouble(
            new Vec3(this.player.xo, this.player.yo + this.player.getEyeHeight(), this.player.zo),
            this.player.position().add(0.0, this.player.getEyeHeight(), 0.0),
            this.portPartialTicks()
         );
         Vec3 relative = eyePos.subtract(particlePositions.get(i));
         relative = VectorMath.rotateByYawPitch(relative, -headPitch, headYaw);
         double magnitude = Math.abs(relative.x) + Math.abs(relative.z) + Math.abs(relative.y);
         double easedX = -relative.x / magnitude;
         double easedY = -relative.y / magnitude;
         double easedZ = relative.z / magnitude;
         easedX = this.easeInOut(easedX);
         easedY = this.easeInOut(easedY);
         easedZ = this.easeInOut(easedZ);
         easedX *= 1.3F;
         easedY *= 1.3F;
         easedZ *= 1.3F;
         this.renderParticleFrom(particleIds.get(i), (float)easedX, (float)easedY, (float)easedZ);
      }
   }

   /**
    * Animation-mode placement: staggers the chain particles evenly along a
    * spinning arc (rotation axis per particle, speed scaled by an index
    * lerp 0.8..1.2).
    */
   void animateBones(List<Integer> particleIds) {
      float step = 1.0F / particleIds.size();
      float progress = 0.0F;

      for (int i = 0; i < particleIds.size(); i++) {
         progress += step;
         this.renderParticleAt(particleIds.get(i), 1.0F - progress, 0.0F + progress, (float)RotationHelper.lerpDouble(0.8F, 1.2F, (double)i / particleIds.size()));
      }
   }

   double easeInOut(double value) {
      return value * Math.sqrt(1.0 - value * value / 2.0);
   }

   double getBobOffset() {
      return 0.175F + 0.025 * Math.sin(0.005 * this.animationTicks) + 0.025;
   }

   /// Old `new ItemStack(Blocks.WOOL, 1, meta)`.
   static ItemStack portWool(int meta) {
      return new ItemStack(Items.WOOL.pick(DyeColor.byId(meta)));
   }

   void renderParticleAt(int colorId, float x, float y, float z) {
      this.renderItem(portWool(colorId), x, y, z);
   }

   void renderParticleFrom(int colorId, float x, float y, float z) {
      this.renderItemAt(portWool(colorId), x, y, z);
   }

   /**
    * Draws one wool-cube particle (color = particle id) translated by the
    * given offset from the crystal anchor. Tiny 0.04 scale, vanilla item
    * rendering.
    */
   void renderItemAt(ItemStack stack, float x, float y, float z) {
      PoseStack poseStack = this.portBuffer.poseStack();
      poseStack.pushPose();
      poseStack.translate(0.0, 1.5 + 0.001 * Math.sin(0.005 * this.animationTicks) + 0.001, 0.0);
      poseStack.scale(0.04F, 0.04F, 0.04F);
      poseStack.translate(x * 6.0F, y * 6.0F, z * 6.0F);
      this.portBuffer.renderItem(Minecraft.getInstance().player, stack, ItemDisplayContext.NONE);
      poseStack.popPose();
   }

   /**
    * Draws one wool-cube particle rotating around the given axis with speed
    * scaled by {@code speed}, offset by 6 units along X.
    */
   void renderItem(ItemStack stack, float rotX, float rotY, float speed) {
      PoseStack poseStack = this.portBuffer.poseStack();
      poseStack.pushPose();
      poseStack.translate(0.0, 1.5 + 0.001 * Math.sin(0.005 * this.animationTicks) + 0.001, 0.0);
      poseStack.scale(0.04F, 0.04F, 0.04F);
      // old GlStateManager.rotate(angle, 0, rotX, rotY) (GL normalises the axis; a zero axis does nothing)
      Vector3f axis = new Vector3f(0.0F, rotX, rotY);
      if (axis.lengthSquared() > 0.0F) {
         poseStack.rotate(Axis.of(axis.normalize()).rotationDegrees((float)(this.animationTicks * 8.0 * speed)));
      }

      poseStack.translate(6.0F, 0.0F, 0.0F);
      this.portBuffer.renderItem(Minecraft.getInstance().player, stack, ItemDisplayContext.NONE);
      poseStack.popPose();
   }
}
