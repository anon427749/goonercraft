package com.goonercraft.client.genderfluid;

import com.goonercraft.genderfluid.GenderFluid;
import com.goonercraft.Main;
import com.goonercraft.client.gui.ui.UiButton;
import com.goonercraft.client.gui.ui.UiDraw;
import com.goonercraft.client.gui.ui.UiTheme;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.LivingEntity;

/// The Gender Fluid picker ([GenderFluid]): the girls with scenes as a list on the left, the one under the mouse (or
/// picked) shown turning on the right, "Become her" and "Stay as I am" below. Doesn't pause.
public class GenderFluidScreen extends Screen {
   static final int COLS = 2;
   static final int CELL_W = 78;
   static final int ROW_W = COLS * (CELL_W + 2) - 2;
   static final int ROW_H = 16;
   static final int PREVIEW_W = 120;
   int px;
   int py;
   int panelW;
   int panelH;
   String picked = GenderFluid.GIRLS[0];
   /// "Become her", "Become him" for Elliot (follows the pick).
   UiButton become;
   String hovered;
   final Map<String, LivingEntity> previews = new HashMap<>();

   public GenderFluidScreen() {
      super(Component.translatable("goonercraft.genderfluid.title"));
   }

   @Override
   protected void init() {
      int rows = (GenderFluid.GIRLS.length + COLS - 1) / COLS;
      this.panelW = ROW_W + PREVIEW_W + 24;
      this.panelH = Math.max(rows * (ROW_H + 2) + 34, 190);
      this.px = (this.width - this.panelW) / 2;
      this.py = Math.max(6, (this.height - this.panelH) / 2);
      for (int i = 0; i < GenderFluid.GIRLS.length; i++) {
         String id = GenderFluid.GIRLS[i];
         this.addRenderableWidget(new UiButton(this.cellX(i), this.cellY(i), CELL_W, ROW_H, Component.translatable("entity.goonercraft." + id),
            () -> this.picked = id));
      }

      int bx = this.px + ROW_W + 16;
      this.become = new UiButton(bx, this.py + this.panelH - 46, PREVIEW_W, 18, Component.translatable(com.goonercraft.girl.Pronouns.key(this.picked, "goonercraft.genderfluid.become")), () -> {
         GenderFluidClient.choose(this.picked);
         this.onClose();
      }).style(UiButton.Style.PRIMARY);
      this.addRenderableWidget(this.become);
      this.addRenderableWidget(new UiButton(bx, this.py + this.panelH - 24, PREVIEW_W, 18, Component.translatable("goonercraft.genderfluid.stay"), this::onClose));
   }

   int cellX(int i) {
      return this.px + 8 + (i % COLS) * (CELL_W + 2);
   }

   int cellY(int i) {
      return this.py + 24 + (i / COLS) * (ROW_H + 2);
   }

   @Override
   public boolean isPauseScreen() {
      return false;
   }

   @Override
   public void extractBackground(GuiGraphicsExtractor g, int mouseX, int mouseY, float a) {
      g.fill(0, 0, this.width, this.height, UiTheme.SHADE);
   }

   @Override
   public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float a) {
      UiDraw.frame(g, this.px, this.py, this.panelW, this.panelH);
      UiDraw.text(g, I18n.get("goonercraft.genderfluid.title"), this.px + 8, this.py + 8, UiTheme.ACCENT_HI);
      this.hovered = null;
      for (int i = 0; i < GenderFluid.GIRLS.length; i++) {
         int x = this.cellX(i);
         int y = this.cellY(i);
         if (mouseX >= x && mouseX < x + CELL_W && mouseY >= y && mouseY < y + ROW_H) {
            this.hovered = GenderFluid.GIRLS[i];
         }
      }

      super.extractRenderState(g, mouseX, mouseY, a);
      if (this.become != null) {
         this.become.setMessage(Component.translatable(com.goonercraft.girl.Pronouns.key(this.picked, "goonercraft.genderfluid.become")));
      }

      String shown = this.hovered != null ? this.hovered : this.picked;
      int bx = this.px + ROW_W + 16;
      int wellTop = this.py + 24;
      int wellBottom = this.py + this.panelH - 52;
      UiDraw.well(g, bx, wellTop, PREVIEW_W, wellBottom - wellTop);
      for (int i = 0; i < GenderFluid.GIRLS.length; i++) {   // the picked one marked in the list
         if (GenderFluid.GIRLS[i].equals(this.picked)) {
            int x = this.cellX(i);
            int y = this.cellY(i);
            g.fill(x, y + ROW_H, x + CELL_W, y + ROW_H + 1, UiTheme.ACCENT);
         }
      }

      LivingEntity preview = this.preview(shown);
      if (preview != null) {
         // fitted in the well above her name, turning slowly
         float spin = 20.0F + (float)Math.sin(net.minecraft.util.Util.getMillis() / 1400.0) * 18.0F;
         UiDraw.entity(g, bx, wellTop, PREVIEW_W, wellBottom - wellTop - 14, preview, spin, 1.0F);
      }

      UiDraw.centeredText(g, I18n.get("entity.goonercraft." + shown), bx + PREVIEW_W / 2, wellBottom - 12, UiTheme.TEXT);
   }

   /// A girl of this type for the preview (made once, never added to the world).
   LivingEntity preview(String id) {
      return this.previews.computeIfAbsent(id, key -> {
         Minecraft mc = Minecraft.getInstance();
         try {
            Entity entity = BuiltInRegistries.ENTITY_TYPE.getOptional(Identifier.fromNamespaceAndPath(Main.MODID, key))
               .map(type -> type.create(mc.level, EntitySpawnReason.LOAD)).orElse(null);
            if (!(entity instanceof LivingEntity living)) {
               return null;
            }

            // never in the world, but the renderer asks for its id (held item models): a negative one of its own
            living.setId(-1000 - this.previews.size());
            return living;
         } catch (RuntimeException ex) {
            Main.LOGGER.warn("[genderfluid] no preview of {}: {}", key, ex.toString());
            return null;
         }
      });
   }
}
