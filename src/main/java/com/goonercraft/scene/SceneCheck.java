package com.goonercraft.scene;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.goonercraft.Main;
import com.goonercraft.character.CharacterDefinition;
import com.goonercraft.character.CharacterDefinitions;
import java.io.Reader;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Predicate;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;

/// Checks scene and character files against the animation files and lang (client side - the animations are assets): everything that
/// would make a scene get stuck or silently do nothing.
///
/// Errors (the scene breaks): a step's animation is missing; a step nothing leaves (no `goto`/`end` marker, no Shift /
/// finish); a `goto`/`end` marker on the last frame of a non-looping animation (GeckoLib can skip it - the snow girl
/// got stuck like that); no `end` reachable from the start; an unknown sound.
/// Warnings: unreachable steps, markers in the table that no step's animation has, missing `face_` animations or lang
/// lines. Markers the scene table doesn't know (left to the girl's own code, e.g. footsteps) are only listed.
///
/// Runs when the scenes arrive on the client (problems go to the log) and at the start of `/porttest`.
public final class SceneCheck {
   /// A marker this close to the end of a non-looping animation is on its last frame: GeckoLib can skip it. (The
   /// 1.12 animations put their "done" markers one keyframe, 0.04 s, before the end - that works.)
   private static final double LAST_FRAME = 0.02;

   /// What the checker needs from one animation of an animation file.
   public record Anim(double length, Map<String, Double> markers) {
   }

   /// The result of one scene or character file: errors, warnings, and markers it leaves to the girl's code.
   public record Report(String kind, Identifier id, List<String> errors, List<String> warnings, Set<String> unhandled) {
      public String line() {
         return this.kind + "=" + this.id + " result=" + (this.errors.isEmpty() ? "OK" : "ERRORS")
            + (this.errors.isEmpty() ? "" : " errors=" + this.errors)
            + (this.warnings.isEmpty() ? "" : " warnings=" + this.warnings)
            + (this.unhandled.isEmpty() ? "" : " girlMarkers=" + this.unhandled);
      }
   }

   private SceneCheck() {
   }

   /// Whether one scene is a variant of the other or both of the same scene (`base`): they share actions on purpose.
   static boolean variants(SceneDefinition a, SceneDefinition b) {
      String nameA = a.id.getPath().substring(a.girl.length() + 1);
      String nameB = b.id.getPath().substring(b.girl.length() + 1);
      return nameA.equals(b.base) || nameB.equals(a.base) || a.base != null && a.base.equals(b.base);
   }

   /// Checks every loaded scene; `hasLang` tells whether a lang key exists.
   public static List<Report> checkAll(ResourceManager assets, Predicate<String> hasLang) {
      Map<String, Anim> animations = loadAnimations(assets);
      List<Report> reports = new ArrayList<>();
      for (SceneDefinition scene : SceneDefinitions.all()) {
         Report report = check(scene, animations, hasLang);
         List<String> errors = new ArrayList<>(report.errors);
         for (SceneDefinition other : SceneDefinitions.forGirl(scene.girl)) {
            if (other != scene && !variants(scene, other)) {
               for (SceneDefinition.Step step : scene.steps.values()) {
                  if (other.stepOf(step.action) != null) {
                     errors.add("step '" + step.name + "': action " + step.action + " is also used by " + other.id
                        + " (each step of a girl's scenes needs its own action)");
                  }
               }
            }
         }

         reports.add(new Report(report.kind, report.id, List.copyOf(errors), report.warnings, report.unhandled));
      }

      for (CharacterDefinition character : CharacterDefinitions.all()) {
         reports.add(checkCharacter(character, animations, hasLang));
      }

      return reports;
   }

   /// Logs the problems of every loaded scene (WARN / ERROR lines), nothing if all are clean.
   public static void logProblems(ResourceManager assets, Predicate<String> hasLang) {
      for (Report report : checkAll(assets, hasLang)) {
         for (String error : report.errors) {
            Main.LOGGER.error("{} {}: {}", report.kind, report.id, error);
         }

         for (String warning : report.warnings) {
            Main.LOGGER.warn("{} {}: {}", report.kind, report.id, warning);
         }
      }
   }

   public static Report check(SceneDefinition scene, Map<String, Anim> animations, Predicate<String> hasLang) {
      List<String> errors = new ArrayList<>();
      List<String> warnings = new ArrayList<>();
      Set<String> unhandled = new TreeSet<>();
      Set<String> firedMarkers = new LinkedHashSet<>();
      Map<String, Set<String>> next = new LinkedHashMap<>();
      Set<String> ending = new LinkedHashSet<>();
      String group = null;

      for (SceneDefinition.Step step : scene.steps.values()) {
         Set<String> targets = new LinkedHashSet<>();
         if (step.shift != null) {
            targets.add(step.shift);
         }

         if (step.finish != null) {
            targets.add(step.finish);
         }

         if (step.next != null) {
            targets.add(step.next);
         }

         // `partner_walks`: the partner walking up moves the wait step on to `then` (the girl's code, no marker)
         if (scene.walkWait != null && scene.walkWait.equals(step.name) && scene.walkThen != null) {
            targets.add(scene.walkThen);
         }

         // an Action with a built-in timer moves on by itself (e.g. Ellie's CARRY_INTRO -> CARRY_SLOW)
         if (step.action.followUp != null && scene.stepOf(step.action.followUp) != null) {
            targets.add(scene.stepOf(step.action.followUp).name);
         }

         for (String variant : step.variants) {
            if (!animations.containsKey(variant)) {
               errors.add("step '" + step.name + "': variant " + variant + " not found");
            }
         }

         if (step.jumpAnimation != null && !animations.containsKey(step.jumpAnimation)) {
            errors.add("step '" + step.name + "': jump_animation " + step.jumpAnimation + " not found");
         }

         if (group == null && step.animation.startsWith("animation.") && step.animation.indexOf('.', 10) > 0) {
            group = step.animation.substring(10, step.animation.indexOf('.', 10));
         }

         if (step.intro != null && !animations.containsKey(step.intro)) {
            errors.add("step '" + step.name + "': intro " + step.intro + " not found");
         }

         boolean leaves = !targets.isEmpty() || step.exit;
         if (step.exit) {
            ending.add(step.name);
         }

         if (!animations.containsKey(step.animation)) {
            errors.add("step '" + step.name + "': animation " + step.animation + " not found");
         } else {
            // every animation the step can play: its markers run while it plays (the intro plays once, never loops)
            Map<String, Boolean> played = new LinkedHashMap<>();
            played.put(step.animation, step.loop);
            for (String variant : step.variants) {
               played.putIfAbsent(variant, step.loop);
            }

            if (step.jumpAnimation != null) {
               played.putIfAbsent(step.jumpAnimation, step.loop);
            }

            if (step.intro != null) {
               played.putIfAbsent(step.intro, false);
            }

            for (Map.Entry<String, Boolean> source : played.entrySet()) {
               Anim anim = animations.getOrDefault(scene.girl + "|" + source.getKey(), animations.get(source.getKey()));
               if (anim == null) {
                  continue;
               }

               for (Map.Entry<String, Double> marker : anim.markers.entrySet()) {
                  String name = marker.getKey();
                  if (name.startsWith("face:") || name.startsWith("say:")) {
                     checkFaceOrSay(scene, group, name.startsWith("face:") ? name.substring(5) : null,
                        name.startsWith("say:") ? name.substring(4) : null, animations, hasLang, warnings);
                     continue;
                  }

                  String key = scene.stripPrefix(name);
                  List<SceneDefinition.Effect> effects = scene.markers.get(key);
                  if (effects == null) {
                     unhandled.add(name);
                     continue;
                  }

                  firedMarkers.add(key);
                  boolean moves = false;
                  for (SceneDefinition.Effect effect : effects) {
                     if (effect.gotoStep != null) {
                        targets.add(effect.gotoStep);
                        moves = true;
                     }

                     if (effect.end) {
                        ending.add(step.name);
                        moves = true;
                     }
                  }

                  leaves |= moves;
                  if (moves && !source.getValue() && marker.getValue() > anim.length - LAST_FRAME) {
                     errors.add(String.format(java.util.Locale.ROOT, "step '%s': marker '%s' at %.2f s is on the last frame of %s (%.2f s) - GeckoLib can skip it, move it to %.2f s or earlier",
                        step.name, name, marker.getValue(), source.getKey(), anim.length, anim.length - 0.05));
                  }
               }
            }

            if (!leaves) {
               errors.add("step '" + step.name + "' is a dead end: no goto/end marker in " + step.animation + " and no shift/finish/next/exit");
            }
         }

         next.put(step.name, targets);
      }

      for (Map.Entry<String, List<SceneDefinition.Effect>> marker : scene.markers.entrySet()) {
         if (!firedMarkers.contains(marker.getKey())) {
            warnings.add("marker '" + marker.getKey() + "' is in no step's animation (never fires)");
         }

         for (SceneDefinition.Effect top : marker.getValue()) {
            for (SceneDefinition.Effect effect : top.withChoices()) {
               if (effect.sound != null && SceneDefinitions.sound(effect.sound) == null) {
                  errors.add("marker '" + marker.getKey() + "': unknown sound " + effect.sound);
               }

               if (effect.face != null || effect.say != null) {
                  checkFaceOrSay(scene, group, effect.face, effect.say, animations, hasLang, warnings);
               }

               if (effect.partnerGoto != null) {
                  checkPartnerGoto(scene, marker.getKey(), effect.partnerGoto, errors, warnings);
               }

               if (effect.playerSay != null && !hasLang.test(scene.dialogue + effect.playerSay)) {
                  warnings.add("player_say '" + effect.playerSay + "': lang key '" + scene.dialogue + effect.playerSay + "' missing");
               }
            }
         }
      }

      Set<String> reached = new LinkedHashSet<>();
      Deque<String> open = new ArrayDeque<>(List.of(scene.start));
      while (!open.isEmpty()) {
         String step = open.poll();
         if (reached.add(step)) {
            open.addAll(next.getOrDefault(step, Set.of()));
         }
      }

      for (String step : scene.steps.keySet()) {
         if (!reached.contains(step)) {
            warnings.add("step '" + step + "' is never reached from '" + scene.start + "'");
         }
      }

      if (reached.stream().noneMatch(ending::contains)) {
         errors.add("the scene never ends: no step reachable from '" + scene.start + "' has an end marker");
      }

      if (scene.menu != null && !hasLang.test(scene.menu)) {
         warnings.add("menu lang key '" + scene.menu + "' missing");
      }

      boolean girlExists = BuiltInRegistries.ENTITY_TYPE.keySet().stream().anyMatch(id -> id.getPath().equals(scene.girl));
      if (!girlExists) {
         warnings.add("no entity '" + scene.girl + "' (the folder name must be the girl's entity id)");
      }

      return new Report("scene", scene.id, List.copyOf(errors), List.copyOf(new LinkedHashSet<>(warnings)), unhandled);
   }

   /// `partner_goto: <scene>/<step>` must name a step of the partner girl's scene file (`partner` in the scene file).
   private static void checkPartnerGoto(SceneDefinition scene, String marker, String target, List<String> errors, List<String> warnings) {
      if (scene.partner == null) {
         warnings.add("marker '" + marker + "': partner_goto " + target + " in a scene without \"partner\" (can't check it)");
         return;
      }

      int slash = target.indexOf('/');
      SceneDefinition other = SceneDefinitions.get(scene.id.getNamespace() + ":" + scene.partner + "/" + target.substring(0, slash));
      if (other == null) {
         errors.add("marker '" + marker + "': partner_goto " + target + " - " + scene.partner + " has no scene '" + target.substring(0, slash) + "'");
      } else if (!other.steps.containsKey(target.substring(slash + 1))) {
         errors.add("marker '" + marker + "': partner_goto " + target + " - " + other.id + " has no step '" + target.substring(slash + 1) + "'");
      }
   }

   /// A character file: every service must be one of her scenes, her animation set and lang lines must exist.
   public static Report checkCharacter(CharacterDefinition character, Map<String, Anim> animations, Predicate<String> hasLang) {
      List<String> errors = new ArrayList<>();
      List<String> warnings = new ArrayList<>();
      String girl = character.id.getPath();
      for (String service : character.services.keySet()) {
         SceneDefinition scene = SceneDefinitions.get(service);
         if (scene == null) {
            errors.add("service '" + service + "' is no loaded scene");
         } else if (!scene.girl.equals(girl)) {
            errors.add("service '" + service + "' is a scene of '" + scene.girl + "', not hers");
         }
      }

      String group = "animation." + character.animationGroup + ".";
      if (animations.keySet().stream().noneMatch(name -> name.startsWith(group))) {
         errors.add("animation group '" + character.animationGroup + "': no animation " + group + "* found");
      }

      for (String key : java.util.Arrays.asList(character.name, character.description, character.location)) {
         if (key != null && key.contains(".") && !hasLang.test(key)) {
            warnings.add("lang key '" + key + "' missing");
         }
      }

      if (BuiltInRegistries.ENTITY_TYPE.keySet().stream().noneMatch(id -> id.getPath().equals(girl))) {
         warnings.add("no entity '" + girl + "' (the file name must be the girl's entity id)");
      }

      return new Report("character", character.id, List.copyOf(errors), List.copyOf(warnings), Set.of());
   }

   private static void checkFaceOrSay(SceneDefinition scene, String group, String face, String say, Map<String, Anim> animations,
                                      Predicate<String> hasLang, List<String> warnings) {
      if (face != null && group != null && !animations.containsKey("animation." + group + ".face_" + face)) {
         warnings.add("face '" + face + "': animation." + group + ".face_" + face + " not found");
      }

      if (say != null && !hasLang.test(scene.dialogue + say)) {
         warnings.add("say '" + say + "': lang key '" + scene.dialogue + say + "' missing");
      }
   }

   /// Every animation of every `geckolib/animations/**.json` asset: its length and its markers (`sound_effects`).
   /// Some files carry copies of other girls' animations (Jenny's has Ellie's missionary without markers); the copy
   /// in the folder named after the animation's group (`animation.ellie.*` -> `ellie/`) wins.
   public static Map<String, Anim> loadAnimations(ResourceManager assets) {
      Map<String, Anim> animations = new HashMap<>();
      Set<String> fromOwnFolder = new java.util.HashSet<>();
      for (Map.Entry<Identifier, Resource> file : assets.listResources("geckolib/animations", id -> id.getPath().endsWith(".json")).entrySet()) {
         try (Reader reader = file.getValue().openAsReader()) {
            JsonObject root = JsonParser.parseReader(reader).getAsJsonObject();
            if (!root.has("animations")) {
               continue;
            }

            for (Map.Entry<String, JsonElement> entry : root.getAsJsonObject("animations").entrySet()) {
               JsonObject animation = entry.getValue().getAsJsonObject();
               double length = animation.has("animation_length") ? animation.get("animation_length").getAsDouble() : Double.MAX_VALUE;
               Map<String, Double> markers = new LinkedHashMap<>();
               if (animation.has("sound_effects")) {
                  for (Map.Entry<String, JsonElement> key : animation.getAsJsonObject("sound_effects").entrySet()) {
                     double time = Double.parseDouble(key.getKey());
                     JsonElement value = key.getValue();
                     for (JsonElement effect : value.isJsonArray() ? value.getAsJsonArray().asList() : List.of(value)) {
                        if (effect.isJsonObject() && effect.getAsJsonObject().has("effect")) {
                           markers.merge(effect.getAsJsonObject().get("effect").getAsString(), time, Math::max);
                        }
                     }
                  }
               }

               // also under "<folder>|<name>": a scene's own girl plays the copy in her folder (`animation.shared.*`
               // exist in several files, e.g. Galath's and Manglelie's bed_slow)
               String folderPath = file.getKey().getPath();
               int folderStart = folderPath.indexOf("animations/") + "animations/".length();
               int folderEnd = folderPath.indexOf('/', folderStart);
               if (folderEnd > folderStart) {
                  animations.put(folderPath.substring(folderStart, folderEnd) + "|" + entry.getKey(), new Anim(length, markers));
               }

               String[] parts = entry.getKey().split("\\.");
               boolean own =parts.length > 1 && file.getKey().getPath().contains("/" + parts[1] + "/");
               if (own || !fromOwnFolder.contains(entry.getKey())) {
                  animations.put(entry.getKey(), new Anim(length, markers));
                  if (own) {
                     fromOwnFolder.add(entry.getKey());
                  }
               }
            }
         } catch (RuntimeException | java.io.IOException exception) {
            Main.LOGGER.warn("Scene check: can't read {}: {}", file.getKey(), exception.getMessage());
         }
      }

      return animations;
   }
}
