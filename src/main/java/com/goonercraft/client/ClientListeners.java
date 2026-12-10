package com.goonercraft.client;

import com.goonercraft.client.entity.CumTrails;
import com.goonercraft.client.entity.GoblinClientEvents;
import com.goonercraft.client.entity.WardenFormClient;
import com.goonercraft.client.gui.AmalythRideHud;
import com.goonercraft.client.gui.AmalythCatchScreen;
import com.goonercraft.client.gui.ClothingScreen;
import com.goonercraft.client.gui.DickSlotFrame;
import com.goonercraft.client.gui.EscapeMinigameHud;
import com.goonercraft.client.gui.GalathFlightHud;
import com.goonercraft.client.gui.HornyMeterHud;
import com.goonercraft.client.gui.SceneFadeOverlay;
import com.goonercraft.client.gui.SceneOverlayHud;
import com.goonercraft.client.gui.XrayHud;
import com.goonercraft.client.renderer.CondomParticles;
import com.goonercraft.client.renderer.GoblinFirstPersonRenderer;
import com.goonercraft.client.renderer.StructureMarkerRenderer;
import com.goonercraft.client.reskin.ReskinManager;
import com.goonercraft.client.util.DebugMode;
import com.goonercraft.client.util.DebugWindow;
import com.goonercraft.client.util.DebugWindow2;
import com.goonercraft.client.util.HandlePlayerMovement;
import com.goonercraft.client.util.HangWatchdog;
import com.goonercraft.client.util.PositionData;
import com.goonercraft.util.ForgeEventHandler;
import com.goonercraft.client.util.WhitelistChatHandler;
import java.io.File;

import static com.goonercraft.util.ForgeEventHandler.portRegister;

/// The client-only game-bus listeners (HUDs, key and input handlers, client render hooks), registered around the
/// common ones by [ForgeEventHandler#registerB] from [ClientProxy]. A dedicated server never loads this class.
public final class ClientListeners implements ForgeEventHandler.ClientSide {
   static final ClientListeners INSTANCE = new ClientListeners();

   private ClientListeners() {
   }

   @Override
   public void early() {
      portRegister(ReskinManager.INSTANCE);   // lazy pack import + reload persistence
      new DebugMode();   // dev floats (renderer tuning) in a dev environment
   }

   @Override
   public void late() {
      if (shouldShowDebugWindow()) {
         portRegister(new DebugWindow());
      } else {
         DebugWindow2.isVisible = false;
      }

      // client-only halves of classes that 1.12 registered on both sides (their handlers were @SideOnly(CLIENT))
      portRegister(new GoblinFirstPersonRenderer());
      portRegister(new DebugMode.PortClient());
      portRegister(new HornyMeterHud());
      portRegister(new com.goonercraft.client.gui.EdgeMeter());   // the edging meter behind it
      portRegister(new SceneFadeOverlay());
      portRegister(new HandlePlayerMovement());
      portRegister(new PositionData());
      portRegister(new com.goonercraft.client.renderer.SceneHorse());   // Ellie's horse scene: the real horse not drawn
      portRegister(new SexSceneKeyHandler());
      portRegister(new StructureMarkerRenderer());
      portRegister(new ClothingScreen.ClientEvents());
      portRegister(new WhitelistChatHandler());
      portRegister(new com.goonercraft.client.gui.ChatPop());   // a soft pop on every girl line in chat
      portRegister(new EscapeMinigameHud());
      portRegister(new XrayHud());   // x-ray cut-away in penetration scenes
      portRegister(new DickSlotFrame());   // the condom slot's frame in the inventory
      portRegister(new com.goonercraft.client.gui.BookRecipePreview());   // recipe previews next to the recipe books
      portRegister(new CumTrails());
      portRegister(new com.goonercraft.client.self.SelfActions());   // solo actions (masturbating)
      portRegister(new WardenFormClient());   // the player drawn as a Warden
      portRegister(new CondomParticles());   // fire / ice condom particles
      portRegister(new GalathFlightHud());
      portRegister(new SceneOverlayHud());   // scene steps' overlay and right click hint
      portRegister(new AmalythRideHud());   // boosts and cooldowns while riding Amalyth
      portRegister(new AmalythCatchScreen.Events());   // her catch: the circles to click
      portRegister(new GoblinClientEvents());   // goblins of owners in another dimension, the G key
      portRegister(new HangWatchdog());   // hang.txt when a game thread stops ticking
      // the dev tests and bridge (`porttest`) are not in the release jar: the dev source set registers them itself
      // (porttest.DevSetup, at client setup)
   }

   static boolean shouldShowDebugWindow() {
      File dontAskAgainFile = new File("goonercraft/dontAskAgain");
      dontAskAgainFile.getParentFile().mkdirs();
      return !dontAskAgainFile.exists() || DebugWindow2.LOCKED.exists();   // locked: the notice shows on every start
   }
}
