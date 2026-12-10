package com.goonercraft.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import com.goonercraft.Main;
import com.goonercraft.item.AmalythCrystalItem;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.state.level.PlayerRenderState;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.common.asm.enumextension.EnumProxy;
import net.neoforged.neoforge.client.IArmPoseTransformer;
import net.neoforged.neoforge.client.extensions.common.IClientItemExtensions;
import net.neoforged.neoforge.client.extensions.common.RegisterClientExtensionsEvent;

/// CLIENT: how he holds the binding artifacts while using them.
///
/// Amalyth's crystal is lifted over his head with both arms: a pose of our own added to vanilla's arm poses
/// (`META-INF/enumextensions.json` -> [#RAISE_CRYSTAL], NeoForge's enum extension), seen by everyone around him; in his
/// own first person view the crystal rises from his hand to the middle of the screen, above eye level. Galath's horn
/// uses vanilla's goat horn pose (TOOT_HORN), nothing needed here.
@EventBusSubscriber(modid = Main.MODID, value = Dist.CLIENT)
public final class ArtifactPoses {
   /// Both arms straight up, a little apart, hands together over his head (the crystal between them).
   public static final EnumProxy<HumanoidModel.ArmPose> RAISE_CRYSTAL = new EnumProxy<>(HumanoidModel.ArmPose.class, true, false,
      (IArmPoseTransformer)(model, state, arm) -> {
         model.rightArm.xRot = -2.85F;
         model.rightArm.yRot = -0.18F;
         model.rightArm.zRot = 0.32F;
         model.leftArm.xRot = -2.85F;
         model.leftArm.yRot = 0.18F;
         model.leftArm.zRot = -0.32F;
         model.head.xRot = Math.min(model.head.xRot, -0.35F);   // looking up at it
      });

   private ArtifactPoses() {
   }

   /// True while the local player holds the crystal up (its item animation follows).
   public static boolean raisingCrystal() {
      LocalPlayer player = Minecraft.getInstance().player;
      return player != null && player.isUsingItem() && AmalythCrystalItem.CRYSTAL != null && player.getUseItem().is(AmalythCrystalItem.CRYSTAL);
   }

   @SubscribeEvent
   public static void registerExtensions(RegisterClientExtensionsEvent event) {
      event.registerItem(new IClientItemExtensions() {
         @Override
         public HumanoidModel.ArmPose getArmPose(LivingEntity entity, InteractionHand hand, ItemStack stack) {
            return entity.isUsingItem() && entity.getUseItem() == stack ? RAISE_CRYSTAL.getValue() : HumanoidModel.ArmPose.ITEM;
         }

         @Override
         public boolean applyForgeHandTransform(PoseStack pose, PlayerRenderState state, HumanoidArm arm, ItemStack stack, float partialTick,
                                                float equipProgress, float swingProgress) {
            LocalPlayer player = Minecraft.getInstance().player;
            if (player == null || !player.isUsingItem() || player.getUseItem() != stack) {
               return false;   // held normally
            }

            float held = stack.getUseDuration(player) - player.getUseItemRemainingTicks() + partialTick;
            float up = Mth.clamp(held / 12.0F, 0.0F, 1.0F);
            float e = up * up * (3.0F - 2.0F * up);
            int side = arm == HumanoidArm.RIGHT ? 1 : -1;
            // from where the hand holds it to the middle of the view, raised above the eyes
            pose.translate(side * 0.56F * (1.0F - e), -0.52F + 0.62F * e, -0.72F - 0.1F * e);
            pose.rotateDegrees(Axis.XP, 12.0F * e);
            float tremble = e * 0.004F * Mth.sin(held * 2.3F);
            pose.translate(tremble, tremble, 0.0F);
            return true;
         }
      }, AmalythCrystalItem.CRYSTAL);
   }
}
