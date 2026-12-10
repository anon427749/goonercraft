package com.goonercraft.client.gui.ui;

import com.goonercraft.character.CharacterDefinition;
import com.goonercraft.character.CharacterDefinitions;
import com.goonercraft.entity.BaseGirlEntity;
import com.goonercraft.progress.PlayerProgress;
import com.goonercraft.scene.SceneDefinition;
import com.goonercraft.scene.SceneDefinitions;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;

/// The index (codex, roadmap 2): one page per girl, grouped in collapsible chapters - CHAPTER 1 (green, overworld),
/// CHAPTER 2 (red, Nether), CHAPTER 3 (end stone yellow, End). Each chapter's boss (Galath, Amalyth) closes its chapter,
/// in rainbow. A girl the player hasn't met yet ([PlayerProgress#hasDiscovered] `girl:<id>`) is `???` (a boss in rainbow).
///
/// Her page: a live preview (drag to turn her, wheel to zoom), name, chapter, where she lives, bond, her text and her
/// services with their prices (or what still locks them). Everything comes from her character file
/// (`data/<ns>/characters/<girl>.json`: `index.description` / `location` / `chapter` / `boss`).
public class IndexTab extends UiTab {
   private static final int LIST_WIDTH = 104;
   private static final int PREVIEW_WIDTH = 92;
   /// Chapters folded shut (0 = bosses); kept while the game runs.
   private static final Set<Integer> COLLAPSED = new HashSet<>();
   private static String selectedId;
   /// Scroll the list to the selected girl on the next frame ([#portSelect]).
   private static boolean scrollToSelected;
   /// The list shows the story girls (the LewdHeart girls and the bosses) instead of the others.
   private static boolean storyList;
   /// Her page shows her scenes instead of her overview.
   private static boolean scenesPage;
   private static final int TABS_HEIGHT = 14;
   private static final int ICON = 12;

   private final List<Row> rows = new ArrayList<>();
   private final Map<String, LivingEntity> previews = new HashMap<>();
   private int scroll;
   private float spin = 20.0F;   // degrees; about 20 faces the viewer
   private float zoom = 1.0F;
   private boolean dragging;
   private int pageTabsX;
   private int pageTabsY = -100;
   private int pageTabsW;

   /// A line of the list: a chapter header or a girl.
   private record Row(int chapter, CharacterDefinition girl) {
   }

   @Override
   public Component title() {
      return Component.translatable("goonercraft.ui.index");
   }

   @Override
   public String icon() {
      return "index";   // a book
   }

   @Override
   public void init(UiWindowScreen screen, int x, int y, int w, int h) {
      super.init(screen, x, y, w, h);
      this.buildRows();
   }

   private static int group(CharacterDefinition girl) {
      return Math.max(1, Math.min(3, girl.chapter));
   }

   private void buildRows() {
      this.rows.clear();
      List<CharacterDefinition> all = new ArrayList<>(CharacterDefinitions.all());
      all.sort(Comparator.<CharacterDefinition, Boolean>comparing(girl -> girl.boss).thenComparingInt(girl -> girl.order).thenComparing(girl -> girl.id.getPath()));   // bosses last, the rest in story order
      all.removeIf(girl -> story(girl) != storyList);
      for (int chapter : new int[]{1, 2, 3}) {
         List<CharacterDefinition> in = all.stream().filter(girl -> group(girl) == chapter).toList();
         if (in.isEmpty()) {
            continue;
         }

         this.rows.add(new Row(chapter, null));
         if (!COLLAPSED.contains(chapter)) {
            for (CharacterDefinition girl : in) {
               this.rows.add(new Row(chapter, girl));
            }
         }
      }

      if (selectedId == null || all.stream().noneMatch(girl -> girl.id.toString().equals(selectedId))) {
         selectedId = all.stream().filter(IndexTab::discovered).map(girl -> girl.id.toString()).findFirst()
            .orElse(all.isEmpty() ? null : all.get(0).id.toString());
      }
   }

   /// A story girl: one with an LewdHeart, or a boss.
   static boolean story(CharacterDefinition girl) {
      return girl.boss || com.goonercraft.item.LewdHeartItem.HEARTS.containsKey(girl.id.getPath());
   }

   /// Her keepsake: her LewdHeart, or a boss's binding artifact (null: none).
   static net.minecraft.world.item.Item keepsake(CharacterDefinition girl) {
      return switch (girl.id.getPath()) {
         case "galath" -> com.goonercraft.item.GalathCoinItem.GALATH_COIN;
         case "amalyth" -> com.goonercraft.item.AmalythCrystalItem.CRYSTAL;
         default -> com.goonercraft.item.LewdHeartItem.HEARTS.get(girl.id.getPath());
      };
   }

   private static net.minecraft.resources.Identifier keepsakeSprite(CharacterDefinition girl) {
      String path = switch (girl.id.getPath()) {
         case "galath" -> "galath_horn";
         case "amalyth" -> "amalyth_crystal";
         default -> "lewd_heart_" + girl.id.getPath();
      };
      return net.minecraft.resources.Identifier.fromNamespaceAndPath("goonercraft", "textures/item/" + path + ".png");
   }

   /// Whether he has earned her keepsake (her heart given, the boss bound; or he carries it).
   static boolean earned(CharacterDefinition girl) {
      Minecraft mc = Minecraft.getInstance();
      net.minecraft.world.item.Item item = keepsake(girl);
      if (mc.player == null || item == null) {
         return false;
      }

      String flag = switch (girl.id.getPath()) {
         case "galath" -> com.goonercraft.story.Story.GALATH_BOUND;
         case "amalyth" -> com.goonercraft.story.Story.AMALYTH_BOUND;
         default -> "heart_" + girl.id.getPath();
      };
      return com.goonercraft.story.Story.has(mc.player, flag) || mc.player.getInventory().countItem(item) > 0;
   }

   /// Her keepsake's picture, blacked out until he has earned it; hovered: its name, or ???.
   private static void drawKeepsake(GuiGraphicsExtractor g, CharacterDefinition girl, int x, int y, int size, int mouseX, int mouseY) {
      net.minecraft.world.item.Item item = keepsake(girl);
      if (item == null) {
         return;
      }

      boolean earned = earned(girl);
      g.blit(net.minecraft.client.renderer.RenderPipelines.GUI_TEXTURED, keepsakeSprite(girl), x, y, 0.0F, 0.0F, size, size, 16, 16, 16, 16,
         earned ? 0xFFFFFFFF : 0xFF000000);
      if (inside(mouseX, mouseY, x, y, size, size)) {
         g.setTooltipForNextFrame(UiDraw.font(), earned ? new ItemStack(item).getHoverName() : Component.literal("???"), mouseX, mouseY);
      }
   }

   /// Whether he has finished this scene with anyone (the index reveals it then).
   static boolean sceneDone(PlayerProgress progress, String scene) {
      if (progress.hasDiscovered("scene:" + scene)) {
         return true;
      }

      String tail = ":" + scene;   // from before the index kept them: the bond's "served:<her uuid>:<scene>"
      return progress.unlocked().stream().anyMatch(key -> key.startsWith("served:") && key.endsWith(tail));
   }

   static boolean discovered(CharacterDefinition girl) {
      Minecraft mc = Minecraft.getInstance();
      return mc.player != null && PlayerProgress.of(mc.player).hasDiscovered("girl:" + girl.id.getPath());
   }

   private CharacterDefinition selected() {
      for (CharacterDefinition girl : CharacterDefinitions.all()) {
         if (girl.id.toString().equals(selectedId)) {
            return girl;
         }
      }

      return null;
   }

   private int visibleRows() {
      return (this.h - 2 - TABS_HEIGHT) / UiTheme.ROW_HEIGHT;
   }

   private int listTop() {
      return this.y + 1 + TABS_HEIGHT;
   }

   /// Two tabs side by side, the picked one lit.
   private static void drawTabs(GuiGraphicsExtractor g, int x, int y, int w, String first, String second, boolean secondOn, int mouseX, int mouseY) {
      int half = w / 2;
      for (int i = 0; i < 2; i++) {
         int tx = x + i * half;
         int tw = i == 0 ? half : w - half;
         boolean on = (i == 1) == secondOn;
         boolean hovered = inside(mouseX, mouseY, tx, y, tw, TABS_HEIGHT - 1);
         UiDraw.button(g, tx, y, tw, TABS_HEIGHT - 1, on ? UiTheme.PRIMARY : UiTheme.ROW, hovered, true);
         UiDraw.centeredText(g, i == 0 ? first : second, tx + tw / 2, y + 3, on ? UiTheme.TEXT : UiTheme.MUTED);
      }
   }

   /// Which of two tabs at (x, y, w) the point is on: 0, 1, or -1 (neither).
   private static int tabAt(double mouseX, double mouseY, int x, int y, int w) {
      if (!inside(mouseX, mouseY, x, y, w, TABS_HEIGHT - 1)) {
         return -1;
      }

      return mouseX < x + w / 2 ? 0 : 1;
   }

   // ---- drawing ---------------------------------------------------------------------------------------------------

   @Override
   public void render(GuiGraphicsExtractor g, int mouseX, int mouseY, float a) {
      UiDraw.well(g, this.x, this.y, LIST_WIDTH, this.h);
      drawTabs(g, this.x + 1, this.y + 1, LIST_WIDTH - 2, I18n.get("goonercraft.ui.index.tab.girls"), I18n.get("goonercraft.ui.index.tab.story"), storyList, mouseX, mouseY);
      int shown = this.visibleRows();
      if (scrollToSelected) {
         scrollToSelected = false;
         for (int i = 0; i < this.rows.size(); i++) {
            if (this.rows.get(i).girl != null && this.rows.get(i).girl.id.toString().equals(selectedId)) {
               this.scroll = Math.max(0, i - shown / 2);
            }
         }
      }

      this.scroll = Math.max(0, Math.min(this.scroll, this.rows.size() - shown));
      for (int i = 0; i < shown && this.scroll + i < this.rows.size(); i++) {
         Row row = this.rows.get(this.scroll + i);
         int ry = this.listTop() + i * UiTheme.ROW_HEIGHT;
         boolean hovered = inside(mouseX, mouseY, this.x + 1, ry, LIST_WIDTH - 2, UiTheme.ROW_HEIGHT);
         if (row.girl == null) {
            this.drawHeader(g, row.chapter, this.x + 1, ry, hovered);
         } else {
            boolean selected = row.girl.id.toString().equals(selectedId);
            if (selected || hovered) {
               UiDraw.row(g, this.x + 1, ry, LIST_WIDTH - 2, UiTheme.ROW_HEIGHT - 1, selected);
            }

            int nx = this.x + 12;
            if (storyList) {   // her keepsake before her name
               drawKeepsake(g, row.girl, this.x + 5, ry + 1, ICON, mouseX, mouseY);
               nx = this.x + 8 + ICON;
            }

            if (discovered(row.girl)) {
               if (row.girl.boss) {
                  UiDraw.rainbowText(g, name(row.girl), nx, ry + 3);
               } else {
                  UiDraw.text(g, name(row.girl), nx, ry + 3, UiTheme.TEXT);
               }
            } else if (row.girl.boss) {
               UiDraw.rainbowText(g, "???", nx, ry + 3);
            } else {
               UiDraw.text(g, "???", nx, ry + 3, UiTheme.DISABLED);
            }
         }
      }

      if (this.rows.size() > shown) {
         int track = this.h - 4 - TABS_HEIGHT;
         int knob = Math.max(8, track * shown / this.rows.size());
         int ky = this.listTop() + 1 + (track - knob) * this.scroll / Math.max(1, this.rows.size() - shown);
         g.fill(this.x + LIST_WIDTH - 4, ky, this.x + LIST_WIDTH - 2, ky + knob, UiTheme.PANEL_HI);
      }

      this.drawPage(g, mouseX, mouseY);
   }

   private void drawHeader(GuiGraphicsExtractor g, int chapter, int x, int y, boolean hovered) {
      if (hovered) {
         g.fill(x, y, x + LIST_WIDTH - 2, y + UiTheme.ROW_HEIGHT - 1, UiTheme.ROW);
      }

      String arrow = COLLAPSED.contains(chapter) ? ">" : "v";
      UiDraw.text(g, arrow, x + 3, y + 3, UiTheme.MUTED);
      if (chapter == 0) {
         UiDraw.rainbowText(g, "???", x + 11, y + 3);
      } else {
         UiDraw.text(g, I18n.get("goonercraft.ui.chapter", chapter), x + 11, y + 3, UiTheme.chapterColor(chapter));
      }
   }

   private void drawPage(GuiGraphicsExtractor g, int mouseX, int mouseY) {
      CharacterDefinition girl = this.selected();
      int px = this.x + LIST_WIDTH + UiTheme.GAP;
      int pw = this.w - LIST_WIDTH - UiTheme.GAP;
      if (girl == null) {
         return;
      }

      boolean known = discovered(girl);
      // she faces you and sways a little; drag to turn her
      float sway = this.dragging ? 0.0F : (float)Math.sin(net.minecraft.util.Util.getMillis() / 1400.0) * 18.0F;
      UiDraw.entityBox(g, px, this.y, PREVIEW_WIDTH, this.h, known ? this.preview(girl) : null, this.spin + sway, this.zoom);

      int tx = px + PREVIEW_WIDTH + UiTheme.PAD;
      int tw = pw - PREVIEW_WIDTH - UiTheme.PAD;
      int ty = this.y + 2;
      if (!known) {
         if (girl.boss) {
            UiDraw.rainbowText(g, "???", tx, ty);
         } else {
            UiDraw.text(g, "???", tx, ty, UiTheme.DISABLED);
         }

         ty += 14;
         for (FormattedCharSequence line : UiDraw.font().split(Component.translatable(com.goonercraft.girl.Pronouns.key(girl.id.toString(), "goonercraft.ui.index.unknown")), tw)) {
            g.text(UiDraw.font(), line, tx, ty, UiTheme.MUTED, true);
            ty += 10;
         }

         return;
      }

      if (girl.boss) {
         UiDraw.rainbowText(g, name(girl), tx, ty);
      } else {
         UiDraw.text(g, name(girl), tx, ty, UiTheme.ACCENT_HI);
      }

      String chapter = girl.boss ? I18n.get("goonercraft.ui.chapter_boss", girl.chapter) : I18n.get("goonercraft.ui.chapter", girl.chapter);
      UiDraw.text(g, chapter, tx + tw - UiDraw.font().width(chapter), ty, UiTheme.chapterColor(girl.chapter));
      ty += 13;
      drawTabs(g, tx, ty, tw, I18n.get("goonercraft.ui.index.overview"), I18n.get("goonercraft.ui.index.scenes"), scenesPage, mouseX, mouseY);
      this.pageTabsX = tx;
      this.pageTabsY = ty;
      this.pageTabsW = tw;
      ty += TABS_HEIGHT + 4;
      if (scenesPage) {
         this.drawScenes(g, girl, tx, ty, tw);
         return;
      }

      if (girl.location != null) {
         ty = this.wrapped(g, I18n.get("goonercraft.ui.index.where") + " " + I18n.get(girl.location), tx, ty, tw, UiTheme.TEXT, 3);
      }

      Minecraft mc = Minecraft.getInstance();
      int bond = mc.player == null ? 0 : PlayerProgress.of(mc.player).reputationWith(girl.id.getPath());
      UiDraw.text(g, I18n.get("goonercraft.ui.index.bond", bond), tx, ty, UiTheme.GOLD);
      ty += 13;
      if (keepsake(girl) != null) {   // her LewdHeart (a boss: her artifact), blacked out until he has it
         String label = I18n.get(girl.boss ? "goonercraft.ui.index.artifact" : "goonercraft.ui.index.heart");
         UiDraw.text(g, label, tx, ty + 4, UiTheme.MUTED);
         drawKeepsake(g, girl, tx + UiDraw.font().width(label) + 4, ty, 16, mouseX, mouseY);
         ty += 20;
      }

      if (girl.description != null) {
         int lines = Math.max(1, (this.y + this.h - 4 - ty) / 10);
         this.wrapped(g, I18n.get(girl.description), tx, ty, tw, UiTheme.MUTED, lines);
      }
   }

   /// Her scenes: the ones he has done by name, the rest ???; each with its price or what still locks it.
   private void drawScenes(GuiGraphicsExtractor g, CharacterDefinition girl, int x, int y, int w) {
      List<CharacterDefinition.Service> services = girl.services.values().stream().filter(service -> {
         SceneDefinition scene = SceneDefinitions.get(service.scene);
         return scene == null || scene.menu != null && scene.form == null;
      }).toList();
      if (services.isEmpty()) {
         this.wrapped(g, I18n.get(com.goonercraft.girl.Pronouns.key(girl.id.toString(), "goonercraft.ui.index.no_scenes")), x, y, w, UiTheme.MUTED, 3);
         return;
      }

      Minecraft mc = Minecraft.getInstance();
      PlayerProgress progress = mc.player == null ? PlayerProgress.EMPTY : PlayerProgress.of(mc.player);
      long done = services.stream().filter(service -> sceneDone(progress, service.scene)).count();
      UiDraw.text(g, I18n.get("goonercraft.ui.index.scenes_done", done, services.size()), x, y, UiTheme.GOLD);
      y += 13;
      int fit = Math.max(0, (this.y + this.h - 2 - y) / 13);
      for (CharacterDefinition.Service service : services.subList(0, Math.min(fit, services.size()))) {
         this.drawService(g, girl, service, x, y, w, sceneDone(progress, service.scene));
         y += 13;
      }
   }

   private void drawService(GuiGraphicsExtractor g, CharacterDefinition girl, CharacterDefinition.Service service, int x, int y, int w, boolean done) {
      SceneDefinition scene = SceneDefinitions.get(service.scene);
      String name = scene != null && scene.menu != null ? I18n.get(scene.menu) : service.scene.substring(service.scene.lastIndexOf('/') + 1);
      Minecraft mc = Minecraft.getInstance();
      PlayerProgress progress = mc.player == null ? PlayerProgress.EMPTY : PlayerProgress.of(mc.player);
      boolean locked = service.needsUnlock && !progress.isUnlocked(service.scene)
         || service.reputation > progress.reputationWith(girl.id.getPath());
      UiDraw.text(g, done ? name : "???", x, y + 2, !done || locked ? UiTheme.DISABLED : UiTheme.TEXT);
      ItemStack price = service.priceItem == null ? ItemStack.EMPTY : new ItemStack(service.priceItem, Math.max(1, service.priceCount));
      String text;
      int color;
      Integer gate = scene == null || scene.menu == null ? null : girl.bondGates.get(scene.menu);
      if (service.reputation > progress.reputationWith(girl.id.getPath())) {
         price = ItemStack.EMPTY;
         text = I18n.get("goonercraft.ui.index.needs_bond", service.reputation);
         color = UiTheme.MUTED;
      } else if (gate != null && gate > 0) {   // she offers it once they are that close (bond_gates)
         text = I18n.get("goonercraft.ui.index.from_bond", com.goonercraft.progress.Bond.name(gate).getString());
         color = UiTheme.MUTED;
      } else if (locked) {
         price = ItemStack.EMPTY;
         text = I18n.get("goonercraft.ui.index.locked");
         color = UiTheme.BAD;
      } else if (price.isEmpty()) {
         text = I18n.get("goonercraft.ui.index.free");
         color = UiTheme.GOOD;
      } else {
         text = price.getCount() + "x";
         color = UiTheme.GOLD;
      }

      UiDraw.chip(g, x + w - UiDraw.chipWidth(price, text), y, price, text, color);
   }

   private int wrapped(GuiGraphicsExtractor g, String text, int x, int y, int w, int color, int maxLines) {
      int n = 0;
      for (FormattedCharSequence line : UiDraw.font().split(Component.literal(text), w)) {
         if (n++ >= maxLines) {
            break;
         }

         g.text(UiDraw.font(), line, x, y, color, true);
         y += 10;
      }

      return y + 3;
   }

   static String name(CharacterDefinition girl) {
      return I18n.get(girl.name);
   }

   /// Her preview entity (made once per window, never added to the level).
   private LivingEntity preview(CharacterDefinition girl) {
      return this.previews.computeIfAbsent(girl.id.toString(), id -> {
         Minecraft mc = Minecraft.getInstance();
         Entity entity = BuiltInRegistries.ENTITY_TYPE.getOptional(girl.id).map(type -> type.create(mc.level, EntitySpawnReason.LOAD)).orElse(null);
         if (entity instanceof BaseGirlEntity preview) {
            preview.setLocallyRegistered(true);
         }

         return entity instanceof LivingEntity living ? living : null;
      });
   }

   // ---- input -----------------------------------------------------------------------------------------------------

   @Override
   public boolean mouseClicked(double mouseX, double mouseY, int button) {
      int listTab = tabAt(mouseX, mouseY, this.x + 1, this.y + 1, LIST_WIDTH - 2);
      if (listTab >= 0) {
         if ((listTab == 1) != storyList) {
            storyList = listTab == 1;
            selectedId = null;   // the first girl of that list
            this.scroll = 0;
            UiSounds.page();
            this.buildRows();
         }

         return true;
      }

      int pageTab = tabAt(mouseX, mouseY, this.pageTabsX, this.pageTabsY, this.pageTabsW);
      if (pageTab >= 0) {
         if ((pageTab == 1) != scenesPage) {
            scenesPage = pageTab == 1;
            UiSounds.click();
         }

         return true;
      }

      if (inside(mouseX, mouseY, this.x + 1, this.listTop(), LIST_WIDTH - 2, this.h - 2 - TABS_HEIGHT)) {
         int index = this.scroll + (int)((mouseY - this.listTop()) / UiTheme.ROW_HEIGHT);
         if (index >= 0 && index < this.rows.size()) {
            Row row = this.rows.get(index);
            if (row.girl == null) {
               if (!COLLAPSED.remove(row.chapter)) {
                  COLLAPSED.add(row.chapter);
               }

               UiSounds.click();
               this.buildRows();
            } else if (!row.girl.id.toString().equals(selectedId)) {
               selectedId = row.girl.id.toString();
               this.zoom = 1.0F;
               this.spin = 20.0F;
               UiSounds.page();
            }

            return true;
         }
      }

      int px = this.x + LIST_WIDTH + UiTheme.GAP;
      this.dragging = inside(mouseX, mouseY, px, this.y, PREVIEW_WIDTH, this.h);
      return this.dragging;
   }

   @Override
   public boolean mouseDragged(double mouseX, double mouseY, int button, double dx, double dy) {
      if (this.dragging) {
         this.spin += (float)dx * 2.5F;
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
      if (inside(mouseX, mouseY, this.x, this.y, LIST_WIDTH, this.h)) {
         this.scroll -= (int)Math.signum(scroll);
         return true;
      }

      int px = this.x + LIST_WIDTH + UiTheme.GAP;
      if (inside(mouseX, mouseY, px, this.y, PREVIEW_WIDTH, this.h)) {
         this.zoom = Math.max(1.0F, Math.min(2.6F, this.zoom + (float)scroll * 0.2F));
         return true;
      }

      return false;
   }

   /// Port test / screenshots: shows `girl` (entity id path) and opens her chapter.
   public static void portSelect(String girl) {
      for (CharacterDefinition definition : CharacterDefinitions.all()) {
         if (definition.id.getPath().equals(girl)) {
            selectedId = definition.id.toString();
            storyList = story(definition);
            COLLAPSED.remove(group(definition));
            scrollToSelected = true;
         }
      }
   }

   /// Port test / screenshots: her page on its scenes tab (or the overview).
   public static void portScenes(boolean scenes) {
      scenesPage = scenes;
   }

   /// Port test / screenshots: folds chapter `chapter` (0 = bosses) shut or open.
   public static void portCollapse(int chapter, boolean collapsed) {
      if (collapsed) {
         COLLAPSED.add(chapter);
      } else {
         COLLAPSED.remove(chapter);
      }
   }
}
