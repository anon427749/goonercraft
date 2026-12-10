package com.goonercraft.genderfluid;

import com.goonercraft.Main;
import com.goonercraft.PortRegistries;
import com.goonercraft.entity.Action;
import com.goonercraft.entity.BaseGirlEntity;
import com.goonercraft.entity.Pregnancy;
import com.goonercraft.networking.PacketHandler;
import com.goonercraft.networking.SetPlayerMovementPacket;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectCategory;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.alchemy.Potion;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.entity.living.MobEffectEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.registries.DeferredHolder;

/// The Gender Fluid potion (2026-11-18): drunk by a guy it opens a picker of the girls with scenes and he becomes the
/// one he picks; drunk again he is himself again.
///  - His girl body is a real girl of that type ([BaseGirlEntity#PLAYER_OWNER] = him): she goes where he goes (her AI off,
///    put where he is every tick; his client draws her at his own position, his vanilla body is never drawn), and she
///    plays her own scenes, so everything a girl has works for him: her scenes, her voice, getting pregnant.
///  - Another player right clicks her: her normal menu, every scene free. Picking one asks him first
///    ([GenderFluidPacket] INVITE / ASK / ANSWER / RESULT); on yes the scene starts the normal way from the other
///    player's client, with him as her partner. During her scenes the player who is her follows her body, his controls off,
///    his view from her eyes ([GenderFluidClient]).
///  - What he picked is kept in his player data (`goonercraft:GenderFluid`), so he is her again after a relog; her body is
///    never saved with the world. Her pregnancy is kept in his data while she is not around (`goonercraft:GenderFluidBaby`).
///  - Turning (either way) plays a short transformation: a rising pink swirl, chimes, then a burst as the bodies swap.
public class GenderFluid extends MobEffect {
   public static DeferredHolder<MobEffect, MobEffect> GENDER_FLUID;
   public static DeferredHolder<Potion, Potion> POTION_TYPE;
   /// The brew between: an awkward potion with an amethyst shard (no effect), which a rainbow condom turns into Gender
   /// Fluid (`data/goonercraft/recipe/brewing/iridescent_potion.json`, `gender_fluid.json`).
   public static DeferredHolder<Potion, Potion> IRIDESCENT;
   static final String TAG = "goonercraft:GenderFluid";
   static final String BABY_TAG = "goonercraft:GenderFluidBaby";
   /// The girls the picker offers: every one with scene files (Manglelie left out), in the picker's order (their type's
   /// [com.goonercraft.girl.GirlType#genderFluidOrder]).
   public static final String[] GIRLS = com.goonercraft.girl.GirlTypes.genderFluidGirls();
   /// Ticks of the transformation before the bodies swap (the swirl hides it).
   static final int SWAP_AT = 16;
   static final int FX_TICKS = 30;
   /// How long an invite waits for an answer (ticks).
   public static final int INVITE_TICKS = 600;
   static final int QUIET_TICKS = 40;

   /// SERVER: the players who are a girl right now -> their girl body.
   static final Map<UUID, Form> FORMS = new HashMap<>();
   /// SERVER: transformations playing (the swap happens part way).
   static final List<Turn> TURNS = new ArrayList<>();
   /// SERVER: invites waiting for the girl player's answer, by the girl player.
   static final Map<UUID, Invite> INVITES = new HashMap<>();
   /// SERVER: test bots (the Steve bot): they answer invites themselves, and scenes they ask for start on the server.
   public static final Set<UUID> BOTS = new java.util.HashSet<>();

   static final class Form {
      final String type;
      BaseGirlEntity girl;
      /// Ticks since her body was last busy: her AI stays on a little after a scene (her own code tidies up then:
      /// dressing again, clearing the scene).
      int quiet = QUIET_TICKS;
      /// His body is held for her scene (no gravity, no clipping): freed when it ends.
      boolean held;

      Form(String type) {
         this.type = type;
      }
   }

   record Turn(ServerPlayer player, String into, int[] ticks) {
   }

   record Invite(int girl, UUID from, String menu, long until) {
   }

   public GenderFluid() {
      super(MobEffectCategory.NEUTRAL, 0xF08BD8);
   }

   public static void register() {
      GENDER_FLUID = PortRegistries.MOB_EFFECTS.register("gender_fluid", GenderFluid::new);
      POTION_TYPE = PortRegistries.POTIONS.register("gender_fluid", () -> new Potion("gender_fluid", new MobEffectInstance(GENDER_FLUID, 40)));
      IRIDESCENT = PortRegistries.POTIONS.register("iridescent", () -> new Potion("iridescent"));
   }

   // ============================================================ who is who

   /// The girl body of this player, or null (both sides: on a client it looks through the girls it knows).
   public static BaseGirlEntity girlOf(Player player) {
      if (player == null) {
         return null;
      }

      if (!player.level().isClientSide()) {
         Form form = FORMS.get(player.getUUID());
         return form == null || form.girl == null || form.girl.isRemoved() ? null : form.girl;
      }

      UUID me = player.getUUID();
      try {
         for (BaseGirlEntity girl : BaseGirlEntity.getGirlEntityList(player.level())) {
            if (!girl.isRemoved() && girl.level() == player.level() && me.equals(girl.playerOwner())) {
               return girl;
            }
         }
      } catch (java.util.ConcurrentModificationException ignored) {
      }

      return null;
   }

   /// Whether her body is in one of her scenes (or walking to one): the player who is her follows her then.
   public static boolean busy(BaseGirlEntity girl) {
      return girl.getCurrentAction() != Action.NULL || girl.getInteractionPlayerUUID() != null || girl.isAnchored()
         || girl.getEntityData().get(BaseGirlEntity.WALKING_TO_SCENE)
         || !girl.getEntityData().get(BaseGirlEntity.GIRL_HAND_STATES).isEmpty();
   }

   // ============================================================ drinking

   @SubscribeEvent
   public void onAdded(MobEffectEvent.Added event) {
      if (!(event.getEntity() instanceof ServerPlayer player) || !event.getEffectInstance().is(GENDER_FLUID) || event.getOldEffectInstance() != null) {
         return;
      }

      if (FORMS.containsKey(player.getUUID())) {
         turn(player, null);   // drunk again: back to himself
      } else if (!BOTS.contains(player.getUUID())) {
         PacketHandler.networkWrapper.sendTo(GenderFluidPacket.openPicker(), player);
      }
   }

   /// SERVER: the picker's answer (a girl id, or "" for none).
   static void chose(ServerPlayer player, String girl) {
      if (girl.isEmpty() || java.util.Arrays.stream(GIRLS).noneMatch(girl::equals)) {
         return;
      }

      turn(player, girl);
   }

   /// SERVER: starts the transformation into this girl (null: back to himself); the swap happens [#SWAP_AT] ticks in.
   public static void turn(ServerPlayer player, String into) {
      TURNS.removeIf(t -> t.player() == player);
      TURNS.add(new Turn(player, into, new int[]{0}));
      ServerLevel level = (ServerLevel)player.level();
      level.playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.BEACON_ACTIVATE, SoundSource.PLAYERS, 0.7F, 1.7F);
      level.playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.AMETHYST_BLOCK_RESONATE, SoundSource.PLAYERS, 1.0F, 1.2F);
   }

   /// SERVER: one tick of a transformation: the swirl rising round him, chimes going up, the swap and its burst.
   static boolean tickTurn(Turn turn) {
      ServerPlayer player = turn.player();
      if (player.isRemoved() || !(player.level() instanceof ServerLevel level)) {
         return true;
      }

      int t = turn.ticks()[0]++;
      double x = player.getX();
      double y = player.getY();
      double z = player.getZ();
      if (t < SWAP_AT) {   // two strands of pink and white winding up round him, closing in
         double f = t / (double)SWAP_AT;
         for (int strand = 0; strand < 2; strand++) {
            double a = t * 0.9 + strand * Math.PI;
            double r = 1.1 - 0.6 * f;
            level.sendParticles(ParticleTypes.END_ROD, x + Math.cos(a) * r, y + 0.1 + f * 2.0, z + Math.sin(a) * r, 1, 0.0, 0.0, 0.0, 0.0);
            level.sendParticles(ParticleTypes.CHERRY_LEAVES, x + Math.cos(a + 0.4) * r, y + 0.2 + f * 1.8, z + Math.sin(a + 0.4) * r, 2, 0.05, 0.05, 0.05, 0.0);
         }

         if (t % 4 == 0) {
            level.playSound(null, x, y, z, SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.PLAYERS, 1.0F, 0.9F + 0.15F * (t / 4));
         }
      } else if (t == SWAP_AT) {
         if (turn.into() == null) {
            revert(player);
         } else {
            become(player, turn.into());
         }

         level.playSound(null, x, y, z, SoundEvents.ILLUSIONER_MIRROR_MOVE, SoundSource.PLAYERS, 1.0F, 1.2F);
         level.playSound(null, x, y, z, SoundEvents.PLAYER_LEVELUP, SoundSource.PLAYERS, 0.5F, 1.8F);
         level.sendParticles(ParticleTypes.END_ROD, x, y + 1.0, z, 40, 0.3, 0.6, 0.3, 0.12);
         level.sendParticles(ParticleTypes.HEART, x, y + 1.6, z, 6, 0.5, 0.4, 0.5, 0.0);
         level.sendParticles(ParticleTypes.CHERRY_LEAVES, x, y + 1.0, z, 30, 0.6, 0.8, 0.6, 0.0);
      } else {   // a few petals settling
         level.sendParticles(ParticleTypes.CHERRY_LEAVES, x, y + 2.0, z, 1, 0.6, 0.2, 0.6, 0.0);
      }

      return t >= FX_TICKS;
   }

   // ============================================================ her stats and garter on him

   static final Identifier STATS = Identifier.fromNamespaceAndPath(Main.MODID, "gender_fluid");
   /// What of hers he gets: her hearts, armour, toughness, knockback resistance and (if she has one) attack damage.
   static final List<net.minecraft.core.Holder<net.minecraft.world.entity.ai.attributes.Attribute>> STAT_TYPES = List.of(
      net.minecraft.world.entity.ai.attributes.Attributes.MAX_HEALTH, net.minecraft.world.entity.ai.attributes.Attributes.ARMOR,
      net.minecraft.world.entity.ai.attributes.Attributes.ARMOR_TOUGHNESS, net.minecraft.world.entity.ai.attributes.Attributes.KNOCKBACK_RESISTANCE,
      net.minecraft.world.entity.ai.attributes.Attributes.ATTACK_DAMAGE);

   /// SERVER: her stats on him (a modifier of the difference to his own base values; his health keeps its share).
   static void applyStats(ServerPlayer player, BaseGirlEntity girl) {
      float share = player.getHealth() / Math.max(1.0F, player.getMaxHealth());
      for (var type : STAT_TYPES) {
         var mine = player.getAttribute(type);
         var hers = girl.getAttribute(type);
         if (mine == null) {
            continue;
         }

         mine.removeModifier(STATS);
         if (hers != null && Math.abs(hers.getValue() - mine.getBaseValue()) > 1.0E-3) {
            mine.addOrUpdateTransientModifier(new net.minecraft.world.entity.ai.attributes.AttributeModifier(STATS, hers.getValue() - mine.getBaseValue(),
               net.minecraft.world.entity.ai.attributes.AttributeModifier.Operation.ADD_VALUE));
         }
      }

      player.setHealth(Math.max(1.0F, share * player.getMaxHealth()));
   }

   static void removeStats(ServerPlayer player) {
      float share = player.getHealth() / Math.max(1.0F, player.getMaxHealth());
      for (var type : STAT_TYPES) {
         var mine = player.getAttribute(type);
         if (mine != null) {
            mine.removeModifier(STATS);
         }
      }

      player.setHealth(Math.max(1.0F, Math.min(player.getMaxHealth(), share * player.getMaxHealth())));
   }

   /// The loads / latex colours of a player girl's garter ([BaseGirlEntity#PLAYER_TROPHIES]), for the renderer.
   public static int[] trophyLoads(BaseGirlEntity girl) {
      String[] parts = girl.getEntityData().get(BaseGirlEntity.PLAYER_TROPHIES).split(",");
      int[] loads = new int[GarterSlots.COUNT];
      for (int i = 0; i < loads.length && i < parts.length; i++) {
         try {
            loads[i] = Math.max(0, Integer.parseInt(parts[i].split("/")[0].trim()));
         } catch (NumberFormatException e) {
            loads[i] = 0;
         }
      }

      return loads;
   }

   public static int[] trophyColors(BaseGirlEntity girl) {
      String[] parts = girl.getEntityData().get(BaseGirlEntity.PLAYER_TROPHIES).split(",");
      int[] colors = new int[GarterSlots.COUNT];
      for (int i = 0; i < colors.length; i++) {
         colors[i] = 0x52D66B;
         String[] slot = i < parts.length ? parts[i].split("/") : new String[0];
         if (slot.length > 1) {
            try {
               colors[i] = Integer.parseInt(slot[1].trim());
            } catch (NumberFormatException ignored) {
            }
         }
      }

      return colors;
   }

   /// SERVER: he is this girl now: her body made at his feet, owned by him, his choice kept in his data.
   static void become(ServerPlayer player, String type) {
      revert(player);
      BaseGirlEntity girl = spawnGirl(player, type);
      if (girl == null) {
         return;
      }

      Form form = new Form(type);
      form.girl = girl;
      FORMS.put(player.getUUID(), form);
      player.getPersistentData().putString(TAG, type);
      applyStats(player, girl);
   }

   /// SERVER: he is himself again (her pregnancy kept in his data for next time).
   static void revert(ServerPlayer player) {
      Form form = FORMS.remove(player.getUUID());
      if (form != null && form.girl != null) {
         keepBaby(player, form.girl);
         form.girl.discard();
      }

      if (form != null) {
         removeStats(player);
      }

      player.getPersistentData().remove(TAG);
      INVITES.remove(player.getUUID());
   }

   static BaseGirlEntity spawnGirl(ServerPlayer player, String type) {
      EntityType<?> entityType = BuiltInRegistries.ENTITY_TYPE.getValue(Identifier.fromNamespaceAndPath(Main.MODID, type));
      Entity entity = entityType == null ? null : entityType.create(player.level(), EntitySpawnReason.MOB_SUMMONED);
      if (!(entity instanceof BaseGirlEntity girl)) {
         Main.LOGGER.warn("[genderfluid] no girl '{}'", type);
         return null;
      }

      girl.snapTo(player.getX(), player.getY(), player.getZ(), player.getYRot(), player.getXRot());
      girl.getEntityData().set(BaseGirlEntity.PLAYER_OWNER, player.getUUID().toString());
      girl.getEntityData().set(BaseGirlEntity.CUSTOM_NAME, player.getName().getString());   // others see who she is
      girl.setNoAi(true);
      String baby = player.getPersistentData().getStringOr(BABY_TAG, "");
      if (!baby.isEmpty()) {
         girl.getEntityData().set(BaseGirlEntity.PREGNANCY, baby);
      }

      player.level().addFreshEntity(girl);
      return girl;
   }

   /// SERVER (`/unpregnant`): the pregnancy kept in his data while he is himself is gone. True if there was one.
   public static boolean forgetBaby(ServerPlayer player) {
      if (player.getPersistentData().getStringOr(BABY_TAG, "").isEmpty()) {
         return false;
      }

      player.getPersistentData().remove(BABY_TAG);
      return true;
   }

   static void keepBaby(ServerPlayer player, BaseGirlEntity girl) {
      String baby = girl.getEntityData().get(BaseGirlEntity.PREGNANCY);
      if (baby == null || baby.isEmpty()) {
         player.getPersistentData().remove(BABY_TAG);
      } else {
         player.getPersistentData().putString(BABY_TAG, baby);
      }
   }

   // ============================================================ every tick

   /// Her scene step (by name) and when it began, per girl body, for [#botNudge].
   static final Map<UUID, Object[]> BOT_WAIT = new java.util.HashMap<>();

   /// SERVER: a scene with the Steve bot that waits for the man (her doggy: she lies on the bed until he right-clicks
   /// her) waited forever, a bot clicks nothing. After two seconds on such a step he walks up and clicks her, once.
   static void botNudge(MinecraftServer server, Form form) {
      BaseGirlEntity girl = form.girl;
      UUID partner = girl == null ? null : girl.getInteractionPlayerUUID();
      if (partner == null && girl != null && busy(girl)) {   // her doggy clears her partner while she walks to her bed
         for (UUID bot : BOTS) {
            if (girl.level().getPlayerByUUID(bot) instanceof ServerPlayer near && near.distanceToSqr(girl) < 24.0 * 24.0) {
               partner = bot;
            }
         }
      }

      if (partner == null || !BOTS.contains(partner) || !(girl.level().getPlayerByUUID(partner) instanceof ServerPlayer bot)) {
         if (girl != null) {
            BOT_WAIT.remove(girl.getUUID());
         }

         return;
      }

      com.goonercraft.scene.SceneDefinition.Step step = girl.scenes().step();
      String name = step == null ? "" : step.name + "@" + girl.getCurrentAction();
      Object[] seen = BOT_WAIT.get(girl.getUUID());
      long now = server.overworld().getGameTime();
      if (seen == null || !seen[0].equals(name)) {
         BOT_WAIT.put(girl.getUUID(), new Object[]{name, now, false});
         return;
      }

      // a wait: a step her own code moves on from (next) that is no slow/fast loop of the act (no shift / finish)
      boolean waiting = girl.portAwaitingPartner() || step != null && step.next != null && step.shift == null && step.finish == null;
      if (!waiting || (boolean)seen[2] || now - (long)seen[1] < 40L) {
         return;
      }

      seen[2] = true;
      if (bot.distanceToSqr(girl) > 4.0) {   // beside her, where a man would stand to click
         bot.teleportTo((ServerLevel)girl.level(), girl.getX() + 1.0, girl.getY(), girl.getZ(), Set.of(), bot.getYRot(), bot.getXRot(), false);
      }

      girl.processInteract(bot, net.minecraft.world.InteractionHand.MAIN_HAND);
   }

   @SubscribeEvent
   public void onServerTick(ServerTickEvent.Post event) {
      TURNS.removeIf(GenderFluid::tickTurn);
      MinecraftServer server = event.getServer();
      SteveBot.tick(server);
      for (Iterator<Map.Entry<UUID, Form>> it = FORMS.entrySet().iterator(); it.hasNext(); ) {
         Map.Entry<UUID, Form> entry = it.next();
         ServerPlayer player = player(server, entry.getKey());
         if (player == null) {   // logged out without the event (a bot removed)
            if (entry.getValue().girl != null) {
               entry.getValue().girl.discard();
            }

            it.remove();
            continue;
         }

         follow(player, entry.getValue());
         botNudge(server, entry.getValue());
      }

      long now = server.overworld().getGameTime();
      INVITES.entrySet().removeIf(entry -> {
         Invite invite = entry.getValue();
         if (BOTS.contains(entry.getKey()) && now >= invite.until() - INVITE_TICKS + 20) {   // a bot says yes after a second
            ServerPlayer bot = player(server, entry.getKey());
            if (bot != null) {
               answered(bot, invite, true);
            }

            return true;
         }

         return now > invite.until();
      });
   }

   static ServerPlayer player(MinecraftServer server, UUID id) {
      ServerPlayer player = server.getPlayerList().getPlayer(id);
      if (player == null && BOTS.contains(id)) {
         for (ServerLevel level : server.getAllLevels()) {
            if (level.getPlayerByUUID(id) instanceof ServerPlayer bot) {
               return bot;
            }
         }
      }

      return player;
   }

   /// SERVER: idle, her body is put where he is; in a scene, he is put where she is (and kept still).
   static void follow(ServerPlayer player, Form form) {
      BaseGirlEntity girl = form.girl;
      if (girl == null || girl.isRemoved() || girl.level() != player.level()) {   // gone (died, changed worlds): made again
         if (girl != null && !girl.isRemoved()) {
            keepBaby(player, girl);
            girl.discard();
         }

         form.girl = spawnGirl(player, form.type);
         if (form.girl != null) {
            applyStats(player, form.girl);   // after a login her stats are his again
         }

         return;
      }

      if (girl.tickCount % 10 == 0) {   // his garter slots hang on her thigh
         String garter = GarterSlots.look(player);
         if (!garter.equals(girl.getEntityData().get(BaseGirlEntity.PLAYER_TROPHIES))) {
            girl.getEntityData().set(BaseGirlEntity.PLAYER_TROPHIES, garter);
         }
      }

      boolean walking = girl.portWalkingToScene();   // her walk to her bed: synced for his client
      if (walking != girl.getEntityData().get(BaseGirlEntity.WALKING_TO_SCENE)) {
         girl.getEntityData().set(BaseGirlEntity.WALKING_TO_SCENE, walking);
      }

      boolean busy = busy(girl);
      form.quiet = busy ? 0 : Math.min(QUIET_TICKS, form.quiet + 1);
      if (!busy) {
         girl.setNoAi(form.quiet >= QUIET_TICKS);
         girl.snapTo(player.getX(), player.getY(), player.getZ(), player.getYRot(), player.getXRot());
         girl.setYHeadRot(player.getYHeadRot());
         girl.yBodyRot = player.yBodyRot;
         girl.setDeltaMovement(player.getDeltaMovement());
         girl.setOnGround(player.onGround());
         girl.setShiftKeyDown(player.isShiftKeyDown());
         girl.setSprinting(player.isSprinting());
         if (girl.isNoAi()) {
            Pregnancy.tick(girl);   // her AI (which ticks it) is off while she only follows him
         }

         if (form.held) {   // a scene of hers just ended: his body free again (gravity back: he floated over water after)
            form.held = false;
            player.noPhysics = player.isSpectator();
            player.setNoGravity(false);
            PacketHandler.networkWrapper.sendTo(new SetPlayerMovementPacket(true), player);   // (true: his keys free again; false locked them after every scene)
         }
      } else {
         girl.setNoAi(false);
         form.held = true;
         player.noPhysics = true;
         player.setNoGravity(true);
         player.setDeltaMovement(0.0, 0.0, 0.0);
         // only when he is far from her (a scene starting): his client moves him to her eyes every frame for the camera,
         // snapping him back every tick fought it (the camera stayed where his body was)
         if (player.position().distanceToSqr(girl.position()) > 9.0) {
            player.teleportTo((ServerLevel)girl.level(), girl.getX(), girl.getY(), girl.getZ(), Set.of(), player.getYRot(), player.getXRot(), false);
         }
      }
   }

   @SubscribeEvent
   public void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
      if (event.getEntity() instanceof ServerPlayer player) {
         String type = player.getPersistentData().getStringOr(TAG, "");
         if (!type.isEmpty() && java.util.Arrays.asList(GIRLS).contains(type)) {
            Form form = new Form(type);
            FORMS.put(player.getUUID(), form);   // her body is made on the next tick (follow)
         }
      }
   }

   @SubscribeEvent
   public void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
      if (event.getEntity() instanceof ServerPlayer player) {
         Form form = FORMS.remove(player.getUUID());
         if (form != null && form.girl != null) {
            keepBaby(player, form.girl);
            form.girl.discard();
         }

         INVITES.remove(player.getUUID());
         TURNS.removeIf(t -> t.player() == player);
      }
   }

   // ============================================================ invites

   /// SERVER: a player picked one of her scenes in her menu: the player who is her is asked first.
   static void invite(ServerPlayer from, int girlId, String menu) {
      if (!(from.level().getEntity(girlId) instanceof BaseGirlEntity girl) || !girl.playerOwned() || busy(girl) || girl.distanceToSqr(from) > 16.0 * 16.0) {
         return;
      }

      UUID ownerId = girl.playerOwner();
      if (ownerId.equals(from.getUUID()) || girlOf(from) != null && !BOTS.contains(from.getUUID())) {
         return;   // (a girl player asking another: no)
      }

      ServerPlayer owner = player(from.level().getServer(), ownerId);
      if (owner == null) {
         return;
      }

      long now = from.level().getServer().overworld().getGameTime();
      INVITES.put(ownerId, new Invite(girlId, from.getUUID(), menu, now + INVITE_TICKS));
      if (!BOTS.contains(ownerId)) {
         PacketHandler.networkWrapper.sendTo(GenderFluidPacket.ask(girlId, from.getUUID(), from.getName().getString(), menu, BOTS.contains(from.getUUID())), owner);
      }

      from.sendOverlayMessage(Component.translatable("goonercraft.genderfluid.asked", owner.getName().getString()));
   }

   /// SERVER: the player who is the girl ends her scene (Right Shift twice, like her partner can): reset as if her
   /// partner left it.
   static void leave(ServerPlayer owner) {
      BaseGirlEntity girl = girlOf(owner);
      if (girl == null || !busy(girl)) {
         return;
      }

      java.util.UUID partnerId = girl.getInteractionPlayerUUID();
      ServerPlayer partner = partnerId == null ? null : player(owner.level().getServer(), partnerId);
      if (partner != null) {
         com.goonercraft.networking.ResetGirlPacket.Handler.resetGirls(partner);
         if (!BOTS.contains(partnerId)) {
            PacketHandler.networkWrapper.sendTo(new SetPlayerMovementPacket(true), partner);
         }
      } else {
         girl.setInteractionPlayerUUID(null);
         girl.setCurrentAction(Action.NULL);
         girl.getEntityData().set(BaseGirlEntity.IS_ANCHORED, false);
      }
   }

   /// SERVER: her strip / dress up button in his inventory.
   public static void strip(ServerPlayer owner) {
      BaseGirlEntity girl = girlOf(owner);
      if (girl == null || busy(girl)) {
         return;
      }

      int outfit = girl.getEntityData().get(BaseGirlEntity.OUTFIT_INDEX);
      girl.getEntityData().set(BaseGirlEntity.OUTFIT_INDEX, outfit == 0 ? 1 : 0);
      owner.level().playSound(null, owner.getX(), owner.getY(), owner.getZ(), SoundEvents.ARMOR_EQUIP_LEATHER.value(), SoundSource.PLAYERS, 1.0F, 1.0F);
      ((ServerLevel)owner.level()).sendParticles(ParticleTypes.CHERRY_LEAVES, owner.getX(), owner.getY() + 1.0, owner.getZ(), 12, 0.4, 0.6, 0.4, 0.0);
   }

   /// SERVER: the player who is a girl masturbates (M, or the You tab): her own solo scene, steered by him.
   public static void solo(ServerPlayer owner) {
      BaseGirlEntity girl = girlOf(owner);
      if (girl == null || busy(girl) || girl.scenes().named("solo") == null) {
         return;
      }

      girl.scenes().start("solo");
   }

   /// Whether she is in her solo (her own scene, no partner).
   public static boolean inSolo(BaseGirlEntity girl) {
      com.goonercraft.entity.Action action = girl.getCurrentAction();
      return girl.getInteractionPlayerUUID() == null && action != null && action.name().startsWith("SOLO_");
   }

   /// SERVER: a bot (the Steve bot) asks the player who is this girl for one of her scenes.
   public static void botInvite(ServerPlayer bot, BaseGirlEntity girl, String menu) {
      invite(bot, girl.getId(), menu);
   }

   /// SERVER: the girl player's yes or no.
   static void answer(ServerPlayer owner, UUID from, boolean yes) {
      Invite invite = INVITES.get(owner.getUUID());
      if (invite == null || !invite.from().equals(from)) {
         return;
      }

      INVITES.remove(owner.getUUID());
      answered(owner, invite, yes);
   }

   /// SERVER: `from` asks `partner` to let him join the scene with her ([com.goonercraft.entity.JoinScenes]): the same
   /// yes / no box as an invite; the menu names the join.
   public static void askJoin(ServerPlayer from, ServerPlayer partner, BaseGirlEntity girl, String menu) {
      long now = from.level().getServer().overworld().getGameTime();
      INVITES.put(partner.getUUID(), new Invite(girl.getId(), from.getUUID(), JOIN + menu, now + INVITE_TICKS));
      if (BOTS.contains(partner.getUUID())) {   // a bot partner says yes
         INVITES.remove(partner.getUUID());
         com.goonercraft.entity.JoinScenes.answered(girl, from, partner, true);
         return;
      }

      PacketHandler.networkWrapper.sendTo(GenderFluidPacket.ask(girl.getId(), from.getUUID(), from.getName().getString(), menu, BOTS.contains(from.getUUID())), partner);
      from.sendOverlayMessage(Component.translatable("goonercraft.genderfluid.asked", partner.getName().getString()));
   }

   /// An invite's menu is a join ([#askJoin]) when it starts with this.
   static final String JOIN = "join|";

   static void answered(ServerPlayer owner, Invite invite, boolean yes) {
      ServerPlayer from = player(owner.level().getServer(), invite.from());
      if (invite.menu().startsWith(JOIN)) {   // a join, not an invite: her partner answered
         if (from != null && owner.level().getEntity(invite.girl()) instanceof BaseGirlEntity girl) {
            com.goonercraft.entity.JoinScenes.answered(girl, from, owner, yes);
         }
         return;
      }

      if (from == null || !(owner.level().getEntity(invite.girl()) instanceof BaseGirlEntity girl) || busy(girl)) {
         return;
      }

      if (yes && BOTS.contains(from.getUUID())) {   // a bot has no client to run her menu code: it runs here
         girl.setNoAi(false);
         girl.doAction(invite.menu(), from.getUUID());
         return;
      }

      if (yes) {
         girl.setNoAi(false);   // her scene setup (walking, anchoring) needs her AI from now on
      }

      PacketHandler.networkWrapper.sendTo(GenderFluidPacket.result(invite.girl(), invite.menu(), yes, owner.getName().getString()), from);
   }
}
