package com.goonercraft.client.util;

import com.goonercraft.entity.BaseGirlEntity;
import com.goonercraft.entity.Action;
import com.goonercraft.util.RotationHelper;
import java.util.ConcurrentModificationException;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.client.event.RenderHandEvent;
import net.neoforged.neoforge.client.event.RenderPlayerEvent.Pre;

/**
 * CLIENT-side scene camera manager. Drives the first-person "boyCam" camera
 * while the local player is involved in a girl's action: it cancels the vanilla
 * player render (the girl scene is drawn instead), cancels the first-person hand
 * model, and on each render tick repositions the client player at the girl's
 * {@code boyCam} bone so the scene is viewed from the girl's perspective.
 * <p>
 * <b>State flow.</b> On a render tick with {@code thirdPersonView == 0} and an
 * active action with {@code useBoyCam}, the player's position and last-tick
 * position are captured (fields {@code position}/{@code rotation}) and the
 * player is teleported to the bone offset. On the matching {@code Phase.END}
 * tick the captured position is written back, restoring the player to where he
 * was before the camera snap — so world physics/packets keep seeing a stable
 * position.
 * <p>
 * <b>Pitfalls.</b> When the girl is anchored, the bone offset is taken from
 * {@code getCachedBoneOffset("boyCam")} relative to her target position;
 * otherwise it is interpolated from last-tick to current position with
 * {@link RotationHelper#lerpVec3dDouble} (PROGRESS lerp — correct here, render
 * interpolation must NOT use the INT step variant). Both {@code onPre} and
 * {@code onRenderHand} iterate {@link BaseGirlEntity#getGirlEntityList(true)} and
 * swallow {@link ConcurrentModificationException} — do not remove that guard.
 */
public class PositionData {
   Vec3 position = null;
   Vec3 rotation = null;
   /// 26.3 interpolates the camera from `xo/yo/zo` (1.12 used `lastTickPos` = `xOld`), so both are moved and restored.
   Vec3 portPrevPosition = null;
   /// The steadied camera of a data scene ([#steady]): where it is, for which girl and action, since when (ns).
   Vec3 steadyPos = null;
   int steadyGirl = -1;
   Object steadyAction = null;
   /// The scene the steadied camera was aimed for (his view is turned to her once per scene).
   Object steadyScene = null;
   long steadyAt = 0L;
   /// How quickly the steadied camera follows his head (seconds to cover ~63 % of the way).
   static final double STEADY_SECONDS = 0.35;

   /// A data scene's camera (the village woman's and the other scene file girls'): his head bone moves with every thrust,
   /// so the view eases after it instead of riding it (a jitter otherwise). Jumps (a new step's spot, more than a block)
   /// and other girls' scenes are taken as they are.
   Vec3 steady(BaseGirlEntity girl, Vec3 bonePos) {
      long now = System.nanoTime();
      if (this.steadyPos == null
         || this.steadyGirl != girl.getId() || this.steadyPos.distanceTo(bonePos) > 1.0) {
         this.steadyPos = bonePos;
      } else {
         double dt = Math.min(0.1, (now - this.steadyAt) / 1.0E9);
         double k = 1.0 - Math.exp(-dt / STEADY_SECONDS);
         this.steadyPos = this.steadyPos.add(bonePos.subtract(this.steadyPos).scale(k));
      }

      Object scene = girl instanceof com.goonercraft.entity.DataSceneGirlEntity data ? data.scene() : null;
      if (scene != null && (this.steadyGirl != girl.getId() || scene != this.steadyScene)) {
         // a new scene: his view turns to her once her bones are known. Only then: re-aiming at every step made the
         // view jump when he switched between slow and fast (the user)
         this.aimFrames = AIM_FRAMES;
      }

      this.steadyScene = scene;

      this.steadyGirl = girl.getId();
      this.steadyAction = girl.getCurrentAction();
      this.steadyAt = now;
      if (this.aimFrames > 0) {
         this.aimFrames--;
         this.aimAt(girl, this.steadyPos);
      }

      return this.steadyPos;
   }

   /// Scene file girls: the camera sits at the player stand-in's eyes (her model's `boyCam`) in every step that has him,
   /// once the scene holds his controls, not where the server put his body. His body is only near the stand-in, so his
   /// own view looked through the stand-in's arms or from the wrong spot (the user: "where is the camera rn"). This way
   /// every scene of these girls sees what the animation shows, from his eyes, the same for all of them.
   public static boolean standInCamera(BaseGirlEntity girl) {
      // every girl with the stand-in's camera bone: her own code's scenes kept the camera where they started while she
      // sat or lay down (the user), only the scene file girls followed it
      return girl.getCurrentAction().hasPlayer
         && !com.goonercraft.client.util.HandlePlayerMovement.isSneakingState()
         && girl.getAnimationProcessor() != null && girl.getAnimationProcessor().getBone("boyCam") != null;
   }

   /// Frames after a step starts in which his view is turned to her (until one of [#AIM_BONES] is known).
   int aimFrames = 0;
   static final int AIM_FRAMES = 20;
   /// Where his view goes when a scene starts: the first of these bones her model has. Her head: aimed at her hip, the
   /// view from his eyes looked 60 to 70 degrees straight down past his own chest (the user: the angle is wrong); at her
   /// head it is about 45 degrees and shows her back, her head and his hands on her.
   static final String[] AIM_BONES = {"head", "neck", "torso", "hip", "body", "upperBody"};

   /// Turns the local player's view from the camera at `eye` to her middle (scene file girls: every scene framed on her
   /// the same way, whatever the scene file's `partner_pose` pitch).
   void aimAt(BaseGirlEntity girl, Vec3 eye) {
      Minecraft mc = Minecraft.getInstance();
      Vec3 base = girl.isAnchored() ? girl.getTargetPosition() : girl.position();
      for (String bone : AIM_BONES) {   // tracked from now on: the renderer measures them from the next frame
         if (!girl.boneTrackingList.contains(bone)) {
            girl.boneTrackingList.add(bone);
         }
      }

      for (String bone : AIM_BONES) {
         Vec3 offset = girl.getCachedBoneOffset(bone);
         if (offset.lengthSqr() < 1.0E-6) {
            continue;
         }

         Vec3 to = base.add(offset).subtract(eye);
         double flat = Math.sqrt(to.x * to.x + to.z * to.z);
         if (flat < 0.05 && Math.abs(to.y) < 0.05) {
            return;
         }

         float yaw = (float)(Math.toDegrees(Math.atan2(to.z, to.x)) - 90.0);
         float pitch = (float)Math.max(-10.0, Math.min(85.0, -Math.toDegrees(Math.atan2(to.y, flat))));
         mc.player.setYRot(yaw);
         mc.player.setXRot(pitch);
         mc.player.yRotO = yaw;
         mc.player.xRotO = pitch;
         this.aimFrames = 0;
         return;
      }
   }

   /**
    * Cancels the vanilla player-body render when the rendered player is the
    * interaction partner of an active girl action that has a player, so the
    * girl scene renderer is the only thing drawn for that player.
    * CLIENT-side render event; iterates the shared girl list, so concurrent
    * modification is tolerated (see class javadoc).
    */
   @SubscribeEvent
   public void onPre(Pre<?> event) {
      Player rider = portRenderedPlayer(event);
      if (rider != null && rider.getVehicle() instanceof BaseGirlEntity mount && mount.getCurrentAction() != null && mount.getCurrentAction().hasPlayer) {
         event.setCanceled(true);   // riding her (Amalyth): her flight pose draws him, not a second vanilla body
         return;
      }

      try {
         for (BaseGirlEntity girl : BaseGirlEntity.getGirlEntityList(true)) {
            if (!girl.isRemoved() && girl.getInteractionPlayerUUID() != null && girl.getCurrentAction() != Action.NULL) {
               Player player = portRenderedPlayer(event);
               if (player == null) {
                  return;
               }

               if (player.getUUID().equals(com.goonercraft.entity.JoinScenes.joiner(girl))) {
                  event.setCanceled(true);   // joined her scene: her `steve_j` rig is his body
                  return;
               }

               if (girl.getCurrentAction().hasPlayer && (girl.getInteractionPlayerUUID().equals(player.getUUID()) || girl.getInteractionPlayerUUID().equals(player.getUUID()))) {
                  event.setCanceled(true);
                  return;
               }
            }
         }
      } catch (ConcurrentModificationException cme) {
      }
   }

   /// Old `event.getEntityPlayer()`: 26.3 render events only carry a render state, so look the player up by entity id.
   static Player portRenderedPlayer(Pre<?> event) {
      Minecraft mc = Minecraft.getInstance();
      if (mc.level == null) {
         return null;
      }

      Entity entity = mc.level.getEntity(event.getRenderState().id);
      return entity instanceof Player player ? player : null;
   }

   /**
    * Hides the first-person hand/held item while the local player is the
    * interaction partner of an active girl action. Without this the player's
    * own arm would clip through the scene.
    */
   @SubscribeEvent
   public void onRenderHand(RenderHandEvent event) {
      Minecraft mc = Minecraft.getInstance();
      LocalPlayer player = mc.player;
      if (player != null && player.getVehicle() instanceof BaseGirlEntity mount && mount.getCurrentAction() != null && mount.getCurrentAction().hasPlayer) {
         event.setCanceled(true);   // riding her (Amalyth): his arm stuck up out of her back, she draws him herself
         return;
      }

      try {
         for (BaseGirlEntity girl : BaseGirlEntity.getGirlEntityList(true)) {
            UUID partnerUuid = girl.getInteractionPlayerUUID();
            Action action = girl.getCurrentAction();
            if (!girl.isRemoved()
               && partnerUuid != null
               && action != null
               && action.hasPlayer
               && (partnerUuid.equals(player.getUUID()) || player.getUUID().equals(com.goonercraft.entity.JoinScenes.joiner(girl)))) {
               event.setCanceled(true);
               return;
            }
         }
      } catch (ConcurrentModificationException cme) {
      }
   }

   /**
    * Render-tick camera hook (CLIENT-side).
    * <p>
    * <b>Phase.BEGIN:</b> if the local player is the boy of an active
    * {@code useBoyCam} action with a non-custom girl, capture the player's
    * position + last-tick position, then snap the player to the girl's
    * {@code boyCam} bone (anchored: relative to {@code getTargetPosition()};
    * otherwise lerped with partial ticks via {@code lerpVec3dDouble}).
    * <p>
    * <b>Phase.END:</b> write the captured position back (position and
    * lastTickPos) and clear the capture. Ordering matters — END restores what
    * BEGIN saved, and the two fields must be nulled exactly once per pair or
    * the player gets stuck at the girl's position.
    */
   @SubscribeEvent
   public void onRenderTick(RenderFrameEvent.Pre event) {
      this.onRenderTick(event, false, event.getPartialTick().getGameTimeDeltaPartialTick(false));
   }

   /**
    * Render-tick camera hook (CLIENT-side).
    * <p>
    * <b>Phase.BEGIN:</b> if the local player is the boy of an active
    * {@code useBoyCam} action with a non-custom girl, capture the player's
    * position + last-tick position, then snap the player to the girl's
    * {@code boyCam} bone (anchored: relative to {@code getTargetPosition()};
    * otherwise lerped with partial ticks via {@code lerpVec3dDouble}).
    * <p>
    * <b>Phase.END:</b> write the captured position back (position and
    * lastTickPos) and clear the capture. Ordering matters — END restores what
    * BEGIN saved, and the two fields must be nulled exactly once per pair or
    * the player gets stuck at the girl's position.
    */
   @SubscribeEvent
   public void onRenderTick(RenderFrameEvent.Post event) {
      this.onRenderTick(event, true, event.getPartialTick().getGameTimeDeltaPartialTick(false));
   }

   /// Galath riding him (her leech scene from her charge, or her cowgirl), or null. Her scene camera bone never took
   /// over there, so his view stayed at standing height where she is: behind and over her. Found by where he is (her
   /// scene partner isn't always known on his side).
   static BaseGirlEntity leechGirl(Minecraft mc) {
      try {
         for (BaseGirlEntity girl : BaseGirlEntity.getGirlEntityList(true)) {
            Action action = girl.getCurrentAction();
            if ((girl instanceof com.goonercraft.entity.GalathEntity || girl instanceof com.goonercraft.entity.AmalythEntity) && !girl.isRemoved() && girl.level() == mc.player.level()
               && girl.distanceToSqr(mc.player) < 9.0
               && (action == Action.RAPE_INTRO || action == Action.RAPE_ON_GOING || action == Action.RAPE_CUM || action == Action.RAPE_CUM_IDLE)) {
               return girl;
            }
         }
      } catch (ConcurrentModificationException ignored) {
      }

      return null;
   }

   /// The camera of her riding scenes: an entity of its own the game looks through (moving the player for a frame no
   /// longer moves the camera in 26.3), at his head on the ground, turned the way he looks. True while it is used.
   private static net.minecraft.client.player.RemotePlayer leechCam;

   static boolean leechView(Minecraft mc) {
      BaseGirlEntity leech = mc.options.getCameraType().isFirstPerson() ? leechGirl(mc) : null;
      if (leech == null) {
         if (leechCam != null && mc.getCameraEntity() == leechCam) {
            mc.setCameraEntity(mc.player);
         }

         return false;
      }

      lookFrom(mc, leechCamera(leech));
      return true;
   }

   /// His view from `at` (his eyes there), turned the way he looks: the camera entity [#leechCam] placed there and
   /// looked through.
   static void lookFrom(Minecraft mc, Vec3 at) {
      if (leechCam == null || leechCam.level() != mc.level) {
         leechCam = new net.minecraft.client.player.RemotePlayer(mc.level, mc.player.getGameProfile());
      }

      Vec3 eye = at.subtract(0.0, leechCam.getEyeHeight(), 0.0);
      leechCam.setPos(eye.x, eye.y, eye.z);
      leechCam.xo = leechCam.xOld = eye.x;
      leechCam.yo = leechCam.yOld = eye.y;
      leechCam.zo = leechCam.zOld = eye.z;
      leechCam.setYRot(mc.player.getYRot());
      leechCam.setXRot(mc.player.getXRot());
      leechCam.yRotO = mc.player.yRotO;
      leechCam.xRotO = mc.player.xRotO;
      leechCam.setYHeadRot(mc.player.getYHeadRot());
      leechCam.yHeadRotO = mc.player.yHeadRotO;
      if (mc.getCameraEntity() != leechCam) {
         mc.setCameraEntity(leechCam);
      }
   }

   /// His eyes in her riding scenes: at his head, lying on the ground in front of her ([#LEECH_HEAD_OUT] blocks out
   /// along her facing, [#LEECH_HEAD_UP] up); his view looks up at her (GalathFlightData#leechYaw / LEECH_PITCH).
   static Vec3 leechCamera(BaseGirlEntity girl) {
      Vec3 feet = girl.isAnchored() ? girl.getTargetPosition() : girl.position();
      Vec3 head = girl.getCachedBoneOffset("boyCam");   // his head as her scene poses it (once her model has drawn)
      if (!Vec3.ZERO.equals(head)) {
         return feet.add(head);
      }

      double r = Math.toRadians(girl.getYawRotation());
      return feet.add(-Math.sin(r) * LEECH_HEAD_OUT, LEECH_HEAD_UP, Math.cos(r) * LEECH_HEAD_OUT);
   }

   static final double LEECH_HEAD_OUT = 1.3;
   static final double LEECH_HEAD_UP = 0.35;

   /// Body of the old `RenderTickEvent` handler; `end` = old `event.phase == Phase.END`.
   void onRenderTick(RenderFrameEvent event, boolean end, float renderTickTime) {
      Minecraft mc = Minecraft.getInstance();
      if (mc.player != null) {
         if (end) {
            if (this.position != null) {
               mc.player.setPos(this.position.x, this.position.y, this.position.z);
               mc.player.xOld = this.rotation.x;
               mc.player.yOld = this.rotation.y;
               mc.player.zOld = this.rotation.z;
               if (this.portPrevPosition != null) {
                  mc.player.xo = this.portPrevPosition.x;
                  mc.player.yo = this.portPrevPosition.y;
                  mc.player.zo = this.portPrevPosition.z;
               }

               this.position = null;
               this.rotation = null;
               this.portPrevPosition = null;
            }
         } else {
            // first person: his eyes at the stand-in's; F5: the camera goes round them (the wheel moves it: SceneZoom)
            if (mc.options.getCameraType().isFirstPerson() && leechView(mc)) {
               return;
            }

            BaseGirlEntity girl = BaseGirlEntity.getGirlByUUID(mc.player.getUUID(), Boolean.valueOf(false));
            boolean viewed = false;
            if (girl != null) {
               if (girl.getCurrentAction().useBoyCam || standInCamera(girl)) {
                  // her model hasn't placed his camera bone yet (the scene's first frame): his own eyes, not her feet
                  if (!girl.isCustomType() && !Vec3.ZERO.equals(girl.getCachedBoneOffset("boyCam"))) {
                     Vec3 bonePos = girl.isAnchored()
                        ? girl.getCachedBoneOffset("boyCam").add(girl.getTargetPosition())
                        : girl.getCachedBoneOffset("boyCam")
                           .add(
                              RotationHelper.lerpVec3dDouble(new Vec3(girl.xOld, girl.yOld, girl.zOld), girl.position(), renderTickTime)
                           );
                     bonePos = this.steady(girl, bonePos);
                     // through a camera entity there (moving him for the frame no longer moves the camera in 26.3:
                     // the view stayed at his own eyes, inside her)
                     lookFrom(mc, bonePos);
                     viewed = true;
                  }
               }
            }

            if (!viewed && leechCam != null && mc.getCameraEntity() == leechCam) {
               mc.setCameraEntity(mc.player);
            }
         }
      }
   }

}
