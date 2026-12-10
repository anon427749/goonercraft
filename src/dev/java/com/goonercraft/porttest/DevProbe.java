package com.goonercraft.porttest;

import com.goonercraft.genderfluid.GenderFluid;
import net.minecraft.client.Minecraft;

/// Dev-only scratch probes for [DevBridge] (`POST /probe`, `/sprobe`): edit the bodies to ask the running game anything
/// (a girl's bones, her state, a field), compile (tools/dev.ps1 -Compile) and the hot swap puts the new body in within
/// seconds, no test run. Change only the method bodies (a new method or field needs the JetBrains Runtime's enhanced
/// redefinition; it usually works, else the client restarts). A new static field added by a hot swap is NOT initialized
/// (static initializers don't run again): it starts null / 0, so create it lazily. Keep them throwaway.
public final class DevProbe {
   private DevProbe() {
   }

   /// Runs on the client thread.
   static boolean soundLogOn;
   static final java.util.List<String> SOUND_LOG = new java.util.ArrayList<>();

   public static String client(String arg) {
      Minecraft mc = Minecraft.getInstance();
      if (arg.matches("(tcam|trec|winsize|fov|hud) .*")) {   // trailer camera (TrailerCam)
         return TrailerCam.command(arg);
      }

      if (arg.equals("horsetex")) {   // `horsetex`: the nearest Ellie's horse scene as this client sees it (partner, his mount, textures)
         var girl = nearestGirl(mc);
         if (!(girl instanceof com.goonercraft.entity.EllieEntity ellie)) {
            return "no Ellie";
         }

         var rider = ellie.interactionPlayer();
         var look = com.goonercraft.client.renderer.SceneHorse.look(ellie);
         var tex = look == null ? null : java.util.stream.Stream.concat(java.util.Arrays.stream(look.coat()), java.util.stream.Stream.ofNullable(look.saddle()))
            .toArray(net.minecraft.resources.Identifier[]::new);
         var top = ellie.getAnimationProcessor() == null ? null : ellie.getAnimationProcessor().topLevelBones().stream().map(b -> b.getName()).toList();
         return "horseScene=" + ellie.isHorseScene() + " partner=" + ellie.getInteractionPlayerUUID() + " rider=" + rider
            + " vehicle=" + (rider == null ? null : rider.getVehicle()) + " tex=" + (tex == null ? null : java.util.Arrays.toString(tex)) + " top=" + top;
      }

      if (arg.equals("freeze")) {   // watchdog check: the client thread stops for 8 s
         try {
            Thread.sleep(8000);
         } catch (InterruptedException ignored) {
         }

         return "froze 8 s";
      }

      if (arg.startsWith("handdebug ")) {   // `handdebug on|off`: his arm drawn over hers
         com.goonercraft.client.genderfluid.GirlHand.DEBUG_VANILLA = arg.endsWith("on");
         return "hand debug " + com.goonercraft.client.genderfluid.GirlHand.DEBUG_VANILLA;
      }

      if (arg.startsWith("bones ")) {   // `bones armR lowerArmR`: hidden flags of her bones (her player body)
         var girl = GenderFluid.girlOf(mc.player);
         StringBuilder out = new StringBuilder();
         for (String name : arg.substring(6).split(" ")) {
            var bone = girl.getAnimationProcessor().getBone(name);
            out.append(name).append(bone == null ? "=missing " : "=" + (bone.isHidden() ? "hidden " : "shown ")).append(' ');
         }

         return out.toString();
      }

      if (arg.equals("joinleave")) {   // the local joiner's Right Shift twice
         return "left " + com.goonercraft.client.JoinClient.leave();
      }

      if (arg.startsWith("joinanswer ")) {   // `joinanswer yes|no`: answers the invite / join box on screen
         return "answered " + com.goonercraft.client.genderfluid.GenderFluidClient.answerForTest(arg.endsWith("yes"));
      }

      if (arg.startsWith("glass ")) {   // `glass on|off`: the modern menu look (ClientConfig.MODERN_UI)
         com.goonercraft.ClientConfig.MODERN_UI.set(arg.endsWith("on"));
         com.goonercraft.client.gui.ui.UiTheme.sync();
         return "glass " + com.goonercraft.client.gui.ui.Glass.enabled;
      }

      if (arg.startsWith("tint ")) {   // `tint <hex rgb>|off`: the menu tint (ClientConfig.UI_TINT)
         String v = arg.substring(5).trim();
         com.goonercraft.ClientConfig.UI_TINT.set(v.equals("off") ? -1 : Integer.parseInt(v, 16));
         com.goonercraft.client.gui.ui.UiTheme.sync();
         return "tint " + Integer.toHexString(com.goonercraft.client.gui.ui.UiTheme.ACCENT);
      }

      if (arg.startsWith("uiwin ")) {   // `uiwin <tab number>`: the mod's window on that tab (3 wardrobe, 4 settings)
         com.goonercraft.client.gui.ui.UiWindowScreen.open(Integer.parseInt(arg.substring(6).trim()));
         return "window " + mc.gui.screen();
      }

      if (arg.equals("you")) {   // `you`: the You panel
         com.goonercraft.client.gui.ui.YouScreen.open();
         return "you " + mc.gui.screen();
      }

      if (arg.startsWith("skinrow ")) {   // `skinrow <n>`: the open skin picker's row n clicked (0 = Default)
         if (!(mc.gui.screen() instanceof com.goonercraft.client.gui.SkinPickerScreen picker)) {
            return "no skin picker: " + mc.gui.screen();
         }
         return "picked " + picker.devPick(Integer.parseInt(arg.substring(8).trim()));
      }

      if (arg.equals("reskin")) {   // `reskin`: the skin pack browser (this screen only)
         com.goonercraft.client.reskin.ReskinBrowserScreen.show(mc, null);
         return "reskin " + mc.gui.screen();
      }

      if (arg.startsWith("lookwin ")) {   // `lookwin name|skin`: the nearest girl's look window on that tab
         var girl = nearestGirl(mc);
         if (girl == null) {
            return "no girl";
         }
         if (arg.endsWith("name")) {
            mc.gui.setScreen(new com.goonercraft.client.paint.RenameScreen(girl, null));
         } else {
            com.goonercraft.client.gui.LookTabs.openSkins(mc.player, girl);
         }
         return "look " + girl.getName().getString() + " " + mc.gui.screen();
      }

      if (arg.equals("fit")) {   // `fit`: the nearest girl's measured model size (PreviewFit) against her hitbox
         var girl = nearestGirl(mc);
         var box = com.goonercraft.client.gui.ui.PreviewFit.of(girl);
         return girl == null ? "no girl" : girl.getName().getString() + " bb " + girl.getBbHeight() + " scale " + girl.getRenderScaleFactor() + " fit " + box;
      }

      if (arg.startsWith("uiscreen ")) {   // `uiscreen gesture|gender|paint|title`: opens that screen (nearest girl) for look checks
         var girl = nearestGirl(mc);
         String which = arg.substring(9).trim();
         if (which.equals("title")) {   // the main menu over the world, for the logo (TitleLogo)
            mc.gui.setScreen(new net.minecraft.client.gui.screens.TitleScreen());
         } else if (which.equals("gender")) {
            mc.gui.setScreen(new com.goonercraft.client.genderfluid.GenderFluidScreen());
         } else if (girl == null) {
            return "no girl";
         } else if (which.equals("gesture")) {
            mc.gui.setScreen(new com.goonercraft.client.gui.GesturePadScreen(girl));
         } else if (which.equals("paint")) {
            mc.gui.setScreen(new com.goonercraft.client.paint.PaintScreen(girl, null));
         }
         return "screen " + mc.gui.screen();
      }

      if (arg.startsWith("click ")) {   // `click <label part>`: presses the open screen's button with that label
         String label = arg.substring(6).toLowerCase(java.util.Locale.ROOT);
         if (mc.gui.screen() == null) {
            return "no screen";
         }

         for (var child : mc.gui.screen().children()) {
            if (child instanceof net.minecraft.client.gui.components.AbstractButton button
               && button.getMessage().getString().toLowerCase(java.util.Locale.ROOT).contains(label)) {
               button.onPress(null);
               return "pressed " + button.getMessage().getString();
            }
         }

         return "no button with " + label;
      }

      if (arg.startsWith("mouse ") || arg.startsWith("mclick ")) {   // `mouse x y` / `mclick x y`: the mouse to GUI x y (and a left click there)
         String[] p = arg.split(" ");
         double gx = Double.parseDouble(p[1]);
         double gy = Double.parseDouble(p[2]);
         double scale = mc.getWindow().getGuiScale();
         try {
            var x = net.minecraft.client.MouseHandler.class.getDeclaredField("xpos");
            var y = net.minecraft.client.MouseHandler.class.getDeclaredField("ypos");
            x.setAccessible(true);
            y.setAccessible(true);
            x.setDouble(mc.mouseHandler, gx * scale);
            y.setDouble(mc.mouseHandler, gy * scale);
         } catch (ReflectiveOperationException e) {
            return "mouse failed " + e;
         }

         if (arg.startsWith("mclick ") && mc.gui.screen() != null) {
            var event = new net.minecraft.client.input.MouseButtonEvent(gx, gy, new net.minecraft.client.input.MouseButtonInfo(com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_LEFT, 0));
            boolean hit = mc.gui.screen().mouseClicked(event, false);
            mc.gui.screen().mouseReleased(event);
            return "clicked " + gx + " " + gy + " " + hit;
         }

         return "mouse " + gx + " " + gy;
      }

      if (arg.startsWith("hover ")) {   // `hover <label part>`: puts the mouse on the open screen's button with that label
         String label = arg.substring(6).toLowerCase(java.util.Locale.ROOT);
         if (mc.gui.screen() == null) {
            return "no screen";
         }

         for (var child : mc.gui.screen().children()) {
            if (child instanceof net.minecraft.client.gui.components.AbstractWidget widget
               && widget.getMessage().getString().toLowerCase(java.util.Locale.ROOT).contains(label)) {
               double scale = mc.getWindow().getGuiScale();
               try {
                  var x = net.minecraft.client.MouseHandler.class.getDeclaredField("xpos");
                  var y = net.minecraft.client.MouseHandler.class.getDeclaredField("ypos");
                  x.setAccessible(true);
                  y.setAccessible(true);
                  x.setDouble(mc.mouseHandler, (widget.getX() + widget.getWidth() / 2.0) * scale);
                  y.setDouble(mc.mouseHandler, (widget.getY() + widget.getHeight() / 2.0) * scale);
               } catch (ReflectiveOperationException e) {
                  return "hover failed " + e;
               }

               return "hovering " + widget.getMessage().getString();
            }
         }

         return "no button with " + label;
      }

      if (arg.startsWith("rec ")) {   // `rec <name> <frames> <every>`: record frames (DevBridge#onRenderFrame)
         String[] parts = arg.split(" ");
         DevBridge.recordIndex = 0;
         DevBridge.recordFrame = 0;
         DevBridge.recordEvery = parts.length > 3 ? Integer.parseInt(parts[3]) : 2;
         DevBridge.recordLeft = parts.length > 2 ? Integer.parseInt(parts[2]) : 200;
         DevBridge.recordName = parts[1];
         return "recording " + parts[1];
      }

      if (arg.startsWith("catch")) {   // `catch`: Amalyth's catch mini game; `catchclick`: a mouse click on its oldest circle
         String state = com.goonercraft.client.gui.AmalythCatchScreen.state();
         var open = net.minecraft.client.Minecraft.getInstance().gui.screen();
         if (arg.equals("catchclick") && open instanceof com.goonercraft.client.gui.AmalythCatchScreen && state.contains(":")) {
            String[] at = state.substring(state.indexOf(':') + 1).split(" ")[0].split(",");
            open.mouseClicked(new net.minecraft.client.input.MouseButtonEvent(Float.parseFloat(at[0]) * open.width, Float.parseFloat(at[1]) * open.height,
               new net.minecraft.client.input.MouseButtonInfo(com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_LEFT, 0)), false);
         }

         return state + " screen=" + (open == null ? "none" : open.getClass().getSimpleName());
      }

      if (arg.startsWith("escapekey ")) {   // `escapekey w|a|s|d|lit|wrong`: a key pressed in Galath's escape minigame
         String k = arg.substring(10).trim();
         var lit = com.goonercraft.client.gui.EscapeMinigameHud.litKey();
         var key = k.equals("lit") ? lit : k.equals("wrong") ? (lit == com.goonercraft.util.EscapeDirectionKey.W ? com.goonercraft.util.EscapeDirectionKey.S : com.goonercraft.util.EscapeDirectionKey.W)
            : com.goonercraft.util.EscapeDirectionKey.valueOf(k.toUpperCase());
         com.goonercraft.client.gui.EscapeMinigameHud.press(key);
         return "pressed " + key + " (lit was " + lit + ")";
      }

      if (arg.startsWith("boneat ")) {   // `boneat a,b,c`: the nearest girl's cached bone offsets (tracks them from now on)
         var girl = nearestGirl(mc);
         if (girl == null) {
            return "no girl";
         }
         StringBuilder out = new StringBuilder(girl.getCurrentAction() + " anim " + (girl.actionController == null ? null : girl.actionController.getCurrentAnimation() == null ? null : girl.actionController.getCurrentAnimation().animationName));
         for (String bone : arg.substring(7).split(",")) {
            out.append(" ").append(bone).append("=").append(girl.getCachedBoneOffset(bone.trim()));
            var pb = girl.getAnimationProcessor().getBone(bone.trim());
            if (pb != null) {
               out.append(String.format(java.util.Locale.ROOT, " rot(%.2f %.2f %.2f) pos(%.2f %.2f %.2f) hid=%s", pb.getRotationX(), pb.getRotationY(), pb.getRotationZ(), pb.getPositionX(), pb.getPositionY(), pb.getPositionZ(), pb.isHidden()));
            }
         }
         return out.toString();
      }

      if (arg.equals("futalag")) {   // `futalag`: Galath's futa bounce now (spring lag, pixels)
         return String.format(java.util.Locale.ROOT, "%.2f/%.2f/%d", com.goonercraft.client.model.PortJiggle.lastFutaLag, com.goonercraft.client.model.PortJiggle.lastFutaDriver, com.goonercraft.client.model.PortJiggle.futaCalls);
      }

      if (arg.equals("soundlog")) {   // `soundlog`: the sounds played since the last call (id, volume, distance from him)
         if (!soundLogOn) {
            soundLogOn = true;
            net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener((net.neoforged.neoforge.client.event.sound.PlaySoundEvent e) -> {
               var s = e.getOriginalSound();
               var me = net.minecraft.client.Minecraft.getInstance().player;
               if (s != null && me != null) {
                  synchronized (SOUND_LOG) {
                     SOUND_LOG.add(String.format(java.util.Locale.ROOT, "%s d=%.1f", s.getIdentifier(), Math.sqrt(me.distanceToSqr(s.getX(), s.getY(), s.getZ()))));
                  }
               }
            });
         }
         synchronized (SOUND_LOG) {
            String out = String.join(" | ", SOUND_LOG);
            SOUND_LOG.clear();
            return out;
         }
      }

      if (arg.equals("scenecam")) {   // `scenecam`: the camera, the nearest girl, her yaws and bone offsets that place his scene camera
         var m = net.minecraft.client.Minecraft.getInstance();
         var girl = nearestGirl(m);
         var cam = m.gameRenderer.mainCamera();
         return "cam " + cam.position() + " yaw " + cam.yRot() + " pitch " + cam.xRot() + (girl == null ? "" : " girl " + girl.position() + " target "
            + girl.getTargetPosition() + " body " + girl.yBodyRot + " yawRot " + girl.getYawRotation() + " boyCam " + girl.getCachedBoneOffset("boyCam")
            + " torso " + girl.getCachedBoneOffset("torso") + " head " + girl.getCachedBoneOffset("head"));
      }

      if (arg.equals("respawn")) {   // `respawn`: back from the death screen
         net.minecraft.client.Minecraft.getInstance().player.respawn();
         net.minecraft.client.Minecraft.getInstance().gui.setScreen(null);
         return "respawned";
      }

      if (arg.startsWith("walk ")) {   // `walk on|off`: walks forward each tick
         DevBridge.walk = arg.endsWith("on") || arg.endsWith("side");
         DevBridge.walkSide = arg.endsWith("side");
         return "walk " + DevBridge.walk;
      }

      if (arg.equals("yaws")) {   // `yaws`: the nearest girl's yaws on his side (head, body, entity) and look pitch
         var girl = nearestGirl(mc);
         return girl == null ? "no girl" : String.format(java.util.Locale.ROOT, "head %.1f body %.1f yrot %.1f xrot %.1f", girl.getYHeadRot(), girl.yBodyRot, girl.getYRot(), girl.getXRot());
      }

      if (arg.startsWith("useblock ")) {   // `useblock x y z`: right clicks the block there (a bed: he lies down)
         String[] v = arg.split(" ");
         var pos = new net.minecraft.core.BlockPos(Integer.parseInt(v[1]), Integer.parseInt(v[2]), Integer.parseInt(v[3]));
         var hit = new net.minecraft.world.phys.BlockHitResult(net.minecraft.world.phys.Vec3.atCenterOf(pos), net.minecraft.core.Direction.UP, pos, false);
         return "used " + mc.gameMode.useItemOn(mc.player, net.minecraft.world.InteractionHand.MAIN_HAND, hit);
      }

      if (arg.startsWith("allows ")) {   // `allows <action>`: the nearest girl's menu gate for him (client side), and what opens it
         var girl = nearestGirl(mc);
         String action = "action.names." + arg.substring(7).trim();
         String opener = com.goonercraft.progress.Bond.serviceOpener(girl, action);
         return girl.getName().getString() + " " + action + " allows=" + com.goonercraft.progress.Bond.allows(mc.player, girl, action)
            + " opener=" + opener + (opener == null ? "" : " open=" + com.goonercraft.progress.Bond.isOpen(mc.player, girl, opener));
      }

      if (arg.startsWith("bookpage ")) {   // `bookpage <n>`: the open book turns to page n (0 = first)
         return mc.gui.screen() instanceof net.minecraft.client.gui.screens.inventory.BookViewScreen book
            ? "page " + book.setPage(Integer.parseInt(arg.substring(9).trim())) : "no book open";
      }

      if (arg.equals("use")) {   // `use`: uses the item in his main hand (a right click in the air)
         mc.gameMode.useItem(mc.player, net.minecraft.world.InteractionHand.MAIN_HAND);
         return "used " + mc.player.getMainHandItem();
      }

      if (arg.startsWith("camtype ")) {   // `camtype 0|1|2`: first person / behind / in front (like F5)
         mc.options.setCameraType(net.minecraft.client.CameraType.values()[Integer.parseInt(arg.substring(8).trim())]);
         return "camera " + mc.options.getCameraType();
      }

      if (arg.startsWith("cam")) {   // `cam <angle deg around her> <distance> <height> [bone]`: camera at the nearest girl, `cam off`
         String[] parts = arg.split(" ");
         if (parts.length < 2 || parts[1].equals("off")) {
            mc.setCameraEntity(mc.player);
            if (mc.gui.hud.isHidden()) {
               mc.gui.hud.toggle();
            }

            return "camera back";
         }

         var girl = nearestGirl(mc);
         if (girl == null) {
            return "no girl";
         }

         float angle = Float.parseFloat(parts[1]);
         double distance = parts.length > 2 ? Double.parseDouble(parts[2]) : 1.5;
         double height = parts.length > 3 ? Double.parseDouble(parts[3]) : 0.0;
         String bone = parts.length > 4 ? parts[4] : "vagina";
         var offset = girl.getCachedBoneOffset(bone);
         var target = girl.position().add(net.minecraft.world.phys.Vec3.ZERO.equals(offset) ? new net.minecraft.world.phys.Vec3(0, 0.8, 0) : offset);
         double a = Math.toRadians(parts.length > 5 && parts[5].equals("abs") ? angle : girl.getYawRotation() + angle);
         var eye = target.add(-Math.sin(a) * distance, height, Math.cos(a) * distance);
         var look = target.subtract(eye);
         boolean third = java.util.Arrays.asList(parts).contains("third");   // `... third`: same view in third person (his head and hats drawn)
         if (third) {
            eye = eye.add(look.normalize().scale(4.0));   // third person sits 4 blocks behind the camera entity
         }
         float camYaw = (float)Math.toDegrees(Math.atan2(-look.x, look.z));
         float camPitch = (float)-Math.toDegrees(Math.atan2(look.y, Math.sqrt(look.x * look.x + look.z * look.z)));
         var camera = new net.minecraft.client.player.RemotePlayer(mc.level, mc.player.getGameProfile());
         camera.snapTo(eye.x, eye.y - camera.getEyeHeight(), eye.z, camYaw, camPitch);
         camera.setYHeadRot(camYaw);
         camera.yHeadRotO = camYaw;
         mc.setCameraEntity(camera);
         mc.options.setCameraType(third ? net.minecraft.client.CameraType.THIRD_PERSON_BACK : net.minecraft.client.CameraType.FIRST_PERSON);
         if (!mc.gui.hud.isHidden()) {
            mc.gui.hud.toggle();
         }

         return "camera at " + eye + " looking at " + bone + " " + target;
      }

      if (arg.startsWith("boneoff ")) {   // `boneoff <bone>...`: the nearest girl's cached bone offsets (blocks from her feet)
         var girl = nearestGirl(mc);
         if (girl == null) {
            return "no girl";
         }
         StringBuilder out = new StringBuilder(girl.getName().getString() + " yaw " + girl.yBodyRot + ": ");
         for (String bone : arg.substring(8).trim().split(" ")) {
            out.append(bone).append('=').append(girl.getCachedBoneOffset(bone)).append(' ');
         }
         return out.toString();
      }

      if (arg.equals("use")) {   // right-click with the held item (puts a condom on)
         var result = mc.gameMode.useItem(mc.player, net.minecraft.world.InteractionHand.MAIN_HAND);
         return "used " + result;
      }

      if (arg.equals("selves")) {   // his stand-ins in the client level (own dick, masturbating body)
         StringBuilder out = new StringBuilder();
         for (var e : mc.level.entitiesForRendering()) {
            if (e instanceof com.goonercraft.entity.SelfEntity self) {
               out.append(self.getId()).append(" dickOnly=").append(self.dickOnly).append(" at ").append(self.position()).append(" visible=").append(self.visible).append("; ");
            }
         }
         return out.length() == 0 ? "none" : out.toString();
      }

      if (arg.startsWith("fly ")) {   // `fly on|off [sprint]`: W held (forward on her back), with Ctrl for speed
         mc.options.keyUp.setDown(arg.contains(" on"));
         mc.options.keySprint.setDown(arg.contains(" on") && arg.contains("sprint"));
         return "fly " + mc.options.keyUp.isDown() + " sprint " + mc.options.keySprint.isDown();
      }

      if (arg.startsWith("jump ")) {   // `jump on|off`: Space held (a ridden boost)
         mc.options.keyJump.setDown(arg.endsWith("on"));
         return "jump " + mc.options.keyJump.isDown();
      }

      if (arg.startsWith("bonerot ")) {   // `bonerot <bone>...`: the nearest girl's bones as last posed (degrees), hidden flag
         var girl = nearestGirl(mc);
         StringBuilder out = new StringBuilder();
         for (String name : arg.substring(8).trim().split(" ")) {
            var bone = girl.getAnimationProcessor().getBone(name);
            out.append(name).append(bone == null ? "=missing " : String.format(java.util.Locale.ROOT, "=(%.1f %.1f %.1f) pos(%.2f %.2f %.2f) scale(%.2f %.2f %.2f)%s ",
               Math.toDegrees(bone.getRotationX()), Math.toDegrees(bone.getRotationY()), Math.toDegrees(bone.getRotationZ()), bone.getPositionX(), bone.getPositionY(),
               bone.getPositionZ(), bone.getScaleX(), bone.getScaleY(), bone.getScaleZ(), bone.isHidden() ? " hidden" : ""));
         }
         return out.toString();
      }

      if (arg.equals("anims")) {   // the nearest girl's controllers: what each plays and its state
         var girl = nearestGirl(mc);
         if (girl == null) {
            return "no girl";
         }
         StringBuilder out = new StringBuilder(girl.getName().getString() + ": ");
         for (var c : new com.goonercraft.entity.anim.GirlAnimationController[]{girl.actionController, girl.movementController, girl.eyesController}) {
            var a = c == null ? null : c.getCurrentAnimation();
            out.append(c == null ? "null" : c.getName()).append('=').append(a == null ? "-" : a.animationName).append('/').append(c == null ? "" : c.getAnimationState()).append(' ');
         }
         return out.toString();
      }

      if (arg.startsWith("cumloads")) {   // `cumloads`: every girl nearby: loads in her (CumLeak), condom, her scene's holes
         StringBuilder out = new StringBuilder();
         for (var g : mc.level.getEntitiesOfClass(com.goonercraft.entity.BaseGirlEntity.class, mc.player.getBoundingBox().inflate(32))) {
            var sc = g.runningScene();
            out.append(g.getName().getString()).append(" vag ").append(com.goonercraft.entity.CumLeak.loads(g, false)).append(" anal ")
               .append(com.goonercraft.entity.CumLeak.loads(g, true)).append(" condom ").append(g.getEntityData().get(com.goonercraft.entity.BaseGirlEntity.CONDOM))
               .append(" scene ").append(sc == null ? "-" : sc.id + " v=" + sc.vaginal + " a=" + sc.anal).append("; ");
         }
         return out.toString();
      }

      if (arg.startsWith("girldo ")) {   // `girldo <menu action>`: the nearest girl does her menu entry with him
         var g = nearestGirl(mc);
         if (g == null) {
            return "no girl";
         }

         g.doAction(arg.substring(7).trim(), mc.player.getUUID());
         return "did " + arg.substring(7).trim();
      }

      if (arg.startsWith("galathdo ")) {   // `galathdo cowgirl|anal|ride`: the nearest Galath of his, her menu entry
         for (var e : mc.level.entitiesForRendering()) {
            if (e instanceof com.goonercraft.entity.GalathEntity galath && galath.distanceTo(mc.player) < 8 && mc.player.getUUID().equals(galath.getMasterUUID())) {
               galath.doAction(arg.substring(9).trim(), mc.player.getUUID());
               return "galath " + galath.getId() + " " + arg.substring(9).trim();
            }
         }
         return "no galath of his";
      }

      if (arg.equals("rideher")) {   // he asks the nearest Galath for a ride, like her menu does
         for (var e : mc.level.entitiesForRendering()) {
            if (e instanceof com.goonercraft.entity.GalathEntity galath && galath.distanceTo(mc.player) < 6 && galath.getMasterUUID() != null) {
               galath.doAction("ride", mc.player.getUUID());
               return "asked " + galath.getId();
            }
         }
         return "no galath";
      }

      if (arg.startsWith("galathhud")) {   // `galathhud on|off`: Galath's flight HUD shown (UI comparison shots)
         if (arg.endsWith("off")) {
            com.goonercraft.client.gui.GalathFlightHud.hideHud();
         } else {
            com.goonercraft.client.gui.GalathFlightHud.showHud();
         }
         return "galath hud " + arg;
      }

      if (arg.startsWith("chat ")) {   // `chat off|on`: the chat hidden (clean HUD shots) or shown
         mc.options.chatVisibility().set(arg.endsWith("off") ? net.minecraft.world.entity.player.ChatVisiblity.HIDDEN : net.minecraft.world.entity.player.ChatVisiblity.FULL);
         return "chat " + mc.options.chatVisibility().get();
      }

      if (arg.equals("close")) {   // closes the open screen
         mc.gui.setScreen(null);
         return "closed";
      }

      if (arg.equals("inv")) {   // his inventory screen (promo shots)
         mc.gui.setScreen(new net.minecraft.client.gui.screens.inventory.InventoryScreen(mc.player));
         return "inventory open";
      }

      if (arg.startsWith("scenehud ")) {   // `scenehud <meter on|off> <xray on|off>`: the scene overlays in trailer shots
         String[] parts = arg.split(" ");
         com.goonercraft.client.gui.HornyMeterHud.hiddenForCapture = parts[1].equals("off");
         com.goonercraft.client.gui.XrayHud.hiddenForCapture = parts.length > 2 && parts[2].equals("off");
         return "meter hidden " + com.goonercraft.client.gui.HornyMeterHud.hiddenForCapture + " xray hidden " + com.goonercraft.client.gui.XrayHud.hiddenForCapture;
      }

      if (arg.equals("xraysync")) {   // `xraysync`: how the x-ray set his depth last frame
         return com.goonercraft.client.gui.XrayHud.lastSync;
      }

      if (arg.startsWith("worldbones ")) {   // `worldbones a,b`: the nearest girl's base (anchor or entity) and these bones in the world
         var g = nearestGirl(mc);
         if (g == null) {
            return "no girl";
         }
         var base = g.isAnchored() ? g.getTargetPosition() : g.position();
         StringBuilder out = new StringBuilder(String.format(java.util.Locale.ROOT, "pos %.2f %.2f %.2f anchored %s base %.2f %.2f %.2f yaw %.1f body %.1f",
            g.getX(), g.getY(), g.getZ(), g.isAnchored(), base.x, base.y, base.z, g.getYawRotation(), g.yBodyRot));
         for (String name : arg.substring(11).split(",")) {
            if (!g.boneTrackingList.contains(name)) {
               g.boneTrackingList.add(name);
            }
            var w = base.add(g.getCachedBoneOffset(name));
            out.append(String.format(java.util.Locale.ROOT, " | %s %.2f %.2f %.2f", name, w.x, w.y, w.z));
         }
         return out.toString();
      }

      if (arg.equals("joinstate")) {   // `joinstate`: the nearest girl's join as this client sees it
         var g = nearestGirl(mc);
         if (g == null) {
            return "no girl";
         }
         var step = g.scenes().step();
         return "joiner " + com.goonercraft.entity.JoinScenes.joiner(g) + " finishing " + com.goonercraft.entity.JoinScenes.finishing(g)
            + " noRoom " + com.goonercraft.entity.JoinScenes.noRoom(g) + " rigShows " + com.goonercraft.entity.JoinScenes.rigShows(g)
            + " step " + (step == null ? null : step.animation) + " -> " + (step == null ? null : com.goonercraft.entity.JoinScenes.animation(g, step.animation))
            + " joined " + com.goonercraft.client.JoinClient.joined() + " scene " + g.scenes().scene();
      }

      if (arg.equals("joinjac")) {   // `joinjac`: how her head / his root / his arms move her mouth, his tip, his hand (blocks per px / degree)
         var g = nearestGirl(mc);
         if (g == null) {
            return "no girl";
         }
         var proc = g.getAnimationProcessor();
         java.util.function.BiFunction<String, float[], net.minecraft.world.phys.Vec3> at = (name, local) -> {
            var m = com.goonercraft.client.entity.PortEntityClient.boneMatrix(g, name, false).getModelMatrix();
            var v = m.transformPosition(new org.joml.Vector3f(local[0] / 16F, local[1] / 16F, local[2] / 16F));
            return new net.minecraft.world.phys.Vec3(-v.x, v.y, -v.z);
         };
         float[] zero = {0, 0, 0}, hand = {0, -5.5F, 0};
         StringBuilder out = new StringBuilder();
         out.append("mouth ").append(at.apply("normalSmile", zero)).append(" tip ").append(at.apply("nut_j", zero))
            .append(" cock ").append(at.apply("cock_j", zero)).append(" handR ").append(at.apply("RightLowerArm_j", hand))
            .append(" handL ").append(at.apply("LeftLowerArm_j", hand)).append(" headC ").append(at.apply("head", new float[]{0, 4, -2}));
         Object[][] tests = {{"head", "pos", "normalSmile", zero}, {"steve_j", "pos", "nut_j", zero}, {"RightArm_j", "rot", "RightLowerArm_j", hand},
            {"LeftArm_j", "rot", "LeftLowerArm_j", hand}, {"head", "rot", "normalSmile", zero}, {"RightLowerArm_j", "rot", "RightLowerArm_j", hand},
            {"Torso2_j", "rot", "RightLowerArm_j", hand}, {"Torso2_j", "rot", "nut_j", zero}};
         for (Object[] test : tests) {
            var bone = proc.getBone((String)test[0]);
            if (bone == null) {
               out.append(" | no ").append(test[0]);
               continue;
            }
            var before = at.apply((String)test[2], (float[])test[3]);
            out.append(" | ").append(test[0]).append(' ').append(test[1]);
            for (int axis = 0; axis < 3; axis++) {
               final int ax = axis;
               float d = test[1].equals("pos") ? 1.0F : (float)Math.toRadians(5.0);
               java.util.function.Consumer<Float> add = by -> {
                  if (test[1].equals("pos")) {
                     if (ax == 0) bone.setPositionX(bone.getPositionX() + by); else if (ax == 1) bone.setPositionY(bone.getPositionY() + by); else bone.setPositionZ(bone.getPositionZ() + by);
                  } else {
                     if (ax == 0) bone.setRotationX(bone.getRotationX() + by); else if (ax == 1) bone.setRotationY(bone.getRotationY() + by); else bone.setRotationZ(bone.getRotationZ() + by);
                  }
               };
               add.accept(d);
               var after = at.apply((String)test[2], (float[])test[3]);
               add.accept(-d);
               var dv = after.subtract(before);
               out.append(String.format(java.util.Locale.ROOT, " %c(%.3f %.3f %.3f)", "xyz".charAt(axis), dv.x, dv.y, dv.z));
            }
         }
         return out.toString();
      }

      if (arg.startsWith("nopause")) {   // `nopause`: the game doesn't pause when its window loses focus
         mc.options.pauseOnLostFocus = false;
         if (mc.gui.screen() instanceof net.minecraft.client.gui.screens.PauseScreen) {
            mc.gui.setScreen(null);
         }
         return "pauseOnLostFocus " + mc.options.pauseOnLostFocus;
      }

      if (arg.equals("drops")) {   // `drops`: fluid drops alive on this client
         return "drops " + com.goonercraft.client.fluid.FluidDrops.count();
      }

      if (arg.equals("banter") || arg.equals("banter go")) {   // `banter`: why two girls near him don't talk, `banter go`: make them
         var server = mc.getSingleplayerServer();
         if (server == null) {
            return "no server";
         }

         return server.submit(() -> com.goonercraft.dialogue.Banter.why(server.getPlayerList().getPlayers().get(0), arg.endsWith("go"))).join();
      }

      if (arg.equals("dlg") || arg.startsWith("dlg ")) {   // `dlg`: her dialogue box (text, choices, line), `dlg <n>`: picks choice n
         try {
            Class<?> box = com.goonercraft.client.gui.DialogueBox.class;
            java.lang.reflect.Field fGirl = box.getDeclaredField("girl");
            java.lang.reflect.Field fFull = box.getDeclaredField("full");
            java.lang.reflect.Field fChoices = box.getDeclaredField("choices");
            java.lang.reflect.Field fLine = box.getDeclaredField("line");
            for (java.lang.reflect.Field f : new java.lang.reflect.Field[]{fGirl, fFull, fChoices, fLine}) {
               f.setAccessible(true);
            }

            int girl = fGirl.getInt(null);
            String line = (String)fLine.get(null);
            if (arg.startsWith("dlg ")) {
               int index = Integer.parseInt(arg.substring(4).trim());
               com.goonercraft.networking.PacketHandler.networkWrapper.sendToServer(new com.goonercraft.networking.DialogueChoicePacket(girl, line, index));
               return "picked " + index + " of " + line;
            }

            return "girl " + girl + " line " + line + " | " + String.valueOf(fFull.get(null)).replace("\n", " / ") + " | choices " + fChoices.get(null);
         } catch (ReflectiveOperationException e) {
            return "dlg failed " + e;
         }
      }

      if (arg.equals("menunear")) {   // `menunear`: a right click on the nearest girl (no aiming), then her menu's options
         var girl = nearestGirl(mc);
         if (girl == null) {
            return "no girl";
         }
         mc.gui.setScreen(null);
         var hit = new net.minecraft.world.phys.EntityHitResult(girl);
         var result = mc.gameMode.interact(mc.player, girl, hit, net.minecraft.world.InteractionHand.MAIN_HAND);
         return girl.getName().getString() + " " + girl.getCurrentAction() + " -> " + (result.consumesAction() ? "ok" : result) + ", "
            + (mc.gui.screen() instanceof com.goonercraft.client.gui.GirlInventoryScreen screen ? java.util.Arrays.toString(screen.portOptions())
               : "screen " + (mc.gui.screen() == null ? "none" : mc.gui.screen().getClass().getSimpleName()));
      }

      if (arg.equals("rclick")) {   // `rclick`: a right click on what the crosshair is on (an entity: interacted), then the screen
         if (!(mc.hitResult instanceof net.minecraft.world.phys.EntityHitResult hit)) {
            return "no entity under the crosshair: " + (mc.hitResult == null ? null : mc.hitResult.getType());
         }
         var result = mc.gameMode.interact(mc.player, hit.getEntity(), hit, net.minecraft.world.InteractionHand.MAIN_HAND);
         return "clicked " + hit.getEntity().getName().getString() + " -> " + result + ", screen " + mc.gui.screen()
            + (mc.gui.screen() instanceof com.goonercraft.client.gui.GirlInventoryScreen screen ? " " + java.util.Arrays.toString(screen.portOptions()) : "");
      }

      if (arg.startsWith("menu")) {   // `menu`: right-clicks the nearest girl (her menu opens), `menu <part>`: picks that option
         var girl = nearestGirl(mc);
         if (arg.trim().equals("menu")) {
            if (girl == null) {
               return "no girl";
            }
            mc.gameMode.interact(mc.player, girl, new net.minecraft.world.phys.EntityHitResult(girl, girl.getEyePosition()), net.minecraft.world.InteractionHand.MAIN_HAND);
            return "interacted " + girl.getName().getString();
         }
         if (!(mc.gui.screen() instanceof com.goonercraft.client.gui.GirlInventoryScreen screen)) {
            return "no girl menu: " + mc.gui.screen();
         }
         String part = arg.substring(5).trim();
         String[] options = screen.portOptions();
         for (int i = 0; i < options.length; i++) {
            if (options[i].contains(part)) {
               screen.portChoose(i);
               return "chose " + options[i];
            }
         }
         return "no option " + part + " in " + java.util.Arrays.toString(options);
      }

      if (arg.equals("creativeinv")) {   // the creative screen on its survival inventory tab
         var creative = new net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen(
            mc.player, mc.player.connection.enabledFeatures(), mc.options.operatorItemsTab().get());
         mc.gui.setScreen(creative);
         try {
            java.lang.reflect.Method select = creative.getClass().getDeclaredMethod("selectTab", net.minecraft.world.item.CreativeModeTab.class);
            select.setAccessible(true);
            select.invoke(creative, net.minecraft.core.registries.BuiltInRegistries.CREATIVE_MODE_TAB.getValueOrThrow(net.minecraft.world.item.CreativeModeTabs.INVENTORY));
         } catch (ReflectiveOperationException exception) {
            return "tab failed " + exception;
         }
         return "inventory tab open";
      }

      if (arg.equals("creativetab")) {   // the creative inventory open on the mod's tab (promo screenshots)
         var creative = new net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen(
            mc.player, mc.player.connection.enabledFeatures(), mc.options.operatorItemsTab().get());
         mc.gui.setScreen(creative);
         try {
            java.lang.reflect.Method select = creative.getClass().getDeclaredMethod("selectTab", net.minecraft.world.item.CreativeModeTab.class);
            select.setAccessible(true);
            select.invoke(creative, com.goonercraft.PortRegistries.PORT_TAB.get());
         } catch (ReflectiveOperationException exception) {
            return "tab failed " + exception;
         }
         return "creative tab open";
      }

      if (arg.equals("action")) {   // the nearest girl's action (waiting for a scene step)
         var girl = nearestGirl(mc);
         return girl == null ? "none" : girl.getCurrentAction().toString();
      }

      if (arg.startsWith("fluidshaders")) {   // `fluidshaders off|on`: the fluids in the vanilla pipeline, no wet sheen (A/B)
         com.goonercraft.client.renderer.PortRenderTypes.testFluidShadersOff(arg.endsWith("off"));
         return "fluid shaders " + com.goonercraft.client.renderer.PortRenderTypes.fluidShaders();
      }

      if (arg.startsWith("pause")) {   // `pause on|off`: the scene test's case waits (with `/tick freeze`: a still scene)
         PortSceneTest.paused = arg.endsWith("on");
         return "scene test paused " + PortSceneTest.paused;
      }

      if (arg.equals("reloadres")) {   // copy src shaders/textures into build/resources first: reloads resource packs (shaders)
         mc.reloadResourcePacks();
         return "reloading resources";
      }

      if (arg.equals("dickuv")) {   // the stand-in's dick cubes: their UV ranges (wet layout check)
         var girl = nearestGirl(mc);
         var model = girl.getAnimationProcessor().portBakedModel();
         StringBuilder out = new StringBuilder();
         var cock = model.getBone("cock");
         if (cock.isEmpty()) {
            return "no cock bone";
         }

         java.util.ArrayDeque<com.geckolib.cache.model.GeoBone> todo = new java.util.ArrayDeque<>(java.util.List.of(cock.get()));
         int n = 0;
         while (!todo.isEmpty() && n < 6) {
            var bone = todo.poll();
            todo.addAll(java.util.List.of(bone.children()));
            if (bone instanceof com.geckolib.cache.model.cuboid.CuboidGeoBone cuboid && cuboid.cubes.length > 0) {
               var quad = cuboid.cubes[0].quads()[0];
               out.append(bone.name()).append(" cubes=").append(cuboid.cubes.length).append(" q0=");
               for (var vertex : quad == null ? new com.geckolib.cache.model.GeoVertex[0] : quad.vertices()) {
                  out.append(String.format(java.util.Locale.ROOT, "(%.3f,%.3f)", vertex.texU(), vertex.texV()));
               }

               out.append("; ");
               n++;
            }
         }

         return out.toString();
      }

      if (arg.startsWith("wet")) {   // `wet` state, `wet hold <wet> <sweat> [all]` holds every girl there, `wet off`
         String[] parts = arg.split(" ");
         if (parts.length >= 4 && parts[1].equals("hold")) {
            com.goonercraft.client.fluid.Wetness.testHold = new float[]{Float.parseFloat(parts[2]), Float.parseFloat(parts[3]),
               parts.length > 4 && parts[4].equals("all") ? 1.0F : 0.0F};
         } else if (parts.length >= 2 && parts[1].equals("off")) {
            com.goonercraft.client.fluid.Wetness.testHold = null;
         }

         return com.goonercraft.client.fluid.Wetness.describe();
      }

      if (arg.startsWith("leak")) {   // `leak` / `leak anal`: the creampie leak of the nearest girl (fluid screenshots)
         var girl = nearestGirl(mc);
         if (girl == null) {
            return "no girl";
         }

         boolean anal = arg.contains("anal");
         String hole = anal ? "asshole" : "vagina";
         var offset = girl.getCachedBoneOffset(hole);
         if (net.minecraft.world.phys.Vec3.ZERO.equals(offset)) {
            return "hole " + hole + " not tracked yet, call again";
         }

         try {
            var leak = com.goonercraft.entity.CumLeak.class.getDeclaredMethod("leak", com.goonercraft.entity.BaseGirlEntity.class, boolean.class);
            leak.setAccessible(true);
            leak.invoke(null, girl, anal);
         } catch (ReflectiveOperationException exception) {
            return exception.toString();
         }

         return "leaking " + girl.getName().getString() + " trails=" + com.goonercraft.client.entity.CumTrails.trailsOf(girl);
      }

      if (arg.equals("finish")) {   // Space: the running scene's finish
         com.goonercraft.entity.BaseGirlEntity.triggerCumAction(mc.player.getUUID());
         return "finish";
      }

      if (arg.startsWith("shift ")) {   // `shift on|off`: Shift held (faster loops, the edging meter fills)
         mc.options.keyShift.setDown(arg.endsWith("on"));
         return "shift " + mc.options.keyShift.isDown();
      }

      if (arg.startsWith("edge")) {   // `edge [value]`: the edging meter (set it first when a value is given)
         if (arg.length() > 5) {
            com.goonercraft.client.gui.HornyMeterHud.meterValue = Double.parseDouble(arg.substring(5).trim());
         }

         var girl = nearestGirl(mc);
         return String.format(java.util.Locale.ROOT, "meter=%.3f visible=%s red=%s over=%s redTicks=%d step=%s fast=%s",
            com.goonercraft.client.gui.HornyMeterHud.meterValue, com.goonercraft.client.gui.HornyMeterHud.isVisible,
            com.goonercraft.client.gui.EdgeMeter.inRed(), com.goonercraft.client.gui.EdgeMeter.over(), com.goonercraft.client.gui.EdgeMeter.redTicks(),
            girl == null ? "-" : girl.getCurrentAction(), girl == null ? "-" : girl.scenes().fastStep());
      }

      if (arg.equals("masturbate")) {   // starts masturbating (no cooldown)
         com.goonercraft.client.self.SelfActions.resetCooldown();
         com.goonercraft.client.self.SelfActions.startMasturbate();
         return "masturbating " + com.goonercraft.client.self.SelfActions.active();
      }

      if (arg.startsWith("look ")) {   // `look <yaw> <pitch>`: turns the player
         String[] parts = arg.substring(5).trim().split(" ");
         mc.player.setYRot(Float.parseFloat(parts[0]));
         mc.player.setXRot(Float.parseFloat(parts[1]));
         return "look " + parts[0] + " " + parts[1];
      }

      if (arg.equals("faster")) {   // Shift: faster / next
         com.goonercraft.entity.BaseGirlEntity.triggerFastSexAction(mc.player.getUUID());
         return "faster";
      }

      if (arg.startsWith("standin")) {   // `standin off|on`: the stand-in's body hidden (his dick stays) for close shots
         var hidden = com.goonercraft.client.renderer.GirlRenderer.TEST_HIDDEN_BONES;
         var bare = com.goonercraft.client.renderer.GirlRenderer.TEST_BARE_BONES;
         if (arg.endsWith("off")) {
            hidden.addAll(java.util.List.of("Head2", "LeftArm", "RightArm", "RightLeg", "LeftLeg"));
            bare.add("Torso2");
         } else {
            hidden.removeAll(java.util.List.of("Head2", "LeftArm", "RightArm", "RightLeg", "LeftLeg"));
            bare.remove("Torso2");
         }

         return "hidden " + hidden + " bare " + bare;
      }

      if (arg.startsWith("rainmob")) {   // `rainmob [n] [type part]`: drops falling onto the nearest other living thing (not a girl)
         String[] parts = arg.split(" ");
         int n = parts.length > 1 ? Integer.parseInt(parts[1]) : 10;
         var mob = nearestMob(mc, parts.length > 2 ? parts[2] : "");
         if (mob == null) {
            return "no mob";
         }

         var center = mob.position().add(0, mob.getBbHeight() + 0.4, 0);
         double spread = mob.getBbWidth() * 0.8;
         for (int i = 0; i < n; i++) {
            var at = center.add((Math.random() - 0.5) * spread, Math.random() * 0.4, (Math.random() - 0.5) * spread);
            com.goonercraft.client.fluid.FluidDrops.emit(at, new net.minecraft.world.phys.Vec3(0, -0.05, 0),
               com.goonercraft.client.fluid.FluidDrops.REF_VOLUME * (1.0 + Math.random() * 1.5), null, 0);
         }

         return "raining " + n + " on " + mob.getType().toShortString() + " at " + mob.position();
      }

      if (arg.startsWith("shootmob")) {   // `shootmob [strength] [type part] [height 0..1]`: a shot at the nearest other living thing, from in front of it
         String[] parts = arg.split(" ");
         double strength = parts.length > 1 ? Double.parseDouble(parts[1]) : 0.6;
         var mob = nearestMob(mc, parts.length > 2 ? parts[2] : "");
         if (mob == null) {
            return "no mob";
         }

         double height = parts.length > 3 ? Double.parseDouble(parts[3]) : 0.6;
         var look = net.minecraft.world.phys.Vec3.directionFromRotation(0, mob.yBodyRot);
         var target = mob.position().add(0, mob.getBbHeight() * height, 0);
         var from = target.add(look.scale(1.6)).add(0, 0.25, 0);
         com.goonercraft.client.fluid.FluidDrops.spurt(from, target.subtract(from), 0.34 * strength + 0.06, (int)Math.round(16 * strength + 6),
            com.goonercraft.client.fluid.FluidDrops.REF_VOLUME * 55.0 * strength, null);
         return "shot at " + mob.getType().toShortString() + " from " + from;
      }

      if (arg.startsWith("fluid")) {   // `fluid` counts and costs, `fluid clear`
         if (arg.endsWith("clear")) {
            com.goonercraft.client.fluid.Fluids.clear();
         }

         return com.goonercraft.client.fluid.Fluids.stats();
      }

      if (arg.startsWith("drip")) {   // `drip x y z face [n]`: drops thrown at that face of the block, near its top edge
         String[] parts = arg.split(" ");
         var pos = new net.minecraft.core.BlockPos(Integer.parseInt(parts[1]), Integer.parseInt(parts[2]), Integer.parseInt(parts[3]));
         var face = net.minecraft.core.Direction.byName(parts[4]);
         int n = parts.length > 5 ? Integer.parseInt(parts[5]) : 6;
         var normal = new net.minecraft.world.phys.Vec3(face.getStepX(), face.getStepY(), face.getStepZ());
         var across = face.getAxis() == net.minecraft.core.Direction.Axis.Y ? new net.minecraft.world.phys.Vec3(1, 0, 0)
            : new net.minecraft.world.phys.Vec3(face.getStepZ(), 0, -face.getStepX());
         var center = net.minecraft.world.phys.Vec3.atCenterOf(pos).add(normal.scale(0.5));
         for (int i = 0; i < n; i++) {
            double t = n == 1 ? 0 : (i / (double)(n - 1) - 0.5) * 0.7;
            var at = center.add(across.scale(t)).add(normal.scale(0.25)).add(0, face.getAxis() == net.minecraft.core.Direction.Axis.Y ? 0.2 : 0.38, 0);
            com.goonercraft.client.fluid.FluidDrops.emit(at, normal.scale(-0.08).add(0, 0.01, 0),
               com.goonercraft.client.fluid.FluidDrops.REF_VOLUME * (1.2 + Math.random() * 1.5), null, 0);
         }

         return "dripping " + n + " at " + pos + " " + face;
      }

      if (arg.startsWith("zoom ")) {   // `zoom <scale>`: the scene's third person camera distance (the wheel's SceneZoom)
         try {
            var field = com.goonercraft.client.SceneZoom.class.getDeclaredField("scale");
            field.setAccessible(true);
            field.setFloat(null, Float.parseFloat(arg.substring(5).trim()));
            return "zoom " + field.getFloat(null);
         } catch (ReflectiveOperationException e) {
            return "zoom failed " + e;
         }
      }

      if (arg.startsWith("view ")) {   // `view ex ey ez tx ty tz`: the camera at a point looking at another
         String[] parts = arg.split(" ");
         double[] v = new double[6];
         for (int i = 0; i < 6; i++) {
            v[i] = Double.parseDouble(parts[i + 1]);
         }

         var eye = new net.minecraft.world.phys.Vec3(v[0], v[1], v[2]);
         var look = new net.minecraft.world.phys.Vec3(v[3], v[4], v[5]).subtract(eye);
         float camYaw = (float)Math.toDegrees(Math.atan2(-look.x, look.z));
         float camPitch = (float)-Math.toDegrees(Math.atan2(look.y, Math.sqrt(look.x * look.x + look.z * look.z)));
         var camera = new net.minecraft.client.player.RemotePlayer(mc.level, mc.player.getGameProfile());
         camera.snapTo(eye.x, eye.y - camera.getEyeHeight(), eye.z, camYaw, camPitch);
         camera.setYHeadRot(camYaw);
         camera.yHeadRotO = camYaw;
         mc.setCameraEntity(camera);
         mc.options.setCameraType(parts.length > 7 ? net.minecraft.client.CameraType.THIRD_PERSON_BACK : net.minecraft.client.CameraType.FIRST_PERSON);   // a 7th word: 4 blocks behind
         camera.setInvisible(parts.length > 7);   // its own body out of the shot
         if (!mc.gui.hud.isHidden()) {
            mc.gui.hud.toggle();
         }

         return "camera at " + eye;
      }

      if (arg.startsWith("shootat")) {   // `shootat x y z dx dy dz [strength]`: a cum shot from a point
         String[] parts = arg.split(" ");
         var from = new net.minecraft.world.phys.Vec3(Double.parseDouble(parts[1]), Double.parseDouble(parts[2]), Double.parseDouble(parts[3]));
         var dir = new net.minecraft.world.phys.Vec3(Double.parseDouble(parts[4]), Double.parseDouble(parts[5]), Double.parseDouble(parts[6]));
         double strength = parts.length > 7 ? Double.parseDouble(parts[7]) : 1.0;
         com.goonercraft.client.fluid.FluidDrops.spurt(from, dir, 0.34 * strength + 0.06, (int)Math.round(16 * strength + 6),
            com.goonercraft.client.fluid.FluidDrops.REF_VOLUME * 55.0 * strength, null);
         return "shot from " + from;
      }

      if (arg.startsWith("shoot")) {   // `shoot [strength]`: a cum shot from his eyes along his view (onto a block)
         String[] parts = arg.split(" ");
         double strength = parts.length > 1 ? Double.parseDouble(parts[1]) : 1.0;
         var eye = mc.player.getEyePosition().add(0, -0.6, 0);
         com.goonercraft.client.fluid.FluidDrops.spurt(eye, mc.player.getLookAngle(), 0.34 * strength + 0.06, (int)Math.round(16 * strength + 6),
            com.goonercraft.client.fluid.FluidDrops.REF_VOLUME * 55.0 * strength, mc.player);
         return "shot from " + eye;
      }

      if (arg.startsWith("fpscap ")) {   // `fpscap 260`: frame limit (and vsync off) for fps measurements
         mc.options.framerateLimit().set(Integer.parseInt(arg.substring(7)));
         mc.options.enableVsync().set(false);
         mc.options.inactivityFpsLimit().set(net.minecraft.client.InactivityFpsLimit.MINIMIZED);
         return "fps cap " + mc.options.framerateLimit().get();
      }

      if (arg.startsWith("rainall")) {   // `rainall [n]`: drops falling onto every girl within 24 blocks
         String[] parts = arg.split(" ");
         int n = parts.length > 1 ? Integer.parseInt(parts[1]) : 8;
         int girls = 0;
         for (var girl : mc.level.getEntitiesOfClass(com.goonercraft.entity.BaseGirlEntity.class, mc.player.getBoundingBox().inflate(24))) {
            girls++;
            for (int i = 0; i < n; i++) {
               var at = girl.position().add((Math.random() - 0.5) * 0.5, 2.0 + Math.random() * 0.5, (Math.random() - 0.5) * 0.5);
               com.goonercraft.client.fluid.FluidDrops.emit(at, new net.minecraft.world.phys.Vec3(0, -0.05, 0),
                  com.goonercraft.client.fluid.FluidDrops.REF_VOLUME * (1.0 + Math.random() * 1.5), null, 0);
            }
         }

         return "raining " + n + " on " + girls + " girls";
      }

      if (arg.equals("gfshift") || arg.equals("gfcum")) {   // the faster / finish keys as the player
         if (arg.equals("gfshift")) {
            com.goonercraft.entity.BaseGirlEntity.triggerFastSexAction(mc.player.getUUID());
         } else {
            com.goonercraft.entity.BaseGirlEntity.triggerCumAction(mc.player.getUUID());
         }

         return arg + " sent";
      }

      if (arg.startsWith("walkkey ")) {   // `walkkey on|off`: holds the forward key (real walking)
         mc.options.keyUp.setDown(arg.endsWith("on"));
         return "forward " + arg.endsWith("on");
      }

      if (arg.startsWith("turn ")) {   // `turn dx dy`: his mouse moved (degrees)
         String[] t = arg.split(" ");
         mc.player.turn(Double.parseDouble(t[1]) / 0.15, Double.parseDouble(t[2]) / 0.15);
         return "rot " + mc.player.getYRot() + " " + mc.player.getXRot() + " nograv " + mc.player.isNoGravity()
            + " locked " + !com.goonercraft.client.util.HandlePlayerMovement.isSneakingState() + " cam " + mc.gameRenderer.mainCamera().position();
      }

      if (arg.equals("swing")) {   // his main hand swings once
         mc.player.swing(net.minecraft.world.InteractionHand.MAIN_HAND, net.minecraft.world.item.component.SwingAnimation.DEFAULT, true);
         return "swing";
      }

      if (arg.startsWith("camtype ")) {   // `camtype 0|1`: first / third person
         mc.options.setCameraType(arg.endsWith("1") ? net.minecraft.client.CameraType.THIRD_PERSON_BACK : net.minecraft.client.CameraType.FIRST_PERSON);
         return "camera " + mc.options.getCameraType();
      }

      if (arg.equals("gfleave")) {   // Right Shift twice as the girl
         com.goonercraft.client.genderfluid.GenderFluidClient.leaveOwnScene();
         return "leave sent";
      }

      if (arg.equals("gfstate")) {   // the player's girl body: action, partner, anchored, scene, controlled here
         var g = com.goonercraft.genderfluid.GenderFluid.girlOf(mc.player);
         return g == null ? "no girl" : g.getCurrentAction() + " partner " + g.getInteractionPlayerUUID() + " anchored " + g.isAnchored()
            + " scene " + g.runningScene() + " local " + g.isControlledByLocalPlayer() + " pos " + g.position() + " me " + mc.player.position();
      }

      if (arg.equals("gfm")) {   // the M key (as a girl too)
         com.goonercraft.client.self.SelfActions.startMasturbate();
         var g = com.goonercraft.genderfluid.GenderFluid.girlOf(mc.player);
         return "masturbate; girl " + (g == null ? "none" : g.getName().getString() + " " + g.getCurrentAction());
      }

      if (arg.equals("posedbg")) {   // the nearest girl's controllers and leg bones
         var g = nearestGirl(mc);
         if (g == null) {
            return "no girl";
         }

         var act = g.actionController.getCurrentAnimation();
         var mov = g.movementController.getCurrentAnimation();
         var proc = g.getAnimationProcessor();
         var leg = proc == null ? null : proc.getBone("legR");
         var ub = proc == null ? null : proc.getBone("upperBody");
         return "action " + (act == null ? null : act.animationName) + " " + g.actionController.getAnimationState() + " | movement "
            + (mov == null ? null : mov.animationName) + " " + g.movementController.getAnimationState()
            + " | legR " + (leg == null ? null : leg.getRotationX() + "," + leg.getRotationY() + "," + leg.getRotationZ())
            + " upperBody " + (ub == null ? null : ub.getRotationX());
      }

      if (arg.equals("gfpicker")) {   // the Gender Fluid picker, as after drinking
         mc.gui.setScreen(new com.goonercraft.client.genderfluid.GenderFluidScreen());
         return "picker open";
      }

      if (arg.startsWith("paint")) {   // the marker's drawing mode: paint open | tool <brush|eraser|stamp> [stamp] [argb hex] [size] |
         // stroke x0 y0 x1 y1 [steps] (screen 0..1) | click x y | view <yaw+> <pitch> <dist> | save | cancel | state
         return com.goonercraft.client.paint.PaintScreen.dev(arg.substring(5).trim(), nearestGirl(mc));
      }

      if (arg.equals("girltip")) {   // markers where the nearest girl's dick is tracked: tip (end rod), base (happy villager)
         var girl = nearestGirl(mc);
         var d = girl == null ? null : com.goonercraft.client.fluid.BodyFluid.dick(girl);
         if (d == null) {
            return "no dick drawn";
         }

         mc.level.addParticle(net.minecraft.core.particles.ParticleTypes.END_ROD, d[0].x, d[0].y, d[0].z, 0.0, 0.0, 0.0);
         mc.level.addParticle(net.minecraft.core.particles.ParticleTypes.HAPPY_VILLAGER, d[1].x, d[1].y, d[1].z, 0.0, 0.0, 0.0);
         return "tip " + d[0] + " base " + d[1];
      }

      if (arg.equals("girlfinish") || arg.equals("girlprecum")) {   // the nearest girl's own dick (Elliot, Galath): her finish / a precum drop
         var girl = nearestGirl(mc);
         String[] dick = girl == null ? null : girl.dickBones();
         if (dick == null) {
            return "no girl with a dick";
         }

         if (arg.equals("girlprecum")) {
            return "precum " + com.goonercraft.client.fluid.GirlCum.precum(girl, 0.6);
         }

         com.goonercraft.client.fluid.GirlCum.fromDick(girl, 5);
         var drawn = com.goonercraft.client.fluid.BodyFluid.dick(girl);
         return "finish, dick as drawn " + (drawn == null ? "none" : drawn[0] + " from " + drawn[1]) + " girl at " + girl.position();
      }

      if (arg.startsWith("cumstyle ")) {   // `cumstyle pixel|smooth`: the cum coating's look (side by side shots)
         com.goonercraft.client.fluid.Wetness.setPixelCum(arg.endsWith("pixel"));
         return "cum style " + arg.substring(9);
      }

      if (arg.equals("cumstat")) {   // `cumstat`: the nearest girl's cum grid (total, cells, highest)
         var girl = nearestGirl(mc);
         return girl == null ? "no girl" : com.goonercraft.client.fluid.Wetness.cumStats(girl);
      }

      if (arg.startsWith("girlcum")) {   // `girlcum [anchor] [pulses]`: his aimed finish onto the nearest girl (GirlCum.aimed), from 0.8 in front of her at hip height
         var girl = nearestGirl(mc);
         if (girl == null) {
            return "no girl";
         }

         String[] parts = arg.split(" ");
         String name = parts.length > 1 ? parts[1] : "mouth";
         int pulses = parts.length > 2 ? Integer.parseInt(parts[2]) : 5;
         double a = Math.toRadians(girl.getYawRotation());
         var from = girl.position().add(-Math.sin(a) * 0.8, 0.9, Math.cos(a) * 0.8);
         com.goonercraft.client.fluid.GirlCum.track(girl, name);
         com.goonercraft.client.fluid.GirlCum.aimed(girl, () -> from, () -> {
            var at = com.goonercraft.client.fluid.BodyFluid.anchor(girl, name);
            return at != null ? at : com.goonercraft.client.fluid.GirlCum.bone(girl, name);
         }, pulses, 0.3);
         return "girlcum at " + name + " from " + from;
      }

      if (arg.startsWith("rain")) {   // `rain [n]`: drops falling onto the nearest girl (clinging drops)
         var girl = nearestGirl(mc);
         if (girl == null) {
            return "no girl";
         }

         String[] parts = arg.split(" ");
         int n = parts.length > 1 ? Integer.parseInt(parts[1]) : 10;
         var center = com.goonercraft.client.fluid.BodyFluid.anchor(girl, "vagina");
         if (center == null) {
            center = girl.position().add(0, 1.0, 0);
         }

         for (int i = 0; i < n; i++) {
            var at = center.add((Math.random() - 0.5) * 0.4, 0.6 + Math.random() * 0.4, (Math.random() - 0.5) * 0.4);
            com.goonercraft.client.fluid.FluidDrops.emit(at, new net.minecraft.world.phys.Vec3(0, -0.05, 0),
               com.goonercraft.client.fluid.FluidDrops.REF_VOLUME * (1.0 + Math.random() * 1.5), null, 0);
         }

         return "raining " + n + " on " + girl.getName().getString() + " around " + center;
      }

      if (arg.startsWith("splash")) {   // `splash <anchor> [n]`: drops right on the nearest girl at an anchor (vagina, mouth)
         var girl = nearestGirl(mc);
         String[] parts = arg.split(" ");
         String name = parts.length > 1 ? parts[1] : "vagina";
         int n = parts.length > 2 ? Integer.parseInt(parts[2]) : 8;
         var at = girl == null ? null : com.goonercraft.client.fluid.BodyFluid.anchor(girl, name);
         if (at == null) {
            return "no anchor " + name;
         }

         com.goonercraft.client.fluid.BodyFluid.splash(girl, at, 0.12, n, com.goonercraft.client.fluid.FluidDrops.REF_VOLUME * 1.2);
         return "splashed " + n + " at " + at;
      }

      if (arg.startsWith("string")) {   // `string [anchor] [nut]`: a string from the nearest girl's anchor to his tip (or a point that falls)
         var girl = nearestGirl(mc);
         String[] parts = arg.split(" ");
         String name = parts.length > 1 ? parts[1] : "mouth";
         var at = girl == null ? null : com.goonercraft.client.fluid.BodyFluid.anchor(girl, name);
         if (at == null) {
            return "no anchor " + name;
         }

         com.goonercraft.client.fluid.FluidStrings.Anchor other;
         if (parts.length > 2 && com.goonercraft.client.fluid.BodyFluid.anchor(girl, parts[2]) != null) {
            other = new com.goonercraft.client.fluid.FluidStrings.BoneAnchor(girl, parts[2]);
         } else {
            double a = Math.toRadians(girl.getYawRotation());
            other = new com.goonercraft.client.fluid.FluidStrings.FixedAnchor(at.add(-Math.sin(a) * 0.12, -0.02, Math.cos(a) * 0.12), 6);
         }

         var str = com.goonercraft.client.fluid.FluidStrings.connect(new com.goonercraft.client.fluid.FluidStrings.BoneAnchor(girl, name), other,
            com.goonercraft.client.fluid.FluidDrops.REF_VOLUME * 1.6, girl);
         return str == null ? "over budget" : "string from " + name + " at " + at;
      }

      if (arg.startsWith("anchors")) {   // the nearest girl's string anchors
         var girl = nearestGirl(mc);
         StringBuilder out = new StringBuilder();
         for (String name : new String[]{"mouth", "nut", "cock", "vagina", "asshole"}) {
            out.append(name).append('=').append(girl == null ? null : com.goonercraft.client.fluid.BodyFluid.anchor(girl, name)).append(' ');
         }

         return out + (girl == null ? "" : " pos " + girl.position());
      }

      if (arg.startsWith("look ")) {   // `look <pitch>`: his view angle (screenshots of the hand)
         mc.player.setXRot(Float.parseFloat(arg.substring(5)));
         mc.player.getInventory().setSelectedSlot(0);
         return "pitch " + mc.player.getXRot();
      }

      return "client probe: arg=" + arg + " player=" + (mc.player == null ? "none" : mc.player.blockPosition());
   }

   /// The living thing nearest to the player that is no girl and not him (its type id containing `type`; `me`: him), or null.
   static net.minecraft.world.entity.LivingEntity nearestMob(Minecraft mc, String type) {
      if (type.equals("me")) {   // himself (third person)
         return mc.player;
      }

      net.minecraft.world.entity.LivingEntity best = null;
      for (var mob : mc.level.getEntitiesOfClass(net.minecraft.world.entity.LivingEntity.class, mc.player.getBoundingBox().inflate(24),
         e -> e != mc.player && !(e instanceof com.goonercraft.entity.BaseGirlEntity) && e.isAlive())) {
         if (!type.isEmpty() && !mob.getType().toShortString().contains(type)) {
            continue;
         }

         if (best == null || mob.distanceToSqr(mc.player) < best.distanceToSqr(mc.player)) {
            best = mob;
         }
      }

      return best;
   }

   /// The client girl nearest to the player, or null.
   static com.goonercraft.entity.BaseGirlEntity nearestGirl(Minecraft mc) {
      com.goonercraft.entity.BaseGirlEntity best = null;
      for (var girl : mc.level.getEntitiesOfClass(com.goonercraft.entity.BaseGirlEntity.class, mc.player.getBoundingBox().inflate(20))) {
         if (girl instanceof com.goonercraft.entity.SelfEntity) {   // his own stand-in (own dick / masturbating)
            continue;
         }
         if (best == null || girl.distanceToSqr(mc.player) < best.distanceToSqr(mc.player)) {
            best = girl;
         }
      }

      return best;
   }

   /// Runs on the server thread.
   public static String server(String arg) {
      var server = Minecraft.getInstance().getSingleplayerServer();
      var player = server.getPlayerList().getPlayers().get(0);
      if (arg.equals("girlreq")) {   // `girlreq`: every girl nearby: her menu request, partner, action, scene, whether he may book it
         StringBuilder out = new StringBuilder();
         for (var g : player.level().getEntitiesOfClass(com.goonercraft.entity.BaseGirlEntity.class, player.getBoundingBox().inflate(24))) {
            String req = g.getEntityData().get(com.goonercraft.entity.BaseGirlEntity.GIRL_HAND_STATES);
            var sc = req.isEmpty() ? null : com.goonercraft.scene.SceneDefinitions.get(req);
            out.append(g.getName().getString()).append(" req=").append(req).append(" def=").append(sc != null)
               .append(sc == null ? "" : " girl=" + sc.girl + "/" + g.sceneFolder() + " allowed=" + g.scenes().allowed(sc, player))
               .append(" partner=").append(g.getInteractionPlayerUUID()).append(" action=").append(g.getCurrentAction());
            if (g instanceof com.goonercraft.entity.VillagerWomanEntity woman) {
               for (var any : g.scenes().all()) {
                  out.append(" room(").append(any.id.getPath()).append(")=").append(woman.roomProblem(any, player));
               }
            }
            out.append("; ");
         }
         return out.toString();
      }

      if (arg.equals("elliehorse")) {   // `elliehorse`: the nearest Ellie's horse scene state (request, walk to the bed, horse)
         StringBuilder out = new StringBuilder();
         for (var g : player.level().getEntitiesOfClass(com.goonercraft.entity.EllieEntity.class, player.getBoundingBox().inflate(32))) {
            out.append("req=").append(g.getEntityData().get(com.goonercraft.entity.BaseGirlEntity.GIRL_HAND_STATES))
               .append(" action=").append(g.getCurrentAction()).append(" partner=").append(g.getInteractionPlayerUUID())
               .append(" horseScene=").append(g.isHorseScene()).append(" pos=").append(g.position()).append(" target=").append(g.getTargetPosition())
               .append(" anchored=").append(g.isAnchored());
            for (String f : new String[]{"horseRequested", "sitUpActive", "sitPose", "sitUpDelay", "sitWalkTicks", "sitDownTimer", "sceneStartDelay", "horsePartner", "horseWalking", "horseBedTicks", "horseWaitTicks"}) {
               try {
                  var field = com.goonercraft.entity.EllieEntity.class.getDeclaredField(f);
                  field.setAccessible(true);
                  Object v = field.get(g);
                  out.append(' ').append(f).append('=').append(v instanceof Object[] a ? java.util.Arrays.toString(a) : v);
               } catch (ReflectiveOperationException e) {
                  out.append(' ').append(f).append("=?");
               }
            }
            out.append("; ");
         }
         return out.toString();
      }

      if (arg.startsWith("follow ")) {   // `follow <entity id>`: the nearest girl of that type follows him (her menu's follow me), `follow off` sends all home
         String type = arg.substring(7).trim();
         var girls = player.level().getEntitiesOfClass(com.goonercraft.entity.BaseGirlEntity.class, player.getBoundingBox().inflate(64));
         if (type.equals("off")) {
            girls.forEach(com.goonercraft.entity.BaseGirlEntity::goHome);
            return "home " + girls.size();
         }

         var girl = girls.stream().filter(g -> net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE.getKey(g.getType()).getPath().equals(type))
            .min(java.util.Comparator.comparingDouble(g -> g.distanceToSqr(player))).orElse(null);
         if (girl == null) {
            return "no " + type;
         }

         com.goonercraft.networking.ChangeDataParameterPacket.apply(girl, "master", player.getUUID().toString());
         return girl.getName().getString() + " follows, master " + girl.getEntityData().get(com.goonercraft.entity.BaseGirlEntity.MASTER);
      }

      if (arg.equals("gfclock")) {   // the server side of the player's girl body: her step, whether the server times it
         var g = com.goonercraft.genderfluid.GenderFluid.girlOf(player);
         if (g == null) {
            return "no girl";
         }

         var step = g.scenes().step();
         return "server " + g.getCurrentAction() + " step " + (step == null ? null : step.name) + " drives " + com.goonercraft.scene.ServerScenes.serverDrives(g)
            + " timed " + (step != null && com.goonercraft.scene.ServerScenes.timed(g, step)) + " on " + com.goonercraft.scene.ServerScenes.ENABLED
            + " removed " + g.isRemoved() + " tick " + g.tickCount;
      }

      if (arg.startsWith("walkto ")) {   // `walkto <type part> x z [speed]`: the nearest mob of that type walks there
         String[] parts = arg.split(" ");
         for (var mob : player.level().getEntitiesOfClass(net.minecraft.world.entity.Mob.class, player.getBoundingBox().inflate(32),
            m -> m.getType().toShortString().contains(parts[1]))) {
            boolean ok = mob.getNavigation().moveTo(Double.parseDouble(parts[2]), mob.getY(), Double.parseDouble(parts[3]),
               parts.length > 4 ? Double.parseDouble(parts[4]) : 1.0);
            return mob.getType().toShortString() + " walks " + ok + " from " + mob.position();
         }

         return "no " + parts[1];
      }

      if (arg.startsWith("startscene ") || arg.startsWith("scenestep ")) {   // `startscene <file>` on the nearest girl, `scenestep <step>`: her running scene to that step
         var girl = player.level().getEntitiesOfClass(com.goonercraft.entity.BaseGirlEntity.class, player.getBoundingBox().inflate(16)).stream()
            .min(java.util.Comparator.comparingDouble(g -> g.distanceToSqr(player))).orElse(null);
         if (girl == null) {
            return "no girl";
         }

         String name = arg.substring(arg.indexOf(' ') + 1).trim();
         if (arg.startsWith("startscene ")) {   // `startscene <file> me`: with him as her partner (his x-ray opens)
            if (name.endsWith(" me")) {
               name = name.substring(0, name.length() - 3).trim();
               girl.setInteractionPlayerUUID(player.getUUID());
               girl.getEntityData().set(com.goonercraft.entity.BaseGirlEntity.OUTFIT_INDEX, 0);   // undressed, as her scenes start
            }

            return "started " + girl.scenes().start(name);
         }

         var scene = girl.scenes().scene();
         var step = scene == null ? null : scene.steps.get(name);
         if (step == null) {
            return "no step " + name;
         }

         girl.setCurrentAction(step.action);
         return "step " + name;
      }

      if (arg.startsWith("joinbot")) {   // `joinbot [now|leave]`: the Steve bot asks to join the nearest girl's scene (now: joins at once)
         var girl = player.level().getEntitiesOfClass(com.goonercraft.entity.BaseGirlEntity.class, player.getBoundingBox().inflate(16)).stream()
            .min(java.util.Comparator.comparingDouble(g -> g.distanceToSqr(player))).orElse(null);
         if (girl == null) {
            return "no girl";
         }

         var bot = com.goonercraft.genderfluid.SteveBot.bot();
         if (bot == null) {
            bot = com.goonercraft.genderfluid.SteveBot.spawn(player);
            com.goonercraft.genderfluid.SteveBot.quiet = true;
         }

         if (arg.startsWith("joinbot partner ")) {   // `joinbot partner <file>`: the bot is her partner in that scene (for him to join)
            girl.setInteractionPlayerUUID(bot.getUUID());
            girl.getEntityData().set(com.goonercraft.entity.BaseGirlEntity.OUTFIT_INDEX, 0);
            return "started " + girl.scenes().start(arg.substring("joinbot partner ".length()).trim()) + " with the bot";
         }

         if (arg.endsWith("leave")) {
            com.goonercraft.entity.JoinScenes.leave(bot, girl);
            return "left; joiner " + com.goonercraft.entity.JoinScenes.joiner(girl);
         }

         String why = com.goonercraft.entity.JoinScenes.refusal(girl, bot);
         if (why != null) {
            return "refused: " + why + " (action " + girl.getCurrentAction() + ", partner " + girl.getInteractionPlayerUUID() + ")";
         }

         if (arg.endsWith("now")) {
            com.goonercraft.entity.JoinScenes.accept(girl, bot);
         } else {
            com.goonercraft.entity.JoinScenes.request(bot, girl);
         }
         return "joiner " + com.goonercraft.entity.JoinScenes.joiner(girl);
      }

      if (arg.startsWith("stevebot")) {   // `stevebot [x y z yaw]`: the Steve bot (a fake player) next to him, or at a place
         var bot = com.goonercraft.genderfluid.SteveBot.bot();
         if (bot == null) {
            bot = com.goonercraft.genderfluid.SteveBot.spawn(player);
         }

         String[] parts = arg.split(" ");
         if (parts.length > 4) {
            bot.snapTo(Double.parseDouble(parts[1]), Double.parseDouble(parts[2]), Double.parseDouble(parts[3]), Float.parseFloat(parts[4]), 0.0F);
            bot.setYHeadRot(Float.parseFloat(parts[4]));
            bot.setYBodyRot(Float.parseFloat(parts[4]));
         }

         return "bot at " + bot.position();
      }

      if (arg.equals("galathfound")) {   // his dead Galath counted as lost no more: her horn calls again
         com.goonercraft.save.GalathOwnersData.clearLost(player.getUUID());
         return "horn works again";
      }

      if (arg.equals("discardnear")) {   // removes every girl within 8 blocks of him (a stuck scene partner), then frees him
         var level = (net.minecraft.server.level.ServerLevel)player.level();
         int n = 0;
         for (var girl : level.getEntitiesOfClass(com.goonercraft.entity.BaseGirlEntity.class, player.getBoundingBox().inflate(8))) {
            girl.discard();
            n++;
         }
         return "discarded " + n;
      }

      if (arg.equals("galathbeaten")) {   // the nearest wild Galath lies beaten (a right click corrupts her)
         var list = player.level().getEntitiesOfClass(com.goonercraft.entity.GalathEntity.class, player.getBoundingBox().inflate(40), g -> !g.hasMaster());
         if (list.isEmpty()) {
            return "no wild galath";
         }

         var galath = list.get(0);
         try {
            for (String flag : new String[]{"KNOCKED_DOWN", "DEFEATED"}) {
               var f = com.goonercraft.entity.GalathEntity.class.getDeclaredField(flag);
               f.setAccessible(true);
               @SuppressWarnings("unchecked")
               var key = (net.minecraft.network.syncher.EntityDataAccessor<Boolean>)f.get(null);
               galath.getEntityData().set(key, true);
            }
         } catch (ReflectiveOperationException e) {
            return "failed " + e;
         }

         galath.setCurrentAction(com.goonercraft.entity.Action.KNOCK_OUT_GROUND);
         return "beaten";
      }

      if (arg.equals("amaclear")) {   // every loaded Amalyth and Galath gone (she ignores /kill), left over from tests
         int n = 0;
         for (var e : java.util.List.copyOf(com.google.common.collect.Lists.newArrayList(((net.minecraft.server.level.ServerLevel)player.level()).getAllEntities()))) {
            if (e instanceof com.goonercraft.entity.AmalythEntity || e instanceof com.goonercraft.entity.GalathEntity) {
               e.discard();
               n++;
            }
         }
         return "cleared " + n;
      }

      if (arg.equals("amaforget")) {   // he has never bound an Amalyth (the crystal in creative)
         try {
            var m = com.goonercraft.entity.AmalythSummons.class.getDeclaredMethod("data", net.minecraft.server.level.ServerPlayer.class);
            m.setAccessible(true);
            Object data = m.invoke(null, player);
            var f = data.getClass().getDeclaredField("records");
            f.setAccessible(true);
            ((java.util.Map<?, ?>)f.get(data)).remove(player.getUUID());
            return "forgotten";
         } catch (ReflectiveOperationException e) {
            return "failed " + e;
         }
      }

      if (arg.equals("amako") || arg.equals("amabind")) {   // the nearest Amalyth knocked out (amako), or binding him now (amabind)
         var level = (net.minecraft.server.level.ServerLevel)player.level();
         var ama = level.getEntitiesOfClass(com.goonercraft.entity.AmalythEntity.class, player.getBoundingBox().inflate(64)).stream()
            .min(java.util.Comparator.comparingDouble(g -> g.distanceToSqr(player))).orElse(null);
         if (ama == null || !(player instanceof net.minecraft.server.level.ServerPlayer serverPlayer)) {
            return "no amalyth";
         }

         if (arg.equals("amako")) {
            ama.knockOut();
            return "knocked out " + ama.getCurrentAction();
         }

         ama.startBinding(serverPlayer);
         return "binding " + ama.getCurrentAction();
      }

      if (arg.startsWith("amascene ")) {   // `amascene <scene>`: the nearest Amalyth asked for her scene as her menu asks (him as partner)
         var ama = player.level().getEntitiesOfClass(com.goonercraft.entity.AmalythEntity.class, player.getBoundingBox().inflate(64)).stream()
            .min(java.util.Comparator.comparingDouble(g -> g.distanceToSqr(player))).orElse(null);
         if (ama == null) {
            return "no amalyth";
         }

         com.goonercraft.networking.ChangeDataParameterPacket.apply(ama, "playerSheHasSexWith", player.getUUID().toString());
         com.goonercraft.networking.ChangeDataParameterPacket.apply(ama, "animationFollowUp", "goonercraft:amalyth/" + arg.substring(9).trim());
         return "asked " + arg.substring(9).trim();
      }

      if (arg.equals("amaown") || arg.equals("amadismiss") || arg.startsWith("amaride ")) {   // amadismiss: back into his crystal   // the nearest Amalyth bound to him (amaown); a ridden request as her rider sends it (`amaride #ride`, `#mile`)
         var level = (net.minecraft.server.level.ServerLevel)player.level();
         var ama = level.getEntitiesOfClass(com.goonercraft.entity.AmalythEntity.class, player.getBoundingBox().inflate(64)).stream()
            .min(java.util.Comparator.comparingDouble(g -> g.distanceToSqr(player))).orElse(null);
         if (ama == null || !(player instanceof net.minecraft.server.level.ServerPlayer serverPlayer)) {
            return "no amalyth";
         }

         if (arg.equals("amaown")) {
            ama.bind(level, player.getUUID());
            return "bound";
         }

         if (arg.equals("amadismiss")) {
            return "dismiss " + com.goonercraft.entity.AmalythSummons.dismiss(serverPlayer, ama);
         }

         try {
            var m = com.goonercraft.entity.AmalythEntity.class.getDeclaredMethod("rideRequest", net.minecraft.server.level.ServerLevel.class,
               net.minecraft.server.level.ServerPlayer.class, String.class);
            m.setAccessible(true);
            m.invoke(ama, level, serverPlayer, arg.substring(8).trim());
            return "ride " + arg.substring(8).trim() + " -> " + ama.getCurrentAction() + " y " + (int)ama.getY();
         } catch (ReflectiveOperationException e) {
            return "amaride failed " + e;
         }
      }

      if (arg.startsWith("cast ")) {   // `cast <move>`: the nearest Amalyth casts that move at him (trailer shots)
         var level = (net.minecraft.server.level.ServerLevel)player.level();
         var list = level.getEntitiesOfClass(com.goonercraft.entity.AmalythEntity.class, player.getBoundingBox().inflate(64));
         if (list.isEmpty()) {
            return "no amalyth";
         }
         list.get(0).testNoPounce = true;   // her own follow-up pounce catches him into a scene: not in the trailer
         list.get(0).castForTest(arg.substring(5).trim(), player);
         return "cast " + arg.substring(5).trim();
      }

      if (arg.equals("gstate")) {   // the nearest Galath on the server: action, flight move, knocked, ground, gravity, motion
         var list = player.level().getEntitiesOfClass(com.goonercraft.entity.GalathEntity.class, player.getBoundingBox().inflate(60));
         if (list.isEmpty()) {
            return "no galath";
         }
         var g = list.get(0);
         return String.format(java.util.Locale.ROOT, "%s fl=%s ko=%s ground=%s nograv=%s nophys=%s y=%.2f vy=%.2f partner=%s anch=%s", g.getCurrentAction(), g.flightAction,
            g.getEntityData().get(com.goonercraft.entity.GalathEntity.KNOCKED_DOWN), g.onGround(), g.isNoGravity(), g.noPhysics, g.getY(), g.getDeltaMovement().y, g.getInteractionPlayerUUID(), g.isAnchored());
      }

      if (arg.equals("galathknock")) {   // the nearest wild Galath is knocked out (flung away from him)
         var list = player.level().getEntitiesOfClass(com.goonercraft.entity.GalathEntity.class, player.getBoundingBox().inflate(40), g -> !g.hasMaster());
         if (list.isEmpty()) {
            return "no wild galath";
         }
         list.get(0).setFlightVelocity(player.position());
         return "knocked " + list.get(0).getId();
      }

      if (arg.equals("hornher")) {   // his horn used on his Galath: she goes back into it
         var list = player.level().getEntitiesOfClass(com.goonercraft.entity.GalathEntity.class, player.getBoundingBox().inflate(40), g -> player.getUUID().equals(g.getMasterUUID()));
         if (list.isEmpty()) {
            return "no galath of his";
         }
         com.goonercraft.item.GalathCoinItem.sendBack(list.get(0));
         return "sent back " + list.get(0).getId();
      }

      if (arg.equals("galathcharge")) {   // the nearest wild Galath targets him and starts her charge (her leech catch)
         var list = player.level().getEntitiesOfClass(com.goonercraft.entity.GalathEntity.class, player.getBoundingBox().inflate(40), g -> !g.hasMaster());
         if (list.isEmpty()) {
            return "no wild galath";
         }
         var galath = list.get(0);
         galath.setTargetEntity(player);
         if (galath.flightAction != null) {
            galath.flightAction.updateFlight(galath);
         }
         galath.flightAction = com.goonercraft.entity.GalathFlightData.RAPE;
         galath.flightAction.executeStart(galath);
         return "charging " + galath.getId();
      }

      if (arg.equals("givemang")) {   // the nearest Galath of his gets her Manglelie on her head (as her horn brings her back)
         var list = player.level().getEntitiesOfClass(com.goonercraft.entity.GalathEntity.class, player.getBoundingBox().inflate(40), g -> player.getUUID().equals(g.getMasterUUID()));
         if (list.isEmpty()) {
            return "no galath of his";
         }
         com.goonercraft.save.GalathOwnersData.markAsManglelieOwned(list.get(0).getGirlId());
         return "manglelie " + list.get(0).canStartPussyLicking();
      }

      if (arg.equals("serverclick")) {   // `serverclick`: the server side of his right click on the nearest girl
         var list = player.level().getEntitiesOfClass(com.goonercraft.entity.BaseGirlEntity.class, player.getBoundingBox().inflate(8));
         if (list.isEmpty()) {
            return "no girl";
         }
         list.sort(java.util.Comparator.comparingDouble(g -> g.distanceToSqr(player)));
         return "clicked " + list.get(0).getName().getString() + " " + list.get(0).processInteract(player, net.minecraft.world.InteractionHand.MAIN_HAND);
      }

      if (arg.equals("testsite")) {   // `testsite`: a pen per girl in a row east of him (a test site to try every girl)
         var level = (net.minecraft.server.level.ServerLevel)player.level();
         java.util.function.Consumer<String> run = cmd -> server.getCommands().performPrefixedCommand(
            server.createCommandSourceStack().withSuppressedOutput().withLevel(level), cmd);
         int x0 = player.getBlockX() - 3, y = player.getBlockY(), z0 = player.getBlockZ() + 4;
         ((net.minecraft.server.level.ServerPlayer)player).setGameMode(net.minecraft.world.level.GameType.CREATIVE);
         for (String rule : new String[]{"advance_time false", "advance_weather false", "spawn_mobs false", "doDaylightCycle false", "doWeatherCycle false", "doMobSpawning false"}) {
            run.accept("gamerule " + rule);
         }
         run.accept("time set noon");
         run.accept("weather clear");
         run.accept("difficulty easy");
         // girls survive /kill (their death handlers): gone for good, and his old Galath unbound
         for (var old : level.getEntitiesOfClass(com.goonercraft.entity.BaseGirlEntity.class, player.getBoundingBox().inflate(300))) {
            old.discard();
         }
         run.accept("kill @e[type=!player,distance=..200]");   // the rest (after: a killed Galath of his marked her horn lost)
         com.goonercraft.save.GalathOwnersData.removeOwner(player.getUUID());
         com.goonercraft.save.GalathOwnersData.clearLost(player.getUUID());   // her horn works again
         StringBuilder made = new StringBuilder();
         int pen = 0;
         for (var type : com.goonercraft.girl.GirlTypes.all()) {
            int x = x0 + pen * 8;
            // floor, glass walls three high, a gate in the front wall, a lantern, her name on a sign in front
            run.accept(String.format("fill %d %d %d %d %d %d minecraft:smooth_stone", x, y - 1, z0, x + 6, y - 1, z0 + 6));
            run.accept(String.format("fill %d %d %d %d %d %d minecraft:glass hollow", x, y, z0, x + 6, y + 2, z0 + 6));
            run.accept(String.format("fill %d %d %d %d %d %d minecraft:air", x + 1, y, z0 + 1, x + 5, y + 2, z0 + 5));
            run.accept(String.format("fill %d %d %d %d %d %d minecraft:air", x + 3, y + 1, z0, x + 3, y + 2, z0));
            run.accept(String.format("setblock %d %d %d minecraft:oak_fence_gate[facing=south]", x + 3, y, z0));
            run.accept(String.format("setblock %d %d %d minecraft:glass", x + 3, y + 2, z0));
            run.accept(String.format("setblock %d %d %d minecraft:oak_sign[rotation=8]{front_text:{messages:[\"%s\",\"\",\"\",\"\"]}}",
               x + 2, y, z0 - 1, type.id));
            var at = net.minecraft.core.BlockPos.containing(x + 3.5, y, z0 + 4.5);
            Object girl;
            if (type == com.goonercraft.girl.GirlTypes.ALLIE) {   // she only exists while called from her lamp
               player.getInventory().add(new net.minecraft.world.item.ItemStack(com.goonercraft.item.AlliesLampItem.ALLIES_LAMP));
               run.accept(String.format("setblock %d %d %d minecraft:oak_sign[rotation=8]{front_text:{messages:[\"allie\",\"use her lamp\",\"in here\",\"\"]}}", x + 2, y, z0 - 1));
               girl = "lamp";
            } else if (type == com.goonercraft.girl.GirlTypes.GALATH) {
               // his own Galath (a wild one is her boss fight) through her horn: summoned here she comes with her
               // Manglelie (a Galath out further than 60 blocks from him goes back into her horn on her own)
               com.goonercraft.save.GalathOwnersData.markManglelieOwnedBy(player.getUUID());
               player.getInventory().add(new net.minecraft.world.item.ItemStack(com.goonercraft.item.GalathCoinItem.GALATH_COIN));
               run.accept(String.format("setblock %d %d %d minecraft:oak_sign[rotation=8]{front_text:{messages:[\"galath\",\"use her horn\",\"in here\",\"\"]}}", x + 2, y, z0 - 1));
               girl = "horn";
            } else {
               var spawned = type.get().spawn(level, at, net.minecraft.world.entity.EntitySpawnReason.COMMAND);
               if (spawned instanceof com.goonercraft.entity.AmalythEntity amalyth) {   // his, not her boss fight
                  amalyth.bind(level, player.getUUID());
               }
               if (spawned != null) {
                  spawned.setYRot(180.0F);
                  spawned.setPersistenceRequired();
               }
               girl = spawned;
            }
            made.append(type.id).append(girl == null ? "(failed) " : " ");
            pen++;
         }
         // the walkway in front of the pens, lit
         run.accept(String.format("fill %d %d %d %d %d %d minecraft:polished_andesite", x0 - 2, y - 1, z0 - 3, x0 + pen * 8, y - 1, z0 - 1));
         for (int i = 0; i <= pen; i++) {
            run.accept(String.format("setblock %d %d %d minecraft:lantern", x0 + i * 8 - 1, y, z0 - 3));
         }
         return "site: " + made;
      }

      if (arg.equals("busygalath")) {   // a new Galath of his called mid masturbation (her horn's one in ten)
         var level = (net.minecraft.server.level.ServerLevel)player.level();
         var girl = new com.goonercraft.entity.GalathEntity(level, player, player.position(), false);
         girl.snapTo(player.getX(), player.getY(), player.getZ() - 2.5, 0.0F, 0.0F);
         girl.setYawRotation(player.getYRot() + 180.0F);
         girl.setCurrentAction(com.goonercraft.entity.Action.MASTERBATE);
         level.addFreshEntity(girl);
         com.goonercraft.save.GalathOwnersData.setOwnerShip(player.getUUID(), girl.getGirlId());
         return "galath " + girl.getId();
      }

      if (arg.equals("ridegalath")) {   // a new Galath of his in front of him; the client then asks to ride her (`probe rideher`)
         var level = (net.minecraft.server.level.ServerLevel)player.level();
         var girl = new com.goonercraft.entity.GalathEntity(level, player, player.position(), false);
         girl.snapTo(player.getX(), player.getY(), player.getZ() - 3.0, 0.0F, 0.0F);
         level.addFreshEntity(girl);
         com.goonercraft.save.GalathOwnersData.setOwnerShip(player.getUUID(), girl.getGirlId());
         return "galath " + girl.getId();
      }

      if (arg.equals("rideamalyth")) {   // the nearest Amalyth bound to him (no crystal hand-over), then he rides her
         var level = (net.minecraft.server.level.ServerLevel)player.level();
         var list = level.getEntitiesOfClass(com.goonercraft.entity.AmalythEntity.class, player.getBoundingBox().inflate(32));
         if (list.isEmpty()) {
            return "no amalyth";
         }
         var amalyth = list.get(0);
         amalyth.bind(level, player.getUUID());
         try {
            var ride = com.goonercraft.entity.AmalythEntity.class.getDeclaredMethod("rideRequest", net.minecraft.server.level.ServerLevel.class,
               net.minecraft.server.level.ServerPlayer.class, String.class);
            ride.setAccessible(true);
            ride.invoke(amalyth, level, player, "#ride");
         } catch (ReflectiveOperationException e) {
            return e.toString();
         }
         return "riding " + amalyth.getName().getString() + " " + player.isPassenger();
      }

      if (arg.startsWith("ridemove ")) {   // `ridemove #breath|#blink|boost`: a ridden move of the Amalyth he rides
         if (!(player.getVehicle() instanceof com.goonercraft.entity.AmalythEntity amalyth)) {
            return "not riding";
         }
         var level = (net.minecraft.server.level.ServerLevel)player.level();
         String move = arg.substring(9).trim();
         try {
            var ride = com.goonercraft.entity.AmalythEntity.class.getDeclaredMethod("rideRequest", net.minecraft.server.level.ServerLevel.class,
               net.minecraft.server.level.ServerPlayer.class, String.class);
            ride.setAccessible(true);
            ride.invoke(amalyth, level, player, move);
         } catch (ReflectiveOperationException e) {
            return e.toString();
         }
         return "move " + move;
      }

      if (arg.equals("pregstate")) {   // `pregstate`: pregnancy of every girl within 16 blocks
         StringBuilder out = new StringBuilder();
         for (var g : player.level().getEntitiesOfClass(com.goonercraft.entity.BaseGirlEntity.class, player.getBoundingBox().inflate(16))) {
            out.append(g.getName().getString()).append("[").append(g.getEntityData().get(com.goonercraft.entity.BaseGirlEntity.PREGNANCY)).append("] ").append(g.getCurrentAction()).append("; ");
         }
         return out.toString();
      }

      if (arg.equals("wakeup")) {   // `wakeup`: gets up as the night ends
         player.stopSleepInBed(false, true);
         return "woke " + player.position();
      }

      if (arg.equals("morningnext")) {   // `morningnext`: his next sleep brings her morning visit (no 1 in 5 roll)
         com.goonercraft.entity.GalathEvents.MORNING_FORCE.add(player.getUUID());
         return "morning armed";
      }

      if (arg.startsWith("pregnant ")) {   // `pregnant <ticks to birth>|off`: the nearest girl pregnant by him (trailer shots)
         var level = (net.minecraft.server.level.ServerLevel)player.level();
         var girls = level.getEntitiesOfClass(com.goonercraft.entity.BaseGirlEntity.class, player.getBoundingBox().inflate(16),
            g -> !(g instanceof com.goonercraft.entity.SelfEntity));
         if (girls.isEmpty()) {
            return "no girl";
         }
         girls.sort(java.util.Comparator.comparingDouble(g -> g.distanceToSqr(player)));
         String left = arg.substring(9).trim();
         girls.get(0).getEntityData().set(com.goonercraft.entity.BaseGirlEntity.PREGNANCY, left.equals("off") ? ""
            : (level.getGameTime() - com.goonercraft.entity.Pregnancy.TERM + Long.parseLong(left)) + "|" + player.getUUID());
         return "pregnancy " + girls.get(0).getName().getString() + " " + left;
      }

      if (arg.startsWith("faceall ")) {   // `faceall <yaw>`: every girl within 40 blocks turned that way (line-ups)
         float yaw = Float.parseFloat(arg.substring(8).trim());
         var level = (net.minecraft.server.level.ServerLevel)player.level();
         int n = 0;
         for (var girl : level.getEntitiesOfClass(com.goonercraft.entity.BaseGirlEntity.class, player.getBoundingBox().inflate(40))) {
            girl.setYawRotation(yaw);
            girl.setYRot(yaw);
            girl.setYBodyRot(yaw);
            girl.setYHeadRot(yaw);
            n++;
         }
         return "turned " + n;
      }

      if (arg.startsWith("prefer")) {   // `prefer <scene part>|none`: the scene a wild girl picks when she catches him
         String part = arg.substring(6).trim();
         com.goonercraft.entity.GirlScenes.preferred = part.isEmpty() || part.equals("none") ? null : part;
         return "preferred " + com.goonercraft.entity.GirlScenes.preferred;
      }

      if (arg.equals("house")) {   // Jenny's intro house (and Jenny) beside him, like a new world's start
         com.goonercraft.story.Story.placeIntroHouse((net.minecraft.server.level.ServerLevel)player.level(), player);
         return "house placed";
      }

      if (arg.startsWith("stage")) {   // `stage <fire|ice|rainbow|plain|none>`: the nearest girl devoted, her garter full, him wearing that condom
         var level = (net.minecraft.server.level.ServerLevel)player.level();
         var girls = level.getEntitiesOfClass(com.goonercraft.entity.BaseGirlEntity.class, player.getBoundingBox().inflate(16),
            g -> !(g instanceof com.goonercraft.entity.SelfEntity));
         String kind = arg.length() > 6 ? arg.substring(6).trim() : "none";
         com.goonercraft.item.DickSlot.wear(player, kind.equals("none") ? net.minecraft.world.item.ItemStack.EMPTY
            : com.goonercraft.item.CondomItem.withFills(0, (kind.equals("plain") ? "" : kind) + "|-1"));
         if (girls.isEmpty()) {
            return "no girl, condom " + kind;
         }
         girls.sort(java.util.Comparator.comparingDouble(g -> g.distanceToSqr(player)));
         var base = girls.get(0);
         com.goonercraft.entity.GirlScenes.unlockAllForTests = true;   // every scene of hers in the menu
         base.grantFreeService();   // no PAYMENT step
         com.goonercraft.dialogue.Kinds.putOriginals(java.util.Map.of(base.sceneFolder(), base.getUUID()), false);   // the original
         base.getEntityData().set(com.goonercraft.entity.BaseGirlEntity.GENES, "");   // her base look, no rolled genes
         if (base instanceof com.goonercraft.entity.AbstractGirlNpcEntity girl) {
            girl.getEntityData().set(com.goonercraft.entity.BaseGirlEntity.SKIN, "");   // her own look, no skin pack
            com.goonercraft.dialogue.Dialogue.openGates(player, girl);
            com.goonercraft.progress.Bond.add(player, girl, com.goonercraft.progress.Bond.THRESHOLDS[com.goonercraft.progress.Bond.MAX] - com.goonercraft.progress.Bond.points(player, girl));
            for (String action : new String[]{"strip", "followme", "setnewhome", "garter"}) {
               com.goonercraft.progress.Bond.open(player, girl, action);
            }
            String[] looks = {"fire|-1", "ice|-1", "rainbow|-1"};
            for (int i = 0; i < com.goonercraft.entity.AbstractGirlNpcEntity.TROPHY_COUNT; i++) {
               girl.inventory.setStackInSlot(com.goonercraft.entity.AbstractGirlNpcEntity.TROPHY_FIRST + i, com.goonercraft.item.CondomItem.withFills(4, looks[i]));
            }
            try {
               var sync = com.goonercraft.entity.AbstractGirlNpcEntity.class.getDeclaredMethod("syncTrophies");
               sync.setAccessible(true);
               sync.invoke(girl);
            } catch (ReflectiveOperationException ignored) {
            }
         }
         return "staged " + base.getName().getString() + " condom " + kind;
      }

      if (arg.startsWith("girl ")) {   // `girl jenny` turns him into her, `girl none` back
         String type = arg.substring(5).trim();
         GenderFluid.turn(player, type.equals("none") ? null : type);
         return "turning into " + type;
      }

      if (arg.equals("tribes")) {   // kobold tribes as the saved data has them (phase 8 check)
         var tribes = com.goonercraft.util.KoboldManager.class;
         try {
            for (var field : tribes.getDeclaredFields()) {
               if (java.lang.reflect.Modifier.isStatic(field.getModifiers()) && java.util.Map.class.isAssignableFrom(field.getType())) {
                  field.setAccessible(true);
                  var map = (java.util.Map<?, ?>)field.get(null);
                  if (map != null && !map.isEmpty()) {
                     return field.getName() + " size=" + map.size();
                  }
               }
            }
         } catch (ReflectiveOperationException exception) {
            return exception.toString();
         }

         return "no tribe map with entries";
      }

      if (arg.equals("census")) {   // the mod's entities in loaded chunks and the mod's items the player holds (rename check)
         java.util.TreeMap<String, Integer> counts = new java.util.TreeMap<>();
         for (var level : server.getAllLevels()) {
            for (var entity : level.getAllEntities()) {
               var id = net.minecraft.world.entity.EntityType.getKey(entity.getType());
               if (!id.getNamespace().equals("minecraft")) {
                  counts.merge("entity " + id.getPath(), 1, Integer::sum);
               }
            }
         }

         var inventory = player.getInventory();
         for (int i = 0; i < inventory.getContainerSize(); i++) {
            var stack = inventory.getItem(i);
            var id = net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(stack.getItem());
            if (!stack.isEmpty() && !id.getNamespace().equals("minecraft")) {
               counts.merge("item " + id.getPath(), stack.getCount(), Integer::sum);
            }
         }

         return counts.toString();
      }

      if (arg.equals("ellie")) {   // her hug path state: action, position, the sit pose she walks to, the timers
         var all = player.level().getEntitiesOfClass(com.goonercraft.entity.EllieEntity.class, player.getBoundingBox().inflate(40));
         if (all.isEmpty()) {
            return "no ellie";
         }

         var ellie = all.get(0);
         try {
            var pose = com.goonercraft.entity.EllieEntity.class.getDeclaredField("sitPose");
            pose.setAccessible(true);
            Object[] sit = (Object[])pose.get(ellie);
            var active = com.goonercraft.entity.EllieEntity.class.getDeclaredField("sitUpActive");
            active.setAccessible(true);
            return ellie.getCurrentAction() + " at " + ellie.position() + " sitPose=" + (sit == null ? "null" : sit[0]) + " sitUpActive="
               + active.get(ellie) + " nav=" + ellie.getNavigation().isDone();
         } catch (ReflectiveOperationException exception) {
            return exception.toString();
         }
      }

      if (arg.startsWith("room ")) {   // `room <scene>`: the nearest villager woman's room verdict for that scene of hers
         var women = player.level().getEntitiesOfClass(com.goonercraft.entity.VillagerWomanEntity.class, player.getBoundingBox().inflate(30));
         if (women.isEmpty()) {
            return "no villager woman near";
         }

         var woman = women.get(0);
         var scene = woman.scenes().named(arg.substring(5).trim());
         return scene == null ? "no scene " + arg.substring(5) : "room problem: " + woman.roomProblem(scene, player) + " at " + woman.blockPosition() + " bed=" + scene.bed;
      }

      if (arg.equals("save")) {   // save-all is a dedicated server command only
         server.saveEverything(true, true, true);
         return "saved";
      }

      if (arg.equals("strip")) {
         GenderFluid.strip(player);
         return "stripped / dressed";
      }

      return "server probe: arg=" + arg + " players=" + server.getPlayerCount();
   }
}
