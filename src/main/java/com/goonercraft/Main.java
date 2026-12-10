package com.goonercraft;

import com.goonercraft.client.renderer.GirlRendererBase;
import com.goonercraft.command.CommandLocateGoblinLair;
import com.goonercraft.command.CommandReloadCustomModels;
import com.goonercraft.compat.PortSide;
import com.goonercraft.entity.BaseGirlEntity;
import com.goonercraft.entity.KoboldEntity;
import com.goonercraft.proxy.CommonProxy;
import com.goonercraft.util.KoboldManager;
import com.goonercraft.util.ServerWhitelistManager;
import com.goonercraft.util.GirlRegistry;
import com.goonercraft.client.renderer.StructureMarkerRenderer;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent;
import net.neoforged.fml.event.lifecycle.FMLLoadCompleteEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

@Mod(Main.MODID)
/**
 * <b>Role.</b> Mod entry point ({@code @Mod goonercraft}). Wires the proxies through
 * the Forge lifecycle (pre-init/init/post-init), registers the server commands,
 * and resets all global state on world close: girl list, {@link KoboldManager},
 * tribe UI values, the world's saved data ({@link com.goonercraft.save.WorldSaves}), {@link GirlRegistry},
 * {@link ServerWhitelistManager}, plus client-side
 * marker/bone-color caches.
 * <p>
 * <b>Pitfall.</b> {@link #onWorldClosed} must clear everything that holds
 * entity references — stale statics across world reloads cause ghost girls and
 * tribe desyncs. Settings are NeoForge configs: {@link ClientConfig} and
 * {@link LocalConfig} (the old {@code config/goonercraft.json} and
 * {@code goonercraft/futa} are read into them once, {@code compat.OldSaveFiles}).
 */
public class Main {
   public static final String MODID = "goonercraft";
   public static final Logger LOGGER = LogManager.getLogger("goonercraft");

   public static Main instance;

   public static CommonProxy proxy;

   public Main(IEventBus modBus, ModContainer container) {
      instance = this;
      com.goonercraft.compat.OldModId.moveGameFiles();   // old `sexmod` game folder / config files, before anything reads them
      com.goonercraft.compat.OldModId.listen(modBus);    // `sexmod:` registry ids of old worlds
      proxy = PortSide.isClientDist() ? com.goonercraft.client.ClientProxy.portCreate() : new CommonProxy();
      if (PortSide.isClientDist()) {
         // before the first resource reload, so GeckoLib 5 can bake the animations that use GeckoLib 3 variable names
         com.goonercraft.client.model.PortMolangVariables.portRegister(container);
      }
      printBanner();
      proxy.preInitRegistries(modBus);
      PortRegistries.attach(modBus);
      com.goonercraft.progress.PlayerProgress.register(modBus);
      com.goonercraft.progress.GirlAtlas.register(modBus);
      com.goonercraft.item.DickSlot.register(modBus);
      container.registerConfig(net.neoforged.fml.config.ModConfig.Type.CLIENT, ClientConfig.SPEC);
      container.registerConfig(net.neoforged.fml.config.ModConfig.Type.LOCAL, LocalConfig.SPEC);
      modBus.addListener(net.neoforged.fml.event.config.ModConfigEvent.Loading.class,
         event -> com.goonercraft.compat.OldSaveFiles.config(event.getConfig()));   // the hand-written settings files of before phase 8
      com.goonercraft.scene.ServerScenes.register(modBus, container);   // who advances scene steps; animation timing read in the background
      modBus.addListener(this::init);
      modBus.addListener(this::postInit);
      NeoForge.EVENT_BUS.addListener(Main::onWorldClosed);
      NeoForge.EVENT_BUS.addListener(Main::onWorldStart);
   }

   private static void printBanner() {
      try (java.io.InputStream in = Main.class.getResourceAsStream("/banner.txt");
           BufferedReader reader = new BufferedReader(new InputStreamReader(in, "UTF-8"))) {
         String line;
         while ((line = reader.readLine()) != null) {
            LOGGER.info(line);
         }
      } catch (Exception e) {
         LOGGER.warn("Could not read banner.txt: {}", e.toString());
      }
   }

   public void init(FMLCommonSetupEvent event) {
      proxy.initRegistries(event);
   }

   public void postInit(FMLLoadCompleteEvent event) {
      proxy.postInit(event);
   }

   public static void onWorldClosed(ServerStoppedEvent event) {
      BaseGirlEntity.getGirlEntityList().clear();
      KoboldManager.clearAll();
      KoboldEntity.tribeUiMembers.clear();
      com.goonercraft.save.WorldSaves.clearAll();
      GirlRegistry.clearAll();
      com.goonercraft.util.GirlIndex.clear();
      ServerWhitelistManager.isLoaded = false;
      if (PortSide.isClientDist()) {
         clientReset();
      }
   }

   public static void onWorldStart(RegisterCommandsEvent event) {
      CommandLocateGoblinLair.LOCATE_GOBLIN_LAIR_COMMAND.register(event.getDispatcher());
      com.goonercraft.command.CommandBond.BOND_COMMAND.register(event.getDispatcher());
      com.goonercraft.command.CommandStructure.STRUCTURE_COMMAND.register(event.getDispatcher());
      CommandReloadCustomModels.RELOAD_CUSTOM_MODELS_COMMAND.register(event.getDispatcher());
      com.goonercraft.command.CommandPregnant.PREGNANT_COMMAND.register(event.getDispatcher());
      com.goonercraft.command.CommandBirth.BIRTH_COMMAND.register(event.getDispatcher());
      com.goonercraft.command.CommandUnpregnant.UNPREGNANT_COMMAND.register(event.getDispatcher());
   }

   static void clientReset() {
      StructureMarkerRenderer.clearMarkers();
      GirlRendererBase.clearBoneColors();
   }
}
