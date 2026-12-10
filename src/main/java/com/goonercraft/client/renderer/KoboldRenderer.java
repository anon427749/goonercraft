package com.goonercraft.client.renderer;

import com.geckolib.model.GeoModel;
import com.goonercraft.client.model.PortBone;
import com.goonercraft.entity.AbstractNpcOnlyEntity;
import com.goonercraft.entity.BaseGirlEntity;
import com.goonercraft.entity.EyeAndKoboldColor;
import com.goonercraft.entity.KoboldEntity;
import com.goonercraft.entity.PortDataManager;
import java.util.Arrays;
import java.util.HashSet;
import javax.annotation.Nullable;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Vec3i;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * Renderer for the kobold NPC (and kobold-player): a {@link GirlRendererBase}
 * whose bone colors encode the kobold's color scheme and whose held items
 * follow the current action.
 * <p>
 * <b>Coloring.</b> {@link #getBoneColor} maps bones from the static
 * {@link #hideBones} (main color) / {@link #showBones} (secondary color) sets
 * to the kobold's {@link EyeAndKoboldColor} palette; the iris bones use the
 * action target position as an RGB color. The color cache is invalidated on
 * action changes ({@link #doRenderKobold} watches the action string).
 * <p>
 * <b>Held items.</b> {@link #resolveHeldItemStack} switches the held item by
 * action: iron axe/pickaxe while mining, sword while attacking or when the
 * guard flag is set. Payment items (pickaxe / 3 gold) come from the hand
 * states during the blowjob/anal trade actions.
 * <p>
 * CLIENT-side render thread only. In the {@link SexWorldClient} preload world
 * the custom-bone pass is skipped.
 */
public class KoboldRenderer extends GirlRendererBase<KoboldEntity> {
   public static final HashSet<String> hideBones = new HashSet<>(
      Arrays.asList(
         "colorSpots",
         "neck",
         "head",
         "snout",
         "midSectionR",
         "midSectionL",
         "innerCheekLR",
         "innerCheekRR",
         "gayL",
         "gayR",
         "legR",
         "legL",
         "shinL",
         "toesL",
         "kneeL",
         "curvesL",
         "shinR",
         "toesR",
         "kneeR",
         "curvesR",
         "sideL",
         "sideR",
         "hip",
         "torsoL",
         "torsoR",
         "armR",
         "lowerArmR",
         "ellbowR",
         "armL",
         "lowerArmL",
         "ellbowL",
         "hornUL",
         "hornUR",
         "tail",
         "tail2",
         "tail3",
         "tail4",
         "tail5",
         "hornDL2",
         "hornDR2",
         "hornDR3M",
         "hornDL3M",
         "frecklesAL1",
         "frecklesAL2",
         "frecklesAR1",
         "frecklesAR2",
         "frecklesHL1",
         "frecklesHL2",
         "frecklesHR1",
         "frecklesHR2"
      )
   );
   public static final HashSet<String> showBones = new HashSet<>(
      Arrays.asList(
         "boobR",
         "boobL",
         "frontNeck",
         "Rside",
         "Lside",
         "frontAndInside",
         "innerCheekLL",
         "innerCheekRL",
         "layer",
         "layer2",
         "down",
         "down2",
         "down3",
         "down4",
         "down5",
         "fuckhole",
         "hornDR3S",
         "hornDL3S",
         "assholeCoverUp",
         "assholeCoverUp2"
      )
   );

   public KoboldRenderer(EntityRendererProvider.Context ctx, GeoModel<?> model, double shadowSize) {
      super(ctx, model, shadowSize);
   }

   /**
    * Bone tint by name: hide-list bones use the kobold color's main color,
    * show-list bones its secondary color, iris bones encode the action-target
    * position as RGB; everything else stays white.
    */
   @Override
   protected Vec3i getBoneColor(String boneName) {
      PortDataManager dataManager = this.renderEntity.getDataManager();
      EyeAndKoboldColor koboldColor = EyeAndKoboldColor.valueOf(dataManager.get(KoboldEntity.CURRENT_ACTION));
      BlockPos targetPos = dataManager.get(KoboldEntity.ACTION_TARGET_POS);
      if (hideBones.contains(boneName)) {
         return koboldColor.getMainColor();
      } else if (showBones.contains(boneName)) {
         return koboldColor.getSecondaryColor();
      } else {
         return (Vec3i)(!"irisR".equals(boneName) && !"irisL".equals(boneName) ? defaultColor : targetPos);
      }
   }

   /**
    * Held item by action: axe or pickaxe while mining (flag chooses), sword
    * while attacking or when the guard flag is set; otherwise the default
    * stack.
    */
   @Override
   protected ItemStack resolveHeldItemStack(@Nullable ItemStack defaultStack) {
      switch (this.renderEntity.getCurrentAction()) {
         case MINE:
            if (this.renderEntity.getDataManager().get(KoboldEntity.IS_CHOPPING_TREE)) {
               return new ItemStack(Items.IRON_AXE);
            }

            return new ItemStack(Items.IRON_PICKAXE);
         case NULL:
            if (this.renderEntity.getDataManager().get(KoboldEntity.IS_ARMED)) {
               return new ItemStack(Items.IRON_SWORD);
            }
         default:
            return defaultStack;
         case ATTACK:
            return new ItemStack(Items.IRON_SWORD);
      }
   }

   /**
    * Custom-bone pass tweaks: the {@code blowOpening} bone disables the
    * texture V offset; the {@code mouth} bone shifts V by -1/128 when the
    * model code selects the open-mouth variant. Otherwise delegates to
    * {@link GirlRendererBase#renderCustomBones}.
    */
   @Override
   public void renderCustomBones(PortGeoBuffer buffer, PortBone bone, float r, float g, float b, float a, double overlayAlpha) {
      String boneName = bone.getName();
      if ("blowOpening".equals(boneName)) {
         overlayAlpha = 0.0;
      }

      if ("mouth".equals(boneName)) {
         String[] modelCodeParts = AbstractNpcOnlyEntity.getModelCodeParts(this.renderEntity);
         int mouthVariant = Integer.parseInt(modelCodeParts[7]);
         if (mouthVariant == 1) {
            overlayAlpha = -0.078125;
         }
      }

      super.renderCustomBones(buffer, bone, r, g, b, a, overlayAlpha);
   }

   /**
    * Eye-squint pair: the left eye shrinks by the squint value (from the
    * player-kobold's data manager) — the right eye compensates with the
    * inverse scale so the face stays closed/open correctly.
    */
   /// 1.12 never called this hook (the base renderer only calls [#renderRightEye]); kept for parity.
   @Override
   protected void renderLeftEye() {
      float squint = 0.25F - KoboldEntity.portSizeOf(this.renderEntity);
      this.portBuffer.poseStack().scale(1.0F - squint, 1.0F - squint, 1.0F - squint);
   }

   @Override
   protected void renderRightEye() {
      float squint = 0.25F - KoboldEntity.portSizeOf(this.renderEntity);
      float inverseScale = (float)(1.0 / (1.0 - squint));
      this.portBuffer.poseStack().scale(inverseScale, inverseScale, inverseScale);
   }

   @Override
   protected ItemStack getPaymentItemStack() {
      String handState = this.renderEntity.getDataManager().get(BaseGirlEntity.GIRL_HAND_STATES);
      if ("STARTBLOWJOB".equals(handState)) {
         return new ItemStack(Items.IRON_PICKAXE);
      } else {
         return "ANAL_START".equals(handState) ? new ItemStack(Items.GOLD_INGOT, 3) : null;
      }
   }

   /// Port bridge: the recovered 1.12 source lost this override's name (same signature as the base render hook,
   /// never called directly), so route the base hook `doRenderEntity` to it like the compiled 1.12 mod did.
   @Override
   public void doRenderEntity(KoboldEntity entity, double x, double y, double z, float entityYaw, float partialTicks) {
      this.doRenderKobold(entity, x, y, z, entityYaw, partialTicks);
   }

   /**
    * Main render: detects action changes and clears the cached bone colors
    * (colors depend on the action), stores the render offset for the eye
    * scaling, then delegates to the normal pipeline.
    */
   public void doRenderKobold(KoboldEntity kobold, double x, double y, double z, float entityYaw, float partialTicks) {
      String actionString = kobold.getDataManager().get(AbstractNpcOnlyEntity.CURRENT_ACTION);
      if (kobold.lastRenderedBodyColor == null) {
         kobold.lastRenderedBodyColor = actionString;
      }

      if (!kobold.lastRenderedBodyColor.equals(actionString)) {
         clearBoneColors();
         kobold.lastRenderedBodyColor = actionString;
      }

      super.doRenderEntity(kobold, x, y, z, entityYaw, partialTicks);
   }

   /**
    * Name tag: tribed kobolds (custom name tag, not "null") show the tribe
    * name in the kobold color's text color below their display name.
    */
   @Override
   protected void renderNameTag(double x, double y, double z) {
      PortDataManager dataManager = this.renderEntity.getDataManager();
      String tribeName = dataManager.get(KoboldEntity.TRIBE_NAME);
      if ("null".equals(tribeName)) {
         super.renderNameTag(x, y, z);
      } else if (!net.minecraft.client.Minecraft.getInstance().gui.hud.isHidden()) {   // F1 hides it, like every name plate
         EyeAndKoboldColor koboldColor = EyeAndKoboldColor.valueOf(dataManager.get(KoboldEntity.CURRENT_ACTION));
         tribeName = koboldColor.getTextColor() + " -" + tribeName + "-";
         this.renderLivingLabel(this.renderEntity, this.renderEntity.getEffectiveDisplayName() + tribeName, x, y + this.renderEntity.getScaleFactor(), z, 300);
      }
   }

}
