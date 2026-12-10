package com.goonercraft.client.util;

import com.goonercraft.entity.BaseGirlEntity;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.client.event.ClientChatEvent;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import com.goonercraft.util.ServerWhitelistManager;

/// Client-only half of [ServerWhitelistManager] (was its nested `ChatHandler`): a dedicated server never loads it.
   /// Client only (registered from [ForgeEventHandler#registerDebugWindow]).
   /**
 * <b>Role.</b> Client-side events for the custom-model lifecycle: the
 * {@code id} chat command (girl UUID lookup), model (re)load on server connect,
 * the model-download request when first joining a whitelisted server, and cache
 * cleanup on disconnect.
 */
public final class WhitelistChatHandler {
      boolean hasSentId = false;

      @SubscribeEvent
      public void onClientChat(ClientChatEvent event) {
         String message = event.getOriginalMessage();
         if ("id".equals(message)) {
            LocalPlayer player = Minecraft.getInstance().player;
            List nearbyGirls = player.level().getEntitiesOfClass(BaseGirlEntity.class, player.getBoundingBox().inflate(10.0));
            BaseGirlEntity closestGirl = null;

            for (BaseGirlEntity girl : (java.util.Collection<BaseGirlEntity>) (nearbyGirls) ) {
               if (closestGirl == null) {
                  closestGirl = girl;
               } else if (player.distanceTo(girl) < player.distanceTo(closestGirl)) {
                  closestGirl = girl;
               }
            }

            if (closestGirl != null) {
               player.sendSystemMessage(Component.literal(closestGirl.getGirlId().toString()));
               event.setCanceled(true);
            }
         }
      }

      @SubscribeEvent
      public void onServerConnect(ClientPlayerNetworkEvent.LoggingIn event) {
         Minecraft minecraft = Minecraft.getInstance();
         minecraft.execute(() -> ServerWhitelistManager.loadCustomModels(true));
         this.hasSentId = false;
      }

      @SubscribeEvent
      public void onEntityJoinWorld(EntityJoinLevelEvent event) {
         // identity, client side only: 26.3 `Entity.equals` reads the entity id, which new entities joining the
         // server level (e.g. a phantom from PhantomSpawner) do not have yet -> crash
         if (event.getLevel().isClientSide() && event.getEntity() == Minecraft.getInstance().player) {
            if (!this.hasSentId) {
               this.hasSentId = true;
               if (ServerWhitelistManager.isGlobalRenderingDisabled()) {
                  ServerWhitelistManager.reloadCustomModels();
               }
               ServerWhitelistManager.checkForUpdatesOnce();
            }
         }
      }

      @SubscribeEvent
      public void onServerDisconnect(ClientPlayerNetworkEvent.LoggingOut event) {
         Minecraft.getInstance().execute(() -> ServerWhitelistManager.setGlobalRenderingDisabled(true));
         this.hasSentId = false;
      }

   }
