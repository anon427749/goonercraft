package com.goonercraft.entity;

import com.goonercraft.compat.PortSide;
import com.goonercraft.util.ServerWhitelistManager;
import java.util.AbstractMap.SimpleEntry;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map.Entry;
import java.util.UUID;

/// A girl's model parts: the part id lists (her DNA for the npc-only girls, [AbstractNpcOnlyEntity#APPEARANCE_DNA]),
/// the slider data the clothing / body screens edit, and the custom model code (the `#` separated part set, filtered
/// by the server's whitelist). The girl keeps the data; [BaseGirlEntity] keeps the old method names as delegates.
public final class GirlParts {
   private GirlParts() {
   }

   public static String encodePartIdList(List<Integer> parts) {
      StringBuilder sb = new StringBuilder();

      for (int part : parts) {
         sb.append(part);
         sb.append("-");
      }

      return sb.toString();
   }

   public static List<Integer> decodePartIdList(String code) {
      ArrayList<Integer> ids = new ArrayList<>();
      String[] tokens = code.split("-");

      for (String token : tokens) {
         ids.add(Integer.parseInt(token));
      }

      return ids;
   }

   public static List<Integer> getAllPartIdsForGirl(UUID uuid) {
      BaseGirlEntity girl = PortSide.onServerThread() ? GirlLookup.getServerGirlEntity(uuid) : GirlLookup.getClientGirlEntity(uuid);
      // NULL-GUARD: for a freshly constructed / unregistered entity the registry
      // lookup returns null — the caller falls back to this-girl data instead of NPE.
      if (girl == null) return new ArrayList<>();
      ArrayList<Integer> parts = new ArrayList<>(girl.getBasePartIdList());
      if (girl instanceof AbstractNpcOnlyEntity) {
         String dna = girl.getEntityData().get(girl.portPartsKey());
         parts.addAll(decodePartIdList(dna == null ? "" : dna));
      }

      return parts;
   }

   public static String encodeCustomParts(HashSet<String> parts) {
      if (parts == null) {
         return "";
      }

      if (parts.isEmpty()) {
         return "";
      }

      StringBuilder builder = new StringBuilder();

      for (String part : parts) {
         builder.append(part);
         builder.append("#");
      }

      return builder.toString();
   }

   public static boolean isPartEnabled(BaseGirlEntity girl, int index) {
      ArrayList<Integer> parts = girl.getCustomPartIdList();
      return parts.size() - 1 < index ? false : parts.get(index) == 101;
   }

   public static List<Entry<BoneType, Entry<List<String>, Integer>>> buildCustomPartsData(BaseGirlEntity girl, UUID uuid) {
      if (girl.customPartsData != null) {
         return girl.customPartsData;
      }

      ArrayList<Integer> parts = girl.getCustomPartIdList();
      if (parts.isEmpty()) {
         girl.customPartsData = new ArrayList<>();
         return girl.customPartsData;
      }

      // Read the current values from THIS entity (works for preview girls that are
      // not in any registry). Fall back gracefully if allParts is short.
      List<Integer> allParts = currentPartValues(girl);
      List<Entry<BoneType, Entry<List<String>, Integer>>> data = new ArrayList<>();
      for (int i = 0; i < parts.size(); i++) {
         int cur = (allParts != null && i < allParts.size() && allParts.get(i) != null)
            ? allParts.get(i).intValue()
            : 0;
         data.add(new SimpleEntry<>(BoneType.GIRL_SPECIFIC, new SimpleEntry<>(getPartNames(girl, parts.get(i)), cur)));
      }

      girl.customPartsData = data;
      return data;
   }

   /** Current part values directly from this entity's own data (no registry needed). */
   private static List<Integer> currentPartValues(BaseGirlEntity girl) {
      ArrayList<Integer> out = new ArrayList<>();
      try {
         out.addAll(girl.getBasePartIdList());
      } catch (Throwable t) { }
      try {
         if (girl instanceof AbstractNpcOnlyEntity) {
            String dna = girl.getEntityData().get(girl.portPartsKey());
            out.addAll(decodePartIdList(dna == null ? "" : dna));
         }
      } catch (Throwable t) { }
      return out;
   }

   public static void setCustomPartValue(BaseGirlEntity girl, int index, int value) {
      if (girl.customPartsData != null) {
         if (girl.customPartsData.size() - 1 >= index) {
            Entry<BoneType, Entry<List<String>, Integer>> entry = girl.customPartsData.get(index);
            entry.getValue().setValue(value);
            girl.customPartsData.set(index, entry);
         }
      }
   }

   private static List<String> getPartNames(BaseGirlEntity girl, int count) {
      ArrayList<String> names = new ArrayList<>();

      for (int i = 0; i < count; i++) {
         names.add("");
      }

      return names;
   }

   public static HashSet<String> getCustomPartsSet(BaseGirlEntity girl) {
      String code = girl.getCustomModelCode();
      String[] parts = code.split("#");
      HashSet<String> set = new HashSet<>();

      for (String part : parts) {
         if (!"".equals(part) && !"cross".equals(part)) {
            set.add(part);
         }
      }

      return set;
   }

   /**
    * Removes server-whitelisted custom parts from the girl's model code and
    * persists the filtered set (SERVER side; respects ServerWhitelistManager).
    */
   public static void updateCustomModelParts(BaseGirlEntity girl) {
      if (ServerWhitelistManager.isLoaded) {
         HashSet<String> parts = girl.getCustomPartsSet();
         NpcType type = NpcType.getNpcType(girl);
         HashSet<String> allowed = new HashSet<>();
         String group = ServerWhitelistManager.getCurrentGroup();

         for (String part : parts) {
            if (!"".equals(ServerWhitelistManager.getPartName(part, group))) {
               allowed.add(part);
            } else {
               HashSet allowedTypes = ServerWhitelistManager.getAllowedNpcTypes(part);
               if (allowedTypes == null) {
                  allowed.add(part);
               } else if (!allowedTypes.isEmpty() && !allowedTypes.contains(type)) {
                  allowed.add(part);
               }
            }
         }

         if (!allowed.isEmpty()) {
            parts.removeAll(allowed);
            girl.setCustomModelCode(encodeCustomParts(parts));
         }
      }
   }
}
