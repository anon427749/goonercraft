package com.goonercraft.girl;

import com.goonercraft.entity.ElliotEntity;

/// He or she: Elliot is a boy (a femboy, but he), every other character a girl. The shared texts that talk about
/// whoever you are with ("Draw on her", "She has no scenes", her idle lines...) have a `.he` twin in the lang file;
/// [#key] picks it for him.
public final class Pronouns {
   private Pronouns() {
   }

   /// Whether this is a he: an Elliot entity, or his id (`elliot`, `goonercraft:elliot`, `entity.goonercraft.elliot`).
   public static boolean male(Object who) {
      if (who instanceof ElliotEntity) {
         return true;
      }

      if (who instanceof CharSequence id) {
         String s = id.toString();
         return s.equals("elliot") || s.endsWith(":elliot") || s.endsWith(".elliot");
      }

      return false;
   }

   /// `key` for her, `key.he` for him.
   public static String key(Object who, String key) {
      return male(who) ? key + ".he" : key;
   }
}
