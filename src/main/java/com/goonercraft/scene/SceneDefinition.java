package com.goonercraft.scene;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.goonercraft.entity.Action;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.resources.Identifier;

/// One scene of a girl, read from `data/<namespace>/scenes/<girl>/<scene>.json` ([SceneDefinitions]).
///
/// A scene is a set of named steps. Each step plays one animation (looping or not) and is shown to the rest of the
/// game as one [Action] (synced, drives camera / HUD / name tag like every other scene). Steps move on by:
/// - a marker in the animation (`{"goto": "<step>"}` effect),
/// - Shift (`"shift": "<step>"`, e.g. waiting -> start, slow -> fast),
/// - the finish key (`"finish": "<step>"`, e.g. slow/fast -> finish).
///
/// Markers (`sound_effects` keyframes in the animation file) run a list of effects - see [Effect]. Two marker forms
/// work in every scene without a table entry: `face:<name>` (face animation `animation.<group>.face_<name>`) and
/// `say:<key>` (dialogue line, lang key `<dialogue><key>`, once per scene).
///
/// Example (the snow girl's spooning, `data/goonercraft/scenes/snow_girl/spoon.json`):
/// ```json
/// { "menu": "snow.menu.spoon", "order": 1, "start": "lie", "partner_offset": 0.65, "undress": true,
///   "dialogue": "snow.dialogue.", "marker_prefix": "doggy",
///   "steps": { "lie": {"action": "STARTDOGGY", "animation": "animation.snow.spoon_lie"},
///              "wait": {"action": "WAITDOGGY", "animation": "animation.snow.spoon_wait", "loop": true, "shift": "start"}, ... },
///   "markers": { "GoOnBedDone": [{"goto": "wait"}], "slowMSG1": [{"sound": "goonercraft:misc.pounding", "volume": 0.33}, {"horny": 0.02}] } }
/// ```
public final class SceneDefinition {
   /// e.g. `goonercraft:snow_girl/spoon`; the girl is the first path segment (her entity id path).
   public final Identifier id;
   public final String girl;
   /// Lang key of the menu entry; menu entries are sorted by `order`. Null: not in a menu (her own code starts it).
   public final String menu;
   public final int order;
   public final String start;
   /// A variant of another of her scenes (a community animation pack, tools/anim_packs.py): the same steps and actions
   /// as that scene, other animations. Her code walks and sets up as for `base`; the engine plays this file's animations.
   public final String base;
   /// Only offered to a player in this form (`warden`: [com.goonercraft.potion.WardenForm]); a player in a form
   /// is offered only the scenes of that form. Null: the normal scenes.
   public final String form;
   /// A pack (file name in the reskin folder) she wears for this scene only: its model, texture and animations replace
   /// hers (the Warden packs bring the Warden as her partner); her own look comes back when the scene ends.
   public final String skin;
   /// The partner is locked this many blocks in front of her, facing her.
   public final double partnerOffset;
   /// Where the partner is locked, relative to her: right, up, forward (blocks) and his yaw relative to hers
   /// (degrees). `partner_pose` in the file; without it `[0, 0, partner_offset, 0]`.
   public final double[] partnerPose;
   /// How far the partner looks down at her when the scene starts (`partner_pose`'s 5th number; default [#DEFAULT_PITCH]).
   public final float partnerPitch;
   public static final float DEFAULT_PITCH = 20.0F;
   public final boolean undress;
   /// Vaginal sex: finishing it without a condom may make her pregnant ([com.goonercraft.entity.Pregnancy]).
   public final boolean vaginal;
   /// Anal sex: a condom is worn the same way (no pregnancy either way).
   public final boolean anal;
   public final String dialogue;
   /// The folder (entity id) of the girl who plays the other part of a two-girl scene (`partner_goto` targets her
   /// scene files), or null. Only the checks read it; at runtime the partner is the girl's own `scenePartner`.
   public final String partner;
   /// Stripped from marker names before lookup (animations copied from other girls carry their prefixes).
   public final String markerPrefix;
   public final Map<String, Step> steps;
   /// `"bed": true`: played on a bed (the girl's code walks her to one first, e.g. the village woman's bed walk).
   public final boolean bed;
   /// `"partner_walks": {"wait": "<step>", "then": "<step>", "distance": 1.8}`: the partner is NOT locked in place
   /// when the scene starts; while `wait` runs he walks up to her himself, within `distance` blocks the scene goes to
   /// `then` (a short step whose first marker blacks his screen out), and while his screen is black he is placed and
   /// the scene moves on to `then`'s `next` step. Null: the partner is placed at once (every other scene).
   public final String walkWait;
   /// `"undress_at": {"step": "strip", "seconds": 2.6}`: she undresses that far into that step (her strip animation's
   /// `becomeNude`), not when the scene starts. Null: `undress` undresses her at once.
   public final String undressStep;
   public final float undressSeconds;
   /// `"bed_walk": "<step>"`: during that step her own code walks her to the bed (the village woman's bed scenes pay
   /// and strip where she stands first); it moves on to the step's `next` once she is there.
   public final String bedWalkStep;
   public final String walkThen;
   public final double walkDistance;
   /// `"partner_walks": {..., "glide": [right, up, forward, yaw], "glide_ticks": 24}`: no black screen; when he is
   /// close enough `then` plays while he is slid (eased) from where he stands to that spot (blocks from her, like
   /// `partner_pose`), turning to that yaw, and placed at `partner_pose` when it is done. Null: the black screen.
   public final double[] walkGlide;
   public final int walkGlideTicks;
   public final Map<String, List<Effect>> markers;
   /// The x-ray view of this scene ([Xray]), or null (no cut-away).
   public final Xray xray;
   /// The source text, sent to clients as is ([SyncDataPacket](com.goonercraft.networking.SyncDataPacket)).
   public final String json;

   SceneDefinition(Identifier id, JsonObject root, String json) {
      this.id = id;
      String path = id.getPath();
      if (!path.contains("/")) {
         throw new IllegalArgumentException("scene file must be in a folder named after the girl (scenes/<girl>/<scene>.json)");
      }

      this.girl = path.substring(0, path.indexOf('/'));
      this.menu = string(root, "menu", null);
      this.order = root.has("order") ? root.get("order").getAsInt() : 0;
      this.base = string(root, "base", null);
      this.form = string(root, "form", null);
      this.skin = string(root, "skin", null);
      this.partnerOffset = root.has("partner_offset") ? root.get("partner_offset").getAsDouble() : 0.65;
      if (root.has("partner_pose")) {
         JsonArray pose = root.getAsJsonArray("partner_pose");
         if (pose.size() != 4 && pose.size() != 5) {
            throw new IllegalArgumentException("partner_pose needs 4 or 5 numbers: right, up, forward, yaw (, pitch)");
         }

         this.partnerPose = new double[]{pose.get(0).getAsDouble(), pose.get(1).getAsDouble(), pose.get(2).getAsDouble(), pose.get(3).getAsDouble()};
         this.partnerPitch = pose.size() == 5 ? pose.get(4).getAsFloat() : DEFAULT_PITCH;
      } else {
         this.partnerPose = new double[]{0.0, 0.0, this.partnerOffset, 0.0};
         this.partnerPitch = DEFAULT_PITCH;
      }
      this.undress = root.has("undress") && root.get("undress").getAsBoolean();
      this.vaginal = root.has("vaginal") && root.get("vaginal").getAsBoolean();
      this.anal = root.has("anal") && root.get("anal").getAsBoolean();
      this.dialogue = string(root, "dialogue", "");
      this.partner = string(root, "partner", null);
      this.markerPrefix = string(root, "marker_prefix", "");
      this.json = json;
      this.bed = root.has("bed") && root.get("bed").getAsBoolean();
      this.bedWalkStep = string(root, "bed_walk", null);
      if (root.has("undress_at")) {
         JsonObject at = root.getAsJsonObject("undress_at");
         this.undressStep = string(at, "step", null);
         this.undressSeconds = at.has("seconds") ? at.get("seconds").getAsFloat() : 0.0F;
      } else {
         this.undressStep = null;
         this.undressSeconds = 0.0F;
      }
      if (root.has("partner_walks")) {
         JsonObject walks = root.getAsJsonObject("partner_walks");
         this.walkWait = string(walks, "wait", null);
         this.walkThen = string(walks, "then", null);
         this.walkDistance = walks.has("distance") ? walks.get("distance").getAsDouble() : 1.8;
         if (walks.has("glide")) {
            JsonArray glide = walks.getAsJsonArray("glide");
            if (glide.size() != 4) {
               throw new IllegalArgumentException("partner_walks glide needs 4 numbers: right, up, forward, yaw");
            }

            this.walkGlide = new double[]{glide.get(0).getAsDouble(), glide.get(1).getAsDouble(), glide.get(2).getAsDouble(), glide.get(3).getAsDouble()};
         } else {
            this.walkGlide = null;
         }

         this.walkGlideTicks = walks.has("glide_ticks") ? walks.get("glide_ticks").getAsInt() : 24;
      } else {
         this.walkGlide = null;
         this.walkGlideTicks = 0;
         this.walkWait = null;
         this.walkThen = null;
         this.walkDistance = 0.0;
      }

      Map<String, Step> steps = new LinkedHashMap<>();
      for (Map.Entry<String, JsonElement> entry : root.getAsJsonObject("steps").entrySet()) {
         steps.put(entry.getKey(), new Step(entry.getKey(), entry.getValue().getAsJsonObject()));
      }

      this.steps = Collections.unmodifiableMap(steps);
      this.start = string(root, "start", steps.isEmpty() ? null : steps.keySet().iterator().next());
      Map<String, List<Effect>> markers = new LinkedHashMap<>();
      if (root.has("markers")) {
         for (Map.Entry<String, JsonElement> entry : root.getAsJsonObject("markers").entrySet()) {
            List<Effect> effects = new ArrayList<>();
            JsonElement value = entry.getValue();
            JsonArray list = value.isJsonArray() ? value.getAsJsonArray() : new JsonArray();
            if (value.isJsonObject()) {
               list.add(value);
            }

            for (JsonElement effect : list) {
               effects.add(new Effect(effect.getAsJsonObject()));
            }

            markers.put(entry.getKey(), List.copyOf(effects));
         }
      }

      this.markers = Collections.unmodifiableMap(markers);
      this.xray = root.has("xray") ? new Xray(root.getAsJsonObject("xray"), this.girl, this.anal) : null;
      this.validate();
   }

   private void validate() {
      if (this.start == null || !this.steps.containsKey(this.start)) {
         throw new IllegalArgumentException("start step '" + this.start + "' is not in \"steps\"");
      }

      java.util.Set<Action> actions = new java.util.HashSet<>();
      for (Step step : this.steps.values()) {
         if (!actions.add(step.action)) {
            throw new IllegalArgumentException("two steps use the action " + step.action + " - every step needs its own");
         }

         for (String next : new String[]{step.shift, step.finish, step.next, step.use}) {
            if (next != null && !this.steps.containsKey(next)) {
               throw new IllegalArgumentException("step '" + step.name + "' points to unknown step '" + next + "'");
            }
         }

         for (String from : step.introFrom) {
            if (!from.equals(Step.FROM_START) && !this.steps.containsKey(from)) {
               throw new IllegalArgumentException("step '" + step.name + "': intro_from names unknown step '" + from + "'");
            }
         }

         if (!step.introFrom.isEmpty() && step.intro == null) {
            throw new IllegalArgumentException("step '" + step.name + "' has intro_from but no intro");
         }

         if (step.finishWait && step.finish != null) {
            throw new IllegalArgumentException("step '" + step.name + "': finish_wait and finish exclude each other (finish_wait: a marker with if_finishing moves on)");
         }
      }

      for (Map.Entry<String, List<Effect>> marker : this.markers.entrySet()) {
         for (Effect top : marker.getValue()) {
            for (Effect effect : top.withChoices()) {
               if (effect.gotoStep != null && !this.steps.containsKey(effect.gotoStep)) {
                  throw new IllegalArgumentException("marker '" + marker.getKey() + "' goes to unknown step '" + effect.gotoStep + "'");
               }

               if (effect.partnerGoto != null && effect.partnerGoto.indexOf('/') <= 0) {
                  throw new IllegalArgumentException("marker '" + marker.getKey() + "': partner_goto must be <her scene>/<step>, not '" + effect.partnerGoto + "'");
               }

               if (effect.inStep != null && !this.steps.containsKey(effect.inStep)) {
                  throw new IllegalArgumentException("marker '" + marker.getKey() + "': in_step '" + effect.inStep + "' is no step");
               }
            }
         }
      }
   }

   public Step startStep() {
      return this.steps.get(this.start);
   }

   /// The step shown as this action, or null.
   public Step stepOf(Action action) {
      for (Step step : this.steps.values()) {
         if (step.action == action) {
            return step;
         }
      }

      return null;
   }

   /// The effects of a marker (prefix stripped), empty if the scene doesn't know it.
   public List<Effect> effectsOf(String marker) {
      if (!this.markerPrefix.isEmpty() && marker.startsWith(this.markerPrefix)) {
         marker = marker.substring(this.markerPrefix.length());
      }

      return this.markers.getOrDefault(marker, List.of());
   }

   public String stripPrefix(String marker) {
      return !this.markerPrefix.isEmpty() && marker.startsWith(this.markerPrefix) ? marker.substring(this.markerPrefix.length()) : marker;
   }

   static String string(JsonObject object, String key, String fallback) {
      return object.has(key) && !object.get(key).isJsonNull() ? object.get(key).getAsString() : fallback;
   }

   /// `"xray": {"position": "doggy", "steps": {"start": "start", "slow": "slow", "fast": "fast", "cum": "finish"}}` - the
   /// x-ray cut-away of a penetration scene (`client/gui/XrayHud`): the simulator's sheet set
   /// (`textures/xray/<girl>/<girl>_<position>_<hole>_xray.json`; `girl` defaults to her folder, `hole` to the scene's
   /// `anal` / vaginal), which simulator action each step shows (steps not listed show none), and the markers that are
   /// the thrusts of her loops (`thrust`, default `["pound"]`). How the cut-away's strokes follow hers (`sync`):
   /// `"depth"` (default) - measured every frame, how deep his dick is in her (her hole bone to the root of his dick)
   /// picks the frame, so every stroke matches; `"markers"` - locked to the thrust markers instead (for a scene whose
   /// bones don't show the strokes, e.g. both of them moving together); `"model"` - measured on the model as it is: how
   /// much of his length is inside her hips this frame (`client/gui/XrayHud#reach`), the same scale in every step, so he
   /// only shows in her once he really is in (the start), slow and fast strokes of the same depth look the same and a
   /// pull out shows. `hole_bones` overrides which of her bones is the hole (the `hip` above it bounds what counts as
   /// her). `enter` (seconds, default -1 = the end of the step) is when he is in her during the step mapped to `start`,
   /// for the server's elemental condoms ([com.goonercraft.entity.CondomElements]).
   public static final class Xray {
      public final String girl;
      public final String position;
      public final String hole;
      public final Map<String, String> steps;
      public final List<String> thrust;
      public final boolean depthSync;
      public final boolean modelSync;
      public final List<String> holeBones;
      public final double enter;

      Xray(JsonObject object, String girl, boolean anal) {
         this.girl = string(object, "girl", girl);
         this.position = string(object, "position", "doggy");
         this.hole = string(object, "hole", anal ? "anal" : "vaginal");
         Map<String, String> steps = new LinkedHashMap<>();
         if (object.has("steps")) {
            for (Map.Entry<String, JsonElement> entry : object.getAsJsonObject("steps").entrySet()) {
               steps.put(entry.getKey(), entry.getValue().getAsString());
            }
         }

         this.steps = Collections.unmodifiableMap(steps);
         List<String> thrust = new ArrayList<>();
         if (object.has("thrust")) {
            for (JsonElement name : object.getAsJsonArray("thrust")) {
               thrust.add(name.getAsString());
            }
         } else {
            thrust.add("pound");
         }

         this.thrust = List.copyOf(thrust);
         String sync = string(object, "sync", "depth");
         this.depthSync = !"markers".equals(sync);
         this.modelSync = "model".equals(sync);
         List<String> bones = new ArrayList<>();
         if (object.has("hole_bones")) {
            for (JsonElement name : object.getAsJsonArray("hole_bones")) {
               bones.add(name.getAsString());
            }
         } else if ("anal".equals(this.hole)) {   // her rear first: the vagina bone sits in front of it
            bones.addAll(List.of("asshole", "asshole2", "vagina", "fuckhole"));
         } else {
            bones.addAll(List.of("vagina", "fuckhole", "asshole", "asshole2"));
         }

         this.holeBones = List.copyOf(bones);
         this.enter = object.has("enter") ? object.get("enter").getAsDouble() : -1.0;
      }
   }

   /// A step: its synced action, its animation, whether it loops, and where Shift / finish lead.
   public static final class Step {
      public final String name;
      public final Action action;
      public final String animation;
      /// Played instead of `animation` after a `restart_if_jumping` restart (Space held: the harder rhythm), until
      /// the step changes. Null = always `animation`.
      public final String jumpAnimation;
      /// Alternatives to `animation`; a `reroll` effect switches to another one at random (her loop varies).
      public final List<String> variants;
      public final boolean loop;
      public final String shift;
      public final String finish;
      /// The step the girl's own code moves on to (e.g. once the partner has walked up to her) - the checks follow it,
      /// her code reads it with `GirlScenes.nextAction`.
      public final String next;
      /// Once here, late markers / keys can't send her back into a loop (the finish plays out).
      public final boolean last;
      /// Her own code ends the scene from here (a server timer, a hand-over to another scene): no `end` marker, the
      /// checks count the step as leaving and ending the scene.
      public final boolean exit;
      /// Played once when the step starts, before `animation` loops (a transition, e.g. slow -> fast). Null = none.
      public final String intro;
      /// Only play `intro` when the step before was one of these (e.g. the way back from fast to slow). Empty = always.
      /// [#FROM_START] stands for the scene starting on this step (an opening intro the way back doesn't replay).
      public final List<String> introFrom;
      /// The finish key doesn't jump to another step here: it only marks the scene as finishing, and a marker with
      /// `if_finishing` moves on at the end of the loop (the 1.12 "finish after this round" scenes).
      public final boolean finishWait;
      /// Right click (the partner's use key) jumps to this step (the enderwoman's Don't Look: take the pumpkin off).
      /// Null: right click does nothing.
      public final String use;
      /// Lang key of the hint shown at the bottom of the partner's screen while right click works here.
      public final String useHint;
      /// A texture drawn over the partner's whole screen during this step (`minecraft:textures/misc/pumpkinblur.png`:
      /// he wears a carved pumpkin). Null: none.
      public final String overlay;

      Step(String name, JsonObject object) {
         this.name = name;
         String action = string(object, "action", null);
         if (action == null) {
            throw new IllegalArgumentException("step '" + name + "' has no \"action\"");
         }

         this.action = Action.valueOf(action);
         this.animation = string(object, "animation", null);
         if (this.animation == null) {
            throw new IllegalArgumentException("step '" + name + "' has no \"animation\"");
         }

         this.jumpAnimation = string(object, "jump_animation", null);
         List<String> variants = new ArrayList<>();
         if (object.has("variants")) {
            for (JsonElement variant : object.getAsJsonArray("variants")) {
               variants.add(variant.getAsString());
            }
         }

         this.variants = List.copyOf(variants);
         this.loop = object.has("loop") && object.get("loop").getAsBoolean();
         this.shift = string(object, "shift", null);
         this.finish = string(object, "finish", null);
         this.next = string(object, "next", null);
         this.last = object.has("last") && object.get("last").getAsBoolean();
         this.exit = object.has("exit") && object.get("exit").getAsBoolean();
         this.intro = string(object, "intro", null);
         List<String> introFrom = new ArrayList<>();
         if (object.has("intro_from")) {
            for (JsonElement from : object.getAsJsonArray("intro_from")) {
               introFrom.add(from.getAsString());
            }
         }

         this.introFrom = List.copyOf(introFrom);
         this.finishWait = object.has("finish_wait") && object.get("finish_wait").getAsBoolean();
         this.use = string(object, "use", null);
         this.useHint = string(object, "use_hint", null);
         this.overlay = string(object, "overlay", null);
      }

      /// `intro_from` entry: the scene starts on this step.
      public static final String FROM_START = "@start";

      /// Whether `intro` plays on coming here from `previous` (null: the scene starts here).
      public boolean introAfter(String previous) {
         return this.intro != null && (this.introFrom.isEmpty() || this.introFrom.contains(previous == null ? FROM_START : previous));
      }
   }

   /// One thing a marker does. Any combination of the fields can be set in one effect object:
   /// - `sound`: a sound id. `goonercraft:<group>` (e.g. `goonercraft:misc.pounding`) plays a random sound of the mod's group,
   ///   `goonercraft:<group>#<n>` the n-th one; anything else is a sound event id (`minecraft:block.snow.step`).
   ///   `volume` (default 1).
   /// - `goto`: the next step.
   /// - `horny`: added to the partner's horny meter. `horny_meter`: `show`, `hide` or `reset` it.
   /// - `camera`: `girl` turns the scene camera to her facing, `girl_back` to the opposite.
   /// - `place_partner: [right, up, forward, yaw, pitch]`: moves the partner (and so the camera) relative to the
   ///   scene camera - for close-up angles.
   /// - `restart_if_jumping: true`: restarts the loop while the partner holds Space (faster rhythm; the step's
   ///   `jump_animation` plays from then on).
   /// - `jump_pose: true`: while the partner holds Space, the step switches to its `jump_animation` (no restart).
   /// - `black_screen: true`: fades the partner's screen out.
   /// - `await_partner: true`: she waits for the partner to walk up to her (the next step starts when they are close).
   /// - `end: true`: the scene is over for the partner (meter reset, camera and movement back).
   /// - `face` / `say`: like the `face:` / `say:` markers. `player_say`: the partner says the line `<dialogue><key>`.
   /// - `hook`: a name passed to the girl's own code (`BaseGirlEntity.onSceneHook`) for what data can't express.
   /// - `reroll: true`: the step switches to another of its `variants` at random.
   /// - `partner_only: true`: only on the partner's client (e.g. a `goto` the partner's keys decide);
   ///   `unless_jumping: true`: the same, and skipped while the partner holds Space (stay in the fast loop);
   ///   `if_jumping: true`: only while the partner holds Space (switch to the hard loop).
   /// - `in_step`: only while this step runs (one marker, different jobs in different steps).
   /// - `chance`: the effect happens only with this probability (0-1).
   /// - `one_of: [{..., "weight": 2}, {...}]`: one of these effects at random (weight default 1).
   public static final class Effect {
      public final String sound;
      public final float volume;
      public final String gotoStep;
      public final double horny;
      public final boolean showMeter;
      public final boolean hideMeter;
      public final boolean resetMeter;
      public final boolean cameraToGirl;
      public final boolean cameraBehindGirl;
      public final double[] placePartner;
      public final boolean restartIfJumping;
      public final boolean jumpPose;
      public final boolean blackScreen;
      public final boolean awaitPartner;
      public final boolean end;
      public final String face;
      public final String say;
      public final String playerSay;
      public final String hook;
      public final boolean reroll;
      public final boolean partnerOnly;
      public final boolean unlessJumping;
      public final boolean ifJumping;
      /// Only once / until the finish key was pressed in a `finish_wait` step (imply `partner_only`).
      public final boolean ifFinishing;
      public final boolean unlessFinishing;
      /// `<scene>/<step>`: the girl's scene partner ([com.goonercraft.entity.BaseGirlEntity#scenePartner])
      /// goes to that step of her scene file (two-girl scenes: Manglelie's moves drive Galath's).
      public final String partnerGoto;
      public final String inStep;
      public final float chance;
      public final float weight;
      public final List<Effect> oneOf;

      Effect(JsonObject object) {
         this.sound = string(object, "sound", null);
         this.volume = object.has("volume") ? object.get("volume").getAsFloat() : 1.0F;
         this.gotoStep = string(object, "goto", null);
         this.horny = object.has("horny") ? object.get("horny").getAsDouble() : 0.0;
         String meter = string(object, "horny_meter", null);
         this.showMeter = "show".equals(meter);
         this.hideMeter = "hide".equals(meter);
         this.resetMeter = "reset".equals(meter);
         if (meter != null && !this.showMeter && !this.hideMeter && !this.resetMeter) {
            throw new IllegalArgumentException("horny_meter must be show, hide or reset, not '" + meter + "'");
         }

         String camera = string(object, "camera", null);
         this.cameraToGirl = "girl".equals(camera);
         this.cameraBehindGirl = "girl_back".equals(camera);
         if (camera != null && !this.cameraToGirl && !this.cameraBehindGirl) {
            throw new IllegalArgumentException("camera must be girl or girl_back, not '" + camera + "'");
         }

         if (object.has("place_partner")) {
            JsonArray place = object.getAsJsonArray("place_partner");
            if (place.size() != 5) {
               throw new IllegalArgumentException("place_partner needs 5 numbers: right, up, forward, yaw, pitch");
            }

            this.placePartner = new double[5];
            for (int i = 0; i < 5; i++) {
               this.placePartner[i] = place.get(i).getAsDouble();
            }
         } else {
            this.placePartner = null;
         }

         this.restartIfJumping = flag(object, "restart_if_jumping");
         this.jumpPose = flag(object, "jump_pose");
         this.blackScreen = flag(object, "black_screen");
         this.awaitPartner = flag(object, "await_partner");
         this.end = flag(object, "end");
         this.face = string(object, "face", null);
         this.say = string(object, "say", null);
         this.playerSay = string(object, "player_say", null);
         this.hook = string(object, "hook", null);
         this.reroll = flag(object, "reroll");
         this.unlessJumping = flag(object, "unless_jumping");
         this.ifJumping = flag(object, "if_jumping");
         this.ifFinishing = flag(object, "if_finishing");
         this.unlessFinishing = flag(object, "unless_finishing");
         this.partnerGoto = string(object, "partner_goto", null);
         this.inStep = string(object, "in_step", null);
         this.partnerOnly = flag(object, "partner_only") || this.unlessJumping || this.ifJumping || this.ifFinishing || this.unlessFinishing;
         this.chance = object.has("chance") ? object.get("chance").getAsFloat() : 1.0F;
         this.weight = object.has("weight") ? object.get("weight").getAsFloat() : 1.0F;
         List<Effect> oneOf = new ArrayList<>();
         if (object.has("one_of")) {
            for (JsonElement choice : object.getAsJsonArray("one_of")) {
               Effect effect = new Effect(choice.getAsJsonObject());
               if (effect.gotoStep != null || effect.end || effect.partnerGoto != null) {
                  throw new IllegalArgumentException("one_of can't contain goto / partner_goto / end (a scene must not end by chance)");
               }

               oneOf.add(effect);
            }
         }

         this.oneOf = List.copyOf(oneOf);
      }

      private static boolean flag(JsonObject object, String key) {
         return object.has(key) && object.get(key).getAsBoolean();
      }

      /// This effect and every `one_of` choice (for checks).
      public List<Effect> withChoices() {
         List<Effect> all = new ArrayList<>(List.of(this));
         for (Effect choice : this.oneOf) {
            all.addAll(choice.withChoices());
         }

         return all;
      }
   }
}
