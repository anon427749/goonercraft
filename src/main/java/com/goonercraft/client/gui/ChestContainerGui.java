package com.goonercraft.client.gui;

import com.goonercraft.menu.GirlInventoryContainer;
import com.goonercraft.menu.ChestContainer;
import com.goonercraft.compat.PortIds;
import com.goonercraft.entity.BaseGirlEntity;
import com.goonercraft.networking.PacketHandler;
import com.goonercraft.networking.UploadInventoryToServerPacket;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.Container;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;

/**
 * Screen for the girl's equipment chest ({@link GirlInventoryContainer}, the
 * 27-slot girl inventory + vanilla player inventory), sized by the girl's row
 * count. Draws the generic-54 chest texture with a dynamic height and shows the
 * girl's name as title.
 * <p>
 * <b>Save flow.</b> On close it scans {@link ChestContainer#containers} for the
 * open container matching {@code containerUUID}, builds a 63-slot snapshot
 * (player main inventory 0..35, girl slots 36..62) and sends
 * {@link UploadInventoryToServerPacket} — the girl's inventory is thus synced
 * only when the GUI closes. CLIENT-side only.
 */
public class ChestContainerGui extends AbstractContainerScreen<GirlInventoryContainer> {
   private static final Identifier CONTAINER_TEXTURE = PortIds.of("textures/gui/container/generic_54.png");
   private final Inventory playerInventory;
   private final Container chestInventory;
   private final int rowCount;
   UUID containerUUID;
   BaseGirlEntity girl;
   UUID girlUUID;

   /// Built by the menu screen registry from the menu the server opened (was `new ChestContainerGui(player, entity, uuid)`).
   public ChestContainerGui(GirlInventoryContainer menu, Inventory inventory, Component title) {
      super(menu, inventory, title, 176, 114 + portRows(menu) * 18);
      Player player = inventory.player;
      this.containerUUID = menu.girlUUID;
      this.girl = menu.getInventoryRef() instanceof BaseGirlEntity entity ? entity : null;
      this.girlUUID = player.getUUID();
      this.playerInventory = inventory;
      this.chestInventory = menu.getInventoryRef();
      this.rowCount = portRows(menu);
   }

   private static int portRows(GirlInventoryContainer menu) {
      return menu.getInventoryRef().getContainerSize() / 9;
   }

   @Override
   protected void extractLabels(GuiGraphicsExtractor graphics, int mouseX, int mouseY) {
      graphics.text(this.font, this.girl == null ? "" : this.girl.getDisplayNameText(), 8, 6, 0xFF404040, false);
      graphics.text(this.font, this.playerInventory.getDisplayName(), 8, this.imageHeight - 96 + 2, 0xFF404040, false);
   }

   @Override
   public void extractBackground(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTicks) {
      super.extractBackground(graphics, mouseX, mouseY, partialTicks);
      int left = (this.width - this.imageWidth) / 2;
      int top = (this.height - this.imageHeight) / 2;
      graphics.blit(RenderPipelines.GUI_TEXTURED, CONTAINER_TEXTURE, left, top, 0.0F, 0.0F, this.imageWidth, this.rowCount * 18 + 17, 256, 256);
      graphics.blit(RenderPipelines.GUI_TEXTURED, CONTAINER_TEXTURE, left, top + this.rowCount * 18 + 17, 0.0F, 126.0F, this.imageWidth, 96, 256, 256);
   }

   /**
    * Serializes the current container contents (player inventory + girl's 27
    * equipment slots, index 36+) into a 63-element stack array and sends it to
    * the server as {@link UploadInventoryToServerPacket}. Must only run once
    * per container lifetime — closing the screen is what persists the girl's
    * gear.
    */
   @Override
   public void removed() {
      super.removed();
      if (this.girl == null) {
         return;
      }

      for (ChestContainer container : ChestContainer.containers) {
         if (container.girlUUID.equals(this.containerUUID)) {
            ItemStack[] stacks = new ItemStack[63];
            Minecraft.getInstance().player.getInventory().getNonEquipmentItems().toArray(stacks);

            for (int i = 0; i < 27; i++) {
               stacks[i + 36] = container.getSlot(i).getItem();
            }

            PacketHandler.networkWrapper.sendToServer(new UploadInventoryToServerPacket(this.girl.getGirlId(), this.girlUUID, stacks));
         }
      }
   }

}
