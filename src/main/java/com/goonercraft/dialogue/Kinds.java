package com.goonercraft.dialogue;

import com.goonercraft.entity.BaseGirlEntity;
import com.goonercraft.entity.Genes;
import com.goonercraft.progress.PlayerProgress;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

/// SERVER: who a girl with her own story is (a girl type with a dialogue file, Jenny first). Each world has one
/// **original** of her type: she has the story (her house, her cat, her first meeting). Every other one of that type is a
/// **lookalike**: a different person with her own name and her own colours (rolled like a daughter's [Genes]), who knows
/// she looks like someone; and a girl born from a pregnancy is a **daughter** (only her own few lines, never the
/// grown ups' ones). Dialogue lines say who may say them (`when.kind`: `original` by default, `lookalike`, `any` = both,
/// `daughter`).
///
/// The original is the first of her type the world sees, unless a player has already met another one and nobody has met
/// her (an old world: the one he knows stays the original). Saved with [com.goonercraft.save.OriginalsData].
public final class Kinds {
   /// The original of each girl type (her dialogue folder name).
   private static final Map<String, UUID> ORIGINALS = new HashMap<>();
   /// A lookalike's genes end with this.
   static final String LOOKALIKE = "|lookalike";
   /// Off for now (the user, 2026-11-29): no lookalikes with their own colours and names; a second Jenny is a Jenny.
   static final boolean LOOKALIKES = false;
   /// Names a lookalike may get.
   static final String[] NAMES = {"Jenna", "Jess", "Jolie", "Juno", "Jade", "Josie", "Jules", "Joy"};

   private Kinds() {
   }

   /// Girls who are one person only, however many of them a world has: Galath (her children are Manglelies) and
   /// Amalyth (no children): no lookalikes, no rolled colours.
   public static boolean unique(BaseGirlEntity girl) {
      return girl instanceof com.goonercraft.entity.GalathEntity || girl instanceof com.goonercraft.entity.AmalythEntity;
   }

   /// `original`, `lookalike` or `daughter` (both sides: her genes are synced).
   public static String kind(BaseGirlEntity girl) {
      String genes = girl.getEntityData().get(BaseGirlEntity.GENES);
      if (genes.endsWith(LOOKALIKE)) {
         return "lookalike";
      }

      return genes.isEmpty() ? "original" : "daughter";
   }

   public static UUID original(String type) {
      synchronized (ORIGINALS) {
         return ORIGINALS.get(type);
      }
   }

   /// Whether an online player has met the girl with this uuid.
   static boolean met(BaseGirlEntity girl, UUID uuid) {
      if (uuid == null || girl.level().getServer() == null) {
         return false;
      }

      for (ServerPlayer player : girl.level().getServer().getPlayerList().getPlayers()) {
         if (PlayerProgress.of(player).reputationWith("bondday:" + uuid) > 0) {
            return true;
         }
      }

      return false;
   }

   /// SERVER, now and then from her tick: decides who she is, once (a girl with genes already is decided).
   public static void decide(BaseGirlEntity girl) {
      if (unique(girl) || !LOOKALIKES) {   // Galath, Amalyth, and for now every girl: never a lookalike (one made before is undone)
         if (kind(girl).equals("lookalike")) {
            String name = girl.getEntityData().get(BaseGirlEntity.CUSTOM_NAME);
            girl.getEntityData().set(BaseGirlEntity.GENES, "");
            if (java.util.Arrays.asList(NAMES).contains(name) || girl.hasCustomName() && java.util.Arrays.asList(NAMES).contains(girl.getCustomName().getString())) {
               girl.getEntityData().set(BaseGirlEntity.CUSTOM_NAME, "");
               girl.setCustomName(null);
            }
         }
         return;
      }

      if (kind(girl).equals("lookalike") && girl.hasCustomName() && girl.getEntityData().get(BaseGirlEntity.CUSTOM_NAME).isEmpty()) {
         girl.getEntityData().set(BaseGirlEntity.CUSTOM_NAME, girl.getCustomName().getString());   // her tag after a reload
      }

      if (!Dialogue.hasLines(girl) || !girl.getEntityData().get(BaseGirlEntity.GENES).isEmpty()) {
         return;
      }

      String type = girl.sceneFolder();
      UUID me = girl.getUUID();
      synchronized (ORIGINALS) {
         UUID original = ORIGINALS.get(type);
         if (original == null || original.equals(me)) {
            ORIGINALS.put(type, me);
            return;
         }

         if (met(girl, me)) {   // he knows her already: she stays herself (and the original, if nobody knows that one)
            if (!met(girl, original)) {
               ORIGINALS.put(type, me);
            }

            return;
         }
      }

      // another one of her: a different girl who looks like her
      girl.getEntityData().set(BaseGirlEntity.GENES, Genes.roll(Genes.BASE, girl.getRandom()).encode() + LOOKALIKE);
      if (!girl.hasCustomName() && girl.getEntityData().get(BaseGirlEntity.CUSTOM_NAME).isEmpty()) {   // her own name, also on her tag
         String name = NAMES[girl.getRandom().nextInt(NAMES.length)];
         girl.setCustomName(Component.literal(name));
         girl.getEntityData().set(BaseGirlEntity.CUSTOM_NAME, name);
      }
   }

   /// Loading the world ([com.goonercraft.save.OriginalsData]): adds saved originals; `keepExisting` keeps one already
   /// known for a type (an older copy of the list is being read).
   public static void putOriginals(Map<String, UUID> originals, boolean keepExisting) {
      synchronized (ORIGINALS) {
         originals.forEach(keepExisting ? ORIGINALS::putIfAbsent : ORIGINALS::put);
      }
   }

   /// A copy of the originals, to save.
   public static Map<String, UUID> originals() {
      synchronized (ORIGINALS) {
         return new HashMap<>(ORIGINALS);
      }
   }

   public static void clear() {
      synchronized (ORIGINALS) {
         ORIGINALS.clear();
      }
   }
}
