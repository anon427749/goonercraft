package com.goonercraft.client.renderer;

import com.geckolib.model.GeoModel;
import com.goonercraft.util.RgbaColor;
import com.goonercraft.client.model.PortBone;
import com.goonercraft.client.model.ManglelieNpcModel;
import com.goonercraft.client.model.GirlAnimationProcessor;
import com.goonercraft.entity.BaseGirlEntity;
import com.goonercraft.entity.BodyParts;
import com.goonercraft.entity.GalathEntity;
import com.goonercraft.entity.ManglelieEntity;
import com.goonercraft.entity.Action;
import com.goonercraft.util.RotationHelper;
import com.goonercraft.util.ThreadNames;
import com.goonercraft.util.EntityLookVectorHelper;
import com.goonercraft.util.Vector3fSpecial;
import com.goonercraft.util.TrigMath;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import java.util.HashSet;
import java.util.Objects;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;

/**
 * Renderer for Manglelie (the corrupted girl). Beyond the standard
 * {@link GirlRenderer} pipeline it adds: a first-person "POV" view of the wing
 * mesh while Manglelie looks at Galath ({@link #renderMangleliePov}), a
 * hand-rendered corruption skirt/ribbon mesh built from cached skirt bone
 * offsets, held-bow rendering on the weapon/offhand bones with corruption
 * progress, and pose coupling to her Galath partner (aim yaw, ride/head
 * actions, threesome mode).
 * <p>
 * <b>Rendering gates.</b> {@link #doRenderManglelie} skips the standard render
 * while Manglelie is being looked at, riding mommy, or corrupting — those
 * poses are drawn by the POV/interaction paths instead. The shadow pass is
 * also skipped while she looks at Galath or corrupts.
 * <p>
 * <b>Threesome.</b> {@link #renderModelBuffer} switches to a two-bone pass
 * ({@code body2} + {@code steve}) instead of the normal recursion.
 * <p>
 * CLIENT-side render thread only.
 */
public class ManglelieRenderer extends GirlRenderer<ManglelieEntity> {
   static final RgbaColor CORRUPTION_COLOR_MAIN = new RgbaColor(115, 108, 188, 255);
   static final Vector3fSpecial OFFSET_BODY = new Vector3fSpecial(0.05F, 0.04F, 0.0F);
   static final Vector3fSpecial OFFSET_ARM = new Vector3fSpecial(0.0F, 0.065F, 0.0F);
   static final Vector3fSpecial OFFSET_LEG = new Vector3fSpecial(0.0F, 0.03F, 0.03F);
   static final RgbaColor CORRUPTION_COLOR_DARK = new RgbaColor(63, 59, 150, 255);
   static final RgbaColor CORRUPTION_COLOR_LIGHT = new RgbaColor(79, 74, 188, 255);
   public static final HashSet<String> BLACKLISTED_BONES = new HashSet<String>() {
      {
         this.add("boobs2");
         this.add("booty2");
         this.add("vagina2");
         this.add("fuckhole2");
      }
   };
   boolean initialized = false;

   public ManglelieRenderer(EntityRendererProvider.Context ctx, GeoModel<?> model, double shadowSize) {
      super(ctx, model, shadowSize);
   }

   /**
    * Merges the mod's custom-part bones into the static blacklist on first
    * use (single-init guard), so the corruption bones + custom parts are never
    * drawn twice.
    */
   @Override
   public HashSet<String> getBlacklistedBones() {
      if (!this.initialized) {
         BLACKLISTED_BONES.addAll(BodyParts.CUSTOM_PART_BONES);
         this.initialized = true;
      }

      return BLACKLISTED_BONES;
   }

   /// Partial tick of the running frame (old `mc.getRenderPartialTicks()`).
   private float portPartialTick() {
      return this.portState != null ? this.portState.portPartialTick : mc.getDeltaTracker().getGameTimeDeltaPartialTick(false);
   }

   /// Port bridges: the recovered 1.12 source lost these overrides' names (same signatures as the base hooks,
   /// never called directly), so route the base hooks to them like the compiled 1.12 mod did.
   @Override
   public void doRenderEntity(ManglelieEntity entity, double x, double y, double z, float entityYaw, float partialTicks) {
      this.doRenderManglelie(entity, x, y, z, entityYaw, partialTicks);
   }

   @Override
   protected Vec3 getBoneWorldPos(ManglelieEntity entity, float partialTicks, Vec3 pos) {
      return this.getBoneWorldPosManglelie(entity, partialTicks, pos);
   }

   /**
    * Gate for the standard render: skipped while Manglelie is being looked at
    * by Galath, ready to ride mommy's head, being looked at (distance pose),
    * or already riding mommy — those cases render through the POV/interaction
    * paths (see class javadoc).
    */
   public void doRenderManglelie(ManglelieEntity manglelie, double x, double y, double z, float entityYaw, float partialTicks) {
      if (!this.isManglelieLooking(manglelie)) {
         if (!this.canRideMommy(manglelie)) {
            if (!isManglelieLooking(manglelie, 0.5F)) {
               if (!this.isRidingMommy(manglelie)) {
                  super.doRenderEntity(manglelie, x, y, z, entityYaw, partialTicks);
                  renderMangleliePov(manglelie, partialTicks);
               }
            }
         }
      }
   }

   boolean isRidingMommy(ManglelieEntity manglelie) {
      GalathEntity galath = manglelie.getGalathPartner(false);
      if (galath == null) {
         return false;
      }

      switch (galath.getCurrentAction()) {
         case CONTROLLED_FLIGHT:
         case BOOST:
            return true;
         default:
            return false;
      }
   }

   boolean canRideMommy(ManglelieEntity manglelie) {
      return manglelie.getCurrentAction() != Action.RIDE_MOMMY_HEAD ? false : manglelie.getGalathPartner(false) == null;
   }

   boolean isManglelieLooking(ManglelieEntity manglelie) {
      GalathEntity galath = manglelie.getGalathPartner(false);
      if (galath == null) {
         return false;
      } else if (galath.isRemoved()) {
         manglelie.setGalathPartnerUUID(null);
         return false;
      } else {
         return galath.isHuggingManglelie();
      }
   }

   /**
    * Skips the shadow/fire pass while Manglelie looks at Galath or corrupts
    * (the POV render draws her differently).
    */
   /// Old `doRenderShadowAndFire` override: no shadow / fire overlay while hidden or mounted.
   @Override
   protected boolean portShadowAndFire(ManglelieEntity manglelie) {
      if (!this.isManglelieLooking(manglelie)) {
         if (!manglelie.isCorrupting()) {
            return super.portShadowAndFire(manglelie);
         }
      }

      return false;
   }

   /**
    * Whether the girl is close enough to her Galath partner for the
    * look/interact pose (partner's proximity value below {@code threshold}).
    */
   static boolean isManglelieLooking(BaseGirlEntity girl, float threshold) {
      if (!(girl instanceof ManglelieEntity)) {
         return false;
      }

      GalathEntity galath = ((ManglelieEntity)girl).getGalathPartner(false);
      return galath == null ? false : galath.bodyBoneScaleY < threshold;
   }

   /**
    * First-person POV pass: draws the Galath geometry and the corruption
    * ribbon at the girl's position (or a small offset for locally registered
    * previews), then the wing mesh, with culling/lighting disabled and
    * re-enabled around the pass. Only when the girl is NOT in the close-look
    * pose and the local player exists.
    */
   /// Draws into the buffer of the running render pass (old Tessellator); expects `GalathRenderer.renderWingMesh(BaseGirlEntity, PortGeoBuffer)`.
   public static void renderMangleliePov(BaseGirlEntity girl, float partialTicks) {
      LocalPlayer player = mc.player;
      PortGeoBuffer buffer = tempBuffer;
      if (player != null && buffer != null) {
         if (!isManglelieLooking(girl, 0.5F)) {
            PoseStack poseStack = buffer.poseStack();
            poseStack.pushPose();
            if (girl.isLocallyRegistered()) {
               poseStack.translate(0.0, 0.01, 0.0);
            } else {
               GalathGeometryRender.renderGalathGeometry(poseStack, mc, girl, partialTicks);
               renderManglelieRibbon(poseStack, girl, partialTicks);
            }

            buffer.bindTexture(LINE_TEXTURE);
            GalathRenderer.renderWingMesh(girl, buffer);
            poseStack.popPose();
         }
      }
   }

   /**
    * Counter-rotates the corruption ribbon by Manglelie's interpolated yaw so
    * it stays screen-aligned while she corrupts (skipped in threesome mode).
    */
   static void renderManglelieRibbon(PoseStack poseStack, BaseGirlEntity girl, float partialTicks) {
      if (girl instanceof ManglelieEntity) {
         ManglelieEntity manglelie = (ManglelieEntity)girl;
         if (manglelie.isCorrupting()) {
            if (!ManglelieNpcModel.isInThreesome(manglelie)) {
               GalathEntity galath = manglelie.getGalathPartner(false);
               if (galath != null) {
                  poseStack.rotateDegrees(Axis.YP, -RotationHelper.lerpFloat(girl.yBodyRotO, girl.yBodyRot, partialTicks));
               }
            }
         }
      }
   }

   /**
    * True while the girl (Galath or her Manglelie partner) is NOT in a
    * threesome action — i.e. the look/interact poses are active.
    */
   public static boolean isGalathLooking(BaseGirlEntity girl) {
      if (girl instanceof GalathEntity) {
         girl = ((GalathEntity)girl).getMangleliePartner(false);
      }

      return girl == null ? false : !Action.isAnyAction(girl, Action.THREESOME_SLOW, Action.THREESOME_FAST, Action.THREESOME_CUM);
   }

   /**
    * Builds the 40-strip skirt mesh (dark/light alternating colors) from the
    * girl's cached {@code skirt_<i>_<j>} bone offsets; only drawn while the
    * look pose is active.
    */
   static void renderManglelieMesh(BaseGirlEntity girl, PortGeoBuffer buffer) {
      if (isGalathLooking(girl)) {
         buffer.begin(PortGeoBuffer.QUADS);

         for (int i = 0; i < 39; i++) {
            renderManglelieStrip(girl, buffer, i, i + 1);
         }

         renderManglelieStrip(girl, buffer, 39, 0);
         buffer.draw();
      }
   }

   /**
    * Emits one 8-vertex double quad (outer + inner skirt face) between the two
    * strip indices, tinted with the corruption color for the strip parity.
    */
   static void renderManglelieStrip(BaseGirlEntity girl, PortGeoBuffer buffer, int startStrip, int endStrip) {
      Vec3 startOffset0 = girl.getCachedBoneOffset("skirt_" + startStrip + "_0");
      Vec3 startOffset1 = girl.getCachedBoneOffset("skirt_" + startStrip + "_1");
      Vec3 startOffset2 = girl.getCachedBoneOffset("skirt_" + startStrip + "_2");
      Vec3 endOffset0 = girl.getCachedBoneOffset("skirt_" + endStrip + "_0");
      Vec3 endOffset1 = girl.getCachedBoneOffset("skirt_" + endStrip + "_1");
      Vec3 endOffset2 = girl.getCachedBoneOffset("skirt_" + endStrip + "_2");
      RgbaColor stripColor = startStrip % 2 == 0 ? CORRUPTION_COLOR_LIGHT : CORRUPTION_COLOR_DARK;
      buffer.pos(startOffset0.x, startOffset0.y, startOffset0.z).color(stripColor.red, stripColor.green, stripColor.blue, stripColor.alpha).endVertex();
      buffer.pos(startOffset1.x, startOffset1.y, startOffset1.z).color(stripColor.red, stripColor.green, stripColor.blue, stripColor.alpha).endVertex();
      buffer.pos(endOffset1.x, endOffset1.y, endOffset1.z).color(stripColor.red, stripColor.green, stripColor.blue, stripColor.alpha).endVertex();
      buffer.pos(endOffset0.x, endOffset0.y, endOffset0.z).color(stripColor.red, stripColor.green, stripColor.blue, stripColor.alpha).endVertex();
      buffer.pos(startOffset1.x, startOffset1.y, startOffset1.z).color(stripColor.red, stripColor.green, stripColor.blue, stripColor.alpha).endVertex();
      buffer.pos(endOffset1.x, endOffset1.y, endOffset1.z).color(stripColor.red, stripColor.green, stripColor.blue, stripColor.alpha).endVertex();
      buffer.pos(endOffset2.x, endOffset2.y, endOffset2.z).color(stripColor.red, stripColor.green, stripColor.blue, stripColor.alpha).endVertex();
      buffer.pos(startOffset2.x, startOffset2.y, startOffset2.z).color(stripColor.red, stripColor.green, stripColor.blue, stripColor.alpha).endVertex();
   }

   /**
    * Per-bone processing: applies the skirt-follow transform (see
    * {@link #applyBoneTransform}) and, while the girl looks at her corrupt
    * entity, swaps the held-bow rendering between the weapon bone (looking)
    * and the offhand bone (not looking).
    */
   @Override
   protected void onBoneProcessing(PortGeoBuffer buffer, String boneName, PortBone bone) {
      applyBoneTransform(this.renderEntity, boneName, bone, false);
      Entity corruptEntity = this.renderEntity.getCorruptEntity();
      if (corruptEntity != null) {
         if ("weapon".equals(boneName) && this.renderEntity.isLookingAtGalathEntity(corruptEntity, this.portPartialTick())) {
            this.renderEquippedItem(buffer, bone, true);
         }

         if ("offhand".equals(boneName) && !this.renderEntity.isLookingAtGalathEntity(corruptEntity, this.portPartialTick())) {
            this.renderEquippedItem(buffer, bone, false);
         }
      }
   }

   /**
    * Renders the corruption bow at the given bone: applies the bone transform
    * (flushing pending vertices first), poses the bow, and drives the entity's
    * hand-active state from the corruption progress — charging the bow (11
    * item-use ticks, ease-in-out) while corrupting below 1.0, otherwise
    * clearing the hand. Re-binds the entity texture and restarts the buffer
    * afterwards.
    */
   public void renderEquippedItem(PortGeoBuffer buffer, PortBone bone, boolean isOffhand) {
      PoseStack poseStack = buffer.poseStack();
      poseStack.pushPose();
      buffer.draw();
      MATRIX_STACK.applyTo(poseStack, bone);
      if (isOffhand) {
         poseStack.translate(-0.01, 0.0, 0.0);
         poseStack.rotateDegrees(Axis.XP, 120.0F);
      } else {
         poseStack.translate(0.15, 0.0, -0.05);
         poseStack.rotateDegrees(Axis.XP, -140.0F);
      }

      poseStack.scale(0.7F, 0.7F, 0.7F);
      ItemStack bowStack = new ItemStack(Items.BOW);
      float corruptProgress = this.renderEntity.getCorruptProgress(this.portPartialTick());
      if (corruptProgress < 1.0F) {
         float easedProgress = (float)RotationHelper.easeInOutQuad(corruptProgress);
         this.renderEntity.setItemUseCount((int)(11.0F * (1.0F - easedProgress) + 71980.0F));
         this.renderEntity.setHeldItemOverride(bowStack);
         this.renderEntity.startUsingItem(InteractionHand.MAIN_HAND);
         this.renderEntity.setHandActiveState();
      } else {
         this.renderEntity.setHeldItemOverride(ItemStack.EMPTY);
         this.renderEntity.clearHandActiveState();
      }

      buffer.renderItem(this.renderEntity, bowStack, ItemDisplayContext.THIRD_PERSON_RIGHT_HAND);
      buffer.begin(PortGeoBuffer.QUADS);
      buffer.bindTexture(Objects.requireNonNull(this.getEntityTexture(this.renderEntity)));
      poseStack.popPose();
   }

   /**
    * Skirt-follow bone logic: skirt bones 17..35 track the cheek rotation
    * (raised positionY by the cheek's rotation), skirt bones 1..11 (suffix
    * "1") copy the leg rotationX into rotationX/positionY — so the skirt
    * segments follow Manglelie's legs/cheeks while animating. No-op when the
    * game is paused or the driver bone's rotation is negative.
    */
   public static void applyBoneTransform(BaseGirlEntity girl, String boneName, PortBone bone, boolean isSecondary) {
      if (boneName.contains("skirt_")) {
         int boneIndex = parseBoneIndex(boneName);
         if (ThreadNames.isBetween(boneIndex, 17.0, 35.0)) {
            if (mc.isPaused()) {
               return;
            }

            String driverBone = boneIndex < 26 ? "cheekL" : "cheekR";
            if (isSecondary) {
               driverBone = driverBone + "2";
            }

            float driverRotation = TrigMath.toDegrees(girl.getAnimationProcessor().getBone(driverBone).getRotationX());
            if (driverRotation < 0.0F) {
               return;
            }

            bone.setPositionY(bone.getPositionY() + driverRotation * 0.01F);
         }

         if (ThreadNames.isBetween(boneIndex, 1.0, 11.0)) {
            if (!boneName.endsWith("1")) {
               return;
            }

            String legBone = boneIndex < 6 ? "legR" : "legL";
            if (isSecondary) {
               legBone = legBone + "2";
            }

            float legRotation = TrigMath.toDegrees(girl.getAnimationProcessor().getBone(legBone).getRotationX());
            if (legRotation < 0.0F) {
               return;
            }

            bone.setRotationX(TrigMath.wrapDegrees(legRotation));
            bone.setPositionY(TrigMath.wrapDegrees(legRotation * 0.03F));
         }
      }
   }

   static int parseBoneIndex(String boneName) {
      int firstUnderscore = boneName.indexOf(95);
      int secondUnderscore = boneName.indexOf(95, firstUnderscore + 1);
      if (firstUnderscore != -1 && secondUnderscore != -1) {
         String indexString = boneName.substring(firstUnderscore + 1, secondUnderscore);

         try {
            return Integer.parseInt(indexString);
         } catch (NumberFormatException e) {
            return -1;
         }
      } else {
         return -1;
      }
   }

   /**
    * Threesome render pass: instead of the normal recursion, only the
    * {@code body2} bone is drawn normally and the {@code steve} bone is drawn
    * with the girl's render-scale factor, each in its own buffer flush.
    */
   @Override
   protected void renderModelBuffer(GirlAnimationProcessor<?> model, PortGeoBuffer buffer, ManglelieEntity manglelie, float r, float g, float b, float a, float scale) {
      if (!ManglelieNpcModel.isInThreesome(manglelie)) {
         super.renderModelBuffer(model, buffer, manglelie, r, g, b, a, scale);
      } else {
         PortBone topBone = model.topLevelBones().get(0);
         PortBone body2Bone = null;
         PortBone steveBone = null;

         for (PortBone bone : topBone.childBones) {
            switch (bone.getName()) {
               case "steve":
                  steveBone = bone;
                  break;
               case "body2":
                  body2Bone = bone;
            }
         }

         MATRIX_STACK.push();
         MATRIX_STACK.translate(topBone);
         MATRIX_STACK.moveToPivot(topBone);
         MATRIX_STACK.rotate(topBone);
         MATRIX_STACK.scale(topBone);
         MATRIX_STACK.moveBackFromPivot(topBone);
         this.renderRecursively(buffer, body2Bone, r, g, b, a);
         buffer.draw();
         buffer.begin(PortGeoBuffer.QUADS);

         // the player stand-in wears the player's skin (1.12 bound her texture here: his dick took her colours)
         buffer.bindTexture(this.getSkinTexture(this.renderEntity));

         this.renderRecursively(buffer, steveBone, r, g, b, this.renderEntity.getRenderScaleFactor());
         buffer.draw();
         this.renderCondom(buffer);
         MATRIX_STACK.pop();
      }
   }

   /**
    * Renders the corruption ribbon body mesh (three cloth-body segments
    * between the cached cloth bones) in the main corruption color.
    */
   static void renderManglelieRibbonMesh(BaseGirlEntity girl, PortGeoBuffer buffer, float partialTicks) {
      Vec3[][] leftMesh = GalathGeometryRender.buildBodyMesh(girl, partialTicks, "clothBoobLconStart", "clothBoobLconEnd", OFFSET_BODY, OFFSET_ARM);
      Vec3[][] rightMesh = GalathGeometryRender.buildBodyMesh(girl, partialTicks, "clothBoobRconStart", "clothBoobRconEnd", OFFSET_BODY, OFFSET_ARM);
      Vec3[][] midMesh = GalathGeometryRender.buildBodyMesh(girl, partialTicks, "clothBoobMidconStart", "clothBoobMidconEnd", OFFSET_LEG, OFFSET_LEG);
      buffer.draw();
      buffer.collector().submitCustomGeometry(buffer.poseStack(), RenderTypes.debugQuads(), (pose, consumer) -> {
         GalathGeometryRender.renderMesh(pose, consumer, leftMesh, CORRUPTION_COLOR_MAIN);
         GalathGeometryRender.renderMesh(pose, consumer, rightMesh, CORRUPTION_COLOR_MAIN);
         GalathGeometryRender.renderMesh(pose, consumer, midMesh, CORRUPTION_COLOR_MAIN);
      });
   }

   /**
    * Parent-chain rule for the corruption cloth bones: bones under
    * {@code clothBoob*} are always renderable (they are part of the custom
    * mesh), everything else follows {@link IGirlRenderer#hasParentBone}.
    */
   @Override
   public boolean hasParentBone(HashSet<String> blacklistedBones, PortBone bone) {
      while (bone.parent != null) {
         String boneName = bone.getName();
         if (boneName.contains("clothBoob")) {
            return true;
         }

         if (blacklistedBones.contains(boneName)) {
            return false;
         }

         if (boneName.startsWith("armor")) {
            return false;
         }

         bone = bone.parent;
      }

      return true;
   }

   /**
    * Render-position override: while running, pins the girl's yaw to her
    * movement yaw; while corrupting (not in threesome), aims her at the Galath
    * partner and returns the partner-relative look position (the corruption
    * pose renders at Galath's location).
    */
   protected Vec3 getBoneWorldPosManglelie(ManglelieEntity manglelie, float partialTicks, Vec3 pos) {
      if (manglelie.getCurrentAction() == Action.RUN) {
         float yaw = manglelie.getYawRotation();
         manglelie.setYRot(yaw);
         manglelie.yBodyRotO = yaw;
         manglelie.yBodyRot = yaw;
         manglelie.yHeadRotO = yaw;
         manglelie.yHeadRot = yaw;
         return pos;
      }

      if (isCorrupting(manglelie)) {
         GalathEntity galath = manglelie.getGalathPartner(false);
         if (galath != null) {
            renderGalathInteract(galath, partialTicks, manglelie);
            return getLookVector(galath, partialTicks);
         }
      }

      return pos;
   }

   /**
    * Points the girl's head/body yaw at Galath (anchored: aim yaw; else the
    * head yaw + aim), so the corruption look-pose faces her correctly.
    */
   public static void renderGalathInteract(GalathEntity galath, float partialTicks, LivingEntity target) {
      if (galath.isAnchored()) {
         float yaw = galath.getYawRotation();
         float prevYaw = galath.getYawRotation();
         Float aimYaw2 = GalathEntity.getAimYaw(galath, partialTicks);
         if (aimYaw2 != null) {
            yaw = aimYaw2;
            prevYaw = aimYaw2;
         }

         target.setYRot(yaw);
         target.yBodyRotO = prevYaw;
         target.yBodyRot = yaw;
         target.yHeadRotO = prevYaw;
         target.yHeadRot = yaw;
      } else {
         float headYaw = galath.yHeadRot;
         float prevHeadYaw = galath.yHeadRotO;
         Float aimYaw = GalathEntity.getAimYaw(galath, partialTicks);
         if (aimYaw != null) {
            headYaw = aimYaw;
            prevHeadYaw = aimYaw;
         }

         target.setYRot(headYaw);
         target.yBodyRotO = prevHeadYaw;
         target.yBodyRot = headYaw;
         target.yHeadRotO = prevHeadYaw;
         target.yHeadRot = headYaw;
      }
   }

   /**
    * Whether Manglelie is in her corruption state and NOT in a threesome (the
    * only state where the corruption render paths apply).
    */
   public static boolean isCorrupting(ManglelieEntity manglelie) {
      return manglelie.isCorrupting() && !ManglelieNpcModel.isInThreesome(manglelie);
   }

   public static Vec3 getLookVector(GalathEntity galath, float partialTicks) {
      return EntityLookVectorHelper.getAimVector(galath, mc.player, partialTicks).add(galath.getCachedBoneOffset("mangPos"));
   }

   public static Vec3 getEntityLookVector(GalathEntity galath, float partialTicks) {
      return EntityLookVectorHelper.getEntityLookVector(galath, partialTicks).add(galath.getCachedBoneOffset("mangPos"));
   }

}
