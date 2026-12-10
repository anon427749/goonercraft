package com.goonercraft.networking;

import com.goonercraft.Main;
import com.goonercraft.entity.Action;
import com.goonercraft.entity.BaseGirlEntity;
import com.goonercraft.scene.ServerScenes;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import javax.annotation.Nullable;
import net.minecraft.server.level.ServerPlayer;

/// SERVER: who may change what on a girl through [ChangeDataParameterPacket]. Each key has one rule; a refused change
/// is dropped and logged once per (key, girl type, reason).
///
/// The parties:
/// - **steers**: her partner (`playerSheHasSexWith`), or the player who is her (Gender Fluid, [ServerScenes#steers]),
///   or the player whose girl body she is (`playerOwner`);
/// - **menu user**: steers, or, while she has no partner, a player within [#MENU_RANGE] blocks (her menus and talk
///   run on the client of the player in front of her, before he is her partner);
/// - **master**: the player in her `master` field (follow / stay / home).
///
/// Values are checked too (a valid action name, a number in range, a target near her), so a bad packet can't throw
/// on the server thread.
public final class GirlChangeRules {
   /// Blocks between a menu user and her (interaction reach plus the scene camera offsets).
   static final double MENU_RANGE = 10.0;
   /// Farthest a client may put her target position from where she stands.
   static final double TARGET_RANGE = 32.0;
   private static final Set<String> LOGGED = ConcurrentHashMap.newKeySet();

   private GirlChangeRules() {
   }

   /// Null when `sender` may set `key` to `value` on `girl`, else why not.
   @Nullable
   public static String refusal(BaseGirlEntity girl, @Nullable ServerPlayer sender, String key, String value) {
      if (sender == null || sender.isRemoved() || sender.level() != girl.level()) {
         return "not in her level";
      }

      value = value == null ? "null" : value;
      switch (key) {
         case "currentAction":
            if (!isAction(value)) {
               return "unknown action";
            }

            if (!ServerScenes.acceptsClientAction(girl, sender, value)) {   // logs itself
               return "server step";
            }

            return menuUser(girl, sender) || master(girl, sender) ? null : "not her partner";
         case "animationFollowUp":   // the scene / talk chosen in her menu, a rider's move (Amalyth)
         case "sceneVariant":
         case "shouldbeattargetpos":
            return menuUser(girl, sender) ? null : "not her partner";
         case "targetPos":
            if (!menuUser(girl, sender)) {
               return "not her partner";
            }

            String[] parts = value.split("f");
            try {
               double dx = Double.parseDouble(parts[0]) - girl.getX();
               double dy = Double.parseDouble(parts[1]) - girl.getY();
               double dz = Double.parseDouble(parts[2]) - girl.getZ();
               return dx * dx + dy * dy + dz * dz <= TARGET_RANGE * TARGET_RANGE ? null : "target too far";
            } catch (RuntimeException e) {
               return "bad position";
            }
         case "currentModel":   // strip / dress in her menu
            return !isInt(value, 0, 15) ? "bad outfit" : menuUser(girl, sender) ? null : "not her partner";
         case "playerSheHasSexWith":
            // a client claims her for itself or lets her go; never sets another player, never takes her from one
            UUID partner = girl.getInteractionPlayerUUID();
            boolean free = partner == null || partner.equals(sender.getUUID()) || steers(girl, sender);
            if ("null".equals(value)) {
               return free ? null : "she is someone else's";
            }

            if (!value.equals(sender.getUUID().toString())) {
               return "another player";
            }

            return free && near(girl, sender) ? null : "she is someone else's";
         case "master":
            // claim (own id) while she has no master, or let her go when you are her master
            String master = girl.getEntityData().get(BaseGirlEntity.MASTER);
            boolean noMaster = master == null || master.isEmpty();
            if (value.isEmpty()) {
               return noMaster || master(girl, sender) ? null : "not her master";
            }

            if (!value.equals(sender.getUUID().toString())) {
               return "another player";
            }

            return (noMaster || master(girl, sender)) && near(girl, sender) ? null : "not her master";
         case "walk speed":
            if (!isWalkState(value)) {
               return "bad walk state";
            }

            String current = girl.getEntityData().get(BaseGirlEntity.MASTER);
            return master(girl, sender) || (current == null || current.isEmpty()) && menuUser(girl, sender) ? null : "not her master";
         case "galathStrip":   // his Galath's strip / dress from her menu
            return master(girl, sender) ? null : "not her master";
         case "joinRequest":   // a player asks to join her scene with someone else (JoinScenes)
            return com.goonercraft.entity.JoinScenes.refusal(girl, sender);
         case "joinLeave":   // the joiner leaves it
         case "joinFinish":   // or finishes in her mouth
            return sender.getUUID().equals(com.goonercraft.entity.JoinScenes.joiner(girl)) ? null : "not her joiner";
         case "creativeScene":   // a creative player starts a wild girl's scene from her menu
            // also a tamed bee's scene from her menu (she does it whenever he asks)
            boolean tamedBee = girl instanceof com.goonercraft.entity.BeeEntity bee && bee.isTamed();
            if (!(sender.isCreative() && girl.wildGirl() || tamedBee) || !girl.creativeScenes().contains(value)) {
               return "not a creative test";
            }

            return girl.getInteractionPlayerUUID() == null && girl.getCurrentAction() == Action.NULL && near(girl, sender) ? null : "she is busy";
         case "frostbite":   // a thrust inside the snow / blaze girl (her partner's client)
         case "scorch":
            return steers(girl, sender) ? null : "not her partner";
         case "villagerFollow":   // she follows the player who asked (or stops)
            if (!value.isEmpty() && !"null".equals(value) && !value.equals(sender.getUUID().toString())) {
               return "another player";
            }

            return near(girl, sender) ? null : "too far";
         default:
            return "unknown key";
      }
   }

   /// Logs a refused change once per key, girl type and reason.
   public static void logRefused(BaseGirlEntity girl, ServerPlayer sender, String key, String value, String reason) {
      if (LOGGED.add(key + "|" + girl.getClass().getSimpleName() + "|" + reason)) {
         Main.LOGGER.warn("[packets] refused {} = {} on {} from {}: {}", key, value, girl.getDisplayNameText(),
            sender == null ? "?" : sender.getName().getString(), reason);
      }
   }

   static boolean steers(BaseGirlEntity girl, ServerPlayer sender) {
      return ServerScenes.steers(girl, sender) || sender.getUUID().equals(girl.playerOwner());
   }

   static boolean menuUser(BaseGirlEntity girl, ServerPlayer sender) {
      return steers(girl, sender) || girl.getInteractionPlayerUUID() == null && near(girl, sender);
   }

   static boolean master(BaseGirlEntity girl, ServerPlayer sender) {
      return sender.getUUID().toString().equals(girl.getEntityData().get(BaseGirlEntity.MASTER));
   }

   static boolean near(BaseGirlEntity girl, ServerPlayer sender) {
      return sender.distanceToSqr(girl) <= MENU_RANGE * MENU_RANGE;
   }

   static boolean isAction(String value) {
      try {
         Action.valueOf(value);
         return true;
      } catch (IllegalArgumentException e) {
         return false;
      }
   }

   static boolean isWalkState(String value) {
      try {
         BaseGirlEntity.BaseGirlEntityState.valueOf(value);
         return true;
      } catch (IllegalArgumentException e) {
         return false;
      }
   }

   static boolean isInt(String value, int min, int max) {
      try {
         int v = Integer.parseInt(value);
         return v >= min && v <= max;
      } catch (NumberFormatException e) {
         return false;
      }
   }
}
