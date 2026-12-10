package com.goonercraft.entity;

import com.goonercraft.client.entity.PortEntityClient;
import com.goonercraft.entity.ai.WatchClosestGirlGoal;
import com.goonercraft.scene.SceneDefinition;
import java.util.List;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.world.DifficultyInstance;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.SpawnGroupData;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.goal.WaterAvoidingRandomStrollGoal;
import net.minecraft.world.entity.npc.villager.VillagerType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.ServerLevelAccessor;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;

/// Villager woman (roadmap 9): a grown village woman - adults only, baby villagers stay vanilla - the fourth character
/// added after the port. Her body is Bia's rig made human (`tools/villager_model.py`): chestnut braid, green kerchief,
/// blouse, corset, skirt and apron, a villager's button nose. Her animations start as Bia's (`tools/villager_animations.py`)
/// and her scenes are Bia's anal and doggy as scene files (`data/goonercraft/scenes/villager_woman/`), paid in emeralds.
///
/// Like a vanilla villager she has a biome type (plains, desert, savanna, snow, taiga, jungle, swamp - [#TYPES]), taken
/// from where she spawned (`VillagerType.byBiome`); it only recolours her clothes (`textures/entity/villager/
/// villager_<type>.png`, painted by `tools/villager_texture.py`). About 40 % of them are married: every service costs
/// twice the character file's price then ([#scenePrice]), and her menu says so ([#menuNote]). Both are rolled once
/// and saved. She also sells skins ([com.goonercraft.reskin.SkinShop]) - half price for a day after a
/// service with her ([#DISCOUNT_UNTIL]).
///
/// She talks like a woman of her village ([#line]): a greeting when you right-click her (her biome's lines, at night or
/// in the rain her own lines for that, a married one often about her husband), a line when the scene peaks and a
/// goodbye when it ends; after a service she sometimes gives you something from her kitchen ([#GIFTS]). Lang keys
/// `villager_woman.<greet|climax|bye>.<type|married|night|rain>.<n>`, numbered from 1 (add lines, no code).
/// Her voice is LecheryAmoreVA's voice A (`voice.villager_woman.*`, wired into her scene files by
/// `tools/villager_animations.py`); idle near you she breathes quietly now and then ([#BREATH_PAUSE]).
///
/// She is not a vanilla villager, so trading stays as it is. Name, size, animation group and prices:
/// `data/goonercraft/characters/villager_woman.json`.
public class VillagerWomanEntity extends DataSceneGirlEntity {
   /// Her biome types, the vanilla villager type names; plains is her plain texture.
   public static final List<String> TYPES = List.of("plains", "desert", "savanna", "snow", "taiga", "jungle", "swamp");
   public static final EntityDataAccessor<String> TYPE = SynchedEntityData.defineId(VillagerWomanEntity.class, EntityDataSerializers.STRING);
   public static final EntityDataAccessor<Boolean> MARRIED = SynchedEntityData.defineId(VillagerWomanEntity.class, EntityDataSerializers.BOOLEAN);
   static final float MARRIED_CHANCE = 0.4F;
   /// Her husband's name (married ones): her lines say it (`{husband}` in a lang line). Rolled with [#MARRIED], saved.
   public static final EntityDataAccessor<String> HUSBAND = SynchedEntityData.defineId(VillagerWomanEntity.class, EntityDataSerializers.STRING);
   static final List<String> HUSBANDS = List.of("Bram", "Tobin", "Edric", "Hollis", "Garrett", "Wendel", "Osric", "Fenn",
      "Jorah", "Mattias", "Aldo", "Bertram", "Cedric", "Dunstan", "Gideon", "Harold", "Ivo", "Lambert", "Merrick", "Rowan");
   /// Game time until which her skins cost half ([com.goonercraft.reskin.SkinShop]): set when a scene with her
   /// ends. Synced (her trade panel shows the struck-through price); never explained in game.
   public static final EntityDataAccessor<Long> DISCOUNT_UNTIL = SynchedEntityData.defineId(VillagerWomanEntity.class, EntityDataSerializers.LONG);

   /// What she gives after a service now and then, by type: something from a village kitchen of her biome.
   static final java.util.Map<String, net.minecraft.world.item.Item> GIFTS = java.util.Map.of(
      "plains", net.minecraft.world.item.Items.BREAD, "desert", net.minecraft.world.item.Items.RABBIT_STEW,
      "savanna", net.minecraft.world.item.Items.BAKED_POTATO, "snow", net.minecraft.world.item.Items.PUMPKIN_PIE,
      "taiga", net.minecraft.world.item.Items.SWEET_BERRIES, "jungle", net.minecraft.world.item.Items.COOKIE,
      "swamp", net.minecraft.world.item.Items.MUSHROOM_STEW);
   static final float GIFT_CHANCE = 0.35F;
   /// Ticks between two greetings of hers (right-clicking her again does not repeat it).
   static final int GREET_PAUSE = 600;

   /// CLIENT: when she last greeted, the step her climax line was said for, and whether the local player is her partner
   /// in the running scene (for the goodbye once it is over).
   int lastGreeting = -GREET_PAUSE;
   SceneDefinition.Step climaxSaid;
   boolean partnerHere;
   /// CLIENT: in a scene she types in chat now and then (never the dialogue box): a line when a step starts
   /// (`villager_woman.scene.<scene>.<step>.<married|single>.<n>`), and once, when he is close and wears no condom, she asks him
   /// to pull out (`villager_woman.condom.<n>`).
   SceneDefinition.Step stepSaid;
   boolean condomWarned;
   int lastSceneLine = -1000;
   static final int SCENE_LINE_PAUSE = 160;
   static final double CLOSE = 0.8;
   /// CLIENT: the tick of her next quiet breath while she idles near you ([#BREATH_PAUSE] apart, give or take half).
   int nextBreath = -1;
   static final int BREATH_PAUSE = 900;
   /// Off (the user: her random idle breaths sounded like moans out of nowhere).
   static final boolean IDLE_BREATH = false;

   /// The player she follows to a private room (his UUID, "" = nobody): he asked her to in her room talk
   /// ([#askForRoom]). Synced (her menu offers to stop it).
   public static final EntityDataAccessor<String> FOLLOWING = SynchedEntityData.defineId(VillagerWomanEntity.class, EntityDataSerializers.STRING);
   /// A private room: a closed space around her (no sky, at most [#ROOM_MAX] air blocks within her feet and three above)
   /// with nobody else in it and at least [#ROOM_FLOOR] blocks of floor; bed scenes also need a bed in it.
   static final int ROOM_MAX = 600;
   static final int ROOM_FLOOR = 6;

   WaterAvoidingRandomStrollGoal strollGoal;
   WatchClosestGirlGoal watchGoal;

   public VillagerWomanEntity(EntityType<? extends VillagerWomanEntity> type, Level world) {
      super(type, world);
   }

   public VillagerWomanEntity(Level world) {
      this(com.goonercraft.girl.GirlTypes.VILLAGER_WOMAN.get(), world);
   }

   public static AttributeSupplier.Builder createAttributes() {
      return BaseGirlEntity.createAttributes();
   }

   @Override
   protected void entityInit() {
      super.entityInit();
      this.entityDataManager.register(TYPE, "plains");
      this.entityDataManager.register(MARRIED, false);
      this.entityDataManager.register(HUSBAND, "");
      this.entityDataManager.register(FOLLOWING, "");
      this.entityDataManager.register(DISCOUNT_UNTIL, 0L);
   }

   /// Whether her skins cost half right now (after-service discount).
   public boolean skinDiscount() {
      return this.level().getGameTime() < this.entityDataManager.get(DISCOUNT_UNTIL);
   }

   /// A service with her is over: her skins cost half for a day (does not stack - it only restarts), and now and then
   /// she gives her partner something from her kitchen ([#GIFTS]).
   @Override
   protected void onSceneEnded(SceneDefinition scene, java.util.UUID partner) {
      this.entityDataManager.set(DISCOUNT_UNTIL, this.level().getGameTime() + com.goonercraft.reskin.SkinShop.DISCOUNT_TICKS);
      com.goonercraft.Main.LOGGER.info("[skins] {} gives half-price skins until {}", this.getDisplayNameText(), this.entityDataManager.get(DISCOUNT_UNTIL));
      Player player = partner == null ? null : this.level().getPlayerByUUID(partner);
      if (player != null && this.random.nextFloat() < GIFT_CHANCE && this.level() instanceof net.minecraft.server.level.ServerLevel server) {
         ItemStack gift = new ItemStack(GIFTS.getOrDefault(this.villagerType(), net.minecraft.world.item.Items.BREAD));
         if (!player.getInventory().add(gift)) {
            player.spawnAtLocation(server, gift);
         }

         player.sendOverlayMessage(net.minecraft.network.chat.Component.translatable("goonercraft.villager_woman.gift", this.getDisplayNameText()));
      }
   }

   /// A random line of a pool (`villager_woman.<what>.<pool>.<n>`, n from 1 while the lang file has it), or null.
   String line(String what, String pool) {
      net.minecraft.locale.Language language = net.minecraft.locale.Language.getInstance();
      String prefix = "villager_woman." + what + "." + pool + ".";
      int count = 0;
      while (language.has(prefix + (count + 1))) {
         count++;
      }

      return count == 0 ? null : this.withHusband(language.getOrDefault(prefix + (1 + this.random.nextInt(count))));
   }

   /// BOTH SIDES: why the room she stands in is no place for this scene (a lang key), or null when it is private.
   public String roomProblem(SceneDefinition scene, Player partner) {
      Level level = this.level();
      BlockPos start = this.blockPosition();
      if (!level.getBlockState(start).getCollisionShape(level, start).isEmpty()) {
         start = start.above();
      }

      java.util.Set<BlockPos> room = new java.util.HashSet<>();
      java.util.ArrayDeque<BlockPos> queue = new java.util.ArrayDeque<>();
      room.add(start);
      queue.add(start);
      int floorY = start.getY();
      boolean bed = false;
      while (!queue.isEmpty()) {
         BlockPos pos = queue.poll();
         if (room.size() > ROOM_MAX || level.canSeeSky(pos)) {
            return "goonercraft.villager_woman.room.open";
         }

         for (net.minecraft.core.Direction direction : net.minecraft.core.Direction.values()) {
            BlockPos next = pos.relative(direction);
            if (next.getY() < floorY || next.getY() > floorY + 3 || room.contains(next)) {
               continue;
            }

            net.minecraft.world.level.block.state.BlockState state = level.getBlockState(next);
            if (state.getBlock() instanceof net.minecraft.world.level.block.BedBlock) {
               bed = true;
            }

            if (state.getCollisionShape(level, next).isEmpty()) {
               room.add(next);
               queue.add(next);
            }
         }
      }

      final int floorAt = floorY;
      long floor = room.stream().filter(pos -> pos.getY() == floorAt).count();
      if (floor < ROOM_FLOOR) {
         return "goonercraft.villager_woman.room.small";
      }

      int minX = Integer.MAX_VALUE, minZ = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE, maxZ = Integer.MIN_VALUE;
      for (BlockPos pos : room) {
         minX = Math.min(minX, pos.getX());
         maxX = Math.max(maxX, pos.getX());
         minZ = Math.min(minZ, pos.getZ());
         maxZ = Math.max(maxZ, pos.getZ());
      }

      net.minecraft.world.phys.AABB box = new net.minecraft.world.phys.AABB(minX, floorY, minZ, maxX + 1, floorY + 4, maxZ + 1);
      boolean crowded = !level.getEntitiesOfClass(net.minecraft.world.entity.LivingEntity.class, box,
         // (not his own body: his first person model, or the girl he is with Gender Fluid; on his client they stood in
         // the room with him and she always found it crowded)
         other -> other != this && other != partner && other.isAlive() && !(other instanceof SelfEntity)
            && !(other instanceof BaseGirlEntity girl && girl.playerOwned() && partner.getUUID().equals(girl.playerOwner()))
            && (room.contains(other.blockPosition()) || room.contains(other.blockPosition().above()))).isEmpty();
      if (crowded) {
         return "goonercraft.villager_woman.room.people";
      }

      return bedScene(scene) && !bed ? "goonercraft.villager_woman.room.nobed" : null;
   }

   /// CLIENT, her menu: he picked a service. Not in a private room yet: she says so in her box (first time: his
   /// emeralds caught her eye, then that they need a room) and offers to follow him; true then (nothing is paid).
   public boolean askForRoom(SceneDefinition scene, Player player) {
      String problem = this.roomProblem(scene, player);
      if (problem == null) {
         return false;
      }

      boolean following = player.getUUID().toString().equals(this.entityDataManager.get(FOLLOWING));
      net.minecraft.locale.Language language = net.minecraft.locale.Language.getInstance();
      String said;
      List<String> choices;
      if (!following) {
         String offer = this.isMarried() ? "goonercraft.villager_woman.room.offer.married" : "goonercraft.villager_woman.room.offer";
         said = this.withHusband(language.getOrDefault(offer)) + "\n\n" + language.getOrDefault(problem);
         choices = List.of(language.getOrDefault("goonercraft.villager_woman.room.follow"), language.getOrDefault("goonercraft.villager_woman.room.nevermind"));
      } else {
         said = language.getOrDefault(problem);
         choices = List.of(language.getOrDefault("goonercraft.villager_woman.room.keep"), language.getOrDefault("goonercraft.villager_woman.room.stop"));
      }

      String who = player.getUUID().toString();
      com.goonercraft.client.gui.DialogueBox.showLocal(this.getId(), this.getName().getString(), said, choices, "flirty", 34.0F, 1.05F, index -> {
         if (!following && index == 0) {
            this.changeDataParameterFromClient("villagerFollow", who);
            this.sendGirlChatMessage(language.getOrDefault("goonercraft.villager_woman.room.leadway"));
         } else if (following && index == 1) {
            this.changeDataParameterFromClient("villagerFollow", "");
         }
      });
      return true;
   }

   /// SERVER: she follows the player she was asked to (to his private room), until a scene starts, he is far off or
   /// gone, or he tells her to stop.
   void tickFollowing(net.minecraft.server.level.ServerLevel level) {
      String who = this.entityDataManager.get(FOLLOWING);
      if (who.isEmpty()) {
         return;
      }

      Player player = level.getPlayerByUUID(java.util.UUID.fromString(who));
      if (player == null || this.getCurrentAction() != Action.NULL || player.distanceTo(this) > 40.0F) {
         this.entityDataManager.set(FOLLOWING, "");
         this.getNavigation().stop();
         return;
      }

      if (!this.getEntityData().get(GIRL_HAND_STATES).isEmpty() || this.tickCount % 10 != 0) {
         return;
      }

      if (player.distanceTo(this) > 2.6F) {
         this.getNavigation().moveTo(player, 0.55);
      } else {
         this.getNavigation().stop();
         this.getLookControl().setLookAt(player, 30.0F, 30.0F);
      }
   }

   public void setFollowing(String who) {
      this.entityDataManager.set(FOLLOWING, who == null || who.equals("null") ? "" : who);
      if (this.entityDataManager.get(FOLLOWING).isEmpty()) {
         this.getNavigation().stop();
      }
   }

   /// `{husband}` in her line: her husband's name (or just "my husband").
   public String withHusband(String line) {
      String name = this.entityDataManager.get(HUSBAND);
      return line.replace("{husband}", name.isEmpty() ? "my husband" : name);
   }

   /// CLIENT, her partner: her chat lines during a scene (see [#stepSaid]).
   void sceneChat(SceneDefinition.Step step) {
      SceneDefinition running = this.scene();
      String key = "scene." + (running == null ? "" : running.id.getPath().substring(running.id.getPath().indexOf('/') + 1)) + "." + step.name;
      if (step != this.stepSaid) {
         this.stepSaid = step;
         boolean first = step.name.equals("insert") || step.name.equals("lay");
         if (first || this.tickCount - this.lastSceneLine > SCENE_LINE_PAUSE && this.random.nextFloat() < 0.6F) {
            String line = this.isMarried() && this.random.nextFloat() < 0.6F ? this.line(key, "married") : null;
            if (line == null) {
               line = this.line(key, "single");
            }

            if (line != null) {
               this.lastSceneLine = this.tickCount;
               this.sendGirlChatMessage(line);
            }
         }
      }

      if (!this.condomWarned && running != null && running.vaginal && !step.last && this.entityDataManager.get(CONDOM) < 0
         && com.goonercraft.client.gui.HornyMeterHud.meterValue >= CLOSE) {
         this.condomWarned = true;
         String line = this.line("condom", this.isMarried() ? "married" : "single");
         if (line != null) {
            this.lastSceneLine = this.tickCount;
            this.sendGirlChatMessage(line);
         }
      }
   }

   /// Her line for this moment: a married one talks about her husband half the time, else her biome's (and at night or
   /// in the rain, for a greeting, sometimes that instead).
   String moodLine(String what) {
      String line = null;
      if (this.isMarried() && this.random.nextBoolean()) {
         line = this.line(what, "married");
      } else if (what.equals("greet") && this.random.nextFloat() < 0.4F) {
         line = this.level().isRainingAt(this.blockPosition()) ? this.line(what, "rain") : this.level().isDarkOutside() ? this.line(what, "night") : null;
      }

      return line != null ? line : this.line(what, this.villagerType());
   }

   // (her greeting is her dialogue now: data/goonercraft/dialogue/villager_woman.json, through her menu's Talk)

   /// SERVER: while a scene of hers runs, the house is hers: she locks the door (says so when they are indoors) and the
   /// village men stay out, the ones inside walk out and any that won't are put outside. Night or not.
   static final double PRIVACY = 8.0;
   private boolean doorLocked;
   private final java.util.Map<java.util.UUID, Integer> lingering = new java.util.HashMap<>();

   /// Her bed scenes (scene files with `"bed": true`): played on the foot block of the nearest bed,
   /// facing its head (tools/villager_scene_polish.py: she lies back along the bed, her partner stands at its foot). She
   /// walks to the floor a step out from the foot first; her climb animation starts her there and hops her onto it.
   static final int BED_WALK_TICKS = 200;
   /// SERVER, while she walks to the bed: the foot block's centre, where she stands before her hop, and her yaw there.
   Vec3 bedFoot;
   Vec3 bedStep;
   float bedYaw;
   int bedTicks;

   static boolean bedScene(SceneDefinition scene) {
      return scene.bed;
   }

   @Override
   protected boolean readyForScene(SceneDefinition scene, net.minecraft.server.level.ServerPlayer partner) {
      if (!bedScene(scene)) {
         return true;
      }

      if (scene.bedWalkStep != null) {   // she pays and strips here first; her walk to the bed is a step of the scene
         String problem = this.findBed();
         if (problem != null) {
            partner.sendSystemMessage(net.minecraft.network.chat.Component.translatable(problem, this.getDisplayName()));
            this.getEntityData().set(GIRL_HAND_STATES, "");
            this.setInteractionPlayerUUID(null);
            this.bedFoot = null;
            return false;
         }

         return true;
      }

      if (this.bedFoot == null) {
         String problem = this.findBed();
         if (problem != null) {
            partner.sendSystemMessage(net.minecraft.network.chat.Component.translatable(problem, this.getDisplayName()));
            this.getEntityData().set(GIRL_HAND_STATES, "");
            this.setInteractionPlayerUUID(null);
            return false;
         }

         this.bedTicks = 0;
         this.getNavigation().moveTo(this.bedStep.x, this.bedStep.y, this.bedStep.z, 0.45);
      }

      if (this.position().distanceTo(this.bedStep) > 0.5 && this.bedTicks++ < BED_WALK_TICKS) {
         if (this.bedTicks % 40 == 0) {
            this.getNavigation().moveTo(this.bedStep.x, this.bedStep.y, this.bedStep.z, 0.45);
         }

         return false;
      }

      // on the foot block (her climb animation draws her a step out, where she stands, then hops her onto it)
      this.getNavigation().stop();
      this.teleportTo(this.bedFoot.x, this.bedFoot.y, this.bedFoot.z);
      return true;
   }

   @Override
   protected float sceneYaw(SceneDefinition scene, Player partner) {
      if (this.bedFoot == null || !bedScene(scene) || scene.bedWalkStep != null) {   // facing him to pay and strip
         return super.sceneYaw(scene, partner);
      }

      this.bedFoot = null;
      return this.bedYaw;
   }

   /// SERVER: true while her scene's `bed_walk` step walks her to the bed.
   boolean bedWalking;

   @Override
   protected boolean walkingInScene() {
      return this.bedWalking;
   }

   /// SERVER, her scene's `bed_walk` step: off her spot (no longer anchored), along to the floor a step out from the bed's
   /// foot, then anchored on the foot block facing the bed's head; the step's `next` (her hop onto the bed) follows.
   void tickBedWalkStep() {
      SceneDefinition scene = this.runningScene();
      SceneDefinition.Step step = scene == null || scene.bedWalkStep == null ? null : scene.stepOf(this.getCurrentAction());
      if (step == null || !step.name.equals(scene.bedWalkStep) || this.bedFoot == null) {
         this.bedWalking = false;
         return;
      }

      if (!this.bedWalking) {
         this.bedWalking = true;
         this.bedTicks = 0;
         this.getEntityData().set(IS_ANCHORED, false);
         this.noPhysics = false;
         this.setNoGravity(false);
         this.getNavigation().moveTo(this.bedStep.x, this.bedStep.y, this.bedStep.z, 0.5);
         return;
      }

      this.bedTicks++;
      if (this.position().distanceTo(this.bedStep) > 0.5 && this.bedTicks < BED_WALK_TICKS) {
         if (this.bedTicks % 40 == 0) {
            this.getNavigation().moveTo(this.bedStep.x, this.bedStep.y, this.bedStep.z, 0.5);
         }

         return;
      }

      this.bedWalking = false;
      this.getNavigation().stop();
      this.teleportTo(this.bedFoot.x, this.bedFoot.y, this.bedFoot.z);
      this.setDeltaMovement(0.0, 0.0, 0.0);
      this.setYRot(this.bedYaw);
      this.yBodyRot = this.bedYaw;
      this.yHeadRot = this.bedYaw;
      this.setYawRotation(this.bedYaw);
      this.setTargetPosition(this.bedFoot);
      this.getEntityData().set(IS_ANCHORED, true);
      this.noPhysics = true;
      this.setNoGravity(true);
      this.bedFoot = null;
      if (step.next != null) {
         this.setCurrentAction(scene.steps.get(step.next).action);
      }
   }

   /// The nearest bed with room at its foot: [#bedFoot], [#bedStep], [#bedYaw]. A lang key saying why not, or null.
   String findBed() {
      BlockPos bed = this.getNearestBed(this.blockPosition());
      if (bed == null) {
         return "goonercraft.villager_woman.nobed";
      }

      net.minecraft.world.level.block.state.BlockState state = this.level().getBlockState(bed);
      if (!(state.getBlock() instanceof net.minecraft.world.level.block.BedBlock)) {
         return "goonercraft.villager_woman.nobed";
      }

      net.minecraft.core.Direction toHead = state.getValue(net.minecraft.world.level.block.BedBlock.FACING);
      BlockPos foot = state.getValue(net.minecraft.world.level.block.BedBlock.PART) == net.minecraft.world.level.block.state.properties.BedPart.HEAD
         ? bed.relative(toHead.getOpposite()) : bed;
      BlockPos step = foot.relative(toHead.getOpposite());
      if (!this.level().getBlockState(step).getCollisionShape(this.level(), step).isEmpty()
         || !this.level().getBlockState(step.above()).getCollisionShape(this.level(), step.above()).isEmpty()) {
         com.goonercraft.Main.LOGGER.info("[villager_woman] bed {} foot blocked at {}: {} / {}", bed, step,
            this.level().getBlockState(step), this.level().getBlockState(step.above()));
         return "goonercraft.villager_woman.bedblocked";
      }

      this.bedFoot = Vec3.atBottomCenterOf(foot);
      // where the climb animation starts her: 13/16 of a block out from the foot's centre
      this.bedStep = this.bedFoot.add(Vec3.atLowerCornerOf(toHead.getOpposite().getUnitVec3i()).scale(13.0 / 16.0));
      this.bedYaw = toHead.toYRot();
      return null;
   }

   @Override
   public void updateAITasks() {
      super.updateAITasks();
      if (!(this.level() instanceof net.minecraft.server.level.ServerLevel level)) {
         return;
      }

      if (this.bedFoot != null && this.getEntityData().get(GIRL_HAND_STATES).isEmpty() && this.runningScene() == null) {
         this.bedFoot = null;   // the bed scene she walked for was given up
      }

      this.tickBedWalkStep();
      this.tickFollowing(level);

      if (this.runningScene() == null) {
         this.doorLocked = false;
         this.lingering.clear();
         return;
      }

      boolean indoors = !level.canSeeSky(this.blockPosition().above());
      if (!this.doorLocked) {
         this.doorLocked = true;
         if (indoors) {
            this.closeDoors(level);
            java.util.UUID partner = this.getInteractionPlayerUUID();
            Player player = partner == null ? null : level.getPlayerByUUID(partner);
            if (player != null) {
               player.sendSystemMessage(net.minecraft.network.chat.Component.translatable("goonercraft.villager_woman.locked", this.getDisplayName()));
            }
         }
      }

      if (this.tickCount % 20 != 0) {
         return;
      }

      for (net.minecraft.world.entity.npc.villager.Villager man : level.getEntitiesOfClass(net.minecraft.world.entity.npc.villager.Villager.class,
         this.getBoundingBox().inflate(PRIVACY, 3.0, PRIVACY))) {
         Vec3 away = this.outside(level, man);
         if (away == null) {
            continue;
         }

         int seen = this.lingering.merge(man.getUUID(), 1, Integer::sum);
         if (seen > 4 && man.distanceTo(this) < 6.0) {
            man.teleportTo(away.x, away.y, away.z);   // he wouldn't leave: out he goes
            this.lingering.remove(man.getUUID());
         } else {
            man.getBrain().setMemory(net.minecraft.world.entity.ai.memory.MemoryModuleType.WALK_TARGET,
               new net.minecraft.world.entity.ai.memory.WalkTarget(away, 0.6F, 1));
         }
      }

      if (indoors && this.tickCount % 100 == 0) {
         this.closeDoors(level);
      }
   }

   /// Shuts the doors around her (a villager who opens one is sent off again).
   void closeDoors(net.minecraft.server.level.ServerLevel level) {
      for (net.minecraft.core.BlockPos pos : net.minecraft.core.BlockPos.betweenClosed(this.blockPosition().offset(-6, -2, -6), this.blockPosition().offset(6, 2, 6))) {
         net.minecraft.world.level.block.state.BlockState state = level.getBlockState(pos);
         if (state.getBlock() instanceof net.minecraft.world.level.block.DoorBlock door && state.getValue(net.minecraft.world.level.block.DoorBlock.OPEN)
            && state.getValue(net.minecraft.world.level.block.DoorBlock.HALF) == net.minecraft.world.level.block.state.properties.DoubleBlockHalf.LOWER) {
            door.setOpen(null, level, state, pos.immutable(), false);
         }
      }
   }

   /// A free spot outside, away from her, for this man to go to; null when he is far enough and outdoors already.
   Vec3 outside(net.minecraft.server.level.ServerLevel level, net.minecraft.world.entity.Entity man) {
      Vec3 from = this.position();
      Vec3 dir = man.position().subtract(from).multiply(1.0, 0.0, 1.0);
      if (dir.lengthSqr() < 1.0E-3) {
         dir = new Vec3(1.0, 0.0, 0.0);
      }

      dir = dir.normalize();
      boolean manIndoors = !level.canSeeSky(man.blockPosition().above());
      if (man.distanceTo(this) > 6.0 && !manIndoors) {
         return null;
      }

      for (int tries = 0; tries < 8; tries++) {
         double angle = (tries - 4) * 0.4;
         Vec3 d = new Vec3(dir.x * Math.cos(angle) - dir.z * Math.sin(angle), 0.0, dir.x * Math.sin(angle) + dir.z * Math.cos(angle));
         Vec3 spot = from.add(d.scale(PRIVACY + 4.0));
         int y = level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, (int)Math.floor(spot.x), (int)Math.floor(spot.z));
         net.minecraft.core.BlockPos ground = net.minecraft.core.BlockPos.containing(spot.x, y, spot.z);
         if (Math.abs(y - this.getY()) < 6 && level.canSeeSky(ground) && !level.getBlockState(ground.below()).getFluidState().isSource()) {
            return new Vec3(ground.getX() + 0.5, y, ground.getZ() + 0.5);
         }
      }

      return null;
   }

   /// CLIENT (her partner's): a line as the scene reaches its last step, a goodbye once it is over.
   @Override
   public void onUpdate() {
      super.onUpdate();
      if (!this.level().isClientSide()) {
         return;
      }

      SceneDefinition.Step step = this.step();
      if (IDLE_BREATH && step == null && this.getCurrentAction() == Action.NULL) {
         if (this.nextBreath < 0 || this.tickCount >= this.nextBreath) {
            if (this.nextBreath >= 0 && this.isLocalPlayerNearby() && this.distanceToSqr(PortEntityClient.localPlayer()) < 64.0) {
               net.minecraft.sounds.SoundEvent breath = com.goonercraft.scene.SceneDefinitions.sound("goonercraft:voice.villager_woman.breath");
               if (breath != null) {
                  this.playSoundAtVolume(breath, 0.45F);
               }
            }

            this.nextBreath = this.tickCount + BREATH_PAUSE / 2 + this.random.nextInt(BREATH_PAUSE);
         }
      }

      if (step != null && this.isControlledByLocalPlayer()) {
         this.partnerHere = true;
         this.sceneChat(step);
         if (step.last && step != this.climaxSaid) {
            this.climaxSaid = step;
            String line = this.moodLine("climax");
            if (line != null) {
               this.sendGirlChatMessage(line);
            }
         }
      } else if (step == null && this.partnerHere && this.getCurrentAction() == Action.NULL) {
         this.partnerHere = false;
         this.climaxSaid = null;
         this.stepSaid = null;
         this.condomWarned = false;
         String line = this.moodLine("bye");
         if (line != null) {
            this.sendChatMessage(line);
         }
      }
   }

   /// Her type from the biome she spawns in (spawn egg and summon included), married or not.
   @Nullable
   @Override
   public SpawnGroupData finalizeSpawn(ServerLevelAccessor level, DifficultyInstance difficulty, EntitySpawnReason spawnReason, @Nullable SpawnGroupData data) {
      String type = VillagerType.byBiome(level.getBiome(this.blockPosition())).identifier().getPath();
      this.entityDataManager.set(TYPE, TYPES.contains(type) ? type : "plains");
      this.entityDataManager.set(MARRIED, this.random.nextFloat() < MARRIED_CHANCE);
      this.entityDataManager.set(HUSBAND, this.isMarried() ? HUSBANDS.get(this.random.nextInt(HUSBANDS.size())) : "");
      return super.finalizeSpawn(level, difficulty, spawnReason, data);
   }

   public String villagerType() {
      return this.entityDataManager.get(TYPE);
   }

   public boolean isMarried() {
      return this.entityDataManager.get(MARRIED);
   }

   /// Port screenshots: one look per shot (`variant=<type>`, `variant=married` or `variant=discount`).
   public void portVariant(String variant) {
      if (variant.equals("discount")) {
         this.entityDataManager.set(DISCOUNT_UNTIL, this.level().getGameTime() + com.goonercraft.reskin.SkinShop.DISCOUNT_TICKS);
      } else if (variant.equals("married")) {
         this.entityDataManager.set(MARRIED, true);
      } else if (TYPES.contains(variant)) {
         this.entityDataManager.set(TYPE, variant);
      }
   }

   @Override
   public String textureVariant() {
      String type = this.villagerType();
      return type.equals("plains") ? "" : type;
   }

   /// Married: every act costs twice as much (the menu takes this price; trades stay as they are).
   @Override
   public ItemStack scenePrice(SceneDefinition scene) {
      ItemStack price = super.scenePrice(scene);
      if (price != null && this.isMarried()) {
         price.setCount(price.getCount() * 2);
      }

      return price;
   }

   @Override
   public String menuNote() {
      return this.isMarried() ? "goonercraft.villager_woman.married" : "goonercraft.villager_woman.single";
   }

   /// Only the services her character file prices (three: a village woman isn't a courtesan).
   @Override
   public java.util.List<SceneDefinition> scenesFor(Player player) {
      com.goonercraft.character.CharacterDefinition character = this.character();
      return super.scenesFor(player).stream().filter(scene -> character == null || character.services.containsKey(scene.id.toString())).toList();
   }

   @Override
   public void writeEntityToNBT(ValueOutput nbt) {
      super.writeEntityToNBT(nbt);
      nbt.putString("goonercraft:villagerType", this.villagerType());
      nbt.putBoolean("goonercraft:married", this.isMarried());
      nbt.putString("goonercraft:husband", this.entityDataManager.get(HUSBAND));
      nbt.putLong("goonercraft:skinDiscount", this.entityDataManager.get(DISCOUNT_UNTIL));
   }

   @Override
   public void readEntityFromNBT(ValueInput nbt) {
      super.readEntityFromNBT(nbt);
      String type = nbt.getStringOr(com.goonercraft.compat.OldModId.key(nbt, "goonercraft:villagerType"), "plains");
      this.entityDataManager.set(TYPE, TYPES.contains(type) ? type : "plains");
      this.entityDataManager.set(MARRIED, nbt.getBooleanOr(com.goonercraft.compat.OldModId.key(nbt, "goonercraft:married"), false));
      String husband = nbt.getStringOr(com.goonercraft.compat.OldModId.key(nbt, "goonercraft:husband"), "");   // older saves: married without a name, one now
      this.entityDataManager.set(HUSBAND, husband.isEmpty() && this.isMarried() ? HUSBANDS.get(this.random.nextInt(HUSBANDS.size())) : husband);
      this.entityDataManager.set(DISCOUNT_UNTIL, nbt.getLongOr(com.goonercraft.compat.OldModId.key(nbt, "goonercraft:skinDiscount"), 0L));
   }

   /// Village women live in villages (not in the wild): for each villager a village is built with, often a woman too,
   /// beside him (married to him now and then, see [#finalizeSpawn]).
   static final float PER_VILLAGER = 0.6F;

   public static class Events {
      @net.neoforged.bus.api.SubscribeEvent
      public void onFinalizeSpawn(net.neoforged.neoforge.event.entity.living.FinalizeSpawnEvent event) {
         if (!(event.getEntity() instanceof net.minecraft.world.entity.npc.villager.Villager villager) || villager.isBaby()
            || event.getSpawnType() != EntitySpawnReason.STRUCTURE || event.getLevel().getRandom().nextFloat() >= PER_VILLAGER) {
            return;
         }

         ServerLevelAccessor level = event.getLevel();
         VillagerWomanEntity woman = com.goonercraft.girl.GirlTypes.VILLAGER_WOMAN.get().create(level.getLevel(), EntitySpawnReason.STRUCTURE);
         if (woman == null) {
            return;
         }

         woman.snapTo(villager.getX() + level.getRandom().nextDouble() - 0.5, villager.getY(), villager.getZ() + level.getRandom().nextDouble() - 0.5,
            level.getRandom().nextFloat() * 360.0F, 0.0F);
         woman.finalizeSpawn(level, event.getDifficulty(), EntitySpawnReason.STRUCTURE, null);
         woman.setPersistenceRequired();
         level.addFreshEntity(woman);
      }
   }

   @Override
   protected void initEntityAI() {
      this.strollGoal = new WaterAvoidingRandomStrollGoal(this, 0.35);
      this.watchGoal = new WatchClosestGirlGoal(this, Player.class, 4.0F, 1.0F);
      this.tasks.addTask(5, this.strollGoal);
      this.tasks.addTask(6, this.watchGoal);
   }
}
