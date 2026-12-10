package com.goonercraft.client.gui;

import com.goonercraft.menu.GirlInventoryContainer2;
import com.goonercraft.compat.PortIds;
import com.goonercraft.entity.LunaEntity;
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
 * GUI screen for Luna's 7-slot equipment chest ({@link GirlInventoryContainer2}
 * with the rod slot). Draws the mod's {@code girlinventory.png} texture.
 * <p>
 * <b>Save flow.</b> On close, finds the matching container in
 * {@link GirlInventoryContainer2#containers} and sends a 43-slot snapshot
 * (player main inventory 0..35, Luna's 7 slots 36..42) to the server as
 * {@link UploadInventoryToServerPacket}. CLIENT-side only.
 */
public class GirlInventoryContainerGui extends AbstractContainerScreen<GirlInventoryContainer2> {
   static final Identifier GUI_TEXTURE = PortIds.of("goonercraft", "textures/gui/girlinventory.png");
   UUID girlUUID;
   LunaEntity lunaEntity;
   UUID playerUUID;

   /// Built by the menu screen registry from the menu the server opened (was `new GirlInventoryContainerGui(entity, inventory, uuid)`).
   public GirlInventoryContainerGui(GirlInventoryContainer2 menu, Inventory playerInventory, Component title) {
      super(menu, playerInventory, title);
      this.girlUUID = menu.girlUUID;
      this.lunaEntity = menu.lunaEntity;
      this.playerUUID = playerInventory.player.getUUID();
   }

   @Override
   protected void init() {
      super.init();
      // under the inventory panel (its texture is drawn from height / 2 - 31, the last 7 rows of it see-through)
      net.minecraft.client.gui.components.Button skins = LookTabs.skinsButton(this.lunaEntity, this.width / 2, this.height / 2 + 79);
      if (skins != null) {
         this.addRenderableWidget(skins);
      }
   }

   @Override
   protected void extractLabels(GuiGraphicsExtractor graphics, int mouseX, int mouseY) {
   }

   /**
    * Serializes Luna's 7 equipment slots + the player's main inventory into a
    * 43-element array and uploads it via {@link UploadInventoryToServerPacket}.
    * Fires exactly once per container lifetime (on GUI close).
    */
   @Override
   public void removed() {
      super.removed();

      for (GirlInventoryContainer2 container : GirlInventoryContainer2.containers) {
         if (container.girlUUID.equals(this.girlUUID) && this.lunaEntity != null && container.slots.size() >= 7) {
            ItemStack[] stacks = new ItemStack[43];
            Minecraft.getInstance().player.getInventory().getNonEquipmentItems().toArray(stacks);
            stacks[36] = container.getSlot(0).getItem();
            stacks[37] = container.getSlot(1).getItem();
            stacks[38] = container.getSlot(2).getItem();
            stacks[39] = container.getSlot(3).getItem();
            stacks[40] = container.getSlot(4).getItem();
            stacks[41] = container.getSlot(5).getItem();
            stacks[42] = container.getSlot(6).getItem();
            // no upload: the menu's slots already live on the server (an old client copy sent here deleted items)
         }
      }
   }

   @Override
   public void extractBackground(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTicks) {
      super.extractBackground(graphics, mouseX, mouseY, partialTicks);
      graphics.blit(RenderPipelines.GUI_TEXTURED, GUI_TEXTURE, this.width / 2 - 88, this.height / 2 - 7 - 24, 80.0F, 142.0F, 176, 114, 256, 256);
      TrophyFrames.draw(graphics, this.menu, this.leftPos, this.topPos, this.lunaEntity);
   }

   @Override
   protected void extractTooltip(GuiGraphicsExtractor graphics, int mouseX, int mouseY) {
      super.extractTooltip(graphics, mouseX, mouseY);
      TrophyFrames.tooltip(graphics, this.menu, this.leftPos, this.topPos, this.lunaEntity, mouseX, mouseY);
   }
}
