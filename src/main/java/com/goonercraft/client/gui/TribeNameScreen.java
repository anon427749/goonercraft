package com.goonercraft.client.gui;

import com.goonercraft.networking.ClaimTribePacket;
import com.goonercraft.networking.PacketHandler;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.network.chat.Component;

/**
 * Small name-input screen for claiming a kobold tribe: a single text field
 * (max 15 chars) and a "set" button that sends {@link ClaimTribePacket} with
 * the trimmed name to the server. Does not pause the game.
 * <p>
 * CLIENT-side only. Nothing is sent when the field is empty.
 */
public class TribeNameScreen extends PortGuiScreen {
   UUID koboldId;
   EditBox nameField;

   public TribeNameScreen(UUID koboldId) {
      this.koboldId = koboldId;
   }

   @Override
   public boolean doesGuiPauseGame() {
      return false;
   }

   @Override
   public void initGui() {
      super.initGui();
      String previous = this.nameField == null ? "" : this.nameField.getValue();
      this.nameField = new EditBox(this.fontRenderer, this.width / 2 - 50, this.height / 2 - 10, 100, 20, Component.empty());
      /**
    * Clamps the tribe name to 15 characters while
    * typing.
    */
      this.nameField.setMaxLength(15);
      this.nameField.setValue(previous);
      this.addWidget(this.nameField);
      this.setInitialFocus(this.nameField);
      this.buttonList.add(new PortGuiButton(this, 0, this.width / 2 - 25, this.height / 2 + 20, 50, 20, "set"));
   }

   @Override
   public void drawScreen(int mouseX, int mouseY, float partialTicks) {
      this.drawHoveringText("Name Tribe", this.width / 2 - 39, this.height / 2 - 10);
      this.nameField.extractRenderState(this.portGraphics, mouseX, mouseY, partialTicks);
      super.drawScreen(mouseX, mouseY, partialTicks);
   }

   /**
    * Sends {@link ClaimTribePacket} with the entered name (non-empty after
    * trimming) and closes the screen.
    */
   @Override
   protected void actionPerformed(PortGuiButton button) {
      super.actionPerformed(button);
      String name = this.nameField.getValue().trim();
      if (name.length() != 0) {
         PacketHandler.networkWrapper.sendToServer(new ClaimTribePacket(this.koboldId, Minecraft.getInstance().player.getUUID(), name));
         closeScreen();
      }
   }

}
