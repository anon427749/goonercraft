package com.goonercraft.entity;

import com.goonercraft.client.entity.PortEntityClient;
import com.goonercraft.networking.PacketHandler;
import com.goonercraft.networking.PlayerActionPacket;
import com.goonercraft.networking.SendCompanionHomePacket;
import com.goonercraft.networking.SetNewHomePacket;
import java.util.UUID;
import net.minecraft.world.phys.Vec3;

/// A girl who comes with you and fights at your side: Jenny's kind ([AbstractGirlNpcEntity]) and the scene girls that
/// can follow too (Amber, the archer). She keeps her gear in an inventory laid out like Jenny's (slot 0 weapon, 1 bow,
/// 2..5 armor, the garter [AbstractGirlNpcEntity#TROPHY_FIRST].., the quiver [AbstractGirlNpcEntity#ARROW_SLOT]); the
/// follow goal ([com.goonercraft.entity.ai.GirlFollowGoal]), her equipment menu, her armor and held item on the model
/// all go through this. Only [BaseGirlEntity]s implement it.
public interface Companion {
   /// Her gear (see the layout above).
   PortItemStackHandler inventory();

   /// At 0 HP with a master she goes down instead of dying (GirlFollowGoal.DownedEvents) until healed to full.
   boolean isDowned();

   void setDowned(boolean downed);

   /// CLIENT: the player set her home where she stands now ("action.names.setnewhome").
   default void onArriveHomeCompanion() {
   }

   /// SERVER, every tick: her gear slots into the synced keys ([BaseGirlEntity#WEAPON]..) for the clients.
   static void syncGear(BaseGirlEntity girl) {
      if (girl.level().isClientSide() || !(girl instanceof Companion companion)) {
         return;
      }

      PortItemStackHandler inventory = companion.inventory();
      girl.getEntityData().set(BaseGirlEntity.WEAPON, inventory.getStackInSlot(0));
      girl.getEntityData().set(BaseGirlEntity.BOW, inventory.getStackInSlot(1));
      girl.getEntityData().set(BaseGirlEntity.HELMET_SLOT, inventory.getStackInSlot(2));
      girl.getEntityData().set(BaseGirlEntity.CHEST_SLOT, inventory.getStackInSlot(3));
      girl.getEntityData().set(BaseGirlEntity.LEGS_SLOT, inventory.getStackInSlot(4));
      girl.getEntityData().set(BaseGirlEntity.BOOTS_SLOT, inventory.getStackInSlot(5));
   }

   /// CLIENT, from her menu: the companion buttons (follow me, stop, go home, set new home, equipment). True when it
   /// was one of them.
   static boolean doCompanionAction(BaseGirlEntity girl, String actionName, UUID playerUuid) {
      switch (actionName) {
         case "action.names.followme" -> girl.changeDataParameterFromClient("master", playerUuid.toString());
         case "action.names.stopfollowme" -> girl.goHome();
         case "action.names.equipment" ->
            PacketHandler.networkWrapper.sendToServer(new PlayerActionPacket(girl.getGirlId(), PortEntityClient.localPlayer().getUUID()));
         case "action.names.gohome" -> {
            girl.goHome();
            PacketHandler.networkWrapper.sendToServer(new SendCompanionHomePacket(girl.getGirlId()));
         }
         case "action.names.setnewhome" -> {
            if (girl instanceof Companion companion) {
               companion.onArriveHomeCompanion();
            }

            PacketHandler.networkWrapper.sendToServer(new SetNewHomePacket(girl.getGirlId(), Vec3.atLowerCornerOf(girl.blockPosition())));
         }
         default -> {
            return false;
         }
      }

      return true;
   }
}
