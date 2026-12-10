package com.goonercraft.client.gui;

import com.goonercraft.client.compat.PortGuiDraw;
import com.goonercraft.entity.BaseGirlEntity;
import com.goonercraft.entity.BoneType;
import com.goonercraft.entity.CustomModelEntity;
import com.goonercraft.util.RotationHelper;
import com.goonercraft.util.ServerWhitelistManager;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Map.Entry;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.util.Mth;

/**
 * Scrollable list of model/part entries shown in the {@link ClothingScreen}
 * customization GUI. One row per {@link BoneType} (plus a special "add custom
 * part" row), each row rendering a preview of the currently selected model via
 * a temporary {@link CustomModelEntity} and offering the girl-specific part
 * toggles and the "cross/next" buttons.
 * <p>
 * <b>Data flow.</b> Entries are rebuilt every frame from
 * {@link ClothingScreen#bonePartSelections} (static custom-part registry map) and
 * {@link ServerWhitelistManager#getModelParts}. Preview {@link CustomModelEntity}s
 * are created and {@code removeEntityDangerously}-removed within a single draw
 * call — they must never outlive the frame, and drawing must not happen while
 * the entity list is being ticked.
 * <p>
 * CLIENT-side only. Scrolling is mouse-wheel driven and ignores the vanilla
 * scroll bar (bar is drawn but non-functional by design).
 */
/// Was a `GuiListExtended`. Everything it used of the 1.12 `GuiSlot` (geometry, scroll amount, the custom scroll bar,
/// wheel scrolling, per-row drawing and click routing) is kept here; the parent [ClothingScreen] drives it.
public class CustomModelList {
   static final int TEXT_COLOR = 3809871;
   static final List<BoneType> boneTypes = Arrays.asList(BoneType.values());
   static final String PLACEHOLDER_NAME = "MMMMMMMMMM";
   protected static int SCROLL_SPEED = 200;
   private List<CustomModelList.ModelListEntry> entries = new ArrayList<>();
   ClothingScreen parentScreen;
   boolean needsRefresh = false;
   float scrollOffset = 0.0F;
   // ---- old GuiSlot state ----
   final Minecraft mc;
   int width;
   int height;
   int top;
   int bottom;
   int left;
   int right;
   final int slotHeight;
   int mouseX;
   int mouseY;
   float amountScrolled;
   boolean visible = true;
   int headerPadding = 0;

   public CustomModelList(Minecraft mc, ClothingScreen parentScreen) {
      this.mc = mc;
      this.width = parentScreen.width / 2;
      this.height = parentScreen.height;
      this.top = 0;
      this.bottom = parentScreen.height;
      this.slotHeight = 30;
      this.left = 0;
      this.right = this.width;
      SCROLL_SPEED = parentScreen.width / 2;
      this.parentScreen = parentScreen;
   }

   public CustomModelList.ModelListEntry getListEntry(int index) {
      return this.entries.get(index);
   }

   protected int getSize() {
      return this.entries.size();
   }

   protected int getScrollBarX() {
      return 0;
   }

   /// Old `GuiSlot.getListWidth()`.
   public int getListWidth() {
      return 220;
   }

   protected int getContentHeight() {
      return this.getSize() * this.slotHeight + this.headerPadding;
   }

   public int getMaxScroll() {
      return Math.max(0, this.getContentHeight() - (this.bottom - this.top - 4));
   }

   protected void bindAmountScrolled() {
      this.amountScrolled = Mth.clamp(this.amountScrolled, 0.0F, (float)this.getMaxScroll());
   }

   public void scrollBy(int amount) {
      this.amountScrolled += amount;
      this.bindAmountScrolled();
   }

   public int getAmountScrolled() {
      return (int)this.amountScrolled;
   }

   public boolean isMouseYWithinSlotBounds(int y) {
      return y >= this.top && y <= this.bottom && this.mouseX >= this.left && this.mouseX <= this.right;
   }

   protected void drawContainerBackground(GuiGraphicsExtractor graphics) {
   }

   /**
    * Scrolls by one half-slot per wheel notch, but only while the cursor is
    * within the list bounds.
    */
   /// Old `handleMouseInput`; `wheel` is the old `Mouse.getEventDWheel()`.
   public void handleMouseInput(int wheel) {
      if (this.isMouseYWithinSlotBounds(this.mouseY)) {
         int wheelDelta = wheel;
         if (wheelDelta != 0) {
            byte direction;
            if (wheelDelta > 0) {
               direction = -1;
            } else {
               direction = 1;
            }

            this.amountScrolled = this.amountScrolled + direction * this.slotHeight / 2;
         }
      }
   }

   protected void overlayBackground(int left, int top, int alpha1, int alpha2) {
   }

   /**
    * Vertically centers the list on screen when the content fits, otherwise
    * pins it to the top so scrolling covers the full content height.
    */
   void updateScrollbar() {
      int contentHeight = this.entries.size() * this.slotHeight;
      if (contentHeight > this.height) {
         this.top = 0;
      } else {
         int remaining = this.height - contentHeight;
         this.top = remaining / 2;
      }
   }

   /**
    * Rebuilds and sorts the entries from {@link ClothingScreen#bonePartSelections} (BoneType ->
    * (model names, selected index)), prepends the {@code cross} entry to the
    * custom-bone models, appends the "add custom part" row (only when at least
    * one custom bone exists), then refreshes scroll state.
    */
   public void drawScreen(int mouseX, int mouseY, float partialTicks) {
      this.entries.clear();
      int customBoneCount = 0;

      for (Entry entry : ClothingScreen.bonePartSelections) {
         BoneType boneType = (BoneType)entry.getKey();
         Entry data = (Entry)entry.getValue();
         // Legacy rows: girl-specific parts (scale sliders) and custom-bone parts
         // are part of the old wardrobe. The reskin browser adds a NEW overlay on
         // top; keep both working (renderer crash-guards missing legacy models).
         this.entries.add(new CustomModelList.ModelListEntry(boneType, (List<String>)data.getKey(), (Integer)data.getValue()));
         if (BoneType.CUSTOM_BONE.equals(entry.getKey())) {
            customBoneCount++;
         }
      }

      this.entries.sort(Comparator.comparingInt(entry -> boneTypes.indexOf(entry.boneType)));
      List customParts = ServerWhitelistManager.getModelParts(this.parentScreen.previewGirl).get(BoneType.CUSTOM_BONE);
      customParts.add(0, "cross");
      this.entries.add(new CustomModelList.ModelListEntry(customBoneCount > 1));
      this.updateScrollbar();
      this.onMouseMove(mouseX, mouseY, partialTicks);
      if (this.needsRefresh) {
         this.scrollBy(999999);
         this.needsRefresh = false;
      }
   }

   /**
    * Full draw pass: background, selection box and a hand-rolled scroll bar
    * (track, thumb and highlight) rendered with immediate-mode GL quads.
    * Mostly vanilla {@link GuiListExtended} machinery, kept because the custom
    * entries need precise mouse-hit testing.
    */
   void onMouseMove(int mouseX, int mouseY, float partialTicks) {
      if (this.visible) {
         GuiGraphicsExtractor graphics = this.parentScreen.portGraphics;
         this.mouseX = mouseX;
         this.mouseY = mouseY;
         int scrollBarX = this.getScrollBarX();
         int thumbX = scrollBarX + 6;
         this.bindAmountScrolled();
         this.drawContainerBackground(graphics);
         int left = this.left + this.width / 2 - this.getListWidth() / 2 + 2;
         int top = this.top + 4 - (int)this.amountScrolled;
         this.drawSelectionBox(left, top, mouseX, mouseY, partialTicks);
         this.overlayBackground(0, this.top, 255, 255);
         this.overlayBackground(this.bottom, this.height, 255, 255);
         int maxScroll = this.getMaxScroll();
         if (maxScroll > 0) {
            int thumbHeight = (this.bottom - this.top) * (this.bottom - this.top) / this.getContentHeight();
            thumbHeight = Mth.clamp(thumbHeight, 32, this.bottom - this.top - 8);
            int thumbY = (int)this.amountScrolled * (this.bottom - this.top - thumbHeight) / maxScroll + this.top;
            if (thumbY < this.top) {
               thumbY = this.top;
            }

            graphics.fill(scrollBarX, this.top, thumbX, this.bottom, 0xFF000000);
            graphics.fill(scrollBarX, thumbY, thumbX, thumbY + thumbHeight, 0xFF808080);
            graphics.fill(scrollBarX, thumbY, thumbX - 1, thumbY + thumbHeight - 1, 0xFFC0C0C0);
         }
      }
   }

   /// Old `GuiSlot.drawSelectionBox` → `GuiListExtended.drawSlot` → entry `drawEntry`.
   protected void drawSelectionBox(int insideLeft, int insideTop, int mouseX, int mouseY, float partialTicks) {
      int size = this.getSize();

      for (int i = 0; i < size; i++) {
         int y = insideTop + i * this.slotHeight + this.headerPadding;
         int entryHeight = this.slotHeight - 4;
         if (y <= this.bottom && y + entryHeight >= this.top) {
            this.getListEntry(i).drawEntry(i, insideLeft, y, this.getListWidth(), entryHeight, mouseX, mouseY, false, partialTicks);
         }
      }
   }

   public boolean mouseClicked(int mouseX, int mouseY, int mouseButton) {
      this.getSlotIndex(mouseX, mouseY, mouseButton);
      return false; // old GuiListExtended.mouseClicked: entries never accept mousePressed
   }

   /**
    * Computes which entry the mouse is over and routes the click to its
    * row-background handler ({@link ModelListEntry#drawBackground}), which is
    * what implements the per-row buttons.
    */
   void getSlotIndex(int mouseX, int mouseY, int mouseButton) {
      int listLeft = this.left + this.width / 2 - this.getListWidth() / 2 + 2;
      int contentLeft = listLeft;
      System.out.println(String.format("[DEBUG hit] mouseX=%d mouseY=%d contentLeft=%d width=%d listWidth=%d", mouseX, mouseY, contentLeft, this.width, this.getListWidth()));
      int scrolled = this.getAmountScrolled();
      float relativeY = scrolled + mouseY - 5 - this.top;
      int rowIndex = Math.round((float)Math.floor(relativeY / this.slotHeight));
      int rowY = (int)Math.round((relativeY / this.slotHeight - Math.floor(relativeY / this.slotHeight)) * this.slotHeight);
      System.out.println(String.format("[DEBUG hit] row=%d rowY=%d relY=%.1f scrolled=%d top=%d", rowIndex, rowY, relativeY, scrolled, this.top));
      if (rowIndex >= 0) {
         if (rowIndex < this.entries.size()) {
            int relX = mouseX - contentLeft;
            System.out.println(String.format("[DEBUG hit] -> entry %s relX=%d", this.entries.get(rowIndex).boneType, relX));
            this.entries.get(rowIndex).drawBackground(relX, rowY, mouseButton, rowIndex);
         }
      }
   }

   /**
    * One list row. Three kinds, selected by constructor: a model row for a
    * {@link BoneType} (preview + model-name labels), the custom-part header row
    * (add/remove buttons), and the girl-specific part rows (toggle + scale
    * slider). Draws a temporary {@link CustomModelEntity} as the part preview and
    * forwards clicks to the parent {@link ClothingScreen} for state changes.
    */
   public class ModelListEntry {
      static final int ICON_SIZE = 4;
      public BoneType boneType;
      public List<String> modelNames;
      public int selectedIndex;
      Font fontRenderer;
      boolean isVisible = false;
      boolean isSelected = false;

      public ModelListEntry(BoneType boneType, List<String> modelNames, int selectedIndex) {
         this.boneType = boneType;
         this.modelNames = modelNames;
         this.selectedIndex = selectedIndex;
         this.fontRenderer = CustomModelList.this.mc.font;
      }

      public ModelListEntry(boolean isSelected) {
         this.isSelected = isSelected;
         this.isVisible = true;
      }

      boolean isInBounds(int x, int y, int left, int top, int right, int bottom) {
         if (x < left) {
            return false;
         } else if (x > right) {
            return false;
         } else {
            return y < top ? false : y <= bottom;
         }
      }

      void getScrollY(int y, int mouseX, int mouseY) {
         // Add/remove-custom-part header row: the "+" button re-registers the
         // current custom part, the "x" (only while selected) removes it.
         int bx = 30;
         y += 5;
         CustomModelList.this.parentScreen.bindTexture(ClothingScreen.GUI_TEXTURE);
         CustomModelList.this.parentScreen.drawTexturedModalRect(bx, y, 40, this.isInBounds(mouseX, mouseY, bx, y, bx + 20, y + 20) ? 40 : 20, 20, 20);
         bx += 40;
         CustomModelList.this.parentScreen.drawTexturedModalRect(bx, y, this.isSelected ? 60 : 80, this.isInBounds(mouseX, mouseY, bx, y, bx + 20, y + 20) ? 40 : 20, 20, 20);
      }

      /**
    * Renders a bone-category row: the part background, category icon, the
    * < / > cycle buttons, the 3D part preview (a temporary
    * {@link CustomModelEntity}) and, for non-cross entries, the model name +
    * author labels with hover tooltips. Restored from the original jar —
    * the reskin browser sits on top of this, both stay functional.
    */
   void drawEntry(int y, int mouseX, int mouseY) {
         CustomModelList.this.parentScreen.bindTexture(ClothingScreen.GUI_TEXTURE);
         CustomModelList.this.parentScreen.drawTexturedModalRect(5, y, 0, 60, this.selectedIndex == 0 ? 119 : 256, 30);
         int x = 15;
         y += 5;
         CustomModelList.this.parentScreen.drawPartIcon(x, y, this.boneType.iconXPos);
         x += 25;
         x = this.getEntryWidth(x, y, mouseX, mouseY);
         BaseGirlEntity previewGirl = CustomModelList.this.parentScreen.getPreviewGirl();
         CustomModelEntity scene;
         if (this.selectedIndex == 0) {
            scene = CustomModelEntity.createSceneEntity(CustomModelList.this.mc.level, previewGirl.getGirlId(), this.boneType);
         } else {
            scene = new CustomModelEntity(previewGirl.level(), previewGirl.getGirlId(), this.modelNames.get(this.selectedIndex));
         }
         ServerWhitelistManager.ModelData modelData = ServerWhitelistManager.getModelDataForGirl(scene.getModelCode());
         if (modelData != null) {
            float scale = !scene.isItemModel ? modelData.getScale() : 1.0F;
            int yOff = (int)(-modelData.getXOffset());
            CustomModelList.this.parentScreen.drawPart(x, y + 10 + (scene.isItemModel ? 0 : 6) + yOff, 30.0F * scale, scene);
            if (this.selectedIndex != 0) {
               CustomModelList.this.parentScreen.drawPreviewModel(scene);
            }
            scene.discard(); // old world.removeEntityDangerously (the preview entity was never added)
            x = (int)(x + 30.0F);
            if (this.selectedIndex != 0) {
               int nameX = x;
               String fullName = this.modelNames.get(this.selectedIndex);
               String shortName = fullName.length() > 10 ? fullName.substring(0, 7) + "..." : fullName;
               this.drawEntryLabel(shortName, x, y + 10);
               x += this.fontRenderer.width("MMMMMMMMMM");
               int authorX = x;
               String author = ServerWhitelistManager.getModelCode(fullName);
               String shortAuthor = author.length() > 10 ? author.substring(0, 7) + "..." : author;
               this.drawEntryLabel(shortAuthor, x, y + 10);
               x += this.fontRenderer.width("MMMMMMMMMM");
               int authorEnd = x;
               if (this.isInBounds(mouseX, mouseY, nameX, y + 10, nameX + this.fontRenderer.width("MMMMMMMMMM"), y + 10 + this.fontRenderer.lineHeight)) {
                  CustomModelList.this.parentScreen.drawHoverText(fullName, mouseX, mouseY);
               }
               if (this.isInBounds(mouseX, mouseY, authorX, y + 10, authorEnd, y + 10 + this.fontRenderer.lineHeight)) {
                  CustomModelList.this.parentScreen.drawHoverText(author, mouseX, mouseY);
               }
            }
         } else {
            byte defOffset = 0;
            CustomModelList.this.parentScreen.drawPart(x, y + 10 + (scene.isItemModel ? 0 : 6) + defOffset, 30.0F, scene);
            if (this.selectedIndex != 0) {
               CustomModelList.this.parentScreen.drawPreviewModel(scene);
            }
            scene.discard(); // old world.removeEntityDangerously (the preview entity was never added)
            x = (int)(x + 30.0F);
            if (this.selectedIndex != 0) {
               int nameX = x;
               String fullName = this.modelNames.get(this.selectedIndex);
               String shortName = fullName.length() > 10 ? fullName.substring(0, 7) + "..." : fullName;
               this.drawEntryLabel(shortName, x, y + 10);
               x += this.fontRenderer.width("MMMMMMMMMM");
               int authorX = x;
               String author = ServerWhitelistManager.getModelCode(fullName);
               String shortAuthor = author.length() > 10 ? author.substring(0, 7) + "..." : author;
               this.drawEntryLabel(shortAuthor, x, y + 10);
               x += this.fontRenderer.width("MMMMMMMMMM");
               int authorEnd = x;
               if (this.isInBounds(mouseX, mouseY, nameX, y + 10, nameX + this.fontRenderer.width("MMMMMMMMMM"), y + 10 + this.fontRenderer.lineHeight)) {
                  CustomModelList.this.parentScreen.drawHoverText(fullName, mouseX, mouseY);
               }
               if (this.isInBounds(mouseX, mouseY, authorX, y + 10, authorEnd, y + 10 + this.fontRenderer.lineHeight)) {
                  CustomModelList.this.parentScreen.drawHoverText(author, mouseX, mouseY);
               }
            }
         }
      }

      /**
    * Draws the girl-specific part toggle button (left: off, right: on,
    * highlighted when hovered).
    */
   int getEntryWidth(int x, int y, int mouseX, int mouseY) {
         CustomModelList.this.parentScreen.drawPartBackground(x, y, 0, 20 * (this.isInBounds(mouseX, mouseY, x, y, x + 20, y + 20) ? 2 : 1));
         x += 20;
         CustomModelList.this.parentScreen.drawPartBackground(x, y, 20, 20 * (this.isInBounds(mouseX, mouseY, x, y, x + 20, y + 20) ? 2 : 1));
         return x + 40;
      }

      /**
    * Draws the scale slider track and thumb, and immediately persists the
    * slider value (0..100) onto the preview girl via
    * {@code setCustomPartValue} — the preview updates live as the slider is
    * dragged.
    */
   void onEntryClick(int x, int y, int mouseX, int mouseY, int partIndex) {
         CustomModelList.this.parentScreen.drawTexturedModalRect(x, y, 140, 20, 79, 20);
         x += 4;
         int trackStart = x;
         int trackEnd = x + 71 - 4;
         float scale = this.getPartScale(y, trackStart, trackEnd, mouseX, mouseY, partIndex);
         int thumbX = (int)RotationHelper.lerp(trackStart, trackEnd, scale);
         CustomModelList.this.parentScreen.drawTexturedModalRect(thumbX, y, this.isInBounds(mouseX, mouseY, thumbX, y, thumbX + 4, y + 20) ? 223 : 219, 20, 4, 20);
         // Store the OPTION INDEX (0..count-1), not a 0..100 percentage. The
         // confirm packet sends these as part ids and the server validates
         // currentId > partId, so a bare percentage (e.g. 75) is always rejected.
         int max = this.optionCount(partIndex);
         int opt = Math.max(0, Math.min(Math.round(scale * (max - 1)), max - 1));
         CustomModelList.this.parentScreen.previewGirl.setCustomPartValue(partIndex, opt);
      }

      int optionCount(int partIndex) {
         try {
            Entry data = CustomModelList.this.parentScreen.previewGirl.buildCustomPartsData(CustomModelList.this.parentScreen.girlId).get(partIndex);
            int size = ((List) ((Entry) data.getValue()).getKey()).size();
            return Math.max(1, size);
         } catch (Throwable t) {
            return 1;
         }
      }

      /**
    * Maps the mouse X to a slider fraction in 0..1. When not editing, or when
    * the mouse is outside the slider track, returns the current stored value
    * instead, so the slider only changes while actively dragged.
    */
   float getPartScale(int trackStart, int trackEnd, int mouseX, int mouseY, int x, int partIndex) {
         if (!CustomModelList.this.parentScreen.isEditing) {
            return this.getPartValue(partIndex);
         }

         if (mouseY > 0.33333334F * CustomModelList.this.parentScreen.width) {
            return this.getPartValue(partIndex);
         }

         if (x < trackStart || x > trackStart + 20) {
            return this.getPartValue(partIndex);
         }

         if (mouseY < trackEnd) {
            return 0.0F;
         }

         if (mouseY > mouseX) {
            return 1.0F;
         }

         mouseX -= trackEnd;
         mouseY -= trackEnd;
         return (float)mouseY / mouseX;
      }

      float getPartValue(int partIndex) {
         int max = this.optionCount(partIndex);
         Entry data = CustomModelList.this.parentScreen.previewGirl.buildCustomPartsData(CustomModelList.this.parentScreen.girlId).get(partIndex);
         int val = ((Integer)((Entry)data.getValue()).getValue()).intValue();
         if (max <= 1) return 1.0F;
         return Math.max(0.0F, Math.min(1.0F, val / (float)(max - 1)));
      }

      /**
    * Draws a girl-specific row: the part toggle + slider when the part is
    * enabled, or just the (dimmed) toggle when disabled.
    */
   void isEntrySelected(int y, int mouseX, int mouseY, int partIndex) {
         if (CustomModelList.this.parentScreen.previewGirl.isPartEnabled(partIndex)) {
            CustomModelList.this.parentScreen.bindTexture(ClothingScreen.GUI_TEXTURE);
            CustomModelList.this.parentScreen.drawTexturedModalRect(5, y, 0, 60, 119, 30);
            int x = 15;
            y += 5;
            CustomModelList.this.parentScreen.drawPartAt(x, y, CustomModelList.this.parentScreen.previewGirl.getModelPartByIndex(partIndex));
            x += 25;
            this.onEntryClick(x, y, mouseX, mouseY, partIndex);
         } else {
            CustomModelList.this.parentScreen.bindTexture(ClothingScreen.GUI_TEXTURE);
            CustomModelList.this.parentScreen.drawTexturedModalRect(5, y, 0, 90, 95, 30);
            int x2 = 15;
            y += 5;
            CustomModelList.this.parentScreen.drawPartAt(x2, y, CustomModelList.this.parentScreen.previewGirl.getModelPartByIndex(partIndex));
            x2 += 25;
            this.getEntryWidth(x2, y, mouseX, mouseY);
         }
      }

      public void drawEntry(int slotIndex, int x, int y, int mouseX, int mouseY, int rowTop, int rowBottom, boolean isHovered, float partialTicks) {
         if (this.isVisible) {
            this.getScrollY(y, rowTop, rowBottom);
         } else if (this.boneType == BoneType.GIRL_SPECIFIC) {
            this.isEntrySelected(y, rowTop, rowBottom, slotIndex);
         } else {
            this.drawEntry(y, rowTop, rowBottom);
         }
      }

      void drawEntryLabel(String text, int x, int y) {
         PortGuiDraw.drawString(CustomModelList.this.parentScreen.portGraphics, text, x, y, 3809871);
      }

      void handleScrollClick(int x, int y) {
         int buttonX = 30;
         if (x > buttonX && x < 50) {
            CustomModelList.this.needsRefresh = true;
            PortGuiDraw.playClickSound();
            ArrayList parts = new ArrayList();
            parts.add("cross");
            parts.addAll(ServerWhitelistManager.getModelParts(CustomModelList.this.parentScreen.previewGirl).get(BoneType.CUSTOM_BONE));
            ClothingScreen.bonePartSelections.add(ClothingScreen.getCustomPartData(CustomModelList.this.parentScreen.previewGirl));
         }

         if (this.isSelected) {
            buttonX += 40;
            if (x > buttonX && x < buttonX + 20) {
               PortGuiDraw.playClickSound();
               ClothingScreen.bonePartSelections.remove(ClothingScreen.bonePartSelections.size() - 1);
            }
         }
      }

      void handleSlotClick(int x, int partIndex) {
         // < / > cycle the selected part for this bone row (and enable/disable
         // the girl-specific parts). Restored from the original jar — this is
         // what actually switches the legacy part applied to the preview girl.
         if (x > 40 && x < 60) {
            CustomModelList.this.parentScreen.onBoneTypeToggle(this.boneType, false, partIndex);
         }
         if (x > 60 && x < 80) {
            CustomModelList.this.parentScreen.onBoneTypeToggle(this.boneType, true, partIndex);
         }
      }

      void isGirlSpecific(int x, int partIndex) {
         if (!CustomModelList.this.parentScreen.previewGirl.isPartEnabled(partIndex)) {
            this.handleSlotClick(x, partIndex);
         }
      }

      /**
    * Row-background click routing (the "buttons" of a row). For the custom-part
    * header row: the add button re-registers the current custom part into
    * {@link ClothingScreen#bonePartSelections} and marks the list for refresh; the remove button
    * (only when the header is selected) drops the last entry. For all other
    * rows: girl-specific rows toggle the part via
    * {@code ClothingScreen.onBoneTypeToggle}.
    */
   void drawBackground(int mouseX, int mouseY, int mouseButton, int rowIndex) {
         if (mouseButton == 0) {
            if (mouseY >= 5) {
               if (mouseY <= 25) {
                  if (this.isVisible) {
                     this.handleScrollClick(mouseX, mouseY);
                  } else if (this.boneType == BoneType.GIRL_SPECIFIC) {
                     this.isGirlSpecific(mouseX, rowIndex);
                  } else {
                     this.handleSlotClick(mouseX, rowIndex);
                  }
               }
            }
         }
      }

      public void updatePosition(int x, int y, int mouseX, float partialTicks) {
      }

      public boolean mousePressed(int slotIndex, int x, int y, int mouseX, int mouseY, int partialTicks) {
         return false;
      }

      public void mouseReleased(int slotIndex, int x, int y, int mouseX, int mouseY, int partialTicks) {
      }
   }
}
