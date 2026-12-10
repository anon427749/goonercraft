package com.goonercraft.client.gui;

import com.goonercraft.item.DickSlot;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;

/// Draws the frame of the [DickSlot] on the inventory backgrounds (their textures have none there): right after the
/// background, before the slots.
public class DickSlotFrame {
   private static final int DARK = 0xFF373737;
   private static final int FILL = 0xFF8B8B8B;
   private static final int LIGHT = 0xFFFFFFFF;

   @SubscribeEvent
   public void onBackground(ScreenEvent.Render.Background event) {
      net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getInstance();
      if (mc.player != null && com.goonercraft.genderfluid.GenderFluid.girlOf(mc.player) != null) {
         return;   // a girl has no condom slot
      }

      if (event.getScreen() instanceof InventoryScreen screen) {
         frame(event.getGuiGraphics(), screen, DickSlot.X, DickSlot.Y);
      } else if (event.getScreen() instanceof CreativeModeInventoryScreen screen && screen.isInventoryOpen()) {
         frame(event.getGuiGraphics(), screen, DickSlot.CREATIVE_X, DickSlot.CREATIVE_Y);
      }
   }

   /// A vanilla slot frame (18 x 18) around the 16 x 16 slot at x, y of the screen.
   private static void frame(GuiGraphicsExtractor graphics, AbstractContainerScreen<?> screen, int x, int y) {
      int x0 = screen.getLeftPos() + x - 1;
      int y0 = screen.getTopPos() + y - 1;
      graphics.fill(x0, y0, x0 + 18, y0 + 18, FILL);
      graphics.fill(x0, y0, x0 + 17, y0 + 1, DARK);
      graphics.fill(x0, y0, x0 + 1, y0 + 17, DARK);
      graphics.fill(x0 + 1, y0 + 17, x0 + 18, y0 + 18, LIGHT);
      graphics.fill(x0 + 17, y0 + 1, x0 + 18, y0 + 18, LIGHT);
   }
}
