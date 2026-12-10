package com.goonercraft.client.gui.ui;

import com.goonercraft.client.ClientProxy;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.network.chat.Component;

/// The window's Controls tab: the mod's keys as they are bound now (its key mappings, changed in Minecraft's own
/// Controls screen), then the keys of a scene and of a girl's menu, each as a key plate with what it does.
public class ControlsTab extends UiTab {
   private static final int ROW = 17;
   private int scroll;

   @Override
   public Component title() {
      return Component.translatable("goonercraft.ui.controls");
   }

   @Override
   public String icon() {
      return "controls";   // a key cap
   }

   /// (key, what it does) rows; a row with a null key is a heading, one with an empty key a note.
   static List<String[]> rows() {
      Minecraft mc = Minecraft.getInstance();
      List<String[]> rows = new ArrayList<>();
      rows.add(new String[]{null, I18n.get("goonercraft.ui.controls.mod")});
      for (KeyMapping key : mc.options.keyMappings) {
         if (key.getCategory() == ClientProxy.PORT_KEY_CATEGORY) {
            rows.add(new String[]{key.getTranslatedKeyMessage().getString(), I18n.get(key.getName())});
         }
      }

      rows.add(new String[]{null, I18n.get("goonercraft.ui.controls.scene")});
      rows.add(new String[]{mc.options.keyShift.getTranslatedKeyMessage().getString(), I18n.get("goonercraft.ui.controls.faster")});
      rows.add(new String[]{"", I18n.get("goonercraft.ui.controls.edge")});
      rows.add(new String[]{mc.options.keyTogglePerspective.getTranslatedKeyMessage().getString(), I18n.get("goonercraft.ui.scene.camera")});
      rows.add(new String[]{null, I18n.get("goonercraft.ui.controls.menu")});
      rows.add(new String[]{"1-9", I18n.get("goonercraft.ui.controls.pick")});
      rows.add(new String[]{I18n.get("goonercraft.ui.controls.enter"), I18n.get("goonercraft.ui.controls.talk")});
      rows.add(new String[]{"W A S D", I18n.get("goonercraft.ui.controls.choose")});
      rows.add(new String[]{"", I18n.get("goonercraft.ui.controls.rebind")});
      return rows;
   }

   @Override
   public void render(GuiGraphicsExtractor g, int mouseX, int mouseY, float a) {
      List<String[]> rows = rows();
      int max = Math.max(0, rows.size() * ROW - this.h);
      this.scroll = Math.max(0, Math.min(max, this.scroll));
      g.enableScissor(this.x, this.y, this.x + this.w, this.y + this.h);
      int ry = this.y - this.scroll;
      for (String[] row : rows) {
         if (row[0] == null) {
            UiDraw.text(g, row[1], this.x + 2, ry + 4, UiTheme.ACCENT_HI);
         } else if (row[0].isEmpty()) {
            UiDraw.text(g, row[1], this.x + 2, ry + 6, UiTheme.MUTED);
         } else {
            int pw = UiDraw.plate(g, this.x + 6, ry, row[0], "", false);
            UiDraw.text(g, row[1], this.x + 6 + Math.max(pw, 60) + 8, ry + 3, UiTheme.TEXT);
         }

         ry += ROW;
      }

      g.disableScissor();
   }

   @Override
   public boolean mouseScrolled(double mouseX, double mouseY, double scroll) {
      this.scroll -= (int)(scroll * ROW);
      return true;
   }
}
