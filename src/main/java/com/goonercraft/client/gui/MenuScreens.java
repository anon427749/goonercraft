package com.goonercraft.client.gui;

import com.goonercraft.menu.GuiHandler;
import net.neoforged.neoforge.client.event.RegisterMenuScreensEvent;

/// Client: the screens of the mod's menus (the menus themselves are common: menu.GuiHandler).
public final class MenuScreens {
   private MenuScreens() {
   }

   /// Menu -> screen bindings (was `GuiHandler.getClientGuiElement`).
   public static void register(RegisterMenuScreensEvent event) {
      event.register(GuiHandler.PORT_EQUIPMENT_MENU.get(), GirlInventoryContainerGui2::new);
      event.register(GuiHandler.PORT_EQUIPMENT_ROD_MENU.get(), GirlInventoryContainerGui::new);
      event.register(GuiHandler.PORT_INVENTORY_MENU.get(), ChestContainerGui::new);
   }
}
