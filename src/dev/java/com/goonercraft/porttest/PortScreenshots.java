package com.goonercraft.porttest;

import com.mojang.brigadier.arguments.StringArgumentType;
import com.goonercraft.Main;
import com.goonercraft.entity.BaseGirlEntity;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Locale;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterClientCommandsEvent;

/// Dev-only visual check (client only, registered from `ForgeEventHandler`): `/portshots [filter] [stay]`.
///
/// Clears a small area, sets day and clear weather, then for every NPC type spawns one (AI off, facing south) and
/// takes head-and-shoulders screenshots from fixed spots with the HUD hidden: `run/screenshots/portshot_<type>_<view>.png`.
/// Only idle poses are captured (no scenes). Starts by itself when `run/portshots_auto.txt` exists (content = args) and
/// closes the game at the end unless `stay`.
///
/// `inventory`: no girls - the dick slot instead: the survival inventory with condoms in it (`portshot_inventory_empty`),
/// after a shift-click on one (`portshot_inventory_condom`, the slot's content logged from both sides) and the creative
/// inventory tab (`portshot_inventory_creative`).
///
/// `births`: every girl is spawned with her pregnancy due (AI on, so [com.goonercraft.entity.Pregnancy] ticks)
/// and made pregnant again after each birth until she has [#BIRTHS] daughters; then mother and daughters are lined up
/// and shot together (`portshot_<type>_births.png`), each daughter's [com.goonercraft.entity.Genes] logged.
public class PortScreenshots {
   private static final String TAG = "PORTSHOT";
   /// (name, distance from the face in blocks, angle around the girl in degrees, eye height offset from her eyes)
   private static final Object[][] VIEWS = {
      {"face", 0.9, 0.0, 0.0},
      {"bust", 1.6, 0.0, -0.2},
      {"side", 1.1, 60.0, 0.0},
      {"face2", 0.9, 0.0, 0.0},   // again a few seconds later (blinking / expression animations)
      {"chestq_flat", 1.1, 35.0, 0.82},   // round shading (GirlRenderer#roundShading): the same views blocky and round
      {"chestq_round", 1.1, 35.0, 0.82},
      {"butt_flat", 1.1, 150.0, 0.5},
      {"butt_round", 1.1, 150.0, 0.5},
      {"legs_flat", 1.2, 30.0, 0.3},
      {"legs_round", 1.2, 30.0, 0.3},
   };
   /// `close`: right up to her ears and chest, from several sides (z-fighting, overlapping pieces).
   private static final Object[][] CLOSE_VIEWS = {
      {"close_ear_l", 0.42, 62.0, 0.02},
      {"close_ear_l2", 0.5, 115.0, 0.02},
      {"close_ear_r", 0.42, 298.0, 0.02},
      {"close_ear_top", 0.5, 20.0, -0.15},
      {"close_chest", 0.75, 0.0, 0.82},
      {"close_chest_l", 0.75, 40.0, 0.82},
      {"close_chest_r", 0.75, 320.0, 0.82},
      {"close_chest_far", 1.5, 15.0, 0.82},
   };
   /// `pregnant`: every girl is spawned pregnant and shot at her belly instead (checks the `pregBelly` bones).
   private static final Object[][] BELLY_VIEWS = {
      {"belly", 1.6, 0.0, 0.0},
      {"belly_side", 1.6, 80.0, 0.0},
   };
   /// `full`: the whole girl, head to feet (skirts, belts, boots), from the front, her side and behind.
   private static final Object[][] FULL_VIEWS = {
      {"full", 2.6, 15.0, 0.0},
      {"full_side", 2.6, 90.0, 0.0},
      {"full_back", 2.6, 200.0, 0.0},
   };
   /// `garter`: every girl with a condom garter (her 3 trophy slots filled with 1, 2 and 4 loads): the whole girl from the
   /// front, her left side and behind, and close to her left thigh; that one again a few seconds later (the condoms
   /// sway); then her equipment screen with the garter slots (`garter_menu`). Only the girls that have the slots
   /// ([com.goonercraft.entity.AbstractGirlNpcEntity]).
   private static final Object[][] GARTER_VIEWS = {
      {"garter", 2.6, 15.0, 0.0},
      {"garter_side", 2.4, 100.0, 0.0},
      {"garter_back", 2.6, 200.0, 0.0},
      {"garter_thigh", 1.2, 60.0, 0.0},
      {"garter_thigh2", 1.2, 120.0, 0.0},
      {"garter_menu", 2.6, 15.0, 0.0},
   };
   private static final int SPAWN_TICKS = 80;
   private static final int SETTLE_TICKS = 15;
   private static final int BIRTHS = 3;
   private static final int BIRTH_TICKS = 400;

   private enum Phase { PREPARE, CLASSIFY, SPAWN, VIEW, SHOT, NEXT }

   private boolean running;
   private boolean stay;
   private boolean pregnant;
   /// `nude`: every girl is spawned undressed (outfit index 0); shots get a `_nude` suffix.
   private boolean nude;
   /// `armor`: every girl wears an enchanted diamond chestplate and leggings and plain diamond boots (`_armor` suffix).
   private boolean armor;
   /// `lookalike`: every girl gets rolled lookalike genes (her recoloured texture, [com.goonercraft.client.renderer.GeneTextures]).
   private boolean lookalike;
   private boolean full;
   private boolean garter;
   /// `variant=<name>`: a look of the girl ([com.goonercraft.entity.VillagerWomanEntity#portVariant]: a biome
   /// type or `married`); shots get a `_<name>` suffix.
   private String variant = "";
   /// `menu`: the last view is taken with her interaction menu open (prices, notes).
   private boolean menu;
   /// `bond=N` (with `menu`): before her menu opens he has bond level N with her and has talked to her before.
   private int bond = -1;
   /// `answers=N` (with `menu`): Enter is pressed N times in her menu, 50 ticks apart (her marked first choice).
   private int answers;
   /// `buy` (with `menu`): presses the first skin's buy button in a villager woman's menu (logs the result).
   private boolean buy;
   /// `skin=<pack file name>`: the girl is bonded to the player, the skin unlocked for them and equipped through
   /// [com.goonercraft.networking.SetGirlSkinPacket] (the real path); shots get a `_skin` suffix.
   private String skin = "";
   /// `picker` / `wardrobe` (with `menu`): the last view opens her skin picker / the wardrobe tab instead of her menu.
   private boolean picker;
   private boolean wardrobe;
   /// `creative` (with `ui`): the UI shots in creative mode (shows the creator-only buttons).
   private boolean creative;
   /// `warden`: the player is in Warden form (its menus offer the Warden scenes; third-person shots show his Warden body).
   private boolean warden;
   private boolean inventory;
   /// `ui`: the mod's screens and HUDs next to a Jenny (`portshot_ui_<name>.png`), see [#uiStep].
   private boolean ui;
   private int uiTicks;
   private boolean births;
   /// `stare`: no screenshots of every girl - the enderwoman's stare / blink check instead ([EnderStareCheck]).
   private EnderStareCheck stare;
   private boolean stareRequested;
   /// `poses <girl> [only=<text>]`: every step of her scene files on a lone girl ([ScenePoseShots]).
   private ScenePoseShots poses;
   private boolean posesRequested;
   private String posesOnly = "";
   private boolean posesClip;
   /// `fight`: no screenshots of every girl - Amalyth's boss fight check instead ([AmalythFightCheck]).
   private AmalythFightCheck fight;
   private boolean fightRequested;
   /// `amalythride`: riding Amalyth and her crystal ([AmalythRideCheck]).
   private AmalythRideCheck ride;
   private boolean rideRequested;
   /// `galathride`: riding a bound Galath ([GalathRideCheck]).
   private GalathRideCheck galathRide;
   private boolean galathRideRequested;
   /// `gartercheck`: the condom garter put in through her menu and read back ([GarterCheck]).
   private GarterCheck garterCheck;
   private boolean garterCheckRequested;
   /// `story`: the main story check ([StoryCheck]).
   private StoryCheck storyCheck;
   private boolean storyCheckRequested;
   /// `births`: the daughters born so far (server entity ids) and whether the family stands in line for the shot.
   private final List<Integer> daughters = new java.util.concurrent.CopyOnWriteArrayList<>();
   private volatile boolean linedUp;
   private volatile boolean noBabies;

   private boolean close;

   private Object[][] views() {
      return this.close ? CLOSE_VIEWS : this.pregnant ? BELLY_VIEWS : this.full ? FULL_VIEWS : this.garter ? GARTER_VIEWS : VIEWS;
   }
   private String filter = "";
   /// The camera is in spectator mode for a low body view ([#placeCamera]).
   private boolean spectating;
   private int autoTicks;
   private Phase phase;
   private int phaseTicks;
   private Vec3 home;
   private volatile int girlId = -1;
   private volatile boolean classified;
   private final List<EntityType<?>> types = new ArrayList<>();
   private final Deque<EntityType<?>> queue = new ArrayDeque<>();
   private EntityType<?> current;
   private int view;
   private boolean hudWasHidden;

   @SubscribeEvent
   public void onRegisterCommands(RegisterClientCommandsEvent event) {
      event.getDispatcher().register(Commands.literal("portshots")
         .executes(context -> this.start(""))
         .then(Commands.argument("args", StringArgumentType.greedyString())
            .executes(context -> this.start(StringArgumentType.getString(context, "args")))));
   }

   private int start(String args) {
      Minecraft mc = Minecraft.getInstance();
      if (this.running || mc.player == null || mc.getSingleplayerServer() == null) {
         return 0;
      }

      this.stay = false;
      this.pregnant = false;
      this.nude = false;
      this.armor = false;
      com.goonercraft.client.renderer.GirlRenderer.portRoundShading = null;
      this.lookalike = false;
      this.full = false;
      this.close = false;
      this.garter = false;
      this.variant = "";
      this.menu = false;
      this.bond = -1;
      this.answers = 0;
      this.buy = false;
      this.skin = "";
      this.picker = false;
      this.wardrobe = false;
      this.creative = false;
      this.warden = false;
      this.inventory = false;
      this.ui = false;
      this.uiTicks = 0;
      this.births = false;
      this.stare = null;
      this.stareRequested = false;
      this.poses = null;
      this.posesRequested = false;
      this.posesOnly = "";
      this.posesClip = false;
      this.fight = null;
      this.fightRequested = false;
      this.ride = null;
      this.rideRequested = false;
      this.galathRide = null;
      this.galathRideRequested = false;
      this.garterCheck = null;
      this.garterCheckRequested = false;
      this.storyCheck = null;
      this.storyCheckRequested = false;
      this.filter = "";
      for (String arg : args.trim().split("\\s+")) {
         if (arg.equals("pregnant")) {
            this.pregnant = true;
         } else if (arg.equals("nude")) {
            this.nude = true;
         } else if (arg.equals("flat")) {   // `flat`: the blocky look for the whole run (pose shots)
            com.goonercraft.client.renderer.GirlRenderer.portRoundShading = Boolean.FALSE;
         } else if (arg.equals("armor")) {
            this.armor = true;
         } else if (arg.equals("lookalike")) {
            this.lookalike = true;
         } else if (arg.equals("close")) {
            this.close = true;
         } else if (arg.equals("full")) {
            this.full = true;
         } else if (arg.startsWith("variant=")) {
            this.variant = arg.substring("variant=".length());
         } else if (arg.startsWith("bond=")) {
            this.bond = Integer.parseInt(arg.substring(5));
         } else if (arg.startsWith("answers=")) {
            this.answers = Integer.parseInt(arg.substring(8));
         } else if (arg.equals("menu")) {
            this.menu = true;
         } else if (arg.equals("buy")) {
            this.buy = true;
         } else if (arg.startsWith("skin=")) {
            this.skin = arg.substring("skin=".length());
         } else if (arg.equals("picker")) {
            this.picker = true;
         } else if (arg.equals("creative")) {
            this.creative = true;
         } else if (arg.equals("warden")) {
            this.warden = true;
         } else if (arg.equals("wardrobe")) {
            this.wardrobe = true;
         } else if (arg.equals("garter")) {
            this.garter = true;
         } else if (arg.equals("births")) {
            this.births = true;
         } else if (arg.equals("stare")) {
            this.stareRequested = true;
         } else if (arg.equals("poses")) {
            this.posesRequested = true;
         } else if (arg.equals("clip")) {   // poses as frame sequences ([ScenePoseShots] clip)
            this.posesRequested = true;
            this.posesClip = true;
         } else if (arg.startsWith("only=")) {
            this.posesOnly = arg.substring("only=".length());
         } else if (arg.equals("fight")) {
            this.fightRequested = true;
         } else if (arg.equals("amalythride")) {
            this.rideRequested = true;
         } else if (arg.equals("galathride")) {
            this.galathRideRequested = true;
         } else if (arg.equals("gartercheck")) {
            this.garterCheckRequested = true;
         } else if (arg.equals("story")) {
            this.storyCheckRequested = true;
         } else if (arg.equals("inventory")) {
            this.inventory = true;
         } else if (arg.equals("ui")) {
            this.ui = true;
         } else if (arg.equals("stay")) {
            this.stay = true;
         } else if (!arg.isEmpty()) {
            this.filter = arg.toLowerCase(Locale.ROOT);
         }
      }

      this.home = Vec3.atBottomCenterOf(mc.player.blockPosition());
      Main.LOGGER.info(String.format(Locale.ROOT, "%s player at %.1f %.1f %.1f (world %d..%d)", TAG, mc.player.getX(), mc.player.getY(), mc.player.getZ(),
         mc.level.getMinY(), mc.level.getMaxY()));
      if (mc.player.getY() < mc.level.getMinY() + 8 || mc.player.getY() > mc.level.getMaxY() || mc.player.isDeadOrDying()) {
         // a kept-open test client whose player fell out of the world (and died there) or dug down to its bottom: respawn, then shoot on a
         // platform high up (the respawn reaches the server before the teleport)
         if (mc.player.isDeadOrDying()) {
            mc.player.respawn();
            mc.gui.setScreen(null);
         }

         BlockPos up = BlockPos.containing(this.home.x, 120.0, this.home.z);
         this.command(String.format(Locale.ROOT, "fill %d 116 %d %d 119 %d stone", up.getX() - 8, up.getZ() - 8, up.getX() + 8, up.getZ() + 8));
         this.command(String.format(Locale.ROOT, "tp @p %d 120 %d", up.getX(), up.getZ()));
         this.home = Vec3.atBottomCenterOf(up);
      }

      // a world saved mid "buy" shot leaves the tester in survival: the platform teleports then killed them by falling
      this.command("gamemode creative @p");
      this.command("effect clear @p");

      this.running = true;
      this.hudWasHidden = mc.gui.hud.isHidden();
      this.setPhase(Phase.PREPARE);
      BlockPos h = BlockPos.containing(this.home);
      this.command(String.format(Locale.ROOT, "fill %d %d %d %d %d %d air", h.getX() - 8, h.getY(), h.getZ() - 8, h.getX() + 8, h.getY() + 6, h.getZ() + 8));
      // four blocks thick: the low camera views stand the player partly inside it, and a one-block floor let them fall
      // through - kept-open clients dug their worlds down to the bottom that way
      this.command(String.format(Locale.ROOT, "fill %d %d %d %d %d %d stone", h.getX() - 8, h.getY() - 4, h.getZ() - 8, h.getX() + 8, h.getY() - 1, h.getZ() + 8));
      this.command("time set noon");
      this.command("weather clear");
      this.command("kill @e[type=!player,distance=..20]");
      this.command(this.warden ? "effect give @p goonercraft:warden_form 600 0 true" : "effect clear @p goonercraft:warden_form");
      if (this.buy) {   // pays for real: survival with 100 emeralds (creative again after the buy)
         this.command("gamemode survival @p");
         this.command("clear @p minecraft:emerald");
         this.command("give @p minecraft:emerald 100");
      }

      if (this.stareRequested) {
         this.stare = new EnderStareCheck(this.home);
      }

      if (this.posesRequested) {
         this.poses = new ScenePoseShots(this.home, this.filter, this.posesOnly, this.posesClip);
      }

      if (this.fightRequested) {
         this.fight = new AmalythFightCheck(this.home);
      }

      if (this.rideRequested) {
         this.ride = new AmalythRideCheck(this.home);
      }

      if (this.galathRideRequested) {
         this.galathRide = new GalathRideCheck(this.home);
      }

      if (this.garterCheckRequested) {
         this.garterCheck = new GarterCheck(this.home);
      }

      if (this.storyCheckRequested) {
         this.storyCheck = new StoryCheck(this.home);
      }

      Main.LOGGER.info(TAG + " start filter='" + this.filter + "'");
      return 1;
   }

   @SubscribeEvent
   public void onClientTick(ClientTickEvent.Post event) {
      Minecraft mc = Minecraft.getInstance();
      if (!this.running) {
         this.portAutoStart(mc);
         return;
      }

      if (mc.player == null || mc.level == null || mc.getSingleplayerServer() == null) {
         this.running = false;
         return;
      }

      this.phaseTicks++;
      try {
         if (this.stare != null) {
            if (this.stare.tick(mc)) {
               this.stare = null;
               this.finish(mc);
            }

            return;
         }

         if (this.poses != null) {
            if (this.poses.tick(mc)) {
               this.poses = null;
               this.finish(mc);
            }

            return;
         }

         if (this.fight != null) {
            if (this.fight.tick(mc)) {
               this.fight = null;
               this.finish(mc);
            }

            return;
         }

         if (this.ride != null) {
            if (this.ride.tick(mc)) {
               this.ride = null;
               this.finish(mc);
            }

            return;
         }

         if (this.galathRide != null) {
            if (this.galathRide.tick(mc)) {
               this.galathRide = null;
               this.finish(mc);
            }

            return;
         }


         if (this.garterCheck != null) {
            if (this.garterCheck.tick(mc)) {
               this.garterCheck = null;
               this.finish(mc);
            }

            return;
         }

         if (this.storyCheck != null) {
            if (this.storyCheck.tick(mc)) {
               this.storyCheck = null;
               this.finish(mc);
            }

            return;
         }

         if (this.inventory) {
            this.inventoryStep(mc);
            return;
         }

         if (this.ui) {
            this.uiStep(mc);
            return;
         }

         if (this.births && (this.phase == Phase.SPAWN || this.phase == Phase.VIEW)) {
            this.birthStep(mc);
            return;
         }

         this.step(mc);
      } catch (Throwable exception) {
         Main.LOGGER.info(TAG + " error " + exception);
         this.next(mc);
      }
   }

   private void step(Minecraft mc) {
      switch (this.phase) {
         case PREPARE -> {
            if (this.phaseTicks >= 20) {
               this.classify(mc);
               this.setPhase(Phase.CLASSIFY);
            }
         }
         case CLASSIFY -> {
            if (this.classified) {
               this.queue.addAll(this.types);
               Main.LOGGER.info(TAG + " types=" + this.types.size());
               this.next(mc);
            }
         }
         case SPAWN -> {
            if (this.phaseTicks >= SPAWN_TICKS && mc.level.getEntity(this.girlId) instanceof BaseGirlEntity girl) {
               // head bone position is cached once the bone is tracked and the girl was rendered
               Vec3 head = girl.getCachedBoneOffset("head");
               if (!head.equals(Vec3.ZERO) || this.phaseTicks >= SPAWN_TICKS + 40) {
                  Main.LOGGER.info(String.format(Locale.ROOT, "%s type=%s size: hitbox=%.2f eyes=%.2f headBone=%.2f%s", TAG, this.name(),
                     girl.getBbHeight(), girl.getEyeHeight(), head.y,
                     girl instanceof com.goonercraft.entity.KoboldEntity ? String.format(Locale.ROOT, " koboldSize=%.3f",
                        com.goonercraft.entity.KoboldEntity.portSizeOf(girl)) : ""));
                  this.view = 0;
                  this.placeCamera(mc);
               }
            } else if (this.phaseTicks > SPAWN_TICKS * 3) {
               Main.LOGGER.info(TAG + " type=" + this.name() + " SPAWN_FAILED");
               this.next(mc);
            }
         }
         case VIEW -> {
            int wait = this.view == views().length - 1 ? (this.menu ? 120 + 50 * this.answers : 60) : SETTLE_TICKS;   // a menu: time for her line to type out
            if (this.menu && this.bond >= 0 && this.view == views().length - 1 && this.phaseTicks == wait - 95 - 50 * this.answers) {
               int level = this.bond;
               int id = this.girlId;
               java.util.UUID playerId = mc.player.getUUID();
               mc.getSingleplayerServer().execute(() -> {
                  net.minecraft.server.level.ServerPlayer sp = mc.getSingleplayerServer().getPlayerList().getPlayer(playerId);
                  for (net.minecraft.server.level.ServerLevel lvl : mc.getSingleplayerServer().getAllLevels()) {
                     if (sp != null && lvl.getEntity(id) instanceof BaseGirlEntity g) {
                        com.goonercraft.dialogue.Dialogue.openGates(sp, g);
                        com.goonercraft.progress.Bond.add(sp, g, com.goonercraft.progress.Bond.THRESHOLDS[level]
                           - com.goonercraft.progress.Bond.points(sp, g));
                        com.goonercraft.progress.Bond.talked(sp, g);
                     }
                  }
               });
            }

            int sinceOpen = this.phaseTicks - (wait - 90 - 50 * this.answers);
            if (this.menu && this.answers > 0 && this.view == views().length - 1 && sinceOpen > 0 && sinceOpen % 50 == 0
                  && sinceOpen / 50 <= this.answers && mc.level.getEntity(this.girlId) instanceof BaseGirlEntity talking) {
               Main.LOGGER.info(TAG + " answer " + sinceOpen / 50 + " advanced=" + com.goonercraft.client.gui.DialogueBox.advance(talking.getId()));
            }

            if (this.menu && this.view == views().length - 1 && this.phaseTicks == wait - 90 - 50 * this.answers && mc.level.getEntity(this.girlId) instanceof BaseGirlEntity girl) {
               if (!this.skin.isEmpty() && !this.picker && !this.wardrobe) {   // a bonded girl: her companion menu
                  mc.gui.setScreen(new com.goonercraft.client.gui.GirlInventoryScreen(girl, mc.player));
               } else if (this.picker) {
                  com.goonercraft.client.gui.SkinPickerScreen.open(girl, mc.player);
               } else if (this.wardrobe) {
                  com.goonercraft.client.gui.ui.UiWindowScreen.open(com.goonercraft.client.gui.ui.UiWindowScreen.WARDROBE);
               } else if (girl instanceof com.goonercraft.entity.DataSceneGirlEntity sceneGirl) {
                  sceneGirl.processInteract(mc.player, net.minecraft.world.InteractionHand.MAIN_HAND);   // her scene menu
               } else {   // a real right-click: the server hears it too (her dialogue line, the bond's talk)
                  mc.gameMode.interact(mc.player, girl, new net.minecraft.world.phys.EntityHitResult(girl, girl.getEyePosition()), net.minecraft.world.InteractionHand.MAIN_HAND);
               }
            }

            if (this.menu && this.view == views().length - 1 && this.phaseTicks == wait - 80 - 50 * this.answers
                  && mc.gui.screen() instanceof com.goonercraft.client.gui.GirlInventoryScreen) {   // her menu's "Talk"
               // a real left click on the Talk button (like the player's mouse)
               for (net.minecraft.client.gui.components.events.GuiEventListener w : mc.gui.screen().children()) {
                  if (w instanceof com.goonercraft.client.gui.PortGuiButton pb && pb.id == 60) {
                     double cx = pb.getX() + pb.getWidth() / 2.0, cy = pb.getY() + pb.getHeight() / 2.0;
                     boolean down = mc.gui.screen().mouseClicked(new net.minecraft.client.input.MouseButtonEvent(cx, cy, new net.minecraft.client.input.MouseButtonInfo(com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_LEFT, 0)), false);
                     mc.gui.screen().mouseReleased(new net.minecraft.client.input.MouseButtonEvent(cx, cy, new net.minecraft.client.input.MouseButtonInfo(com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_LEFT, 0)));
                     com.goonercraft.Main.LOGGER.info("[portshots] clicked Talk at {} {} -> {}", cx, cy, down);
                  }
               }
            }

            if (!this.skin.isEmpty() && this.view == 0 && this.phaseTicks == 1 && mc.level.getEntity(this.girlId) instanceof BaseGirlEntity bonded) {
               com.goonercraft.networking.PacketHandler.networkWrapper.sendToServer(
                  new com.goonercraft.networking.SetGirlSkinPacket(bonded.getGirlId(), this.skin));
            }

            if (!this.skin.isEmpty() && this.view == 0 && this.phaseTicks == wait - 1 && mc.level.getEntity(this.girlId) instanceof BaseGirlEntity bonded) {
               Main.LOGGER.info(TAG + " skin worn=" + bonded.getEntityData().get(BaseGirlEntity.SKIN));
            }

            if (this.buy && this.menu && this.view == views().length - 1 && this.phaseTicks == wait - 10
                  && mc.gui.screen() instanceof com.goonercraft.client.gui.GirlInventoryScreen screen) {
               Main.LOGGER.info(TAG + " buy=" + screen.portBuySkin(0));
            }

            if (this.buy && this.menu && this.view == views().length - 1 && this.phaseTicks == wait - 1) {
               Main.LOGGER.info(TAG + " emeralds after buy=" + mc.player.getInventory().countItem(net.minecraft.world.item.Items.EMERALD)
                  + " skins=" + com.goonercraft.reskin.GirlSkins.unlocked(mc.player).size());
               this.command("gamemode creative @p");
            }

            if (this.phaseTicks >= wait) {
               String file = "portshot_" + this.name() + "_" + views()[this.view][0] + (this.nude ? "_nude" : "") + (this.armor ? "_armor" : "") + (this.lookalike ? "_lookalike" : "") + (this.skin.isEmpty() ? "" : "_skin")
                  + (this.picker ? "_picker" : this.wardrobe ? "_wardrobe" : "")
                  + (this.variant.isEmpty() ? "" : "_" + this.variant) + (this.menu && this.view == views().length - 1 ? "_menu" : "") + ".png";
               Screenshot.grab(mc.gameDirectory, file, mc.gameRenderer.mainRenderTarget(), 1, message -> {
               });
               Main.LOGGER.info(TAG + " type=" + this.name() + " shot=" + file);
               this.setPhase(Phase.SHOT);
            }
         }
         case SHOT -> {
            if (this.phaseTicks >= 5) {
               if (mc.gui.screen() != null) {
                  mc.gui.setScreen(null);
               }

               if (++this.view < views().length) {
                  this.placeCamera(mc);
               } else {
                  this.next(mc);
               }
            }
         }
         case NEXT -> {
         }
      }
   }

   /// The `inventory` run, by ticks since the start.
   private void inventoryStep(Minecraft mc) {
      int tick = this.phaseTicks;
      if (tick == 20) {
         this.command("gamemode survival @p");
         this.command("clear @p");
         this.command("give @p goonercraft:condom 8");
         this.server(level -> {
            for (net.minecraft.server.level.ServerPlayer player : level.players()) {
               com.goonercraft.item.DickSlot.wear(player, net.minecraft.world.item.ItemStack.EMPTY);
            }
         });
      } else if (tick == 50) {
         mc.gui.setScreen(new net.minecraft.client.gui.screens.inventory.InventoryScreen(mc.player));
      } else if (tick == 70) {
         this.inventoryShot(mc, "empty");
      } else if (tick == 80) {
         net.minecraft.world.inventory.InventoryMenu menu = mc.player.inventoryMenu;
         for (int i = net.minecraft.world.inventory.InventoryMenu.INV_SLOT_START; i < net.minecraft.world.inventory.InventoryMenu.USE_ROW_SLOT_END; i++) {
            if (com.goonercraft.item.DickSlot.fits(menu.getSlot(i).getItem())) {
               mc.gameMode.handleContainerInput(menu.containerId, i, 0, net.minecraft.world.inventory.ContainerInput.QUICK_MOVE, mc.player);
               Main.LOGGER.info(TAG + " inventory shift-click slot=" + i);
               break;
            }
         }
      } else if (tick == 100) {
         this.inventoryShot(mc, "condom");
         this.server(level -> {
            for (net.minecraft.server.level.ServerPlayer player : level.players()) {
               Main.LOGGER.info(TAG + " inventory dick slot server=" + com.goonercraft.item.DickSlot.worn(player)
                  + " condoms left=" + player.getInventory().countItem(com.goonercraft.item.CondomItem.CONDOM));
            }
         });
         Main.LOGGER.info(TAG + " inventory dick slot client=" + com.goonercraft.item.DickSlot.worn(mc.player)
            + " slots=" + mc.player.inventoryMenu.slots.size());
      } else if (tick == 110) {
         mc.gui.setScreen(null);
         this.command("gamemode creative @p");
      } else if (tick == 140) {
         net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen creative = new net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen(
            mc.player, mc.player.connection.enabledFeatures(), mc.options.operatorItemsTab().get());
         mc.gui.setScreen(creative);
         try {
            java.lang.reflect.Method select = creative.getClass().getDeclaredMethod("selectTab", net.minecraft.world.item.CreativeModeTab.class);
            select.setAccessible(true);
            select.invoke(creative, BuiltInRegistries.CREATIVE_MODE_TAB.getValueOrThrow(net.minecraft.world.item.CreativeModeTabs.INVENTORY));
         } catch (ReflectiveOperationException exception) {
            Main.LOGGER.info(TAG + " inventory creative tab failed " + exception);
         }
      } else if (tick == 160) {
         this.inventoryShot(mc, "creative");
      } else if (tick == 170) {
         mc.gui.setScreen(null);
         this.finish(mc);
      }
   }

   /// The `ui` run, by ticks since the start: a Jenny in front of the player (Jenny and Galath discovered, two quests
   /// running), then every screen of the UI framework and a real scene with its HUD - shot with the screen open:
   /// `bg`, `quest` (tracker), `menu` (interaction menu), `index`, `index_boss`, `quests`, `wardrobe`, `scene_hud`,
   /// `scene_leave` (leave armed), `scene_camera` (3rd person); the leave is confirmed and the release logged.
   private void uiStep(Minecraft mc) {
      int tick = ++this.uiTicks;   // not phaseTicks: spawning her through next() restarts those
      if (tick == 20) {
         this.command(this.creative ? "gamemode creative @p" : "gamemode survival @p");   // `creative`: the creator-only buttons
         this.command("clear @p");
         this.command("give @p minecraft:gold_ingot 16");
         this.command("give @p minecraft:diamond 1");
         this.command("give @p minecraft:emerald 8");
         this.command("give @p minecraft:poppy 1");   // the quest counters: 1/3 poppies, 2/4 nether wart
         this.command("give @p minecraft:nether_wart 2");
         // survival (prices count) but unhurt: something in the test worlds killed the player mid-run
         this.command("effect give @p minecraft:resistance infinite 4 true");
         this.command("effect give @p minecraft:regeneration infinite 4 true");
         this.command("effect give @p minecraft:saturation infinite 0 true");
         this.server(level -> {
            for (net.minecraft.server.level.ServerPlayer player : level.players()) {
               com.goonercraft.progress.PlayerProgress.update(player, progress -> progress
                  .discover("girl:jenny").discover("girl:galath").discover("girl:blaze_girl")
                  .discover("scene:goonercraft:jenny/blowjob").unlock("story:heart_jenny")
                  .addReputation("jenny", 2)
                  .withQuest("goonercraft:jenny_intro", "done")
                  .withQuest("goonercraft:jenny_flowers", "active")
                  .withQuest("goonercraft:first_house", "active")
                  .withQuest("goonercraft:wake_up", "done"));
            }
         });
         this.queue.clear();
         this.queue.add(BuiltInRegistries.ENTITY_TYPE.getValue(com.goonercraft.compat.PortIds.of(Main.MODID, "jenny")));
         this.next(mc);
      } else if (tick == 60) {
         mc.gui.hud.getChat().clearMessages(false);
         // her gear for the armor and menu shots: chainmail, enchanted netherite, iron, diamond; a trident; arrows
         int id = this.girlId;
         this.server(level -> {
            if (level.getEntity(id) instanceof com.goonercraft.entity.AbstractGirlNpcEntity npc) {
               net.minecraft.world.item.ItemStack chest = new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.NETHERITE_CHESTPLATE);
               chest.set(net.minecraft.core.component.DataComponents.ENCHANTMENT_GLINT_OVERRIDE, true);
               npc.inventory.setStackInSlot(0, new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.TRIDENT));
               npc.inventory.setStackInSlot(2, new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.CHAINMAIL_HELMET));
               npc.inventory.setStackInSlot(3, chest);
               npc.inventory.setStackInSlot(4, new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.IRON_LEGGINGS));
               npc.inventory.setStackInSlot(5, new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.DIAMOND_BOOTS));
            }
         });
      } else if (tick == 90) {
         this.uiShot(mc, "quest");
      } else if (tick == 100) {
         if (mc.level.getEntity(this.girlId) instanceof BaseGirlEntity girl) {
            girl.openInteractionMenu(mc.player);
         }
      } else if (tick == 130) {
         this.uiShot(mc, "menu");
      } else if (tick == 140) {
         mc.gui.setScreen(null);
         com.goonercraft.client.gui.ui.IndexTab.portSelect("jenny");
         com.goonercraft.client.gui.ui.UiWindowScreen.open(0);
      } else if (tick == 170) {
         this.uiShot(mc, "index");
         com.goonercraft.client.gui.ui.IndexTab.portScenes(true);
         com.goonercraft.client.gui.ui.UiWindowScreen.open(0);
      } else if (tick == 180) {
         this.uiShot(mc, "index_scenes");
         com.goonercraft.client.gui.ui.IndexTab.portScenes(false);
         com.goonercraft.client.gui.ui.IndexTab.portSelect("galath");
         com.goonercraft.client.gui.ui.IndexTab.portCollapse(1, true);
         com.goonercraft.client.gui.ui.UiWindowScreen.open(0);
      } else if (tick == 190) {
         this.uiShot(mc, "index_boss");
         com.goonercraft.client.gui.ui.IndexTab.portCollapse(1, false);
         com.goonercraft.client.gui.ui.IndexTab.portSelect("blaze_girl");
         com.goonercraft.client.gui.ui.IndexTab.portScenes(true);
         com.goonercraft.client.gui.ui.UiWindowScreen.open(0);
      } else if (tick == 200) {
         this.uiShot(mc, "index_girls");
         com.goonercraft.client.gui.ui.IndexTab.portScenes(false);
         com.goonercraft.client.gui.ui.UiWindowScreen.open(1);
      } else if (tick == 210) {
         this.uiShot(mc, "quests");
         com.goonercraft.client.gui.ui.UiWindowScreen.open(com.goonercraft.client.gui.ui.UiWindowScreen.WARDROBE);
      } else if (tick == 230) {
         this.uiShot(mc, "wardrobe");
         this.command("give @p goonercraft:condom 1");
         com.goonercraft.client.gui.ui.YouScreen.open();
      } else if (tick == 235) {
         if (mc.player.getInventory().countItem(com.goonercraft.item.CondomItem.CONDOM) > 0) {
            this.server(level -> {
               for (net.minecraft.server.level.ServerPlayer player : level.players()) {
                  com.goonercraft.item.DickSlot.wear(player, com.goonercraft.item.CondomItem.withFills(2));
               }
            });
         }
      } else if (tick == 238) {
         this.uiShot(mc, "you");
         mc.gui.setScreen(null);
         this.server(level -> {
            if (level.getEntity(this.girlId) instanceof Mob mob) {
               mob.setNoAi(false);   // scenes need her AI (walking into place, the scene steps)
            }
         });
      } else if (tick == 240) {
         if (mc.level.getEntity(this.girlId) instanceof BaseGirlEntity girl) {
            girl.openInteractionMenu(mc.player);
         }
      } else if (tick == 260) {
         if (mc.gui.screen() instanceof com.goonercraft.client.gui.GirlInventoryScreen menu) {
            Main.LOGGER.info(TAG + " ui scene options=" + String.join(",", menu.portOptions()));
            int blowjob = java.util.Arrays.asList(menu.portOptions()).indexOf("action.names.blowjob");
            menu.portChoose(Math.max(0, blowjob));
         }
      } else if (tick == 400) {
         // she may still be in her payment step: put the meter up for the shot like the scene's showMeter marker
         com.goonercraft.client.gui.HornyMeterHud.showHornyMeter();
         com.goonercraft.client.gui.HornyMeterHud.addToHornyMeter(0.6);
      } else if (tick == 420) {
         this.uiShot(mc, "scene_hud");
         this.pressLeave(mc);
      } else if (tick == 430) {
         this.uiShot(mc, "scene_leave");
         // any other key cancels: the leave plate goes back
         com.goonercraft.client.gui.ui.SceneControlsHud.disarmLeave();
         mc.options.setCameraType(net.minecraft.client.CameraType.THIRD_PERSON_BACK);
      } else if (tick == 460) {
         this.uiShot(mc, "scene_camera");
         mc.options.setCameraType(net.minecraft.client.CameraType.FIRST_PERSON);
         this.pressLeave(mc);
         this.pressLeave(mc);
      } else if (tick == 500) {
         Entity entity = mc.level.getEntity(this.girlId);
         Main.LOGGER.info(TAG + " ui left scene: girlPartner=" + (entity instanceof BaseGirlEntity girl ? girl.getInteractionPlayerUUID() : "?")
            + " meter=" + com.goonercraft.client.gui.HornyMeterHud.isHornyMeterVisible()
            + " invisible=" + mc.player.isInvisible() + " noPhysics=" + mc.player.noPhysics);
         this.uiShot(mc, "after_leave");
      } else if (tick == 505) {
         mc.gui.setScreen(new net.minecraft.client.gui.screens.inventory.InventoryScreen(mc.player));
      } else if (tick == 520) {
         this.uiShot(mc, "inventory");
         com.goonercraft.client.gui.ui.UiWindowScreen.open(com.goonercraft.client.gui.ui.UiWindowScreen.SETTINGS);
      } else if (tick == 535) {
         this.uiShot(mc, "settings");
         com.goonercraft.client.gui.ui.UiWindowScreen.open(com.goonercraft.client.gui.ui.UiWindowScreen.CONTROLS);
      } else if (tick == 550) {
         this.uiShot(mc, "controls");
         int girlId = this.girlId;
         this.server(level -> {   // she is met: the girls tab lists her and puts her on the map
            if (level.getEntity(girlId) instanceof BaseGirlEntity target) {
               for (net.minecraft.server.level.ServerPlayer player : level.players()) {
                  com.goonercraft.progress.GirlAtlas.saw(player, target);
               }
            }
         });
      } else if (tick == 554) {
         com.goonercraft.client.gui.ui.UiWindowScreen.open(com.goonercraft.client.gui.ui.UiWindowScreen.MAP);
      } else if (tick == 564) {
         this.uiShot(mc, "girls");
         mc.gui.setScreen(null);
         int id = this.girlId;
         this.server(level -> {   // her equipment screen with the garter not offered yet
            if (level.getEntity(id) instanceof BaseGirlEntity target && !level.players().isEmpty()) {
               com.goonercraft.compat.PortNetGui.openGui(level.players().get(0), 0, target);
            }
         });
      } else if (tick == 570) {
         this.uiShot(mc, "equipment");
         mc.gui.setScreen(null);
      } else if (tick == 580) {
         this.uiShot(mc, "armor");
      } else if (tick == 590) {
         this.next(mc);   // queue empty: discards her and finishes
      }
   }

   /// One press of the "leave scene" key, through its handler like the real key.
   private void pressLeave(Minecraft mc) {
      net.minecraft.client.KeyMapping.click(com.goonercraft.client.ClientProxy.keyBindings[2].getKey());
      new com.goonercraft.client.SexSceneKeyHandler().onKeyInput(null);
      Main.LOGGER.info(TAG + " ui leave pressed armed=" + com.goonercraft.client.gui.ui.SceneControlsHud.leaveArmed());
   }

   private void uiShot(Minecraft mc, String name) {
      String file = "portshot_ui_" + name + ".png";
      Screenshot.grab(mc.gameDirectory, file, mc.gameRenderer.mainRenderTarget(), 1, message -> {
      });
      Main.LOGGER.info(TAG + " ui shot=" + file + " screen=" + (mc.gui.screen() == null ? "none" : mc.gui.screen().getClass().getSimpleName()));
   }

   /// The `births` run of one girl type: SPAWN waits for her daughters (each birth makes her due again), VIEW for the
   /// line-up, then the family shot.
   private void birthStep(Minecraft mc) {
      int mother = this.girlId;
      EntityType<?> type = this.current;
      if (this.phase == Phase.SPAWN) {
         if (this.phaseTicks % 10 != 0) {
            return;
         }

         if (this.noBabies) {
            Main.LOGGER.info(TAG + " type=" + this.name() + " births=0 (no babies in her character file)");
            this.next(mc);
            return;
         }

         if (this.daughters.size() >= BIRTHS || this.phaseTicks > BIRTH_TICKS) {
            Main.LOGGER.info(TAG + " type=" + this.name() + " births=" + this.daughters.size() + (this.daughters.isEmpty() ? " BIRTH_FAILED" : ""));
            this.linedUp = false;
            this.server(level -> this.lineUp(level, mother));
            this.setPhase(Phase.VIEW);
            return;
         }

         this.server(level -> {
            if (!(level.getEntity(mother) instanceof BaseGirlEntity girl)) {
               return;
            }

            if (!com.goonercraft.entity.Pregnancy.canHaveBabies(girl)) {
               this.noBabies = true;
               return;
            }

            for (Entity entity : level.getEntities(girl, girl.getBoundingBox().inflate(8.0), e -> e.getType() == type)) {
               if (entity instanceof BaseGirlEntity daughter && !daughter.getEntityData().get(BaseGirlEntity.GENES).isEmpty()
                  && !this.daughters.contains(daughter.getId())) {
                  this.daughters.add(daughter.getId());
                  daughter.setNoAi(true);
                  Main.LOGGER.info(TAG + " type=" + this.name() + " daughter=" + this.daughters.size() + " genes=" + daughter.getEntityData().get(BaseGirlEntity.GENES));
               }
            }

            if (!com.goonercraft.entity.Pregnancy.isPregnant(girl) && this.daughters.size() < BIRTHS) {
               this.makeDue(level, girl);
            }
         });
      } else if (this.linedUp && this.phaseTicks >= 60) {
         String file = "portshot_" + this.name() + "_births.png";
         Screenshot.grab(mc.gameDirectory, file, mc.gameRenderer.mainRenderTarget(), 1, message -> {
         });
         Main.LOGGER.info(TAG + " type=" + this.name() + " shot=" + file);
         this.setPhase(Phase.SHOT);
         this.view = views().length;
      } else if (this.phaseTicks > 200) {
         this.next(mc);
      }
   }

   /// SERVER: makes her pregnancy due now (conceived one term ago, by the test player).
   private void makeDue(ServerLevel level, BaseGirlEntity girl) {
      String father = level.players().isEmpty() ? "" : level.players().get(0).getUUID().toString();
      girl.getEntityData().set(BaseGirlEntity.PREGNANCY, (level.getGameTime() - com.goonercraft.entity.Pregnancy.TERM) + "|" + father);
   }

   /// SERVER: the mother and her daughters in a row facing south (mother on the left), AI off, the player in front.
   private void lineUp(ServerLevel level, int mother) {
      List<Integer> family = new ArrayList<>();
      family.add(mother);
      family.addAll(this.daughters);
      double spacing = 1.1;
      double left = this.home.x - spacing * (family.size() - 1) / 2.0;
      // wandering mobs (the world's slimes) must not walk into the shot
      for (Entity other : level.getEntities((Entity)null, new net.minecraft.world.phys.AABB(this.home, this.home).inflate(24.0),
         e -> !(e instanceof net.minecraft.world.entity.player.Player) && !family.contains(e.getId()))) {
         other.discard();
      }

      for (int i = 0; i < family.size(); i++) {
         if (level.getEntity(family.get(i)) instanceof Mob girl) {
            girl.setNoAi(true);
            girl.getNavigation().stop();
            girl.teleportTo(left + spacing * i, this.home.y, this.home.z - 2.0);
            girl.setYRot(0.0F);
            girl.setYHeadRot(0.0F);
            girl.yBodyRot = 0.0F;
         }
      }

      double back = 1.4 + spacing * family.size() * 0.55;
      level.getServer().getCommands().performPrefixedCommand(level.getServer().createCommandSourceStack(),
         String.format(Locale.ROOT, "tp @p %.3f %.3f %.3f 180 12", this.home.x, this.home.y, this.home.z - 2.0 + back));
      Minecraft mc = Minecraft.getInstance();
      mc.execute(() -> {
         mc.options.setCameraType(CameraType.FIRST_PERSON);
         if (!mc.gui.hud.isHidden()) {
            mc.gui.hud.toggle();
         }

         this.linedUp = true;
      });
   }

   private void inventoryShot(Minecraft mc, String name) {
      String file = "portshot_inventory_" + name + ".png";
      Screenshot.grab(mc.gameDirectory, file, mc.gameRenderer.mainRenderTarget(), 1, message -> {
      });
      Main.LOGGER.info(TAG + " inventory shot=" + file);
   }

   /// Puts the player's eyes at the view's spot in front of the girl's eyes, looking at them.
   private void placeCamera(Minecraft mc) {
      Entity girl = mc.level.getEntity(this.girlId);
      if (girl == null) {
         this.next(mc);
         return;
      }

      Object[] spec = views()[this.view];
      double distance = (Double)spec[1];
      double angle = Math.toRadians((Double)spec[2]);
      double lift = (Double)spec[3];
      if (this.pregnant || this.full || this.garter) {
         // the belly sits about 45 % of her eye height below her eyes, whatever her size; `full` aims at her middle,
         // `garter` at her thigh (closer views lower)
         double thigh = distance < 2.0 ? -0.68 : -0.5;
         lift = (this.full ? -0.5 : this.garter ? thigh : -0.45) * (girl.getEyePosition().y - girl.getY());
      }
      // aim at the face: a head-bone pivot sits at the neck, the face centre is ~4 px above it
      Vec3 headBone = girl instanceof BaseGirlEntity b ? b.getCachedBoneOffset("head") : Vec3.ZERO;
      Vec3 eyes = headBone.equals(Vec3.ZERO) ? girl.getEyePosition() : girl.position().add(headBone).add(0.0, 0.25, 0.0);
      boolean body = ((String)spec[0]).matches("(chestq|butt|legs)_.*");
      if (body) {   // round shading views: `lift` is the height on her body (part of her eye height), sized to her
         double eyeHeight = girl.getEyePosition().y - girl.getY();
         eyes = new Vec3(girl.getX(), girl.getY() + lift * (eyes.y - girl.getY()), girl.getZ());
         distance *= eyeHeight / 1.64;
         lift = 0.0;
      }
      // the girl faces south (+z); views circle around her front
      Vec3 eyeSpot = eyes.add(Math.sin(angle) * distance, lift, Math.cos(angle) * distance);
      Vec3 look = (this.pregnant || this.full || this.garter || body ? eyes.add(0.0, lift, 0.0) : eyes).subtract(eyeSpot);   // pregnant: level with the belly
      float yaw = (float)Math.toDegrees(Math.atan2(-look.x, look.z));
      float pitch = (float)-Math.toDegrees(Math.atan2(look.y, Math.sqrt(look.x * look.x + look.z * look.z)));
      double feetY = eyeSpot.y - mc.player.getEyeHeight();
      if (body != this.spectating) {   // a low camera: its feet in the floor
         this.spectating = body;
         this.command(body ? "gamemode spectator @p" : this.creative ? "gamemode creative @p" : "gamemode survival @p");
      }

      this.command(String.format(Locale.ROOT, "tp @p %.3f %.3f %.3f %.2f %.2f", eyeSpot.x, feetY, eyeSpot.z, yaw, pitch));
      mc.options.setCameraType(CameraType.FIRST_PERSON);
      if (!mc.gui.hud.isHidden()) {
         mc.gui.hud.toggle();
      }

      com.goonercraft.client.renderer.GirlRenderer.portRoundShading = ((String)spec[0]).endsWith("_round") ? Boolean.TRUE : ((String)spec[0]).endsWith("_flat") ? Boolean.FALSE : null;
      if ("face".equals(spec[0])) {   // blushing: her see-through blush over her face (PortRenderTypes#body)
         com.goonercraft.client.model.GirlFaces.talk(this.girlId, "blush", 6000L);
      }

      if ("garter_menu".equals(spec[0])) {
         // her equipment screen, opened by the server like the interaction menu's "equipment" does
         int id = this.girlId;
         this.server(level -> {
            if (level.getEntity(id) instanceof BaseGirlEntity target && !level.players().isEmpty()) {
               com.goonercraft.progress.Bond.open(level.players().get(0), target, "garter");   // she offered it
               com.goonercraft.compat.PortNetGui.openGui(level.players().get(0), 0, target);
            }
         });
      }

      this.setPhase(Phase.VIEW);
   }

   private void next(Minecraft mc) {
      List<Integer> old = new ArrayList<>(this.daughters);
      old.add(this.girlId);
      this.server(level -> {
         for (int id : old) {
            Entity girl = id < 0 ? null : level.getEntity(id);
            if (girl != null) {
               girl.discard();
            }
         }
      });

      this.girlId = -1;
      this.daughters.clear();
      this.noBabies = false;
      if (this.queue.isEmpty()) {
         this.finish(mc);
         return;
      }

      this.current = this.queue.poll();
      EntityType<?> type = this.current;
      Vec3 at = this.home.add(0.0, 0.0, -2.0);
      this.command(String.format(Locale.ROOT, "tp @p %.3f %.3f %.3f 180 0", this.home.x, this.home.y, this.home.z + 1.0));
      this.server(level -> {
         Entity girl = type.create(level, EntitySpawnReason.COMMAND);
         if (girl == null) {
            return;
         }

         if (this.garter) {
            // the test world's own girls and mobs wander into the close-ups: clear them (players stay)
            for (Entity other : level.getEntities((Entity)null, new net.minecraft.world.phys.AABB(BlockPos.containing(at)).inflate(24.0),
                  e -> !(e instanceof net.minecraft.world.entity.player.Player))) {
               other.discard();
            }
         }

         girl.snapTo(at.x, at.y, at.z, 0.0F, 0.0F);
         girl.setYHeadRot(0.0F);
         if (girl instanceof Mob mob) {
            mob.setNoAi(!this.births);   // births: her AI tick runs the pregnancy
            mob.yBodyRot = 0.0F;
         }

         level.addFreshEntity(girl);
         if (!this.variant.isEmpty() && girl instanceof com.goonercraft.entity.VillagerWomanEntity villager) {
            villager.portVariant(this.variant);
         }

         if (!this.variant.isEmpty() && girl instanceof com.goonercraft.entity.ElliotEntity elliot) {
            elliot.portVariant(this.variant);
         }

         if (!this.skin.isEmpty() && girl instanceof BaseGirlEntity bonded) {
            for (net.minecraft.server.level.ServerPlayer player : level.players()) {
               bonded.getEntityData().set(BaseGirlEntity.MASTER, player.getUUID().toString());
               String unlock = com.goonercraft.reskin.GirlSkins.unlockId(com.goonercraft.reskin.GirlSkins.type(bonded), this.skin);
               com.goonercraft.progress.PlayerProgress.update(player, progress -> progress.unlock(unlock));
            }
         }

         if (this.nude && girl instanceof BaseGirlEntity undressed) {
            undressed.getEntityData().set(BaseGirlEntity.OUTFIT_INDEX, 0);
         }

         if (this.armor && girl instanceof com.goonercraft.entity.AbstractGirlNpcEntity npc) {
            net.minecraft.world.item.ItemStack chest = new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.DIAMOND_CHESTPLATE);
            chest.set(net.minecraft.core.component.DataComponents.ENCHANTMENT_GLINT_OVERRIDE, true);
            net.minecraft.world.item.ItemStack legs = new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.DIAMOND_LEGGINGS);
            legs.set(net.minecraft.core.component.DataComponents.ENCHANTMENT_GLINT_OVERRIDE, true);
            npc.inventory.setStackInSlot(3, chest);
            npc.inventory.setStackInSlot(4, legs);
            npc.inventory.setStackInSlot(5, new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.DIAMOND_BOOTS));
         }

         if (this.lookalike && girl instanceof BaseGirlEntity other) {
            other.getEntityData().set(BaseGirlEntity.GENES, com.goonercraft.entity.Genes.roll(com.goonercraft.entity.Genes.BASE,
               level.getRandom()).encode() + "|lookalike");
         }

         if (this.births && girl instanceof BaseGirlEntity mother) {
            this.makeDue(level, mother);
         }

         if (this.garter && girl instanceof com.goonercraft.entity.AbstractGirlNpcEntity npc) {
            int[] loads = {1, 2, 4};
            String[] looks = {"|-1", "fire|-1", "|" + 0x3C44AA};   // a plain one, a fire one, a blue-dyed one
            for (int i = 0; i < com.goonercraft.entity.AbstractGirlNpcEntity.TROPHY_COUNT; i++) {
               npc.inventory.setStackInSlot(com.goonercraft.entity.AbstractGirlNpcEntity.TROPHY_FIRST + i,
                  com.goonercraft.item.CondomItem.withFills(loads[i], looks[i]));
            }

            Main.LOGGER.info(TAG + " garter trophies=" + npc.getEntityData().get(com.goonercraft.entity.AbstractGirlNpcEntity.TROPHIES));
         }

         if (this.pregnant && girl instanceof com.goonercraft.entity.BaseGirlEntity pregnantGirl) {
            pregnantGirl.getEntityData().set(com.goonercraft.entity.BaseGirlEntity.PREGNANCY, level.getGameTime() + "|");
         }

         this.girlId = girl.getId();
      });
      this.setPhase(Phase.SPAWN);
   }

   private void finish(Minecraft mc) {
      this.running = false;
      if (mc.gui.hud.isHidden() != this.hudWasHidden) {
         mc.gui.hud.toggle();
      }

      Main.LOGGER.info(TAG + " done");
      if (!this.stay) {
         mc.stop();
      }
   }

   private void classify(Minecraft mc) {
      this.classified = false;
      this.types.clear();
      this.server(level -> {
         for (EntityType<?> type : BuiltInRegistries.ENTITY_TYPE) {
            Identifier id = BuiltInRegistries.ENTITY_TYPE.getKey(type);
            if (!id.getNamespace().equals(Main.MODID) || java.util.Arrays.stream(this.filter.split("[|]", -1)).noneMatch(id.getPath()::contains)) {
               continue;
            }

            try {
               Entity probe = type.create(level, EntitySpawnReason.COMMAND);
               if (probe instanceof BaseGirlEntity && !(probe instanceof com.goonercraft.entity.SelfEntity)
                  && (!this.garter || probe instanceof com.goonercraft.entity.AbstractGirlNpcEntity)) {
                  this.types.add(type);
               }
            } catch (Throwable exception) {
               Main.LOGGER.info(TAG + " type=" + id.getPath() + " CREATE_FAILED " + exception, exception);
            }
         }

         this.classified = true;
      });
   }

   private void portAutoStart(Minecraft mc) {
      if (mc.player == null || mc.getSingleplayerServer() == null || mc.gui.screen() != null) {
         this.autoTicks = 0;
         return;
      }

      if (++this.autoTicks != 100) {
         return;
      }

      Path file = mc.gameDirectory.toPath().resolve("portshots_auto.txt");
      if (Files.exists(file)) {
         try {
            String args = Files.readString(file).trim();
            Files.delete(file);
            this.start(args);
         } catch (java.io.IOException exception) {
            Main.LOGGER.info(TAG + " auto start failed " + exception);
         }
      }
   }

   private String name() {
      return BuiltInRegistries.ENTITY_TYPE.getKey(this.current).getPath();
   }

   private void setPhase(Phase phase) {
      this.phase = phase;
      this.phaseTicks = 0;
   }

   private void server(java.util.function.Consumer<ServerLevel> task) {
      Minecraft mc = Minecraft.getInstance();
      IntegratedServer server = mc.getSingleplayerServer();
      net.minecraft.resources.ResourceKey<net.minecraft.world.level.Level> dimension = mc.level.dimension();
      server.execute(() -> {
         try {
            task.accept(server.getLevel(dimension));
         } catch (Throwable exception) {   // a silent failure here left the spawn step waiting for a girl that never came
            Main.LOGGER.error(TAG + " server task failed", exception);
         }
      });
   }

   private void command(String command) {
      IntegratedServer server = Minecraft.getInstance().getSingleplayerServer();
      server.execute(() -> server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), command));
   }
}
