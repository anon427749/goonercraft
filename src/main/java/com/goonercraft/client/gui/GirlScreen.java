package com.goonercraft.client.gui;

import com.goonercraft.entity.BaseGirlEntity;
import net.minecraft.client.Minecraft;

/// A screen about one girl (her menu, her skins, drawing on her, her name): closed when she dies or is gone
/// ([#closeIfGone], every client tick). Her equipment menu closes from the server (ChestContainer#stillValid).
public interface GirlScreen {
   BaseGirlEntity screenGirl();

   /// CLIENT, every tick: the open girl screen is closed once its girl is dead or removed.
   static void closeIfGone() {
      Minecraft mc = Minecraft.getInstance();
      if (mc.gui.screen() instanceof GirlScreen screen) {
         BaseGirlEntity girl = screen.screenGirl();
         if (girl != null && (girl.isRemoved() || !girl.isAlive())) {
            mc.gui.screen().onClose();
         }
      }
   }
}
