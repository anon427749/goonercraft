package com.goonercraft.porttest;

import com.goonercraft.Main;
import com.goonercraft.dialogue.Dialogue;
import com.goonercraft.entity.BaseGirlEntity;
import com.goonercraft.entity.GalathEntity;
import com.goonercraft.item.LewdHeartItem;
import com.goonercraft.progress.Bond;
import com.goonercraft.progress.PlayerProgress;
import com.goonercraft.story.GalathArena;
import com.goonercraft.story.Story;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

/// Dev-only check of the main story (`/portshots story`, `tools/run_client.ps1 -Shots story`), played on the test world
/// as a survival player: the intro house, the portal seal and the Ember Lighter, the LewdHearts of a Devoted girl, the
/// blind eyes, no natural blazes, every story girl's dialogue, Galath's arena (built, her on the throne, back after she
/// is gone), her awakening of the eyes, Amalyth's ending flag. One `PORTSHOT story case=<name> OK|FAIL` line each, then a
/// summary. Story flags of the test player are cleared first, so it can run again.
final class StoryCheck {
   private static final String TAG = "PORTSHOT story";
   private static final String[] TALKERS = {"jenny", "ellie", "luna", "allie", "bia", "kobold", "blaze_girl", "amber", "elliot", "enderwoman"};

   private final Vec3 home;
   private final List<Step> steps = new ArrayList<>();
   private int index;
   private int wait;
   private int failures;
   private int cases;
   private final List<Entity> spawned = new ArrayList<>();
   private BlockPos frame;

   private record Step(String name, int ticksAfter, Consumer<ServerLevel> run) {
   }

   StoryCheck(Vec3 home) {
      this.home = home;
      this.steps.add(new Step("reset", 10, this::reset));
      this.steps.add(new Step("intro_house", 20, this::introHouse));
      this.steps.add(new Step("seal_blocks_flint", 10, this::sealFlint));
      this.steps.add(new Step("travel_blocked", 5, this::travelBlocked));
      this.steps.add(new Step("hearts_devoted", 10, this::hearts));
      this.steps.add(new Step("lighter_breaks_seal", 10, this::lighter));
      this.steps.add(new Step("no_natural_blaze", 5, this::noBlaze));
      this.steps.add(new Step("eye_blind", 5, this::eyeBlind));
      this.steps.add(new Step("dialogue_story_girls", 10, this::dialogue));
      this.steps.add(new Step("galath_awakens_eyes", 10, this::galathAwakens));
      this.steps.add(new Step("to_nether", 80, level -> this.command(level, "execute in minecraft:the_nether run tp @p 8.5 100 8.5")));
      this.steps.add(new Step("galath_arena", 20, this::arena));
      this.steps.add(new Step("galath_returns", 120, this::arenaGone));
      this.steps.add(new Step("galath_back_on_throne", 5, this::arenaBack));
      this.steps.add(new Step("back_home", 60, level -> this.command(level, "execute in minecraft:overworld run tp @p " + home.x + " " + home.y + " " + home.z)));
      this.steps.add(new Step("amalyth_ending", 10, this::amalythTalk));
      this.steps.add(new Step("cleanup", 5, this::cleanup));
   }

   boolean tick(Minecraft mc) {
      if (this.wait > 0) {
         this.wait--;
         return false;
      }

      if (this.index >= this.steps.size()) {
         Main.LOGGER.info(TAG + " summary cases=" + this.cases + " failed=" + this.failures);
         return true;
      }

      Step step = this.steps.get(this.index++);
      this.wait = step.ticksAfter();
      IntegratedServer server = mc.getSingleplayerServer();
      server.execute(() -> {
         ServerLevel level = server.getPlayerList().getPlayers().get(0).level();
         try {
            step.run().accept(level);
         } catch (RuntimeException exception) {
            this.result(step.name(), false, "threw " + exception);
            Main.LOGGER.error(TAG + " step " + step.name(), exception);
         }
      });
      return false;
   }

   private void result(String name, boolean ok, String detail) {
      this.cases++;
      if (!ok) {
         this.failures++;
      }

      Main.LOGGER.info(TAG + " case=" + name + " " + detail + " " + (ok ? "OK" : "FAIL"));
   }

   private static ServerPlayer player(ServerLevel level) {
      return level.getServer().getPlayerList().getPlayers().get(0);
   }

   private void command(ServerLevel level, String command) {
      level.getServer().getCommands().performPrefixedCommand(level.getServer().createCommandSourceStack(), command);
   }

   private void reset(ServerLevel level) {
      ServerPlayer player = player(level);
      PlayerProgress.update(player, p -> {
         Set<String> kept = new LinkedHashSet<>();
         for (String id : p.unlocked()) {
            if (!id.startsWith(Story.PREFIX)) {
               kept.add(id);
            }
         }

         return new PlayerProgress(p.discovered(), p.reputation(), Set.copyOf(kept), p.quests());
      });
      this.command(level, "gamemode survival @p");
      this.command(level, "effect give @p minecraft:resistance 600 4 true");
      this.command(level, "effect give @p minecraft:fire_resistance 600 0 true");
      this.command(level, "clear @p");
      com.goonercraft.save.StoryData.get(level.getServer()).setArena(null);   // no arena yet: the test builds one
   }

   private void introHouse(ServerLevel level) {
      ServerPlayer player = player(level);
      Story.placeIntroHouse(level, player);
      List<com.goonercraft.entity.JennyEntity> jennys = level.getEntitiesOfClass(com.goonercraft.entity.JennyEntity.class,
         new AABB(player.blockPosition()).inflate(64.0));
      this.spawned.addAll(jennys);
      this.result("intro_house", !jennys.isEmpty(), "jennys=" + jennys.size());
   }

   /// An obsidian portal frame 6 blocks east of home, standing on the ground there.
   private BlockPos buildFrame(ServerLevel level) {
      BlockPos base = BlockPos.containing(this.home).east(6);
      base = new BlockPos(base.getX(), level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, base.getX(), base.getZ()), base.getZ());
      for (int x = 0; x < 4; x++) {
         for (int y = 0; y < 5; y++) {
            boolean edge = x == 0 || x == 3 || y == 0 || y == 4;
            level.setBlock(base.offset(x, y, 0), edge ? Blocks.OBSIDIAN.defaultBlockState() : Blocks.AIR.defaultBlockState(), 3);
         }
      }

      return base;
   }

   private boolean portalAt(ServerLevel level) {
      return level.getBlockState(this.frame.offset(1, 1, 0)).is(Blocks.NETHER_PORTAL);
   }

   /// He uses the item in his main hand on the inside top face of the frame's bottom.
   private void light(ServerLevel level, ItemStack stack) {
      ServerPlayer player = player(level);
      player.teleportTo(this.frame.getX() + 1.5, this.frame.getY(), this.frame.getZ() - 2.5);
      player.setItemInHand(InteractionHand.MAIN_HAND, stack);
      BlockPos target = this.frame.offset(1, 0, 0);
      BlockHitResult hit = new BlockHitResult(Vec3.atCenterOf(target).add(0, 0.5, 0), Direction.UP, target, false);
      player.gameMode.useItemOn(player, level, stack, InteractionHand.MAIN_HAND, hit);
   }

   private void sealFlint(ServerLevel level) {
      this.frame = this.buildFrame(level);
      this.light(level, new ItemStack(Items.FLINT_AND_STEEL));
      this.result("seal_blocks_flint", !this.portalAt(level) && !Story.has(player(level), Story.SEAL_BROKEN), "portal=" + this.portalAt(level));
   }

   private void travelBlocked(ServerLevel level) {
      ServerPlayer player = player(level);
      var event = new net.neoforged.neoforge.event.entity.EntityTravelToDimensionEvent(player, Level.NETHER);
      net.neoforged.neoforge.common.NeoForge.EVENT_BUS.post(event);
      this.result("travel_blocked", event.isCanceled(), "canceled=" + event.isCanceled());
   }

   private BaseGirlEntity spawnGirl(ServerLevel level, String type, Vec3 at) {
      EntityType<?> entityType = BuiltInRegistries.ENTITY_TYPE.getValue(Identifier.fromNamespaceAndPath("goonercraft", type));
      Entity entity = type.equals("allie")
         ? new com.goonercraft.entity.AllieEntity(level, new ItemStack(com.goonercraft.item.AlliesLampItem.ALLIES_LAMP))
         : entityType.create(level, EntitySpawnReason.COMMAND);
      if (!(entity instanceof BaseGirlEntity girl)) {
         return null;
      }

      girl.setPos(at.x, at.y, at.z);
      level.addFreshEntity(girl);
      this.spawned.add(girl);
      return girl;
   }

   private void hearts(ServerLevel level) {
      ServerPlayer player = player(level);
      BaseGirlEntity jenny = this.spawnGirl(level, "jenny", this.home.add(-3, 0, 0));
      int before = player.getInventory().countItem(LewdHeartItem.HEARTS.get("jenny"));
      // every gate scene of hers said, so the points can reach Devoted
      Dialogue.openGates(player, jenny);
      Bond.add(player, jenny, Bond.THRESHOLDS[Bond.MAX] - Bond.points(player, jenny));
      int atDevoted = player.getInventory().countItem(LewdHeartItem.HEARTS.get("jenny"));
      Bond.served(player, jenny, "goonercraft:jenny/blowjob");
      int afterService = player.getInventory().countItem(LewdHeartItem.HEARTS.get("jenny"));
      this.result("hearts_devoted", atDevoted == before + 1 && afterService == atDevoted + 1,
         "level=" + Bond.level(player, jenny) + " hearts " + before + "->" + atDevoted + "->" + afterService);
   }

   private void lighter(ServerLevel level) {
      this.frame = this.buildFrame(level);
      this.light(level, new ItemStack(LewdHeartItem.LEWD_LIGHTER));
      boolean recipe = this.lighterCrafts(level, "jenny", "ellie", "amber", "luna", "bia")
         && !this.lighterCrafts(level, "jenny", "jenny", "ellie", "luna", "bia");   // five different girls, not five hearts
      boolean pearl = level.getServer().getRecipeManager().getRecipes().stream()
         .anyMatch(r -> r.id().identifier().getPath().equals("ender_pearl_from_lewd_heart"));
      this.result("lighter_breaks_seal", this.portalAt(level) && Story.has(player(level), Story.SEAL_BROKEN) && recipe && pearl,
         "portal=" + this.portalAt(level) + " inside=" + level.getBlockState(this.frame.offset(1, 1, 0)) + " frame=" + this.frame + " flag=" + Story.has(player(level), Story.SEAL_BROKEN) + " recipe=" + recipe + " pearl_recipe=" + pearl);
      for (int x = 1; x < 3; x++) {   // put the portal out so the test player isn't pulled through
         for (int y = 1; y < 4; y++) {
            level.setBlock(this.frame.offset(x, y, 0), Blocks.AIR.defaultBlockState(), 3);
         }
      }
   }

   private boolean lighterCrafts(ServerLevel level, String... girls) {
      List<ItemStack> grid = new ArrayList<>();
      grid.add(new ItemStack(Items.FLINT_AND_STEEL));
      for (String girl : girls) {
         grid.add(new ItemStack(LewdHeartItem.HEARTS.get(girl)));
      }

      while (grid.size() < 9) {
         grid.add(ItemStack.EMPTY);
      }

      net.minecraft.world.item.crafting.CraftingInput input = net.minecraft.world.item.crafting.CraftingInput.of(3, 3, grid);
      return level.getServer().getRecipeManager().getRecipeFor(net.minecraft.world.item.crafting.RecipeType.CRAFTING, input, level)
         .map(r -> r.value().assemble(input).is(LewdHeartItem.LEWD_LIGHTER)).orElse(false);
   }

   private void noBlaze(ServerLevel level) {
      Entity natural = net.minecraft.world.entity.EntityTypes.BLAZE.spawn(level, BlockPos.containing(this.home).above(3), EntitySpawnReason.NATURAL);
      boolean natAlive = natural != null && natural.isAlive() && level.getEntity(natural.getUUID()) != null;
      Entity egg = net.minecraft.world.entity.EntityTypes.BLAZE.spawn(level, BlockPos.containing(this.home).above(3), EntitySpawnReason.SPAWN_ITEM_USE);
      boolean eggAlive = egg != null && level.getEntity(egg.getUUID()) != null;
      if (natural != null) {
         natural.discard();
      }

      if (egg != null) {
         egg.discard();
      }

      this.result("no_natural_blaze", !natAlive && eggAlive, "natural=" + natAlive + " egg=" + eggAlive);
   }

   private void eyeBlind(ServerLevel level) {
      ServerPlayer player = player(level);
      // pearl and powder craft the sealed eye now (data/minecraft/recipe/ender_eye.json)
      net.minecraft.world.item.crafting.CraftingInput input = net.minecraft.world.item.crafting.CraftingInput.of(2, 1,
         List.of(new ItemStack(Items.ENDER_PEARL), new ItemStack(Items.BLAZE_POWDER)));
      ItemStack crafted = level.getServer().getRecipeManager().getRecipeFor(net.minecraft.world.item.crafting.RecipeType.CRAFTING, input, level)
         .map(r -> r.value().assemble(input)).orElse(ItemStack.EMPTY);
      ItemStack eyes = new ItemStack(LewdHeartItem.SEALED_EYE, 4);
      player.setItemInHand(InteractionHand.MAIN_HAND, eyes);
      player.gameMode.useItem(player, level, eyes, InteractionHand.MAIN_HAND);
      int flying = level.getEntitiesOfClass(net.minecraft.world.entity.projectile.EyeOfEnder.class, new AABB(player.blockPosition()).inflate(8.0)).size();
      this.result("eye_blind", crafted.is(LewdHeartItem.SEALED_EYE) && player.getMainHandItem().getCount() == 4 && flying == 0,
         "crafted=" + crafted + " count=" + player.getMainHandItem().getCount() + " flying=" + flying);
   }

   private int saidLines(ServerPlayer player, BaseGirlEntity girl) {
      String prefix = "said:" + girl.getUUID() + ":";
      return (int)PlayerProgress.of(player).unlocked().stream().filter(id -> id.startsWith(prefix)).count();
   }

   private void dialogue(ServerLevel level) {
      ServerPlayer player = player(level);
      List<String> silent = new ArrayList<>();
      for (String type : TALKERS) {
         BaseGirlEntity girl = this.spawnGirl(level, type, this.home.add(2, 0, 2));
         if (girl == null) {
            silent.add(type + "(no entity)");
            continue;
         }

         if (!Dialogue.hasLines(girl)) {
            silent.add(type + "(no file, folder " + girl.sceneFolder() + ")");
            continue;
         }

         Dialogue.talk(player, girl);
         if (this.saidLines(player, girl) == 0) {
            silent.add(type + "(said nothing)");
         }

         girl.discard();
      }

      this.result("dialogue_story_girls", silent.isEmpty(), "silent=" + silent);
   }

   private void galathAwakens(ServerLevel level) {
      ServerPlayer player = player(level);
      BaseGirlEntity galath = this.spawnGirl(level, "galath", this.home.add(-2, 0, 3));
      galath.getEntityData().set(BaseGirlEntity.MASTER, player.getUUID().toString());
      Story.set(player, Story.GALATH_BOUND);
      player.getInventory().add(new ItemStack(LewdHeartItem.SEALED_EYE, 3));   // she opens the sealed eyes he carries
      Dialogue.talk(player, galath);       // her first talk after the binding: a scene with choices
      Dialogue.choose(player, galath, "bound_first", 0);   // he answers; the awakening follows
      if (!Story.has(player, Story.EYES_AWAKENED)) {
         Dialogue.talk(player, galath);    // or it comes with the next talk
      }
      boolean awake = Story.has(player, Story.EYES_AWAKENED);
      int sealed = player.getInventory().countItem(LewdHeartItem.SEALED_EYE);
      int open = player.getInventory().countItem(Items.ENDER_EYE);
      this.result("galath_awakens_eyes", awake && sealed == 0 && open >= 3,
         "said=" + this.saidLines(player, galath) + " eyes_awakened=" + awake + " sealed=" + sealed + " open=" + open);
      galath.discard();
   }

   private void arena(ServerLevel level) {
      ServerPlayer player = player(level);
      this.command(level, "gamemode creative @p");
      BlockPos at = player.blockPosition();
      level.getEntitiesOfClass(GalathEntity.class, new AABB(at).inflate(120.0)).forEach(Entity::discard);   // earlier tests' Galaths
      GalathArena.build(level, player, new BoundingBox(at.getX() - 10, at.getY() - 6, at.getZ() - 10, at.getX() + 10, at.getY() + 6, at.getZ() + 10));
      List<GalathEntity> galaths = level.getEntitiesOfClass(GalathEntity.class, new AABB(at).inflate(80.0), g -> !g.hasMaster());
      BlockPos centre = galaths.isEmpty() ? null : GalathArena.home(galaths.get(0));
      boolean gold = centre != null && level.getBlockState(centre).is(Blocks.GOLD_BLOCK);
      boolean saved = centre != null && com.goonercraft.save.StoryData.get(level.getServer()).arena() != null
         && centre.equals(com.goonercraft.save.StoryData.get(level.getServer()).arena().centre());
      this.result("galath_arena", galaths.size() == 1 && gold && saved, "galaths=" + galaths.size() + " centre=" + centre + " gold=" + gold + " saved=" + saved);
      // take her away (she died): she must be back while he hasn't bound her
      Story.set(player, "test_unbound");
      PlayerProgress.update(player, p -> {
         Set<String> kept = new LinkedHashSet<>(p.unlocked());
         kept.remove(Story.PREFIX + Story.GALATH_BOUND);
         return new PlayerProgress(p.discovered(), p.reputation(), Set.copyOf(kept), p.quests());
      });
      galaths.forEach(Entity::discard);
   }

   private void arenaGone(ServerLevel level) {
   }

   private void arenaBack(ServerLevel level) {
      List<GalathEntity> galaths = level.getEntitiesOfClass(GalathEntity.class, new AABB(player(level).blockPosition()).inflate(80.0), g -> !g.hasMaster());
      this.result("galath_back_on_throne", galaths.size() == 1, "galaths=" + galaths.size());
      galaths.forEach(Entity::discard);
      Story.set(player(level), Story.GALATH_BOUND);
   }

   private void amalythTalk(ServerLevel level) {
      ServerPlayer player = player(level);
      this.command(level, "gamemode survival @p");
      BaseGirlEntity amalyth = this.spawnGirl(level, "amalyth", this.home.add(3, 0, -3));
      amalyth.getEntityData().set(BaseGirlEntity.MASTER, player.getUUID().toString());
      Story.set(player, Story.AMALYTH_BOUND);
      Dialogue.talk(player, amalyth);
      int said = this.saidLines(player, amalyth);
      this.result("amalyth_ending", said > 0, "said=" + said);
      amalyth.discard();
   }

   private void cleanup(ServerLevel level) {
      this.spawned.forEach(Entity::discard);
      this.command(level, "gamemode creative @p");
      this.command(level, "effect clear @p");
      if (this.frame != null) {
         for (int x = 0; x < 4; x++) {
            for (int y = 0; y < 5; y++) {
               level.setBlock(this.frame.offset(x, y, 0), Blocks.AIR.defaultBlockState(), 3);
            }
         }
      }
   }
}
