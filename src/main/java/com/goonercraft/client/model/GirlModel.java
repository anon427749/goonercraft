package com.goonercraft.client.model;

import com.goonercraft.entity.anim.PortEntityModelData;
import com.goonercraft.entity.anim.PortAnimationEvent;
import com.goonercraft.client.model.api.IGirlModelInfo;
import com.goonercraft.entity.Action;
import com.goonercraft.entity.PortArmor;
import com.goonercraft.entity.BaseGirlEntity;
import com.goonercraft.entity.AbstractGirlNpcEntity;
import com.goonercraft.util.RotationHelper;
import com.goonercraft.util.TrigMath;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.player.PlayerModelType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/**
 * Base geckolib model for the girl entities. Handles: outfit-index texture
 * selection, per-frame animation events (head look, anchored position pinning,
 * action-transition timing), the steve/Alex arm-skin variants, outfit armor
 * bone visibility, and the static camera-bone placement list.
 * <p>
 * <b>Camera placements.</b> {@link #CAMERA_PLACEMENTS} ({@code boyCam},
 * {@code girlCam}) names the bones whose world positions the renderer
 * publishes each frame — the scene camera attaches to these; keep the list in
 * sync with the geo models.
 * <p>
 * <b>Anchored pinning.</b> {@link #setLivingAnimations} repositions an
 * anchored girl directly to her target position (client-side render smoothing)
 * and drives the animation controller's transition length from the current
 * {@code Action}. Skipped in the {@link SexWorldClient} preload world.
 * <p>
 * <b>Outfit bones.</b> {@link #applyHeldItems} toggles armor vs. nude bone
 * groups from the girl's armor slots ({@link IGirlModelInfo} bone lists);
 * {@link #getItemStackForBone} maps armor bones back to their slots (used for
 * armor tinting).
 * <p>
 * CLIENT-side only.
 */
public abstract class GirlModel<T extends BaseGirlEntity> extends GirlModelBase<T> implements IGirlModelInfo {
   public static final List<String> BRA_STRING_BONES = Arrays.asList(
      "braStringMidStartR",
      "braStringMidMid1R",
      "braStringMidMid2R",
      "braStringMidMid3R",
      "braStringMidEndR",
      "braStringBackR",
      "braStringRightEndR",
      "braStringRightStartR",
      "braStringRightL",
      "braStringMidMid1L",
      "braStringMidMid2L",
      "braStringMidMid3L",
      "braStringMidEndL",
      "braStringBackL",
      "braStringLeftEndL",
      "braStringLeftStartL",
      "braStringMidStartL",
      "braStringRightR"
   );
   public static final List<String> CAMERA_PLACEMENTS = Arrays.asList("boyCam", "girlCam");
   protected Identifier[] modelLocations = this.getModelLocations();
   protected Minecraft mc = Minecraft.getInstance();

   protected GirlModel() {
   }

   /// Model locations (old 1.12 paths, `PortIds.of("goonercraft", path)`), indexed by `BaseGirlEntity.OUTFIT_INDEX`.
   protected abstract Identifier[] getModelLocations();

   public Identifier getTextureLocation() { return this.getTextureLocation((T) null); }

   @Override
   public Identifier getModelLocation(T entity) {
      return this.getSexWorldTexture(entity);
   }

   @Override
   public abstract Identifier getTextureLocation(T entity);
   public String[] HeadArmor() { return new String[0]; }
   public String[] Attachments() { return new String[0]; }
   public String[] TopArmor() { return new String[0]; }
   public String[] Top() { return new String[0]; }
   public String[] BottomArmor() { return new String[0]; }
   public String[] Bottom() { return new String[0]; }
   public String[] ShoesArmor() { return new String[0]; }
   public String[] Shoes() { return new String[0]; }

   public Identifier getTextureForGirl(T entity) {
      return this.getTextureLocation(entity);
   }

   /**
    * Model location by outfit index: the preload world always uses outfit 0;
    * an out-of-range index falls back to outfit 0 (nude) with a console
    * notice.
    */
   public Identifier getSexWorldTexture(BaseGirlEntity entity) {
      if (entity == null) {
         return this.modelLocations[0];
      } else if (entity.getDataManager().get(BaseGirlEntity.OUTFIT_INDEX) >= this.modelLocations.length) {
         // original jar had '>' here — OOB at index == length; '>=' guards the last index
         System.out.println("Girl doesn't have an outfit Nr." + entity.getDataManager().get(BaseGirlEntity.OUTFIT_INDEX) + " so im just making her nude lol");
         return this.modelLocations[0];
      } else {
         return this.modelLocations[entity.getDataManager().get(BaseGirlEntity.OUTFIT_INDEX)];
      }
   }

   /// Her nude baked model (outfit 0, in her skin): the marker paint compares her dressed model's faces with it
   /// ([com.goonercraft.client.paint.PaintClient]).
   public com.geckolib.cache.model.BakedGeoModel portNudeBakedModel(T entity) {
      Identifier location = this.portSkinned(entity, this.modelLocations[0]);
      return this.getBakedModel(com.goonercraft.util.ServerWhitelistManager.portBakedModel(location) != null ? location : com.goonercraft.compat.PortGeo.model(location.toString()));
   }

   public Identifier getDefaultTexture(BaseGirlEntity entity) {
      return this.getTextureLocation();
   }

   /**
    * Per-frame animation entry (CLIENT-side): runs the standard geckolib
    * molang/animation pass, then the arm-skin variant + outfit bone handling,
    * pins anchored girls to their target position, syncs the controller's
    * transition length to the current action, and dispatches the
    * {@link #handleAnimationEvent} head-look. Skipped entirely in the
    * {@link SexWorldClient} preload world.
    */
   @Override
   public void setLivingAnimations(T entity, Integer uniqueID, PortAnimationEvent event) {
      super.setLivingAnimations(entity, uniqueID, event);
      GirlAnimationProcessor<T> processor = this.getAnimationProcessor();
      this.animateGirl(entity, processor);
      PregnancyBelly.apply(entity, processor);   // every girl whose model has a `pregBelly` bone
      com.goonercraft.client.genderfluid.GenderFluidClient.hideOwnHead(entity, processor);   // a player's girl body: his view from her eyes
      // the player stand-in's dick twitches while a load spurts into his condom
      PortBone cock = processor.getBone("cock");
      if (cock != null) {
         BoneOffsets.addRotation(entity, cock, com.goonercraft.client.renderer.CondomFx.twitch(entity, event.getPartialTick()), 0.0F);
      }
      if (entity.getDataManager().get(BaseGirlEntity.IS_ANCHORED)) {
         // 1.12 setPositionAndRotationDirect (client interpolation target); snapped directly here.
         Vec3 target = entity.getTargetPosition();
         if (!entity.position().equals(target)) {
            entity.setPos(target.x, target.y, target.z);
         }

         entity.setYRot(entity.getYawRotation());
         entity.setXRot(0.0F);
      }

      if (entity.actionController != null) {
         entity.actionController.transitionLengthTicks = entity.getCurrentAction() != null ? entity.transitionTicks(entity.getCurrentAction()) : 5.0;
      }

      this.handleAnimationEvent(entity, processor, event);
      this.swingOwnArm(entity, processor, event);
      if (entity instanceof com.goonercraft.entity.Companion && !entity.isLocallyRegistered() && entity.getOutfitIndex() != 0) {
         this.applyHeldItems(
            processor,
            entity.entityDataManager.get(AbstractGirlNpcEntity.HELMET_SLOT),
            entity.entityDataManager.get(AbstractGirlNpcEntity.CHEST_SLOT),
            entity.entityDataManager.get(AbstractGirlNpcEntity.LEGS_SLOT),
            entity.entityDataManager.get(AbstractGirlNpcEntity.BOOTS_SLOT)
         );
      } else {
         this.renderAllBones(processor);
      }

      // her panties off while she plays with herself (Ellie's and the blaze girl's nude models wear them); the bones are
      // shared by every girl drawn with this model, so they are shown again for the others unless her bone groups
      // (drawn above) already decided
      boolean solo = SOLO.contains(entity.getCurrentAction());
      java.util.List<String> bottom = java.util.Arrays.asList(this.Bottom());
      for (String name : SOLO_HIDDEN) {
         PortBone bone = processor.getBone(name);
         if (bone != null && (solo || !bottom.contains(name))) {
            bone.setHidden(solo);
         }
      }
   }

   static final java.util.Set<com.goonercraft.entity.Action> SOLO = java.util.EnumSet.of(
      com.goonercraft.entity.Action.SOLO_START, com.goonercraft.entity.Action.SOLO_SLOW, com.goonercraft.entity.Action.SOLO_FAST,
      com.goonercraft.entity.Action.SOLO_CUM);
   static final String[] SOLO_HIDDEN = {"slip", "hotpants"};

   public static Vec3 getInterpolatedPosition(BaseGirlEntity girl) {
      return lerpPositions(new Vec3(girl.xOld, girl.yOld, girl.zOld), girl.position());
   }

   public static Vec3 getBoneOffsetWorld(BaseGirlEntity girl, Vec3 offset) {
      return lerpPositions(offset, girl.position());
   }

   /**
    * Direction-dependent pose math used to aim camera/bone offsets: maps the
    * vector between two positions onto a yaw (-180..0), a head-roll and a
    * bob/offset value, with NaN guards. Used by
    * {@link #getInterpolatedPosition}/{@link #getBoneOffsetWorld}.
    */
   public static Vec3 lerpPositions(Vec3 from, Vec3 to) {
      Vec3 delta = to.subtract(from);
      Vec3 absDelta = new Vec3(Math.abs(delta.x), Math.abs(delta.y), Math.abs(delta.z));
      double xRatio = absDelta.x / (absDelta.x + absDelta.y + absDelta.z);
      double yRatio = absDelta.y / (absDelta.x + absDelta.y + absDelta.z);
      double zRatio = absDelta.z / (absDelta.x + absDelta.y + absDelta.z);
      Vec3 directionVec = new Vec3(
         (delta.x > 0.0 ? 1 : -1) * xRatio, (delta.y > 0.0 ? 1 : -1) * yRatio, (delta.z > 0.0 ? 1 : -1) * zRatio
      );
      double verticalRatio = directionVec.y / 2.0 + 0.5;
      float yaw = (float)RotationHelper.lerpDouble(-180.0, 0.0, verticalRatio);
      if (Float.isNaN(yaw)) {
         yaw = -90.0F;
      }

      float roll = verticalRatio < 0.5 ? 0.0F : (float)RotationHelper.lerpDouble(0.0, 16.0, -verticalRatio);
      if (Float.isNaN(roll)) {
         roll = 0.0F;
      }

      float bob = (float)(4.0 - Math.sin((Math.PI / 2) + verticalRatio * 2.0 * Math.PI) * 4.0);
      if (Float.isNaN(bob)) {
         bob = 8.0F;
      }

      return new Vec3(TrigMath.wrapDegrees(yaw), roll, bob);
   }

   /**
    * Applies the girl's armor visibility from her equipped armor slots:
    * each armor slot toggles the armor bone group on and the nude variant off.
    */
   void applyHeldItems(GirlAnimationProcessor<T> processor, ItemStack helmet, ItemStack chest, ItemStack legs, ItemStack boots) {
      this.renderHeadArmor(processor, !helmet.isEmpty());
      this.renderTopArmor(processor, PortArmor.isArmor(chest));
      this.renderBottomArmor(processor, !legs.isEmpty());
      this.renderShoesArmor(processor, !boots.isEmpty());
   }

   protected void renderAllBones(GirlAnimationProcessor<T> processor) {
      this.renderHeadArmor(processor, false);
      this.renderTopArmor(processor, false);
      this.renderBottomArmor(processor, false);
      this.renderShoesArmor(processor, false);
   }

   void renderHeadArmor(GirlAnimationProcessor processor, boolean armorVisible) {
      this.renderBoneGroup(this.HeadArmor(), armorVisible, processor);
      this.renderBoneGroup(this.Attachments(), !armorVisible, processor);
   }

   void renderTopArmor(GirlAnimationProcessor<T> processor, boolean armorVisible) {
      this.renderBoneGroup(this.TopArmor(), armorVisible, processor);
      this.renderBoneGroup(this.Top(), !armorVisible, processor);
   }

   void renderBottomArmor(GirlAnimationProcessor<T> processor, boolean armorVisible) {
      this.renderBoneGroup(this.BottomArmor(), armorVisible, processor);
      this.renderBoneGroup(this.Bottom(), !armorVisible, processor);
   }

   void renderShoesArmor(GirlAnimationProcessor<T> processor, boolean armorVisible) {
      this.renderBoneGroup(this.ShoesArmor(), armorVisible, processor);
      this.renderBoneGroup(this.Shoes(), !armorVisible, processor);
   }

   void renderBoneGroup(String[] boneNames, boolean visible, GirlAnimationProcessor<T> processor) {
      for (String boneName : boneNames) {
         this.renderSingleBone(boneName, visible, processor);
      }
   }

   void renderSingleBone(String boneName, boolean visible, GirlAnimationProcessor<T> processor) {
      if (processor.getBone(boneName) != null) {
         processor.getBone(boneName).setHidden(!visible);
      }
   }

   /**
    * Whether the girl's skin variant is the vanilla default (Steve) — the
    * Alex-variant arms are hidden otherwise.
    */
   protected boolean canRender(T girl) {
      UUID uuid = girl.getInteractionPlayerUUID();
      if (uuid == null) {
         return true;
      }

      Level world = girl.level();
      Player player = world.getPlayerByUUID(uuid);
      return !(player instanceof AbstractClientPlayer clientPlayer) ? true : clientPlayer.getSkin().model() == PlayerModelType.WIDE;
   }

   /**
    * Arm-skin variant bones: shows the Steve (or Alex) arm set depending on
    * the interaction player's skin type, and hides the whole {@code steve}
    * body bone while the current action has no player.
    */
   void animateGirl(T girl, GirlAnimationProcessor<T> processor) {
      this.animateJoinRig(girl, processor);
      boolean isDefaultSkin = this.canRender(girl);
      PortBone b;
      if (isDefaultSkin) {
         b = processor.getBone("rightArmAlex"); if (b != null) b.setHidden(true);
         b = processor.getBone("rightLowerArmAlex"); if (b != null) b.setHidden(true);
         b = processor.getBone("rightArmSteve"); if (b != null) b.setHidden(false);
         b = processor.getBone("rightLowerArmSteve"); if (b != null) b.setHidden(false);
         b = processor.getBone("leftArmAlex"); if (b != null) b.setHidden(true);
         b = processor.getBone("leftLowerArmAlex"); if (b != null) b.setHidden(true);
         b = processor.getBone("leftArmSteve"); if (b != null) b.setHidden(false);
         b = processor.getBone("leftLowerArmSteve"); if (b != null) b.setHidden(false);
         b = processor.getBone("steve");
         if (b != null) {
            b.setHidden(!girl.getCurrentAction().hasPlayer);
         }
      } else {
         b = processor.getBone("rightArmAlex"); if (b != null) b.setHidden(false);
         b = processor.getBone("rightLowerArmAlex"); if (b != null) b.setHidden(false);
         b = processor.getBone("rightArmSteve"); if (b != null) b.setHidden(true);
         b = processor.getBone("rightLowerArmSteve"); if (b != null) b.setHidden(true);
         b = processor.getBone("leftArmAlex"); if (b != null) b.setHidden(false);
         b = processor.getBone("leftLowerArmAlex"); if (b != null) b.setHidden(false);
         b = processor.getBone("leftArmSteve"); if (b != null) b.setHidden(true);
         b = processor.getBone("leftLowerArmSteve"); if (b != null) b.setHidden(true);
         b = processor.getBone("steve");
         if (b != null) {
            b.setHidden(!girl.getCurrentAction().hasPlayer);
         }
      }
   }

   /// The joiner's rig ([com.goonercraft.entity.JoinScenes#RIG]): shown while he is in her scene, its arms his skin's
   /// shape (Steve or Alex), as her partner's rig.
   void animateJoinRig(T girl, GirlAnimationProcessor<T> processor) {
      PortBone rig = processor.getBone(com.goonercraft.entity.JoinScenes.RIG);
      if (rig == null) {
         return;
      }

      rig.setHidden(!com.goonercraft.entity.JoinScenes.rigShows(girl));
      UUID joiner = com.goonercraft.entity.JoinScenes.joiner(girl);
      Player player = joiner == null ? null : girl.level().getPlayerByUUID(joiner);
      boolean wide = !(player instanceof AbstractClientPlayer clientPlayer) || clientPlayer.getSkin().model() == PlayerModelType.WIDE;
      for (String side : new String[]{"right", "left"}) {
         for (String part : new String[]{"Arm", "LowerArm"}) {
            PortBone steve = processor.getBone(side + part + "Steve_j");
            PortBone alex = processor.getBone(side + part + "Alex_j");
            if (steve != null) {
               steve.setHidden(!wide);
            }
            if (alex != null) {
               alex.setHidden(wide);
            }
         }
      }
   }

   /// A player's girl body (Gender Fluid): her right arm swings with his (mining, hitting, placing), Minecraft's own
   /// arm swing curve, on top of what she plays.
   void swingOwnArm(T girl, GirlAnimationProcessor<T> processor, PortAnimationEvent event) {
      if (!girl.playerOwned() || !girl.level().isClientSide() || com.goonercraft.genderfluid.GenderFluid.busy(girl)) {
         return;
      }

      net.minecraft.world.entity.player.Player owner = girl.level().getPlayerByUUID(girl.playerOwner());
      PortBone arm = processor.getBone("armR");
      if (owner == null || arm == null) {
         return;
      }

      float swing = owner.getSwingAnimation(event.getPartialTick());
      if (swing <= 0.0F) {
         return;
      }

      float f1 = 1.0F - swing;
      f1 = 1.0F - f1 * f1 * f1 * f1;
      float lift = (float)Math.sin(f1 * Math.PI);
      float pitch = (float)Math.toRadians(owner.getXRot());
      float reach = (float)Math.sin(swing * Math.PI) * -(-pitch - 0.7F) * 0.75F;
      arm.setRotationX(arm.getRotationX() + lift * 1.2F + reach);
      arm.setRotationZ(arm.getRotationZ() - (float)Math.sin(swing * Math.PI) * 0.4F);
   }

   protected boolean shouldRender(T girl) {
      return true;
   }

   /**
    * Head-look bones for the idle/attack/bow actions: neck takes half the
    * head yaw, head takes full yaw + pitch, body straightens. Other actions
    * (scenes) drive the head via the animation controller instead.
    */
   protected void handleAnimationEvent(T girl, GirlAnimationProcessor<T> processor, PortAnimationEvent event) {
      if (this.shouldRender(girl)) {
         if ((girl.getCurrentAction() == Action.NULL || girl.getCurrentAction() == Action.ATTACK || girl.getCurrentAction() == Action.BOW)
               && BaseGirlEntity.POSE_OVERRIDE.apply(girl) == null) {   // (held still while drawn on)
            PortEntityModelData modelData = (PortEntityModelData) event.getExtraDataOfType(PortEntityModelData.class).get(0);
            PortBone neckBone = processor.getBone("neck");
            if (neckBone != null) {
               neckBone.setRotationY(modelData.netHeadYaw * 0.5F * (float) (Math.PI / 180.0));
            }
            PortBone headBone = processor.getBone("head");
            if (headBone != null) {
               headBone.setRotationY(modelData.netHeadYaw * (float) (Math.PI / 180.0));
               headBone.setRotationX(modelData.headPitch * (float) (Math.PI / 180.0));
            }
            PortBone bodyBone = processor.getBone("body");
            if (bodyBone == null) bodyBone = processor.getBone("dd");
            if (bodyBone != null) {
               bodyBone.setRotationY(0.0F);
            }
         }
      }
   }

   /**
    * Maps an armor bone name back to the girl's armor slot (helmet/chest/
    * legs/boots) — used by the renderer's armor tinting.
    */
   public ItemStack getItemStackForBone(BaseGirlEntity girl, String boneName) {
      if (Arrays.asList(this.HeadArmor()).contains(boneName)) {
         return girl.entityDataManager.get(AbstractGirlNpcEntity.HELMET_SLOT);
      } else if (Arrays.asList(this.TopArmor()).contains(boneName)) {
         return girl.entityDataManager.get(AbstractGirlNpcEntity.CHEST_SLOT);
      } else if (Arrays.asList(this.BottomArmor()).contains(boneName)) {
         return girl.entityDataManager.get(AbstractGirlNpcEntity.LEGS_SLOT);
      } else {
         return Arrays.asList(this.ShoesArmor()).contains(boneName) ? girl.entityDataManager.get(AbstractGirlNpcEntity.BOOTS_SLOT) : ItemStack.EMPTY;
      }
   }

}
