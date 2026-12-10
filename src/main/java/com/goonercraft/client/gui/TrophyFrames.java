package com.goonercraft.client.gui;

import com.goonercraft.menu.GirlInventorySlot;
import com.goonercraft.entity.AbstractGirlNpcEntity;
import com.goonercraft.entity.BaseGirlEntity;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;

/// The pockets the 1.12 texture of the girl equipment screens ([GirlInventoryContainerGui], [GirlInventoryContainerGui2])
/// has no room for, small panels of their own next to it (a vanilla panel: black outline with cut corners, light
/// top-left, dark bottom-right): her condom garter right of it, level with the three rows of the player's inventory,
/// one slot under the other ([GirlInventorySlot#trophySlots] at [#X], [#Y]); her quiver left of it ([#QUIVER_X]).
/// Until her bond has offered the garter its slots show locked, and say why on hover.
public final class TrophyFrames {
   /// The first slot (menu coordinates), the others 18 below.
   public static final int X = 186;
   public static final int Y = 84;
   /// The quiver's slot (menu coordinates), left of the panel.
   public static final int QUIVER_X = -26;
   public static final int QUIVER_Y = 84;
   private static final int OUTLINE = 0xFF000000;
   private static final int PLATE = 0xFFC6C6C6;
   private static final int PLATE_LIGHT = 0xFFFFFFFF;
   private static final int PLATE_DARK = 0xFF555555;
   private static final int DARK = 0xFF373737;
   private static final int FILL = 0xFF8B8B8B;
   private static final int LIGHT = 0xFFFFFFFF;
   private static final int LOCK = 0xFF3F3F3F;
   private static final int LOCK_LIGHT = 0xFF6F6F6F;

   private TrophyFrames() {
   }

   /// Draws the pockets and their slot frames (after the background texture, before the slots): the garter if she has
   /// one (locked when the menu has no slots for it), the quiver if the menu has its slot.
   public static void draw(GuiGraphicsExtractor graphics, AbstractContainerMenu menu, int leftPos, int topPos, BaseGirlEntity girl) {
      boolean garter = has(menu, GirlInventorySlot.SlotType.TROPHY);
      if (garter || garterLocked(menu, girl)) {
         int rows = AbstractGirlNpcEntity.TROPHY_COUNT;
         pocket(graphics, leftPos + X - 8, topPos + Y - 8, leftPos + X + 16 + 8, topPos + Y + (rows - 1) * 18 + 16 + 8);
         for (int i = 0; i < rows; i++) {
            frame(graphics, leftPos + X, topPos + Y + i * 18);
            if (!garter) {
               lock(graphics, leftPos + X + 4, topPos + Y + i * 18 + 3);
            }
         }
      }

      if (has(menu, GirlInventorySlot.SlotType.ARROW)) {
         pocket(graphics, leftPos + QUIVER_X - 8, topPos + QUIVER_Y - 8, leftPos + QUIVER_X + 16 + 8, topPos + QUIVER_Y + 16 + 8);
         frame(graphics, leftPos + QUIVER_X, topPos + QUIVER_Y);
      }
   }

   /// Over a locked garter slot: why it is locked (after the screen's own tooltips).
   public static void tooltip(GuiGraphicsExtractor graphics, AbstractContainerMenu menu, int leftPos, int topPos, BaseGirlEntity girl, int mouseX, int mouseY) {
      if (!garterLocked(menu, girl) || mouseX < leftPos + X - 1 || mouseX >= leftPos + X + 17
         || mouseY < topPos + Y - 1 || mouseY >= topPos + Y + (AbstractGirlNpcEntity.TROPHY_COUNT - 1) * 18 + 17) {
         return;
      }

      graphics.setTooltipForNextFrame(Minecraft.getInstance().font, List.of(
         Component.translatable("goonercraft.bond.garter").getVisualOrderText(),
         Component.translatable(com.goonercraft.girl.Pronouns.key(girl, "goonercraft.bond.garter.locked"), girl.getName(),
            com.goonercraft.progress.Bond.name(com.goonercraft.progress.Bond.GARTER)).withStyle(net.minecraft.ChatFormatting.GRAY).getVisualOrderText()),
         mouseX, mouseY);
   }

   /// She has a garter but hasn't offered it to him yet (the menu then has no slots for it).
   static boolean garterLocked(AbstractContainerMenu menu, BaseGirlEntity girl) {
      Player player = Minecraft.getInstance().player;
      return girl instanceof AbstractGirlNpcEntity npc && player != null && !has(menu, GirlInventorySlot.SlotType.TROPHY)
         && npc.inventory.getSlots() >= AbstractGirlNpcEntity.TROPHY_FIRST + AbstractGirlNpcEntity.TROPHY_COUNT;
   }

   private static boolean has(AbstractContainerMenu menu, GirlInventorySlot.SlotType type) {
      return menu.slots.stream().anyMatch(slot -> slot instanceof GirlInventorySlot girlSlot && girlSlot.slotType == type && !girlSlot.locked);
   }

   private static void pocket(GuiGraphicsExtractor graphics, int x0, int y0, int x1, int y1) {
      graphics.fill(x0 + 1, y0, x1 - 1, y0 + 1, OUTLINE);
      graphics.fill(x0 + 1, y1 - 1, x1 - 1, y1, OUTLINE);
      graphics.fill(x0, y0 + 1, x0 + 1, y1 - 1, OUTLINE);
      graphics.fill(x1 - 1, y0 + 1, x1, y1 - 1, OUTLINE);
      graphics.fill(x0 + 1, y0 + 1, x1 - 1, y1 - 1, PLATE);
      graphics.fill(x0 + 1, y0 + 1, x1 - 3, y0 + 3, PLATE_LIGHT);
      graphics.fill(x0 + 1, y0 + 1, x0 + 3, y1 - 3, PLATE_LIGHT);
      graphics.fill(x0 + 3, y1 - 3, x1 - 1, y1 - 1, PLATE_DARK);
      graphics.fill(x1 - 3, y0 + 3, x1 - 1, y1 - 1, PLATE_DARK);
   }

   /// A vanilla slot frame (18 x 18) around the 16 x 16 slot at x, y (like [DickSlotFrame]).
   static void frame(GuiGraphicsExtractor graphics, int x, int y) {
      int x0 = x - 1;
      int y0 = y - 1;
      graphics.fill(x0, y0, x0 + 18, y0 + 18, FILL);
      graphics.fill(x0, y0, x0 + 17, y0 + 1, DARK);
      graphics.fill(x0, y0, x0 + 1, y0 + 17, DARK);
      graphics.fill(x0 + 1, y0 + 17, x0 + 18, y0 + 18, LIGHT);
      graphics.fill(x0 + 17, y0 + 1, x0 + 18, y0 + 18, LIGHT);
   }

   /// A small padlock (8 x 10) at x, y: shackle over a body with a keyhole.
   static void lock(GuiGraphicsExtractor graphics, int x, int y) {
      graphics.fill(x + 2, y, x + 6, y + 1, LOCK);
      graphics.fill(x + 1, y + 1, x + 2, y + 4, LOCK);
      graphics.fill(x + 6, y + 1, x + 7, y + 4, LOCK);
      graphics.fill(x, y + 4, x + 8, y + 10, LOCK);
      graphics.fill(x + 1, y + 5, x + 7, y + 6, LOCK_LIGHT);
      graphics.fill(x + 3, y + 6, x + 5, y + 9, 0xFF1A1A1A);
   }
}
