package com.goonercraft.client.genderfluid;

import com.goonercraft.genderfluid.GenderFluid;
import com.geckolib.cache.model.BakedGeoModel;
import com.geckolib.cache.model.GeoBone;
import com.geckolib.cache.model.cuboid.CuboidGeoBone;
import com.geckolib.cache.model.cuboid.GeoCube;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import com.goonercraft.Main;
import com.goonercraft.client.model.GirlAnimationProcessor;
import com.goonercraft.client.model.GirlModelBase;
import com.goonercraft.client.model.PortBone;
import com.goonercraft.client.renderer.GirlRenderer;
import com.goonercraft.entity.BaseGirlEntity;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.Identifier;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderArmEvent;

/// CLIENT: a player who is a girl (Gender Fluid) sees her arm as his empty hand in first person: her model's right arm
/// (`armR` and everything under it: her forearm, her hand, her sleeve while she's dressed) drawn from her own baked
/// bones and texture where the vanilla arm goes, in the spot and with the swing the game gives its own arm (RenderArmEvent: the game's arm placement already applied). With an item
/// in his hand the vanilla item stays (the vanilla game draws no arm then either).
@EventBusSubscriber(modid = Main.MODID, value = Dist.CLIENT)
public final class GirlHand {
   /// His arm's cube in its own space (pixels, y down): x -3..1 (right arm), y -2 (shoulder) .. 10 (hand), z -2..2.
   /// Her straight arm is fitted into it: her hand's end on his, her length his length, centred on his arm's line, so
   /// it sits and swings exactly where his would (her slimmer arm keeps its own width, scaled with the length).
   static final float HAND_Y = 10.0F, ARM_LENGTH = 12.0F, ARM_X = -1.0F, ARM_Z = 0.0F; 
   /// Dev checks only: also draw the vanilla arm where this code thinks it is.
   public static boolean DEBUG_VANILLA;

   private GirlHand() {
   }

   @SubscribeEvent(priority = EventPriority.LOW)
   public static void onRenderArm(RenderArmEvent event) {
      Minecraft mc = Minecraft.getInstance();
      LocalPlayer player = mc.player;
      if (event.isCanceled() || player == null || event.getArm() != player.getMainArm()) {
         return;
      }

      BaseGirlEntity girl = GenderFluid.girlOf(player);
      if (girl == null || GenderFluid.busy(girl)) {
         return;
      }

      GirlAnimationProcessor<?> processor = girl.getAnimationProcessor();
      EntityRenderer<?, ?> renderer = mc.getEntityRenderDispatcher().getRenderer(girl);
      if (processor == null || !(renderer instanceof GirlRenderer<?> girlRenderer) || !(girlRenderer.getGeoModel() instanceof GirlModelBase<?> geoModel)) {
         return;
      }

      // her model as she is now: in first person her body isn't drawn, so the last drawn model (the one before she
      // stripped or dressed up) would still show her sleeve
      @SuppressWarnings({"unchecked", "rawtypes"})
      BakedGeoModel model = ((GirlModelBase)geoModel).portCurrentBakedModel(girl);
      GeoBone arm = model == null ? null : model.getBone("armR").orElse(null);
      if (arm == null) {
         return;
      }

      @SuppressWarnings({"unchecked", "rawtypes"})
      Identifier texture = ((GirlRenderer)girlRenderer).getEntityTexture(girl);
      event.setCanceled(true);
      PoseStack pose = event.getPoseStack();
      int light = event.getLightCoords();
      net.minecraft.client.model.geom.ModelPart part = event.getArmPart();
      // the game's arm pose for the first person hand (AvatarRenderer.renderHand): rest pose, tipped 0.1 at the shoulder
      part.resetPose();
      part.zRot = event.getArm() == net.minecraft.world.entity.HumanoidArm.RIGHT ? 0.1F : -0.1F;
      if (DEBUG_VANILLA) {   // dev check: his own arm, drawn the game's way, at this same spot
         event.getSubmitNodeCollector().submitModelPart(part, pose, RenderTypes.entityTranslucent(event.getSkinTexture()), light,
            OverlayTexture.NO_OVERLAY, null);
      }

      pose.pushPose();
      part.translateAndRotate(pose);   // now in his arm's own space: its cube -3..1, -2..10, -2..2 (pixels, y down)
      // her arm straight (her model's rest pose bends the elbow and angles the arm out) fitted into his arm's cube; a
      // GeckoLib model's space is a player model's turned round z (x and y the other way): her lowest y (her hand)
      // lands on his hand end
      float[] box = extent(arm);   // x centre, lowest y (the hand), z centre, length
      float scale = ARM_LENGTH / box[3];
      if (DEBUG_VANILLA) {
         Main.LOGGER.info("PORTTEST hand box centre {} {} hand {} length {} scale {}", box[0], box[2], box[1], box[3], scale);
      }

      pose.translate(ARM_X / 16.0F, HAND_Y / 16.0F, ARM_Z / 16.0F);
      pose.scale(scale, scale, scale);
      pose.rotateDegrees(Axis.ZP, 180.0F);
      pose.translate(-box[0] / 16.0F, -box[1] / 16.0F, -box[2] / 16.0F);
      event.getSubmitNodeCollector().submitCustomGeometry(pose, RenderTypes.entityCutout(texture), (p, consumer) -> {
         PoseStack local = new PoseStack();
         local.last().pose().set(p.pose());
         local.last().normal().set(p.normal());
         drawBone(local, arm, processor, consumer, light, true);
      });
      pose.popPose();
   }

   /// Her arm's cubes, the arm straight (cube corners as in the model file): x centre, the lowest y (her hand's end),
   /// z centre, length (top to bottom).
   static float[] extent(GeoBone arm) {
      float[] b = {Float.MAX_VALUE, Float.MAX_VALUE, Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE};
      collect(arm, b);
      return b[0] > b[3] ? new float[]{arm.pivotX(), arm.pivotY() - 12.0F, arm.pivotZ(), 12.0F}
         : new float[]{(b[0] + b[3]) / 2.0F, b[1], (b[2] + b[5]) / 2.0F, Math.max(1.0F, b[4] - b[1])};
   }

   private static void collect(GeoBone bone, float[] b) {
      String name = bone.name().toLowerCase(java.util.Locale.ROOT);
      if (name.contains("ellbow") || name.contains("elbow")) {
         return;
      }

      if (bone instanceof CuboidGeoBone cuboid) {
         for (GeoCube cube : cuboid.cubes) {
            for (var quad : cube.quads()) {
               if (quad == null) {
                  continue;
               }

               for (var vertex : quad.vertices()) {
                  float x = vertex.posX() * 16.0F, y = vertex.posY() * 16.0F, z = vertex.posZ() * 16.0F;   // baked in blocks
                  b[0] = Math.min(b[0], x);
                  b[1] = Math.min(b[1], y);
                  b[2] = Math.min(b[2], z);
                  b[3] = Math.max(b[3], x);
                  b[4] = Math.max(b[4], y);
                  b[5] = Math.max(b[5], z);
               }
            }
         }
      }

      for (GeoBone child : bone.children()) {
         collect(child, b);
      }
   }

   /// Her arm straight with its cubes and the bones under it (no bone rest rotations: they angle the arm out and bend
   /// the elbow), skipping what her model hides right now. The elbow's crease fans only fit a bent elbow and stick out
   /// as spikes on a straight one.
   static void drawBone(PoseStack pose, GeoBone bone, GirlAnimationProcessor<?> processor, com.mojang.blaze3d.vertex.VertexConsumer consumer, int light,
      boolean root) {
      PortBone live = processor.getBone(bone.name());
      String name = bone.name().toLowerCase(java.util.Locale.ROOT);
      if (live != null && live.isHidden() || name.contains("ellbow") || name.contains("elbow")) {
         return;
      }

      pose.pushPose();
      // GeckoLib's cube render turns each cube by its own rotation; a bone under the arm turns its cubes back with its
      // rest rotation (her forearm: bone -140, cube +140, straight together), so those bones keep theirs. The arm bone
      // itself goes without (it angles the arm out from her shoulder).
      if (!root && (bone.baseRotX() != 0.0F || bone.baseRotY() != 0.0F || bone.baseRotZ() != 0.0F)) {
         bone.translateToPivotPoint(pose);
         pose.rotateDegrees(Axis.ZP, (float)Math.toDegrees(bone.baseRotZ()));
         pose.rotateDegrees(Axis.YP, (float)Math.toDegrees(bone.baseRotY()));
         pose.rotateDegrees(Axis.XP, (float)Math.toDegrees(bone.baseRotX()));
         bone.translateAwayFromPivotPoint(pose);
      }

      if (bone instanceof CuboidGeoBone cuboid) {
         for (GeoCube cube : cuboid.cubes) {
            cube.render(pose, consumer, light, OverlayTexture.NO_OVERLAY, 0xFFFFFFFF);
         }
      }

      for (GeoBone child : bone.children()) {
         drawBone(pose, child, processor, consumer, light, false);
      }

      pose.popPose();
   }
}
