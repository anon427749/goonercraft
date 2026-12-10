package com.goonercraft.client.gui.ui;

import com.goonercraft.character.CharacterDefinition;
import com.goonercraft.character.CharacterDefinitions;
import com.goonercraft.client.map.ExploredMap;
import com.goonercraft.client.map.MapTiles;
import com.goonercraft.entity.BaseGirlEntity;
import com.goonercraft.progress.GirlAtlas;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;

/// "Map": every girl you have met ([GirlAtlas]) and the land you have explored ([ExploredMap]). Left a list, nearest
/// first, each girl with her face ([GirlHeads]), distance and direction (or her dimension) and her spot. Right a north up
/// map in the spirit of the map mods: only chunks you have seen are drawn (the rest stays dark), from region textures
/// ([MapTiles]) drawn in real screen pixels so the blocks stay crisp at every zoom. Girls are their faces on it, you are an
/// arrow the way you look.
///
/// Wheel zooms smoothly (around the cursor once you moved the map), dragging pans, right click or the button top right
/// centres on you, a click on a row or a face centres on her (and follows her). The bar at the bottom shows the spot under
/// the cursor (or yours) and a scale.
public class MapTab extends UiTab {
   static final int LIST_WIDTH = 132;
   static final int ROW_HEIGHT = 22;
   static final int HEAD = 16;
   static final int MARKER = 10;
   static final int BUTTON = 12;
   /// Zoom levels in screen pixels per block.
   static final double[] ZOOMS = {0.25, 0.5, 1.0, 2.0, 3.0, 4.0, 6.0, 8.0, 12.0, 16.0};
   static final int[] SCALES = {1, 2, 5, 10, 20, 50, 100, 200, 500, 1000, 2000, 5000, 10000};
   static final int FOG = 0xFF0E0A11;

   enum Mode { YOU, GIRL, FREE }

   private static int zoomIndex = 4;
   private static double zoom = ZOOMS[4];
   private static String selected;
   private static Mode mode = Mode.YOU;
   /// The map's centre in world blocks, and the dimension it belongs to.
   private static double centreX;
   private static double centreZ;
   private static String centreDimension;
   private int scroll;
   private boolean dragging;
   private long lastFrame;
   /// Zooming with the wheel keeps this world spot under this screen spot (GUI pixels).
   private boolean anchored;
   private double anchorScreenX;
   private double anchorScreenY;
   private double anchorWorldX;
   private double anchorWorldZ;

   /// A girl of the list; `x`, `y`, `z` live while she is loaded near you, else where she was seen last.
   record Row(String id, GirlAtlas.Entry entry, double x, double y, double z, double distance, boolean here) {
   }

   @Override
   public Component title() {
      return Component.translatable("goonercraft.ui.map");
   }

   @Override
   public String icon() {
      return "map";   // a folded map
   }

   private List<Row> rows() {
      Minecraft mc = Minecraft.getInstance();
      List<Row> rows = new ArrayList<>();
      if (mc.player == null || mc.level == null) {
         return rows;
      }

      String dimension = mc.player.level().dimension().identifier().toString();
      for (Map.Entry<String, GirlAtlas.Entry> e : GirlAtlas.of(mc.player).girls().entrySet()) {
         GirlAtlas.Entry entry = e.getValue();
         boolean here = entry.dimension().equals(dimension);
         double x = entry.x();
         double y = entry.y();
         double z = entry.z();
         if (here) {
            Entity live = null;
            try {
               live = mc.level.getEntity(UUID.fromString(e.getKey()));
            } catch (IllegalArgumentException ignored) {
            }

            if (live instanceof BaseGirlEntity && live.isAlive()) {
               x = live.getX();
               y = live.getY();
               z = live.getZ();
            }
         }

         double distance = here ? Math.sqrt(Mth.square(x - mc.player.getX()) + Mth.square(z - mc.player.getZ())) : Double.MAX_VALUE;
         rows.add(new Row(e.getKey(), entry, x, y, z, distance, here));
      }

      rows.sort(Comparator.comparingDouble(Row::distance).thenComparing(row -> row.entry.name()));
      return rows;
   }

   static int colorOf(GirlAtlas.Entry entry) {
      for (CharacterDefinition girl : CharacterDefinitions.all()) {
         if (girl.id.getPath().equals(entry.type())) {
            return UiTheme.chapterColor(girl.chapter);
         }
      }

      return UiTheme.ACCENT;
   }

   /// "N", "NE", ... from you to her.
   static String direction(double dx, double dz) {
      String[] names = {"S", "SW", "W", "NW", "N", "NE", "E", "SE"};
      double angle = Math.toDegrees(Math.atan2(-dx, dz));
      int index = Math.floorMod((int)Math.round(angle / 45.0), 8);
      return names[index];
   }

   static String dimensionName(String dimension) {
      return switch (dimension) {
         case "minecraft:the_nether" -> I18n.get("goonercraft.ui.map.nether");
         case "minecraft:the_end" -> I18n.get("goonercraft.ui.map.end");
         case "minecraft:overworld" -> I18n.get("goonercraft.ui.map.overworld");
         default -> dimension;
      };
   }

   // ---- view geometry (GUI pixels) ---------------------------------------------------------------------------------

   private int viewX() {
      return this.x + LIST_WIDTH + UiTheme.GAP + 1;
   }

   private int viewY() {
      return this.y + 1;
   }

   private int viewW() {
      return this.w - LIST_WIDTH - UiTheme.GAP - 2;
   }

   private int viewH() {
      return this.h - 2;
   }

   private static double guiScale() {
      return Minecraft.getInstance().getWindow().getGuiScale();
   }

   /// GUI pixels per block now.
   private static double perBlock() {
      return zoom / guiScale();
   }

   private double toScreenX(double wx) {
      return this.viewX() + this.viewW() / 2.0 + (wx - centreX) * perBlock();
   }

   private double toScreenY(double wz) {
      return this.viewY() + this.viewH() / 2.0 + (wz - centreZ) * perBlock();
   }

   private double toWorldX(double sx) {
      return centreX + (sx - this.viewX() - this.viewW() / 2.0) / perBlock();
   }

   private double toWorldZ(double sy) {
      return centreZ + (sy - this.viewY() - this.viewH() / 2.0) / perBlock();
   }

   private boolean overMap(double mouseX, double mouseY) {
      return inside(mouseX, mouseY, this.viewX(), this.viewY(), this.viewW(), this.viewH());
   }

   /// The buttons top right: 0 centre on you, 1 zoom in, 2 zoom out (-1 none).
   private int buttonAt(double mouseX, double mouseY) {
      int bx = this.viewX() + this.viewW() - BUTTON - 3;
      for (int i = 0; i < 3; i++) {
         if (inside(mouseX, mouseY, bx, this.viewY() + 3 + i * (BUTTON + 2), BUTTON, BUTTON)) {
            return i;
         }
      }

      return -1;
   }

   // ---- drawing ----------------------------------------------------------------------------------------------------

   @Override
   public void render(GuiGraphicsExtractor g, int mouseX, int mouseY, float a) {
      Minecraft mc = Minecraft.getInstance();
      List<Row> rows = this.rows();
      this.animate(mc, rows);
      this.renderList(g, mc, rows, mouseX, mouseY);

      int vx = this.viewX();
      int vy = this.viewY();
      int vw = this.viewW();
      int vh = this.viewH();
      UiDraw.well(g, vx - 1, vy - 1, vw + 2, vh + 2);
      g.enableScissor(vx, vy, vx + vw, vy + vh);
      g.fill(vx, vy, vx + vw, vy + vh, FOG);
      this.renderTerrain(g, vx, vy, vw, vh);
      String hovered = null;
      if (mc.player != null) {
         hovered = this.renderGirls(g, mc, rows, mouseX, mouseY);
         this.renderYou(g, mc, a);
      }

      g.disableScissor();
      this.renderOverlay(g, mc, rows, mouseX, mouseY, hovered);
   }

   /// Moves the centre towards whom it follows and the zoom towards its level, smoothly.
   private void animate(Minecraft mc, List<Row> rows) {
      long now = System.nanoTime();
      double dt = this.lastFrame == 0L ? 1.0 : Math.min(0.25, (now - this.lastFrame) / 1.0E9);
      boolean snap = this.lastFrame == 0L;
      this.lastFrame = now;
      if (mc.player == null) {
         return;
      }

      String dimension = mc.player.level().dimension().identifier().toString();
      if (!dimension.equals(centreDimension)) {
         centreDimension = dimension;
         mode = Mode.YOU;
         snap = true;
      }

      double targetX = centreX;
      double targetZ = centreZ;
      if (mode == Mode.GIRL) {
         Row pick = rows.stream().filter(row -> row.id.equals(selected) && row.here).findFirst().orElse(null);
         if (pick == null) {
            mode = Mode.YOU;
         } else {
            targetX = pick.x;
            targetZ = pick.z;
         }
      }

      if (mode == Mode.YOU) {
         targetX = mc.player.getX();
         targetZ = mc.player.getZ();
      }

      if (mode != Mode.FREE) {
         double k = snap ? 1.0 : 1.0 - Math.exp(-dt * 10.0);
         centreX += (targetX - centreX) * k;
         centreZ += (targetZ - centreZ) * k;
      }

      double target = ZOOMS[zoomIndex];
      if (zoom != target) {
         double from = Math.log(zoom);
         double to = Math.log(target);
         double step = from + (to - from) * (1.0 - Math.exp(-dt * 14.0));
         zoom = Math.abs(step - to) < 0.003 ? target : Math.exp(step);
         if (this.anchored && mode == Mode.FREE) {
            centreX = this.anchorWorldX - (this.anchorScreenX - this.viewX() - this.viewW() / 2.0) / perBlock();
            centreZ = this.anchorWorldZ - (this.anchorScreenY - this.viewY() - this.viewH() / 2.0) / perBlock();
         }
      } else {
         this.anchored = false;
      }
   }

   private void renderList(GuiGraphicsExtractor g, Minecraft mc, List<Row> rows, int mouseX, int mouseY) {
      UiDraw.well(g, this.x, this.y, LIST_WIDTH, this.h);
      int shown = Math.max(1, (this.h - 2) / ROW_HEIGHT);
      this.scroll = Math.max(0, Math.min(this.scroll, rows.size() - shown));
      if (rows.isEmpty()) {
         int ly = this.y + 6;
         StringBuilder line = new StringBuilder();
         for (String word : I18n.get("goonercraft.ui.map.none").split(" ")) {
            if (!line.isEmpty() && UiDraw.font().width(line + " " + word) > LIST_WIDTH - 12) {
               UiDraw.text(g, line.toString(), this.x + 6, ly, UiTheme.MUTED);
               ly += 10;
               line.setLength(0);
            }

            line.append(line.isEmpty() ? "" : " ").append(word);
         }

         UiDraw.text(g, line.toString(), this.x + 6, ly, UiTheme.MUTED);
      }

      // how to use the map, one part per line, in the free space under the list
      String[] help = I18n.get("goonercraft.ui.map.help").split(",\\s*");
      int helpY = this.y + this.h - 4 - help.length * 10;
      if (helpY > this.y + 1 + Math.min(rows.size(), shown) * ROW_HEIGHT + 4) {
         for (int i = 0; i < help.length; i++) {
            UiDraw.text(g, UiDraw.font().plainSubstrByWidth(help[i], LIST_WIDTH - 12), this.x + 6, helpY + i * 10, UiTheme.DISABLED);
         }
      }

      for (int i = 0; i < shown && this.scroll + i < rows.size(); i++) {
         Row row = rows.get(this.scroll + i);
         int ry = this.y + 1 + i * ROW_HEIGHT;
         boolean hovered = inside(mouseX, mouseY, this.x + 1, ry, LIST_WIDTH - 2, ROW_HEIGHT);
         boolean picked = row.id.equals(selected);
         if (hovered || picked) {
            UiDraw.row(g, this.x + 1, ry, LIST_WIDTH - 2, ROW_HEIGHT - 1, picked);
         }

         int hx = this.x + 5;
         int hy = ry + (ROW_HEIGHT - 1 - HEAD) / 2;
         g.fill(hx - 1, hy - 1, hx + HEAD + 1, hy + HEAD + 1, colorOf(row.entry));
         GirlHeads.draw(g, row.entry.type(), row.entry.name(), hx, hy, HEAD, UiTheme.ROW);
         int tx = hx + HEAD + 4;
         int textWidth = this.x + LIST_WIDTH - 4 - tx;
         String where;
         if (row.here && mc.player != null) {
            where = I18n.get("goonercraft.ui.map.distance", (int)row.distance, direction(row.x - mc.player.getX(), row.z - mc.player.getZ()));
         } else {
            where = I18n.get("goonercraft.ui.map.elsewhere", dimensionName(row.entry.dimension()));
         }

         int whereWidth = row.here ? UiDraw.font().width(where) : 0;
         UiDraw.text(g, UiDraw.font().plainSubstrByWidth(row.entry.name(), textWidth - whereWidth - 3), tx, ry + 2, UiTheme.TEXT);
         if (row.here) {
            UiDraw.text(g, where, this.x + LIST_WIDTH - 4 - whereWidth, ry + 2, UiTheme.MUTED);
            UiDraw.text(g, UiDraw.font().plainSubstrByWidth(Mth.floor(row.x) + ", " + Mth.floor(row.y) + ", " + Mth.floor(row.z), textWidth), tx, ry + 11,
               UiTheme.DISABLED);
         } else {
            UiDraw.text(g, UiDraw.font().plainSubstrByWidth(where, textWidth), tx, ry + 11, UiTheme.DISABLED);
         }
      }
   }

   /// The explored land: one blit per region, in screen pixels (the GUI pose scaled down by the GUI scale).
   private void renderTerrain(GuiGraphicsExtractor g, int vx, int vy, int vw, int vh) {
      MapTiles.beginFrame();
      double scale = guiScale();
      double originX = (vx + vw / 2.0) * scale - centreX * zoom;   // screen pixel of world x 0
      double originY = (vy + vh / 2.0) * scale - centreZ * zoom;
      int rx0 = Math.floorDiv((int)Math.floor(this.toWorldX(vx)), MapTiles.SIZE);
      int rx1 = Math.floorDiv((int)Math.floor(this.toWorldX(vx + vw)), MapTiles.SIZE);
      int rz0 = Math.floorDiv((int)Math.floor(this.toWorldZ(vy)), MapTiles.SIZE);
      int rz1 = Math.floorDiv((int)Math.floor(this.toWorldZ(vy + vh)), MapTiles.SIZE);
      g.pose().pushMatrix();
      g.pose().scale((float)(1.0 / scale), (float)(1.0 / scale));
      for (int rz = rz0; rz <= rz1; rz++) {
         int y0 = (int)Math.round(originY + rz * MapTiles.SIZE * zoom);
         int y1 = (int)Math.round(originY + (rz + 1) * MapTiles.SIZE * zoom);
         for (int rx = rx0; rx <= rx1; rx++) {
            Identifier tile = MapTiles.tile(rx, rz);
            if (tile == null) {
               continue;
            }

            int x0 = (int)Math.round(originX + rx * MapTiles.SIZE * zoom);
            int x1 = (int)Math.round(originX + (rx + 1) * MapTiles.SIZE * zoom);
            g.blit(RenderPipelines.GUI_TEXTURED, tile, x0, y0, 0.0F, 0.0F, x1 - x0, y1 - y0, MapTiles.SIZE, MapTiles.SIZE, MapTiles.SIZE, MapTiles.SIZE);
         }
      }

      // a faint chunk grid when zoomed in far
      if (zoom >= 6.0) {
         int sx0 = (int)Math.floor(vx * scale);
         int sy0 = (int)Math.floor(vy * scale);
         int sx1 = (int)Math.ceil((vx + vw) * scale);
         int sy1 = (int)Math.ceil((vy + vh) * scale);
         int cx0 = Math.floorDiv((int)Math.floor(this.toWorldX(vx)), 16);
         int cx1 = Math.floorDiv((int)Math.floor(this.toWorldX(vx + vw)), 16) + 1;
         int cz0 = Math.floorDiv((int)Math.floor(this.toWorldZ(vy)), 16);
         int cz1 = Math.floorDiv((int)Math.floor(this.toWorldZ(vy + vh)), 16) + 1;
         for (int cx = cx0; cx <= cx1; cx++) {
            int px = (int)Math.round(originX + cx * 16 * zoom);
            g.fill(px, sy0, px + 1, sy1, 0x1CFFFFFF);
         }

         for (int cz = cz0; cz <= cz1; cz++) {
            int py = (int)Math.round(originY + cz * 16 * zoom);
            g.fill(sx0, py, sx1, py + 1, 0x1CFFFFFF);
         }
      }

      g.pose().popMatrix();
   }

   /// Her face on the map (a small one on the rim when she is beyond it); returns the label of the hovered one.
   private String renderGirls(GuiGraphicsExtractor g, Minecraft mc, List<Row> rows, int mouseX, int mouseY) {
      String hovered = null;
      int vx = this.viewX();
      int vy = this.viewY();
      int vw = this.viewW();
      int vh = this.viewH();
      Row top = null;
      // the picked girl last, so she is on top
      List<Row> order = new ArrayList<>(rows);
      order.sort(Comparator.comparing(row -> row.id.equals(selected)));
      for (Row row : order) {
         if (!row.here) {
            continue;
         }

         double sx = this.toScreenX(row.x);
         double sy = this.toScreenY(row.z);
         int edge = MARKER / 2 + 2;
         boolean beyond = sx < vx + edge || sy < vy + edge || sx > vx + vw - edge || sy > vy + vh - edge;
         int px = (int)Math.round(Mth.clamp(sx, vx + edge, vx + vw - edge));
         int py = (int)Math.round(Mth.clamp(sy, vy + edge, vy + vh - edge));
         boolean picked = row.id.equals(selected);
         int color = colorOf(row.entry);
         if (beyond) {
            int s = 6;
            g.fill(px - s / 2 - 1, py - s / 2 - 1, px + s / 2 + 1, py + s / 2 + 1, picked ? UiTheme.TEXT : color);
            GirlHeads.draw(g, row.entry.type(), row.entry.name(), px - s / 2, py - s / 2, s, color);
            continue;
         }

         int half = MARKER / 2;
         g.fill(px - half - 2, py - half - 2, px + half + 2, py + half + 2, UiTheme.OUTLINE);
         g.fill(px - half - 1, py - half - 1, px + half + 1, py + half + 1, picked ? UiTheme.TEXT : color);
         GirlHeads.draw(g, row.entry.type(), row.entry.name(), px - half, py - half, MARKER, color);
         if (Math.abs(mouseX - px) <= half + 1 && Math.abs(mouseY - py) <= half + 1) {
            hovered = row.entry.name() + "  " + (int)row.distance + "m";
            top = row;
         } else if (picked && top == null) {
            top = row;
         }
      }

      // her name over the hovered (or picked) face
      if (top != null) {
         int px = (int)Math.round(Mth.clamp(this.toScreenX(top.x), vx, vx + vw));
         int py = (int)Math.round(Mth.clamp(this.toScreenY(top.z), vy, vy + vh));
         String name = top.entry.name();
         int tw = UiDraw.font().width(name);
         int ly = py - MARKER / 2 - 14;
         if (ly < vy + 2) {
            ly = py + MARKER / 2 + 4;
         }

         int lx = Mth.clamp(px - tw / 2 - 3, vx + 2, vx + vw - tw - 8);
         g.fill(lx, ly, lx + tw + 6, ly + 11, 0xC0100A12);
         UiDraw.text(g, name, lx + 3, ly + 2, UiTheme.TEXT);
      }

      return hovered;
   }

   /// You: a white arrow with a dark rim, pointing the way you look, drawn in screen pixels.
   private void renderYou(GuiGraphicsExtractor g, Minecraft mc, float a) {
      double scale = guiScale();
      double sx = Mth.clamp(this.toScreenX(Mth.lerp(a, mc.player.xo, mc.player.getX())), this.viewX() + 4, this.viewX() + this.viewW() - 4) * scale;
      double sy = Mth.clamp(this.toScreenY(Mth.lerp(a, mc.player.zo, mc.player.getZ())), this.viewY() + 4, this.viewY() + this.viewH() - 4) * scale;
      double yaw = Math.toRadians(mc.player.getViewYRot(a)) + Math.PI;
      g.pose().pushMatrix();
      g.pose().scale((float)(1.0 / scale), (float)(1.0 / scale));
      arrow(g, sx, sy, yaw, 6.2 * scale, UiTheme.OUTLINE);
      arrow(g, sx, sy, yaw, 4.6 * scale, UiTheme.TEXT);
      g.pose().popMatrix();
   }

   /// Fills an arrow (tip, two wings, a notch at the back) of `radius` turned by `angle`, row by row.
   private static void arrow(GuiGraphicsExtractor g, double cx, double cy, double angle, double radius, int color) {
      double cos = Math.cos(angle);
      double sin = Math.sin(angle);
      int r = (int)Math.ceil(radius) + 1;
      int x0 = (int)Math.floor(cx);
      int y0 = (int)Math.floor(cy);
      for (int dy = -r; dy <= r; dy++) {
         int start = Integer.MIN_VALUE;
         for (int dx = -r; dx <= r + 1; dx++) {
            boolean in = false;
            if (dx <= r) {
               double px = x0 + dx + 0.5 - cx;
               double py = y0 + dy + 0.5 - cy;
               // back to the arrow's own frame (tip at -y)
               double lx = (px * cos + py * sin) / radius;
               double ly = (-px * sin + py * cos) / radius;
               in = inTriangle(lx, ly, 0.0, -1.0, 0.75, 0.85, 0.0, 0.35) || inTriangle(lx, ly, 0.0, -1.0, 0.0, 0.35, -0.75, 0.85);
            }

            if (in && start == Integer.MIN_VALUE) {
               start = dx;
            } else if (!in && start != Integer.MIN_VALUE) {
               g.fill(x0 + start, y0 + dy, x0 + dx, y0 + dy + 1, color);
               start = Integer.MIN_VALUE;
            }
         }
      }
   }

   private static boolean inTriangle(double px, double py, double ax, double ay, double bx, double by, double cx, double cy) {
      double d1 = (px - bx) * (ay - by) - (ax - bx) * (py - by);
      double d2 = (px - cx) * (by - cy) - (bx - cx) * (py - cy);
      double d3 = (px - ax) * (cy - ay) - (cx - ax) * (py - ay);
      boolean negative = d1 < 0 || d2 < 0 || d3 < 0;
      boolean positive = d1 > 0 || d2 > 0 || d3 > 0;
      return !(negative && positive);
   }

   /// North mark, buttons, the bottom bar (spot under the cursor or yours, a scale) and the hint.
   private void renderOverlay(GuiGraphicsExtractor g, Minecraft mc, List<Row> rows, int mouseX, int mouseY, String hovered) {
      int vx = this.viewX();
      int vy = this.viewY();
      int vw = this.viewW();
      int vh = this.viewH();

      // north
      int nx = vx + vw / 2;
      g.fill(nx - 6, vy + 3, nx + 7, vy + 15, 0xC0100A12);
      g.fill(nx - 1, vy + 1, nx + 2, vy + 3, UiTheme.GOLD);
      UiDraw.centeredText(g, "N", nx + 1, vy + 5, UiTheme.GOLD);

      // buttons
      int bx = vx + vw - BUTTON - 3;
      int hoveredButton = this.buttonAt(mouseX, mouseY);
      for (int i = 0; i < 3; i++) {
         int by = vy + 3 + i * (BUTTON + 2);
         boolean active = i != 1 || zoomIndex < ZOOMS.length - 1;
         active &= i != 2 || zoomIndex > 0;
         UiDraw.button(g, bx, by, BUTTON, BUTTON, UiTheme.ROW, hoveredButton == i, active);
         int cx = bx + BUTTON / 2;
         int cy = by + BUTTON / 2;
         int ink = active ? UiTheme.TEXT : UiTheme.DISABLED;
         if (i == 0) {   // a target: you
            g.fill(cx - 3, cy, cx + 3, cy + 1, ink);
            g.fill(cx, cy - 3, cx + 1, cy + 4, ink);
            g.fill(cx - 4, cy - 4, cx - 2, cy - 3, ink);
            g.fill(cx + 3, cy - 4, cx + 5, cy - 3, ink);
            g.fill(cx - 4, cy + 4, cx - 2, cy + 5, ink);
            g.fill(cx + 3, cy + 4, cx + 5, cy + 5, ink);
         } else {
            g.fill(cx - 3, cy, cx + 4, cy + 1, ink);
            if (i == 1) {
               g.fill(cx, cy - 3, cx + 1, cy + 4, ink);
            }
         }
      }

      // bottom bar
      int barY = vy + vh - 12;
      g.fill(vx, barY, vx + vw, vy + vh, 0xB0100A12);
      // the picked girl in another dimension: say where she is
      Row away = rows.stream().filter(row -> row.id.equals(selected) && !row.here).findFirst().orElse(null);
      String text;
      if (hovered != null) {
         text = hovered;
      } else if (hoveredButton >= 0) {
         text = I18n.get(switch (hoveredButton) {
            case 0 -> "goonercraft.ui.map.center";
            case 1 -> "goonercraft.ui.map.zoom_in";
            default -> "goonercraft.ui.map.zoom_out";
         });
      } else if (this.overMap(mouseX, mouseY)) {
         int wx = Mth.floor(this.toWorldX(mouseX));
         int wz = Mth.floor(this.toWorldZ(mouseY));
         boolean known = ExploredMap.chunk(wx >> 4, wz >> 4) != null;
         text = I18n.get(known ? "goonercraft.ui.map.cursor" : "goonercraft.ui.map.cursor_unexplored", wx, wz);
      } else if (away != null) {
         text = I18n.get("goonercraft.ui.map.away", away.entry.name(), dimensionName(away.entry.dimension()));
      } else if (mc.player != null) {
         text = I18n.get("goonercraft.ui.map.you", mc.player.getBlockX(), mc.player.getBlockY(), mc.player.getBlockZ());
      } else {
         text = I18n.get("goonercraft.ui.map.help");
      }

      // scale: the first round length at least 24 GUI px long
      int blocks = SCALES[SCALES.length - 1];
      for (int s : SCALES) {
         if (s * perBlock() >= 24.0) {
            blocks = s;
            break;
         }
      }

      int length = (int)Math.round(blocks * perBlock());
      String label = I18n.get("goonercraft.ui.map.scale", blocks);
      int labelWidth = UiDraw.font().width(label);
      int scaleRight = vx + vw - 4;
      int scaleLeft = scaleRight - length;
      g.fill(scaleLeft, barY + 8, scaleRight, barY + 9, UiTheme.TEXT);
      g.fill(scaleLeft, barY + 5, scaleLeft + 1, barY + 9, UiTheme.TEXT);
      g.fill(scaleRight - 1, barY + 5, scaleRight, barY + 9, UiTheme.TEXT);
      UiDraw.text(g, label, scaleLeft - labelWidth - 3, barY + 2, UiTheme.MUTED);
      int room = scaleLeft - labelWidth - 3 - (vx + 4) - 4;
      UiDraw.text(g, UiDraw.font().plainSubstrByWidth(text, room), vx + 4, barY + 2, UiTheme.TEXT);
   }

   // ---- input ------------------------------------------------------------------------------------------------------

   private void pick(Row row) {
      selected = row.id;
      if (row.here) {
         mode = Mode.GIRL;
      }

      UiSounds.click();
   }

   private void zoomBy(int steps, double mouseX, double mouseY, boolean atCursor) {
      int next = Mth.clamp(zoomIndex + steps, 0, ZOOMS.length - 1);
      if (next == zoomIndex) {
         return;
      }

      if (atCursor && mode == Mode.FREE) {
         this.anchored = true;
         this.anchorScreenX = mouseX;
         this.anchorScreenY = mouseY;
         this.anchorWorldX = this.toWorldX(mouseX);
         this.anchorWorldZ = this.toWorldZ(mouseY);
      } else {
         this.anchored = false;
      }

      zoomIndex = next;
   }

   @Override
   public boolean mouseClicked(double mouseX, double mouseY, int button) {
      List<Row> rows = this.rows();
      if (inside(mouseX, mouseY, this.x, this.y, LIST_WIDTH, this.h)) {
         int index = this.scroll + (int)((mouseY - this.y - 1) / ROW_HEIGHT);
         if (index >= 0 && index < rows.size()) {
            this.pick(rows.get(index));
         }

         return true;
      }

      if (!this.overMap(mouseX, mouseY)) {
         return false;
      }

      int pressed = this.buttonAt(mouseX, mouseY);
      if (pressed >= 0) {
         if (pressed == 0) {
            mode = Mode.YOU;
         } else {
            this.zoomBy(pressed == 1 ? 1 : -1, mouseX, mouseY, false);
         }

         UiSounds.click();
         return true;
      }

      for (Row row : rows) {
         if (row.here) {
            double sx = this.toScreenX(row.x);
            double sy = this.toScreenY(row.z);
            if (this.overMap(sx, sy) && Math.abs(mouseX - sx) <= MARKER / 2.0 + 1 && Math.abs(mouseY - sy) <= MARKER / 2.0 + 1) {
               this.pick(row);
               return true;
            }
         }
      }

      if (button == 1) {   // right click: back to you
         mode = Mode.YOU;
         UiSounds.click();
         return true;
      }

      this.dragging = true;
      return true;
   }

   @Override
   public boolean mouseDragged(double mouseX, double mouseY, int button, double dx, double dy) {
      if (this.dragging) {
         mode = Mode.FREE;
         this.anchored = false;
         centreX -= dx / perBlock();
         centreZ -= dy / perBlock();
         return true;
      }

      return false;
   }

   @Override
   public void mouseReleased(double mouseX, double mouseY, int button) {
      this.dragging = false;
   }

   @Override
   public boolean mouseScrolled(double mouseX, double mouseY, double scroll) {
      if (this.overMap(mouseX, mouseY)) {
         this.zoomBy((int)Math.signum(scroll), mouseX, mouseY, true);
         return true;
      }

      if (inside(mouseX, mouseY, this.x, this.y, LIST_WIDTH, this.h)) {
         this.scroll -= (int)Math.signum(scroll);
         return true;
      }

      return false;
   }
}
