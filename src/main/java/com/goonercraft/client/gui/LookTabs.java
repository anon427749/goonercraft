package com.goonercraft.client.gui;

import com.goonercraft.client.gui.ui.UiDraw;
import com.goonercraft.client.gui.ui.UiTheme;
import com.goonercraft.entity.BaseGirlEntity;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Player;

/// Her look windows: **Name** ([com.goonercraft.client.paint.RenameScreen], her menu's name button, a Devoted girl)
/// and **Skins** ([SkinPickerScreen], the Skins button under her equipment, a girl of a type skins fit). Two separate
/// windows of the same size and frame (the mod's dark window, [UiTheme]).
public final class LookTabs {
   /// The window both sit on (the skin picker's width and smallest height).
   public static final int WIDTH = SkinPickerScreen.WIDTH;
   public static final int MIN_HEIGHT = SkinPickerScreen.HEIGHT;

   private LookTabs() {
   }

   /// Whether this player may rename her: Devoted, or his bound boss girl (as her menu's name button).
   public static boolean nameOpen(Player player, BaseGirlEntity girl) {
      return com.goonercraft.entity.SlaveName.mayRename(player, girl);
   }

   /// Whether skins fit her type at all.
   public static boolean skinOpen(BaseGirlEntity girl) {
      return !com.goonercraft.reskin.GirlSkins.type(girl).isEmpty();
   }

   /// Her look window: the world dimmed, the mod's window frame.
   public static void window(GuiGraphicsExtractor g, int screenW, int screenH, int x, int y, int w, int h) {
      g.fill(0, 0, screenW, screenH, UiTheme.SHADE);
      UiDraw.frame(g, x, y, w, h);
   }

   /// The grey Skins button centred under her equipment screen's inventory (`centreX`, `top`: its top edge), or null when
   /// no skins fit her type. It closes the equipment (the server's menu with it) and opens her skin picker; the server
   /// checks he may dress her ([com.goonercraft.networking.SetGirlSkinPacket]).
   public static net.minecraft.client.gui.components.Button skinsButton(BaseGirlEntity girl, int centreX, int top) {
      if (girl == null || !skinOpen(girl)) {
         return null;
      }

      return net.minecraft.client.gui.components.Button.builder(Component.translatable("goonercraft.equipment.skins"), button -> {
         Player player = Minecraft.getInstance().player;
         if (player != null) {
            player.closeContainer();
            openSkins(player, girl);
         }
      }).bounds(centreX - 32, top, 64, 16).build();
   }

   /// Opens her skin picker (no skins fit her type: the player is told why).
   public static void openSkins(Player player, BaseGirlEntity girl) {
      if (!skinOpen(girl)) {
         player.sendOverlayMessage(Component.translatable("goonercraft.wand.no_skins", girl.getName()));
         return;
      }

      Minecraft.getInstance().gui.setScreen(new SkinPickerScreen(girl, player, null));
   }
}
