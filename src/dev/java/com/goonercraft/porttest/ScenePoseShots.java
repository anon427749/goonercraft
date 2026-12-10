package com.goonercraft.porttest;

import com.goonercraft.Main;
import com.goonercraft.entity.BaseGirlEntity;
import com.goonercraft.entity.DataSceneGirlEntity;
import com.goonercraft.scene.SceneDefinition;
import com.goonercraft.scene.SceneDefinitions;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Locale;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/// Dev-only pose check of a girl's scenes (`/portshots poses <girl> [only=<text>]`, `tools/run_client.ps1 -Shots
/// "poses enderwoman"`): every step of every scene file of hers (only those whose id contains `only=`), played on a
/// lone girl (AI off, nude, the area around her cleared of other mobs) without a partner - the stand-in in her model is
/// drawn, so its alignment with her body, her clipping into the ground and the jiggle on her proportions can be
/// judged without the scene test's camera. Jenny's and the enderwoman's doggy scenes get the bed their bed walk
/// leads to. Per step, ~1.5 s into it, three shots from fixed spots around her:
/// `portshot_pose_<girl>_<scene>_<step>_<side|side2|front>.png` (HUD hidden). Her own code's walk-up (a bed walk) is
/// not part of it: the steps start where she stands.
final class ScenePoseShots {
   private static final String TAG = "PORTSHOT pose";
   /// (name, angle around her in degrees from her front, distance in blocks)
   private static final Object[][] VIEWS = {{"side", 90.0, 3.0}, {"side2", 270.0, 3.0}, {"front", 25.0, 3.4}};
   private static final int SETTLE = 30;
   private static final int VIEW_TICKS = 8;

   private record Shot(SceneDefinition scene, SceneDefinition.Step step) {
   }

   private final Vec3 home;
   private final String girl;
   private final Deque<Shot> queue = new ArrayDeque<>();
   private Shot current;
   private int ticks;
   private int view;
   private volatile int girlId = -1;

   /// `clip`: instead of three stills per step, a frame every 2 ticks (10 fps) from one front-left spot for the step's
   /// whole animation length (one loop of a looping step), so the scene can be strung into a GIF from its start:
   /// `portshot_clip_<girl>_<scene>_<NN>_<step>_<FFF>.png`.
   private final boolean clip;
   private final java.util.Map<String, Float> lengths = new java.util.HashMap<>();
   private int stepIndex;
   private int frames;

   ScenePoseShots(Vec3 home, String girl, String only) {
      this(home, girl, only, false);
   }

   ScenePoseShots(Vec3 home, String girl, String only, boolean clip) {
      this.home = home;
      this.girl = girl;
      this.clip = clip;
      // only=a,b: exactly those scenes (only=missionary would also take missionary_deep and missionary_bed)
      java.util.List<String> exact = only.contains(",") || clip ? java.util.Arrays.asList(only.split(",")) : null;
      for (SceneDefinition scene : SceneDefinitions.forGirl(girl)) {
         String name = scene.id.getPath().substring(girl.length() + 1);
         if (only.isEmpty() || (exact != null ? exact.contains(name) : scene.id.toString().contains(only))) {
            for (SceneDefinition.Step step : scene.steps.values()) {
               this.queue.add(new Shot(scene, step));
            }
         }
      }

      Main.LOGGER.info(TAG + " girl=" + girl + " steps=" + this.queue.size());
   }

   /// One client tick; true when every step is shot.
   boolean tick(Minecraft mc) {
      if (this.current == null) {
         this.current = this.queue.poll();
         if (this.current == null) {
            this.server(this::discard);
            if (mc.gui.hud.isHidden()) {
               mc.gui.hud.toggle();
            }

            Main.LOGGER.info(TAG + " done");
            return true;
         }

         this.ticks = 0;
         this.view = 0;
         boolean sameScene = this.clip && this.current.scene() == this.lastScene && this.girlId >= 0;
         if (sameScene) {   // a clip keeps one girl through the scene (a fresh one rolls a new look every step)
            SceneDefinition.Step step = this.current.step();
            int id = this.girlId;
            this.server(level -> {
               if (level.getEntity(id) instanceof BaseGirlEntity girl) {
                  girl.setCurrentAction(step.action);
               }
            });
         } else {
            this.spawn(mc);
         }

         if (this.clip) {
            this.stepIndex = sameScene ? this.stepIndex + 1 : 0;
            this.lastScene = this.current.scene();
            this.frames = Math.max(10, Math.min(90, (int)Math.ceil(this.length(mc, this.current.step().animation) * 10.0F)));
         }

         return false;
      }

      this.ticks++;
      if (this.clip) {
         return this.clipTick(mc);
      }

      if (this.ticks < SETTLE) {
         return false;
      }

      int t = this.ticks - SETTLE;
      if (t % VIEW_TICKS == 0) {
         this.place(mc);
      } else if (t % VIEW_TICKS == VIEW_TICKS - 1) {
         String scene = this.current.scene().id.getPath().substring(this.girl.length() + 1);
         String file = String.format(Locale.ROOT, "portshot_pose_%s_%s_%s_%s.png", this.girl, scene, this.current.step().name, VIEWS[this.view][0]);
         Screenshot.grab(mc.gameDirectory, file, mc.gameRenderer.mainRenderTarget(), 1, message -> {
         });
         if (++this.view >= VIEWS.length) {
            this.current = null;
         }
      }

      return false;
   }

   private SceneDefinition lastScene;

   private boolean clipTick(Minecraft mc) {
      if (this.ticks == 1) {
         this.view = 0;
         this.place(mc, 62.0, 4.4, 0.7, 0.95);   // both standing heads in frame
         this.command("item replace entity @p armor.head with carved_pumpkin");   // or the enderwoman's stare rule makes her blink away
      }

      int t = this.ticks - (this.stepIndex == 0 ? 8 : 3);   // her step starts a few ticks after the spawn / the switch
      if (t >= 0 && t % 2 == 0) {
         int frame = t / 2;
         String scene = this.current.scene().id.getPath().substring(this.girl.length() + 1);
         String file = String.format(Locale.ROOT, "portshot_clip_%s_%s_%02d_%s_%03d.png", this.girl, scene, this.stepIndex, this.current.step().name, frame);
         Screenshot.grab(mc.gameDirectory, file, mc.gameRenderer.mainRenderTarget(), 1, message -> {
         });
         if (frame + 1 >= this.frames) {
            Main.LOGGER.info(TAG + " clip " + scene + " " + this.current.step().name + " frames=" + this.frames);
            this.current = null;
         }
      }

      return false;
   }

   /// Seconds of a GeckoLib animation (read once from every animation file of the mod); 3 when unknown.
   private float length(Minecraft mc, String animation) {
      if (this.lengths.isEmpty()) {
         mc.getResourceManager().listResources("geckolib/animations", id -> id.getPath().endsWith(".json")).forEach((id, resource) -> {
            try (java.io.Reader reader = resource.openAsReader()) {
               com.google.gson.JsonObject root = com.google.gson.JsonParser.parseReader(reader).getAsJsonObject();
               if (root.has("animations")) {
                  for (var entry : root.getAsJsonObject("animations").entrySet()) {
                     com.google.gson.JsonObject anim = entry.getValue().getAsJsonObject();
                     if (anim.has("animation_length")) {
                        this.lengths.put(entry.getKey(), anim.get("animation_length").getAsFloat());
                     }
                  }
               }
            } catch (Exception ignored) {
            }
         });
      }

      return this.lengths.getOrDefault(animation, 3.0F);
   }

   /// A fresh, nude girl at home facing south, playing the step.
   private void spawn(Minecraft mc) {
      Shot shot = this.current;
      Vec3 at = this.home;
      this.server(level -> {
         this.discard(level);
         for (Entity other : level.getEntities((Entity)null, new AABB(at, at).inflate(40.0), e -> !(e instanceof Player))) {
            other.discard();
         }

         // a bed scene (Jenny's doggy and its packs, the enderwoman's): the bed where her bed walk puts her (she
         // stands at its north side facing south, Jenny's first bed side)
         int x = (int)Math.floor(at.x);
         int y = (int)Math.floor(at.y);
         int z = (int)Math.floor(at.z);
         this.command(String.format(Locale.ROOT, "fill %d %d %d %d %d %d air", x - 2, y, z - 4, x + 2, y + 1, z + 3));
         if (this.clip && shot.scene().id.getPath().contains("bed")) {
            this.command(String.format(Locale.ROOT, "fill %d %d %d %d %d %d air", x - 2, y, z - 4, x + 2, y + 1, z + 3));
            // she lies back where she stands (head to the south), her partner on the north side
            this.command(String.format(Locale.ROOT, "setblock %d %d %d minecraft:red_bed[facing=south,part=foot]", x, y, z));
            this.command(String.format(Locale.ROOT, "setblock %d %d %d minecraft:red_bed[facing=south,part=head]", x, y, z + 1));
         } else if (this.bedScene(shot.scene())) {
            this.command(String.format(Locale.ROOT, "setblock %d %d %d minecraft:red_bed[facing=south,part=foot]", x, y, z + 1));
            this.command(String.format(Locale.ROOT, "setblock %d %d %d minecraft:red_bed[facing=south,part=head]", x, y, z + 2));
         }

         EntityType<?> type = BuiltInRegistries.ENTITY_TYPE.getValue(Identifier.fromNamespaceAndPath(Main.MODID, this.girl));
         Entity entity = type == null ? null : type.create(level, EntitySpawnReason.COMMAND);
         if (!(entity instanceof BaseGirlEntity girl)) {
            Main.LOGGER.info(TAG + " girl=" + this.girl + " SPAWN_FAILED");
            return;
         }

         girl.snapTo(at.x, at.y, at.z, 0.0F, 0.0F);
         girl.setYHeadRot(0.0F);
         if (girl instanceof Mob mob) {
            mob.setNoAi(true);
            mob.yBodyRot = 0.0F;
         }

         level.addFreshEntity(girl);
         girl.getEntityData().set(BaseGirlEntity.OUTFIT_INDEX, 0);
         if (girl instanceof DataSceneGirlEntity) {
            girl.getEntityData().set(DataSceneGirlEntity.SCENE, shot.scene().id.toString());
         }

         girl.setSceneVariant(shot.scene().base == null ? "" : shot.scene().id.toString());
         girl.setCurrentAction(shot.step().action);
         this.girlId = girl.getId();
      });
   }

   /// Jenny's doggy and the scenes made from it play on a bed (her and the enderwoman's bed walk).
   private boolean bedScene(SceneDefinition scene) {
      String name = scene.id.getPath().substring(scene.girl.length() + 1);
      return scene.bed || this.girl.equals("jenny") && ("doggy".equals(name) || "doggy".equals(scene.base))
         || name.contains("bed");
   }

   /// The player (first person, HUD hidden) at the view's spot, looking at her middle.
   private void place(Minecraft mc) {
      Object[] spec = VIEWS[this.view];
      this.place(mc, (Double)spec[1], (Double)spec[2], 0.35);
   }

   private void place(Minecraft mc, double degrees, double distance, double rise) {
      this.place(mc, degrees, distance, rise, 0.75);
   }

   private void place(Minecraft mc, double degrees, double distance, double rise, double height) {
      double angle = Math.toRadians(degrees);
      Vec3 target = this.home.add(0.0, height, 0.0);
      Vec3 eye = target.add(Math.sin(angle) * distance, rise, Math.cos(angle) * distance);
      Vec3 look = target.subtract(eye);
      float yaw = (float)Math.toDegrees(Math.atan2(-look.x, look.z));
      float pitch = (float)-Math.toDegrees(Math.atan2(look.y, Math.sqrt(look.x * look.x + look.z * look.z)));
      this.command(String.format(Locale.ROOT, "tp @p %.3f %.3f %.3f %.2f %.2f", eye.x, eye.y - mc.player.getEyeHeight(), eye.z, yaw, pitch));
      mc.options.setCameraType(CameraType.FIRST_PERSON);
      if (!mc.gui.hud.isHidden()) {
         mc.gui.hud.toggle();
      }
   }

   private void discard(ServerLevel level) {
      Entity girl = this.girlId < 0 ? null : level.getEntity(this.girlId);
      if (girl != null) {
         girl.discard();
      }

      this.girlId = -1;
   }

   private void server(java.util.function.Consumer<ServerLevel> task) {
      Minecraft mc = Minecraft.getInstance();
      IntegratedServer server = mc.getSingleplayerServer();
      net.minecraft.resources.ResourceKey<net.minecraft.world.level.Level> dimension = mc.level.dimension();
      server.execute(() -> task.accept(server.getLevel(dimension)));
   }

   private void command(String command) {
      IntegratedServer server = Minecraft.getInstance().getSingleplayerServer();
      server.execute(() -> server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), command));
   }
}
