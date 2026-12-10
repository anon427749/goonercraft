package com.goonercraft.porttest;

import com.goonercraft.entity.BaseGirlEntity;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Locale;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.player.RemotePlayer;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.client.event.RenderFrameEvent;

/// Dev-only trailer camera (promo videos, tools/trailer): smooth camera moves driven by GAME time (ticks + partial
/// tick), so a shot recorded with the world slowed down (`/tick rate 10`) plays back smooth at any speed, and frames
/// recorded with their game time (tools/trailer/assemble.py resamples them to a fixed frame rate).
///
/// Commands (DevProbe, `tools/bridge.sh probe '...'`):
/// - `tcam orbit <target> <yoff> <a0> <a1> <r0> <r1> <h0> <h1> <ticks> [lin]`: around the target from angle a0 to a1
///   (degrees, relative to the girl's facing: 0 = in front of her), radius r0 to r1, height above the aim point h0 to h1
/// - `tcam dolly <target> <yoff> <x0,y0,z0> <x1,y1,z1> <ticks> [lin]`: the eye from one point to another, in the
///   target's frame (x her right, y up, z in front of her; world axes for a point target), looking at the aim point
/// - target: `g` (the nearest girl, followed), `e<id>` (an entity id, followed) or `x,y,z` (a world point)
/// - `tcam off`: the player's own view back
/// - `trec <name> <ticks>`: records every rendered frame (`screenshots/tr_<name>_<n>.png`) and its game time
///   (`trailer/<name>.times`) for that many game ticks; restarts the camera move's clock, so both start together
/// - `winsize <w> <h>`, `fov <deg>`, `hud on|off`
public final class TrailerCam {
   static RemotePlayer camera;
   static String mode;
   static String target;
   static double yoff;
   static double[] a = new double[12];
   static double ticks;
   static boolean linear;
   static double start = Double.NaN;
   static Vec3 fixedTarget;
   static int entityId = -1;
   static float lockedYaw;

   static String recName;
   static double recStart;
   static double recTicks;
   static int recIndex;

   public TrailerCam() {
   }

   static double now(Minecraft mc) {
      return mc.level.getGameTime() + mc.getDeltaTracker().getGameTimeDeltaPartialTick(false);
   }

   public static String command(String arg) {
      Minecraft mc = Minecraft.getInstance();
      String[] p = arg.trim().split("\\s+");
      try {
         switch (p[0]) {
            case "winsize" -> {
               mc.getWindow().setWindowed(Integer.parseInt(p[1]), Integer.parseInt(p[2]));
               return "window " + p[1] + "x" + p[2];
            }
            case "fov" -> {
               mc.options.fov().set(Integer.parseInt(p[1]));
               return "fov " + p[1];
            }
            case "hud" -> {
               boolean hide = p[1].equals("off");
               if (mc.gui.hud.isHidden() != hide) {
                  mc.gui.hud.toggle();
               }
               return "hud hidden " + hide;
            }
            case "trec" -> {
               recName = p[1];
               recTicks = Double.parseDouble(p[2]);
               recStart = now(mc);
               recIndex = 0;
               start = recStart;
               Path times = mc.gameDirectory.toPath().resolve("trailer").resolve(recName + ".times");
               Files.createDirectories(times.getParent());
               Files.writeString(times, "");
               return "recording " + recName;
            }
            case "tcam" -> {
               if (p[1].equals("off")) {
                  mode = null;
                  mc.setCameraEntity(mc.player);
                  return "camera back";
               }
               mode = p[1];
               target = p[2];
               yoff = Double.parseDouble(p[3]);
               entityId = -1;
               fixedTarget = null;
               BaseGirlEntity girl = null;
               if (target.equals("g") || target.startsWith("g:")) {   // `g:<bone>`: aimed at that bone of hers
                  girl = DevProbe.nearestGirl(mc);
                  if (girl == null) {
                     mode = null;
                     return "no girl";
                  }
                  entityId = girl.getId();
               } else if (target.equals("p")) {
                  entityId = mc.player.getId();
               } else if (target.startsWith("e")) {
                  entityId = Integer.parseInt(target.substring(1));
               } else {
                  String[] c = target.split(",");
                  fixedTarget = new Vec3(Double.parseDouble(c[0]), Double.parseDouble(c[1]), Double.parseDouble(c[2]));
               }
               var e = entityId >= 0 ? mc.level.getEntity(entityId) : null;
               lockedYaw = e instanceof net.minecraft.world.entity.LivingEntity le ? le.yBodyRot : e != null ? e.getYRot() : 0.0F;
               if (mode.equals("orbit")) {
                  for (int i = 0; i < 6; i++) {
                     a[i] = Double.parseDouble(p[4 + i]);
                  }
                  ticks = Double.parseDouble(p[10]);
                  linear = p.length > 11 && p[11].equals("lin");
               } else {
                  String[] c0 = p[4].split(","), c1 = p[5].split(",");
                  for (int i = 0; i < 3; i++) {
                     a[i] = Double.parseDouble(c0[i]);
                     a[3 + i] = Double.parseDouble(c1[i]);
                  }
                  ticks = Double.parseDouble(p[6]);
                  linear = p.length > 7 && p[7].equals("lin");
               }
               start = now(mc);
               if (camera == null || camera.level() != mc.level) {
                  camera = new RemotePlayer(mc.level, mc.player.getGameProfile());
               }
               mc.setCameraEntity(camera);
               mc.options.setCameraType(net.minecraft.client.CameraType.FIRST_PERSON);
               place(mc);
               return "tcam " + mode + " on " + (e != null ? e.getName().getString() : target);
            }
            default -> {
               return "unknown " + p[0];
            }
         }
      } catch (Exception ex) {
         return "error " + ex;
      }
   }

   static Vec3 aim(Minecraft mc, float partial) {
      if (fixedTarget != null) {
         return fixedTarget.add(0, yoff, 0);
      }
      var e = mc.level.getEntity(entityId);
      if (e == null) {
         return Vec3.ZERO;
      }
      if (target.startsWith("g:") && e instanceof BaseGirlEntity girl) {
         Vec3 offset = girl.getCachedBoneOffset(target.substring(2));
         if (!Vec3.ZERO.equals(offset)) {
            return e.getPosition(partial).add(offset).add(0, yoff, 0);
         }
      }
      return e.getPosition(partial).add(0, yoff, 0);
   }

   static double ease(double t) {
      t = Math.max(0, Math.min(1, t));
      return linear ? t : 0.5 - 0.5 * Math.cos(Math.PI * t);
   }

   static void place(Minecraft mc) {
      if (mode == null || camera == null || mc.level == null) {
         return;
      }
      float partial = mc.getDeltaTracker().getGameTimeDeltaPartialTick(false);
      double t = ease((now(mc) - start) / Math.max(1, ticks));
      Vec3 aim = aim(mc, partial);
      double yawRad = Math.toRadians(fixedTarget != null ? 0 : lockedYaw);
      Vec3 eye;
      if (mode.equals("orbit")) {
         double ang = Math.toRadians(a[0] + (a[1] - a[0]) * t) + yawRad;
         double r = a[2] + (a[3] - a[2]) * t;
         double h = a[4] + (a[5] - a[4]) * t;
         // angle 0 = in front of her: a girl facing yaw looks along (-sin yaw, cos yaw)
         eye = aim.add(-Math.sin(ang) * r, h, Math.cos(ang) * r);
      } else {
         double x = a[0] + (a[3] - a[0]) * t, y = a[1] + (a[4] - a[1]) * t, z = a[2] + (a[5] - a[2]) * t;
         if (fixedTarget != null) {
            eye = aim.add(x, y, z);
         } else {
            // her frame: z in front of her, x to her right
            double fx = -Math.sin(yawRad), fz = Math.cos(yawRad);
            double rx = -fz, rz = fx;
            eye = aim.add(rx * x + fx * z, y, rz * x + fz * z);
         }
      }
      Vec3 look = aim.subtract(eye);
      float yaw = (float)Math.toDegrees(Math.atan2(-look.x, look.z));
      float pitch = (float)-Math.toDegrees(Math.atan2(look.y, Math.sqrt(look.x * look.x + look.z * look.z)));
      double ey = eye.y - camera.getEyeHeight();
      camera.setPos(eye.x, ey, eye.z);
      camera.xo = camera.xOld = eye.x;
      camera.yo = camera.yOld = ey;
      camera.zo = camera.zOld = eye.z;
      camera.setYRot(yaw);
      camera.yRotO = yaw;
      camera.setXRot(pitch);
      camera.xRotO = pitch;
      camera.setYHeadRot(yaw);
      camera.yHeadRotO = yaw;
   }

   @SubscribeEvent
   public void onFramePre(RenderFrameEvent.Pre event) {
      Minecraft mc = Minecraft.getInstance();
      place(mc);
      if (mode != null) {   // no name plate on the girl the camera looks at
         mc.crosshairPickEntity = null;
         mc.hitResult = null;
      }
   }

   @SubscribeEvent
   public void onFramePost(RenderFrameEvent.Post event) {
      Minecraft mc = Minecraft.getInstance();
      if (recName == null || mc.level == null) {
         return;
      }
      double t = now(mc) - recStart;
      if (t > recTicks) {
         recName = null;
         return;
      }
      String name = recName;
      String file = String.format(Locale.ROOT, "tr_%s_%05d.png", name, recIndex++);
      Screenshot.grab(mc.gameDirectory, file, mc.gameRenderer.mainRenderTarget(), 1, message -> {
      });
      try {
         Files.writeString(mc.gameDirectory.toPath().resolve("trailer").resolve(name + ".times"),
            String.format(Locale.ROOT, "%s %.4f%n", file, t), StandardCharsets.UTF_8, StandardOpenOption.APPEND);
      } catch (IOException ignored) {
      }
   }
}
