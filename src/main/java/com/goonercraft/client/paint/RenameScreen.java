package com.goonercraft.client.paint;

import com.goonercraft.client.gui.ui.UiDraw;
import com.goonercraft.client.gui.ui.UiTheme;
import com.goonercraft.entity.BaseGirlEntity;
import com.goonercraft.networking.PacketHandler;
import com.goonercraft.networking.PaintPacket;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.network.chat.Component;

/// A Devoted girl's new name (her menu's name button next to the bond bar, [com.goonercraft.client.gui.LookTabs]): a
/// text field with her name, Done, her own name back, and the toggle for the bond level after girls' names
/// ([com.goonercraft.ClientConfig#SHOW_BOND_LEVEL], the same setting as in Settings). Sent to the server
/// ([PaintPacket#RENAME]); closing returns to her menu.
public class RenameScreen extends Screen implements com.goonercraft.client.gui.GirlScreen {
   private final BaseGirlEntity girl;
   private final Screen back;
   private EditBox field;
   /// The window's corner (the skin picker's window size).
   private int windowX;
   private int windowY;

   public RenameScreen(BaseGirlEntity girl, Screen back) {
      super(Component.translatable(com.goonercraft.girl.Pronouns.key(girl, "goonercraft.rename.title")));
      this.girl = girl;
      this.back = back;
   }

   @Override
   public boolean isPauseScreen() {
      return false;
   }

   @Override
   protected void init() {
      this.windowX = (this.width - com.goonercraft.client.gui.LookTabs.WIDTH) / 2;
      this.windowY = Math.max(4, (this.height - com.goonercraft.client.gui.LookTabs.MIN_HEIGHT) / 2);
      // right of her preview (the left column, as on the Skin tab)
      int cx = this.windowX + UiTheme.PAD + 100 + UiTheme.GAP + (com.goonercraft.client.gui.LookTabs.WIDTH - 2 * UiTheme.PAD - 100 - UiTheme.GAP) / 2;
      int cy = this.windowY + com.goonercraft.client.gui.LookTabs.MIN_HEIGHT / 2;
      String before = this.field != null ? this.field.getValue()
         : this.girl.hasCustomName() ? this.girl.getCustomName().getString() : this.girl.getEffectiveDisplayName();   // (Galath's shows her master's tag too)
      this.field = new EditBox(this.font, cx - 80, cy - 10, 160, 20, this.title);
      this.field.setMaxLength(PaintPacket.MAX_NAME);
      this.field.setValue(before);
      this.addRenderableWidget(this.field);
      this.setInitialFocus(this.field);
      this.addRenderableWidget(new com.goonercraft.client.gui.ui.UiButton(cx - 80, cy + 16, 78, 18, Component.translatable("goonercraft.rename.done"),
         () -> this.done(this.field.getValue())).style(com.goonercraft.client.gui.ui.UiButton.Style.PRIMARY));
      this.addRenderableWidget(new com.goonercraft.client.gui.ui.UiButton(cx + 2, cy + 16, 78, 18,
         Component.translatable(com.goonercraft.girl.Pronouns.key(this.girl, "goonercraft.rename.reset")), () -> this.done("")));
      boolean shown = com.goonercraft.ClientConfig.SHOW_BOND_LEVEL.get();
      this.addRenderableWidget(new com.goonercraft.client.gui.ui.UiButton(cx - 80, cy + 40, 160, 18,
         Component.translatable(shown ? "goonercraft.rename.level_on" : "goonercraft.rename.level_off"), () -> {
            com.goonercraft.ClientConfig.SHOW_BOND_LEVEL.set(!shown);
            com.goonercraft.ClientConfig.SHOW_BOND_LEVEL.save();
            this.rebuildWidgets();
         }).style(shown ? com.goonercraft.client.gui.ui.UiButton.Style.PRIMARY : com.goonercraft.client.gui.ui.UiButton.Style.NORMAL));
   }

   @Override
   public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float a) {
      int x = this.windowX;
      int y = this.windowY;
      com.goonercraft.client.gui.LookTabs.window(g, this.width, this.height, x, y, com.goonercraft.client.gui.LookTabs.WIDTH,
         com.goonercraft.client.gui.LookTabs.MIN_HEIGHT);   // the mod's window, as her skin picker

      UiDraw.text(g, this.title.getString(), x + UiTheme.PAD, y + UiTheme.PAD, UiTheme.ACCENT_HI);
      UiDraw.centeredText(g, this.girl.getName().getString(), this.field.getX() + this.field.getWidth() / 2, this.field.getY() - 14, UiTheme.MUTED);
      int px = x + UiTheme.PAD;
      int py = y + UiTheme.PAD + 14;
      float spin = 20.0F + (float)Math.sin(net.minecraft.util.Util.getMillis() / 1400.0) * 25.0F;
      UiDraw.entityBox(g, px, py, 100, y + com.goonercraft.client.gui.LookTabs.MIN_HEIGHT - UiTheme.PAD - py, this.girl, spin, 1.0F);
      super.extractRenderState(g, mouseX, mouseY, a);
   }

   @Override
   public void extractBackground(GuiGraphicsExtractor g, int mouseX, int mouseY, float a) {
   }

   @Override
   public boolean keyPressed(KeyEvent event) {
      int key = event.key();
      if (key == com.mojang.blaze3d.platform.InputConstants.KEY_RETURN || key == com.mojang.blaze3d.platform.InputConstants.KEY_NUMPADENTER) {
         this.done(this.field.getValue());
         return true;
      }

      return super.keyPressed(event);
   }

   private void done(String name) {
      PacketHandler.networkWrapper.sendToServer(PaintPacket.rename(this.girl.getId(), name));
      Minecraft.getInstance().gui.setScreen(this.back);
   }

   @Override
   public void onClose() {
      Minecraft.getInstance().gui.setScreen(this.back);
   }


   @Override
   public BaseGirlEntity screenGirl() {
      return this.girl;
   }
}
