package com.goonercraft.client.renderer;

import com.goonercraft.util.TrigMath;
import com.goonercraft.util.RotationHelper;
import com.geckolib.model.GeoModel;
import com.goonercraft.client.model.PortBone;
import com.goonercraft.entity.BaseGirlEntity;
import com.goonercraft.entity.LunaEntity;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import java.util.Objects;
import javax.annotation.Nullable;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.ItemEnchantments;

/**
 * Renderer for the Luna NPC.
 */
public class LunaRenderer<T extends LunaEntity> extends GirlRenderer<T> {
   float rotR;

   public LunaRenderer(EntityRendererProvider.Context ctx, GeoModel<?> geoModel, double scaleFactor) {
      super(ctx, geoModel, scaleFactor);
   }

   @Override
   protected ItemStack resolveHeldItemStack(@Nullable ItemStack stack) {
      switch (this.renderEntity.getCurrentAction()) {
         case FISHING_IDLE:
         case FISHING_START:
            ItemStack lunaStack = ((LunaEntity)this.renderEntity).fishingRod;
            ItemStack cachedStack = this.renderEntity.getDataManager().get(LunaEntity.ROD_SLOT_ITEM);
            if (cachedStack.isEmpty()) {
               return lunaStack;
            }

            ItemEnchantments enchantments = EnchantmentHelper.getEnchantmentsForCrafting(cachedStack);
            EnchantmentHelper.setEnchantments(lunaStack, enchantments);
            this.renderEntity.setItemInHand(InteractionHand.MAIN_HAND, lunaStack);
            return lunaStack;
         default:
            return stack;
      }
   }

   boolean isAnchored() {
      return this.renderEntity.getDataManager().get(BaseGirlEntity.IS_ANCHORED);
   }

   @Override
   protected void onBoneProcessing(PortGeoBuffer buffer, String boneName, PortBone bone) {
      if (!Minecraft.getInstance().isPaused()) {
         switch (boneName) {
            case "head":
               this.rotR = bone.getRotationX();
               break;
            case "backHair":
               if (!this.isAnchored()) {
                  double t = this.rotR / TrigMath.wrapDegrees(45.0F);
                  float pos = (float)RotationHelper.lerpDouble(0.0, 0.75, t);
                  bone.setPositionZ(pos);
                  bone.setPositionY(pos);
                  bone.setRotationX(-this.rotR);
               }
               break;
            case "sideHairR":
            case "sideHairL":
               if (this.isAnchored()) {
                  break;
               }

               double t2 = this.rotR / TrigMath.wrapDegrees(45.0F);
               float pos2 = (float)RotationHelper.lerpDouble(0.0, 1.3F, t2);
               bone.setPositionZ(-pos2);
               bone.setPositionY(pos2);
            case "frontHairL":
            case "frontHairR":
               if (!this.isAnchored()) {
                  bone.setRotationX(-this.rotR);
               }
               break;
            case "offhand":
               LunaEntity luna = (LunaEntity)this.renderEntity;
               ItemStack itemStack = this.renderEntity.getDataManager().get(LunaEntity.CAUGHT_ITEM);
               if (!itemStack.isEmpty() && luna.zFlag == 1.0F) {
                  PoseStack poseStack = buffer.poseStack();
                  poseStack.pushPose();
                  buffer.draw();
                  MATRIX_STACK.applyTo(poseStack, bone);
                  poseStack.rotateDegrees(Axis.XP, 90.0F);
                  poseStack.scale(luna.caughtItemScale, luna.caughtItemScale, luna.caughtItemScale);
                  buffer.renderItem(this.renderEntity, itemStack, ItemDisplayContext.THIRD_PERSON_RIGHT_HAND);
                  buffer.begin(PortGeoBuffer.QUADS);
                  buffer.bindTexture(Objects.requireNonNull(this.getEntityTexture(this.renderEntity)));
                  poseStack.popPose();
               }
         }
      }
   }

}
