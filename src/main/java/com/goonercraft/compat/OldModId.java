package com.goonercraft.compat;

import com.goonercraft.Main;
import com.mojang.serialization.Codec;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.stream.Stream;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.level.storage.ValueInput;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.RegisterEvent;

/// The mod was called `sexmod` before GoonerCraft: worlds, game folders and configs made with that build keep the old
/// name in registry ids, saved-data files, NBT keys and folder names. Everything that still reads them goes through here.
///
/// - Registry ids: every [DeferredRegister] made with [#track] gets an alias `sexmod:<path>` -> `goonercraft:<path>`
///   for each of its entries ([#listen]), so items, blocks, entities, effects, attachments... of an old world load.
/// - Files in the game folder (`sexmod/`, `sexmod_map/`, `config/sexmod.json`, ...): moved once at startup ([#moveGameFiles]).
/// - Saved data (`<world>/data/sexmod/sexmod_x.dat`): copied to the new name when only the old one is there
///   ([#savedData]). The old story file (`sexmod_story.json`) is read by [OldSaveFiles#story].
/// - NBT keys our own code wrote (`sexmod:master`, `sexmodRubs`): read through [#key], or renamed in place by
///   [#upgradeKeys] where the tag is ours to change.
/// - Ids saved inside strings (scene and quest ids in the player's progress): [#fixIds] / [#STRING].
public final class OldModId {
   public static final String OLD = "sexmod";
   private static final List<DeferredRegister<?>> REGISTERS = new CopyOnWriteArrayList<>();
   private static final Set<Path> CHECKED = ConcurrentHashMap.newKeySet();

   private OldModId() {
   }

   // ---- registry aliases ----

   /// Remembers a register of the mod so [#listen] can alias its entries. Wrap every `DeferredRegister.create...` in it.
   public static <R extends DeferredRegister<?>> R track(R register) {
      REGISTERS.add(register);
      return register;
   }

   /// Main constructor: right before each register's own [RegisterEvent] handler (which applies its aliases), alias
   /// every entry it has by then under the old mod id. Entries are all added in static init / the constructor.
   /// Also renames the old keys in a player's persistent data (`sexmod:GenderFluid`, `sexmodAllieInUse`, the Galath
   /// coin times) when he logs in, before the mod's own login handlers read them.
   public static void listen(IEventBus modBus) {
      NeoForge.EVENT_BUS.addListener(EventPriority.HIGHEST, PlayerEvent.PlayerLoggedInEvent.class,
         event -> upgradeKeys(event.getEntity().getPersistentData()));
      modBus.addListener(EventPriority.HIGHEST, RegisterEvent.class, event -> {
         for (DeferredRegister<?> register : REGISTERS) {
            if (register.getRegistryKey().equals(event.getRegistryKey())) {
               for (DeferredHolder<?, ?> holder : register.getEntries()) {
                  register.addAlias(Identifier.fromNamespaceAndPath(OLD, holder.getId().getPath()), holder.getId());
               }
            }
         }
      });
   }

   // ---- NBT keys ----

   /// The old twin of one of our keys: `goonercraft:master` -> `sexmod:master`, `goonercraftRubs` -> `sexmodRubs`.
   public static String oldKey(String key) {
      return key.startsWith(Main.MODID) ? OLD + key.substring(Main.MODID.length()) : key;
   }

   /// The key to read from `tag`: `key` itself, or its old twin when only that one is there (saved before the rename).
   public static String key(CompoundTag tag, String key) {
      if (tag == null || tag.contains(key)) {
         return key;
      }

      String old = oldKey(key);
      return tag.contains(old) ? old : key;
   }

   /// [#key] for an entity's saved data.
   public static String key(ValueInput input, String key) {
      if (input.read(key, Codec.PASSTHROUGH).isPresent()) {
         return key;
      }

      String old = oldKey(key);
      return !old.equals(key) && input.read(old, Codec.PASSTHROUGH).isPresent() ? old : key;
   }

   /// Renames every top-level `sexmod...` key of `tag` to its `goonercraft...` name (unless that one is already there).
   /// For tags our code owns and changes in place: a saved-data copy, the player's persistent data at login.
   public static CompoundTag upgradeKeys(CompoundTag tag) {
      if (tag == null) {
         return null;
      }

      List<String> old = new ArrayList<>();
      for (String key : tag.keySet()) {
         if (key.startsWith(OLD)) {
            old.add(key);
         }
      }

      for (String key : old) {
         Tag value = tag.get(key);
         tag.remove(key);
         String renamed = Main.MODID + key.substring(OLD.length());
         if (!tag.contains(renamed) && value != null) {
            tag.put(renamed, value);
         }
      }

      return tag;
   }

   // ---- ids inside saved strings ----

   /// `sexmod:x` -> `goonercraft:x` anywhere in a saved string (`scene:sexmod:jenny/blowjob`).
   public static String fixIds(String saved) {
      return saved.contains(OLD + ":") ? saved.replace(OLD + ":", Main.MODID + ":") : saved;
   }

   /// A string codec that reads old ids as new ones (and writes strings unchanged).
   public static final Codec<String> STRING = Codec.STRING.xmap(OldModId::fixIds, s -> s);

   // ---- files ----

   /// Startup (Main constructor): moves what the old build kept in the game folder to the new names. A folder whose
   /// new name exists already gets the old one's missing files merged in.
   public static void moveGameFiles() {
      move(Path.of(OLD), Path.of(Main.MODID));                                         // dontAskAgain, locked, custom_models, reskins, futa
      move(Path.of(OLD + "_map"), Path.of(Main.MODID + "_map"));                       // the explored map (client)
      move(Path.of(OLD + "_custom_models"), Path.of(Main.MODID + "_custom_models"));   // models a server hands out
      move(Path.of(Main.MODID, "custom_models", OLD + "_custom_models"),               // a dedicated server's own model key
         Path.of(Main.MODID, "custom_models", Main.MODID + "_custom_models"));
      move(Path.of("config", OLD + ".json"), Path.of("config", Main.MODID + ".json"));
      move(Path.of("config", OLD + "-client.toml"), Path.of("config", Main.MODID + "-client.toml"));
      renameKeyBindings(Path.of("options.txt"));
   }

   /// The player's key bindings are saved by their name (`key_key.sexmod.index:key.keyboard.j`). Mods are constructed
   /// before the game reads options.txt, so renaming them here keeps his bindings.
   static void renameKeyBindings(Path options) {
      try {
         if (!Files.exists(options)) {
            return;
         }

         String text = Files.readString(options);
         String old = "key_key." + OLD + ".";
         String now = "key_key." + Main.MODID + ".";
         if (text.contains(old) && !text.contains(now)) {
            Files.writeString(options, text.replace(old, now));
            Main.LOGGER.info("[goonercraft] renamed the old key bindings in {}", options);
         }
      } catch (IOException exception) {
         Main.LOGGER.error("[goonercraft] can't rename the key bindings in {}: {}", options, exception.getMessage());
      }
   }

   /// Saved data: copies `data/sexmod/<old path>.dat` to the file of `id` the first time it is loaded, when only the old
   /// one exists (the old file stays as a backup). The old path is `id`'s with `goonercraft` swapped for `sexmod`.
   public static void savedData(MinecraftServer server, Identifier id) {
      Path data = server.getWorldPath(LevelResource.DATA);
      Path now = data.resolve(id.getNamespace()).resolve(id.getPath() + ".dat");
      Path old = data.resolve(OLD).resolve(oldKey(id.getPath()) + ".dat");
      copyOnce(old, now);
   }

   private static void copyOnce(Path old, Path now) {
      if (!CHECKED.add(now.toAbsolutePath())) {
         return;
      }

      try {
         if (!Files.exists(now) && Files.exists(old)) {
            Files.createDirectories(now.toAbsolutePath().getParent());
            Files.copy(old, now);
            Main.LOGGER.info("[goonercraft] read {} from the old file {}", now, old);
         }
      } catch (IOException exception) {
         Main.LOGGER.error("[goonercraft] can't copy {} to {}: {}", old, now, exception.getMessage());
      }
   }

   private static void move(Path old, Path now) {
      if (!Files.exists(old)) {
         return;
      }

      try {
         if (!Files.exists(now)) {
            if (now.toAbsolutePath().getParent() != null) {
               Files.createDirectories(now.toAbsolutePath().getParent());
            }

            Files.move(old, now);
            Main.LOGGER.info("[goonercraft] moved {} to {}", old, now);
         } else if (Files.isDirectory(old) && Files.isDirectory(now)) {
            try (Stream<Path> children = Files.list(old)) {
               for (Path child : children.toList()) {
                  move(child, now.resolve(child.getFileName().toString()));
               }
            }

            try (Stream<Path> left = Files.list(old)) {
               if (left.findAny().isEmpty()) {
                  Files.delete(old);
               }
            }
         }
      } catch (IOException exception) {
         Main.LOGGER.error("[goonercraft] can't move {} to {}: {}", old, now, exception.getMessage());
      }
   }
}
