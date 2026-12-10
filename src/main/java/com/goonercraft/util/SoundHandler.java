package com.goonercraft.util;

import com.goonercraft.Main;
import com.goonercraft.PortRegistries;
import java.lang.reflect.Field;
import java.util.HashMap;
import java.util.Locale;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvent;

/**
 * <b>Role.</b> Sound-event arrays for every girl/effect, registered into
 * {@link ForgeRegistries.SOUND_EVENTS} by {@link #registerSounds()} via
 * reflection over the class fields. {@link #randomSound(SoundEvent[])} picks a
 * random variant without repeating the same one twice in a row (per-array
 * history in {@code lastRandomSound}).
 * <p>
 * <b>Pitfall.</b> The registry-name derivation ({@code FIELD_NAME.toLowerCase()
 * with '_'->'.'} plus the field's own name as the suffix) is load-bearing —
 * renaming a field changes the sound path and breaks the sound files. Array
 * sizes must match the number of audio files per sound.
 */
public class SoundHandler {
   /// Recorded sound effects (tools/sfx_import.py): one event each, `sfx.<name>` in sounds.json lists its variants
   /// (the sound engine picks one per play); markers use `goonercraft:sfx.<name>`.
   public static final SoundEvent[] SFX_SPLURT = new SoundEvent[1];
   public static final SoundEvent[] SFX_CUM_IN = new SoundEvent[1];
   public static final SoundEvent[] SFX_SQUISH = new SoundEvent[1];
   public static final SoundEvent[] SFX_FILL = new SoundEvent[1];
   public static final SoundEvent[] SFX_STROKE = new SoundEvent[1];
   public static final SoundEvent[] SFX_PLAP_WET = new SoundEvent[1];
   public static final SoundEvent[] SFX_PLAP_DRY = new SoundEvent[1];
   public static final SoundEvent[] SFX_PULLOUT = new SoundEvent[1];
   public static final SoundEvent[] SFX_FINGERING = new SoundEvent[1];
   public static final SoundEvent[] SFX_WET_THRUST = new SoundEvent[1];
   public static final SoundEvent[] MISC_PLOB = new SoundEvent[1];
   public static final SoundEvent[] MISC_BELLJINGLE = new SoundEvent[1];
   public static final SoundEvent[] MISC_BEDRUSTLE = new SoundEvent[2];
   public static final SoundEvent[] MISC_SLAP = new SoundEvent[2];
   public static final SoundEvent[] MISC_TOUCH = new SoundEvent[2];
   public static final SoundEvent[] MISC_POUNDING = new SoundEvent[35];
   public static final SoundEvent[] MISC_SMALLINSERTS = new SoundEvent[5];
   public static final SoundEvent[] MISC_INSERTS = new SoundEvent[5];
   public static final SoundEvent[] MISC_CUMINFLATION = new SoundEvent[1];
   public static final SoundEvent[] MISC_SCREAM = new SoundEvent[2];
   public static final SoundEvent[] MISC_FART = new SoundEvent[3];
   public static final SoundEvent[] MISC_JUMP = new SoundEvent[1];
   public static final SoundEvent[] MISC_EAT = new SoundEvent[3];
   public static final SoundEvent[] MISC_SLIDE = new SoundEvent[7];
   public static final SoundEvent[] GIRLS_JENNY_AFTERSESSIONMOAN = new SoundEvent[5];
   public static final SoundEvent[] GIRLS_JENNY_AHH = new SoundEvent[10];
   public static final SoundEvent[] GIRLS_JENNY_BJMOAN = new SoundEvent[13];
   public static final SoundEvent[] GIRLS_JENNY_GIGGLE = new SoundEvent[5];
   public static final SoundEvent[] GIRLS_JENNY_HAPPYOH = new SoundEvent[3];
   public static final SoundEvent[] GIRLS_JENNY_HEAVYBREATHING = new SoundEvent[8];
   public static final SoundEvent[] GIRLS_JENNY_HMPH = new SoundEvent[5];
   public static final SoundEvent[] GIRLS_JENNY_HUH = new SoundEvent[2];
   public static final SoundEvent[] GIRLS_JENNY_LIGHTBREATHING = new SoundEvent[12];
   public static final SoundEvent[] GIRLS_JENNY_LIPSOUND = new SoundEvent[10];
   public static final SoundEvent[] GIRLS_JENNY_MMM = new SoundEvent[9];
   public static final SoundEvent[] GIRLS_JENNY_MOAN = new SoundEvent[8];
   public static final SoundEvent[] GIRLS_JENNY_SADOH = new SoundEvent[2];
   public static final SoundEvent[] GIRLS_JENNY_SIGH = new SoundEvent[2];
   /// Elliot's voice (JeeJoLeeL, from A2's Elliot packs; tools/elliot_import.py).
   public static final SoundEvent[] GIRLS_ELLIOT_AFTERSESSIONMOAN = new SoundEvent[5];
   public static final SoundEvent[] GIRLS_ELLIOT_AHH = new SoundEvent[10];
   public static final SoundEvent[] GIRLS_ELLIOT_BJMOAN = new SoundEvent[13];
   public static final SoundEvent[] GIRLS_ELLIOT_GIGGLE = new SoundEvent[5];
   public static final SoundEvent[] GIRLS_ELLIOT_HAPPYOH = new SoundEvent[3];
   public static final SoundEvent[] GIRLS_ELLIOT_HEAVYBREATHING = new SoundEvent[8];
   public static final SoundEvent[] GIRLS_ELLIOT_HMPH = new SoundEvent[4];
   public static final SoundEvent[] GIRLS_ELLIOT_HUH = new SoundEvent[2];
   public static final SoundEvent[] GIRLS_ELLIOT_LIGHTBREATHING = new SoundEvent[12];
   public static final SoundEvent[] GIRLS_ELLIOT_LIPSOUND = new SoundEvent[10];
   public static final SoundEvent[] GIRLS_ELLIOT_MMM = new SoundEvent[9];
   public static final SoundEvent[] GIRLS_ELLIOT_MOAN = new SoundEvent[8];
   public static final SoundEvent[] GIRLS_ELLIOT_SADOH = new SoundEvent[2];
   public static final SoundEvent[] GIRLS_ELLIOT_SIGH = new SoundEvent[2];
   public static final SoundEvent[] GIRLS_ELLIE_AFTERSESSIONMOAN = new SoundEvent[5];
   public static final SoundEvent[] GIRLS_ELLIE_AHH = new SoundEvent[10];
   public static final SoundEvent[] GIRLS_ELLIE_BJMOAN = new SoundEvent[13];
   public static final SoundEvent[] GIRLS_ELLIE_GIGGLE = new SoundEvent[5];
   public static final SoundEvent[] GIRLS_ELLIE_HAPPYOH = new SoundEvent[3];
   public static final SoundEvent[] GIRLS_ELLIE_HEAVYBREATHING = new SoundEvent[8];
   public static final SoundEvent[] GIRLS_ELLIE_HMPH = new SoundEvent[4];
   public static final SoundEvent[] GIRLS_ELLIE_HUH = new SoundEvent[2];
   public static final SoundEvent[] GIRLS_ELLIE_LIGHTBREATHING = new SoundEvent[8];
   public static final SoundEvent[] GIRLS_ELLIE_LIPSOUND = new SoundEvent[10];
   public static final SoundEvent[] GIRLS_ELLIE_MMM = new SoundEvent[9];
   public static final SoundEvent[] GIRLS_ELLIE_MOAN = new SoundEvent[9];
   public static final SoundEvent[] GIRLS_ELLIE_SADOH = new SoundEvent[2];
   public static final SoundEvent[] GIRLS_ELLIE_SIGH = new SoundEvent[2];
   public static final SoundEvent[] GIRLS_ELLIE_COMETOMOMMY = new SoundEvent[2];
   public static final SoundEvent[] GIRLS_ELLIE_GOODBOY = new SoundEvent[2];
   public static final SoundEvent[] GIRLS_ELLIE_MOMMYHORNY = new SoundEvent[2];
   public static final SoundEvent[] GIRLS_BIA_AHH = new SoundEvent[8];
   public static final SoundEvent[] GIRLS_BIA_BJMOAN = new SoundEvent[5];
   public static final SoundEvent[] GIRLS_BIA_BREATH = new SoundEvent[4];
   public static final SoundEvent[] GIRLS_BIA_GIGGLE = new SoundEvent[3];
   public static final SoundEvent[] GIRLS_BIA_HEY = new SoundEvent[4];
   public static final SoundEvent[] GIRLS_BIA_HUH = new SoundEvent[3];
   public static final SoundEvent[] GIRLS_BIA_MMM = new SoundEvent[8];
   public static final SoundEvent[] GIRLS_LUNA_AHH = new SoundEvent[18];
   public static final SoundEvent[] GIRLS_LUNA_CUTENYA = new SoundEvent[12];
   public static final SoundEvent[] GIRLS_LUNA_HAPPYOH = new SoundEvent[8];
   public static final SoundEvent[] GIRLS_LUNA_HMPH = new SoundEvent[6];
   public static final SoundEvent[] GIRLS_LUNA_HORNINYA = new SoundEvent[10];
   public static final SoundEvent[] GIRLS_LUNA_HUH = new SoundEvent[5];
   public static final SoundEvent[] GIRLS_LUNA_LIGHTBREATHING = new SoundEvent[25];
   public static final SoundEvent[] GIRLS_LUNA_MMM = new SoundEvent[8];
   public static final SoundEvent[] GIRLS_LUNA_MOAN = new SoundEvent[10];
   public static final SoundEvent[] GIRLS_LUNA_SADOH = new SoundEvent[7];
   public static final SoundEvent[] GIRLS_LUNA_SIGH = new SoundEvent[8];
   public static final SoundEvent[] GIRLS_LUNA_SINGING = new SoundEvent[8];
   public static final SoundEvent[] GIRLS_LUNA_GIGGLE = new SoundEvent[15];
   public static final SoundEvent[] GIRLS_LUNA_OUU = new SoundEvent[13];
   public static final SoundEvent[] GIRLS_LUNA_OWO = new SoundEvent[8];
   public static final SoundEvent[] GIRLS_ALLIE_AFTERSESSIONMOAN = new SoundEvent[4];
   public static final SoundEvent[] GIRLS_ALLIE_AHH = new SoundEvent[10];
   public static final SoundEvent[] GIRLS_ALLIE_BJMOAN = new SoundEvent[14];
   public static final SoundEvent[] GIRLS_ALLIE_GIGGLE = new SoundEvent[5];
   public static final SoundEvent[] GIRLS_ALLIE_HAPPYOH = new SoundEvent[3];
   public static final SoundEvent[] GIRLS_ALLIE_HEAVYBREATHING = new SoundEvent[8];
   public static final SoundEvent[] GIRLS_ALLIE_HMPH = new SoundEvent[5];
   public static final SoundEvent[] GIRLS_ALLIE_HUH = new SoundEvent[2];
   public static final SoundEvent[] GIRLS_ALLIE_LIGHTBREATHING = new SoundEvent[11];
   public static final SoundEvent[] GIRLS_ALLIE_LIPSOUND = new SoundEvent[14];
   public static final SoundEvent[] GIRLS_ALLIE_MMM = new SoundEvent[10];
   public static final SoundEvent[] GIRLS_ALLIE_MOAN = new SoundEvent[8];
   public static final SoundEvent[] GIRLS_ALLIE_SADOH = new SoundEvent[2];
   public static final SoundEvent[] GIRLS_ALLIE_SIGH = new SoundEvent[2];
   public static final SoundEvent[] GIRLS_ALLIE_SCAWY = new SoundEvent[3];
   public static final SoundEvent[] GIRLS_KOBOLD_BJMOAN = new SoundEvent[10];
   public static final SoundEvent[] GIRLS_KOBOLD_GIGGLE = new SoundEvent[4];
   public static final SoundEvent[] GIRLS_KOBOLD_HAA = new SoundEvent[7];
   public static final SoundEvent[] GIRLS_KOBOLD_HEYMASTER = new SoundEvent[6];
   public static final SoundEvent[] GIRLS_KOBOLD_INTERESTED = new SoundEvent[3];
   public static final SoundEvent[] GIRLS_KOBOLD_LIGHTBREATHING = new SoundEvent[12];
   public static final SoundEvent[] GIRLS_KOBOLD_MASTER = new SoundEvent[6];
   public static final SoundEvent[] GIRLS_KOBOLD_MOAN = new SoundEvent[10];
   public static final SoundEvent[] GIRLS_KOBOLD_ORGASM = new SoundEvent[4];
   public static final SoundEvent[] GIRLS_KOBOLD_SAD = new SoundEvent[3];
   public static final SoundEvent[] GIRLS_KOBOLD_YEP = new SoundEvent[7];
   public static final SoundEvent[] MISC_FLAP = new SoundEvent[4];
   public static final SoundEvent[] MISC_SHATTER = new SoundEvent[1];
   public static final SoundEvent[] MISC_WEOWEO = new SoundEvent[4];
   public static final SoundEvent[] MISC_BEEW = new SoundEvent[3];
   public static final SoundEvent[] MISC_CLAP = new SoundEvent[1];
   public static final SoundEvent[] GIRLS_GALATH_AHH = new SoundEvent[8];
   public static final SoundEvent[] GIRLS_GALATH_BREATHING = new SoundEvent[7];
   public static final SoundEvent[] GIRLS_GALATH_DIALOG = new SoundEvent[6];
   public static final SoundEvent[] GIRLS_GALATH_GIGGLE = new SoundEvent[4];
   public static final SoundEvent[] GIRLS_GALATH_HMPH = new SoundEvent[3];
   public static final SoundEvent[] GIRLS_GALATH_HUH = new SoundEvent[3];
   public static final SoundEvent[] GIRLS_GALATH_LIGHTCHARGE = new SoundEvent[5];
   public static final SoundEvent[] GIRLS_GALATH_MOAN = new SoundEvent[8];
   public static final SoundEvent[] GIRLS_GALATH_STRONGCHARGE = new SoundEvent[4];
   public static final SoundEvent[] GIRLS_GALATH_UUH = new SoundEvent[7];
   public static final SoundEvent[] GIRLS_GALATH_ORGASM = new SoundEvent[5];
   public static final SoundEvent[] GIRLS_GALATH_AAA = new SoundEvent[2];
   static HashMap<SoundEvent, Integer> lastRandomSound = new HashMap<>();

   public static void registerSounds() {
      registerVoices();
      for (Field field : SoundHandler.class.getDeclaredFields()) {
         Class fieldType = field.getType();
         if (fieldType.isArray() && fieldType.getComponentType() == SoundEvent.class) {
            SoundEvent[] soundEvents;
            try {
               soundEvents = (SoundEvent[])field.get(null);
            } catch (Exception exception) {
               Main.LOGGER.error("Error registering sound: " + exception.getMessage());
               continue;
            }

            if (field.getName().startsWith("SFX_")) {   // one event with its variants in sounds.json
               final SoundEvent[] target = soundEvents;
               registerSounds("sfx." + field.getName().substring(4).toLowerCase(Locale.ROOT), event -> target[0] = event);
               continue;
            }

            String soundName = field.getName().toLowerCase().replace("_", ".");
            String[] parts = soundName.split("\\.");
            String category = parts.length > 2 ? parts[2] : parts[1];

            for (int i = 0; i < soundEvents.length; i++) {
               final SoundEvent[] target = soundEvents;
               final int slot = i;
               registerSounds(String.format("%s.%s%s", soundName, category, i), event -> target[slot] = event);
            }
         }
      }
   }

   /// The new girls' voices (tools/voice_import.py): every event listed in `assets/goonercraft/voices.json`
   /// (`voice.<girl>.<category>`, its variants in sounds.json). Scene markers find them in the sound registry.
   static void registerVoices() {
      try (java.io.InputStream in = SoundHandler.class.getResourceAsStream("/assets/goonercraft/voices.json")) {
         if (in == null) {
            return;
         }

         com.google.gson.JsonObject root = com.google.gson.JsonParser.parseReader(new java.io.InputStreamReader(in, java.nio.charset.StandardCharsets.UTF_8)).getAsJsonObject();
         for (com.google.gson.JsonElement event : root.getAsJsonArray("events")) {
            registerSounds(event.getAsString(), sound -> { });
         }
      } catch (Exception exception) {
         Main.LOGGER.error("Could not register the voices: " + exception.getMessage());
      }
   }

   /// The array slots are filled when the sound registry is built (shortly after mod construction).
   public static void registerSounds(String soundName, java.util.function.Consumer<SoundEvent> sink) {
      // 1.12 lower-cased resource paths automatically; 26.3 rejects upper case.
      String path = soundName.toLowerCase(Locale.ROOT);
      Identifier location = Identifier.fromNamespaceAndPath("goonercraft", path);
      PortRegistries.SOUND_EVENTS.register(path, () -> {
         SoundEvent soundEvent = SoundEvent.createVariableRangeEvent(location);
         sink.accept(soundEvent);
         return soundEvent;
      });
   }

   public static SoundEvent randomSound(SoundEvent[] sounds) {
      lastRandomSound.putIfAbsent(sounds[0], -69);
      int attempts = 0;

      int index;
      do {
         index = Reference.RANDOM.nextInt(sounds.length);
      } while (++attempts < 10 && index == lastRandomSound.get(sounds[0]));

      lastRandomSound.replace(sounds[0], index);
      return sounds[index];
   }

}
