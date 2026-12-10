package com.goonercraft.client.genderfluid;

import com.goonercraft.genderfluid.GenderFluidPacket;
import com.goonercraft.genderfluid.GenderFluid;
import com.goonercraft.genderfluid.GarterSlots;
import com.mojang.blaze3d.platform.InputConstants;
import com.goonercraft.Main;
import com.goonercraft.client.gui.PortGuiLayers;
import com.goonercraft.client.model.GirlAnimationProcessor;
import com.goonercraft.client.model.PortBone;
import com.goonercraft.client.compat.PortGuiDraw;
import com.goonercraft.entity.Action;
import com.goonercraft.entity.BaseGirlEntity;
import com.goonercraft.networking.PacketHandler;
import com.goonercraft.client.ClientProxy;
import com.goonercraft.client.util.HandlePlayerMovement;
import java.util.UUID;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.client.event.RenderGuiLayerEvent;
import net.neoforged.neoforge.client.event.RenderHandEvent;
import net.neoforged.neoforge.client.event.RenderPlayerEvent;

/// CLIENT side of the Gender Fluid potion ([GenderFluid]):
///  - a player who is a girl is never drawn as himself (her body is drawn instead); his own girl body is drawn exactly
///    where he is every frame, so she moves with him without the server's lag;
///  - in her scenes his view is from her eyes (her head hidden from him, his view turned to her partner as the scene
///    starts, then free to look round), his controls off;
///  - an invite from another player shows at the top of his screen: Y yes, N no ([#ACCEPT], [#DECLINE]);
///  - the picker when he drinks it ([GenderFluidScreen]).
@EventBusSubscriber(modid = Main.MODID, value = Dist.CLIENT)
public final class GenderFluidClient {
   public static KeyMapping ACCEPT;
   public static KeyMapping DECLINE;
   /// The invite on screen, or null.
   static Ask asking;
   /// Her eyes: these bones of hers are measured each frame (their pivots: the middle of her eye whites, else her head).
   static final String[] EYES = {"whiteL", "whiteR", "head"};
   /// The partner stand-in's head: where his view turns as one of her scenes starts.
   static final String PARTNER_HEAD = "Head2";
   /// Whether the last frame had his girl body busy (her scene): his controls are locked and freed on the change.
   static boolean wasBusy;
   static int aimFrames;
   static Object aimedScene;
   /// The camera move of this frame, put back after it ([PositionData] does the same for the scene partner).
   static Vec3 savedPos;
   static Vec3 savedOld;
   static Vec3 savedO;

   record Ask(int girl, UUID from, String name, String menu, long until) {
   }

   private GenderFluidClient() {
   }

   /// Test bots that asked this client's player (their scenes are run from here: [BaseGirlEntity#BOT_SCENE]).
   static final java.util.Set<UUID> BOT_IDS = new java.util.HashSet<>();

   static {
      BaseGirlEntity.LOCAL_OWNER = GenderFluidClient::ownedHere;
      BaseGirlEntity.BOT_SCENE = girl -> girl.level().isClientSide() && ownedHere(girl) && girl.getInteractionPlayerUUID() != null && BOT_IDS.contains(girl.getInteractionPlayerUUID());
      BaseGirlEntity.BOT_FAST = girl -> GenderFluidClient.botFast && BaseGirlEntity.BOT_SCENE.test(girl);
   }

   /// Whether the local player is this girl (Gender Fluid).
   static boolean ownedHere(BaseGirlEntity girl) {
      Minecraft mc = Minecraft.getInstance();
      return girl.playerOwned() && mc.player != null && mc.player.getUUID().equals(girl.playerOwner());
   }

   /// Whether the local player's girl body is in a scene (her keys: Right Shift leaves, her HUD shows).
   public static boolean inOwnScene() {
      BaseGirlEntity girl = GenderFluid.girlOf(Minecraft.getInstance().player);
      return girl != null && girl.getCurrentAction() != Action.NULL;
   }

   /// Right Shift twice as the girl: her scene ends (the server resets it like her partner leaving).
   public static void leaveOwnScene() {
      if (inOwnScene()) {
         PacketHandler.networkWrapper.sendToServer(new GenderFluidPacket(GenderFluidPacket.LEAVE));
      }
   }

   // ============================================================ the bot's side of a scene (test bots only)

   /// The bot holds "faster" now; the step it is timing, since when (ms), until when it holds fast, how often it went fast.
   static boolean botFast;
   static Action driveStep;
   static long stepSince;
   static long holdUntil;
   static int fastTimes;
   static long slowFor;
   static Object drivenScene;

   /// What a partner would do, for a bot partner: slow for a while, faster for a while (held), back to slow, twice,
   /// then finish. Run on the girl player's client (the bot has none).
   static void driveBot(BaseGirlEntity girl) {
      if (!BaseGirlEntity.BOT_SCENE.test(girl)) {
         botFast = false;
         drivenScene = null;
         return;
      }

      com.goonercraft.scene.SceneDefinition.Step step = girl.scenes().step();
      if (step == null) {
         return;
      }

      long now = System.currentTimeMillis();
      Object scene = girl.runningScene();
      if (scene != drivenScene) {
         drivenScene = scene;
         fastTimes = 0;
      }

      if (step.action != driveStep) {
         driveStep = step.action;
         stepSince = now;
         slowFor = 6000L + (long)(Math.random() * 3000.0);
         if (now >= holdUntil) {
            botFast = false;
         }
      }

      if (!step.loop) {
         return;
      }

      UUID bot = girl.getInteractionPlayerUUID();
      long in = now - stepSince;
      if (step.shift != null) {   // a slow loop: faster after a while, then the finish
         if (fastTimes >= 2 && in > 4000L && step.finish != null) {
            BaseGirlEntity.triggerCumAction(bot);
         } else if (fastTimes < 2 && in > slowFor) {
            fastTimes++;
            botFast = true;
            holdUntil = now + 5000L + (long)(Math.random() * 2500.0);
            BaseGirlEntity.triggerFastSexAction(bot);
         }
      } else {   // a fast loop: held until it lets go (her `unless_jumping` markers take her back to slow)
         botFast = now < holdUntil;
         if (!botFast && in > 14000L && step.finish != null) {
            BaseGirlEntity.triggerCumAction(bot);
         }
      }
   }

   // ============================================================ her garter slots' frames

   @SubscribeEvent
   public static void onInventoryBackground(net.neoforged.neoforge.client.event.ScreenEvent.Render.Background event) {
      Minecraft mc = Minecraft.getInstance();
      if (!(event.getScreen() instanceof net.minecraft.client.gui.screens.inventory.AbstractContainerScreen<?> screen) || GenderFluid.girlOf(mc.player) == null) {
         return;
      }

      // the survival inventory, or the creative screen's inventory tab (its slots laid out there too: mixin)
      boolean creative = screen instanceof net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen tabs;
      if (!(screen instanceof net.minecraft.client.gui.screens.inventory.InventoryScreen) && !(creative && ((net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen)screen).isInventoryOpen())) {
         return;
      }

      int top = creative ? GarterSlots.CREATIVE_Y : GarterSlots.Y;
      GuiGraphicsExtractor g = event.getGuiGraphics();
      int x0 = screen.getLeftPos() + GarterSlots.X - 4;
      int y0 = screen.getTopPos() + top - 4;
      g.fill(x0, y0, x0 + 24, y0 + GarterSlots.COUNT * 18 + 6, 0xFFC6C6C6);   // a small panel like the inventory's
      g.fill(x0, y0, x0 + 24, y0 + 1, 0xFFFFFFFF);
      g.fill(x0, y0, x0 + 1, y0 + GarterSlots.COUNT * 18 + 6, 0xFFFFFFFF);
      for (int i = 0; i < GarterSlots.COUNT; i++) {
         int x = screen.getLeftPos() + GarterSlots.X - 1;
         int y = screen.getTopPos() + top + i * 18 - 1;
         g.fill(x, y, x + 18, y + 18, 0xFF8B8B8B);
         g.fill(x, y, x + 17, y + 1, 0xFF373737);
         g.fill(x, y, x + 1, y + 17, 0xFF373737);
         g.fill(x + 1, y + 17, x + 18, y + 18, 0xFFFFFFFF);
         g.fill(x + 17, y + 1, x + 18, y + 18, 0xFFFFFFFF);
      }
   }

   // ============================================================ her strip / dress up button

   @SubscribeEvent
   public static void onScreenInit(net.neoforged.neoforge.client.event.ScreenEvent.Init.Post event) {
      Minecraft mc = Minecraft.getInstance();
      if (!(event.getScreen() instanceof net.minecraft.client.gui.screens.inventory.AbstractContainerScreen<?> screen) || mc.player == null
         || !(screen instanceof net.minecraft.client.gui.screens.inventory.InventoryScreen
            || screen instanceof net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen)) {
         return;
      }

      BaseGirlEntity girl = GenderFluid.girlOf(mc.player);
      if (girl == null) {
         return;
      }

      boolean dressed = girl.getEntityData().get(BaseGirlEntity.OUTFIT_INDEX) != 0;
      // over the survival inventory; in creative under the garter's panel on the left (right of it sat on the mod's own
      // buttons)
      boolean creative = screen instanceof net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen;
      event.addListener(net.minecraft.client.gui.components.Button.builder(Component.translatable(dressed ? "action.names.strip" : "action.names.dressup"), button -> {
         PacketHandler.networkWrapper.sendToServer(new GenderFluidPacket(GenderFluidPacket.STRIP));
         button.setMessage(Component.translatable(button.getMessage().getString().equals(I18n.get("action.names.strip")) ? "action.names.dressup" : "action.names.strip"));
      }).bounds(creative ? screen.getLeftPos() - 74 : screen.getLeftPos() + 26,
         creative ? screen.getTopPos() + GarterSlots.CREATIVE_Y + GarterSlots.COUNT * 18 + 8 : screen.getTopPos() - 22, 70, 18).build());
   }

   @SubscribeEvent
   public static void onRegisterKeys(RegisterKeyMappingsEvent event) {
      ACCEPT = new KeyMapping("key.goonercraft.genderfluid.accept", typed('y', InputConstants.KEY_Y), ClientProxy.PORT_KEY_CATEGORY);
      DECLINE = new KeyMapping("key.goonercraft.genderfluid.decline", typed('n', InputConstants.KEY_N), ClientProxy.PORT_KEY_CATEGORY);
      event.register(ACCEPT);
      event.register(DECLINE);
   }

   /// The key that types `letter` on this keyboard's layout (on a QWERTZ keyboard "yes" is the key printed Y, which
   /// GLFW calls Z), else `fallback`.
   static int typed(char letter, int fallback) {
      try {
         for (int key = InputConstants.KEY_A; key <= InputConstants.KEY_Z; key++) {   // (named by the keyboard's layout)
            String name = InputConstants.Type.KEYBOARD.getOrCreate(key).getDisplayName().getString();
            if (name != null && name.equalsIgnoreCase(String.valueOf(letter))) {
               return key;
            }
         }
      } catch (RuntimeException | LinkageError ignored) {   // no GLFW yet
      }

      return fallback;
   }

   /// Once: the yes / no keys still on their old layout-blind defaults (saved as Y / N) move to the keys that type
   /// Y / N on this keyboard.
   static boolean keysChecked;

   static void checkKeys(Minecraft mc) {
      keysChecked = true;
      boolean changed = false;
      for (Object[] entry : new Object[][]{{ACCEPT, 'y', InputConstants.KEY_Y}, {DECLINE, 'n', InputConstants.KEY_N}}) {
         KeyMapping mapping = (KeyMapping)entry[0];
         int old = (Integer)entry[2];
         int key = typed((Character)entry[1], old);
         if (mapping != null && key != old && mapping.getKey().equals(InputConstants.Type.KEYBOARD.getOrCreate(old))) {
            mapping.setKey(InputConstants.Type.KEYBOARD.getOrCreate(key));
            changed = true;
         }
      }

      if (changed) {
         KeyMapping.resetMapping();
         mc.options.save();
      }
   }

   // ============================================================ packets

   public static void handle(GenderFluidPacket packet) {
      Minecraft mc = Minecraft.getInstance();
      mc.execute(() -> {
         if (mc.player == null || mc.level == null) {
            return;
         }

         switch (packet.kind) {
            case GenderFluidPacket.OPEN_PICKER -> mc.gui.setScreen(new GenderFluidScreen());
            case GenderFluidPacket.ASK -> {
               asking = new Ask(packet.girl, packet.player, packet.name, packet.text, System.currentTimeMillis() + GenderFluid.INVITE_TICKS * 50L);
               if (packet.flag) {
                  BOT_IDS.add(packet.player);
               }
               mc.player.playSound(SoundEvents.NOTE_BLOCK_BELL.value(), 0.8F, 1.4F);
            }
            case GenderFluidPacket.RESULT -> {
               if (packet.flag && mc.level.getEntity(packet.girl) instanceof BaseGirlEntity girl) {
                  girl.doAction(packet.text, mc.player.getUUID());   // her menu's own way of starting it
               } else if (!packet.flag) {
                  mc.player.sendOverlayMessage(Component.translatable("goonercraft.genderfluid.declined", packet.name));
               }
            }
            default -> {
            }
         }
      });
   }

   /// The picker's choice.
   public static void choose(String girl) {
      PacketHandler.networkWrapper.sendToServer(GenderFluidPacket.choose(girl));
   }

   /// Her menu (another player's client): a scene picked for a girl a player is goes to him as an invite. True if it did.
   public static boolean inviteInstead(BaseGirlEntity girl, String action) {
      Minecraft mc = Minecraft.getInstance();
      if (!girl.playerOwned() || mc.player == null || mc.player.getUUID().equals(girl.playerOwner())) {
         return false;
      }

      boolean scene = girl.scenes().byMenu(action) != null;
      if (scene) {
         PacketHandler.networkWrapper.sendToServer(GenderFluidPacket.invite(girl.getId(), action));
      }

      return true;   // her other options (follow me, equipment, strip) are not his to pick
   }

   /// The test harness: answers the invite on screen.
   public static boolean answerForTest(boolean yes) {
      if (asking == null) {
         return false;
      }

      reply(yes);
      return true;
   }

   static void reply(boolean yes) {
      Ask ask = asking;
      asking = null;
      if (ask != null) {
         PacketHandler.networkWrapper.sendToServer(GenderFluidPacket.answer(ask.from(), yes));
      }
   }

   // ============================================================ every tick: keys, controls

   /// His idle girl body exactly as he is: where, turned, his walk, his ground and sneak. Every frame and again after
   /// every tick: her own tick pulls her towards the server's last word on her (a step behind him), and on frames with a
   /// tick she was drawn there, jumping back and forth while he walked and turned.
   static void copyBody(BaseGirlEntity girl, LocalPlayer player) {
      girl.setPos(player.getX(), player.getY(), player.getZ());
      girl.xo = player.xo;
      girl.yo = player.yo;
      girl.zo = player.zo;
      girl.xOld = player.xOld;
      girl.yOld = player.yOld;
      girl.zOld = player.zOld;
      girl.setYRot(player.getYRot());
      girl.yRotO = player.yRotO;
      girl.setXRot(player.getXRot());
      girl.xRotO = player.xRotO;
      girl.yBodyRot = player.yBodyRot;
      girl.yBodyRotO = player.yBodyRotO;
      girl.setYHeadRot(player.getYHeadRot());
      girl.yHeadRotO = player.yHeadRotO;
      // his steps, not hers: her own walk state came from her lagging position (the walk stuttered, started over)
      com.goonercraft.mixin.PortWalkAnimationAccessor mine = (com.goonercraft.mixin.PortWalkAnimationAccessor)player.walkAnimation;
      com.goonercraft.mixin.PortWalkAnimationAccessor hers = (com.goonercraft.mixin.PortWalkAnimationAccessor)girl.walkAnimation;
      hers.portSetSpeedOld(mine.portSpeedOld());
      hers.portSetSpeed(mine.portSpeed());
      hers.portSetPosition(mine.portPosition());
      girl.setOnGround(player.onGround());
      girl.setShiftKeyDown(player.isShiftKeyDown());
      girl.setSprinting(player.isSprinting());
   }

   @SubscribeEvent
   public static void onClientTick(ClientTickEvent.Post event) {
      Minecraft tickMc = Minecraft.getInstance();
      if (!keysChecked) {
         checkKeys(tickMc);
      }

      BaseGirlEntity tickGirl = tickMc.player == null ? null : GenderFluid.girlOf(tickMc.player);
      if (tickGirl != null && !GenderFluid.busy(tickGirl)) {
         copyBody(tickGirl, tickMc.player);
      }

      Minecraft mc = Minecraft.getInstance();
      if (mc.player == null) {
         asking = null;
         return;
      }

      if (asking != null && System.currentTimeMillis() > asking.until()) {
         asking = null;
      }

      while (ACCEPT != null && ACCEPT.consumeClick()) {
         if (asking != null && mc.gui.screen() == null) {
            reply(true);
         }
      }

      while (DECLINE != null && DECLINE.consumeClick()) {
         if (asking != null && mc.gui.screen() == null) {
            reply(false);
         }
      }

      BaseGirlEntity girl = GenderFluid.girlOf(mc.player);
      if (girl != null) {
         driveBot(girl);
      }

      boolean busy = girl != null && GenderFluid.busy(girl);
      if (busy != wasBusy) {
         HandlePlayerMovement.setMovementLock(!busy);   // false = locked (the scene partner's lock)
         wasBusy = busy;
      }

      if (girl != null) {
         for (String bone : EYES) {
            if (!girl.boneTrackingList.contains(bone)) {
               girl.boneTrackingList.add(bone);
            }
         }

         if (!girl.boneTrackingList.contains(PARTNER_HEAD)) {
            girl.boneTrackingList.add(PARTNER_HEAD);
         }
      }
   }

   /// Right click on a player who is a girl (his own hitbox is where her body is): her menu.
   @SubscribeEvent
   public static void onInteract(net.neoforged.neoforge.event.entity.player.PlayerInteractEvent.EntityInteract event) {
      if (!event.getLevel().isClientSide() || !(event.getTarget() instanceof Player target) || event.getHand() != net.minecraft.world.InteractionHand.MAIN_HAND) {
         return;
      }

      BaseGirlEntity girl = GenderFluid.girlOf(target);
      if (girl != null && !GenderFluid.busy(girl) && girl.openInteractionMenu(event.getEntity())) {
         event.setCanceled(true);
      }
   }

   // ============================================================ drawing him as her

   /// Nobody who is a girl is drawn as himself.
   @SubscribeEvent
   public static void onRenderPlayer(RenderPlayerEvent.Pre<?> event) {
      Minecraft mc = Minecraft.getInstance();
      if (mc.level == null) {
         return;
      }

      Entity entity = mc.level.getEntity(event.getRenderState().id);
      if (entity instanceof Player player && GenderFluid.girlOf(player) != null) {
         event.setCanceled(true);
      }
   }

   /// No vanilla hands while his girl body is in a scene.
   @SubscribeEvent
   public static void onRenderHand(RenderHandEvent event) {
      Minecraft mc = Minecraft.getInstance();
      BaseGirlEntity girl = GenderFluid.girlOf(mc.player);
      if (girl != null && GenderFluid.busy(girl)) {
         event.setCanceled(true);
      }
   }

   /// The edging meter was shown for her solo (hidden again when it ends).
   static boolean soloMeter;

   /// Every frame: his idle girl body exactly where he is; in her scene, his camera at her eyes.
   @SubscribeEvent
   public static void onFrameStart(RenderFrameEvent.Pre event) {
      shot = null;
      Minecraft mc = Minecraft.getInstance();
      LocalPlayer player = mc.player;
      BaseGirlEntity girl = GenderFluid.girlOf(player);
      if (girl == null) {
         return;
      }

      // her solo (M as a girl): the edging meter up while it runs (it asks for her finish), down after
      boolean solo = GenderFluid.inSolo(girl);
      if (solo && !com.goonercraft.client.gui.HornyMeterHud.isHornyMeterVisible()) {
         com.goonercraft.client.gui.HornyMeterHud.showHornyMeter();
         soloMeter = true;
      } else if (!solo && soloMeter) {
         com.goonercraft.client.gui.HornyMeterHud.hideHornyMeter();
         soloMeter = false;
      }

      if (!GenderFluid.busy(girl)) {
         copyBody(girl, player);
         aimedScene = null;
         return;
      }

      // her solo: his view at her eyes as the animation moves them (she sits down), looking where his mouse turns it;
      // F5: the camera round her head (the wheel moves it: SceneZoom)
      if (solo) {
         look = null;
         Pov eyes = pov(girl, event.getPartialTick().getGameTimeDeltaPartialTick(false));
         if (eyes != null) {
            float yaw = player.getYRot();
            float pitch = player.getXRot();
            Vec3 at = eyes.eye();
            if (!mc.options.getCameraType().isFirstPerson()) {
               double y = Math.toRadians(yaw), p = Math.toRadians(pitch);
               Vec3 forward = new Vec3(-Math.sin(y) * Math.cos(p), -Math.sin(p), Math.cos(y) * Math.cos(p));
               at = at.subtract(forward.scale(com.goonercraft.client.SceneZoom.distance(2.5F)));
            }

            shot = new CameraShot(at, yaw, pitch);
         }

         return;
      }

      // from her eyes as soon as she's busy: the walk to him or to her bed too, not only the scene's animations
      if (!mc.options.getCameraType().isFirstPerson()) {
         look = null;
         return;
      }

      float partial = event.getPartialTick().getGameTimeDeltaPartialTick(false);
      Pov pov = pov(girl, partial);
      if (pov == null) {
         return;
      }

      // mostly at her partner's face, partly where her own head looks: a pure head view stared at the sky while she
      // rode him (her head thrown back), at him it shows him and her body
      Vec3 partner = girl.getCachedBoneOffset(PARTNER_HEAD);
      if (partner.lengthSqr() > 1.0E-6) {
         Vec3 to = base(girl, partial).add(partner).subtract(pov.eye());
         double flat = Math.sqrt(to.x * to.x + to.z * to.z);
         if (flat > 0.05 || Math.abs(to.y) > 0.05) {
            float pYaw = (float)Math.toDegrees(Math.atan2(-to.x, to.z));
            float pPitch = (float)-Math.toDegrees(Math.atan2(to.y, flat));
            pov = new Pov(pov.eye(), pYaw + Mth.wrapDegrees(pov.yaw() - pYaw) * HEAD_SHARE, pPitch + (pov.pitch() - pPitch) * HEAD_SHARE);
         }
      }

      // where she looks, eased (her head bobs with every thrust: riding that shook the view), plus his own glance
      long now = System.nanoTime();
      Object scene = girl.runningScene();
      if (look == null || scene != aimedScene || look.eye.distanceTo(pov.eye) > 1.0) {
         look = pov;
         aimedScene = scene;
         glanceYaw = 0.0F;
         glancePitch = 0.0F;
      } else {
         double k = 1.0 - Math.exp(-Math.min(0.1, (now - lookAt) / 1.0E9) / STEADY_SECONDS);
         look = new Pov(look.eye.add(pov.eye.subtract(look.eye).scale(k)), look.yaw + Mth.wrapDegrees(pov.yaw - look.yaw) * (float)k,
            look.pitch + (pov.pitch - look.pitch) * (float)k);
         glanceYaw = Mth.clamp(glanceYaw + Mth.wrapDegrees(player.getYRot() - setYaw), -GLANCE_YAW, GLANCE_YAW);   // his mouse since last frame
         glancePitch = Mth.clamp(glancePitch + (player.getXRot() - setPitch), -GLANCE_PITCH, GLANCE_PITCH);
      }

      lookAt = now;
      setYaw = look.yaw + glanceYaw;
      setPitch = Mth.clamp(look.pitch + glancePitch, -89.0F, 89.0F);
      player.setYRot(setYaw);
      player.setXRot(setPitch);
      player.yRotO = setYaw;
      player.xRotO = setPitch;
      player.setYHeadRot(setYaw);
      player.yHeadRotO = setYaw;
      shot = new CameraShot(look.eye, setYaw, setPitch);
   }

   /// The camera of this frame while his view is from her eyes, or null ([com.goonercraft.mixin.PortCameraMixin]).
   public record CameraShot(Vec3 eye, float yaw, float pitch) {
   }

   static CameraShot shot;

   public static CameraShot cameraOverride() {
      return shot;
   }

   /// Her point of view: where her eyes are and where her head faces.
   record Pov(Vec3 eye, float yaw, float pitch) {
   }

   /// The eased view of this scene (null: none yet), when it was last eased (ns), the view this client last set, and his
   /// glance off where she looks (degrees, his mouse; within [#GLANCE_YAW] / [#GLANCE_PITCH]).
   static Pov look;
   static long lookAt;
   static float setYaw;
   static float setPitch;
   static float glanceYaw;
   static float glancePitch;
   static final double STEADY_SECONDS = 0.12;
   /// How much of her view follows her own head (the rest looks at her partner's face).
   static final float HEAD_SHARE = 0.15F;
   static final float GLANCE_YAW = 70.0F;
   static final float GLANCE_PITCH = 50.0F;
   /// How far in front of her eyes the camera sits (blocks): clear of her face and fringe.
   static final double EYE_FORWARD = 0.08;

   /// Her eyes and her head's facing this frame, from her bones' transforms (the same maths the renderer uses for her
   /// bone positions: model space with x and z flipped). Her face looks down her head's -z.
   static Pov pov(BaseGirlEntity girl, float partial) {
      if (girl.getAnimationProcessor() == null || girl.getAnimationProcessor().getBone("head") == null) {
         return null;
      }

      org.joml.Matrix4f head = com.goonercraft.client.entity.PortEntityClient.boneMatrix(girl, "head", true).getModelMatrix();
      Vec3 forward = new Vec3(head.m20(), -head.m21(), head.m22());
      if (forward.lengthSqr() < 1.0E-8) {
         return null;
      }

      forward = forward.normalize();
      Vec3 base = base(girl, partial);
      Vec3 eyes = null;
      boolean hasL = girl.getAnimationProcessor().getBone("whiteL") != null;
      boolean hasR = girl.getAnimationProcessor().getBone("whiteR") != null;
      if (hasL || hasR) {
         Vec3 sum = Vec3.ZERO;
         int n = 0;
         for (String bone : new String[]{"whiteL", "whiteR"}) {
            if (girl.getAnimationProcessor().getBone(bone) != null) {
               org.joml.Matrix4f m = com.goonercraft.client.entity.PortEntityClient.boneMatrix(girl, bone, true).getModelMatrix();
               sum = sum.add(-m.m30(), m.m31(), -m.m32());
               n++;
            }
         }

         eyes = sum.scale(1.0 / n);
         if (n == 1) {   // one eye white only (the bee): her face's middle is beside it, level with her head bone
            Vec3 h = new Vec3(-head.m30(), head.m31(), -head.m32());
            Vec3 side = new Vec3(-head.m00(), head.m01(), -head.m02()).normalize();
            eyes = eyes.subtract(side.scale(side.dot(eyes.subtract(h))));
         }
      } else {
         eyes = new Vec3(-head.m30(), head.m31(), -head.m32()).add(new Vec3(-head.m10(), head.m11(), -head.m12()).normalize().scale(0.25));
      }

      Vec3 eye = base.add(eyes).add(forward.scale(EYE_FORWARD));
      float yaw = (float)Math.toDegrees(Math.atan2(-forward.x, forward.z));
      float pitch = (float)-Math.toDegrees(Math.asin(Mth.clamp(forward.y, -1.0, 1.0)));
      return new Pov(eye, yaw, pitch);
   }

   @SubscribeEvent
   public static void onFrameEnd(RenderFrameEvent.Post event) {
      LocalPlayer player = Minecraft.getInstance().player;
      if (savedPos != null && player != null) {
         player.setPos(savedPos.x, savedPos.y, savedPos.z);
         player.xOld = savedOld.x;
         player.yOld = savedOld.y;
         player.zOld = savedOld.z;
         player.xo = savedO.x;
         player.yo = savedO.y;
         player.zo = savedO.z;
      }

      savedPos = null;
   }

   static Vec3 base(BaseGirlEntity girl, float partial) {
      return girl.isAnchored() ? girl.getTargetPosition() : new Vec3(girl.xOld, girl.yOld, girl.zOld).lerp(girl.position(), partial);
   }

   /// Her model, each frame: her head hidden from his own eyes while his view is from them (her scenes, first person).
   public static void hideOwnHead(BaseGirlEntity girl, GirlAnimationProcessor<?> processor) {
      Minecraft mc = Minecraft.getInstance();
      boolean own = girl.playerOwned() && mc.player != null && mc.player.getUUID().equals(girl.playerOwner());
      PortBone head = processor.getBone("head");
      if (head == null || !own) {
         return;
      }

      boolean firstPerson = mc.options.getCameraType().isFirstPerson();
      head.setHidden(GenderFluid.busy(girl) && firstPerson);
   }

   /// Her renderer: whether to skip drawing her this frame - his own idle girl body in first person (a player never
   /// sees his own body; her taller head had his view inside it). Hiding her bones instead stopped her animations,
   /// which then froze her scenes. Drawn until her model has been built once (his hand needs it: [GirlHand]).
   public static boolean hideOwnBody(BaseGirlEntity girl) {
      Minecraft mc = Minecraft.getInstance();
      // only from his own eyes: another camera entity (spectating, a cutscene camera) sees her
      return ownedHere(girl) && !GenderFluid.busy(girl) && mc.options.getCameraType().isFirstPerson() && mc.getCameraEntity() == mc.player
         && girl.getAnimationProcessor() != null;
   }

   /// Test harness: her point of view now (yaw, pitch) and from her eye-to-head vector, for checking the maths.
   public static String povDebug(BaseGirlEntity girl) {
      Pov pov = pov(girl, 1.0F);
      if (pov == null) {
         return "none";
      }

      org.joml.Matrix4f h = com.goonercraft.client.entity.PortEntityClient.boneMatrix(girl, "head", true).getModelMatrix();
      org.joml.Matrix4f l = com.goonercraft.client.entity.PortEntityClient.boneMatrix(girl, "whiteL", true).getModelMatrix();
      Vec3 v = new Vec3(-l.m30() + h.m30(), l.m31() - h.m31(), -l.m32() + h.m32());
      float vYaw = (float)Math.toDegrees(Math.atan2(-v.x, v.z));
      Vec3 partner = girl.getCachedBoneOffset(PARTNER_HEAD);
      Vec3 eyeOff = pov.eye().subtract(base(girl, 1.0F));
      Vec3 to = partner.subtract(eyeOff);
      float pYaw = (float)Math.toDegrees(Math.atan2(-to.x, to.z));
      float pPitch = (float)-Math.toDegrees(Math.atan2(to.y, Math.sqrt(to.x * to.x + to.z * to.z)));
      Minecraft mc = Minecraft.getInstance();
      Vec3 cam = mc.gameRenderer.mainCamera().position();
      return String.format("povYaw=%.0f povPitch=%.0f eyeVecYaw=%.0f bodyYaw=%.0f toPartnerYaw=%.0f toPartnerPitch=%.0f eyeOff=%s partnerOff=%s base=%s cam=%s player=%s look=%s camYaw=%.0f camPitch=%.0f hiddenRoot=%s stats=%s busy=%s ent=%s",
         pov.yaw(), pov.pitch(), vYaw, girl.yBodyRot, pYaw, pPitch, eyeOff, partner, base(girl, 1.0F), cam, mc.player.position(), look,
         mc.player.getYRot(), mc.player.getXRot(), girl.getAnimationProcessor() == null ? "?" : girl.getAnimationProcessor().getBone("body") == null ? "nobody" : girl.getAnimationProcessor().getBone("body").isHidden(),
         java.util.Arrays.toString(com.goonercraft.client.renderer.GirlRenderer.TEST_OWNED_STATS), GenderFluid.busy(girl), girl.position());
   }

   // ============================================================ the invite on screen

   @SubscribeEvent
   public static void onRenderGui(RenderGuiLayerEvent.Post event) {
      if (asking == null || !PortGuiLayers.isTextLayer(event)) {
         return;
      }

      Minecraft mc = Minecraft.getInstance();
      GuiGraphicsExtractor g = event.getGuiGraphics();
      int w = g.guiWidth();
      String scene = I18n.get(asking.menu());
      String line1 = I18n.get("goonercraft.genderfluid.invite", asking.name(), scene);
      String line2 = I18n.get("goonercraft.genderfluid.invite_keys", ACCEPT.getTranslatedKeyMessage().getString(), DECLINE.getTranslatedKeyMessage().getString());
      int seconds = (int)Math.max(0L, (asking.until() - System.currentTimeMillis()) / 1000L);
      int boxW = Math.max(mc.font.width(line1), mc.font.width(line2)) + 24;
      int x0 = w / 2 - boxW / 2;
      int y0 = 18;
      g.fill(x0, y0, x0 + boxW, y0 + 34, 0xC0301040);
      g.fill(x0, y0, x0 + boxW, y0 + 1, 0xFFE7B8FF);
      g.fill(x0, y0 + 33, x0 + boxW, y0 + 34, 0xFFE7B8FF);
      PortGuiDraw.drawCenteredString(g, line1, w / 2, y0 + 6, 0xFFFFFFFF);
      PortGuiDraw.drawCenteredString(g, line2 + "  (" + seconds + ")", w / 2, y0 + 20, 0xFFE7B8FF);
   }
}
