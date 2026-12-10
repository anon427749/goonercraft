package com.goonercraft.entity;

import com.geckolib.animatable.GeoAnimatable;
import com.geckolib.animatable.manager.AnimatableManager;
import com.geckolib.animation.object.PlayState;
import com.goonercraft.entity.anim.PortAnimationEvent;
import java.util.UUID;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;

/// CLIENT: the player's own body during a solo action ([com.goonercraft.client.self.SelfActions]) - the stand-in of the
/// girls' scenes on its own (`geckolib/models/self`, from `tools/self_model.py`), standing where the player stands and
/// drawn by [com.goonercraft.client.renderer.SelfRenderer] with his tinted skin and the worn condom
/// ([BaseGirlEntity#CONDOM]: its loads, mirrored from his dick slot). It exists only in the local client's level; its
/// interaction player is the local player, so the scene key handler treats the action as a scene (camera / leave
/// plates, Right Shift leaves through [#resetCameraAndPhysics]).
///
/// Its data is set locally: the base class would send it to the server, which has no such entity.
public class SelfEntity extends BaseGirlEntity {
   /// `animation.self.<pose>` playing now: `stroke_slow`, `stroke_fast`, `cum`, `idle`.
   public String pose = "idle";
   /// Called once when the action is left from the scene key handler (Right Shift / the leave plate).
   public Runnable onLeave = () -> {
   };
   /// Only the dick (and balls) shown, on top of the vanilla player: the "show own dick" setting in normal play.
   public boolean dickOnly;
   /// Drawn at all (hidden while he swims, flies, sleeps, rides...).
   public boolean visible = true;
   /// CLIENT: the dick's jiggle springs (radians and radians per second), see SelfModel.
   public float jigglePitch;
   public float jigglePitchSpeed;
   public float jiggleYaw;
   public float jiggleYawSpeed;
   public long jiggleNanos;

   public SelfEntity(EntityType<? extends SelfEntity> type, Level world) {
      super(type, world);
      this.noPhysics = true;
      this.setNoGravity(true);
   }

   public static AttributeSupplier.Builder createAttributes() {
      return BaseGirlEntity.createAttributes();
   }

   /// Ties it to the local player (data set locally, see the class comment).
   public void bind(Player player, int condom) {
      this.entityDataManager.set(INTERACTION_PARTNER_UUID, player.getUUID().toString());
      this.entityDataManager.set(CUR_ACTION, Action.NULL.toString());
      this.setCondom(condom);
   }

   /// The worn condom's state (-1 none, loads, [BaseGirlEntity#CONDOM_TORN], [BaseGirlEntity#CONDOM_WARDEN]).
   public void setCondom(int condom) {
      this.entityDataManager.set(CONDOM, condom);
   }

   /// Whether he has a condom on (empty or with loads; not torn).
   public boolean wearsCondom() {
      int condom = this.entityDataManager.get(CONDOM);
      return condom >= 0 && condom != CONDOM_TORN;
   }

   /// The worn condom's look (`kind|rgb`): dye, fire, ice.
   public void setCondomLook(String look) {
      this.entityDataManager.set(CONDOM_LOOK, look);
   }

   /// The worn condom's state, as set by [#setCondom].
   public int condom() {
      return this.entityDataManager.get(CONDOM);
   }

   /// The worn condom's look, as set by [#setCondomLook].
   public String condomLook() {
      return this.entityDataManager.get(CONDOM_LOOK);
   }

   /// Another player's body ([com.goonercraft.client.self.RemoteSelves]): whose (his skin, his walk), else null (the
   /// local player's own).
   public UUID skinOf;

   /// The player this body belongs to: [#skinOf], else the local player.
   public Player owner() {
      if (this.skinOf != null) {
         return this.level().getPlayerByUUID(this.skinOf);
      }

      return com.goonercraft.client.entity.PortEntityClient.localPlayer();
   }

   @Override
   public void setCurrentAction(Action action) {
      this.entityDataManager.set(CUR_ACTION, (action == null ? Action.NULL : action).toString());
   }

   @Override
   public void setInteractionPlayerUUID(UUID uuid) {
      this.entityDataManager.set(INTERACTION_PARTNER_UUID, uuid == null ? "null" : uuid.toString());
   }

   /// Right Shift / the leave plate: the action ends.
   @Override
   public void resetCameraAndPhysics() {
      Runnable leave = this.onLeave;
      this.onLeave = () -> {
      };
      leave.run();
   }

   @Override
   public boolean shouldRenderModel() {
      return this.visible;
   }

   @Override
   protected void initEntityAI() {
   }

   @Override
   public void updateAITasks() {
   }

   @Override
   public boolean processInteract(Player player, InteractionHand hand) {
      return false;
   }

   @Override
   public boolean canBeInteractedWith() {
      return false;
   }

   @Override
   public boolean isPickable() {
      return false;
   }

   @Override
   public boolean shouldShowName() {
      return false;
   }

   @Override
   public String getDisplayNameText() {
      return "You";
   }

   @Override
   public float getScaleFactor() {
      return 1.0F;
   }

   @Override
   protected Action getNextAction(Action action) {
      return null;
   }

   @Override
   protected Action getCumAction(Action action) {
      return null;
   }

   @Override
   protected <E extends GeoAnimatable> PlayState animationPredicate(PortAnimationEvent<E> event) {
      if ("action".equals(event.getController().getName())) {
         this.createAnimation("animation.self." + this.pose, !"cum".equals(this.pose), event, true);
      } else {
         this.createAnimation("animation.self.null", true, event, true);
      }

      return PlayState.CONTINUE;
   }

   @Override
   public void registerControllers(AnimatableManager.ControllerRegistrar data) {
      if (this.actionController == null) {
         this.initAnimationControllers();
      }

      data.add(this.actionController);
      data.add(this.movementController);
      data.add(this.eyesController);
   }

   @Override
   protected boolean supportsCustomModels() {
      return false;
   }
}
