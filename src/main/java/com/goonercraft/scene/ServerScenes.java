package com.goonercraft.scene;

import com.goonercraft.Main;
import com.goonercraft.entity.BaseGirlEntity;
import java.util.Set;
import java.util.UUID;
import net.minecraft.world.entity.player.Player;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.fml.event.config.ModConfigEvent;

/// Who advances scene steps (RESTRUCTURE phase 6).
///
/// On ([#ENABLED], the default): the server runs each girl's step clock (`entity/SceneClock`) from the animation
/// lengths and marker times ([AnimationTimeline]) and makes every state change of a step itself (`goto`, `end`,
/// `await_partner`, `partner_goto`, `reroll`, the jump pose, `hook`s that change state); clients keep playing the
/// animations and fire the cosmetic effects from their own keyframes (sounds, faces, lines, camera, meter, black
/// screen). Shift / finish / right click become requests the server checks ([com.goonercraft.networking.SceneControlPacket]).
///
/// Off (`-Dgoonercraft.clientScenes=true`, or `clientScenes = true` in `config/goonercraft-local.toml`,
/// [com.goonercraft.LocalConfig#CLIENT_SCENES]): the old
/// way, every client that draws her advances her steps from its keyframes and the server takes its word.
///
/// The server's setting wins: it tells each client on join ([#remote]). A step whose animation the jar doesn't have
/// (a resource pack's own) stays client driven in either mode ([#timed]).
public final class ServerScenes {
   /// SERVER (and the integrated server): the setting of this game. Clients follow the server's word ([#remote]).
   public static volatile boolean ENABLED = !Boolean.getBoolean("goonercraft.clientScenes");
   /// CLIENT: the connected server's setting (sent on join), null until it arrives (then this game's own setting).
   public static volatile Boolean remote;

   /// Request kinds of [com.goonercraft.networking.SceneControlPacket], client to server.
   public static final int SHIFT = 0;
   public static final int FINISH = 1;
   public static final int USE = 2;
   public static final int FAST = 3;
   /// Server to client.
   public static final int MODE = 10;
   public static final int END = 11;

   private ServerScenes() {
   }

   /// Mod construction: follows the config (this game's, `goonercraft-local.toml`, registered by Main), and reads the
   /// animation files in the background.
   public static void register(IEventBus modBus, ModContainer container) {
      modBus.addListener(ModConfigEvent.Loading.class, event -> configChanged(event.getConfig()));
      modBus.addListener(ModConfigEvent.Reloading.class, event -> configChanged(event.getConfig()));
      AnimationTimeline.preload();
   }

   private static void configChanged(ModConfig config) {
      if (config.getSpec() == com.goonercraft.LocalConfig.SPEC) {
         ENABLED = !(Boolean.getBoolean("goonercraft.clientScenes") || com.goonercraft.LocalConfig.CLIENT_SCENES.get());
         Main.LOGGER.info("[scenes] scene steps advanced by the {}", ENABLED ? "server" : "clients");
      }
   }

   /// Whether the server advances scene steps, as seen from this side of `girl`.
   public static boolean on(BaseGirlEntity girl) {
      if (girl.level().isClientSide()) {
         Boolean server = remote;
         return server != null ? server : ENABLED;
      }

      return ENABLED;
   }

   /// Whether her running step is advanced by the server (both sides agree: same setting, same jar).
   public static boolean serverDrives(BaseGirlEntity girl) {
      if (!on(girl)) {
         return false;
      }

      SceneDefinition.Step step = girl.scenes().step();
      return step != null && timed(girl, step);
   }

   /// Whether the server knows every animation this step can play (main, intro, variants, jump animation) and so can
   /// time it. Not: a resource pack's own animation; that step stays with the partner's client as before.
   public static boolean timed(BaseGirlEntity girl, SceneDefinition.Step step) {
      AnimationTimeline timeline = AnimationTimeline.get();
      String folder = girl.animationFolder();
      if (timeline.find(folder, step.animation) == null || step.intro != null && timeline.find(folder, step.intro) == null
         || step.jumpAnimation != null && timeline.find(folder, step.jumpAnimation) == null) {
         return false;
      }

      for (String variant : step.variants) {
         if (timeline.find(folder, variant) == null) {
            return false;
         }
      }

      return true;
   }

   /// SERVER: whether `sender` may steer her scene: her partner, or the player who is her (Gender Fluid) while her
   /// partner is a test bot (his client acts for the bot, [BaseGirlEntity#BOT_SCENE]).
   public static boolean steers(BaseGirlEntity girl, Player sender) {
      UUID partner = girl.getInteractionPlayerUUID();
      if (partner == null && sender != null && girl.playerOwned() && sender.getUUID().equals(girl.playerOwner())
            && com.goonercraft.genderfluid.GenderFluid.inSolo(girl)) {
         return true;   // the player who is her, in her solo
      }

      if (partner == null || sender == null) {
         return false;
      }

      UUID me = sender.getUUID();
      return partner.equals(me) || me.equals(girl.playerOwner()) && com.goonercraft.genderfluid.GenderFluid.BOTS.contains(partner);
   }

   /// SERVER: a client asked to change her current action (ChangeDataParameterPacket `currentAction`). While the server
   /// runs her step only her partner (or the player who is her, with a bot partner) may; the change is logged once
   /// per step pair, so a client driven transition left over shows in the log.
   public static boolean acceptsClientAction(BaseGirlEntity girl, Player sender, String value) {
      if (!serverDrives(girl)) {
         return true;
      }

      boolean ok = steers(girl, sender) || sender != null && sender.getUUID().equals(girl.playerOwner());
      String key = girl.sceneFolder() + ":" + girl.getCurrentAction() + ">" + value + ":" + ok;
      if (LOGGED.add(key)) {
         Main.LOGGER.info("[scenes] client {} set {} {} -> {} during a server step: {}", sender == null ? "?" : sender.getName().getString(),
            girl.sceneFolder(), girl.getCurrentAction(), value, ok ? "taken" : "refused (not her partner)");
      }

      return ok;
   }

   private static final Set<String> LOGGED = java.util.concurrent.ConcurrentHashMap.newKeySet();
}
