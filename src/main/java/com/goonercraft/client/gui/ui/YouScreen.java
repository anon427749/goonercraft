package com.goonercraft.client.gui.ui;

import com.goonercraft.ClientConfig;
import com.goonercraft.item.CondomItem;
import com.goonercraft.item.DickSlot;
import com.goonercraft.client.self.SelfActions;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.common.ModConfigSpec;

/// The "You" panel (key U, [UiKeys#YOU]): the player's own actions and settings in one small window at the right -
/// Masturbate ([SelfActions#startMasturbate], also key M), the "show own dick" and "jiggle" toggles
/// ([ClientConfig#SHOW_OWN_DICK], [ClientConfig#DICK_JIGGLE]; saved), the condom in the dick slot with its loads.
/// Doesn't pause; the world stays visible behind it.
public class YouScreen extends Screen {
   private static final int WIDTH = 132;
   private static final int HEIGHT = 126;
   private int px;
   private int py;

   public YouScreen() {
      super(Component.translatable("goonercraft.ui.you"));
   }

   public static void open() {
      Minecraft.getInstance().gui.setScreen(new YouScreen());
   }

   /// He is a girl right now (Gender Fluid): no dick, so nothing of it here.
   private boolean girl() {
      return this.minecraft != null && this.minecraft.player != null
         && com.goonercraft.genderfluid.GenderFluid.girlOf(this.minecraft.player) != null;
   }

   /// As a girl: whether she has a solo scene (then the button starts it).
   private boolean girlSolo() {
      com.goonercraft.entity.BaseGirlEntity girl = this.minecraft == null || this.minecraft.player == null ? null
         : com.goonercraft.genderfluid.GenderFluid.girlOf(this.minecraft.player);
      return girl != null && girl.scenes().named("solo") != null && !com.goonercraft.genderfluid.GenderFluid.busy(girl);
   }

   private int toggleY(int row) {
      return this.py + 46 + row * 15;
   }

   @Override
   protected void init() {
      this.px = this.width - WIDTH - 8;
      this.py = Math.max(8, (this.height - HEIGHT) / 2 - 20);
      boolean girl = this.girl();
      UiButton masturbate = new UiButton(this.px + 6, this.py + 20, WIDTH - 12, 18,
         Component.translatable(girl && !this.girlSolo() ? "goonercraft.ui.you.as_girl" : "goonercraft.ui.you.masturbate"), () -> {
         this.onClose();
         SelfActions.startMasturbate();
      }).style(UiButton.Style.PRIMARY);
      masturbate.active = !SelfActions.active() && (!girl || this.girlSolo());
      this.addRenderableWidget(masturbate);
   }

   @Override
   public boolean isPauseScreen() {
      return false;
   }

   @Override
   public void extractBackground(GuiGraphicsExtractor g, int mouseX, int mouseY, float a) {
   }

   @Override
   public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float a) {
      UiDraw.frame(g, this.px, this.py, WIDTH, HEIGHT);
      UiDraw.text(g, I18n.get("goonercraft.ui.you"), this.px + 7, this.py + 7, UiTheme.ACCENT_HI);
      boolean girl = this.girl();
      this.toggleRow(g, 0, I18n.get("goonercraft.ui.you.show_dick"), ClientConfig.SHOW_OWN_DICK.get() && !girl, mouseX, mouseY, !girl);
      this.toggleRow(g, 1, I18n.get("goonercraft.ui.you.jiggle"), ClientConfig.DICK_JIGGLE.get() && !girl, mouseX, mouseY, !girl);
      this.toggleRow(g, 2, I18n.get("goonercraft.ui.you.show_quest"), ClientConfig.SHOW_QUEST.get(), mouseX, mouseY, true);
      this.toggleRow(g, 3, I18n.get("goonercraft.ui.you.bond_level"), ClientConfig.SHOW_BOND_LEVEL.get(), mouseX, mouseY, true);
      int y = this.toggleY(4) + 2;
      UiDraw.text(g, I18n.get("goonercraft.ui.you.condom"), this.px + 7, y + 2, UiTheme.TEXT);
      ItemStack worn = this.minecraft.player == null || girl ? ItemStack.EMPTY : DickSlot.worn(this.minecraft.player);
      String state;
      int color;
      if (worn.isEmpty()) {
         state = I18n.get("goonercraft.ui.you.condom_none");
         color = UiTheme.DISABLED;
      } else {
         int loads = CondomItem.fills(worn);
         state = loads == 0 ? I18n.get("goonercraft.ui.you.condom_fresh") : loads + "/" + CondomItem.WORN_OUT;
         color = loads >= CondomItem.WORN_OUT ? UiTheme.BAD : loads >= CondomItem.RISKY ? UiTheme.GOLD : UiTheme.GOOD;
      }

      int cw = UiDraw.chipWidth(worn, state);
      UiDraw.chip(g, this.px + WIDTH - 7 - cw, y, worn, state, color);
      super.extractRenderState(g, mouseX, mouseY, a);
   }

   private void toggleRow(GuiGraphicsExtractor g, int row, String label, boolean on, int mouseX, int mouseY, boolean usable) {
      int y = this.toggleY(row);
      if (usable && UiTab.inside(mouseX, mouseY, this.px + 4, y - 2, WIDTH - 8, 14)) {
         g.fill(this.px + 4, y - 2, this.px + WIDTH - 4, y + 12, UiTheme.ROW);
      }

      UiDraw.text(g, label, this.px + 7, y + 1, usable ? UiTheme.TEXT : UiTheme.DISABLED);
      UiDraw.toggle(g, this.px + WIDTH - 27, y, on);
   }

   @Override
   public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
      for (int row = this.girl() ? 2 : 0; row < 4; row++) {
         int y = this.toggleY(row);
         if (UiTab.inside(event.x(), event.y(), this.px + 4, y - 2, WIDTH - 8, 14)) {
            flip(row == 0 ? ClientConfig.SHOW_OWN_DICK : row == 1 ? ClientConfig.DICK_JIGGLE : row == 2 ? ClientConfig.SHOW_QUEST : ClientConfig.SHOW_BOND_LEVEL);
            UiSounds.click();
            return true;
         }
      }

      return super.mouseClicked(event, doubleClick);
   }

   static void flip(ModConfigSpec.BooleanValue value) {
      value.set(!value.get());
      value.save();
   }

   @Override
   public boolean keyPressed(KeyEvent event) {
      if (UiKeys.YOU != null && UiKeys.YOU.matches(event)) {
         this.onClose();
         return true;
      }

      return super.keyPressed(event);
   }
}
