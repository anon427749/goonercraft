package com.goonercraft.porttest;

import com.goonercraft.Main;
import com.goonercraft.client.SexSceneKeyHandler;
import com.goonercraft.client.gui.GirlInventoryScreen;
import com.goonercraft.entity.Action;
import com.goonercraft.entity.AllieEntity;
import com.goonercraft.entity.BaseGirlEntity;
import com.goonercraft.entity.BeeEntity;
import com.goonercraft.entity.GalathEntity;
import com.goonercraft.entity.SlimeEntity;
import com.goonercraft.item.AlliesLampItem;
import com.goonercraft.client.ClientProxy;
import com.goonercraft.client.util.HandlePlayerMovement;
import com.mojang.brigadier.arguments.StringArgumentType;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Deque;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.client.CameraType;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.commands.Commands;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterClientCommandsEvent;
import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.LogEvent;
import org.apache.logging.log4j.core.LoggerContext;
import org.apache.logging.log4j.core.appender.AbstractAppender;
import org.apache.logging.log4j.core.config.Property;

/// Dev-only automated scene test (client only, registered from `ForgeEventHandler`).
///
/// `/porttest [filter] [stay]` in a creative singleplayer world: for every NPC type of the mod
/// it spawns one in front of the player, right-clicks it like the player would and runs every menu option, and every
/// option of menus that open during a scene (up to [#MAX_DEPTH] levels), each in a fresh spawn. A case watches the
/// action sequence, nudges a stalled scene with the same calls as Shift (`BaseGirlEntity.triggerFastSexAction`, faster/next) and Space
/// (`BaseGirlEntity.triggerCumAction`, finish), collects WARN/ERROR log lines, then leaves through the Right-Shift handler and checks
/// that the player is released. Prints one `PORTTEST` line per case and a summary, then closes the game (unless
/// `stay`), so the run log can be read with `build_ported.ps1 -Task runClient -Grep PORTTEST`.
/// Girls whose first interaction is not a menu ([#SPECIAL]) get one "special" case instead of the menu case: the test
/// triggers that interaction the way the game does (see [#portSpecial]) and then watches it like any scene, menus that
/// open during it included.
/// If `porttest_auto.txt` exists in the game directory, the test starts by itself ~5 s after a singleplayer world is
/// joined, with the file's content as arguments; the file is deleted when it starts.
public class PortSceneTest {
   private static final String TAG = "PORTTEST";
   private static final int MAX_DEPTH = 3;
   private static final int MAX_CASES = 400;
   private static final int SPAWN_TICKS = 40;
   private static final int MENU_TICKS = 20;
   /// The menu option only queues the scene (`BaseGirlEntity.GIRL_HAND_STATES`); the girl walks over (or to a bed) first.
   private static final int START_TICKS = 400;
   /// Scene steps can be long dialogue animations (e.g. Jenny's blowjob intro is 49 s); only nudge after 15 s still.
   private static final int STALL_TICKS = 300;
   private static final int CASE_TICKS = 20 * 240;
   private static final int EXIT_TICKS = 40;
   private static final int REST_TICKS = 20;
   /// Path markers: the special first-interaction case; Galath bound to the player (her master menu); a kobold whose
   /// menu stays open while the player walks around her (head-shake check).
   private static final int SPECIAL_PATH = -1;
   private static final int MASTER_PATH = -2;
   private static final int MOVE_PATH = -3;
   /// The player drinks a horny potion first, then picks a paid option: it must be free (potion used up, no PAYMENT).
   private static final int POTION_PATH = -4;
   /// Galath bound to the player wakes him with her morning blowjob (as when he sleeps with her coin, `onWake`).
   private static final int MORNING_PATH = -5;
   /// A goblin queen on her throne catches the player (as when he steps into her throw zone): she and her two guards
   /// breed him (three scene files, one per goblin).
   private static final int BREEDING_PATH = -6;
   /// A `finish_wait` scene (Galath / Manglelie) stalls: hold Shift this long once (her fast loops), then go on nudging.
   private static final int HOLD_TICKS = 100;
   private static final java.util.Set<String> PAID = java.util.Set.of("jenny", "kobold", "luna", "snow_girl");
   private static final int MOVE_TICKS = 100;
   private static final java.util.Set<String> SPECIAL = java.util.Set.of("slime", "bee", "galath", "goblin", "manglelie", "allie", "amalyth", "snow_girl");
   /// Special girls whose click is meant to do nothing (their result is `NO_INTERACTION`, not `NO_SCENE`).
   private static final java.util.Set<String> NO_INTERACTION = java.util.Set.of("manglelie");
   /// Girls who remove themselves once their scene is over (their disappearance after a start is the end, not a loss).
   private static final java.util.Set<String> GONE_AT_END = java.util.Set.of("allie");
   /// A goblin settled on the shoulder this long gets the pad's throw (see [#run]).
   private static final int PAD_TICKS = 60;
   private static final ConcurrentLinkedQueue<String> LOGGED = new ConcurrentLinkedQueue<>();
   private static final ConcurrentLinkedQueue<String> CHAT = new ConcurrentLinkedQueue<>();
   private static PortErrorTap tap;
   /// Per-frame body yaw of the watched girl as drawn (render state), fed by `GirlRenderer.extractRenderState`.
   private static volatile int watchedId = -1;
   private static float lastRenderBody = Float.NaN;
   private static float maxRenderTurn;
   private static int fastRenderTurns;
   private static String firstFastRenderTurn;
   private static float maxHeadTwist;
   private static float lastHeadRelative = Float.NaN;
   private static int headJitter;
   private static String firstHeadTwist;

   private enum Phase { CLASSIFY, SPAWN, MENU, RUN, EXIT, REST }

   private record Case(EntityType<?> type, int[] path) {
      String pathText() {
         return this.path.length == 0 ? "menu"
            : String.join(".", Arrays.stream(this.path).mapToObj(i -> i == SPECIAL_PATH ? "special" : i == MASTER_PATH ? "master"
               : i == MOVE_PATH ? "menu+move" : i == POTION_PATH ? "potion" : i == MORNING_PATH ? "morning" : i == BREEDING_PATH ? "breeding" : String.valueOf(i)).toArray(String[]::new));
      }
   }

   private boolean running;
   private int autoTicks;
   private boolean stay;
   /// `shots`: a screenshot ~2 s into every scene step (`run/screenshots/porttest_<girl>_<case>_<action>.png`).
   private boolean shots;
   /// `shotdelay=N`: ticks after a step starts that its screenshots are taken (default 40).
   private int shotDelay = 40;
   /// The file name part of the step being screenshot: `COWGIRLSLOW`, then `COWGIRLSLOW_2`, ... when the step comes
   /// back in the same case (so a later visit doesn't overwrite the first one).
   private String shotName;
   private final java.util.Map<String, Integer> shotVisits = new java.util.HashMap<>();
   /// `only=<text>`: of a girl's menu, only the options whose lang key contains this (e.g. `only=doggy`).
   private String only;
   /// The running potion case's option was already mapped through `only` (see the MENU phase).
   private boolean onlyResolved;
   /// MORNING case: her server action right after the scene start and a tick later (written on the server thread).
   private volatile String morningTrace = "";
   /// `condom` / `condom=N`: every case starts with a condom (N loads in it) in the player's dick slot; -1 = none.
   private int condom = -1;
   /// `condom=warden`: a Warden condom in the dick slot instead.
   private static final int WARDEN = 99;
   /// `condom=fire` / `condom=ice`: an elemental condom.
   private String condomKind = "";
   /// `fireres=N`: every case runs in survival with Fire Resistance for N seconds (0 = none) and gold to pay (the blaze
   /// girl's heat, [#portFireResResult]); -1 = creative as usual.
   private int fireRes = -1;
   /// `fireres=N`: the player was on fire at some point of the case.
   private boolean sawFire;
   /// `xraylog`: every tick of a scene, the x-ray's depth sync (`XRAYLOG <step> <seconds into it> <how it was set>`), the
   /// x-ray view switched on for the run.
   private boolean xrayLog;
   private Action shotAction;
   private int shotTick = -1;
   /// The server girl's condom state as last traced (` cd>N` in the trace: loads in it, 10 = torn, -1 none).
   private int lastCondom = -1;
   /// The camera the player had before a third-person shot.
   private CameraType shotCamera;
   /// The close-up camera of a penetration shot ([#portCloseUp]); null when none is on.
   private net.minecraft.client.player.RemotePlayer closeUpCamera;
   /// The hole of the last penetration scene shot (for the close-up after it, the cum running out); null when none.
   private String closeUpHole;
   /// The close-up after the scene: from farther, down to the ground under her (where the cum lands).
   private boolean afterShot;
   private int closeUpPlayerHidden;
   private static void setTickRate(IntegratedServer server, int rate) {
      if (server != null) {
         server.execute(() -> server.getCommands().performPrefixedCommand(server.createCommandSourceStack().withSuppressedOutput(), "tick rate " + rate));
      }
   }

   private String filter = "";
   /// Game speed for the run (`speed=N`: /tick rate 20*N): the cases wait in ticks and the animations run on ticks.
   private int speed = 1;
   /// When the current phase began (real time): waits for a server reply count real time too, not only ticks.
   private long phaseStartMs;
   /// The tick to right-click her at after walking up to her on her bed (0: none).
   private int clickAt;
   /// `all`: every scene file bookable for the run (by default the menu a fresh player gets: a legacy girl offers her
   /// own scenes only, the fan packs are unlocked elsewhere).
   private boolean unlockAll;
   private final Deque<Case> queue = new ArrayDeque<>();
   private final List<String> results = new ArrayList<>();
   private final AtomicInteger classified = new AtomicInteger(-1);
   private final List<EntityType<?>> types = new ArrayList<>();
   private Phase phase;
   private Case current;
   private int caseNumber;
   private int phaseTicks;
   private int girlId = -1;
   private Vec3 home;
   private boolean oldPauseOnLostFocus;
   // per case
   private Screen menu;
   private int depth;
   private Action lastAction;
   private Action lastServerAction;
   /// The client's running scene file at the last check (` r>` in the trace).
   private String lastRunning = "-";
   private String lastPending;
   private float startDistance = -1.0F;
   private int clientTicks;
   private int lastClientTick = -1;
   private int lastChange;
   private int nudges;
   private boolean started;
   private String result;
   private StringBuilder trace;
   private String seenScreen;
   private float lastBody = Float.NaN;
   private float lastHead = Float.NaN;
   private float maxTurn;
   private int fastTurns;
   /// RUN tick at which a special case right-clicks the girl (0 = never).
   private int specialClickTick;
   private boolean walking;
   private boolean approached;
   /// The first menu option the case chose (for data scenes: the scene's menu key).
   private String firstOption;
   /// The other girls of the scene (Galath's Manglelie, the queen's guards): their server actions (` ps>` in the
   /// trace) by entity id, and their type.
   private final java.util.Map<Integer, Action> partnerActions = new java.util.HashMap<>();
   private String partnerType;
   /// Shift held for a `finish_wait` scene (ticks left), once per case.
   private int holdTicks;
   private boolean held;
   /// Data scenes played by a case -> the steps they never reached.
   private final java.util.Map<String, List<String>> testedScenes = new java.util.TreeMap<>();
   private int sceneCheckErrors;

   @SubscribeEvent
   public void onRegisterCommands(RegisterClientCommandsEvent event) {
      event.getDispatcher().register(Commands.literal("porttest")
         .executes(context -> this.start(""))
         .then(Commands.argument("args", StringArgumentType.greedyString())
            .executes(context -> this.start(StringArgumentType.getString(context, "args")))));
   }

   private int start(String args) {
      Minecraft mc = Minecraft.getInstance();
      if (args.trim().startsWith("newworld")) {   // a brand new world (the stuck "Loading terrain")
         return NewWorldTest.start(args);
      }

      if (args.trim().startsWith("genderfluid move")) {   // walking as a girl
         return GenderFluidMoveTest.start(args);
      }

      if (args.trim().startsWith("genderfluid")) {   // the Gender Fluid potion with the Steve bot
         return GenderFluidTest.start(args);
      }

      if (this.running || mc.player == null || mc.getSingleplayerServer() == null) {
         this.say("needs a singleplayer world and no test running");
         return 0;
      }

      this.stay = false;
      this.shots = false;
      this.shotDelay = 40;
      this.condom = -1;
      this.fireRes = -1;
      this.only = null;
      this.xrayLog = false;
      this.filter = "";
      this.speed = 1;
      this.unlockAll = false;
      for (String arg : args.trim().split("\\s+")) {
         if (arg.equals("shots")) {
            this.shots = true;
         } else if (arg.startsWith("shotdelay=")) {
            this.shotDelay = Integer.parseInt(arg.substring(10));
         } else if (arg.equals("condom") || arg.startsWith("condom=")) {
            this.condomKind = arg.equals("condom=fire") ? "fire" : arg.equals("condom=ice") ? "ice" : arg.equals("condom=rainbow") ? "rainbow" : "";
            this.condom = arg.equals("condom") || !this.condomKind.isEmpty() ? 0 : arg.equals("condom=warden") ? WARDEN : Integer.parseInt(arg.substring(7));
         } else if (arg.equals("xraylog")) {
            this.xrayLog = true;
            com.goonercraft.ClientConfig.XRAY.set(true);
         } else if (arg.equals("stay")) {
            this.stay = true;
         } else if (arg.startsWith("fireres=")) {
            this.fireRes = Integer.parseInt(arg.substring(8));
         } else if (arg.equals("all")) {   // every scene file bookable, not only the menu a fresh player gets
            this.unlockAll = true;
         } else if (arg.startsWith("speed=")) {   // `speed=3`: the game ticks 3x as fast (/tick rate), animations with it
            this.speed = Math.max(1, Integer.parseInt(arg.substring(6)));
         } else if (arg.startsWith("only=")) {
            this.only = arg.substring(5).toLowerCase(Locale.ROOT);
         } else if (!arg.isEmpty()) {
            this.filter = arg.toLowerCase(Locale.ROOT);
         }
      }

      com.goonercraft.entity.GirlScenes.preferred = this.only;   // the bee / slime pick that scene ([GirlScenes#pick])
      portInstallTap();
      this.queue.clear();
      this.results.clear();
      this.types.clear();
      this.testedScenes.clear();
      this.sceneCheckErrors = 0;
      for (com.goonercraft.scene.SceneCheck.Report report : com.goonercraft.client.ClientSceneCheck.run()) {
         if (report.id().getPath().contains(this.filter)) {
            this.log("scenecheck " + report.line());
            this.sceneCheckErrors += report.errors().size();
         }
      }

      this.caseNumber = 0;
      this.home = mc.player.position();
      this.oldPauseOnLostFocus = mc.options.pauseOnLostFocus;
      mc.options.pauseOnLostFocus = false;
      portStockPayments();
      this.portEmptyHand(mc.player);
      this.running = true;
      this.classified.set(-1);
      this.phase = Phase.CLASSIFY;
      IntegratedServer server = mc.getSingleplayerServer();
      setTickRate(server, 20 * this.speed);
      // a clean slate per run: girls, hooks and bots left by the previous girl's run on this client broke the next one
      // (Amalyth's master menu failed every other case after the bee had run in the same world)
      server.execute(() -> {
         var source = server.createCommandSourceStack().withSuppressedOutput();
         server.getCommands().performPrefixedCommand(source, "kill @e[type=!player]");
         server.getCommands().performPrefixedCommand(source, "effect clear @a");
         for (String command : roomCommands(this.home, false)) {   // the villager woman's room of an earlier run
            server.getCommands().performPrefixedCommand(source, command);
         }
      });
      com.goonercraft.util.DevHooks.fastClock = this.speed > 1;   // the client's clock too
      com.goonercraft.entity.GirlScenes.unlockAllForTests = this.unlockAll;
      ServerLevel level = server.getLevel(mc.level.dimension());
      net.minecraft.core.Direction facing = mc.player.getDirection();
      server.execute(() -> portPlaceBed(level, net.minecraft.core.BlockPos.containing(this.home), facing));
      server.execute(() -> {
         List<EntityType<?>> found = new ArrayList<>();
         for (EntityType<?> type : BuiltInRegistries.ENTITY_TYPE) {
            Identifier id = BuiltInRegistries.ENTITY_TYPE.getKey(type);
            if (!id.getNamespace().equals(Main.MODID) || !id.getPath().contains(this.filter)) {
               continue;
            }

            try {
               Entity probe = type.create(level, EntitySpawnReason.COMMAND);
               if (probe instanceof BaseGirlEntity
                  && !(probe instanceof com.goonercraft.entity.SelfEntity)) {   // the player's own stand-in, not a girl
                  found.add(type);
               }
            } catch (Throwable exception) {
               this.log("type=" + id.getPath() + " result=CREATE_FAILED error=" + portOneLine(exception));
            }
         }

         synchronized (this.types) {
            this.types.addAll(found);
         }
         this.classified.set(found.size());
      });
      if (this.shots) {
         // daylight, so the shots show the condom and the cum
         IntegratedServer noonServer = mc.getSingleplayerServer();
         noonServer.execute(() -> noonServer.getCommands().performPrefixedCommand(noonServer.createCommandSourceStack(), "time set noon"));
      }

      this.log("start filter='" + this.filter + "'");
      return 1;
   }

   /// Dev probe `pause on`: the running case waits (a frozen scene for screenshots, `/tick freeze`).
   public static boolean paused;

   @SubscribeEvent
   public void onClientTick(ClientTickEvent.Post event) {
      if (paused) {
         return;
      }

      if (!this.running) {
         this.portAutoStart();
         return;
      }

      Minecraft mc = Minecraft.getInstance();
      if (mc.player == null || mc.level == null || mc.getSingleplayerServer() == null) {
         this.running = false;
         this.autoTicks = 0;
         return;
      }

      this.phaseTicks++;
      if (this.fireRes >= 0 && mc.player.isOnFire()) {
         this.sawFire = true;
      }

      try {
         this.step(mc);
      } catch (Throwable exception) {
         this.result = "HARNESS_ERROR " + portOneLine(exception);
         this.endCase(mc);
      }
   }

   private void portAutoStart() {
      Minecraft mc = Minecraft.getInstance();
      if (mc.player == null || mc.getSingleplayerServer() == null || mc.gui.screen() != null) {
         this.autoTicks = 0;
         return;
      }

      if (++this.autoTicks != 100) {
         return;
      }

      java.nio.file.Path file = mc.gameDirectory.toPath().resolve("porttest_auto.txt");
      if (java.nio.file.Files.exists(file)) {
         try {
            String args = java.nio.file.Files.readString(file).trim();
            java.nio.file.Files.delete(file);
            this.start(args);
         } catch (java.io.IOException exception) {
            this.log("auto start failed " + portOneLine(exception));
         }
      }
   }

   private void step(Minecraft mc) {
      switch (this.phase) {
         case CLASSIFY -> {
            if (this.classified.get() >= 0) {
               synchronized (this.types) {
                  for (EntityType<?> type : this.types) {
                     String name = BuiltInRegistries.ENTITY_TYPE.getKey(type).getPath();
                     this.queue.add(new Case(type, SPECIAL.contains(name) ? new int[]{SPECIAL_PATH} : new int[0]));
                     if (name.equals("amalyth")) {
                        this.queue.add(new Case(type, new int[]{MASTER_PATH}));   // bound: her scenes (master only)
                     }
                     if (name.equals("galath")) {
                        this.queue.add(new Case(type, new int[]{MASTER_PATH}));
                        this.queue.add(new Case(type, new int[]{MORNING_PATH}));
                     }
                     if (name.equals("goblin")) {
                        this.queue.add(new Case(type, new int[]{BREEDING_PATH}));
                     }
                     if (name.equals("kobold")) {
                        this.queue.add(new Case(type, new int[]{MOVE_PATH}));
                     }
                     if (name.equals("ellie")) {
                        this.queue.add(new Case(type, new int[]{SPECIAL_PATH}));   // dosed: dash, hug, her sex menu
                     }
                     if (PAID.contains(name)) {
                        this.queue.add(new Case(type, new int[]{POTION_PATH, 0}));
                     }
                  }
               }
               this.log("types=" + this.classified.get());
               this.nextCase(mc);
            }
         }
         case SPAWN -> {
            Entity girl = mc.level.getEntity(this.girlId);
            if (this.phaseTicks >= SPAWN_TICKS && girl instanceof BaseGirlEntity) {
               watchedId = girl.getId();
               if (this.current.path.length > 0 && this.current.path[0] == SPECIAL_PATH) {
                  this.trace.append(" special=").append(this.typeName());
                  this.portSpecial(mc, girl);
                  this.lastAction = null;
                  this.lastServerAction = null;
                  this.setPhase(Phase.RUN);
               } else {
                  boolean bound = this.current.path.length > 0 && (this.current.path[0] == MASTER_PATH || this.current.path[0] == MORNING_PATH);
                  if (bound && this.phaseTicks < SPAWN_TICKS * 3 && (((BaseGirlEntity)girl).getEntityData().get(BaseGirlEntity.MASTER).isEmpty()
                     || girl instanceof GalathEntity galath && galath.getMangleliePartner(false) == null)) {
                     // bind first and wait until the client knows her master (and Galath's Manglelie) - else the click
                     // opens her wild menu / the threesome option is missing
                     if (this.phaseTicks == SPAWN_TICKS) {
                        this.portBindToPlayer(mc, girl);
                        this.portEmptyHand(mc.player);   // e.g. Galath's coin from the corruption case: no menu while held
                     }
                     return;
                  }
                  if (this.current.path.length > 0 && this.current.path[0] == BREEDING_PATH) {
                     this.trace.append(" breeding");
                     this.portBreeding(mc, girl);
                     this.lastAction = null;
                     this.lastServerAction = null;
                     this.setPhase(Phase.RUN);
                     return;
                  }
                  if (bound && this.current.path[0] == MORNING_PATH) {
                     this.trace.append(" morning");
                     this.portMorning(mc, girl);
                     this.lastAction = null;
                     this.lastServerAction = null;
                     this.setPhase(Phase.RUN);
                     return;
                  }
                  if (this.current.path.length > 0 && this.current.path[0] == POTION_PATH
                     && !mc.player.hasEffect(com.goonercraft.potion.HornyPotion.HORNY_POTION) && this.phaseTicks < SPAWN_TICKS * 3) {
                     if (this.phaseTicks == SPAWN_TICKS) {
                        this.portDrinkPotion(mc);
                     }
                     return;
                  }
                  this.portRightClick(mc, girl);
                  this.setPhase(Phase.MENU);
               }
            } else if (this.phaseTicks > SPAWN_TICKS * 3) {
               this.result = "SPAWN_FAILED";
               this.endCase(mc);
            }
         }
         case MENU -> {
            if (mc.gui.screen() instanceof GirlInventoryScreen screen) {
               this.menu = screen;
               String[] options = screen.portOptions();
               int[] path = this.current.path;
               if (path.length == 1 && path[0] == MOVE_PATH) {
                  // menu open, the player walks a small circle around her: does her head follow smoothly?
                  if (this.phaseTicks < MOVE_TICKS) {
                     this.portWalkAround(mc, this.phaseTicks);
                     return;
                  }

                  this.result = "MENU_MOVE";
                  this.endCase(mc);
                  return;
               }

               int base = path.length > 0 && (path[0] == MASTER_PATH || path[0] == POTION_PATH) ? 1 : 0;
               if (path.length == base && this.phaseTicks < 60) {
                  return;   // keep the menu open a moment: measures how the girl looks at the player meanwhile
               }

               if (path.length == base + 1 && path[0] == POTION_PATH && this.only != null && !this.onlyResolved) {
                  // the potion case runs one option; under only= the first option matching the filter
                  this.onlyResolved = true;
                  int match = -1;
                  for (int i = 0; i < options.length && match < 0; i++) {
                     if (options[i].toLowerCase(Locale.ROOT).contains(this.only)) {
                        match = i;
                     }
                  }
                  if (match < 0) {
                     this.result = "SKIPPED only=" + this.only;
                     this.endCase(mc);
                     return;
                  }
                  path[base] = match;
               }

               if (path.length == base) {
                  this.log("type=" + this.typeName() + (base == 1 ? " master" : "") + " menu=" + Arrays.toString(options));
                  for (int i = 0; i < options.length; i++) {
                     if (this.only != null && !options[i].toLowerCase(Locale.ROOT).contains(this.only)) {
                        continue;
                     }

                     int[] child = Arrays.copyOf(path, base + 1);
                     child[base] = i;
                     this.enqueue(child);
                  }

                  this.result = "MENU " + options.length;
                  this.endCase(mc);
               } else {
                  this.choose(mc, screen, path[base]);
                  this.depth = base;
               }
            } else if (this.phaseTicks > MENU_TICKS && System.currentTimeMillis() - this.phaseStartMs > MENU_TICKS * 50L) {
               // ticks AND real time: at a fast test clock the ticks pass before the server's menu packet arrives
               this.result = "NO_MENU screen=" + portScreenName(mc.gui.screen());
               this.endCase(mc);
            }
         }
         case RUN -> this.run(mc);
         case EXIT -> {
            // shots: a close-up of her hole after a penetration scene (the cum running out of her)
            if (this.closeUpHole != null && this.phaseTicks == 20 && mc.level.getEntity(this.girlId) instanceof BaseGirlEntity afterGirl) {
               this.afterShot = true;
               this.portCloseUp(mc, afterGirl, this.closeUpHole, "asshole2", "fuckhole", "vagina");
               this.afterShot = false;
            } else if (this.closeUpHole != null && this.phaseTicks == 30) {
               if (this.closeUpCamera != null) {
                  String file = "porttest_" + this.typeName() + "_" + this.caseNumber + "_after_close.png";
                  if (mc.level.getEntity(this.girlId) instanceof BaseGirlEntity leaking) {
                     this.trace.append(" leakTrails=").append(com.goonercraft.client.entity.CumTrails.trailsOf(leaking));
                  }

                  net.minecraft.client.Screenshot.grab(mc.gameDirectory, file, mc.gameRenderer.mainRenderTarget(), 1, message -> {
                  });
               }

               this.portCloseUpOff(mc);
               this.closeUpHole = null;
            }

            if (this.phaseTicks >= EXIT_TICKS) {
               this.trace.append(" exit=").append(this.releaseState(mc));
               this.endCase(mc);
            }
         }
         case REST -> {
            if (this.phaseTicks >= REST_TICKS) {
               this.nextCase(mc);
            }
         }
      }
   }

   private void run(Minecraft mc) {
      Entity entity = mc.level.getEntity(this.girlId);
      if (!(entity instanceof BaseGirlEntity girl)) {
         // a defeated Galath gives her victor the coin and returns into it (`GalathEntity.ap`, as in 1.12): the scene
         // ended; the coin must be in his hand
         if (this.lastServerAction == Action.GIVE_COIN) {
            ServerPlayer victor = mc.getSingleplayerServer().getPlayerList().getPlayer(mc.player.getUUID());
            boolean coin = victor != null && victor.getMainHandItem().getItem() == com.goonercraft.item.GalathCoinItem.GALATH_COIN;
            this.result = "ENDED" + (coin ? "" : " COIN_MISSING");
            this.trace.append(" intoCoin coin=").append(coin ? "given" : "MISSING");
         } else if (this.started && GONE_AT_END.contains(this.typeName())) {
            // Allie goes back into her lamp as soon as her action returns to NULL (`AllieEntity.updateAITasks`)
            this.result = "ENDED";
            this.trace.append(" intoLamp");
         } else {
            this.result = "GIRL_GONE";
         }
         this.leave(mc);
         return;
      }

      // spin detector: body/head yaw jumps per tick (a scene that holds the girl still should barely turn her)
      if (!Float.isNaN(this.lastBody)) {
         float turn = Math.max(Math.abs(net.minecraft.util.Mth.wrapDegrees(girl.yBodyRot - this.lastBody)),
            Math.abs(net.minecraft.util.Mth.wrapDegrees(girl.yHeadRot - this.lastHead)));
         this.maxTurn = Math.max(this.maxTurn, turn);
         if (turn > 20.0F) {
            this.fastTurns++;
         }
      }

      this.lastBody = girl.yBodyRot;
      this.lastHead = girl.yHeadRot;
      if (this.current.path.length > 0 && this.current.path[0] == MORNING_PATH) {
         // as `onWake` turns his camera to her: her markers only run while she is drawn
         portLookAt(mc.player, girl);
      }
      if (this.specialClickTick > 0 && this.phaseTicks == this.specialClickTick) {
         this.trace.append(" click@").append(this.phaseTicks);
         this.portRightClick(mc, girl);
      }
      // client view (what animations/camera use) and server view (the authority), read straight from the server level
      Action action = girl.getCurrentAction();
      if (action != this.lastAction) {
         this.trace.append(" c>").append(action).append('@').append(this.phaseTicks);
         this.lastAction = action;
         this.lastChange = this.phaseTicks;
         this.started |= action != Action.NULL;
      }

      if (this.xrayLog && action != Action.NULL) {
         Main.LOGGER.info(String.format(Locale.ROOT, "XRAYLOG %s %.2f %s", action, Action.getActionTickSeconds(girl, 0.0F),
            com.goonercraft.client.gui.XrayHud.lastSync));
      }

      // which scene file the client plays (a community pack variant shares its base scene's actions): ` r>bia/cowgirl@t`
      if (mc.level.getEntity(this.girlId) instanceof BaseGirlEntity clientGirl) {
         com.goonercraft.scene.SceneDefinition running = clientGirl.runningScene();
         String runningId = running == null ? "-" : running.id.getPath();
         if (!runningId.equals(this.lastRunning)) {
            this.trace.append(" r>").append(runningId).append('@').append(this.phaseTicks);
            this.lastRunning = runningId;
         }
      }

      Entity serverEntity = mc.getSingleplayerServer().getLevel(mc.level.dimension()).getEntity(this.girlId);
      if (serverEntity instanceof BaseGirlEntity serverGirl && serverGirl.getCurrentAction() != this.lastServerAction) {
         this.lastServerAction = serverGirl.getCurrentAction();
         if (this.shots && serverGirl.runningScene() != null) {
            this.shotAction = this.lastServerAction;
            this.shotTick = this.phaseTicks + this.shotDelay;
            int visit = this.shotVisits.merge(this.caseNumber + "|" + this.shotAction, 1, Integer::sum);
            this.shotName = this.shotAction + (visit > 1 ? "_" + visit : "");
         }
         this.trace.append(" s>").append(this.lastServerAction).append('@').append(this.phaseTicks);
         this.lastChange = this.phaseTicks;
         this.started |= this.lastServerAction != Action.NULL;
      }

      // the other girls of the scene (Galath's Manglelie, the queen's guards): their steps count for their own scene
      // files (found on the client - the scene engine uses those copies - and read on the server by entity id)
      List<BaseGirlEntity> others = new ArrayList<>();
      BaseGirlEntity clientPartner = girl.scenePartner(false);
      if (clientPartner != null) {
         others.add(clientPartner);
      }

      for (BaseGirlEntity bound : mc.level.getEntitiesOfClass(BaseGirlEntity.class, girl.getBoundingBox().inflate(16.0))) {
         if (bound != girl && !others.contains(bound) && mc.player.getUUID().equals(bound.getInteractionPlayerUUID())) {
            others.add(bound);
         }
      }

      for (BaseGirlEntity other : others) {
         if (mc.getSingleplayerServer().getLevel(mc.level.dimension()).getEntity(other.getId()) instanceof BaseGirlEntity serverOther
            && serverOther.getCurrentAction() != this.partnerActions.get(other.getId())) {
            this.partnerActions.put(other.getId(), serverOther.getCurrentAction());
            this.partnerType = BuiltInRegistries.ENTITY_TYPE.getKey(serverOther.getType()).getPath();
            this.trace.append(" ps>").append(serverOther.getCurrentAction()).append('@').append(this.phaseTicks);
            this.lastChange = this.phaseTicks;
         }
      }

      if (serverEntity instanceof BaseGirlEntity condomGirl && condomGirl.getEntityData().get(BaseGirlEntity.CONDOM) != this.lastCondom) {
         this.lastCondom = condomGirl.getEntityData().get(BaseGirlEntity.CONDOM);
         this.trace.append(" cd>").append(this.lastCondom).append('@').append(this.phaseTicks);
      }

      if (this.shotTick == this.phaseTicks && action == this.shotAction) {
         String file = "porttest_" + this.typeName() + "_" + this.caseNumber + "_" + this.shotName + ".png";
         net.minecraft.client.Screenshot.grab(mc.gameDirectory, file, mc.gameRenderer.mainRenderTarget(), 1, message -> {
         });
         this.trace.append(" shot@").append(this.phaseTicks);
         // and one from the front in third person: her, the player stand-in (and his condom)
         this.shotCamera = mc.options.getCameraType();
         mc.options.setCameraType(CameraType.THIRD_PERSON_FRONT);
      } else if (this.shotTick + 6 == this.phaseTicks && this.shotCamera != null) {
         String file = "porttest_" + this.typeName() + "_" + this.caseNumber + "_" + this.shotName + "_3p.png";
         net.minecraft.client.Screenshot.grab(mc.gameDirectory, file, mc.gameRenderer.mainRenderTarget(), 1, message -> {
         });
         mc.options.setCameraType(this.shotCamera);
         this.shotCamera = null;
         com.goonercraft.scene.SceneDefinition closeScene = girl.runningScene();
         if (closeScene != null && (closeScene.vaginal || closeScene.anal)) {
            this.closeUpHole = closeScene.anal ? "asshole" : "vagina";
            // his arms, kneeling thighs and torso are in front of his dick from the side
            com.goonercraft.client.renderer.GirlRenderer.TEST_HIDDEN_BONES.addAll(List.of("LeftArm", "RightArm", "LeftLeg", "RightLeg", "Head2"));
            com.goonercraft.client.renderer.GirlRenderer.TEST_BARE_BONES.add("Torso2");
            this.portCloseUp(mc, girl, "shaft", "cock");
         }
      } else if (this.shotTick + 12 == this.phaseTicks && this.closeUpCamera != null) {
         String file = "porttest_" + this.typeName() + "_" + this.caseNumber + "_" + this.shotName + "_close.png";
         this.trace.append(" xray[").append(com.goonercraft.client.gui.XrayHud.lastSync).append(']')
            .append(" hid=").append(com.goonercraft.client.renderer.GirlRenderer.testHiddenCount).append('/').append(this.closeUpPlayerHidden)
            .append(" cam=").append(mc.getCameraEntity() == mc.player ? "player" : "closeup");
         com.goonercraft.client.renderer.GirlRenderer.testHiddenCount = 0;
         this.closeUpPlayerHidden = 0;
         net.minecraft.client.Screenshot.grab(mc.gameDirectory, file, mc.gameRenderer.mainRenderTarget(), 1, message -> {
         });
         this.portCloseUpOff(mc);
      }

      if (this.holdTicks > 0 && --this.holdTicks == 0) {
         mc.options.keyShift.setDown(false);
         this.trace.append(" release@").append(this.phaseTicks);
      }

      if (serverEntity instanceof BaseGirlEntity serverGirl) {
         String pending = serverGirl.getEntityData().get(BaseGirlEntity.GIRL_HAND_STATES);
         if (!pending.equals(this.lastPending)) {
            this.lastPending = pending;
            this.trace.append(" p>").append(pending.isEmpty() ? "-" : pending).append('@').append(this.phaseTicks);
         }
      }

      if (this.startDistance < 0.0F) {
         this.startDistance = girl.distanceTo(mc.player);
      }

      // does the client copy of the girl tick at all?
      if (girl.tickCount != this.lastClientTick) {
         this.lastClientTick = girl.tickCount;
         this.clientTicks++;
      }

      Screen screen = mc.gui.screen();
      if (screen instanceof GirlInventoryScreen submenu && screen != this.menu) {
         this.menu = screen;
         String[] options = submenu.portOptions();
         if (this.depth + 1 < this.current.path.length) {
            this.depth++;
            this.trace.append(" choose=").append(this.current.path[this.depth]).append(Arrays.toString(options));
            this.choose(mc, submenu, this.current.path[this.depth]);
            return;
         }

         if (this.current.path.length < MAX_DEPTH) {
            for (int i = 0; i < options.length; i++) {
               int[] child = Arrays.copyOf(this.current.path, this.current.path.length + 1);
               child[child.length - 1] = i;
               this.enqueue(child);
            }
         }

         this.result = "SUBMENU " + Arrays.toString(options);
         screen.onClose();
         this.leave(mc);
         return;
      }

      if (screen != null && !(screen instanceof GirlInventoryScreen)) {
         String name = portScreenName(screen);
         if (!name.equals(this.seenScreen)) {
            this.seenScreen = name;
            this.trace.append(" screen=").append(name).append('@').append(this.phaseTicks);
         }
      }

      // a girl walking into her scene (e.g. to a bed) has no action yet - that is not the end of the scene
      if (serverEntity instanceof BaseGirlEntity walker && walker.portWalkingToScene()) {
         if (!this.walking) {
            this.trace.append(" walking@").append(this.phaseTicks);
            this.walking = true;
         }
         this.lastChange = this.phaseTicks;
      } else {
         this.walking = false;
      }

      // watch her while she walks off / gets ready with nobody bound to her: her markers only run while she is drawn
      if (this.started && (this.walking || girl.getInteractionPlayerUUID() == null && action != Action.NULL)) {
         portLookAt(mc.player, girl);
      }

      // a goblin on the shoulder rides there until her owner picks a gesture on the pad (G / Right-Shift ->
      // `GesturePadScreen`): do what its "left" choice does, the throw (START_THROWING -> THROWN -> STAND_UP)
      if (action == Action.SHOULDER_IDLE && this.lastServerAction == Action.SHOULDER_IDLE && this.phaseTicks - this.lastChange == PAD_TICKS
         && girl.getInteractionPlayerUUID() == null) {
         this.trace.append(" pad=throw@").append(this.phaseTicks);
         girl.setCurrentAction(Action.START_THROWING);
         return;
      }

      // riding his Galath (her "ride" option) lasts until he gets off (sneak -> dismount -> `resetInteractionState`)
      if (action == Action.CONTROLLED_FLIGHT && this.lastServerAction == Action.CONTROLLED_FLIGHT && this.phaseTicks - this.lastChange == PAD_TICKS) {
         this.trace.append(" dismount@").append(this.phaseTicks);
         java.util.UUID rider = mc.player.getUUID();
         mc.getSingleplayerServer().execute(() -> {
            ServerPlayer player = mc.getSingleplayerServer().getPlayerList().getPlayer(rider);
            if (player != null) {
               player.stopRiding();
            }
         });
         return;
      }

      if (this.clickAt > 0 && this.phaseTicks >= this.clickAt) {
         // after walking up to her on her bed: a `partner_walks` wait step moves on when he right-clicks her
         this.clickAt = 0;
         this.trace.append(" click");
         this.portRightClick(mc, girl);
         this.lastChange = this.phaseTicks;
      }

      boolean resting = this.portResting(girl, action) && this.portResting(girl, this.lastServerAction);
      if (this.started && !this.walking && resting && this.phaseTicks - this.lastChange > 40 && HandlePlayerMovement.isSneakingState()) {
         this.result = "ENDED";
         this.leave(mc);
      } else if (!this.started && this.phaseTicks > START_TICKS) {
         // Manglelie has no interaction of her own (1.12 neither): a click must do nothing - no scene, no screen;
         // her scene is the threesome through her Galath (the Galath master case)
         boolean none = NO_INTERACTION.contains(this.typeName()) && this.seenScreen == null;
         this.result = none ? "NO_INTERACTION" : "NO_SCENE";
         this.leave(mc);
      } else if (this.phaseTicks > CASE_TICKS) {
         this.result = "TIMEOUT";
         this.leave(mc);
      } else if (this.started && this.phaseTicks - this.lastChange > STALL_TICKS) {
         if (screen != null && !(screen instanceof GirlInventoryScreen)) {
            this.trace.append(" close=").append(portScreenName(screen));
            screen.onClose();
         } else if (!this.approached && this.lastServerAction != null && (this.lastServerAction.name().contains("WAIT") || this.lastServerAction == Action.SITDOWNIDLE)) {
            // bed scenes wait on the bed until the player walks up to her - do that instead of pressing Shift
            this.trace.append(" approach");
            this.approached = true;
            this.portApproach(mc, girl);
            this.clickAt = this.phaseTicks + 10;
            this.lastChange = this.phaseTicks;
            return;
         } else if (!this.held && (portFinishWait(girl) || portFinishWait(girl.scenePartner(false)))) {
            // her loops are decided by Shift held at the loop's end: hold it a while (fast / hard loops, the way back)
            this.trace.append(" nudge=hold");
            this.held = true;
            this.holdTicks = HOLD_TICKS;
            mc.options.keyShift.setDown(true);
            this.lastChange = this.phaseTicks;
            return;
         } else if (this.nudges < 3) {
            this.trace.append(" nudge=faster");
            BaseGirlEntity.triggerFastSexAction(mc.player.getUUID());
         } else if (this.nudges < 5) {
            this.trace.append(" nudge=finish");
            BaseGirlEntity.triggerCumAction(mc.player.getUUID());
         } else {
            this.result = "STUCK";
            this.leave(mc);
            return;
         }

         this.nudges++;
         this.lastChange = this.phaseTicks;
      }
   }

   private void choose(Minecraft mc, GirlInventoryScreen screen, int index) {
      String[] options = screen.portOptions();
      if (index >= options.length) {
         this.result = "OPTION_MISSING " + index + " of " + Arrays.toString(options);
         screen.onClose();
         this.leave(mc);
         return;
      }

      this.trace.append(" option=").append(options[index]);
      if (this.firstOption == null) {
         this.firstOption = options[index];
      }

      screen.portChoose(index);
      this.lastAction = null;
      this.lastServerAction = null;
      this.setPhase(Phase.RUN);
   }

   /// Leaves the scene the way the player would (Right-Shift handler: press, then press again to confirm), then checks
   /// the release in [Phase#EXIT].
   private void leave(Minecraft mc) {
      if (!this.morningTrace.isEmpty()) {
         this.trace.append(this.morningTrace);
         this.morningTrace = "";
      }
      if (mc.gui.screen() != null) {
         mc.gui.screen().onClose();
      }

      KeyMapping exit = ClientProxy.keyBindings[2];
      SexSceneKeyHandler handler = new SexSceneKeyHandler();
      boolean inScene = mc.player != null && SexSceneKeyHandler.inScene(mc, mc.player.getUUID());
      KeyMapping.click(exit.getKey());
      handler.onKeyInput(null);
      if (inScene && !com.goonercraft.client.gui.ui.SceneControlsHud.leaveArmed()) {
         Main.LOGGER.info(TAG + " leave not armed by the first press");
      }

      KeyMapping.click(exit.getKey());
      handler.onKeyInput(null);
      this.setPhase(Phase.EXIT);
   }

   private String releaseState(Minecraft mc) {
      List<String> problems = new ArrayList<>();
      Entity entity = mc.level.getEntity(this.girlId);
      if (entity instanceof BaseGirlEntity girl) {
         if (!this.portResting(girl, girl.getCurrentAction())) {
            problems.add("girlAction=" + girl.getCurrentAction() + (girl.isAnchored() ? ",girlAnchored" : ""));
         } else if (girl.isAnchored() && girl.getCurrentAction() == Action.NULL) {
            problems.add("girlAnchored");
         }

         if (girl.getInteractionPlayerUUID() != null) {
            problems.add("girlPartnerSet");
         }
      }

      if (!HandlePlayerMovement.isSneakingState()) {
         problems.add("movementLocked");
      }

      if (mc.gui.screen() != null) {
         problems.add("screen=" + portScreenName(mc.gui.screen()));
      }

      if (mc.player.isPassenger()) {
         problems.add("playerRiding");
      }

      if (mc.player.noPhysics || mc.player.isNoGravity()) {
         problems.add("playerNoPhysics");
      }

      if (mc.getCameraEntity() != mc.player) {
         problems.add("cameraDetached");
      }

      return problems.isEmpty() ? "ok" : String.join(",", problems);
   }

   private void nextCase(Minecraft mc) {
      if (this.queue.isEmpty() || this.caseNumber >= MAX_CASES) {
         this.finish(mc);
         return;
      }

      this.current = this.queue.poll();
      this.caseNumber++;
      if (this.shots) {
         // daylight for every case's shots (a long run passes the evening)
         IntegratedServer noon = mc.getSingleplayerServer();
         noon.execute(() -> noon.getCommands().performPrefixedCommand(noon.createCommandSourceStack(), "time set noon"));
      }

      this.menu = null;
      this.depth = 0;
      this.lastAction = null;
      this.lastServerAction = null;
      this.lastPending = null;
      this.startDistance = -1.0F;
      CHAT.clear();
      this.clientTicks = 0;
      this.lastClientTick = -1;
      this.lastChange = 0;
      this.nudges = 0;
      this.started = false;
      this.result = null;
      this.seenScreen = null;
      this.onlyResolved = false;
      this.lastBody = Float.NaN;
      this.lastHead = Float.NaN;
      this.maxTurn = 0.0F;
      this.fastTurns = 0;
      this.specialClickTick = 0;
      this.walking = false;
      this.approached = false;
      this.clickAt = 0;
      this.firstOption = null;
      this.partnerActions.clear();
      this.partnerType = null;
      this.holdTicks = 0;
      this.held = false;
      watchedId = -1;
      lastRenderBody = Float.NaN;
      maxRenderTurn = 0.0F;
      fastRenderTurns = 0;
      firstFastRenderTurn = null;
      maxHeadTwist = 0.0F;
      firstHeadTwist = null;
      lastHeadRelative = Float.NaN;
      headJitter = 0;
      this.trace = new StringBuilder();
      this.shotTick = -1;
      this.shotAction = null;
      this.lastCondom = -1;
      if (this.condom >= 0) {
         int fills = this.condom;
         java.util.UUID uuid = mc.player.getUUID();
         IntegratedServer server = mc.getSingleplayerServer();
         server.execute(() -> {
            ServerPlayer player = server.getPlayerList().getPlayer(uuid);
            if (player != null) {
               com.goonercraft.item.DickSlot.wear(player, fills == WARDEN
                  ? new net.minecraft.world.item.ItemStack(com.goonercraft.item.WardenCondomItem.WARDEN_CONDOM)
                  : com.goonercraft.item.CondomItem.withFills(fills, this.condomKind + "|-1"));
            }
         });
      }

      LOGGED.clear();
      this.girlId = -1;
      this.setPhase(Phase.SPAWN);
      this.portSpawn(mc);
   }

   private void endCase(Minecraft mc) {
      List<String> errors = new ArrayList<>(LOGGED);
      LOGGED.clear();
      List<String> chat = new ArrayList<>(CHAT);
      CHAT.clear();
      Entity girlNow = mc.level.getEntity(this.girlId);
      String distance = this.startDistance < 0.0F || girlNow == null ? ""
         : String.format(Locale.ROOT, " dist=%.1f>%.1f", this.startDistance, girlNow.distanceTo(mc.player));
      String line = "case=" + this.caseNumber + " type=" + this.typeName() + " path=" + this.current.pathText()
         + " result=" + this.result + " actions=" + this.trace.toString().trim()
         + String.format(Locale.ROOT, " turn=%.0f/%d rturn=%.0f/%d%s clientTicks=%d", this.maxTurn, this.fastTurns, maxRenderTurn, fastRenderTurns,
            firstFastRenderTurn == null ? "" : "(" + firstFastRenderTurn + ")", this.clientTicks)
         + String.format(Locale.ROOT, " headJitter=%d headTwist=%.0f%s", headJitter, maxHeadTwist, firstHeadTwist == null ? "" : "(" + firstHeadTwist + ")") + distance
         + this.portSceneCoverage() + this.portPotionResult(mc) + this.portCondomResult(mc) + this.portFireResResult(mc)
         + (chat.isEmpty() ? "" : " chat=" + chat) + " logged=" + errors.size()
         + (errors.isEmpty() ? "" : " first=" + errors.get(0) + (errors.size() > 1 ? " | " + errors.get(errors.size() - 1) : ""));
      this.log(line);
      this.results.add(this.result + (this.trace.indexOf("exit=ok") >= 0 || this.current.path.length == 0 || this.result.startsWith("MENU") ? "" : " (exit not clean)"));
      this.portCleanup(mc);
      this.setPhase(Phase.REST);
   }

   /// `condom` runs: what is in the dick slot after the case (` condom=2` = it came back with 2 loads, `none` = torn / used).
   private String portCondomResult(Minecraft mc) {
      if (this.condom < 0) {
         return "";
      }

      ServerPlayer player = mc.getSingleplayerServer().getPlayerList().getPlayer(mc.player.getUUID());
      net.minecraft.world.item.ItemStack offhand = player == null ? net.minecraft.world.item.ItemStack.EMPTY : com.goonercraft.item.DickSlot.worn(player);
      boolean isCondom = !offhand.isEmpty() && offhand.getItem() == com.goonercraft.item.CondomItem.CONDOM;
      return " condom=" + (isCondom ? String.valueOf(com.goonercraft.item.CondomItem.fills(offhand)) : "none")
         + (this.trace.indexOf(" cd>10@") >= 0 ? "(torn)" : "");
   }

   /// `fireres=N`: before the case the server player goes survival, gets N s of Fire Resistance and 16 gold ingots.
   private void portFireRes(Minecraft mc) {
      IntegratedServer server = mc.getSingleplayerServer();
      java.util.UUID id = mc.player.getUUID();
      int seconds = this.fireRes;
      this.sawFire = false;
      server.execute(() -> {
         ServerPlayer player = server.getPlayerList().getPlayer(id);
         if (player != null) {
            player.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
            // survival rules for her gate, but the test world's mobs (and her fire) must not kill the tester; not
            // `abilities.invulnerable`: that caps fire to one tick (Player.setRemainingFireTicks), Resistance V lets it burn
            player.addEffect(new net.minecraft.world.effect.MobEffectInstance(net.minecraft.world.effect.MobEffects.RESISTANCE, 20 * 600, 4));
            player.removeEffect(net.minecraft.world.effect.MobEffects.FIRE_RESISTANCE);
            player.clearFire();
            player.setHealth(player.getMaxHealth());
            if (seconds > 0) {
               player.addEffect(new net.minecraft.world.effect.MobEffectInstance(net.minecraft.world.effect.MobEffects.FIRE_RESISTANCE, seconds * 20));
            }

            // a back slot: the click empties the selected hotbar slot ([#portEmptyHand])
            player.getInventory().setItem(35, new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.GOLD_INGOT, 16));
         }
      });
   }

   /// `fireres=N`: ` fireres=<left>s burned=<yes|no>` at the end of the case, then back to creative, unburnt.
   private String portFireResResult(Minecraft mc) {
      if (this.fireRes < 0) {
         return "";
      }

      ServerPlayer player = mc.getSingleplayerServer().getPlayerList().getPlayer(mc.player.getUUID());
      if (player == null) {
         return " fireres=?";
      }

      net.minecraft.world.effect.MobEffectInstance effect = player.getEffect(net.minecraft.world.effect.MobEffects.FIRE_RESISTANCE);
      String result = " fireres=" + (effect == null ? 0 : effect.getDuration() / 20) + "s burned=" + (this.sawFire ? "yes" : "no");
      this.sawFire = false;
      mc.getSingleplayerServer().execute(() -> {
         player.clearFire();
         player.removeEffect(net.minecraft.world.effect.MobEffects.RESISTANCE);
         player.setHealth(player.getMaxHealth());
         player.setGameMode(net.minecraft.world.level.GameType.CREATIVE);
      });
      return result;
   }

   /// POTION case: the server player drinks a horny potion (effect only, 60 s).
   private void portDrinkPotion(Minecraft mc) {
      IntegratedServer server = mc.getSingleplayerServer();
      java.util.UUID id = mc.player.getUUID();
      server.execute(() -> {
         ServerPlayer player = server.getPlayerList().getPlayer(id);
         if (player != null) {
            player.addEffect(new net.minecraft.world.effect.MobEffectInstance(com.goonercraft.potion.HornyPotion.HORNY_POTION, 1200));
         }
      });
   }

   /// POTION case: ` potion=used payment=skipped` is right; the potion is taken away either way.
   private String portPotionResult(Minecraft mc) {
      if (this.current.path.length == 0 || this.current.path[0] != POTION_PATH) {
         return "";
      }

      ServerPlayer player = mc.getSingleplayerServer().getPlayerList().getPlayer(mc.player.getUUID());
      boolean kept = player != null && player.hasEffect(com.goonercraft.potion.HornyPotion.HORNY_POTION);
      if (kept) {
         mc.getSingleplayerServer().execute(() -> player.removeEffect(com.goonercraft.potion.HornyPotion.HORNY_POTION));
      }

      return " potion=" + (kept ? "KEPT" : "used") + " payment=" + (this.trace.indexOf(">PAYMENT@") >= 0 ? "ASKED" : "skipped");
   }

   /// For a case that played one of her scene files: which steps the server reached, e.g.
   /// ` scene=goonercraft:snow_girl/spoon steps=6/6`, or `steps=5/6 missed=[fast]`. The scene is the one of the menu option
   /// picked, else (first interactions, scenes her own code starts) the one whose steps the trace shows most. Empty if
   /// no scene step ran.
   private String portSceneCoverage() {
      String own = this.portSceneCoverage(this.typeName(), " s>", this.firstOption, false);
      return this.partnerType == null ? own : own + this.portSceneCoverage(this.partnerType, " ps>", null, true);
   }

   /// `all`: every scene of hers with a step reached (the other girls of a scene may each play their own file).
   private String portSceneCoverage(String girl, String token, String option, boolean all) {
      StringBuilder found = new StringBuilder();
      com.goonercraft.scene.SceneDefinition best = null;
      List<String> bestMissed = null;
      for (com.goonercraft.scene.SceneDefinition scene : com.goonercraft.scene.SceneDefinitions.forGirl(girl)) {
         List<String> missed = new ArrayList<>();
         for (com.goonercraft.scene.SceneDefinition.Step step : scene.steps.values()) {
            if (this.trace.indexOf(token + step.action + "@") < 0) {
               missed.add(step.name);
            }
         }

         if (all && missed.size() < scene.steps.size()) {
            this.testedScenes.merge(scene.id.toString(), missed, (before, now) -> before.size() <= now.size() ? before : now);
            found.append(" scene=").append(scene.id).append(" steps=").append(scene.steps.size() - missed.size()).append('/').append(scene.steps.size())
               .append(missed.isEmpty() ? "" : " missed=" + missed);
            continue;
         }

         boolean picked = option != null && option.equals(scene.menu);
         if (!all && (picked || missed.size() < scene.steps.size() && (bestMissed == null || missed.size() < bestMissed.size()))) {
            best = scene;
            bestMissed = missed;
            if (picked) {
               break;
            }
         }
      }

      if (best == null) {
         return found.toString();
      }

      this.testedScenes.merge(best.id.toString(), bestMissed, (before, now) -> before.size() <= now.size() ? before : now);
      return " scene=" + best.id + " steps=" + (best.steps.size() - bestMissed.size()) + "/" + best.steps.size()
         + (bestMissed.isEmpty() ? "" : " missed=" + bestMissed);
   }

   /// Whether this girl (client) runs a `finish_wait` step (her loops wait for Shift / the finish key at their end).
   private static boolean portFinishWait(BaseGirlEntity girl) {
      com.goonercraft.scene.SceneDefinition.Step step = girl == null ? null : girl.scenes().step();
      return step != null && step.finishWait;
   }

   private void finish(Minecraft mc) {
      this.running = false;
      mc.options.pauseOnLostFocus = this.oldPauseOnLostFocus;
      java.util.Map<String, Integer> counts = new java.util.TreeMap<>();
      for (String result : this.results) {
         String key = result.contains(" (exit") ? result.substring(0, result.indexOf(' ')) + " (exit not clean)" : result.split(" ")[0];
         counts.merge(key, 1, Integer::sum);
      }

      setTickRate(Minecraft.getInstance().getSingleplayerServer(), 20);
      com.goonercraft.util.DevHooks.fastClock = false;
      com.goonercraft.entity.GirlScenes.unlockAllForTests = false;
      this.log("summary cases=" + this.results.size() + " left=" + this.queue.size() + " " + counts);
      int scenes = 0;
      int complete = 0;
      for (com.goonercraft.scene.SceneDefinition scene : com.goonercraft.scene.SceneDefinitions.all()) {
         if (!scene.girl.contains(this.filter)) {
            continue;
         }

         scenes++;
         List<String> missed = this.testedScenes.get(scene.id.toString());
         if (missed == null) {
            this.log("scene=" + scene.id + " result=UNTESTED (no case played it" + (scene.menu == null ? "" : " - menu entry '" + scene.menu + "'") + ")");
         } else if (missed.isEmpty()) {
            complete++;
         }
      }

      this.log("scenes files=" + scenes + " played=" + this.testedScenes.size() + " allSteps=" + complete + " checkErrors=" + this.sceneCheckErrors);
      this.log("progress discovered=" + com.goonercraft.progress.PlayerProgress.of(mc.player).discovered());
      this.say("done: " + counts);
      if (!this.stay) {
         mc.stop();
      }
   }

   private void enqueue(int[] path) {
      this.queue.add(new Case(this.current.type, path));
   }

   private void setPhase(Phase phase) {
      this.phase = phase;
      this.phaseTicks = 0;
      this.phaseStartMs = System.currentTimeMillis();
   }

   private String typeName() {
      return BuiltInRegistries.ENTITY_TYPE.getKey(this.current.type).getPath();
   }

   /// Spawns the case's girl 2.5 blocks in front of the (reset) player, facing them.
   /// The villager woman's test room around `home` (9 x 9 floor, 4 high, stone walls and roof, a bed 3 blocks to the
   /// side), or (build false) the same box cleared to air down to the floor.
   static java.util.List<String> roomCommands(Vec3 home, boolean build) {
      int x = (int)Math.floor(home.x), y = (int)Math.floor(home.y), z = (int)Math.floor(home.z);
      java.util.List<String> commands = new java.util.ArrayList<>();
      if (!build) {   // walls and roof go; the stone floor patch (one below his feet) stays, it changes nothing
         commands.add("fill " + (x - 5) + " " + y + " " + (z - 5) + " " + (x + 5) + " " + (y + 4) + " " + (z + 5) + " minecraft:air");
         return commands;
      }

      // floor one below his feet (where the ground is), so the room's air starts at his feet like hers
      commands.add("fill " + (x - 5) + " " + (y - 1) + " " + (z - 5) + " " + (x + 5) + " " + (y + 4) + " " + (z + 5) + " minecraft:stone hollow");
      commands.add("setblock " + (x + 3) + " " + y + " " + (z + 2) + " minecraft:red_bed[facing=north,part=foot]");
      commands.add("setblock " + (x + 3) + " " + y + " " + (z + 1) + " minecraft:red_bed[facing=north,part=head]");
      return commands;
   }

   private void portSpawn(Minecraft mc) {
      if (this.fireRes >= 0) {
         this.portFireRes(mc);
      }

      IntegratedServer server = mc.getSingleplayerServer();
      LocalPlayer local = mc.player;
      EntityType<?> type = this.current.type;
      server.execute(() -> {
         ServerPlayer player = server.getPlayerList().getPlayer(local.getUUID());
         if (player == null) {
            return;
         }

         ServerLevel level = player.level();
         if (type == com.goonercraft.girl.GirlTypes.VILLAGER_WOMAN.get()) {
            // she only serves in a private room (closed, no sky, a bed for bed scenes: VillagerWomanEntity#roomProblem):
            // a stone room with a bed around the spot, else every option only asks him to follow her
            var source = server.createCommandSourceStack().withSuppressedOutput();
            for (String command : roomCommands(this.home, true)) {
               server.getCommands().performPrefixedCommand(source, command);
            }
         }

         if (type == com.goonercraft.girl.GirlTypes.ELLIE.get()) {
            // her hug path walks her to a bed to sit on (EllieEntity#handleSitUpTimer: "no bed in sight" without one)
            var source = server.createCommandSourceStack().withSuppressedOutput();
            for (String command : roomCommands(this.home, true)) {
               if (command.startsWith("setblock")) {   // only the bed, no room
                  server.getCommands().performPrefixedCommand(source, command);
               }
            }
         }

         player.teleportTo(this.home.x, this.home.y, this.home.z);
         Vec3 look = player.getLookAngle().multiply(1.0, 0.0, 1.0).normalize();
         Vec3 at = this.home.add(look.scale(2.5));
         Entity girl = type.create(level, EntitySpawnReason.COMMAND);
         if (girl == null) {
            return;
         }

         float yaw = player.getYRot() + 180.0F;
         if (this.current.path.length > 0 && this.current.path[0] == BREEDING_PATH) {
            // a queen on her throne (as the goblin lair spawns her), facing the player
            com.goonercraft.entity.GoblinEntity queen = new com.goonercraft.entity.GoblinEntity(level, true, new float[]{0.0F, 90.0F, 180.0F, -90.0F}[Math.floorMod(Math.round(yaw / 90.0F), 4)], new Vec3(at.x, this.home.y, at.z));
            level.addFreshEntity(queen);
            this.girlId = queen.getId();
            return;
         }

         if (girl instanceof AllieEntity) {
            // Allie only exists summoned: the lamp's summon (`SummonAlliePacket`), with a lamp
            girl = new AllieEntity(level, new net.minecraft.world.item.ItemStack(AlliesLampItem.ALLIES_LAMP));
            AllieEntity allie = (AllieEntity)girl;
            allie.setInteractionPlayerUUID(player.getUUID());
            allie.absSnapTo(at.x, this.home.y, at.z, yaw, 0.0F);
            allie.setTargetPosition(allie.position());
            allie.setYawRotation(yaw);
            allie.setNoGravity(true);
            allie.noPhysics = true;
            level.addFreshEntity(allie);
            allie.setCurrentAction(allie.hasLampItem() ? Action.SUMMON : Action.SUMMON_NORMAL);
            this.girlId = allie.getId();
            return;
         }

         girl.snapTo(at.x, this.home.y, at.z, yaw, 0.0F);
         girl.setYHeadRot(yaw);
         level.addFreshEntity(girl);
         this.girlId = girl.getId();
         if (girl instanceof BaseGirlEntity bonded) {   // her whole menu: every action is behind the bond now
            com.goonercraft.dialogue.Dialogue.openGates(player, bonded);
            com.goonercraft.progress.Bond.add(player, bonded, com.goonercraft.progress.Bond.THRESHOLDS[com.goonercraft.progress.Bond.MAX]);
            for (String action : new String[]{"strip", "followme", "setnewhome", "garter", "blowjob", "boobjob", "doggy"}) {
               com.goonercraft.progress.Bond.open(player, bonded, action);
            }
         }
      });
   }

   /// Triggers a girl's first interaction the way the game does: the slime made horny (as by the potion) within reach,
   /// the bee's horny timer run out next to the player, Galath knocked out and then right-clicked (corruption), the
   /// goblin and Manglelie right-clicked (whatever that starts), Allie already summoned by [#portSpawn].
   private void portSpecial(Minecraft mc, Entity girl) {
      IntegratedServer server = mc.getSingleplayerServer();
      int id = girl.getId();
      Vec3 home = this.home;
      Vec3 look = mc.player.getLookAngle().multiply(1.0, 0.0, 1.0).normalize();
      net.minecraft.resources.ResourceKey<net.minecraft.world.level.Level> dimension = mc.level.dimension();
      switch (this.typeName()) {
         case "slime" -> {
            boolean doggy = this.only != null && this.only.contains("doggy");   // 4: she gets on all fours, else blowjob
            server.execute(() -> {
               if (server.getLevel(dimension).getEntity(id) instanceof SlimeEntity slime) {
                  double away = doggy ? 3.0 : 0.6;   // doggy: out of reach until she waits, then the approach
                  slime.teleportTo(home.x + look.x * away, home.y, home.z + look.z * away);
               }
            });
         }
         case "snow_girl" -> server.execute(() -> {   // wild: the horny potion makes her catch him right away
            if (server.getLevel(dimension).getEntity(id) instanceof BaseGirlEntity snow) {
               snow.addEffect(new net.minecraft.world.effect.MobEffectInstance(com.goonercraft.potion.HornyPotion.HORNY_POTION, 2400));
               snow.teleportTo(home.x + look.x * 1.0, home.y, home.z + look.z * 1.0);
            }
         });
         case "bee" -> server.execute(() -> {
            if (server.getLevel(dimension).getEntity(id) instanceof BeeEntity bee) {
               bee.hornyTimer = 4800.0F;
               bee.teleportTo(home.x + look.x * 1.0, home.y, home.z + look.z * 1.0);
            }
         });
         case "galath" -> {
            server.execute(() -> {
               if (server.getLevel(dimension).getEntity(id) instanceof GalathEntity galath) {
                  // as after the boss fight: knocked out on the ground in front of the player, waiting to be clicked
                  galath.teleportTo(home.x + look.x * 1.5, home.y, home.z + look.z * 1.5);
                  galath.setDeltaMovement(Vec3.ZERO);
                  galath.getEntityData().set(GalathEntity.KNOCKED_DOWN, true);
                  galath.getEntityData().set(GalathEntity.DEFEATED, true);
                  galath.setCurrentAction(Action.KNOCK_OUT_GROUND);
               }
            });
            this.specialClickTick = 40;
         }
         case "amalyth" -> {
            server.execute(() -> {
               if (server.getLevel(dimension).getEntity(id) instanceof com.goonercraft.entity.AmalythEntity amalyth) {
                  // as after her boss fight: fallen in front of the player, the click starts her binding scene
                  amalyth.teleportTo(home.x + look.x * 1.5, home.y, home.z + look.z * 1.5);
                  amalyth.setDeltaMovement(Vec3.ZERO);
                  amalyth.knockOut();
               }
            });
            this.specialClickTick = 40;
         }
         case "ellie" -> server.execute(() -> {
            if (server.getLevel(dimension).getEntity(id) instanceof com.goonercraft.entity.EllieEntity ellie) {
               // as when the player throws a horny potion at her: she dashes over, hugs, then opens her sex menu
               ellie.teleportTo(home.x + look.x * 2.0, home.y, home.z + look.z * 2.0);
               ellie.addEffect(new net.minecraft.world.effect.MobEffectInstance(com.goonercraft.potion.HornyPotion.HORNY_POTION, 200));
            }
         });
         case "goblin", "manglelie" -> this.specialClickTick = 1;
         default -> {
         }
      }
   }

   /// Binds the girl to the player as her master (Galath after the corruption arc), so her master menu opens.
   private void portBindToPlayer(Minecraft mc, Entity girl) {
      IntegratedServer server = mc.getSingleplayerServer();
      int id = girl.getId();
      String uuid = mc.player.getUUID().toString();
      net.minecraft.resources.ResourceKey<net.minecraft.world.level.Level> dimension = mc.level.dimension();
      server.execute(() -> {
         if (server.getLevel(dimension).getEntity(id) instanceof BaseGirlEntity bound) {
            bound.getEntityData().set(BaseGirlEntity.MASTER, uuid);
            bound.setDeltaMovement(Vec3.ZERO);
            if (bound instanceof GalathEntity galath) {
               // her ownership also lives in the saved data (the coin) - without it she "returns to the coin" at once
               com.goonercraft.save.GalathOwnersData.grantOwnership(server.getPlayerList().getPlayer(java.util.UUID.fromString(uuid)), galath);
               // and her Manglelie on her head, as a tamed Galath has her: the master menu then offers the threesome
               galath.canStartPussyLicking();
            }
            if (bound instanceof com.goonercraft.entity.AmalythEntity) {
               // her bed scenes need a bed within 8 blocks: one beside the player, head away from him
               net.minecraft.core.Direction facing = net.minecraft.core.Direction.fromYRot(bound.getYRot() + 90.0F);
               net.minecraft.core.BlockPos head = net.minecraft.core.BlockPos.containing(bound.position()).relative(facing.getClockWise(), 3);
               net.minecraft.world.level.block.state.BlockState bed = net.minecraft.world.level.block.Blocks.BED.purple().defaultBlockState()
                  .setValue(net.minecraft.world.level.block.BedBlock.FACING, facing);
               bound.level().setBlockAndUpdate(head.relative(facing.getOpposite()), bed);
               bound.level().setBlockAndUpdate(head, bed.setValue(net.minecraft.world.level.block.BedBlock.PART, net.minecraft.world.level.block.state.properties.BedPart.HEAD));
            }
         }
      });
   }

   /// MORNING case: as `onWake` does for a player who slept with her coin - anchored in front of him, bound to him,
   /// her morning blowjob scene started, his movement locked.
   private void portMorning(Minecraft mc, Entity girl) {
      IntegratedServer server = mc.getSingleplayerServer();
      java.util.UUID uuid = mc.player.getUUID();
      int id = girl.getId();
      net.minecraft.resources.ResourceKey<net.minecraft.world.level.Level> dimension = mc.level.dimension();
      server.execute(() -> {
         ServerPlayer player = server.getPlayerList().getPlayer(uuid);
         if (player != null && server.getLevel(dimension).getEntity(id) instanceof GalathEntity galath) {
            // `onWake` starts it on a freshly spawned Galath: no attack target, standing (not flying an attack run)
            galath.setTargetEntity(null);
            galath.setCurrentAction(Action.NULL);
            galath.setTargetPosition(galath.position());
            galath.setYawRotation(galath.getYRot());
            galath.setAnchored(true);
            galath.setInteractionPlayerUUID(uuid);
            galath.scenes().start("morning_blowjob");
            this.morningTrace = " mstart=" + galath.getCurrentAction();
            server.execute(() -> this.morningTrace += " m1=" + galath.getCurrentAction() + (galath.isRemoved() ? "(removed)" : ""));
            com.goonercraft.networking.PacketHandler.networkWrapper.sendTo(
               new com.goonercraft.networking.SetPlayerMovementPacket(false), player);
         }
      });
   }

   /// Whether the girl is back in her normal state after the scene: no action and not anchored - or, for the goblin
   /// queen, sitting anchored on her throne again.
   private boolean portResting(BaseGirlEntity girl, Action action) {
      if (this.current.path.length > 0 && this.current.path[0] == BREEDING_PATH) {
         return action == Action.SIT;
      }

      return action == Action.NULL && !girl.isAnchored();
   }

   /// BREEDING case: the spawned goblin is a queen on her throne ([#portSpawn]); she catches the player as when he steps
   /// into her throw zone, her guards are spawned by her.
   private void portBreeding(Minecraft mc, Entity girl) {
      IntegratedServer server = mc.getSingleplayerServer();
      java.util.UUID uuid = mc.player.getUUID();
      int id = girl.getId();
      net.minecraft.resources.ResourceKey<net.minecraft.world.level.Level> dimension = mc.level.dimension();
      server.execute(() -> {
         ServerPlayer player = server.getPlayerList().getPlayer(uuid);
         if (player != null && server.getLevel(dimension).getEntity(id) instanceof com.goonercraft.entity.GoblinEntity queen) {
            queen.startBreeding(player);
         }
      });
   }

   /// Puts the player right next to the girl (as if he walked up to her), facing her.
   private void portApproach(Minecraft mc, Entity girl) {
      IntegratedServer server = mc.getSingleplayerServer();
      java.util.UUID uuid = mc.player.getUUID();
      int id = girl.getId();
      net.minecraft.resources.ResourceKey<net.minecraft.world.level.Level> dimension = mc.level.dimension();
      server.execute(() -> {
         ServerPlayer player = server.getPlayerList().getPlayer(uuid);
         Entity target = server.getLevel(dimension).getEntity(id);
         if (player != null && target != null) {
            player.teleportTo(target.getX(), target.getY(), target.getZ());
         }
      });
   }

   /// Moves the player along a small circle around his start point (one lap per MOVE_TICKS), facing the girl.
   private void portWalkAround(Minecraft mc, int tick) {
      IntegratedServer server = mc.getSingleplayerServer();
      java.util.UUID uuid = mc.player.getUUID();
      double angle = 2.0 * Math.PI * tick / MOVE_TICKS;
      Vec3 home = this.home;
      server.execute(() -> {
         ServerPlayer player = server.getPlayerList().getPlayer(uuid);
         if (player != null) {
            player.teleportTo(home.x + Math.cos(angle) * 1.2, home.y, home.z + Math.sin(angle) * 1.2);
         }
      });
   }

   /// Some scenes need a bed near the girl: one 3 blocks to the player's right, foot first, along the view direction.
   private static void portPlaceBed(ServerLevel level, net.minecraft.core.BlockPos home, net.minecraft.core.Direction facing) {
      net.minecraft.core.BlockPos foot = home.relative(facing.getClockWise(), 3);
      net.minecraft.core.BlockPos head = foot.relative(facing);
      net.minecraft.world.level.block.state.BlockState bed = net.minecraft.world.level.block.Blocks.BED.pick(net.minecraft.world.item.DyeColor.RED).defaultBlockState()
         .setValue(net.minecraft.world.level.block.BedBlock.FACING, facing);
      level.setBlock(foot, bed.setValue(net.minecraft.world.level.block.BedBlock.PART, net.minecraft.world.level.block.state.properties.BedPart.FOOT), 3);
      level.setBlock(head, bed.setValue(net.minecraft.world.level.block.BedBlock.PART, net.minecraft.world.level.block.state.properties.BedPart.HEAD), 3);
      // the village woman's bed scenes need the spot at the bed's foot free (she stands there, then climbs on)
      net.minecraft.core.BlockPos step = foot.relative(facing.getOpposite());
      level.setBlock(step, net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(), 3);
      level.setBlock(step.above(), net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(), 3);
   }

   private void portRightClick(Minecraft mc, Entity girl) {
      LocalPlayer player = mc.player;
      portLookAt(player, girl);
      this.portEmptyHand(player);
      mc.gameMode.interact(player, girl, new EntityHitResult(girl, girl.getEyePosition()), InteractionHand.MAIN_HAND);
   }

   /// Turns the player's view to the girl's eyes.
   private static void portLookAt(LocalPlayer player, Entity girl) {
      Vec3 delta = girl.getEyePosition().subtract(player.getEyePosition());
      player.setYRot((float)(Math.toDegrees(Math.atan2(-delta.x, delta.z))));
      player.setXRot((float)(-Math.toDegrees(Math.atan2(delta.y, Math.sqrt(delta.x * delta.x + delta.z * delta.z)))));
   }

   /// Removes the case's girl and puts the player back into a free state, whatever the scene left behind.
   private void portCleanup(Minecraft mc) {
      if (mc.gui.screen() != null) {
         mc.gui.screen().onClose();
      }

      if (!HandlePlayerMovement.isSneakingState()) {
         HandlePlayerMovement.setMovementLock(true);
      }

      mc.options.keyShift.setDown(false);
      mc.options.setCameraType(CameraType.FIRST_PERSON);
      mc.setCameraEntity(mc.player);
      IntegratedServer server = mc.getSingleplayerServer();
      int id = this.girlId;
      LocalPlayer local = mc.player;
      server.execute(() -> {
         ServerPlayer player = server.getPlayerList().getPlayer(local.getUUID());
         if (player == null) {
            return;
         }

         Entity girl = player.level().getEntity(id);
         if (girl != null) {
            girl.discard();
         }

         if (girl instanceof GalathEntity galath) {
            com.goonercraft.save.GalathOwnersData.removeOwnerOf(player);
            if (galath.getMangleliePartner(true) != null) {
               galath.getMangleliePartner(true).discard();
            }
         }

         player.stopRiding();
         player.setNoGravity(false);
         player.noPhysics = false;
         player.teleportTo(this.home.x, this.home.y, this.home.z);
      });
   }

   /// The test player gets a stack of every item a girl's price asks for (character files), so paid scenes run in a
   /// fresh test world too (an empty inventory left the menu choice doing nothing: NO_SCENE).
   private static void portStockPayments() {
      IntegratedServer server = Minecraft.getInstance().getSingleplayerServer();
      server.execute(() -> {
         net.minecraft.server.level.ServerPlayer player = server.getPlayerList().getPlayers().get(0);
         java.util.Set<net.minecraft.world.item.Item> items = new java.util.LinkedHashSet<>();
         for (com.goonercraft.character.CharacterDefinition character : com.goonercraft.character.CharacterDefinitions.all()) {
            for (com.goonercraft.character.CharacterDefinition.Service service : character.services.values()) {
               if (!service.price().isEmpty()) {
                  items.add(service.price().getItem());
               }
            }
         }

         for (net.minecraft.world.item.Item item : items) {
            net.minecraft.world.item.ItemStack stack = new net.minecraft.world.item.ItemStack(item, item.getDefaultMaxStackSize());
            if (player.getInventory().countItem(item) < stack.getCount()) {
               player.getInventory().add(stack);
            }
         }
      });
   }

   private void portEmptyHand(LocalPlayer player) {
      if (!player.getMainHandItem().isEmpty()) {
         for (int slot = 0; slot < 9; slot++) {
            if (player.getInventory().getItem(slot).isEmpty()) {
               player.getInventory().setSelectedSlot(slot);
               return;
            }
         }

         // full hotbar (test world): empty the held slot, right-clicking with an item does something else
         IntegratedServer server = Minecraft.getInstance().getSingleplayerServer();
         server.execute(() -> server.getCommands().performPrefixedCommand(server.createCommandSourceStack(),
            "item replace entity @p weapon.mainhand with air"));
      }
   }

   /// While a close-up camera is on, the player himself is not drawn (he stands in her during a scene; the stand-in in
   /// her model is him).
   @SubscribeEvent
   public void onRenderPlayer(net.neoforged.neoforge.client.event.RenderPlayerEvent.Pre<?> event) {
      Minecraft mc = Minecraft.getInstance();
      if (this.closeUpCamera != null && mc.player != null && event.getRenderState().id == mc.player.getId()) {
         event.setCanceled(true);
         this.closeUpPlayerHidden++;
      }
   }

   /// Penetration scenes: a close-up from her side at a bone of her model (the first of these names she has: the root of
   /// his dick - the condom on it -, or her hole), through a client-only camera entity ([#portCloseUpOff] ends it).
   private void portCloseUp(Minecraft mc, BaseGirlEntity girl, String... bones) {
      if (girl.getAnimationProcessor() == null) {
         return;
      }

      Vec3 offset = Vec3.ZERO;
      for (String bone : bones) {
         if (girl.getAnimationProcessor().getBone(bone) != null) {
            offset = girl.getCachedBoneOffset(bone);
            break;
         }
      }

      if (Vec3.ZERO.equals(offset)) {
         return;
      }

      // between that bone and her hole: the whole dick; after the scene halfway from her hole to the ground
      Vec3 hole = girl.getCachedBoneOffset("vagina");
      Vec3 target = this.afterShot ? girl.position().add(offset.x, offset.y * 0.5, offset.z)
         : girl.position().add(Vec3.ZERO.equals(hole) ? offset : offset.add(hole).scale(0.5));
      this.log(String.format(Locale.ROOT, "closeup girl=%s yaw=%.0f player=%s bone=%s head=%s vagina=%s shaft=%s", girl.position(),
         girl.getYawRotation(), mc.player.position(), offset, girl.getCachedBoneOffset("head"), girl.getCachedBoneOffset("vagina"),
         girl.getCachedBoneOffset("shaft")));
      // from her right side, a little below (under his arm)
      float yaw = girl.getYawRotation();
      double side = Math.toRadians(yaw + 90.0);
      double distance = this.afterShot ? 1.6 : 0.9;
      Vec3 eye = target.add(-Math.sin(side) * distance, this.afterShot ? 0.1 : -0.18, Math.cos(side) * distance);
      Vec3 look = target.subtract(eye);
      float camYaw = (float)Math.toDegrees(Math.atan2(-look.x, look.z));
      float camPitch = (float)-Math.toDegrees(Math.atan2(look.y, Math.sqrt(look.x * look.x + look.z * look.z)));
      // a client-only copy of the player (same eye height; anchored girls are drawn relative to the camera's entity)
      net.minecraft.client.player.RemotePlayer camera = new net.minecraft.client.player.RemotePlayer(mc.level, mc.player.getGameProfile());
      camera.snapTo(eye.x, eye.y - camera.getEyeHeight(), eye.z, camYaw, camPitch);
      camera.setYHeadRot(camYaw);
      camera.yHeadRotO = camYaw;
      mc.setCameraEntity(camera);
      mc.options.setCameraType(CameraType.FIRST_PERSON);
      if (!mc.gui.hud.isHidden()) {
         mc.gui.hud.toggle();
      }

      this.closeUpCamera = camera;
   }

   private void portCloseUpOff(Minecraft mc) {
      com.goonercraft.client.renderer.GirlRenderer.TEST_HIDDEN_BONES.clear();
      com.goonercraft.client.renderer.GirlRenderer.TEST_BARE_BONES.clear();
      if (this.closeUpCamera == null) {
         return;
      }

      mc.setCameraEntity(mc.player);
      if (mc.gui.hud.isHidden()) {
         mc.gui.hud.toggle();
      }

      this.closeUpCamera = null;
   }

   private void log(String message) {
      Main.LOGGER.info(TAG + " " + message);
   }

   private void say(String message) {
      Minecraft mc = Minecraft.getInstance();
      if (mc.player != null) {
         mc.player.sendSystemMessage(Component.literal("[porttest] " + message));
      }
   }

   /// Called for every girl render-state extraction (every frame); only the girl of the running case is measured.
   public static void portRenderYaw(BaseGirlEntity girl, float bodyRot, float headRelative) {
      if (girl.getId() != watchedId) {
         return;
      }

      // frame-to-frame jumps of the head angle (a steady look changes it slowly)
      if (!Float.isNaN(lastHeadRelative) && Math.abs(net.minecraft.util.Mth.wrapDegrees(headRelative - lastHeadRelative)) > 10.0F) {
         headJitter++;
      }

      lastHeadRelative = headRelative;
      // head yaw relative to the body as drawn (vanilla keeps it within ~75 degrees)
      float twist = Math.abs(headRelative);
      if (twist > maxHeadTwist) {
         maxHeadTwist = twist;
      }

      if (twist > 100.0F && firstHeadTwist == null) {
         firstHeadTwist = String.format(Locale.ROOT, "%.0f@%s/anchored=%b/t%d", headRelative, girl.getCurrentAction(), girl.isAnchored(), girl.tickCount);
      }


      if (!Float.isNaN(lastRenderBody)) {
         float turn = Math.abs(net.minecraft.util.Mth.wrapDegrees(bodyRot - lastRenderBody));
         maxRenderTurn = Math.max(maxRenderTurn, turn);
         if (turn > 30.0F) {
            fastRenderTurns++;
            if (firstFastRenderTurn == null) {
               firstFastRenderTurn = String.format(Locale.ROOT, "%.0f->%.0f@%s/t%d", lastRenderBody, bodyRot, girl.getCurrentAction(), girl.tickCount);
            }
         }
      }

      lastRenderBody = bodyRot;
   }

   private static String portScreenName(Screen screen) {
      return screen == null ? "none" : screen.getClass().getSimpleName();
   }

   private static String portOneLine(Throwable exception) {
      StackTraceElement top = exception.getStackTrace().length > 0 ? exception.getStackTrace()[0] : null;
      return (exception.getClass().getSimpleName() + ": " + exception.getMessage() + (top == null ? "" : " at " + top)).replace('\n', ' ');
   }

   /// Copies every WARN/ERROR log event (except this harness' own output) into [#LOGGED] for the running case.
   private static void portInstallTap() {
      if (tap != null) {
         return;
      }

      LoggerContext context = (LoggerContext)LogManager.getContext(false);
      tap = new PortErrorTap();
      tap.start();
      context.getConfiguration().getRootLogger().addAppender(tap, Level.INFO, null);
      context.updateLoggers();
   }

   private static final class PortErrorTap extends AbstractAppender {
      PortErrorTap() {
         super("PortSceneTestTap", null, null, true, Property.EMPTY_ARRAY);
      }

      @Override
      public void append(LogEvent event) {
         String message = event.getMessage().getFormattedMessage();
         if (!event.getLevel().isMoreSpecificThan(Level.WARN)) {
            // chat lines are logged as "[CHAT] ..." (the harness' own chat starts with [porttest])
            if (message.startsWith("[CHAT]") && !message.contains("[porttest]") && CHAT.size() < 10) {
               CHAT.add(message.substring(6).trim().replace("\n", " "));
            }

            return;
         }

         if (LOGGED.size() > 50) {
            return;
         }

         String text = event.getLevel() + " " + event.getLoggerName() + ": " + event.getMessage().getFormattedMessage();
         if (event.getThrown() != null) {
            text += " / " + portOneLine(event.getThrown());
         }

         LOGGED.add(text.replace('\n', ' ').substring(0, Math.min(300, text.length())));
      }
   }
}
