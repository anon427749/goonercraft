package com.goonercraft.scene;

import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;
import com.goonercraft.Main;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.net.URI;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileSystemNotFoundException;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Stream;

/// The timing of every animation in the mod's own jar (`assets/<modid>/geckolib/animations/**.json`): its length and
/// its sound keyframes (the scene markers) in time order, every occurrence ([ServerScenes]: the server's scene clock
/// fires a step's markers from it, nobody has to draw her).
///
/// Read from the mod file itself (NeoForge's `ModList`, the class loader as a fallback), never through a
/// `ResourceManager`: a dedicated server has no client assets. So resource packs are not seen here: a step whose
/// animation only a pack has is unknown and stays with the partner's client ([ServerScenes#timed]). Both sides read
/// the same jar, so they agree on which steps the server times.
///
/// Same file format and the same "the copy in the folder named after the animation's group wins" rule as
/// [SceneCheck#loadAnimations] (`tools/couplings.json`, "scene timeline"). Unlike the check it keeps every marker
/// occurrence, not one time per name. Loaded once in the background at start ([#preload]); the files are streamed
/// (bone keyframes skipped), so the 30 MB of animation json cost about a second, off the main thread.
public final class AnimationTimeline {
   /// One sound keyframe: seconds into the animation, and the marker name (`effect`).
   public record Marker(double time, String name) {
   }

   /// One animation: its length (seconds) and its markers, in time order.
   public record Anim(double length, List<Marker> markers) {
   }

   private static final String ROOT = "assets/" + Main.MODID + "/geckolib/animations/";
   private static volatile CompletableFuture<AnimationTimeline> loading;
   private static volatile AnimationTimeline ready;

   /// By animation name (the copy in its own group's folder preferred), and by `<folder>|<name>`.
   private final Map<String, Anim> animations;

   private AnimationTimeline(Map<String, Anim> animations) {
      this.animations = animations;
   }

   /// Starts reading the animation files in the background (mod construction, both sides).
   public static void preload() {
      future();
   }

   private static synchronized CompletableFuture<AnimationTimeline> future() {
      if (loading == null) {
         loading = CompletableFuture.supplyAsync(AnimationTimeline::load, task -> {
            Thread thread = new Thread(task, "goonercraft animation timeline");
            thread.setDaemon(true);
            thread.start();
         });
      }

      return loading;
   }

   /// The timeline (waits for the background read the first time, if it isn't done yet).
   public static AnimationTimeline get() {
      AnimationTimeline timeline = ready;
      if (timeline != null) {
         return timeline;
      }

      try {
         timeline = future().join();
      } catch (RuntimeException exception) {
         Main.LOGGER.error("[scenes] animation timeline unreadable, every scene stays with the clients: {}", exception.toString());
         timeline = new AnimationTimeline(Map.of());
      }

      ready = timeline;
      return timeline;
   }

   /// The animation `name` as a girl whose animation file lies in `folder` plays it (`ellie`, `snow`, `cat`), or null.
   public Anim find(String folder, String name) {
      if (name == null) {
         return null;
      }

      Anim own = folder == null ? null : this.animations.get(folder + "|" + name);
      return own != null ? own : this.animations.get(name);
   }

   /// How many animations were read (log line, checks).
   public int size() {
      return this.animations.size();
   }

   // ============================================================ reading

   private static AnimationTimeline load() {
      long started = System.nanoTime();
      Map<String, Anim> animations = new HashMap<>();
      Set<String> fromOwnFolder = new HashSet<>();
      int files = readModFile(animations, fromOwnFolder);
      if (files == 0) {
         files = readClassPath(animations, fromOwnFolder);
      }

      Main.LOGGER.info("[scenes] animation timeline: {} animations from {} files in {} ms", animations.size(), files, (System.nanoTime() - started) / 1_000_000L);
      return new AnimationTimeline(animations);
   }

   /// Through NeoForge's mod file (works in a jar and in a dev run's folders). 0 if that isn't available.
   private static int readModFile(Map<String, Anim> animations, Set<String> fromOwnFolder) {
      int[] files = {0};
      try {
         var contents = net.neoforged.fml.ModList.get().getModFileById(Main.MODID).getFile().getContents();
         contents.visitContent(ROOT.substring(0, ROOT.length() - 1), (path, resource) -> {
            String relative = relative(path);
            if (relative != null) {
               try (Reader reader = resource.bufferedReader(StandardCharsets.UTF_8)) {
                  readFile(relative, reader, animations, fromOwnFolder);
                  files[0]++;
               } catch (IOException | RuntimeException exception) {
                  Main.LOGGER.warn("[scenes] animation timeline: can't read {}: {}", path, exception.toString());
               }
            }
         });
      } catch (RuntimeException | LinkageError exception) {
         Main.LOGGER.warn("[scenes] animation timeline: mod file not readable ({}), trying the class path", exception.toString());
      }

      return files[0];
   }

   /// Fallback: the folder of a known file on the class path, walked as a file system (jar, union or plain folder).
   private static int readClassPath(Map<String, Anim> animations, Set<String> fromOwnFolder) {
      URL anchor = AnimationTimeline.class.getResource("/" + ROOT + "model.animation.json");
      if (anchor == null) {
         Main.LOGGER.error("[scenes] animation timeline: no animation files found");
         return 0;
      }

      int files = 0;
      try {
         URI uri = anchor.toURI();
         Path file;
         try {
            file = Path.of(uri);
         } catch (FileSystemNotFoundException notOpen) {
            FileSystems.newFileSystem(uri, Map.of());
            file = Path.of(uri);
         }

         Path folder = file.getParent();
         List<Path> jsons;
         try (Stream<Path> walk = Files.walk(folder)) {
            jsons = walk.filter(path -> path.toString().endsWith(".json")).toList();
         }

         for (Path json : jsons) {
            String relative = folder.relativize(json).toString().replace('\\', '/');
            try (InputStream in = Files.newInputStream(json); Reader reader = new InputStreamReader(in, StandardCharsets.UTF_8)) {
               readFile(relative, reader, animations, fromOwnFolder);
               files++;
            } catch (IOException | RuntimeException exception) {
               Main.LOGGER.warn("[scenes] animation timeline: can't read {}: {}", json, exception.toString());
            }
         }
      } catch (Exception exception) {
         Main.LOGGER.error("[scenes] animation timeline: class path not readable: {}", exception.toString());
      }

      return files;
   }

   /// The path below `geckolib/animations/` of a json file (`ellie/ellie.animation.json`), or null for anything else.
   static String relative(String path) {
      String normal = path.replace('\\', '/');
      if (!normal.endsWith(".json")) {
         return null;
      }

      int at = normal.indexOf("geckolib/animations/");
      if (at < 0) {   // already relative to the animations folder, unless it is some other file of the jar
         return normal.startsWith("assets/") || normal.startsWith("data/") ? null : normal;
      }

      return normal.substring(at + "geckolib/animations/".length());
   }

   /// One animation file: every animation in it, under its name and under `<folder>|<name>`.
   static void readFile(String relative, Reader source, Map<String, Anim> animations, Set<String> fromOwnFolder) throws IOException {
      int slash = relative.indexOf('/');
      String folder = slash > 0 ? relative.substring(0, slash) : "";
      JsonReader reader = new JsonReader(source);
      if (reader.peek() != JsonToken.BEGIN_OBJECT) {
         return;
      }

      reader.beginObject();
      while (reader.hasNext()) {
         if (!"animations".equals(reader.nextName()) || reader.peek() != JsonToken.BEGIN_OBJECT) {
            reader.skipValue();
            continue;
         }

         reader.beginObject();
         while (reader.hasNext()) {
            String name = reader.nextName();
            Anim anim = readAnimation(reader);
            if (anim == null) {
               continue;
            }

            if (!folder.isEmpty()) {
               animations.put(folder + "|" + name, anim);
            }

            String[] parts = name.split("\\.");
            boolean own = parts.length > 1 && folder.equals(parts[1]);
            if (own || !fromOwnFolder.contains(name)) {
               animations.put(name, anim);
               if (own) {
                  fromOwnFolder.add(name);
               }
            }
         }

         reader.endObject();
      }

      reader.endObject();
   }

   /// One animation object: `animation_length`, `sound_effects` (a keyframe holds one effect or a list), and, only for
   /// an animation without a length, the latest bone keyframe (GeckoLib's own length then).
   private static Anim readAnimation(JsonReader reader) throws IOException {
      if (reader.peek() != JsonToken.BEGIN_OBJECT) {
         reader.skipValue();
         return null;
      }

      double length = Double.NaN;
      double latest = 0.0;
      List<Marker> markers = new ArrayList<>();
      reader.beginObject();
      while (reader.hasNext()) {
         switch (reader.nextName()) {
            case "animation_length" -> length = number(reader);
            case "sound_effects" -> {
               if (reader.peek() != JsonToken.BEGIN_OBJECT) {
                  reader.skipValue();
                  break;
               }

               reader.beginObject();
               while (reader.hasNext()) {
                  double time = time(reader.nextName());
                  if (reader.peek() == JsonToken.BEGIN_ARRAY) {
                     reader.beginArray();
                     while (reader.hasNext()) {
                        effect(reader, time, markers);
                     }

                     reader.endArray();
                  } else {
                     effect(reader, time, markers);
                  }
               }

               reader.endObject();
            }
            case "bones" -> latest = Math.max(latest, latestKeyframe(reader));
            default -> reader.skipValue();
         }
      }

      reader.endObject();
      markers.removeIf(marker -> Double.isNaN(marker.time()));
      markers.sort(Comparator.comparingDouble(Marker::time));   // stable: same time keeps file order
      if (Double.isNaN(length)) {
         for (Marker marker : markers) {
            latest = Math.max(latest, marker.time());
         }

         length = latest;
      }

      return new Anim(length, List.copyOf(markers));
   }

   private static void effect(JsonReader reader, double time, List<Marker> markers) throws IOException {
      if (reader.peek() != JsonToken.BEGIN_OBJECT) {
         reader.skipValue();
         return;
      }

      reader.beginObject();
      while (reader.hasNext()) {
         if ("effect".equals(reader.nextName()) && reader.peek() == JsonToken.STRING) {
            markers.add(new Marker(time, reader.nextString()));
         } else {
            reader.skipValue();
         }
      }

      reader.endObject();
   }

   /// The latest keyframe time of any bone channel (`"rotation": {"0.5": ...}`); static channels count 0.
   private static double latestKeyframe(JsonReader reader) throws IOException {
      double latest = 0.0;
      if (reader.peek() != JsonToken.BEGIN_OBJECT) {
         reader.skipValue();
         return latest;
      }

      reader.beginObject();
      while (reader.hasNext()) {
         reader.nextName();
         if (reader.peek() != JsonToken.BEGIN_OBJECT) {
            reader.skipValue();
            continue;
         }

         reader.beginObject();
         while (reader.hasNext()) {
            reader.nextName();
            if (reader.peek() != JsonToken.BEGIN_OBJECT) {
               reader.skipValue();
               continue;
            }

            reader.beginObject();
            while (reader.hasNext()) {
               double time = time(reader.nextName());
               if (!Double.isNaN(time)) {
                  latest = Math.max(latest, time);
               }

               reader.skipValue();
            }

            reader.endObject();
         }

         reader.endObject();
      }

      reader.endObject();
      return latest;
   }

   private static double number(JsonReader reader) throws IOException {
      JsonToken token = reader.peek();
      if (token == JsonToken.NUMBER) {
         return reader.nextDouble();
      }

      if (token == JsonToken.STRING) {
         return time(reader.nextString());
      }

      reader.skipValue();
      return Double.NaN;
   }

   private static double time(String text) {
      try {
         return Double.parseDouble(text.trim());
      } catch (NumberFormatException notATime) {
         return Double.NaN;
      }
   }
}
