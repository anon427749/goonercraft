package com.goonercraft.reskin;

import com.goonercraft.entity.BaseGirlEntity;
import com.goonercraft.entity.NpcType;
import com.goonercraft.progress.PlayerProgress;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import net.minecraft.world.entity.player.Player;

/// Skins a player owns and girls wear. A skin bought from a villager woman ([SkinShop], [com.goonercraft.networking.BuySkinPacket])
/// is unlocked at once (`/goonercraft skins all` unlocks every pack he has): it goes into the player's progress as
/// `skin:<girls>:<pack file name>` ([PlayerProgress#unlocked]). A bonded girl can then be told to wear one that fits her
/// type ([com.goonercraft.networking.SetGirlSkinPacket]); it is stored on her alone
/// ([BaseGirlEntity#SKIN]) and drawn from the player's own pack by [GirlSkinCache].
public final class GirlSkins {
   public static final String PREFIX = "skin:";

   private GirlSkins() {
   }

   /// One unlocked skin: the girls it fits (`ellie`, or `ellie/jenny`) and its pack file name.
   public record Unlocked(String girls, String pack) {
      public boolean fits(String type) {
         for (String girl : this.girls.split("/")) {
            if (girl.equalsIgnoreCase(type)) {
               return true;
            }
         }

         return false;
      }

      public String id() {
         return PREFIX + this.girls + ":" + this.pack;
      }
   }

   /// The progress id of a skin.
   public static String unlockId(String girls, String pack) {
      return new Unlocked(girls, pack).id();
   }

   /// The skins this player has unlocked, in the order they got them.
   public static List<Unlocked> unlocked(Player player) {
      List<Unlocked> skins = new ArrayList<>();
      for (String id : PlayerProgress.of(player).unlocked()) {
         if (id.startsWith(PREFIX)) {
            int split = id.indexOf(':', PREFIX.length());
            if (split > 0) {
               skins.add(new Unlocked(id.substring(PREFIX.length(), split), id.substring(split + 1)));
            }
         }
      }

      return skins;
   }

   /// A pack file name for the menus: without its extension and a leading "(1.2)" style version.
   public static String name(String pack) {
      return pack.replaceFirst("(?i)\\.(zip|rar)$", "").replaceFirst("^\\([^)]*\\)\\s*", "").trim();
   }

   /// Her type as the packs name it (`ellie`, `jenny`, ...), or "" for a girl no pack can dress.
   public static String type(BaseGirlEntity girl) {
      NpcType type = NpcType.getNpcType(girl);
      return type == null ? "" : type.name().toLowerCase(Locale.ROOT);
   }

   /// The unlocked skins of this player that fit this girl.
   public static List<Unlocked> fitting(Player player, BaseGirlEntity girl) {
      String type = type(girl);
      return unlocked(player).stream().filter(skin -> skin.fits(type)).toList();
   }
}
