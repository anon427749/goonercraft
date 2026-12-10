package com.goonercraft.proxy;

import com.goonercraft.Main;
import com.goonercraft.menu.GuiHandler;
import com.goonercraft.entity.GoonerCraftEntities;
import com.goonercraft.networking.PacketHandler;
import com.goonercraft.util.ForgeEventHandler;
import com.goonercraft.util.ServerWhitelistManager;
import com.goonercraft.util.SoundHandler;
import com.goonercraft.util.ItemRegistrationHandler;
import com.goonercraft.worldgen.ConfigWorldGenHandler;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent;
import net.neoforged.fml.event.lifecycle.FMLLoadCompleteEvent;
import net.neoforged.fml.loading.FMLEnvironment;

/**
 * <b>Role.</b> Common (server-capable) half of the mod bootstrap: registers the
 * world generator, entities, items, sounds, the GUI handler and
 * {@link PacketHandler}; on a dedicated server also loads the custom-model
 * registry ({@link ServerWhitelistManager#loadCustomModels(false)}) so model
 * files can be served to clients.
 */
public class CommonProxy {
   public static final CommonProxy PROXY = new CommonProxy();

   /// Was preInit. Everything that registers something must run here, during mod construction.
   public void preInitRegistries(IEventBus modBus) {
      ConfigWorldGenHandler.portRegister(modBus);
      com.goonercraft.item.LewdLighterRecipe.register(modBus);
      GoonerCraftEntities.registerEntities();
      GoonerCraftEntities.portAttach(modBus);
      com.goonercraft.entity.PortEntitySetup.portRegister(modBus);
      ItemRegistrationHandler.registerAll();
      SoundHandler.registerSounds();
      GuiHandler.portRegisterMenus();
      PacketHandler.register(modBus);
   }

   /// Was init.
   public void initRegistries(FMLCommonSetupEvent event) {
      event.enqueueWork(() -> ForgeEventHandler.registerB(null));
   }

   public void postInit(FMLLoadCompleteEvent event) {
      this.setUpCustomModelsOnServer();
   }

   void setUpCustomModelsOnServer() {
      if (FMLEnvironment.getDist().isDedicatedServer()) {
         ServerWhitelistManager.loadCustomModels(false);
      }
   }

}
