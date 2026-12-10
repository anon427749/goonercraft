package com.goonercraft.porttest;

import com.goonercraft.Main;
import com.goonercraft.util.DevHooks;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;

import static com.goonercraft.util.ForgeEventHandler.portRegister;

/// The dev source set's entry point (src/dev/java, never in the release jar): at client setup it installs the
/// production hooks ([DevHooks]) and registers the test harness and the dev bridge on the game bus. Found by the
/// mod's annotation scan because build.gradle makes the dev classes part of the mod in dev runs.
@EventBusSubscriber(modid = Main.MODID, value = Dist.CLIENT)
public final class DevSetup {
   private DevSetup() {
   }

   @SubscribeEvent
   public static void onClientSetup(FMLClientSetupEvent event) {
      DevHooks.renderYaw = PortSceneTest::portRenderYaw;
      DevHooks.quietSound = true;   // test clients: no sound engine restart loops on a flaky audio device
      event.enqueueWork(() -> {
         portRegister(new SelfShots());   // check of the solo actions
         portRegister(new PortJobs());   // job inbox of `run_client.ps1 -Serve`
         portRegister(new DevBridge());   // live bridge (test clients: -Dgoonercraft.devbridge)
         portRegister(new PortSceneTest());   // `/porttest` scene test
         portRegister(new PortScreenshots());   // `/portshots` visual check
         portRegister(new TrailerCam());   // trailer camera moves and frame recording (tools/trailer)
         Main.LOGGER.info("[dev] dev source set loaded: porttest, dev bridge");
      });
   }
}
