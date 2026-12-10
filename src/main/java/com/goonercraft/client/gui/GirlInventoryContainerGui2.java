package com.goonercraft.client.gui;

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
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;

/**
 * GUI for a generic girl's 6-slot equipment chest ({@link ChestContainer}:
 * weapon, bow, helmet, chestplate, pants, shoes), used by the non-Luna girls.
 * <p>
 * <b>Save flow.</b> On close, finds the matching {@link ChestContainer} in
 * {@link ChestContainer#containers} and sends a 42-slot snapshot (player main
 * inventory 0..35, the 6 girl slots 36..41) to the server via
 * {@link UploadInventoryToServerPacket}. CLIENT-side only.
 */
public class GirlInventoryContainerGui2 extends AbstractContainerScreen<ChestContainer> {
   static final Identifier GUI_TEXTURE = PortIds.of("goonercraft", "textures/gui/girlinventory.png");
   UUID playerUUID;
   BaseGirlEntity girlEntity;
   UUID girlUUID;

   /// Built by the menu screen registry from the menu the server opened (was `new GirlInventoryContainerGui2(entity, inventory, uuid)`).
   public GirlInventoryContainerGui2(ChestContainer menu, Inventory playerInventory, Component title) {
      super(menu, playerInventory, title);
      this.playerUUID = menu.girlUUID;
      this.girlEntity = menu.girl;
      this.girlUUID = playerInventory.player.getUUID();
   }

   @Override
   protected void init() {
      super.init();
      // under the inventory panel (its texture is drawn from height / 2 - 31, the last 7 rows of it see-through)
      net.minecraft.client.gui.components.Button skins = LookTabs.skinsButton(this.girlEntity, this.width / 2, this.height / 2 + 79);
      if (skins != null) {
         this.addRenderableWidget(skins);
      }
   }

   @Override
   protected void extractLabels(GuiGraphicsExtractor graphics, int mouseX, int mouseY) {
   }

   /**
    * Serializes the 6 girl equipment slots + the player's main inventory into
    * a 42-element array and uploads it via {@link UploadInventoryToServerPacket}.
    * Fires exactly once per container lifetime (on GUI close).
    */
   @Override
   public void removed() {
      super.removed();

      for (ChestContainer container : ChestContainer.containers) {
         if (container.girlUUID.equals(this.playerUUID) && this.girlEntity != null && container.slots.size() >= 6) {
            ItemStack[] stacks = new ItemStack[42];
            Minecraft.getInstance().player.getInventory().getNonEquipmentItems().toArray(stacks);
            stacks[36] = container.getSlot(0).getItem();
            stacks[37] = container.getSlot(1).getItem();
            stacks[38] = container.getSlot(2).getItem();
            stacks[39] = container.getSlot(3).getItem();
            stacks[40] = container.getSlot(4).getItem();
            stacks[41] = container.getSlot(5).getItem();
            // no upload: the menu's slots already live on the server (an old client copy sent here deleted items)
         }
      }
   }

   @Override
   public void extractBackground(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTicks) {
      super.extractBackground(graphics, mouseX, mouseY, partialTicks);
      graphics.blit(RenderPipelines.GUI_TEXTURED, GUI_TEXTURE, this.width / 2 - 88, this.height / 2 - 7 - 24, 33.0F, 16.0F, 176, 114, 256, 256);
      TrophyFrames.draw(graphics, this.menu, this.leftPos, this.topPos, this.girlEntity);
   }

   @Override
   protected void extractTooltip(GuiGraphicsExtractor graphics, int mouseX, int mouseY) {
      super.extractTooltip(graphics, mouseX, mouseY);
      TrophyFrames.tooltip(graphics, this.menu, this.leftPos, this.topPos, this.girlEntity, mouseX, mouseY);
   }
}
