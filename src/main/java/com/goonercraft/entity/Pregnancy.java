package com.goonercraft.entity;

import com.goonercraft.character.CharacterDefinition;
import com.goonercraft.item.CondomItem;
import com.goonercraft.item.DickSlot;
import com.goonercraft.scene.SceneDefinition;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;

/// Condoms and pregnancy of a girl (roadmap 7), followed scene by scene on the server:
/// - **Condom:** the condom in the partner's dick slot ([DickSlot]; else one from his offhand) when a penetration scene
///   (`"vaginal"` / `"anal"`) starts is worn for the scene ([BaseGirlEntity#CONDOM] shows it). At the finish (the
///   scene's `last` step) it gets one more load - or tears ([CondomItem#tears]: 50 % with 3 loads in it, always with 4);
///   torn, it is gone and the load goes into her. When the scene ends an intact condom goes back on him (the dick slot, always)
///   with its loads.
/// - **Pregnancy:** only a vaginal load without a condom (or with a torn one) counts, and only for a girl whose character
///   file says `"babies": true` (her model has a `pregBelly` bone). Every such load adds up ([BaseGirlEntity#loadsInside],
///   cleared after [#TERM]); the chance is her `fertility` per load times the loads she took (at most [#MAX_CHANCE]).
///   Pregnant, her belly is big at once; right-clicking her shows how long until the birth; after [#TERM] (one Minecraft
///   day) she gives birth and the belly goes back: her daughter appears next to her, a grown girl of her kind with rolled
///   [Genes] (hair, eyes, tan a little different from her mother's), the mother's home and the skin her mother wears.
///
/// State: [BaseGirlEntity#PREGNANCY] = `"<game time conceived>|<father uuid>"`, "" when not pregnant (synced, saved).
public final class Pregnancy {
   /// One Minecraft day, in ticks.
   public static final long TERM = 24000L;
   public static final float MAX_CHANCE = 0.9F;
   private static final Map<BaseGirlEntity, Watch> WATCH = new WeakHashMap<>();

   private Pregnancy() {
   }

   /// SERVER: the scene a girl is in, as followed tick by tick.
   static final class Watch {
      SceneDefinition scene;
      UUID partner;
      boolean finished;
      /// The condom worn in this scene: its loads before the scene, -1 none.
      int condom = -1;
      /// Its look (`kind|rgb`, [CondomItem#look]): given back with it.
      String look = "|-1";
      /// Ticks since he joined the scene, ticks he has been in her, and when his condom started burning up / freezing
      /// (-1 not yet) - the elemental girls ([CondomElements]).
      int ticks;
      int insideTicks;
      int destroyStart = -1;
      /// Her step last tick and the tick it began: how far into the start he is ([CondomElements#inside] with the
      /// x-ray's `enter`).
      String step;
      int stepSince;
   }

   /// SERVER: her partner is safe from her element now ([CondomElements#protects]: the right elemental condom on).
   public static boolean elementProtected(BaseGirlEntity girl, Player player) {
      return CondomElements.protects(girl, player, WATCH.get(girl));
   }

   /// The player data key of his Pregnancy setting ([com.goonercraft.networking.PregnancyPrefPacket]); missing = on.
   static final String PREF_TAG = "goonercraft:PregnancyOff";

   /// SERVER: his Pregnancy setting, from his client.
   public static void setAllowed(Player player, boolean on) {
      if (on) {
         player.getPersistentData().remove(PREF_TAG);
      } else {
         player.getPersistentData().putBoolean(PREF_TAG, true);
      }
   }

   /// SERVER: whether this player (null: no player, allowed) lets pregnancy happen. A player who is offline counts as on.
   public static boolean allowed(ServerLevel level, UUID player) {
      Player p = player == null ? null : level.getServer().getPlayerList().getPlayer(player);
      return p == null || !p.getPersistentData().getBooleanOr(PREF_TAG, false);
   }

   /// SERVER: she isn't pregnant any more (`/unpregnant`): the belly goes back, no birth, her loads forgotten.
   public static void end(BaseGirlEntity girl) {
      girl.getEntityData().set(BaseGirlEntity.PREGNANCY, "");
      girl.loadsInside = 0;
   }

   public static boolean isPregnant(BaseGirlEntity girl) {
      return !girl.getEntityData().get(BaseGirlEntity.PREGNANCY).isEmpty();
   }

   /// How far along she is, 0..1, or -1 when she isn't pregnant (both sides: game time is synced).
   public static float progress(BaseGirlEntity girl) {
      String state = girl.getEntityData().get(BaseGirlEntity.PREGNANCY);
      if (state.isEmpty()) {
         return -1.0F;
      }

      long since = Long.parseLong(state.substring(0, state.indexOf('|')));
      return Math.max(0.0F, Math.min(1.0F, (girl.level().getGameTime() - since) / (float)TERM));
   }

   /// The father (a player), or null.
   public static UUID father(BaseGirlEntity girl) {
      String state = girl.getEntityData().get(BaseGirlEntity.PREGNANCY);
      int bar = state.indexOf('|');
      return bar < 0 || bar == state.length() - 1 ? null : UUID.fromString(state.substring(bar + 1));
   }

   /// Whether she can have babies at all (her character file).
   public static boolean canHaveBabies(BaseGirlEntity girl) {
      CharacterDefinition character = girl.scenes().character();
      return character != null && character.babies;
   }

   /// Her chance per load (character file `fertility`).
   public static float fertility(BaseGirlEntity girl) {
      CharacterDefinition character = girl.scenes().character();
      return character == null ? 0.25F : character.fertility;
   }

   /// SERVER, every AI tick of a girl: follows her scenes and ends the pregnancy when it is time.
   public static void tick(BaseGirlEntity girl) {
      if (!(girl.level() instanceof ServerLevel level)) {
         return;
      }

      watchScene(girl, level);
      if (isPregnant(girl) && progress(girl) >= 1.0F) {
         giveBirth(girl, level);
      }
   }

   private static void watchScene(BaseGirlEntity girl, ServerLevel level) {
      SceneDefinition scene = girl.runningScene();
      Watch watch = WATCH.computeIfAbsent(girl, g -> new Watch());
      if (scene != watch.scene) {
         if (watch.scene != null) {
            sceneOver(girl, level, watch);
         }

         watch.scene = scene;
         watch.partner = null;
         watch.finished = false;
         watch.ticks = 0;
         watch.insideTicks = 0;
         watch.destroyStart = -1;
         watch.condom = -1;
         girl.getEntityData().set(BaseGirlEntity.CONDOM, -1);
      }

      if (scene == null) {
         return;
      }

      if (watch.partner == null && girl.getInteractionPlayerUUID() != null) {
         watch.partner = girl.getInteractionPlayerUUID();
         if (scene.vaginal || scene.anal) {
            watch.look = wornLook(level, watch.partner);
            watch.condom = putOnCondom(level, watch.partner);
            girl.getEntityData().set(BaseGirlEntity.CONDOM, watch.condom);
            girl.getEntityData().set(BaseGirlEntity.CONDOM_LOOK, watch.condom >= 0 ? watch.look : "|-1");
         }
      }

      if (watch.partner != null) {   // her heat / cold, and a normal condom burning up / freezing once he is in her
         if (CondomElements.tick(girl, level, level.getPlayerByUUID(watch.partner), watch)) {
            girl.getEntityData().set(BaseGirlEntity.CONDOM, watch.condom);
         }

         watch.ticks++;
      }

      SceneDefinition.Step step = scene.stepOf(girl.getCurrentAction());
      if (step != null && step.last && !watch.finished) {
         watch.finished = true;
         finish(girl, level, watch);
      }
   }

   /// The look of the condom he is about to put on (dick slot, else offhand), `|-1` for none.
   private static String wornLook(ServerLevel level, UUID partner) {
      Player player = level.getPlayerByUUID(partner);
      if (player == null) {
         return "|-1";
      }

      ItemStack worn = DickSlot.fits(DickSlot.worn(player)) ? DickSlot.worn(player) : player.getOffhandItem();
      return DickSlot.fits(worn) ? CondomItem.look(worn) : "|-1";
   }

   /// The condom in the partner's dick slot (else one from his offhand) goes on for this scene: its loads, or -1 if he
   /// has none.
   private static int putOnCondom(ServerLevel level, UUID partner) {
      Player player = level.getPlayerByUUID(partner);
      if (player == null || CondomItem.CONDOM == null) {
         return -1;
      }

      if (com.goonercraft.item.WardenCondomItem.is(DickSlot.worn(player))) {   // his dick becomes the Warden's
         DickSlot.wear(player, ItemStack.EMPTY);
         player.sendOverlayMessage(Component.translatable("goonercraft.warden_condom.used"));
         return BaseGirlEntity.CONDOM_WARDEN;
      }

      int fills;
      if (DickSlot.fits(DickSlot.worn(player))) {
         fills = CondomItem.fills(DickSlot.worn(player));
         DickSlot.wear(player, ItemStack.EMPTY);
      } else if (DickSlot.fits(player.getOffhandItem())) {
         fills = CondomItem.fills(player.getOffhandItem());
         player.getOffhandItem().shrink(1);
      } else {
         return -1;
      }

      player.sendOverlayMessage(Component.translatable("goonercraft.condom.used"));
      return fills;
   }

   /// SERVER: the finish of a scene - the load goes into the condom (or tears it) or into her.
   private static void finish(BaseGirlEntity girl, ServerLevel level, Watch watch) {
      if (EllieEntity.isHorseScene(watch.scene)) {
         return;   // the horse finished, not him: no load of his in her, and his condom is untouched (back on him after)
      }

      boolean intoHer = true;
      if (watch.condom == BaseGirlEntity.CONDOM_BURNING || watch.condom == BaseGirlEntity.CONDOM_FREEZING) {
         watch.condom = -1;   // it is gone: the load goes into her
      } else if (watch.condom == BaseGirlEntity.CONDOM_WARDEN) {
         // holds nothing: the load goes into her, the Warden condom is used up (sceneOver does not give it back)
      } else if (watch.condom >= 0) {
         if (CondomItem.tears(watch.condom, girl.getRandom().nextFloat())) {
            girl.getEntityData().set(BaseGirlEntity.CONDOM, BaseGirlEntity.CONDOM_TORN);
            Player player = watch.partner == null ? null : level.getPlayerByUUID(watch.partner);
            if (player != null) {
               player.sendOverlayMessage(Component.translatable("goonercraft.condom.torn"));
            }

            watch.condom = -1;
         } else {
            watch.condom++;
            girl.getEntityData().set(BaseGirlEntity.CONDOM, watch.condom);
            intoHer = false;
         }
      }

      if (intoHer && watch.scene.vaginal && watch.partner != null) {
         takeLoad(girl, level, watch.partner);
      }
   }

   /// SERVER: a load in her - she may get pregnant.
   private static void takeLoad(BaseGirlEntity girl, ServerLevel level, UUID partner) {
      long now = level.getGameTime();
      if (now - girl.lastLoadTime > TERM) {
         girl.loadsInside = 0;
      }

      girl.loadsInside++;
      girl.lastLoadTime = now;
      // the goblin queen keeps her own pregnancy (GoblinEntity.IS_QUEEN_PREGNANT: every breeding, no birth)
      if (isPregnant(girl) || !canHaveBabies(girl) || girl instanceof GoblinEntity) {
         return;
      }

      // his Pregnancy setting, and hers when she is a player (Gender Fluid)
      if (!allowed(level, partner) || !allowed(level, girl.playerOwner())) {
         return;
      }

      float chance = Math.min(MAX_CHANCE, fertility(girl) * girl.loadsInside);
      if (girl.getRandom().nextFloat() < chance) {
         girl.getEntityData().set(BaseGirlEntity.PREGNANCY, now + "|" + partner);
         girl.loadsInside = 0;
         level.sendParticles(ParticleTypes.HEART, girl.getX(), girl.getY() + 1.4, girl.getZ(), 6, 0.35, 0.3, 0.35, 0.0);
      }
   }

   /// SERVER: the scene ended (finished or left): an intact condom goes back on him, into the dick slot. Whatever got
   /// into the slot during the scene (e.g. a fresh condom equipped meanwhile) goes to his inventory (or the ground).
   private static void sceneOver(BaseGirlEntity girl, ServerLevel level, Watch watch) {
      if (watch.finished && watch.partner != null && level.getPlayerByUUID(watch.partner) instanceof net.minecraft.server.level.ServerPlayer partner) {
         com.goonercraft.progress.Bond.served(partner, girl, watch.scene.id.toString());   // her bond with him
      }

      if (watch.condom < 0 || watch.partner == null) {
         return;
      }

      Player player = level.getPlayerByUUID(watch.partner);
      if (player == null) {
         return;
      }

      if (watch.condom == BaseGirlEntity.CONDOM_BURNING || watch.condom == BaseGirlEntity.CONDOM_FREEZING) {
         return;   // burnt up / shattered: nothing to give back
      }

      if (watch.condom == BaseGirlEntity.CONDOM_WARDEN) {   // used up by the load; back on him only if he didn't finish
         if (!watch.finished && com.goonercraft.item.WardenCondomItem.WARDEN_CONDOM != null && DickSlot.worn(player).isEmpty()) {
            DickSlot.wear(player, new ItemStack(com.goonercraft.item.WardenCondomItem.WARDEN_CONDOM));
         }

         return;
      }

      ItemStack before = DickSlot.worn(player);
      DickSlot.wear(player, CondomItem.withFills(watch.condom, watch.look));
      if (!before.isEmpty() && !player.getInventory().add(before)) {
         player.spawnAtLocation(level, before);
      }

      if (watch.finished) {
         player.sendOverlayMessage(Component.translatable("goonercraft.condom.full", watch.condom));
      }
   }

   /// "<father>'s daughter" (his name when he is online or known to the server, else her mother's).
   static String daughterName(BaseGirlEntity mother, ServerLevel level, UUID father) {
      Player dad = father == null ? null : level.getPlayerByUUID(father);
      String parent = dad != null ? dad.getName().getString() : mother.getDisplayName().getString();
      return Component.translatable("goonercraft.pregnancy.daughter_name", parent).getString();
   }

   /// SERVER: the pregnancy is over; her belly goes back and her daughter is born.
   private static void giveBirth(BaseGirlEntity girl, ServerLevel level) {
      UUID father = father(girl);
      girl.getEntityData().set(BaseGirlEntity.PREGNANCY, "");
      bear(girl, level, father);
      level.sendParticles(ParticleTypes.HEART, girl.getX(), girl.getY() + 1.0, girl.getZ(), 10, 0.5, 0.4, 0.5, 0.0);
      level.playSound(null, girl.getX(), girl.getY(), girl.getZ(), SoundEvents.PLAYER_LEVELUP, SoundSource.NEUTRAL, 0.6F, 1.4F);
      Player dad = father == null ? null : level.getPlayerByUUID(father);
      if (dad != null) {
         dad.sendSystemMessage(Component.translatable("goonercraft.pregnancy.birth", girl.getDisplayNameText()));
         if (dad instanceof net.minecraft.server.level.ServerPlayer dadServer) {
            com.goonercraft.dialogue.Dialogue.remember(dadServer, girl, "birth", 1);   // she brings it up
         }
      }
   }

   /// SERVER: spawns the daughter next to her mother - a new girl of the mother's entity type with [Genes] rolled from
   /// the mother's, living where the mother lives.
   /// Galath's child: a Manglelie next to her (born grown, as every girl here). A Galath without one of her own takes her up at once (the
   /// Manglelie climbs onto her head, as an adopted one does); one who has hers already gets a second, free one.
   private static void bearManglelie(GalathEntity galath, ServerLevel level) {
      ManglelieEntity child = com.goonercraft.girl.GirlTypes.MANGLELIE.get().spawn(level, galath.blockPosition(), EntitySpawnReason.BREEDING);
      if (child == null) {
         return;
      }

      child.snapTo(galath.getX(), galath.getY(), galath.getZ(), galath.getRandom().nextFloat() * 360.0F, 0.0F);
      child.homePos = galath.homePos;
      if (galath.getMangleliePartner(true) == null) {
         if (galath.getInteractionPlayerUUID() == null && galath.getRidingPlayer() == null && galath.onGround()) {
            GalathCompanion.startHug(galath, child);   // she hugs her newborn, then takes her up on her head
         } else {
            child.adoptBy(galath);   // busy (a scene, flying): she takes her up without the hug
         }
      }
   }

   /// The nine mothers whose daughter is her own Luna-rig entity type (see [com.goonercraft.girl.GirlTypes]), not a
   /// clone of her mother.
   private static net.minecraft.world.entity.EntityType<? extends BaseGirlEntity> childType(BaseGirlEntity mother) {
      String id = net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE.getKey(mother.getType()).getPath();
      return switch (id) {
         case "jenny" -> com.goonercraft.girl.GirlTypes.JENNY_CHILD.get();
         case "ellie" -> com.goonercraft.girl.GirlTypes.ELLIE_CHILD.get();
         case "bia" -> com.goonercraft.girl.GirlTypes.BIA_CHILD.get();
         case "amber" -> com.goonercraft.girl.GirlTypes.AMBER_CHILD.get();
         case "blaze_girl" -> com.goonercraft.girl.GirlTypes.BLAZE_GIRL_CHILD.get();
         case "slime" -> com.goonercraft.girl.GirlTypes.SLIME_CHILD.get();
         case "snow_girl" -> com.goonercraft.girl.GirlTypes.SNOW_GIRL_CHILD.get();
         case "enderwoman" -> com.goonercraft.girl.GirlTypes.ENDERWOMAN_CHILD.get();
         case "villager_woman" -> com.goonercraft.girl.GirlTypes.VILLAGER_WOMAN_CHILD.get();
         default -> null;
      };
   }

   private static void bear(BaseGirlEntity mother, ServerLevel level, UUID father) {
      if (mother instanceof GalathEntity galath) {   // Galath's child is a Manglelie
         bearManglelie(galath, level);
         return;
      }

      net.minecraft.world.entity.EntityType<? extends BaseGirlEntity> childType = childType(mother);
      net.minecraft.world.entity.Entity spawned = childType != null
         ? childType.create(level, EntitySpawnReason.BREEDING)
         : mother.getType().create(level, EntitySpawnReason.BREEDING);
      if (!(spawned instanceof BaseGirlEntity daughter)) {
         return;
      }

      Genes genes = Genes.of(mother);
      Genes rolled = Genes.roll(genes == null ? Genes.BASE : genes, mother.getRandom());
      // her genes mark her as a daughter (her own lines); her colours only show while Genes.COLOURS is on
      daughter.getEntityData().set(BaseGirlEntity.GENES, (Genes.COLOURS ? rolled : Genes.BASE).encode());
      // she wears her mother's skin, not the default look, same as GirlSaveData's "not a scene's pack"
      daughter.getEntityData().set(BaseGirlEntity.SKIN, mother.skinBeforeScene != null ? mother.skinBeforeScene : mother.getEntityData().get(BaseGirlEntity.SKIN));
      String name = daughterName(mother, level, father);
      daughter.setCustomName(Component.literal(name));
      daughter.setCustomNameOverride(name);
      daughter.snapTo(mother.getX(), mother.getY(), mother.getZ(), mother.getRandom().nextFloat() * 360.0F, 0.0F);
      daughter.homePos = mother.homePos;
      level.addFreshEntity(daughter);
   }

   /// SERVER, on right-click: how long until the birth (action bar), if she is pregnant.
   public static void onInteract(BaseGirlEntity girl, Player player) {
      if (girl.level().isClientSide() || !isPregnant(girl)) {
         return;
      }

      float progress = progress(girl);
      long minutes = Math.max(1L, (long)Math.ceil((1.0F - progress) * TERM / 1200.0F));
      player.sendOverlayMessage(Component.translatable("goonercraft.pregnancy.status", girl.getDisplayNameText(), Math.round(progress * 100.0F), minutes));
   }

}
