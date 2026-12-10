package com.goonercraft.util;

import com.goonercraft.entity.BaseGirlEntity;
import com.goonercraft.entity.GalathEntity;
import com.goonercraft.entity.Action;
import com.goonercraft.item.AlliesLampItem;
import com.goonercraft.save.GalathOwnersData;
import com.goonercraft.networking.InformOfOwnershipPacket;
import com.goonercraft.networking.PacketHandler;
import com.goonercraft.networking.ResetGirlPacket;
import com.goonercraft.networking.SendBlocksPacket;
import com.goonercraft.networking.SetPlayerMovementPacket;
import java.util.ConcurrentModificationException;
import java.util.HashSet;
import java.util.UUID;
import net.minecraft.core.UUIDUtil;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent.PlayerLoggedInEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent.PlayerLoggedOutEvent;

/**
 * <b>Role.</b> Login/logout handling: on login the player is restored to
 * vanilla state and his client is resynced; on logout all girls he interacted
 * with are reset so no scene is left half-open.
 * <p>
 * <b>Login flow (SERVER-side events):</b> invisible/gravity/clip flags cleared,
 * flight disabled outside creative; movement lock + ownership status sent to the
 * client ({@link SetPlayerMovementPacket}, {@link InformOfOwnershipPacket});
 * Allies lamp NBT re-keyed; tribe markers resent ({@link SendBlocksPacket});
 * Galath join handling.
 * <p>
 * <b>Logout flow:</b> every girl with the leaving player as interaction partner
 * is fully reset via {@link ResetGirlPacket.Handler#resetGirl} and un-anchored.
 * Concurrent-modification guards on the girl list must stay.
 */
public class PlayerIds {
   @SubscribeEvent
   public void onPlayerLoggedIn(PlayerLoggedInEvent event) {
      ServerPlayer player = event.getEntity().level().getServer().getPlayerList().getPlayer(event.getEntity().getUUID());
      player.setInvisible(false);
      player.setNoGravity(false);
      player.noPhysics = false;
      if (!player.getAbilities().instabuild && player.getAbilities().flying) {
         player.getAbilities().flying = false;
      }

      PacketHandler.networkWrapper.sendTo(new SetPlayerMovementPacket(true), player);
      PacketHandler.networkWrapper.sendTo(new InformOfOwnershipPacket(GalathOwnersData.hasOwner(player.getUUID())), player);

      for (ItemStack stack : player.getInventory().getNonEquipmentItems()) {
         if (stack.getItem() == AlliesLampItem.ALLIES_LAMP && stack.has(DataComponents.CUSTOM_DATA)) {
            CustomData.update(DataComponents.CUSTOM_DATA, stack, tag -> tag.store("user", UUIDUtil.CODEC, UUID.randomUUID()));
         }
      }

      UUID tribeUuid = KoboldManager.getTribeUUID(player.getUUID());
      if (tribeUuid != null) {
         HashSet blocks = KoboldManager.getAllTribeBlocks(tribeUuid);
         PacketHandler.networkWrapper.sendTo(new SendBlocksPacket(blocks, true), player);
      }

      GalathEntity.handlePlayerJoin(player);
   }

   @SubscribeEvent
   public void onPlayerLoggedOut(PlayerLoggedOutEvent event) {
      Player player = event.getEntity();

      try {
         for (BaseGirlEntity girl : BaseGirlEntity.getGirlEntityList(player.level())) {
            if (girl.getInteractionPlayerUUID() != null && girl.getInteractionPlayerUUID().equals(player.getUUID())) {
               ResetGirlPacket.Handler.resetGirl(girl);
               girl.setAnchored(false);
               girl.setCurrentAction(Action.NULL);
            }
         }
      } catch (ConcurrentModificationException exception) {
      }
   }

}
