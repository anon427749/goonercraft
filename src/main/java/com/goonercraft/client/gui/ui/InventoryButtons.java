package com.goonercraft.client.gui.ui;

import com.goonercraft.Main;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ScreenEvent;

/// Grey Minecraft buttons with our icons, in a column right of the player's inventory (over it while potion effects use
/// that spot): the mod's window on its index, the "You" panel, the controls and the settings ([UiWindowScreen],
/// [YouScreen]). They follow the panel when the recipe book moves it. The creative inventory gets them too.
@EventBusSubscriber(modid = Main.MODID, value = Dist.CLIENT)
public final class InventoryButtons {
   private static final int SIZE = 20;
   private static final int GAP = 2;
   private static final List<IconButton> BUTTONS = new ArrayList<>();

   private InventoryButtons() {
   }

   @SubscribeEvent
   public static void onInit(ScreenEvent.Init.Post event) {
      AbstractContainerScreen<?> screen = inventory(event.getScreen());
      if (screen == null) {
         return;
      }

      BUTTONS.clear();
      add(event, "index", "goonercraft.ui.index", () -> UiWindowScreen.open(UiWindowScreen.INDEX));
      add(event, "you", "goonercraft.ui.you", YouScreen::open);
      add(event, "girls", "goonercraft.ui.map", () -> UiWindowScreen.open(UiWindowScreen.MAP));
      add(event, "controls", "goonercraft.ui.controls", () -> UiWindowScreen.open(UiWindowScreen.CONTROLS));
      add(event, "settings", "goonercraft.ui.settings", () -> UiWindowScreen.open(UiWindowScreen.SETTINGS));
      place(screen);
   }

   @SubscribeEvent
   public static void onRender(ScreenEvent.Render.Pre event) {
      AbstractContainerScreen<?> screen = inventory(event.getScreen());
      if (screen != null) {
         place(screen);
      }
   }

   /// The player's inventory, survival or creative; null for any other screen.
   private static AbstractContainerScreen<?> inventory(net.minecraft.client.gui.screens.Screen screen) {
      return screen instanceof InventoryScreen || screen instanceof CreativeModeInventoryScreen ? (AbstractContainerScreen<?>)screen : null;
   }

   private static void add(ScreenEvent.Init.Post event, String icon, String key, Runnable open) {
      IconButton button = new IconButton(Identifier.fromNamespaceAndPath(Main.MODID, "inventory/" + icon), Component.translatable(key), () -> {
         Minecraft.getInstance().player.closeContainer();
         open.run();
      });
      BUTTONS.add(button);
      event.addListener(button);
   }

   /// A column right of the panel; while potion effects show there (Minecraft draws them in that spot), a row along the
   /// panel's top edge instead, right aligned.
   private static void place(AbstractContainerScreen<?> screen) {
      Minecraft mc = Minecraft.getInstance();
      boolean effects = mc.player != null && mc.player.getActiveEffects().stream().anyMatch(net.neoforged.neoforge.client.ClientHooks::shouldRenderEffect);
      int x = screen.getLeftPos() + screen.getImageWidth() + 3;
      int y = screen.getTopPos() + 4;
      if (effects) {
         x = screen.getLeftPos() + screen.getImageWidth() - BUTTONS.size() * (SIZE + GAP) + GAP;
         y = screen.getTopPos() - SIZE - 2;
      }

      for (IconButton button : BUTTONS) {
         button.setPosition(x, y);
         if (effects) {
            x += SIZE + GAP;
         } else {
            y += SIZE + GAP;
         }
      }
   }

   /// A plain grey button (Minecraft's own sprite) with our 16 x 16 icon on it
   /// (`textures/gui/sprites/inventory/<name>.png`); its name as tooltip.
   static final class IconButton extends Button {
      private final Identifier icon;

      IconButton(Identifier icon, Component name, Runnable onPress) {
         super(0, 0, SIZE, SIZE, Component.empty(), button -> onPress.run(), DEFAULT_NARRATION);
         this.icon = icon;
         this.setTooltip(Tooltip.create(name));
      }

      @Override
      protected void extractContents(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float a) {
         this.extractDefaultSprite(graphics);
         graphics.blitSprite(net.minecraft.client.renderer.RenderPipelines.GUI_TEXTURED, this.icon, this.getX() + 2, this.getY() + 2, 16, 16);
      }
   }
}
