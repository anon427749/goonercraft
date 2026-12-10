package com.goonercraft.client.paint;

import com.goonercraft.client.gui.ui.UiDraw;
import com.goonercraft.client.gui.ui.UiTheme;
import com.goonercraft.entity.BaseGirlEntity;
import com.goonercraft.networking.PacketHandler;
import com.goonercraft.networking.PaintPacket;
import com.goonercraft.paint.Paint;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.network.chat.Component;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.world.phys.Vec3;

/// The marker's drawing mode on a Devoted girl (her menu's drawing button next to the bond bar): the camera circles
/// her (right drag turns, the wheel comes closer), her clothes are off while it is open, and the left click draws on
/// her body (a free line with the brush, the eraser, or a stamp where you click). A panel on the left: tools, the
/// stamps, the size, the colour (swatches and a hue / shade picker, black at first), undo, clear, save and cancel.
/// Save sends her new paint to the server ([PaintPacket]); closing returns to her menu.
public class PaintScreen extends Screen implements com.goonercraft.client.gui.GirlScreen {
   static final int BRUSH = 0, ERASER = 1, STAMP = 2;
   static final int PANEL_W = 118;
   static final int[] SWATCHES = {0xFF101010, 0xFFFFFFFF, 0xFFD01818, 0xFFFF5FA2, 0xFF8A2BE2, 0xFF1E5BD8, 0xFF1F9E3A, 0xFFF2C21B, 0xFFF07A12, 0xFF6B3A1E};
   /// Kept while the game runs: the next drawing starts with the same tool and colour.
   static int tool = BRUSH;
   static int color = 0xFF101010;
   static float hue = 0.0F, sat = 0.0F, val = 0.06F;
   static float size = 0.35F;   // 0..1 slider
   static int stamp = 0;
   static float stampTurn = 0.0F;

   private final BaseGirlEntity girl;
   private final Screen back;
   private Paint.Op stroke;
   private boolean turning;
   private boolean lifting;
   private double lastX, lastY;
   private boolean dragSize, dragTurn, dragHue, dragShade;
   private String message;
   private int messageTicks;

   public PaintScreen(BaseGirlEntity girl, Screen back) {
      super(Component.translatable("goonercraft.paint.title", girl.getName()));
      this.girl = girl;
      this.back = back;
   }

   public static void open(BaseGirlEntity girl, Screen back) {
      PacketHandler.networkWrapper.sendToServer(new PaintPacket(PaintPacket.BEGIN, girl.getId()));
      PaintClient.begin(girl);
      Minecraft.getInstance().gui.setScreen(new PaintScreen(girl, back));
   }

   @Override
   public boolean isPauseScreen() {
      return false;
   }

   @Override
   public void extractBackground(GuiGraphicsExtractor g, int mouseX, int mouseY, float a) {
      // the world shows: she is drawn on in it
   }

   // brush radius (blocks) and stamp width from the slider
   static float radius() {
      return 0.004F + size * size * 0.06F;
   }

   static float stampWidth() {
      return 0.08F + size * 0.55F;
   }

   // ------------------------------------------------------------------------------------------------ layout
   private int px() {
      return 6;
   }

   private int rowY(int row) {
      return 20 + row * 14;
   }

   static final int COLS = 4;

   private int stampCell() {
      return 25;
   }

   private int stampRowH() {
      return 15;
   }

   private int stampsY() {
      return 44;
   }

   private int stampX(int i) {
      return this.px() + i % COLS * (this.stampCell() + 2);
   }

   private int stampY(int i) {
      return this.stampsY() + i / COLS * this.stampRowH();
   }

   private int sizeY() {
      return this.stampsY() + (Paint.STAMPS.length + COLS - 1) / COLS * this.stampRowH() + 4;
   }

   private int turnY() {
      return this.sizeY() + 20;
   }

   private int swatchY() {
      return this.turnY() + 20;
   }

   private int shadeY() {
      return this.swatchY() + 28;
   }

   private int hueY() {
      return this.shadeY() + 38;
   }

   /// The bottom bar's buttons (undo, clear, save, cancel): x of the first, y.
   private int barX() {
      return PANEL_W + 4 + Math.max(0, (this.width - PANEL_W - 4 - 4 * 60) / 2);
   }

   private int barY() {
      return this.height - 18;
   }

   @Override
   public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float a) {
      int x = this.px();
      int panelH = Math.min(this.height - 4, this.hueY() + 14);
      UiDraw.frame(g, 2, 2, PANEL_W, panelH);
      UiDraw.text(g, this.title.getString(), x, 8, UiTheme.ACCENT_HI);
      // tools
      String[] tools = {I18n.get("goonercraft.paint.brush"), I18n.get("goonercraft.paint.eraser")};
      for (int i = 0; i < 2; i++) {
         int bx = x + i * 54;
         boolean hover = inside(mouseX, mouseY, bx, this.rowY(0), 52, 12);
         UiDraw.button(g, bx, this.rowY(0), 52, 12, tool == i ? UiTheme.ACCENT : UiTheme.ROW, hover, true);
         UiDraw.centeredText(g, tools[i], bx + 26, this.rowY(0) + 2, UiTheme.TEXT);
      }

      UiDraw.text(g, I18n.get("goonercraft.paint.stamps"), x, this.rowY(1) + 2, UiTheme.MUTED);
      int cell = this.stampCell();
      int ch = this.stampRowH() - 2;
      for (int i = 0; i < Paint.STAMPS.length; i++) {
         int sx = this.stampX(i);
         int sy = this.stampY(i);
         boolean selected = tool == STAMP && stamp == i;
         boolean hover = inside(mouseX, mouseY, sx, sy, cell, ch);
         UiDraw.button(g, sx, sy, cell, ch, selected ? UiTheme.ACCENT : UiTheme.ROW, hover, true);
         this.drawStamp(g, i, sx + 1, sy + 1, cell - 2, ch - 2, selected ? 0xFFFFFFFF : 0xFFE0D0DA);
         if (hover) {
            g.setTooltipForNextFrame(UiDraw.font(), Component.translatable("goonercraft.paint.stamp." + Paint.STAMPS[i]), mouseX, mouseY);
         }
      }

      // size
      int sy = this.sizeY();
      UiDraw.text(g, I18n.get("goonercraft.paint.size"), x, sy, UiTheme.MUTED);
      UiDraw.well(g, x, sy + 10, PANEL_W - 12, 6);
      int knob = x + (int)(size * (PANEL_W - 16));
      g.fill(knob, sy + 8, knob + 4, sy + 18, UiTheme.ACCENT_HI);
      // the stamp's turn
      int ty0 = this.turnY();
      UiDraw.text(g, I18n.get("goonercraft.paint.turn") + " " + Math.round(Math.floorMod((int)stampTurn, 360)) + "\u00b0", x, ty0, UiTheme.MUTED);
      UiDraw.well(g, x, ty0 + 10, PANEL_W - 12, 6);
      int turnKnob = x + (int)(Math.floorMod((int)stampTurn, 360) / 360.0F * (PANEL_W - 16));
      g.fill(turnKnob, ty0 + 8, turnKnob + 4, ty0 + 18, UiTheme.ACCENT_HI);
      // swatches
      UiDraw.text(g, I18n.get("goonercraft.paint.color"), x, this.swatchY() - 2, UiTheme.MUTED);
      for (int i = 0; i < SWATCHES.length; i++) {
         int wx = x + i % 5 * 21;
         int wy = this.swatchY() + 8 + i / 5 * 10;
         g.fill(wx, wy, wx + 19, wy + 8, color == SWATCHES[i] ? UiTheme.ACCENT_HI : 0xFF000000);
         g.fill(wx + 1, wy + 1, wx + 18, wy + 7, SWATCHES[i]);
      }

      // shade square (saturation across, value up) and hue bar
      int qx = x, qy = this.shadeY(), qw = 76, qh = 32;
      for (int i = 0; i < qw; i += 2) {
         for (int j = 0; j < qh; j += 2) {
            g.fill(qx + i, qy + j, qx + i + 2, qy + j + 2, hsv(hue, i / (float)(qw - 1), 1.0F - j / (float)(qh - 1)));
         }
      }

      int mx = qx + (int)(sat * (qw - 1));
      int my = qy + (int)((1.0F - val) * (qh - 1));
      g.fill(mx - 1, my - 1, mx + 2, my + 2, 0xFFFFFFFF);
      g.fill(qx + qw + 4, qy, qx + qw + 34, qy + qh, 0xFF000000);
      g.fill(qx + qw + 5, qy + 1, qx + qw + 33, qy + qh - 1, color);
      for (int i = 0; i < PANEL_W - 12; i++) {
         g.fill(x + i, this.hueY(), x + i + 1, this.hueY() + 8, hsv(i / (float)(PANEL_W - 13), 1.0F, 1.0F));
      }

      int hx = x + (int)(hue * (PANEL_W - 13));
      g.fill(hx, this.hueY() - 1, hx + 2, this.hueY() + 9, 0xFFFFFFFF);
      // buttons
      String[] labels = {"goonercraft.paint.undo", "goonercraft.paint.clear", "goonercraft.paint.save", "goonercraft.paint.cancel"};
      for (int i = 0; i < 4; i++) {
         int bx = this.barX() + i * 60;
         int by = this.barY();
         boolean hover = inside(mouseX, mouseY, bx, by, 58, 14);
         UiDraw.button(g, bx, by, 58, 14, i == 2 ? UiTheme.ACCENT : UiTheme.ROW, hover, true);
         UiDraw.centeredText(g, I18n.get(labels[i]), bx + 29, by + 3, UiTheme.TEXT);
      }

      // a message on top (her skin is full)
      int room = this.width - PANEL_W - 16 - 72;   // (the pose column on the right)
      if (this.message != null && this.messageTicks > 0) {
         int w = UiDraw.font().width(this.message);
         UiDraw.text(g, this.message, PANEL_W + 6 + (room - w) / 2, 8, 0xFFFF8080);
      }

      // her poses, a column on the right
      if (PaintClient.session != null) {
         String[] poses = PaintClient.session.poses();
         int px0 = this.width - 64;
         UiDraw.frame(g, px0 - 4, 30, 66, 14 + poses.length * 15);
         UiDraw.text(g, I18n.get(com.goonercraft.girl.Pronouns.key(this.girl, "goonercraft.paint.poses")), px0, 34, UiTheme.MUTED);
         for (int i = 0; i < poses.length; i++) {
            int by = 46 + i * 15;
            boolean on = poses[i].equals(PaintClient.session.pose);
            boolean hover = inside(mouseX, mouseY, px0, by, 58, 13);
            UiDraw.button(g, px0, by, 58, 13, on ? UiTheme.ACCENT : UiTheme.ROW, hover, true);
            UiDraw.centeredText(g, I18n.get(net.minecraft.locale.Language.getInstance().has(com.goonercraft.girl.Pronouns.key(this.girl, "goonercraft.paint.pose." + poses[i])) ? com.goonercraft.girl.Pronouns.key(this.girl, "goonercraft.paint.pose." + poses[i]) : "goonercraft.paint.pose." + poses[i]), px0 + 29, by + 3, UiTheme.TEXT);
         }
      }

      // the stamp under the mouse (where it goes, its size roughly)
      int gx = devMouse == null ? mouseX : (int)(devMouse[0] * this.width), gy = devMouse == null ? mouseY : (int)(devMouse[1] * this.height);
      this.updatePreview(gx, gy);

      super.extractRenderState(g, mouseX, mouseY, a);
   }

   /// Where the pen is on her (the mouse over her, not over the panels): the stamp as it would land, or the brush's
   /// ring, drawn on her skin by the preview layer ([PaintClient.Session#preview]); a new one only when it moved.
   private void updatePreview(int mx, int my) {
      PaintClient.Session s = PaintClient.session;
      if (s == null) {
         return;
      }

      PaintClient.Hit hit = null;
      if (mx > PANEL_W + 4 && mx < this.width - 70 && my < this.barY() - 2) {
         Vec3[] ray = PaintClient.ray((double)mx / this.width, (double)my / this.height);
         hit = PaintClient.pick(ray[0], ray[1]);
      }

      String key = hit == null ? "none" : String.format(java.util.Locale.ROOT, "%d %d %.4f %.4f %.4f %.3f %.1f %08x", tool, stamp, hit.rest()[0],
         hit.rest()[1], hit.rest()[2], size, stampTurn, color);
      if (key.equals(this.previewKey)) {
         return;
      }

      this.previewKey = key;
      if (hit == null) {
         s.preview = null;
         return;
      }

      Paint.Op op = new Paint.Op();
      if (tool == STAMP) {
         op.type = Paint.STAMP;
         op.argb = color & 0xFFFFFF | 0xA0000000;
         op.stamp = stamp;
         op.width = stampWidth();
         float[] up = this.stampUp(hit.normal());
         op.data = new float[]{hit.rest()[0], hit.rest()[1], hit.rest()[2], hit.normal()[0], hit.normal()[1], hit.normal()[2], up[0], up[1], up[2]};
      } else {
         op.type = PaintMap.RING;
         op.argb = tool == ERASER ? 0xD0FFFFFF : color & 0xFFFFFF | 0xD0000000;
         op.radius = radius();
         op.data = point(hit);
      }

      s.preview = op;
   }

   private String previewKey;

   /// The stamp under the mouse as it would land: its corners on her surface there, seen through the camera (the
   /// picture laid flat onto the spot, sized by her real size and the camera distance).
   private void drawGhost(GuiGraphicsExtractor g, int mouseX, int mouseY) {
      PaintClient.Session s = PaintClient.session;
      if (s == null) {
         return;
      }

      Vec3[] ray = PaintClient.ray((double)mouseX / this.width, (double)mouseY / this.height);
      PaintClient.Hit hit = PaintClient.pick(ray[0], ray[1]);
      if (hit == null) {
         return;
      }

      Vec3 fwd = PaintClient.forward(s.yaw, s.pitch);
      double yr = Math.toRadians(s.yaw);
      Vec3 camRight = new Vec3(-Math.cos(yr), 0.0, -Math.sin(yr));
      Vec3 camUp = camRight.cross(fwd).normalize();
      Vec3 n = hit.worldNormal();
      Vec3 up = camUp.subtract(n.scale(camUp.dot(n)));
      if (up.lengthSqr() < 1.0E-6) {
         up = fwd.subtract(n.scale(fwd.dot(n)));
      }

      up = up.normalize();
      double t = Math.toRadians(stampTurn);
      Vec3 side = n.cross(up);
      up = up.scale(Math.cos(t)).add(side.scale(Math.sin(t)));
      Vec3 right = up.cross(n).normalize();
      int[] size = Stamps.size(stamp);
      double w = stampWidth() * hit.scale();
      double h = w * size[1] / Math.max(1.0, size[0]);
      Vec3 c = hit.world().add(n.scale(0.002));
      Vec3 tl = c.subtract(right.scale(w / 2)).add(up.scale(h / 2));
      Vec3 tr = c.add(right.scale(w / 2)).add(up.scale(h / 2));
      Vec3 bl = c.subtract(right.scale(w / 2)).subtract(up.scale(h / 2));
      float[] ptl = this.toScreen(tl), ptr = this.toScreen(tr), pbl = this.toScreen(bl);
      if (ptl == null || ptr == null || pbl == null) {
         return;
      }

      g.pose().pushMatrix();
      g.pose().mul(new org.joml.Matrix3x2f((ptr[0] - ptl[0]) / size[0], (ptr[1] - ptl[1]) / size[0], (pbl[0] - ptl[0]) / size[1],
         (pbl[1] - ptl[1]) / size[1], ptl[0], ptl[1]));
      g.blit(RenderPipelines.GUI_TEXTURED, Stamps.texture(stamp), 0, 0, 0.0F, 0.0F, size[0], size[1], size[0], size[1], size[0], size[1],
         (color & 0xFFFFFF) | 0x90000000);
      g.pose().popMatrix();
   }

   /// A world point on the screen (GUI pixels), through the drawing camera; null behind it.
   private float[] toScreen(Vec3 p) {
      PaintClient.Session s = PaintClient.session;
      Minecraft mc = Minecraft.getInstance();
      Vec3 fwd = PaintClient.forward(s.yaw, s.pitch);
      double yr = Math.toRadians(s.yaw);
      Vec3 right = new Vec3(-Math.cos(yr), 0.0, -Math.sin(yr));
      Vec3 up = right.cross(fwd).normalize();
      Vec3 d = p.subtract(s.eye());
      double z = d.dot(fwd);
      if (z < 0.01) {
         return null;
      }

      double tan = Math.tan(Math.toRadians(mc.options.fov().get()) / 2.0);
      double aspect = (double)mc.getWindow().getWidth() / Math.max(1, mc.getWindow().getHeight());
      double sx = d.dot(right) / (z * tan * aspect);
      double sy = d.dot(up) / (z * tan);
      return new float[]{(float)((sx + 1.0) / 2.0 * this.width), (float)((1.0 - sy) / 2.0 * this.height)};
   }

   /// The click of a Minecraft button.
   static void click() {
      Minecraft.getInstance().getSoundManager().play(net.minecraft.client.resources.sounds.SimpleSoundInstance.forUI(
         net.minecraft.sounds.SoundEvents.UI_BUTTON_CLICK, 1.0F));
   }

   private void drawStamp(GuiGraphicsExtractor g, int index, int x, int y, int w, int h, int tint) {
      int[] s = Stamps.size(index);
      float scale = Math.min(w / (float)s[0], h / (float)s[1]);
      int dw = Math.max(1, (int)(s[0] * scale));
      int dh = Math.max(1, (int)(s[1] * scale));
      g.blit(RenderPipelines.GUI_TEXTURED, Stamps.texture(index), x + (w - dw) / 2, y + (h - dh) / 2, 0.0F, 0.0F, dw, dh, s[0], s[1], s[0], s[1], tint);
   }

   static int hsv(float h, float s, float v) {
      int rgb = java.awt.Color.HSBtoRGB(h, s, v);
      return 0xFF000000 | rgb & 0xFFFFFF;
   }

   static boolean inside(double mx, double my, int x, int y, int w, int h) {
      return mx >= x && mx < x + w && my >= y && my < y + h;
   }

   // ------------------------------------------------------------------------------------------------ input
   @Override
   public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
      double mx = event.x(), my = event.y();
      this.lastX = mx;
      this.lastY = my;
      if (event.button() == com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_RIGHT || event.button() == com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_MIDDLE) {
         this.turning = event.button() == com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_RIGHT && !this.shift;
         this.lifting = !this.turning;
         return true;
      }

      if (event.button() != com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_LEFT) {
         return false;
      }

      if (this.poseClick(mx, my)) {
         return true;
      }

      if (mx < PANEL_W + 4) {
         this.panelClick(mx, my);
         return true;
      }

      if (this.barClick(mx, my)) {
         return true;
      }

      this.drawAt(mx, my, true);
      return true;
   }

   private void panelClick(double mx, double my) {
      int x = this.px();
      for (int i = 0; i < 2; i++) {
         if (inside(mx, my, x + i * 54, this.rowY(0), 52, 12)) {
            tool = i;
            click();
         }
      }

      int cell = this.stampCell();
      for (int i = 0; i < Paint.STAMPS.length; i++) {
         if (inside(mx, my, this.stampX(i), this.stampY(i), cell, this.stampRowH() - 2)) {
            tool = STAMP;
            stamp = i;
            click();
         }
      }

      if (inside(mx, my, x, this.sizeY() + 6, PANEL_W - 12, 14)) {
         this.dragSize = true;
         this.drag(mx, my);
      }

      if (inside(mx, my, x, this.turnY() + 6, PANEL_W - 12, 14)) {
         this.dragTurn = true;
         this.drag(mx, my);
      }

      for (int i = 0; i < SWATCHES.length; i++) {
         if (inside(mx, my, x + i % 5 * 21, this.swatchY() + 8 + i / 5 * 10, 19, 8)) {
            color = SWATCHES[i];
            click();
            float[] hsb = java.awt.Color.RGBtoHSB(color >> 16 & 255, color >> 8 & 255, color & 255, null);
            hue = hsb[0];
            sat = hsb[1];
            val = hsb[2];
            if (tool == ERASER) {
               tool = BRUSH;
            }
         }
      }

      if (inside(mx, my, x, this.shadeY(), 76, 32)) {
         this.dragShade = true;
         this.drag(mx, my);
      }

      if (inside(mx, my, x, this.hueY() - 2, PANEL_W - 12, 12)) {
         this.dragHue = true;
         this.drag(mx, my);
      }

   }

   /// A click on a pose: she takes it (true if it hit one).
   private boolean poseClick(double mx, double my) {
      PaintClient.Session s = PaintClient.session;
      if (s == null) {
         return false;
      }

      String[] poses = s.poses();
      int px0 = this.width - 64;
      for (int i = 0; i < poses.length; i++) {
         if (inside(mx, my, px0, 46 + i * 15, 58, 13)) {
            s.setPose(poses[i]);
            this.stroke = null;
            click();
            return true;
         }
      }

      return false;
   }

   /// A click on the bottom bar: true if it hit a button.
   private boolean barClick(double mx, double my) {
      for (int i = 0; i < 4; i++) {
         if (inside(mx, my, this.barX() + i * 60, this.barY(), 58, 14)) {
            click();
            switch (i) {
               case 0 -> this.undo();
               case 1 -> this.clearAll();
               case 2 -> this.save();
               default -> this.cancel();
            }

            return true;
         }
      }

      return false;
   }

   private void drag(double mx, double my) {
      int x = this.px();
      if (this.dragSize) {
         size = (float)Math.max(0.0, Math.min(1.0, (mx - x) / (PANEL_W - 16)));
      }

      if (this.dragTurn) {
         stampTurn = Math.round((float)Math.max(0.0, Math.min(1.0, (mx - x) / (PANEL_W - 16))) * 360.0F / 5.0F) * 5.0F;
      }

      if (this.dragShade) {
         sat = (float)Math.max(0.0, Math.min(1.0, (mx - x) / 75.0));
         val = (float)Math.max(0.0, Math.min(1.0, 1.0 - (my - this.shadeY()) / 31.0));
         color = hsv(hue, sat, val);
      }

      if (this.dragHue) {
         hue = (float)Math.max(0.0, Math.min(1.0, (mx - x) / (PANEL_W - 13)));
         color = hsv(hue, sat, val);
      }

      if ((this.dragShade || this.dragHue) && tool == ERASER) {
         tool = BRUSH;
      }
   }

   @Override
   public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
      double mx = event.x(), my = event.y();
      if (this.turning && PaintClient.session != null) {
         PaintClient.session.yaw += (float)(mx - this.lastX) * 0.8F;
         PaintClient.session.pitch = Math.max(-85.0F, Math.min(85.0F, PaintClient.session.pitch + (float)(my - this.lastY) * 0.6F));
      } else if (this.lifting && PaintClient.session != null) {
         PaintClient.session.lift((float)(my - this.lastY) * 0.01F * PaintClient.session.distance);
      } else if (this.dragSize || this.dragTurn || this.dragHue || this.dragShade) {
         this.drag(mx, my);
      } else if (event.button() == com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_LEFT && this.stroke != null) {
         this.drawAt(mx, my, false);
      }

      this.lastX = mx;
      this.lastY = my;
      return true;
   }

   @Override
   public boolean mouseReleased(MouseButtonEvent event) {
      this.turning = false;
      this.lifting = false;
      this.dragSize = this.dragTurn = this.dragHue = this.dragShade = false;
      this.stroke = null;
      return true;
   }

   @Override
   public boolean mouseScrolled(double x, double y, double scrollX, double scrollY) {
      PaintClient.Session s = PaintClient.session;
      if (s == null) {
         return false;
      }

      if (this.shift) {
         size = (float)Math.max(0.0, Math.min(1.0, size + scrollY * 0.05));
      } else if (this.ctrl) {
         stampTurn += (float)scrollY * 15.0F;
      } else {
         s.distance = (float)Math.max(0.35, Math.min(4.0, s.distance * (scrollY > 0 ? 0.88 : 1.0 / 0.88)));
      }

      return true;
   }

   /// Keys held for the camera: A D (or the arrows) turn round her, W S move up and down her, Q E come closer and back.
   private final java.util.Set<Integer> held = new java.util.HashSet<>();

   @Override
   public boolean keyPressed(KeyEvent event) {
      this.modifier(event.key(), true);
      this.held.add(event.key());
      if (event.key() == com.mojang.blaze3d.platform.InputConstants.KEY_R && PaintClient.session != null) {
         PaintClient.session.resetView();
         return true;
      }

      if (event.key() == com.mojang.blaze3d.platform.InputConstants.KEY_Z && this.ctrl) {
         this.undo();
         return true;
      }

      if (event.key() == com.mojang.blaze3d.platform.InputConstants.KEY_ESCAPE) {
         this.save();   // nothing drawn is lost by Esc
         return true;
      }

      return super.keyPressed(event);
   }

   private boolean shift, ctrl;

   private void modifier(int key, boolean down) {
      if (key == com.mojang.blaze3d.platform.InputConstants.KEY_LSHIFT || key == com.mojang.blaze3d.platform.InputConstants.KEY_RSHIFT) {
         this.shift = down;
      }

      if (key == com.mojang.blaze3d.platform.InputConstants.KEY_LCONTROL || key == com.mojang.blaze3d.platform.InputConstants.KEY_RCONTROL) {
         this.ctrl = down;
      }
   }

   @Override
   public boolean keyReleased(KeyEvent event) {
      this.modifier(event.key(), false);
      this.held.remove(event.key());
      return super.keyReleased(event);
   }

   @Override
   public void tick() {
      if (this.messageTicks > 0) {
         this.messageTicks--;
      }

      PaintClient.Session s = PaintClient.session;
      if (s != null) {
         if (this.held.contains(com.mojang.blaze3d.platform.InputConstants.KEY_A) || this.held.contains(com.mojang.blaze3d.platform.InputConstants.KEY_LEFT)) {
            s.yaw -= 6.0F;
         }

         if (this.held.contains(com.mojang.blaze3d.platform.InputConstants.KEY_D) || this.held.contains(com.mojang.blaze3d.platform.InputConstants.KEY_RIGHT)) {
            s.yaw += 6.0F;
         }

         if (this.held.contains(com.mojang.blaze3d.platform.InputConstants.KEY_W) || this.held.contains(com.mojang.blaze3d.platform.InputConstants.KEY_UP)) {
            s.lift(0.05F);
         }

         if (this.held.contains(com.mojang.blaze3d.platform.InputConstants.KEY_S) || this.held.contains(com.mojang.blaze3d.platform.InputConstants.KEY_DOWN)) {
            s.lift(-0.05F);
         }

         if (this.held.contains(com.mojang.blaze3d.platform.InputConstants.KEY_Q)) {
            s.distance = Math.max(0.35F, s.distance * 0.95F);
         }

         if (this.held.contains(com.mojang.blaze3d.platform.InputConstants.KEY_E)) {
            s.distance = Math.min(4.0F, s.distance / 0.95F);
         }
      }

      if (PaintClient.session == null || this.girl.isRemoved()) {
         this.leave();
      }
   }

   /// A click or a drag at the screen point: a line goes on, a new one starts, or a stamp is put down.
   private void drawAt(double mx, double my, boolean press) {
      PaintClient.Session s = PaintClient.session;
      if (s == null) {
         return;
      }

      Vec3[] ray = PaintClient.ray(mx / this.width, my / this.height);
      PaintClient.Hit hit = PaintClient.pick(ray[0], ray[1]);
      if (hit == null) {
         this.stroke = press || this.stroke == null ? null : this.stroke;
         return;
      }

      if (tool == STAMP) {
         if (!press) {
            return;
         }

         Paint.Op op = new Paint.Op();
         op.type = Paint.STAMP;
         op.argb = color;
         op.stamp = stamp;
         op.width = stampWidth();
         float[] up = this.stampUp(hit.normal());
         op.data = new float[]{hit.rest()[0], hit.rest()[1], hit.rest()[2], hit.normal()[0], hit.normal()[1], hit.normal()[2], up[0], up[1], up[2]};
         if (!this.fits(op)) {
            return;
         }

         s.ops.add(op);
         PaintClient.paintLive(op, 0, 0);
         return;
      }

      if (press || this.stroke == null) {
         Paint.Op op = new Paint.Op();
         op.type = tool == ERASER ? Paint.ERASE : Paint.LINE;
         op.argb = color;
         op.radius = radius();
         op.data = point(hit);
         if (!this.fits(op)) {
            return;
         }

         s.ops.add(op);
         this.stroke = op;
         PaintClient.paintLive(op, 0, 0);
         return;
      }

      float[] last = this.stroke.data;
      int n = this.stroke.points();
      float dx = hit.rest()[0] - last[(n - 1) * 6], dy = hit.rest()[1] - last[(n - 1) * 6 + 1], dz = hit.rest()[2] - last[(n - 1) * 6 + 2];
      float gap = (float)Math.sqrt(dx * dx + dy * dy + dz * dz);
      if (gap < this.stroke.radius * 0.35F) {
         return;
      }

      if (gap > 0.25F) {   // jumped to another part of her (over the edge of an arm): a new line
         this.stroke = null;
         this.drawAt(mx, my, true);
         return;
      }

      float[] grown = java.util.Arrays.copyOf(last, last.length + 6);
      System.arraycopy(point(hit), 0, grown, last.length, 6);
      int before = this.stroke.points();
      this.stroke.data = grown;
      if (!this.fits(null)) {
         this.stroke.data = last;
         this.stroke = null;
         return;
      }

      PaintClient.paintLive(this.stroke, before, before);
   }

   private static float[] point(PaintClient.Hit hit) {
      return new float[]{hit.rest()[0], hit.rest()[1], hit.rest()[2], hit.normal()[0], hit.normal()[1], hit.normal()[2]};
   }

   /// The stamp's up on her surface: the camera's up laid onto it (upright as you look at her), turned by Ctrl wheel.
   private float[] stampUp(float[] n) {
      PaintClient.Session s = PaintClient.session;
      Vec3 fwd = PaintClient.forward(s.yaw, s.pitch);
      double y = Math.toRadians(s.yaw);
      Vec3 right = new Vec3(-Math.cos(y), 0.0, -Math.sin(y));
      Vec3 up = right.cross(fwd).normalize();
      // the camera works in the world; her rest pose faces her own way: turn the camera's up into her frame
      double turn = Math.toRadians(-this.girl.yBodyRot);
      double ux = up.x * Math.cos(turn) - up.z * Math.sin(turn);
      double uz = up.x * Math.sin(turn) + up.z * Math.cos(turn);
      Vec3 u = new Vec3(ux, up.y, uz);
      Vec3 normal = new Vec3(n[0], n[1], n[2]);
      Vec3 flat = u.subtract(normal.scale(u.dot(normal)));
      if (flat.lengthSqr() < 1.0E-4) {
         flat = new Vec3(0.0, 0.0, 1.0).subtract(normal.scale(normal.z));
      }

      flat = flat.normalize();
      double t = Math.toRadians(stampTurn);
      Vec3 side = normal.cross(flat);
      Vec3 turned = flat.scale(Math.cos(t)).add(side.scale(Math.sin(t)));
      return new float[]{(float)turned.x, (float)turned.y, (float)turned.z};
   }

   /// Whether her paint still fits with `extra` added (else a message and no).
   private boolean fits(Paint.Op extra) {
      PaintClient.Session s = PaintClient.session;
      java.util.List<Paint.Op> all = new java.util.ArrayList<>(s.ops);
      if (extra != null) {
         all.add(extra);
      }

      if (Paint.encode(all).length <= Paint.MAX_INTS) {
         return true;
      }

      this.message = I18n.get(com.goonercraft.girl.Pronouns.key(this.girl, "goonercraft.paint.full"));
      this.messageTicks = 60;
      return false;
   }

   private void undo() {
      PaintClient.Session s = PaintClient.session;
      if (s != null && !s.ops.isEmpty()) {
         s.ops.remove(s.ops.size() - 1);
         PaintClient.changed();
      }
   }

   private void clearAll() {
      PaintClient.Session s = PaintClient.session;
      if (s != null) {
         s.ops.clear();
         PaintClient.changed();
      }
   }

   private void save() {
      PaintClient.Session s = PaintClient.session;
      if (s != null) {
         PaintPacket.send(this.girl.getId(), s.ops.isEmpty() ? new int[0] : Paint.encode(s.ops));
      }

      this.leave();
   }

   private void cancel() {
      this.leave();
   }

   private boolean left;

   private void leave() {
      if (this.left) {
         return;
      }

      this.left = true;
      PacketHandler.networkWrapper.sendToServer(new PaintPacket(PaintPacket.END, this.girl.getId()));
      PaintClient.stop();
      Minecraft.getInstance().gui.setScreen(this.back);
   }

   @Override
   public void onClose() {
      this.save();
   }

   /// Dev: where the ghost is drawn instead of the mouse (screen 0..1), null: the mouse.
   static double[] devMouse;

   /// Dev (tests through the bridge, DevProbe `paint ...`): drives the drawing mode like the mouse would.
   public static String dev(String cmd, BaseGirlEntity nearest) {
      String[] a = cmd.split("\s+");
      Minecraft mc = Minecraft.getInstance();
      PaintScreen screen = mc.gui.screen() instanceof PaintScreen p ? p : null;
      switch (a[0]) {
         case "open" -> {
            if (nearest == null) {
               return "no girl";
            }

            open(nearest, null);
            return "drawing on " + nearest.getName().getString();
         }
         case "tool" -> {
            tool = a[1].equals("eraser") ? ERASER : a[1].equals("stamp") ? STAMP : BRUSH;
            if (a.length > 2) {
               stamp = java.util.Arrays.asList(Paint.STAMPS).indexOf(a[2]);
               stamp = Math.max(0, stamp);
            }

            if (a.length > 3) {
               color = (int)Long.parseLong(a[3], 16);
            }

            if (a.length > 4) {
               size = Float.parseFloat(a[4]);
            }

            if (a.length > 5) {
               stampTurn = Float.parseFloat(a[5]);
            }

            return "tool " + tool + " stamp " + stamp + " color " + Integer.toHexString(color) + " size " + size;
         }
         case "pose" -> {
            PaintClient.Session s = PaintClient.session;
            if (s == null) {
               return "no session";
            }

            s.setPose(a[1]);
            return "pose " + s.pose + " anim " + s.poseAnimation();
         }
         case "view" -> {
            PaintClient.Session s = PaintClient.session;
            if (s == null) {
               return "no session";
            }

            s.yaw = s.girl.yBodyRot + 180.0F + Float.parseFloat(a[1]);
            s.pitch = Float.parseFloat(a[2]);
            s.distance = Float.parseFloat(a[3]);
            return "view";
         }
         default -> {
         }
      }

      if (screen == null) {
         return "not drawing";
      }

      switch (a[0]) {
         case "click" -> {
            double x = Double.parseDouble(a[1]) * screen.width, y = Double.parseDouble(a[2]) * screen.height;
            screen.drawAt(x, y, true);
            screen.stroke = null;
            return "clicked, ops " + PaintClient.session.ops.size();
         }
         case "stroke" -> {
            double x0 = Double.parseDouble(a[1]), y0 = Double.parseDouble(a[2]), x1 = Double.parseDouble(a[3]), y1 = Double.parseDouble(a[4]);
            int steps = a.length > 5 ? Integer.parseInt(a[5]) : 40;
            int hits = 0;
            for (int i = 0; i <= steps; i++) {
               double t = (double)i / steps;
               screen.drawAt((x0 + (x1 - x0) * t) * screen.width, (y0 + (y1 - y0) * t) * screen.height, i == 0);
               hits += screen.stroke != null ? 1 : 0;
            }

            screen.stroke = null;
            return "stroke, on her " + hits + "/" + (steps + 1) + ", ops " + PaintClient.session.ops.size();
         }
         case "mouse" -> {   // mouse down|drag|up x y left|right|middle (screen 0..1): as the real mouse sends it
            int button = switch (a.length > 4 ? a[4] : "left") {
               case "right" -> com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_RIGHT;
               case "middle" -> com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_MIDDLE;
               default -> com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_LEFT;
            };
            double x = Double.parseDouble(a[2]) * screen.width, y = Double.parseDouble(a[3]) * screen.height;
            var event = new MouseButtonEvent(x, y, new net.minecraft.client.input.MouseButtonInfo(button, 0));
            switch (a[1]) {
               case "down" -> screen.mouseClicked(event, false);
               case "drag" -> screen.mouseDragged(event, x - screen.lastX, y - screen.lastY);
               default -> screen.mouseReleased(event);
            }

            PaintClient.Session s = PaintClient.session;
            return a[1] + " ops " + (s == null ? "-" : s.ops.size()) + " size " + size + " yaw " + (s == null ? 0 : s.yaw) + " tool " + tool;
         }
         case "ghost" -> {
            devMouse = a.length > 2 ? new double[]{Double.parseDouble(a[1]), Double.parseDouble(a[2])} : null;
            return "ghost";
         }
         case "undo" -> {
            screen.undo();
            return "undone";
         }
         case "save" -> {
            screen.save();
            return "saved";
         }
         case "cancel" -> {
            screen.cancel();
            return "cancelled";
         }
         case "state" -> {
            return "ops " + PaintClient.session.ops.size() + " faces " + PaintClient.session.faces.size() + " ints " + Paint.encode(PaintClient.session.ops).length;
         }
         default -> {
            return "?";
         }
      }
   }


   @Override
   public BaseGirlEntity screenGirl() {
      return this.girl;
   }
}
