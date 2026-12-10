package com.goonercraft.client.gui;

import com.goonercraft.client.compat.PortGuiDraw;
import com.goonercraft.compat.PortIds;
import com.goonercraft.entity.BaseGirlEntity;
import com.goonercraft.entity.BeeEntityBase;
import com.goonercraft.networking.BeeOpenChestPacket;
import com.goonercraft.networking.ChangeDataParameterPacket;
import com.goonercraft.networking.PacketHandler;
import com.goonercraft.networking.SendCompanionHomePacket;
import com.goonercraft.networking.SetNewHomePacket;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

/**
 * Dialogue GUI for interacting with a bee companion ({@link BeeEntityBase}):
 * "follow me / stop following", "go home", "set home here" and — when the bee
 * has a chest (HAS_CHEST) — opening the bee's chest inventory.
 * <p>
 * <b>Flow.</b> Opened by right-clicking the bee. All actions are sent to the
 * server as packets ({@code ChangeDataParameterPacket} toggling the
 * {@code master} data parameter, {@code SendCompanionHomePacket},
 * {@code SetNewHomePacket} at the bee's current position, or
 * {@link BeeOpenChestPacket} on the horny-icon click). The follow-mode buttons
 * flip a local flag and print localized feedback chat lines.
 * <p>
 * CLIENT-side only. Does not pause the game; the buttons slide in with
 * {@code animProgress} on draw.
 */
public class BeeDialogueScreen extends PortGuiScreen {
   BeeEntityBase beeEntity;
   Player player;
   boolean isFollowMode;
   static final Identifier GUI_TEXTURE = PortIds.of("goonercraft", "textures/gui/girlinventory.png");
   double animProgress = 0.0;

   public BeeDialogueScreen(BeeEntityBase bee, Player player) {
      this.beeEntity = bee;
      this.player = player;
      this.isFollowMode = !"".equals(bee.getEntityData().get(BaseGirlEntity.MASTER));
   }

   @Override
   public boolean doesGuiPauseGame() {
      return false;
   }

   /**
    * Builds the three dialogue buttons (follow toggle, go home, set home) and
    * the horny-bee icon; button positions and sizes animate in from the left
    * based on {@code animProgress}. Button list is rebuilt every frame.
    */
   @Override
   public void drawScreen(int mouseX, int mouseY, float partialTicks) {
      super.drawScreen(mouseX, mouseY, partialTicks);
      this.buttonList.clear();
      int screenWidth = this.width;
      this.animProgress = Math.min(1.0, this.animProgress + PortGuiDraw.tickLength() / 5.0F);
      this.buttonList
         .add(
            new PortGuiButton(
               this,
               0,
               screenWidth / 2 - 119 + (int)(100.0 - 100.0 * this.animProgress),
               30,
               (int)(this.animProgress * 100.0),
               20,
               this.isFollowMode ? I18n.get("action.names.stopfollowme") : I18n.get("action.names.followme")
            )
         );
      this.buttonList.add(new PortGuiButton(this, 1, screenWidth / 2 + 19, 30, (int)(this.animProgress * 100.0), 20, I18n.get("action.names.gohome")));
      this.bindTexture(GUI_TEXTURE);
      this.drawTexturedModalRect(screenWidth / 2 - 7, 61 - (int)(15.0 - this.animProgress * 15.0), 32, 0, 15, 15);
      this.buttonList.add(new PortGuiButton(this, 2, screenWidth / 2 - 10, 59 - (int)(15.0 - this.animProgress * 15.0), 20, 20, ""));
      this.drawTexturedModalRect(screenWidth / 2 - 20, 20, this.beeEntity.getEntityData().get(BeeEntityBase.HAS_CHEST) ? 0 : 40, 130, 40, 40);
   }

   /**
    * Handles a click on the horny-bee chest icon (center of the screen, only
    * when {@code HAS_CHEST} is set): sends {@link BeeOpenChestPacket} to the
    * server and closes this GUI, letting the server open the girl-inventory
    * chest container instead.
    */
   @Override
   protected void mouseClicked(int mouseX, int mouseY, int mouseButton) {
      int screenWidth = this.width;
      if ((Boolean)this.beeEntity.getEntityData().get(BeeEntityBase.HAS_CHEST) && mouseX >= screenWidth / 2 - 20 && mouseX <= screenWidth / 2 + 20 && mouseY >= 20 && mouseY <= 60) {
         PacketHandler.networkWrapper.sendToServer(new BeeOpenChestPacket(this.beeEntity.getGirlId(), this.player.getUUID()));
         this.onGuiClosed();
      }

      super.mouseClicked(mouseX, mouseY, mouseButton);
   }

   /**
    * Dispatches the dialogue buttons to their server packets and closes the
    * screen. Button 0 toggles follow mode (writes the player UUID to the bee's
    * {@code master} data parameter, or clears it); button 1 sends the bee home;
    * button 2 pins the bee's current position as its new home.
    */
   @Override
   protected void actionPerformed(PortGuiButton button) {
      super.actionPerformed(button);
      if (button.id == 0) {
         if (this.isFollowMode) {
            PacketHandler.networkWrapper.sendToServer(new ChangeDataParameterPacket(this.beeEntity.getGirlId(), "master", ""));
            this.player.sendSystemMessage(Component.literal(I18n.get("bee.dialogue.sad")));
         } else {
            PacketHandler.networkWrapper.sendToServer(new ChangeDataParameterPacket(this.beeEntity.getGirlId(), "master", this.player.getUUID().toString()));
            this.player.sendSystemMessage(Component.literal(I18n.get("bee.dialogue.exited")));
         }

         this.isFollowMode = !this.isFollowMode;
         closeScreen();
      }

      if (button.id == 1) {
         PacketHandler.networkWrapper.sendToServer(new SendCompanionHomePacket(this.beeEntity.getGirlId()));
         closeScreen();
      }

      if (button.id == 2) {
         PacketHandler.networkWrapper.sendToServer(new SetNewHomePacket(this.beeEntity.getGirlId(), new Vec3(this.beeEntity.getX(), this.beeEntity.getY(), this.beeEntity.getZ())));
         closeScreen();
         this.player.sendSystemMessage(Component.literal(I18n.get("bee.dialogue.home")));
      }
   }

}
