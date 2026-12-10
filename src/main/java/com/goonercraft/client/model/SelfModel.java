package com.goonercraft.client.model;

import com.goonercraft.entity.anim.PortAnimationEvent;
import com.goonercraft.ClientConfig;
import com.goonercraft.compat.PortIds;
import com.goonercraft.entity.BaseGirlEntity;
import com.goonercraft.entity.SelfEntity;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;

/// Geckolib model of the player's own body ([SelfEntity]): only the scene stand-in (`steve` and its bones,
/// `tools/self_model.py`), always shown - the girls' models hide it outside their scenes. Its bones are drawn with the
/// player's skin (GirlRenderer's steve pass); the texture here is never sampled. In dick-only mode (normal play) the
/// head, arms and legs are hidden (the torso's own cubes are skipped by SelfRenderer) and the dick jiggles with his
/// movement ([ClientConfig#DICK_JIGGLE]).
public class SelfModel extends GirlModel<BaseGirlEntity> {
   static final String[] BODY = {"Head2", "LeftArm", "RightArm", "LeftLeg", "RightLeg"};
   /// Spring of the jiggle (unit mass): stiffness and damping.
   static final float STIFFNESS = 140.0F;
   static final float DAMPING = 7.0F;

   @Override
   protected Identifier[] getModelLocations() {
      Identifier model = PortIds.of("goonercraft", "geo/self/self.geo.json");
      return new Identifier[]{model, model, model};
   }

   @Override
   public Identifier getTextureLocation(BaseGirlEntity entity) {
      return PortIds.of("goonercraft", "textures/player/steve.png");
   }

   @Override
   public Identifier getAnimationFileLocation(BaseGirlEntity entity) {
      return PortIds.of("goonercraft", "animations/self/self.animation.json");
   }

   @Override
   public void setLivingAnimations(BaseGirlEntity entity, Integer uniqueID, PortAnimationEvent event) {
      super.setLivingAnimations(entity, uniqueID, event);
      GirlAnimationProcessor<BaseGirlEntity> processor = this.getAnimationProcessor();
      PortBone steve = processor.getBone("steve");
      if (steve != null) {
         steve.setHidden(false);
      }

      if (!(entity instanceof SelfEntity self)) {
         return;
      }

      for (String name : BODY) {
         PortBone bone = processor.getBone(name);
         if (bone != null) {
            bone.setHidden(self.dickOnly);
         }
      }

      if (!self.dickOnly) {
         walkLegs(entity, processor, event.getPartialTick());
      }

      PortBone cock = processor.getBone("cock");
      if (cock != null && self.dickOnly) {
         float[] lag = jiggle(self);
         BoneOffsets.addRotation(entity, cock, com.goonercraft.client.renderer.CondomFx.twitch(entity, event.getPartialTick()) + lag[0], lag[1]);
      }
   }

   /// His legs swing with his own walk (the stroke animations hold them still): the vanilla player's leg swing, from the
   /// local player's walk animation, on top of the animated pose. The torso bobs a little with each step.
   static void walkLegs(BaseGirlEntity entity, GirlAnimationProcessor<BaseGirlEntity> processor, float partialTick) {
      net.minecraft.world.entity.player.Player player = entity instanceof SelfEntity self ? self.owner() : net.minecraft.client.Minecraft.getInstance().player;
      if (player == null) {
         return;
      }

      float position = player.walkAnimation.position(partialTick);
      float speed = Math.min(1.0F, player.walkAnimation.speed(partialTick));
      float swing = Mth.cos(position * 0.6662F) * 1.4F * speed * 0.5F;
      PortBone right = processor.getBone("RightLeg");
      PortBone left = processor.getBone("LeftLeg");
      if (right != null) {
         BoneOffsets.addRotation(entity, right, swing, 0.0F);
      }

      if (left != null) {
         BoneOffsets.addRotation(entity, left, -swing, 0.0F);
      }

      PortBone torso = processor.getBone("Torso2");
      if (torso != null) {   // a slight sway of the upper body against the legs
         BoneOffsets.addRotation(entity, torso, 0.0F, Mth.cos(position * 0.6662F) * 0.08F * speed);
      }
   }

   /// The dick's jiggle now (pitch, yaw in radians): two damped springs chasing targets made from his movement - it
   /// lags down when he goes up and swings with his steps, and lags sideways when he turns.
   static float[] jiggle(SelfEntity self) {
      long now = System.nanoTime();
      float dt = self.jiggleNanos == 0L ? 0.0F : Math.min(0.1F, (now - self.jiggleNanos) / 1.0E9F);
      self.jiggleNanos = now;
      if (!ClientConfig.DICK_JIGGLE.get()) {
         self.jigglePitch = self.jiggleYaw = self.jigglePitchSpeed = self.jiggleYawSpeed = 0.0F;
         return new float[]{0.0F, 0.0F};
      }

      double vy = self.getY() - self.yo;
      double speed = Math.sqrt((self.getX() - self.xo) * (self.getX() - self.xo) + (self.getZ() - self.zo) * (self.getZ() - self.zo));
      float step = Mth.sin(self.tickCount * 0.9F) * (float)Math.min(speed * 3.0, 1.0);
      float pitchTarget = Mth.clamp((float)vy * 2.5F, -0.6F, 0.6F) + step * 0.18F;
      float yawTarget = Mth.clamp(-Mth.wrapDegrees(self.getYRot() - self.yRotO) * 0.03F, -0.5F, 0.5F);
      for (float left = dt; left > 0.0F; left -= 1.0F / 240.0F) {
         float h = Math.min(1.0F / 240.0F, left);
         self.jigglePitchSpeed += (STIFFNESS * (pitchTarget - self.jigglePitch) - DAMPING * self.jigglePitchSpeed) * h;
         self.jigglePitch += self.jigglePitchSpeed * h;
         self.jiggleYawSpeed += (STIFFNESS * (yawTarget - self.jiggleYaw) - DAMPING * self.jiggleYawSpeed) * h;
         self.jiggleYaw += self.jiggleYawSpeed * h;
      }

      return new float[]{Mth.clamp(self.jigglePitch, -0.7F, 0.7F), Mth.clamp(self.jiggleYaw, -0.6F, 0.6F)};
   }
}
