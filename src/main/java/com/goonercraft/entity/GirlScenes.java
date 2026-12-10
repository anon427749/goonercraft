package com.goonercraft.entity;

import com.goonercraft.client.entity.PortFamiliesDClient;
import com.goonercraft.Main;
import com.goonercraft.character.CharacterDefinition;
import com.goonercraft.character.CharacterDefinitions;
import com.goonercraft.client.gui.SceneFadeOverlay;
import com.goonercraft.client.gui.HornyMeterHud;
import com.goonercraft.entity.anim.GirlAnimationController;
import com.goonercraft.entity.anim.PortAnimationEvent;
import com.goonercraft.networking.PacketHandler;
import com.goonercraft.networking.SetPlayerForGirlPacket;
import com.goonercraft.progress.PlayerProgress;
import com.goonercraft.scene.SceneDefinition;
import com.goonercraft.scene.SceneDefinitions;
import com.goonercraft.scene.ServerScenes;
import com.goonercraft.client.util.HandlePlayerMovement;
import com.goonercraft.util.Reference;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.world.entity.player.Player;

/// The scene-file engine of one girl ([BaseGirlEntity#scenes()]): plays the steps of her scene files
/// (`data/<ns>/scenes/<her entity id>/*.json`, [SceneDefinition]) and runs their markers. Every girl can use it - the
/// data-only girls ([DataSceneGirlEntity]) for everything, the 1.12 girls for their scenes while their own code keeps
/// what comes before (menu, payment, undressing, walking to a bed).
///
/// The running scene is the one with a step shown as her current [Action] (so every step of all her scenes needs its
/// own action - the scene check reports clashes); [DataSceneGirlEntity] names it explicitly.
///
/// Her code calls: [#animate] in the `action` controller, [#onMarker] first in her marker listener, [#shiftAction] /
/// [#finishAction] from `getNextAction` / `getCumAction`, [#blocks] from `setCurrentAction`.
///
/// Who advances the steps: with server scenes on ([ServerScenes], the default) her server side runs a [SceneClock]
/// ([#serverTick]) whose markers make the state changes ([#onServerMarker]); the clients' markers ([#onMarker]) only
/// play the cosmetic effects, their keys are requests ([#request] -> [#onInput]) and the end comes from the server
/// ([#onServerEnd]). Off: every client that draws her advances them from its own markers, as in 1.12.
public final class GirlScenes {
   private final BaseGirlEntity girl;
   /// CLIENT: the face set by the last `face:` marker (null = her normal eyes), the `say:` lines already shown this
   /// scene (each once), and the step in which Space restarted the loop (its `jump_animation` plays).
   String face;
   final Set<String> said = new HashSet<>();
   private Action jumpedIn;
   /// CLIENT: the running step's variant (`variants`, changed by `reroll`).
   private int variant;
   /// CLIENT: the running step and the one before (for `intro_from`), and whether its `intro` has played out.
   private Action stepAction;
   private String stepName;
   private String previousStep;
   private boolean introDone = true;
   /// The finish key was pressed in a `finish_wait` step (`if_finishing` markers move on); until the scene ends. Kept
   /// on both sides: the server's for its markers ([SceneClock]), the client's for the cosmetic ones.
   boolean finishing;
   /// SERVER, server scenes: her step clock (made on first use).
   private SceneClock clock;
   /// CLIENT, server scenes: the loop restarts seen ([#followServer]), the "faster" state last sent, the last key request (repeats of the same request are spaced out).
   private int restartsSeen = -1;
   private boolean sentFast;
   private String lastRequest;
   private int lastRequestTick;
   /// CLIENT: the server ended her scene and this client tidies up ([#onServerEnd]): nothing is sent back meanwhile.
   static boolean localOnly;

   GirlScenes(BaseGirlEntity girl) {
      this.girl = girl;
   }

   /// Her scene files.
   public List<SceneDefinition> all() {
      return SceneDefinitions.forGirl(this.girl.sceneFolder());
   }

   /// Her scene file named `name` (`blowjob` for `<ns>:jenny/blowjob`), or null.
   public SceneDefinition named(String name) {
      for (SceneDefinition scene : this.all()) {
         if (scene.id.getPath().equals(this.girl.sceneFolder() + "/" + name)) {
            return scene;
         }
      }

      return null;
   }

   /// The file name of a scene (`blowjob`).
   public static String name(SceneDefinition scene) {
      return scene.id.getPath().substring(scene.girl.length() + 1);
   }

   /// Her scene with this menu entry (lang key), or null.
   public SceneDefinition byMenu(String menu) {
      for (SceneDefinition scene : this.all()) {
         if (menu.equals(scene.menu)) {
            return scene;
         }
      }

      return null;
   }

   /// Her character file (`data/<ns>/characters/<her entity id>.json`), or null.
   public CharacterDefinition character() {
      return CharacterDefinitions.forGirl(this.girl.sceneFolder());
   }

   /// The price and unlock rules of one of her scenes; free and open without a character file.
   public CharacterDefinition.Service service(SceneDefinition scene) {
      CharacterDefinition character = this.character();
      return character == null ? CharacterDefinition.Service.FREE : character.service(scene.id.toString());
   }

   /// Her menu scenes this player may book (reputation / unlocks / master of the character file), in menu order.
   public List<SceneDefinition> bookable(Player player) {
      String form = com.goonercraft.potion.WardenForm.active(player) ? "warden" : null;   // a Warden gets his scenes only
      return this.all().stream().filter(scene -> scene.menu != null && java.util.Objects.equals(scene.form, form) && this.allowed(scene, player)).toList();
   }

   /// Dev checks only ([com.goonercraft.porttest.PortSceneTest]): every scene bookable without the progress
   /// that unlocks it (a fresh test world has none), so the scene suite covers them all. Master-only scenes stay so.
   public static boolean unlockAllForTests;

   /// Whether this player may book this scene of hers (character file `requires`).
   public boolean allowed(SceneDefinition scene, Player player) {
      CharacterDefinition.Service service = this.service(scene);
      return (unlockAllForTests || service.availableTo(PlayerProgress.of(player), this.girl.sceneFolder()))
         && (!service.needsMaster || player.getUUID().toString().equals(this.girl.getEntityData().get(BaseGirlEntity.MASTER)));
   }

   /// The running scene, or null.
   public SceneDefinition scene() {
      return this.girl.runningScene();
   }

   /// Her scene with a step shown as this action, or null.
   public SceneDefinition sceneOf(Action action) {
      if (action == null || action == Action.NULL) {
         return null;
      }

      for (SceneDefinition scene : this.all()) {
         if (scene.stepOf(action) != null) {
            return scene;
         }
      }

      return null;
   }

   /// The running step, or null.
   public SceneDefinition.Step step() {
      SceneDefinition scene = this.scene();
      return scene == null ? null : scene.stepOf(this.girl.getCurrentAction());
   }

   /// The `action` controller: plays the running step's animation. False if no scene step runs (her own code
   /// animates then).
   public boolean animate(PortAnimationEvent<?> event) {
      SceneDefinition.Step step = this.step();
      if (step == null) {
         this.face = null;
         this.said.clear();
         this.jumpedIn = null;
         this.variant = 0;
         this.stepAction = null;
         this.stepName = null;
         this.previousStep = null;
         this.introDone = true;
         this.finishing = false;
         this.restartsSeen = -1;
         return false;
      }

      boolean newStep = this.stepAction != step.action;
      if (newStep) {
         this.previousStep = this.stepName;
         this.stepName = step.name;
         this.stepAction = step.action;
         this.introDone = !introApplies(step, this.previousStep);
      }

      if (ServerScenes.serverDrives(this.girl)) {
         this.followServer(step, newStep);
      }

      if (!this.introDone) {
         GirlAnimationController.PortAnimation current = this.girl.actionController == null ? null : this.girl.actionController.getCurrentAnimation();
         if (current != null && current.animationName.equals(step.intro) && Action.isActionComplete(this.girl, event.getPartialTick())) {
            this.introDone = true;
         } else {
            this.girl.createAnimation(this.girl.sceneAnimation(step, step.intro), false, event);
            return true;
         }
      }

      if (this.jumpedIn != step.action) {
         this.jumpedIn = null;
      }

      String animation = step.variants.isEmpty() ? step.animation : step.variants.get(this.variant % step.variants.size());
      boolean jumped = this.jumpedIn != null && step.jumpAnimation != null;
      String playing = JoinScenes.animation(this.girl, this.girl.sceneAnimation(step, jumped ? step.jumpAnimation : animation));
      this.girl.createAnimation(playing, step.loop, event);
      // a step the server doesn't time (a pack's own animation) that plays once and names its `next`: the client that
      // runs her scene moves her on when it is over (else her solo stood at its start)
      if (!step.loop && step.next != null && !step.action.name().contains("WAIT") && !ServerScenes.serverDrives(this.girl)
            && this.girl.isControlledByLocalPlayer() && this.girl.actionController != null) {
         GirlAnimationController.PortAnimation current = this.girl.actionController.getCurrentAnimation();
         SceneDefinition scene = this.scene();
         SceneDefinition.Step then = scene == null ? null : scene.steps.get(step.next);
         if (then != null && current != null && current.animationName.equals(playing) && Action.isActionComplete(this.girl, event.getPartialTick())) {
            this.girl.setCurrentAction(then.action);
         }
      } else if (!step.loop && step.next == null && (step.exit || step.last) && !ServerScenes.serverDrives(this.girl)
            && this.girl.getInteractionPlayerUUID() == null && this.girl.isControlledByLocalPlayer() && this.girl.actionController != null) {
         GirlAnimationController.PortAnimation current = this.girl.actionController.getCurrentAnimation();
         if (current != null && current.animationName.equals(playing) && Action.isActionComplete(this.girl, event.getPartialTick())) {
            this.endAlone();   // her solo's last step is over
         }
      }

      return true;
   }

   private static boolean introApplies(SceneDefinition.Step step, String previous) {
      return step.introAfter(previous);
   }

   /// CLIENT, a step the server runs: play what its clock decided ([BaseGirlEntity#SCENE_CLOCK], `variant;jump pose
   /// step;restarts`): the variant, the jump animation, and the loop started over when the server restarted it.
   private void followServer(SceneDefinition.Step step, boolean newStep) {
      String state = this.girl.getEntityData().get(BaseGirlEntity.SCENE_CLOCK);
      String[] parts = state.split(";", -1);
      int restarts = this.restartsSeen;
      try {
         this.variant = parts.length > 0 && !parts[0].isEmpty() ? Integer.parseInt(parts[0]) : 0;
         this.jumpedIn = parts.length > 1 && step.action.name().equals(parts[1]) ? step.action : null;
         restarts = parts.length > 2 ? Integer.parseInt(parts[2]) : 0;
      } catch (NumberFormatException ignored) {
      }

      if (!newStep && this.restartsSeen >= 0 && restarts != this.restartsSeen) {
         this.girl.resetAnimationControllerTicks();   // the server's loop started over: this one too (no packet back)
      }

      this.restartsSeen = restarts;
   }

   /// CLIENT: whether the running step still plays its `intro` (renderers fade effects in/out over it).
   public boolean playingIntro() {
      SceneDefinition.Step step = this.step();
      return step != null && step.action == this.stepAction && !this.introDone;
   }

   /// CLIENT: whether the running step is a fast loop (the edging meter fills faster): its name says `fast`, or it was
   /// reached through the `shift` of a step that can finish (a waiting loop's `shift` only starts the real one).
   public boolean fastStep() {
      SceneDefinition.Step step = this.step();
      if (step == null || !step.loop) {
         return false;
      }

      if (step.name.contains("fast")) {
         return true;
      }

      SceneDefinition.Step previous = step.name.equals(this.stepName) && this.previousStep != null ? this.scene().steps.get(this.previousStep) : null;
      return previous != null && previous.finish != null && step.name.equals(previous.shift);
   }

   /// CLIENT: whether the finish key was pressed during this scene's `finish_wait` steps.
   public boolean finishing() {
      return this.finishing;
   }

   /// Starts her scene file `name` (its first step). False (and a log line) if she has no such file.
   public boolean start(String name) {
      SceneDefinition scene = this.named(name);
      if (scene == null) {
         Main.LOGGER.warn("{}: no scene file '{}'", this.girl.sceneFolder(), name);
         return false;
      }

      this.girl.setSceneVariant(scene.base == null ? "" : scene.id.toString());
      this.girl.wearSceneSkin(scene.skin);
      if (this.girl instanceof DataSceneGirlEntity data) {
         data.beginScene(scene);   // her scene named (her steps and animations come from it), undressed if it says so
         return true;
      }

      if (scene.undress) {
         this.girl.getEntityData().set(BaseGirlEntity.OUTFIT_INDEX, 0);   // naked (her solo)
      }

      this.girl.setCurrentAction(scene.startStep().action);
      return true;
   }

   /// The scene her code should walk and set up for: `base` of a variant scene (a community pack), else the name itself.
   public String baseName(String name) {
      SceneDefinition scene = name == null || name.isEmpty() ? null : this.named(name);
      return scene != null && scene.base != null ? scene.base : name;
   }

   /// The test harness's pick (`/porttest only=<text>`): [#pick] takes the scene whose name contains it, if any.
   public static volatile String preferred;

   /// For a girl without a scene menu (the bee, the slime): this scene or one of its community pack variants, at random.
   public String pick(String base) {
      List<String> names = new java.util.ArrayList<>();
      for (SceneDefinition scene : this.all()) {
         String name = name(scene);
         if (name.equals(base) || base.equals(scene.base)) {
            names.add(name);
         }
      }

      String wanted = preferred;
      for (String name : names) {
         if (wanted != null && name.contains(wanted)) {
            return name;
         }
      }

      return names.isEmpty() ? base : names.get(this.girl.getRandom().nextInt(names.size()));
   }

   /// Once on a scene's last step, a late Shift / loop marker must not drop her back into a loop.
   public boolean blocks(Action next) {
      SceneDefinition.Step step = this.step();
      if (step == null || !step.last) {
         return false;
      }

      SceneDefinition.Step target = this.scene().stepOf(next);
      return target != null && target.loop;
   }

   /// Where Shift leads from this action, or null.
   public Action shiftAction(Action action) {
      SceneDefinition scene = this.sceneOf(action);
      SceneDefinition.Step step = scene == null ? null : scene.stepOf(action);
      return step == null || step.shift == null ? null : scene.steps.get(step.shift).action;
   }

   /// Where the finish key leads from this action, or null. In a `finish_wait` step the key only marks the scene as
   /// finishing (null: no jump; an `if_finishing` marker moves on).
   public Action finishAction(Action action) {
      SceneDefinition scene = this.sceneOf(action);
      SceneDefinition.Step step = scene == null ? null : scene.stepOf(action);
      if (step != null && step.finishWait) {
         this.finishing = true;
         return null;
      }

      return step == null || step.finish == null ? null : scene.steps.get(step.finish).action;
   }

   /// Where right click leads from this action (`use`), or null.
   public Action useAction(Action action) {
      SceneDefinition scene = this.sceneOf(action);
      SceneDefinition.Step step = scene == null ? null : scene.stepOf(action);
      return step == null || step.use == null ? null : scene.steps.get(step.use).action;
   }

   /// The step her own code moves on to (`next`) from this action, or null.
   public Action nextAction(Action action) {
      SceneDefinition scene = this.sceneOf(action);
      SceneDefinition.Step step = scene == null ? null : scene.stepOf(action);
      return step == null || step.next == null ? null : scene.steps.get(step.next).action;
   }

   /// CLIENT: a marker of one of her animations. True if the running scene handled it; false leaves it to her code.
   /// In a step the server runs ([ServerScenes#serverDrives]) only the cosmetic effects play here; the server's clock
   /// makes the state changes ([#onServerMarker]).
   public boolean onMarker(String raw) {
      SceneDefinition scene = this.scene();
      if (scene == null) {
         return false;
      }

      String marker = scene.stripPrefix(raw);
      if (marker.startsWith("face:")) {
         this.face = marker.substring(5);
         return true;
      }

      if (marker.startsWith("say:")) {
         this.say(scene, marker.substring(4));
         return true;
      }

      List<SceneDefinition.Effect> effects = scene.effectsOf(raw);
      boolean server = ServerScenes.serverDrives(this.girl);
      for (SceneDefinition.Effect effect : effects) {
         this.apply(scene, effect, server);
      }

      return !effects.isEmpty();
   }

   /// One effect on this client. `server`: the server runs the step, so the state parts (`goto`, `end`,
   /// `await_partner`, `partner_goto`, `reroll`, the jump pose) are its business, not this client's.
   private void apply(SceneDefinition scene, SceneDefinition.Effect effect, boolean server) {
      if (effect.chance < 1.0F && Reference.RANDOM.nextFloat() >= effect.chance) {
         return;
      }

      if (effect.inStep != null) {
         SceneDefinition.Step step = scene.stepOf(this.girl.getCurrentAction());
         if (step == null || !step.name.equals(effect.inStep)) {
            return;
         }
      }

      boolean partner = this.girl.isControlledByLocalPlayer();
      boolean jumping = HandlePlayerMovement.isJumping || BaseGirlEntity.BOT_FAST.test(this.girl);
      if (effect.partnerOnly && !partner || effect.unlessJumping && jumping
         || effect.ifJumping && !jumping
         || effect.ifFinishing && !this.finishing || effect.unlessFinishing && this.finishing) {
         return;
      }

      if (effect.sound != null) {
         SoundEvent sound = SceneDefinitions.sound(effect.sound);
         if (sound != null) {
            this.girl.playSoundAtVolume(sound, effect.volume);
         }

         // a thrust while his edge meter is in the red: a small shake of his view, the thrust feels harder
         if (partner && effect.sound.contains("pounding") && com.goonercraft.client.gui.EdgeMeter.inRed()) {
            com.goonercraft.client.renderer.BossFxRenderer.kick(0.09F + 0.05F * Math.min(1.0F, com.goonercraft.client.gui.EdgeMeter.redTicks() / 100.0F), 5);
         }
      }

      if (effect.face != null) {
         this.face = effect.face;
      }

      if (effect.say != null) {
         this.say(scene, effect.say);
      }

      if (effect.playerSay != null && partner) {
         this.girl.broadcastChatAround("<" + PortFamiliesDClient.localPlayerName() + "> " + PortFamiliesDClient.format(scene.dialogue + effect.playerSay), true);
      }

      if (effect.cameraToGirl) {
         this.girl.cameraYaw = this.girl.getYRot();
      } else if (effect.cameraBehindGirl) {
         this.girl.cameraYaw = this.girl.getYRot() + 180.0F;
      }

      if (partner) {
         if (effect.resetMeter) {
            HornyMeterHud.resetHornyMeter();
         }

         if (effect.hideMeter) {
            HornyMeterHud.hideHornyMeter();
         }

         if (effect.showMeter && !HornyMeterHud.isVisible) {
            HornyMeterHud.showHornyMeter();
         }

         if (effect.horny != 0.0) {
            HornyMeterHud.addToHornyMeter(effect.horny);
         }

         if (effect.placePartner != null) {
            double[] p = effect.placePartner;
            this.girl.positionPlayerRelative(p[0], p[1], p[2], (float)p[3], (float)p[4]);
         }

         if (effect.restartIfJumping && jumping && !server) {
            this.girl.resetAnimationControllerOffset();
            this.jumpedIn = this.girl.getCurrentAction();
         }

         if (effect.jumpPose && jumping && !server) {
            this.jumpedIn = this.girl.getCurrentAction();
         }

         if (effect.blackScreen) {
            SceneFadeOverlay.enableInteraction();
         }
      } else if (effect.horny != 0.0 && this.girl.level().isClientSide() && com.goonercraft.client.JoinClient.joined() == this.girl) {
         HornyMeterHud.addToHornyMeter(effect.horny);   // her joiner's meter fills on the same thrusts
      } else if (BaseGirlEntity.LOCAL_OWNER.test(this.girl)) {   // the player who is her sees her partner's meter too
         if (effect.resetMeter) {
            HornyMeterHud.resetHornyMeter();
         }

         if (effect.hideMeter) {
            HornyMeterHud.hideHornyMeter();
         }

         if (effect.showMeter && !HornyMeterHud.isVisible) {
            HornyMeterHud.showHornyMeter();
         }

         if (effect.horny != 0.0) {
            HornyMeterHud.addToHornyMeter(effect.horny);
         }
      }

      if (effect.awaitPartner && !server) {
         // 1.12 behaviour: the client that sees her ready offers its player as the partner; never the player who is her
         // (Gender Fluid): his client offers the Steve bot when he's her partner, else nobody (her partner's client does)
         java.util.UUID offer = PortFamiliesDClient.localPlayerId();
         if (offer != null && offer.equals(this.girl.playerOwner())) {
            offer = BaseGirlEntity.BOT_SCENE.test(this.girl) ? this.girl.getInteractionPlayerUUID() : null;
         }

         if (offer != null) {
            PacketHandler.networkWrapper.sendToServer(new SetPlayerForGirlPacket(this.girl.getGirlId(), offer));
         }
      }

      if (effect.reroll && !server) {
         SceneDefinition.Step step = scene.stepOf(this.girl.getCurrentAction());
         if (step != null && step.variants.size() > 1) {
            int old = this.variant % step.variants.size();
            do {
               this.variant = Reference.RANDOM.nextInt(step.variants.size());
            } while (this.variant == old);
         }
      }

      if (effect.hook != null) {
         if ("solo_squirt".equals(effect.hook)) {   // any girl's solo finish: she squirts, or cums from her dick (Elliot) (only looks)
            if (this.girl.dickBones() != null) {
               com.goonercraft.client.fluid.GirlCum.ontoSelf(this.girl, 3, 0.16);   // up and onto his belly
            } else {
               com.goonercraft.client.fluid.GirlCum.squirt(this.girl);
            }
         } else {
            this.girl.onSceneHook(effect.hook);   // (her code checks clientRunsScene() before changing state)
         }
      }

      if (effect.gotoStep != null && !server) {
         this.girl.setCurrentAction(scene.steps.get(effect.gotoStep).action);
      }

      if (effect.partnerGoto != null && !server) {
         this.partnerGoto(effect.partnerGoto, false);
      }

      if (effect.end && partner && !server) {   // (server: it ends the scene and tells this client, onServerEnd)
         HornyMeterHud.resetHornyMeter();
         this.girl.resetCameraAndPhysics();
      }

      if (!effect.oneOf.isEmpty()) {
         float total = 0.0F;
         for (SceneDefinition.Effect choice : effect.oneOf) {
            total += choice.weight;
         }

         float pick = Reference.RANDOM.nextFloat() * total;
         for (SceneDefinition.Effect choice : effect.oneOf) {
            pick -= choice.weight;
            if (pick < 0.0F) {
               this.apply(scene, choice, server);
               break;
            }
         }
      }
   }

   /// `partner_goto`: her scene partner goes to `<scene>/<step>` of her own scene files (`server`: the server side girls).
   private void partnerGoto(String target, boolean server) {
      BaseGirlEntity other = this.girl.scenePartner(server);
      if (other == null) {
         return;
      }

      int slash = target.indexOf('/');
      SceneDefinition scene = other.scenes().named(target.substring(0, slash));
      SceneDefinition.Step step = scene == null ? null : scene.steps.get(target.substring(slash + 1));
      if (step == null) {
         Main.LOGGER.warn("{}: partner_goto {} - {} has no such scene step", this.girl.sceneFolder(), target, other.sceneFolder());
         return;
      }

      other.setCurrentAction(step.action);
   }

   // ============================================================ server scenes (ServerScenes): the server's side

   /// SERVER: her step clock ticks (from her entity tick), while server scenes are on.
   void serverTick() {
      if (ServerScenes.ENABLED) {
         this.clock().tick();
      }
   }

   private SceneClock clock() {
      if (this.clock == null) {
         this.clock = new SceneClock(this.girl, this);
      }

      return this.clock;
   }

   /// SERVER: her clock passed a marker of her running step: its state effects, once (the clients play the rest).
   void onServerMarker(String raw) {
      SceneDefinition scene = this.scene();
      if (scene == null) {
         return;
      }

      String marker = scene.stripPrefix(raw);
      if (marker.startsWith("face:") || marker.startsWith("say:")) {
         return;
      }

      for (SceneDefinition.Effect effect : scene.effectsOf(raw)) {
         this.applyOnServer(scene, effect);
      }
   }

   /// Whether an effect changes shared state (and so runs on the server when it runs the step).
   static boolean changesState(SceneDefinition.Effect effect) {
      if (effect.gotoStep != null || effect.end || effect.awaitPartner || effect.partnerGoto != null || effect.reroll || effect.hook != null
         || effect.restartIfJumping || effect.jumpPose) {
         return true;
      }

      return changesStateIn(effect.oneOf);
   }

   private static boolean changesStateIn(List<SceneDefinition.Effect> effects) {
      for (SceneDefinition.Effect effect : effects) {
         if (changesState(effect)) {
            return true;
         }
      }

      return false;
   }

   /// The state part of one effect, with the same conditions as on the partner's client: `partner_only` = she has a
   /// partner; jumping = her partner holds "faster" ([SceneClock#fastHeld]); `if_finishing` from the finish key he
   /// sent ([#onInput]). Order as on the client: jump pose, partner, reroll, hook, goto, partner_goto, end.
   private void applyOnServer(SceneDefinition scene, SceneDefinition.Effect effect) {
      if (!changesState(effect) || effect.chance < 1.0F && Reference.RANDOM.nextFloat() >= effect.chance) {
         return;
      }

      SceneDefinition.Step step = scene.stepOf(this.girl.getCurrentAction());
      if (step == null || effect.inStep != null && !step.name.equals(effect.inStep)) {
         return;
      }

      boolean partner = this.girl.interactionPlayer() != null;
      boolean jumping = partner && this.clock().fastHeld;
      if (effect.partnerOnly && !partner || effect.unlessJumping && jumping || effect.ifJumping && !jumping
         || effect.ifFinishing && !this.finishing || effect.unlessFinishing && this.finishing) {
         return;
      }

      if (jumping && (effect.restartIfJumping || effect.jumpPose)) {
         this.clock().jump(step, effect.restartIfJumping);
      }

      if (effect.awaitPartner) {
         this.awaitPartnerOnServer();
      }

      if (effect.reroll) {
         this.clock().reroll(step);
      }

      if (effect.hook != null) {
         this.girl.onServerSceneHook(effect.hook);
      }

      if (effect.gotoStep != null) {
         this.girl.setCurrentAction(scene.steps.get(effect.gotoStep).action);
      }

      if (effect.partnerGoto != null) {
         this.partnerGoto(effect.partnerGoto, true);
      }

      if (effect.end && partner) {
         this.girl.endSceneOnServer();
      }

      if (changesStateIn(effect.oneOf)) {   // (no scene file has state inside one_of yet; the server picks for it alone)
         float total = 0.0F;
         for (SceneDefinition.Effect choice : effect.oneOf) {
            total += choice.weight;
         }

         float pick = Reference.RANDOM.nextFloat() * total;
         for (SceneDefinition.Effect choice : effect.oneOf) {
            pick -= choice.weight;
            if (pick < 0.0F) {
               this.applyOnServer(scene, choice);
               break;
            }
         }
      }
   }

   /// SERVER, `await_partner`: she lies ready; the server picks her partner (the clients used to offer themselves, the
   /// first one won): the partner she has, else the last one she had (her code cleared him for a walk, e.g. Jenny to
   /// her bed; the Gender Fluid test bot too), else the nearest player within 32 blocks. Never the player who is her.
   void awaitPartnerOnServer() {
      java.util.UUID owner = this.girl.playerOwner();
      Player pick = this.eligible(this.girl.getInteractionPlayerUUID(), owner);
      if (pick == null) {
         pick = this.eligible(this.girl.lastPartner, owner);
      }

      if (pick == null) {
         double best = 32.0 * 32.0;
         for (Player player : this.girl.level().players()) {
            double distance = player.distanceToSqr(this.girl);
            if (distance < best && !player.isSpectator() && !player.getUUID().equals(owner)) {
               best = distance;
               pick = player;
            }
         }
      }

      if (pick != null) {
         com.goonercraft.networking.SetPlayerForGirlPacket.Handler.assign(this.girl, pick.getUUID());
      }
   }

   private Player eligible(java.util.UUID id, java.util.UUID owner) {
      Player player = id == null || id.equals(owner) ? null : this.girl.level().getPlayerByUUID(id);
      return player != null && player.distanceToSqr(this.girl) < 32.0 * 32.0 ? player : null;
   }

   /// SERVER: a key of her partner ([com.goonercraft.networking.SceneControlPacket]): only from whoever steers her
   /// ([ServerScenes#steers]), only for the step he saw (`from`), only what the step allows (its `shift` / `finish` /
   /// `use`: the scene file's rules, not her Java `getNextAction`, whose camera moves are his client's).
   public void onInput(Player sender, int kind, String from, boolean flag) {
      if (!ServerScenes.steers(this.girl, sender)) {
         return;
      }

      SceneDefinition.Step step = this.step();
      if (kind == ServerScenes.FAST) {
         this.clock().fastHeld = flag && step != null;
         return;
      }

      if (step == null || !ServerScenes.serverDrives(this.girl) || !step.action.name().equals(from)) {
         return;   // no step the server runs, or an old request (the step has moved on since)
      }

      Action next = switch (kind) {
         case ServerScenes.SHIFT -> this.shiftAction(step.action);
         case ServerScenes.FINISH -> this.finishAction(step.action);
         case ServerScenes.USE -> this.useAction(step.action);
         default -> null;
      };
      if (next != null) {
         this.girl.setCurrentAction(next);
      }
   }

   /// SERVER: the goblin's `restart_loop` hook: her loop starts over now, on every client too.
   void restartLoop() {
      if (ServerScenes.serverDrives(this.girl)) {
         this.clock().restartLoop();
         this.clock().sync();
      }
   }

   // ============================================================ server scenes: the client's side

   /// CLIENT: ask the server for a key's step change (Shift, finish, right click) from the step this client shows.
   /// The same request again only every few ticks (Shift and finish repeat each tick while held).
   void request(int kind, Action from) {
      String request = kind + ":" + from;
      int now = this.girl.tickCount;
      if (request.equals(this.lastRequest) && now >= this.lastRequestTick && now - this.lastRequestTick < 5) {
         return;
      }

      this.lastRequest = request;
      this.lastRequestTick = now;
      PacketHandler.networkWrapper.sendToServer(new com.goonercraft.networking.SceneControlPacket(kind, this.girl.getGirlId(), from.name(), false));
   }

   /// CLIENT, each tick: whether her partner holds "faster" (Shift; the bot's for the player who is her) goes to the
   /// server when it changes, while the server runs her step and this client steers her.
   void clientTick() {
      boolean steering = ServerScenes.serverDrives(this.girl) && this.girl.isControlledByLocalPlayer();
      boolean held = steering && (HandlePlayerMovement.isJumping || BaseGirlEntity.BOT_FAST.test(this.girl));
      if (held != this.sentFast) {
         this.sentFast = held;
         PacketHandler.networkWrapper.sendToServer(new com.goonercraft.networking.SceneControlPacket(ServerScenes.FAST, this.girl.getGirlId(), "", held));
      }
   }

   /// A scene with nobody in it (her solo) played its last step: back to herself (no partner to free, no reset packet
   /// from one). SERVER, or the client that runs her scene when the server doesn't time it.
   void endAlone() {
      this.girl.setCurrentAction(Action.NULL);
      if (!this.girl.level().isClientSide()) {
         this.girl.getEntityData().set(BaseGirlEntity.IS_ANCHORED, false);
      }
   }

   /// CLIENT: the server ended her scene ([BaseGirlEntity#endSceneOnServer]): this client's leftovers of the old `end`
   /// (meter, camera, the girl's own reset code), without sending anything back.
   public void onServerEnd() {
      localOnly = true;
      try {
         HornyMeterHud.resetHornyMeter();
         this.girl.resetCameraAndPhysics();
      } finally {
         localOnly = false;
      }
   }

   /// A line of hers, once per scene: from the partner's client to everyone around; with no partner yet (she is
   /// still getting ready) only on this client.
   void say(SceneDefinition scene, String key) {
      if (!this.said.add(key)) {
         return;
      }

      net.minecraft.world.entity.player.Player local = com.goonercraft.client.entity.PortEntityClient.localPlayer();
      String line = PortFamiliesDClient.variant((scene == null ? "" : scene.dialogue) + key,
         local != null && com.goonercraft.progress.Bond.level(local, this.girl) >= 3);
      line = line.replace("{player}", PortFamiliesDClient.localPlayerName());
      if (this.girl.isControlledByLocalPlayer()) {
         this.girl.sendGirlChatMessage(line);
      } else if (this.girl.getInteractionPlayerUUID() == null && this.girl.isLocalPlayerNearby()) {
         this.girl.sendChatMessage(line);
      }
   }
}
