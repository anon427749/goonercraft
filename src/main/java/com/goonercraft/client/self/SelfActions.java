package com.goonercraft.client.self;

import com.goonercraft.ClientConfig;
import com.goonercraft.client.SexSceneKeyHandler;
import com.goonercraft.client.gui.EdgeMeter;
import com.goonercraft.client.gui.EdgeTuning;
import com.goonercraft.client.gui.HornyMeterHud;
import com.goonercraft.entity.BaseGirlEntity;
import com.goonercraft.entity.SelfEntity;
import com.goonercraft.entity.GoonerCraftEntities;
import com.goonercraft.networking.PacketHandler;
import com.goonercraft.networking.SelfActionPacket;
import com.goonercraft.networking.SelfStatePacket;
import com.goonercraft.networking.SelfShowPacket;
import net.minecraft.world.entity.player.Player;
import com.goonercraft.client.ClientProxy;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderPlayerEvent;

/// CLIENT: the player's solo actions - for now masturbating ([#startMasturbate]: the "Masturbate" key, or the "You"
/// panel of the UI). First person: the player looks down at his own body (the scene stand-in, [SelfEntity], whose head
/// stays out of his view; the vanilla hands are hidden) stroking his dick. It runs on the scenes' edging meter
/// ([EdgeMeter]): slow strokes fill it slower than it drains, holding Shift strokes faster and fills it; in the red zone
/// his tip drips; going over the top finishes ([SelfActionPacket]): into the condom in his dick slot (it fills up, or
/// tears), else out, where he looks: a short aim window ([EdgeTuning#AIM_TICKS]), then the spurts fly at the crosshair
/// (an arc that lands on the aimed spot, a little spread) and follow his view while they last. Right Shift (or the leave
/// plate) stops at any time - the stand-in counts as a scene for the scene key handler. He hears it: a stroke (with a
/// condom on, a wet squish) each time his hand turns, the spurts of the finish (a squelch into the condom, else a splurt).
///
/// "Show own dick" ([ClientConfig#SHOW_OWN_DICK]): in normal play a second stand-in in dick-only mode follows his body,
/// jiggling with his movement, with the worn condom on it (asked from the server every [#CONDOM_SYNC] ticks). It has no
/// interaction player (it is not a scene; the skin falls back to the local player's).
public class SelfActions {
   static final int CONDOM_SYNC = 40;
   private static SelfEntity ownDick;
   private static int lastCondom = -1;
   private static String lastLook = "|-1";
   /// Ticks left of the aim window before the finish (-1: none), and how far the aim ray looks (blocks).
   private static int aimTicks = -1;
   static final double AIM_REACH = 16.0;
   /// First person: his body is drawn this far behind his eyes (blocks), so the camera looks down past his chest at his
   /// hands and dick instead of into his shoulders.
   static final double FIRST_PERSON_BACK = 0.24;
   /// The cum animation (2.2 s) plus a moment to look at it.
   static final int CUM_TICKS = 60;
   private static SelfEntity body;
   private static CameraType cameraBefore;
   private static int cumTicks = -1;
   /// After a finish he needs a break before the next one ([#COOLDOWN_MS]); when the last one finished (ms).
   static final long COOLDOWN_MS = 3L * 60L * 1000L;
   private static long lastFinish;
   /// Where in the stroke his hand is (0..1, one up-and-down; the stroke animations are 24 / 10 ticks long): a stroke
   /// sound at each end ([#sounds]).
   private static float strokePhase;
   /// Dev checks only (porttest/SelfShots): an animation pose that replaces the stroking while set.
   public static String debugPose;

   /// Dev checks only: forgets the last finish (no cooldown for the next start).
   public static void resetCooldown() {
      lastFinish = 0L;
   }

   /// Whether a solo action is running.
   public static boolean active() {
      return body != null;
   }

   /// Starts masturbating (does nothing during a scene or while already at it).
   public static void startMasturbate() {
      Minecraft mc = Minecraft.getInstance();
      LocalPlayer player = mc.player;
      if (player == null || mc.level == null || active() || SexSceneKeyHandler.inScene(mc, player.getUUID())) {
         return;
      }

      com.goonercraft.entity.BaseGirlEntity girl = com.goonercraft.genderfluid.GenderFluid.girlOf(player);
      if (girl != null) {   // a girl now (Gender Fluid): her own solo (Shift faster, the finish key to come)
         if (girl.scenes().named("solo") != null) {
            com.goonercraft.networking.PacketHandler.networkWrapper.sendToServer(
               new com.goonercraft.genderfluid.GenderFluidPacket(com.goonercraft.genderfluid.GenderFluidPacket.SOLO));
         } else {
            player.sendOverlayMessage(net.minecraft.network.chat.Component.translatable("goonercraft.ui.you.as_girl"));
         }

         return;
      }

      long rest = lastFinish + COOLDOWN_MS - net.minecraft.util.Util.getMillis();
      if (lastFinish > 0L && rest > 0L && !player.isCreative()) {   // no break needed in creative
         player.sendOverlayMessage(net.minecraft.network.chat.Component.translatable("goonercraft.self.cooldown", (rest + 59999L) / 60000L));
         return;
      }

      SelfEntity self = new SelfEntity(GoonerCraftEntities.SelfEntity.get(), mc.level);
      self.setId(-1000 - player.getId());
      self.bind(player, -1);
      follow(self, player);
      self.pose = "stroke_slow";
      self.onLeave = SelfActions::stop;
      mc.level.addEntity(self);
      body = self;
      cumTicks = -1;
      aimTicks = -1;
      cameraBefore = null;   // (his camera stays as it was: first person was forced on him, his view locked to it)
      // he can walk around while at it (no movement lock); Shift strokes faster
      HornyMeterHud.resetHornyMeter();
      HornyMeterHud.showHornyMeter();
      PacketHandler.networkWrapper.sendToServer(new SelfActionPacket(SelfActionPacket.START));
   }

   /// Ends the solo action (Right Shift, the leave plate, or after the finish).
   public static void stop() {
      Minecraft mc = Minecraft.getInstance();
      SelfEntity self = body;
      body = null;
      cumTicks = -1;
      aimTicks = -1;
      EdgeMeter.hint = null;
      if (self != null && mc.level != null) {
         mc.level.removeEntity(self.getId(), Entity.RemovalReason.DISCARDED);
      }

      if (cameraBefore != null) {
         mc.options.setCameraType(cameraBefore);
         cameraBefore = null;
      }

      HornyMeterHud.hideHornyMeter();
      HornyMeterHud.resetHornyMeter();
   }

   /// From the server: the worn condom, and whether this load went onto the floor.
   public static void onState(int condom, boolean onFloor, String look) {
      int state = condom == SelfStatePacket.TORN ? BaseGirlEntity.CONDOM_TORN : condom;
      lastCondom = state == BaseGirlEntity.CONDOM_TORN ? -1 : state;
      lastLook = look;
      if (ownDick != null) {
         ownDick.setCondom(lastCondom);
         ownDick.setCondomLook(look);
      }

      SelfEntity self = body;
      if (self == null) {
         return;
      }

      self.setCondom(state);
      self.setCondomLook(look);
      spurtsOut = onFloor && cumTicks >= 0;
      if (spurtsOut) {
         spurt(self, 1.0);   // the first spurt (its tick has passed by the time the server answers)
      }
   }

   /// Whether this finish's spurts go out (no condom): onto whatever is in front of him ([#spurt]).
   private static boolean spurtsOut;

   /// A spurt from the tip of his dick ([FluidDrops#spurt]) at what he looks at (the crosshair, up to [#AIM_REACH]
   /// blocks): aimed a little above it so its arc comes down on the spot, with a little spread; `strength` 1 for the
   /// first, less for the next (slower, so a little short).
   private static void spurt(SelfEntity self, double strength) {
      Vec3 at = tipOf(self);
      LocalPlayer player = Minecraft.getInstance().player;
      Vec3 target = player == null ? at.add(Vec3.directionFromRotation(-10.0F, self.getYRot()).scale(3.0)) : aimPoint(player);
      double speed = EdgeTuning.AIM_SPEED * (0.55 + 0.45 * strength);
      Vec3 to = target.subtract(at);
      double distance = to.length();
      double flight = distance / Math.max(0.05, speed * 0.93);   // ticks (the drag slows it a little)
      double lift = Math.min(0.5 * com.goonercraft.client.fluid.FluidDrops.GRAVITY * flight * flight, distance * 1.2);
      double spread = Math.toRadians(EdgeTuning.SPREAD_DEGREES);
      java.util.Random random = new java.util.Random();
      Vec3 direction = to.add(0.0, lift, 0.0).normalize()
         .add(random.nextGaussian() * spread, random.nextGaussian() * spread, random.nextGaussian() * spread);
      com.goonercraft.client.fluid.FluidDrops.spurt(at, direction, speed, (int)Math.round(14 * strength + 8),
         com.goonercraft.client.fluid.FluidDrops.REF_VOLUME * 8.0 * strength, self);
      share(SelfShowPacket.fx(SelfShowPacket.SPURT, (float)direction.x, (float)direction.y, (float)direction.z, (float)speed, (float)strength, null));
   }

   /// Tells the server (for the players near him, [RemoteSelves]) something that just happened at his body.
   static void share(SelfShowPacket packet) {
      if (Minecraft.getInstance().getConnection() != null) {
         PacketHandler.networkWrapper.sendToServer(packet);
      }
   }

   /// What he showed others last ([#shareState]): mode, pose, condom, look and his entity id, as one key.
   private static String shared = "";

   /// Every tick: what the players near him see of his body (his solo, his dick out), sent when it changes.
   private static void shareState(Player player) {
      SelfEntity self = body != null ? body : ownDick;
      byte mode = player == null || self == null ? SelfShowPacket.NONE : self == body ? SelfShowPacket.SOLO : SelfShowPacket.DICK;
      String pose = self == null ? "idle" : self.pose;
      int condom = self == null ? -1 : self.condom();
      String look = self == null ? "|-1" : self.condomLook();
      String key = mode + "/" + pose + "/" + condom + "/" + look + "/" + (player == null ? -1 : player.getId());
      if (!key.equals(shared)) {
         shared = key;
         if (player != null) {
            share(SelfShowPacket.state(mode, pose, condom, look));
         }
      }
   }

   /// What his crosshair is on (a block within [#AIM_REACH]), else that far along his view.
   private static Vec3 aimPoint(LocalPlayer player) {
      Vec3 eye = player.getEyePosition(1.0F);
      Vec3 end = eye.add(player.getViewVector(1.0F).scale(AIM_REACH));
      net.minecraft.world.phys.HitResult hit = player.level().clip(new net.minecraft.world.level.ClipContext(eye, end,
         net.minecraft.world.level.ClipContext.Block.COLLIDER, net.minecraft.world.level.ClipContext.Fluid.NONE, player));
      return hit.getType() == net.minecraft.world.phys.HitResult.Type.MISS ? end : hit.getLocation();
   }

   /// The tip of his dick: the stand-in's `nut` anchor as last drawn, else [#tip].
   static Vec3 tipOf(SelfEntity self) {
      Vec3 at = com.goonercraft.client.fluid.BodyFluid.anchor(self, "nut");
      return at == null || at.distanceTo(self.position()) > 2.0 ? tip(self) : at;
   }

   /// The tip of his dick in the world: hip height a little in front of him (the cached `nut` bone of the stand-in
   /// comes out at his feet, so it is not used).
   private static Vec3 tip(BaseGirlEntity g) {
      return g.position().add(Vec3.directionFromRotation(0.0F, g.getYRot()).scale(0.35)).add(0.0, 0.72, 0.0);
   }

   /// Puts the stand-in exactly where his body is, this tick and the last one, so it is drawn at his body's smoothed
   /// position every frame (copying only the current position made it trail behind him between ticks).
   static void follow(SelfEntity self, Player player) {
      self.setPos(player.getX(), player.getY(), player.getZ());
      self.xo = player.xo;
      self.yo = player.yo;
      self.zo = player.zo;
      self.xOld = player.xOld;
      self.yOld = player.yOld;
      self.zOld = player.zOld;
      self.setYRot(player.yBodyRot);
      self.yRotO = player.yBodyRotO;
      self.setXRot(0.0F);
      self.xRotO = 0.0F;
      self.setYBodyRot(player.yBodyRot);
      self.yBodyRotO = player.yBodyRotO;
      self.setYHeadRot(player.yBodyRot);
      self.yHeadRotO = player.yBodyRotO;
      self.setYawRotation(player.yBodyRot);
   }

   @SubscribeEvent
   public void onClientTick(ClientTickEvent.Post event) {
      Minecraft mc = Minecraft.getInstance();
      if (ClientProxy.keyBindings != null && ClientProxy.keyBindings.length > 4 && ClientProxy.keyBindings[4].consumeClick() && mc.gui.screen() == null) {
         if (active()) {
            stop();
         } else {
            startMasturbate();
         }
      }

      SelfEntity self = body;
      LocalPlayer player = mc.player;
      tickOwnDick(mc, player);
      shareState(player);
      if (self == null) {
         return;
      }

      if (player == null || mc.level == null || self.level() != mc.level || player.isDeadOrDying()) {
         stop();
         return;
      }

      follow(self, player);
      if (mc.options.getCameraType().isFirstPerson()) {   // his eyes in front of his chest, looking down past it
         Vec3 back = Vec3.directionFromRotation(0.0F, self.getYRot()).scale(-FIRST_PERSON_BACK);
         self.setPos(self.getX() + back.x, self.getY(), self.getZ() + back.z);
         self.xo += back.x;
         self.zo += back.z;
         self.xOld += back.x;
         self.zOld += back.z;
      }

      if (cumTicks >= 0) {
         self.pose = "cum";
         if (cumTicks == 0 || cumTicks == 9 || cumTicks == 17) {   // three spurts, into the condom or out
            // into the condom: the scenes' own cum sound (it was the fill sound, which plays nowhere else)
            sound(player, self.wearsCondom() ? "sfx.cum_in" : "sfx.splurt", 0.7F - cumTicks * 0.012F, 1.0F);
            if (spurtsOut && cumTicks > 0) {
               spurt(self, cumTicks == 9 ? 0.75 : 0.5);
            }
         }

         // after the spurts it keeps coming a little: weaker and weaker pulses that only well up and run down him
         if (spurtsOut && (cumTicks == 25 || cumTicks == 33 || cumTicks == 42 || cumTicks == 52)) {
            dribble(self, cumTicks == 25 ? 0.9 : cumTicks == 33 ? 0.6 : 0.35);
         }

         if (cumTicks == 4 || cumTicks == 22 || cumTicks == 34) {   // the slowing strokes of the finish
            sound(player, "sfx.stroke", 0.35F, 0.85F);
         }

         if (++cumTicks > CUM_TICKS) {
            stop();
         }

         return;
      }

      boolean fast = aimTicks >= 0 || mc.options.keyShift.isDown();
      self.pose = debugPose != null ? debugPose : fast ? "stroke_fast" : "stroke_slow";
      float before = strokePhase;
      strokePhase = (strokePhase + 1.0F / (fast ? 10.0F : 24.0F)) % 1.0F;
      if (strokePhase < before || before < 0.5F && strokePhase >= 0.5F) {   // the hand turned: at the base, or at the tip
         sound(player, self.wearsCondom() ? "sfx.squish" : "sfx.stroke", fast ? 0.5F : 0.35F, (fast ? 1.15F : 0.95F) + player.getRandom().nextFloat() * 0.1F);
         EdgeMeter.thrust();   // the gain comes with his strokes
      }

      if (aimTicks >= 0) {   // over the top: a moment to aim, then it comes
         if (--aimTicks < 0) {
            finish(self);
         }

         return;
      }

      if (EdgeMeter.advance(fast ? EdgeTuning.SOLO_FAST_FILL : EdgeTuning.SOLO_SLOW_FILL, true)) {
         lastFinish = net.minecraft.util.Util.getMillis();
         if (self.wearsCondom()) {
            finish(self);   // into the condom: nothing to aim
         } else {
            aimTicks = EdgeTuning.AIM_TICKS;
            EdgeMeter.hint = "goonercraft.hud.aim";
            sound(player, "sfx.stroke", 0.6F, 1.3F);
         }
      } else if (!self.wearsCondom()) {
         precum(self);
      }
   }

   /// Ticks since his last drop of precum.
   private static int precumTicks;

   /// Edging: precum beads at his tip and drips off, now and then once he is past halfway, more often the closer he
   /// gets, and steadily in the red zone; a small clear drop that hangs a moment (it starts slow) and falls.
   private static void precum(SelfEntity self) {
      double level = com.goonercraft.client.gui.HornyMeterHud.meterValue;
      if (level < 0.5) {
         precumTicks = 0;
         return;
      }

      int every = EdgeMeter.inRed() ? 14 : (int)Math.round(70 - 80 * (level - 0.5));
      if (++precumTicks < every) {
         return;
      }

      precumTicks = 0;
      double scale = EdgeMeter.inRed() ? 0.55 : 0.35;
      com.goonercraft.client.fluid.FluidDrops.emit(tipOf(self), new Vec3(0.0, -0.004, 0.0),
         com.goonercraft.client.fluid.FluidDrops.REF_VOLUME * scale, self, 6);
      share(SelfShowPacket.fx(SelfShowPacket.PRECUM, 0.0F, 0.0F, 0.0F, 0.0F, (float)scale, null));
   }

   /// One weak pulse after the spurts: a few drops that well up at his tip and roll off it.
   static void dribble(SelfEntity self, double strength) {
      if (self == body) {
         share(SelfShowPacket.fx(SelfShowPacket.DRIBBLE, 0.0F, 0.0F, 0.0F, 0.0F, (float)strength, null));
      }

      Vec3 at = tipOf(self);
      Vec3 forward = Vec3.directionFromRotation(10.0F, self.getYRot()).scale(0.03 * strength);
      for (int i = 0; i < 2 + (int)Math.round(2 * strength); i++) {
         com.goonercraft.client.fluid.FluidDrops.emit(at, forward.add(0.0, -0.005 * i, 0.0),
            com.goonercraft.client.fluid.FluidDrops.REF_VOLUME * (0.6 + 0.8 * strength), self, 6);
      }
   }

   /// The finish: the cum animation and the server's answer (condom or out, [#onState]).
   private static void finish(SelfEntity self) {
      aimTicks = -1;
      cumTicks = 0;
      spurtsOut = false;
      self.pose = "cum";
      PacketHandler.networkWrapper.sendToServer(new SelfActionPacket(SelfActionPacket.CUM));
   }

   /// No vanilla hands while his own body strokes in first person.
   @SubscribeEvent
   public void onRenderHand(net.neoforged.neoforge.client.event.RenderHandEvent event) {
      if (body != null) {
         event.setCanceled(true);
      }
   }

   /// A sound of the mod (`goonercraft:<name>`) at him, only for him.
   static void sound(LocalPlayer player, String name, float volume, float pitch) {
      share(SelfShowPacket.fx(SelfShowPacket.SOUND, 0.0F, 0.0F, 0.0F, volume, pitch, name));
      player.level().playLocalSound(player.getX(), player.getY() + 0.8, player.getZ(),
         net.minecraft.sounds.SoundEvent.createVariableRangeEvent(net.minecraft.resources.Identifier.fromNamespaceAndPath("goonercraft", name)),
         net.minecraft.sounds.SoundSource.PLAYERS, volume, pitch, false);
   }

   /// The own-dick view: shown while the setting is on and no solo action or scene shows his body; follows his body,
   /// lowered when he sneaks, hidden in poses where his hips are elsewhere (swimming, flying, sleeping, riding).
   private static void tickOwnDick(Minecraft mc, LocalPlayer player) {
      boolean want = player != null && mc.level != null && body == null && ClientConfig.SHOW_OWN_DICK.get()
         && !player.isSpectator() && !SexSceneKeyHandler.inScene(mc, player.getUUID())
         && com.goonercraft.genderfluid.GenderFluid.girlOf(player) == null;   // a girl now: none
      if (!want) {
         if (ownDick != null) {
            if (mc.level != null) {
               mc.level.removeEntity(ownDick.getId(), Entity.RemovalReason.DISCARDED);
            }

            ownDick = null;
         }

         return;
      }

      if (ownDick == null || ownDick.level() != mc.level || ownDick.isRemoved()) {
         SelfEntity dick = new SelfEntity(GoonerCraftEntities.SelfEntity.get(), mc.level);
         dick.setId(-2000 - player.getId());
         dick.dickOnly = true;
         dick.pose = "idle";
         dick.setCondom(lastCondom);
         dick.setCondomLook(lastLook == null ? "|-1" : lastLook);   // null in a hot-swapped game (new static field)
         follow(dick, player);
         mc.level.addEntity(dick);
         ownDick = dick;
         PacketHandler.networkWrapper.sendToServer(new SelfActionPacket(SelfActionPacket.QUERY));
      }

      follow(ownDick, player);
      if (player.isCrouching()) {   // lowered with his hips, both ends of the frame's interpolation
         ownDick.setPos(ownDick.getX(), ownDick.getY() - 0.2, ownDick.getZ());
         ownDick.yo -= 0.2;
         ownDick.yOld -= 0.2;
      }

      ownDick.visible = !player.isSwimming() && !player.isFallFlying() && !player.isSleeping() && !player.isPassenger() && !player.isInvisible();
      if (player.tickCount % CONDOM_SYNC == 0) {
         PacketHandler.networkWrapper.sendToServer(new SelfActionPacket(SelfActionPacket.QUERY));
      }
   }

   /// The vanilla player body is hidden while the stand-in shows it.
   @SubscribeEvent
   public void onRenderPlayer(RenderPlayerEvent.Pre<?> event) {
      Minecraft mc = Minecraft.getInstance();
      if (body != null && mc.player != null && event.getRenderState().id == mc.player.getId()) {
         event.setCanceled(true);
      }
   }
}
