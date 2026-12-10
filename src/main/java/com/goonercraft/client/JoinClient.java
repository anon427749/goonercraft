package com.goonercraft.client;

import com.goonercraft.Main;
import com.goonercraft.entity.BaseGirlEntity;
import com.goonercraft.entity.JoinScenes;
import com.goonercraft.scene.SceneDefinition;
import java.util.ConcurrentModificationException;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;

/// CLIENT: the joining player's side of [JoinScenes]: her join menu, his place in her scene (held at the join's pose
/// every tick, as her partner is) and his way out (Right Shift twice, [SexSceneKeyHandler]).
@EventBusSubscriber(modid = Main.MODID, value = Dist.CLIENT)
public final class JoinClient {
   /// His rig's head bone, and how far his eyes are above its pivot (blocks).
   static final String HEAD = "Head2_j";
   static final double EYE_ABOVE_NECK = 0.25;

   private JoinClient() {
   }

   /// The girl whose scene the local player joined, or null.
   public static BaseGirlEntity joined() {
      Minecraft mc = Minecraft.getInstance();
      if (mc.player == null) {
         return null;
      }

      UUID me = mc.player.getUUID();
      try {
         for (BaseGirlEntity girl : BaseGirlEntity.getGirlEntityList(true)) {
            if (!girl.isRemoved() && girl.level().isClientSide() && me.equals(JoinScenes.joiner(girl))) {
               return girl;
            }
         }
      } catch (ConcurrentModificationException ignored) {
      }

      return null;
   }

   /// A right click on her partner (or her joiner) mid-scene is a click on her: his body is hidden but his hitbox
   /// stands over hers, so from behind or the side the click would hit him and never reach her.
   @SubscribeEvent
   public static void onInteract(net.neoforged.neoforge.event.entity.player.PlayerInteractEvent.EntityInteract event) {
      if (!event.getLevel().isClientSide() || event.getHand() != net.minecraft.world.InteractionHand.MAIN_HAND
         || !(event.getTarget() instanceof Player target) || target == event.getEntity()) {
         return;
      }

      BaseGirlEntity girl = sceneOf(target);
      if (girl == null) {   // a player who is a girl (Gender Fluid): his hitbox is where her body is
         girl = com.goonercraft.genderfluid.GenderFluid.girlOf(target);
      }

      String menu = girl == null ? null : JoinScenes.offer(girl, event.getEntity());
      if (menu != null) {
         openMenu(girl, event.getEntity(), menu);
         event.setCanceled(true);
      }
   }

   /// The girl `player` is in a scene with (her partner or her joiner), on this client, or null.
   static BaseGirlEntity sceneOf(Player player) {
      UUID id = player.getUUID();
      try {
         for (BaseGirlEntity girl : BaseGirlEntity.getGirlEntityList(true)) {
            if (!girl.isRemoved() && girl.level().isClientSide()
               && (id.equals(girl.getInteractionPlayerUUID()) || id.equals(JoinScenes.joiner(girl)))) {
               return girl;
            }
         }
      } catch (ConcurrentModificationException ignored) {
      }

      return null;
   }

   /// Her right-click mid-scene: the join menu (one entry: her join's `menu`).
   public static void openMenu(BaseGirlEntity girl, Player player, String menu) {
      com.goonercraft.client.entity.PortEntityClient.openInteraction(girl, player, new String[]{menu}, null, false);
   }

   /// Her menu's pick: the join asked of her partner. False for any other option.
   public static boolean menuAction(BaseGirlEntity girl, String action) {
      Minecraft mc = Minecraft.getInstance();
      if (mc.player == null || !action.equals(JoinScenes.offer(girl, mc.player))) {
         return false;
      }

      girl.sendChange("joinRequest", "");
      return true;
   }

   /// Right Shift twice while joined: out of her scene (her partner's goes on).
   public static boolean leave() {
      BaseGirlEntity girl = joined();
      if (girl == null) {
         return false;
      }

      girl.sendChange("joinLeave", "");
      return true;
   }

   /// His meter went over the top ([com.goonercraft.client.gui.EdgeMeter]): he finishes in her mouth.
   public static void finish(BaseGirlEntity girl) {
      girl.sendChange("joinFinish", "");
   }

   /// His edging meter is up (while he is in her scene).
   private static boolean meter;

   /// His meter: up, empty, when he comes in; away when he is out again.
   static void meter(BaseGirlEntity girl) {
      if ((girl != null) == meter) {
         return;
      }

      meter = girl != null;
      com.goonercraft.client.gui.HornyMeterHud.resetHornyMeter();
      com.goonercraft.client.gui.EdgeMeter.reset();
      if (meter) {
         com.goonercraft.client.gui.HornyMeterHud.showHornyMeter();
      } else {
         com.goonercraft.client.gui.HornyMeterHud.hideHornyMeter();
      }
   }

   /// Per girl with a joiner: the tick his finish began (his own, or with her partner's) and which, -1 none.
   private static final java.util.Map<Integer, int[]> CUMS = new java.util.HashMap<>();
   /// Ticks into his finish his spurts come: on his own (`_joincum`, his cum at its own speed), with her partner
   /// (her `_join` finish, his cum squeezed into hers); then a few drips from her mouth.
   static final int[] OWN_SPURTS = {52, 60, 68}, WITH_SPURTS = {30, 35, 40};
   static final int DRIPS_FROM = 20, DRIPS_FOR = 80;

   /// Every tick, for every girl with a joiner here: his cum at her mouth when he finishes (every client sees it).
   static void cums(Minecraft mc) {
      if (mc.level == null) {
         CUMS.clear();
         return;
      }

      java.util.Set<Integer> seen = new java.util.HashSet<>();
      try {
         for (BaseGirlEntity girl : BaseGirlEntity.getGirlEntityList(true)) {
            if (girl.isRemoved() || !girl.level().isClientSide() || JoinScenes.joiner(girl) == null) {
               continue;
            }

            JoinScenes.Join join = JoinScenes.of(girl.scenes().scene());
            if (join == null || join.mouth() == null) {
               continue;
            }

            seen.add(girl.getId());
            if (!girl.boneTrackingList.contains(join.mouth())) {
               girl.boneTrackingList.add(join.mouth());
            }

            SceneDefinition.Step step = girl.scenes().step();
            boolean own = JoinScenes.finishing(girl);
            boolean with = !own && step != null && !step.loop && join.animations().containsKey(step.animation);   // her partner's finish
            int[] state = CUMS.computeIfAbsent(girl.getId(), id -> new int[]{-1, 0});
            if (!own && !with) {
               state[0] = -1;
               continue;
            }

            if (state[0] < 0) {
               state[0] = 0;
               state[1] = own ? 1 : 2;
            }

            cumTick(girl, join, state[0]++, state[1] == 1 ? OWN_SPURTS : WITH_SPURTS);
         }
      } catch (java.util.ConcurrentModificationException ignored) {
      }

      CUMS.keySet().retainAll(seen);
   }

   /// One tick of his finish `tick` ticks in: at his first spurt his cum comes out of her mouth onto her lips and chin
   /// in pulses (it stays on her face, [com.goonercraft.client.fluid.GirlCum#aimed]), then drips off it a while.
   static void cumTick(BaseGirlEntity girl, JoinScenes.Join join, int tick, int[] spurts) {
      Vec3 offset = girl.getCachedBoneOffset(join.mouth());
      if (offset.lengthSqr() < 1.0E-8) {
         return;
      }

      Vec3 base = girl.isAnchored() ? girl.getTargetPosition() : girl.position();
      Vec3 ahead = Vec3.directionFromRotation(0.0F, girl.getYawRotation());
      if (tick == spurts[0]) {
         java.util.function.Supplier<Vec3> mouth = () -> {
            Vec3 now = girl.getCachedBoneOffset(join.mouth());
            return (girl.isAnchored() ? girl.getTargetPosition() : girl.position()).add(now);
         };
         com.goonercraft.client.fluid.GirlCum.aimed(girl, () -> mouth.get().add(ahead.scale(0.14)).add(0.0, 0.02, 0.0),
            () -> mouth.get().add(0.0, -0.06, 0.0), spurts.length, 0.12);
      }

      int last = spurts[spurts.length - 1];
      if (tick > last + DRIPS_FROM && tick < last + DRIPS_FROM + DRIPS_FOR && tick % 9 == 0) {
         com.goonercraft.client.fluid.FluidDrops.emit(base.add(offset).add(ahead.scale(0.05)).add(0.0, -0.08, 0.0), new Vec3(0.0, -0.004, 0.0),
            com.goonercraft.client.fluid.FluidDrops.REF_VOLUME * 0.8, null, 0);
      }
   }

   /// Every tick: the joiner stays at his place in front of her.
   @SubscribeEvent
   public static void onClientTick(ClientTickEvent.Post event) {
      Minecraft mc = Minecraft.getInstance();
      cums(mc);
      BaseGirlEntity girl = mc.player == null ? null : joined();
      meter(girl);
      if (girl == null || mc.player == null) {
         return;
      }

      SceneDefinition.Step step = girl.scenes().step();
      if (JoinScenes.finishing(girl) || step != null && !step.loop && JoinScenes.joinable(girl)) {
         com.goonercraft.client.gui.HornyMeterHud.meterValue = 1.0;   // he finishes (on his own, or with her partner)
      }

      JoinScenes.Join join = JoinScenes.of(girl.scenes().scene());
      if (join == null) {
         return;
      }

      // his eyes in his rig's head (its pivot is his neck), once her renderer has placed it; till then the join's pose
      if (!girl.boneTrackingList.contains(HEAD)) {   // her renderer keeps that bone's place only when asked to
         girl.boneTrackingList.add(HEAD);
      }

      // (her model is drawn at her anchor while anchored: her bones are offsets from there, not from her entity)
      Vec3 base = girl.isAnchored() ? girl.getTargetPosition() : girl.position();
      Vec3 head = steady(girl, girl.getCachedBoneOffset(HEAD));
      Vec3 at = Vec3.ZERO.equals(head) ? JoinScenes.position(girl, join)
         : base.add(head).add(0.0, EYE_ABOVE_NECK - mc.player.getEyeHeight(), 0.0);
      mc.player.setPos(at.x, at.y, at.z);
      mc.player.setDeltaMovement(0.0, 0.0, 0.0);
      // he faces her: when he comes in, and whenever she turns (she settles on the bed after he joined, a new step)
      float facing = girl.getYawRotation();
      boolean known = !Vec3.ZERO.equals(head);
      if (girl != facedGirl || known != facedKnown || Math.abs(net.minecraft.util.Mth.wrapDegrees(facing - facedYaw)) > 1.0F) {
         facedGirl = girl;
         facedYaw = facing;
         facedKnown = known;
         Vec3 to = base.subtract(at);
         float yaw = Vec3.ZERO.equals(head) || to.horizontalDistanceSqr() < 1.0E-4 ? facing + (float)join.pose()[3]
            : (float)Math.toDegrees(Math.atan2(-to.x, to.z));
         mc.player.setYRot(yaw);
         mc.player.yRotO = yaw;
         mc.player.setYHeadRot(yaw);
         mc.player.setXRot((float)join.pose()[4]);
         mc.player.xRotO = mc.player.getXRot();
      }
   }

   /// His rig's head, eased: it rocks with his strokes, and his eyes put right on it shook his view the whole time.
   static Vec3 steady(BaseGirlEntity girl, Vec3 head) {
      if (Vec3.ZERO.equals(head)) {
         return head;
      }

      if (girl != steadyGirl || steadyHead == null || steadyHead.distanceTo(head) > 0.6) {
         steadyGirl = girl;
         steadyHead = head;
      } else {
         steadyHead = steadyHead.add(head.subtract(steadyHead).scale(STEADY));
      }

      return steadyHead;
   }

   /// How much of the way to his rig's head his eyes go each tick.
   static final double STEADY = 0.08;
   private static BaseGirlEntity steadyGirl;
   private static Vec3 steadyHead;

   /// The girl and her yaw he was last turned to face ([#onClientTick]).
   private static BaseGirlEntity facedGirl;
   private static float facedYaw;
   private static boolean facedKnown;
}
