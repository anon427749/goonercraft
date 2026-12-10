package com.goonercraft.client;

import com.goonercraft.proxy.CommonProxy;
import com.goonercraft.Main;
import com.goonercraft.menu.GuiHandler;
import com.goonercraft.command.CommandFuta;
import com.goonercraft.client.command.CommandSetModelCode;
import com.goonercraft.command.CommandWhitelistServer;
import com.goonercraft.util.ForgeEventHandler;
import com.goonercraft.client.renderer.RenderHandler;
import net.minecraft.client.KeyMapping;
import net.minecraft.resources.Identifier;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent;
import net.neoforged.fml.event.lifecycle.FMLLoadCompleteEvent;
import net.neoforged.neoforge.client.event.RegisterClientCommandsEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.common.NeoForge;
import com.mojang.blaze3d.platform.InputConstants;

/**
 * <b>Role.</b> Client-side half of the mod bootstrap
 * ({@link CommonProxy} subclass): registers the render handler, keybindings
 * (goblin interact / customization / leave scene), client commands, sounds, the
 * GUI handler and {@link PacketHandler}. Also pre-renders every NPC type into a
 * {@link SexWorldClient} preload world (with {@link #IS_PRELOADING} set) so
 * first-contact rendering has no load hitch, and registers the dragon-breath
 * particle.
 * <p>
 * <b>Pitfall.</b> {@code IS_PRELOADING} gates render code that must not run
 * against a real world (see {@link WorldUtils#getEntityLookVector}) — keep the
 * flag around the whole preload loop.
 */
public class ClientProxy extends CommonProxy {
   /// Was true only while 1.12 pre-rendered every entity once at start-up; that warm-up is gone, so it stays false.
   public static boolean IS_PRELOADING = false;
   public static KeyMapping[] keyBindings;
   /// Lang key `key.category.<modid>.keys`; gets the old category's translation (see `lang_aliases.json`).
   public static final KeyMapping.Category PORT_KEY_CATEGORY = new KeyMapping.Category(Identifier.fromNamespaceAndPath(Main.MODID, "keys"));

   public static CommonProxy portCreate() {
      return new ClientProxy();
   }

   @Override
   public void postInit(FMLLoadCompleteEvent event) {
   }

   @Override
   public void preInitRegistries(IEventBus modBus) {
      super.preInitRegistries(modBus);
      com.goonercraft.client.model.PortRenderStates.install();   // render state -> animation predicates' model data
      modBus.addListener(RenderHandler::register);
      modBus.addListener(RenderHandler::registerLayers);
      modBus.addListener(com.goonercraft.client.gui.MenuScreens::register);
      modBus.addListener(com.goonercraft.client.renderer.PortRenderTypes::registerPipelines);
      modBus.addListener(com.goonercraft.client.fluid.ModelFluid::registerStateModifier);
      modBus.addListener(com.goonercraft.client.renderer.SceneHorse::registerStateModifier);
      modBus.addListener(ClientProxy::portRegisterKeys);
      NeoForge.EVENT_BUS.addListener(ClientProxy::portRegisterClientCommands);
   }

   @Override
   public void initRegistries(FMLCommonSetupEvent event) {
      event.enqueueWork(() -> {
         ForgeEventHandler.registerB(ClientListeners.INSTANCE);
      });
   }

   // 1.12 LWJGL2 key codes 34 / 76 / 54 = G / numpad 5 / right shift
   private static void portRegisterKeys(RegisterKeyMappingsEvent event) {
      keyBindings = new KeyMapping[5];
      keyBindings[0] = new KeyMapping("Interact with your goblin", InputConstants.KEY_G, PORT_KEY_CATEGORY);
      keyBindings[1] = new KeyMapping("open character customisation menu", InputConstants.KEY_NUMPAD5, PORT_KEY_CATEGORY);
      keyBindings[2] = new KeyMapping("Leave sex scene", InputConstants.KEY_RSHIFT, PORT_KEY_CATEGORY);
      keyBindings[3] = new KeyMapping("Toggle x-ray view", InputConstants.KEY_X, PORT_KEY_CATEGORY);
      keyBindings[4] = new KeyMapping("Masturbate", InputConstants.KEY_M, PORT_KEY_CATEGORY);   // self.SelfActions
      event.registerCategory(PORT_KEY_CATEGORY);

      for (KeyMapping keyBinding : keyBindings) {
         event.register(keyBinding);
      }
   }

   private static void portRegisterClientCommands(RegisterClientCommandsEvent event) {
      CommandWhitelistServer.WHITELIST_SERVER_COMMAND.register(event.getDispatcher());
      CommandSetModelCode.SET_MODEL_CODE_COMMAND.register(event.getDispatcher());
      CommandFuta.FUTA_COMMAND.register(event.getDispatcher());
   }
}
