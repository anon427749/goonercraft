package com.goonercraft.client.gui;

import com.goonercraft.client.compat.PortGuiDraw;
import com.goonercraft.entity.DataSceneGirlEntity;
import com.goonercraft.scene.SceneDefinition;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.client.event.RenderGuiLayerEvent;

/// CLIENT: what a scene step puts on the partner's screen (scene file `overlay` and `use_hint`, [SceneDefinition.Step]):
/// a texture over the whole screen (the enderwoman's carved pumpkin: what wearing one looks like) and, while his right
/// click does something in this step, a hint at the bottom ("Right click: take the pumpkin off"). The overlay fades in
/// and out over a few frames so a step change doesn't flash it.
public class SceneOverlayHud {
   static final float FADE_MS = 220.0F;
   Identifier shownOverlay;
   float alpha;
   long last;

   @SubscribeEvent
   public void onRender(RenderGuiLayerEvent.Post event) {
      if (!PortGuiLayers.isTextLayer(event)) {
         return;
      }

      Minecraft mc = Minecraft.getInstance();
      SceneDefinition.Step step = DataSceneGirlEntity.localStep();
      long now = System.currentTimeMillis();
      float dt = this.last == 0L ? 0.0F : Math.min(100.0F, now - this.last);
      this.last = now;
      boolean firstPerson = mc.options.getCameraType().isFirstPerson();
      if (step != null && step.overlay != null && firstPerson) {
         this.shownOverlay = Identifier.parse(step.overlay);
         this.alpha = Math.min(1.0F, this.alpha + dt / FADE_MS);
      } else {
         this.alpha = Math.max(0.0F, this.alpha - dt / FADE_MS);
      }

      GuiGraphicsExtractor g = event.getGuiGraphics();
      int w = g.guiWidth();
      int h = g.guiHeight();
      if (this.alpha > 0.0F && this.shownOverlay != null) {
         int a = Math.round(this.alpha * 255.0F);
         g.blit(net.minecraft.client.renderer.RenderPipelines.GUI_TEXTURED, this.shownOverlay, 0, 0, 0.0F, 0.0F, w, h, w, h, a << 24 | 0xFFFFFF);
      }

      if (step != null && step.use != null && step.useHint != null && !mc.gui.hud.isHidden()) {
         String text = Component.translatable(step.useHint).getString();
         float pulse = 0.75F + 0.25F * (float)Math.sin(now / 260.0);
         int color = Math.round(pulse * 255.0F) << 24 | 0xE7B8FF;
         PortGuiDraw.drawCenteredString(g, text, w / 2, h / 2 + 28, color);   // under the crosshair, clear of the chat
      }
   }
}
