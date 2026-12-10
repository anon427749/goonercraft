package com.goonercraft.client.model;

import com.goonercraft.entity.anim.PortAnimationEvent;
import com.goonercraft.compat.PortIds;
import com.goonercraft.entity.BaseGirlEntity;
import com.goonercraft.entity.Action;
import com.goonercraft.util.ThreadNames;
import java.util.HashMap;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix3f;
import org.joml.Vector3f;

/**
 * Geckolib model for the Ellie NPC: nude/dressed outfit geo files, plus a
 * custom sitting pose — while Ellie sits idle, her head tracks the nearest
 * player within 15 blocks (yaw clamped per facing, pitch by height
 * difference). Outfit bone lists define the armor/nude variants.
 */
public class EllieNpcModel extends GirlModel<BaseGirlEntity> {
   HashMap<Integer, float[]> headYawOffsets = new HashMap<Integer, float[]>() {
      {
         this.put(0, new float[]{0.0F, -1.2F, 1.2F});
         this.put(-90, new float[]{2.0F, -71.56F, -68.0F});
         this.put(90, new float[]{-2.0F, 68.0F, 70.5F});
      }
   };

   public EllieNpcModel() {
      this.modelLocations = this.getModelLocations();
   }

   @Override
   protected Identifier[] getModelLocations() {
      return new Identifier[]{PortIds.of("goonercraft", "geo/ellie/nude.geo.json"), PortIds.of("goonercraft", "geo/ellie/dressed.geo.json")};
   }

   @Override
   public Identifier getTextureLocation(BaseGirlEntity entity) {
      return PortIds.of("goonercraft", "textures/entity/ellie/ellie.png");
   }

   @Override
   public Identifier getAnimationFileLocation(BaseGirlEntity entity) {
      return PortIds.of("goonercraft", "animations/ellie/ellie.animation.json");
   }

   /**
    * Sitting head-tracking in the
    * SITDOWNIDLE action; the head yaw aims at the nearest player with
    * per-facing clamps (180-degree back-facing has its own arc), pitch from
    * the player's height difference.
    */
   @Override
   public void setLivingAnimations(BaseGirlEntity entity, Integer uniqueID, PortAnimationEvent event) {
      super.setLivingAnimations(entity, uniqueID, event);
      if (entity instanceof com.goonercraft.entity.EllieEntity ellie && ellie.isHorseScene()) {
         this.seatRiderOnHorse();
      }

      if (entity.getCurrentAction() == Action.SITDOWNIDLE) {
         Player nearestPlayer = entity.level().getNearestPlayer(entity, 15.0);
         if (nearestPlayer != null) {
            PortBone headBone = this.getAnimationProcessor().getBone("head");
            if (headBone == null) return;
            Vec3 toPlayer = entity.getPositionVector().subtract(nearestPlayer.position());
            int facingYaw = Math.round(entity.getYawRotation());
            float headYaw;
            if (facingYaw == 180) {
               headYaw = (float)Math.atan2(toPlayer.x, toPlayer.z) * 1.2F;
               if (headYaw > 0.0F) {
                  headYaw = Math.max(1.5F, Math.min(3.14F, headYaw));
               } else {
                  headYaw = Math.max(-3.14F, Math.min(-1.5F, headYaw));
               }

               if (headYaw != 1.5F && headYaw != 3.14F && headYaw != -3.14F && headYaw != -1.5F) {
                  headYaw += 3.0F;
               } else {
                  headYaw = 0.0F;
               }
            } else {
               float minClamp = this.headYawOffsets.get(facingYaw)[1];
               float maxClamp = this.headYawOffsets.get(facingYaw)[2];
               headYaw = ((float)(Math.atan2(toPlayer.x, toPlayer.z) + this.headYawOffsets.get(facingYaw)[0]) + entity.getYawRotation()) * 0.8F;
               headYaw = (float)ThreadNames.clampDouble(headYaw, minClamp, maxClamp);
               if (headYaw == minClamp || headYaw == maxClamp) {
                  headYaw = 0.0F;
               }
            }

            float headPitch = headYaw == 0.0F ? 0.0F : ThreadNames.clampFloat((float)((nearestPlayer.getY() - entity.getY()) * 0.5), -0.75F, 0.75F);
            headBone.setRotationY(headYaw);
            headBone.setRotationX(headPitch);
         }
      }
   }

   /// Where the stand-in's hip sits on her horse's back, from his hip at rest ([0, 12, -16]) to the middle of the saddle
   /// top of the pack's horse at rest (y 21.5, z 33 to 42; its body runs z 25 to 47, the head end first), in model px.
   static final Vector3f SEAT_OFFSET = new Vector3f(0.0F, 9.5F, 53.0F);
   /// Astride without a leg through the horse: his legs hang down its flanks, moved out from under his hips to just
   /// outside the saddle (5.5 px each side), thighs a little forward, knees a little bent. Solved against the horse's
   /// barrel and saddle boxes (no leg point inside them); legs swung out from his hips instead went through the top of
   /// the box barrel unless spread nearly flat.
   static final float LEG_OUT = 5.5F;
   static final float LEG_FORWARD = 0.2F;
   static final float SHIN_BACK = -0.5F;
   static final float ARMS_FORWARD = 0.7F;
   static final String[] PRIVATES = {"cock", "ballL", "ballR"};

   /// Her horse scene ([com.goonercraft.entity.EllieEntity#HORSE_SCENE]): the pack's animations hide the stand-in (the
   /// horse is her partner), but he rode in on that horse, so he sits on its back, moving with it as if he were its child
   /// bone: its rotation, and his position solved so his hip stays on the saddle through the renderer's bone transform
   /// ([PortMatrixStack]: translate(-x, y, z), pivot, Z Y X rotation, back). Legs astride, hands on the reins, his dick
   /// out of it. His camera (`boyCam`, his eyes) rides along.
   void seatRiderOnHorse() {
      PortBone horse = this.getAnimationProcessor().getBone("horse");
      PortBone steve = this.getAnimationProcessor().getBone("steve");
      if (horse == null || steve == null) {
         return;
      }

      steve.setScaleX(1.0F);
      steve.setScaleY(1.0F);
      steve.setScaleZ(1.0F);
      steve.setRotationX(horse.getRotationX());
      steve.setRotationY(horse.getRotationY());
      steve.setRotationZ(horse.getRotationZ());
      Vector3f horsePivot = new Vector3f(horse.getPivotX(), horse.getPivotY(), horse.getPivotZ());
      Vector3f stevePivot = new Vector3f(steve.getPivotX(), steve.getPivotY(), steve.getPivotZ());
      Vector3f turned = new Vector3f(SEAT_OFFSET).add(stevePivot).sub(horsePivot);
      new Matrix3f().rotateZ(horse.getRotationZ()).rotateY(horse.getRotationY()).rotateX(horse.getRotationX()).transform(turned);
      Vector3f moved = new Vector3f(-horse.getPositionX(), horse.getPositionY(), horse.getPositionZ()).add(horsePivot).sub(stevePivot).add(turned);
      steve.setPositionX(-moved.x);
      steve.setPositionY(moved.y);
      steve.setPositionZ(moved.z);
      for (String name : new String[]{"RightLeg", "LeftLeg"}) {
         PortBone leg = this.getAnimationProcessor().getBone(name);
         if (leg != null) {
            leg.setPositionX(-Math.signum(leg.getPivotX()) * LEG_OUT);   // (the renderer translates by -x)
            leg.setRotationX(LEG_FORWARD);
         }
      }

      for (String name : new String[]{"shinR2", "shinL2"}) {
         PortBone shin = this.getAnimationProcessor().getBone(name);
         if (shin != null) {
            shin.setRotationX(SHIN_BACK);
         }
      }

      for (String name : new String[]{"RightArm", "LeftArm"}) {
         PortBone arm = this.getAnimationProcessor().getBone(name);
         if (arm != null) {
            arm.setRotationX(ARMS_FORWARD);
         }
      }

      for (String name : PRIVATES) {
         PortBone bone = this.getAnimationProcessor().getBone(name);
         if (bone != null) {
            bone.setHidden(true);
         }
      }
   }

   @Override
   public String[] HeadArmor() {
      return new String[]{"armorHelmet"};
   }

   @Override
   public String[] Attachments() {
      return new String[]{"headband"};
   }

   @Override
   public String[] TopArmor() {
      return new String[]{"armorShoulderR", "armorShoulderL", "armorChest", "armorBoobs"};
   }

   @Override
   public String[] Top() {
      return new String[]{"boobsFlesh", "upperBodyL", "upperBodyR"};
   }

   @Override
   public String[] BottomArmor() {
      return new String[]{"armorBootyR", "armorBootyL", "armorPantsLowL", "armorPantsLowR", "armorPantsLowR", "armorPantsUpR", "armorPantsUpL", "armorHip"};
   }

   @Override
   public String[] Bottom() {
      return new String[]{"fleshL", "fleshR", "vagina", "hotpants", "slip", "curvesL", "curvesR", "kneeL", "kneeR"};
   }

   @Override
   public String[] ShoesArmor() {
      return new String[]{"armorShoesL", "armorShoesR"};
   }

}
