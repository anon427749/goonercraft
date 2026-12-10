package com.goonercraft.client.gui;

import com.goonercraft.client.compat.PortGuiDraw;
import com.goonercraft.client.compat.PortGuiEntity;
import com.goonercraft.compat.PortIds;
import com.goonercraft.entity.BaseGirlEntity;
import com.goonercraft.entity.BoneType;
import com.goonercraft.entity.NpcType;
import com.goonercraft.entity.CustomModelEntity;
import com.goonercraft.networking.PacketHandler;
import com.goonercraft.networking.UploadModelStringPacket;
import com.goonercraft.client.ClientProxy;
import com.goonercraft.util.RotationHelper;
import com.goonercraft.util.SceneDebug;
import com.goonercraft.util.ServerWhitelistManager;
import com.goonercraft.util.Point2D;
import com.mojang.blaze3d.Blaze3D;
import java.io.File;
import java.lang.reflect.Constructor;
import java.net.URI;
import java.net.URISyntaxException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.UUID;
import java.util.AbstractMap.SimpleEntry;
import java.util.Map.Entry;
import javax.annotation.Nonnull;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import com.goonercraft.client.reskin.ReskinBrowserScreen;

/**
 * The girl wand's customization GUI — cycles the target girl's custom model
 * parts (bone toggles with {@code <}/{@code >} and {@code +}/{@code -}),
 * rotates the preview model, and hosts the custom-model folder
 * buttons. Opened via {@link #openClothingScreen(BaseGirlEntity)} (right-clicking
 * a girl with the wand).
 * <p>
 * <b>Pitfall (crash fix):</b> the folder button MUST check
 * {@code exists()}/{@code mkdirs()} before {@code java.awt.Desktop.open()} —
 * opening the not-yet-existing {@code goonercraft/custom_models/singleplayer}
 * directory throws {@code IllegalArgumentException} (NOT IOException) and
 * crashes the whole client.
 */
public class ClothingScreen extends PortGuiScreen {
   public static final Identifier GUI_TEXTURE = PortIds.of("goonercraft", "textures/gui/clothing_icons.png");
   /** Static cross placeholder for the (disabled) legacy part rows — never a real model. */
   public static CustomModelEntity DUMMY_SCENE = null;
   static final int SCROLLBAR_SIZE = 20;
   static final float SCROLL_SPEED = 0.25F;
   int guiX = 0;
   int guiY = 0;
   float modelRotation = 0.0F;
   public static float currentModelYaw = 0.0F;
   protected static List<Integer> selectedPartIds = new ArrayList<>();
   protected static int scrollOffset = 0;
   protected static int targetScrollOffset = 0;
   BaseGirlEntity previewGirl;
   boolean isRendering = false;
   CustomModelList modelList;
   public static List<Entry<BoneType, Entry<List<String>, Integer>>> bonePartSelections = new ArrayList<>();
   final UUID girlId;
   int partsCount;
   int lastMouseX;
   public boolean isEditing = false;
   int scrollVelocity = 0;
   int scrollDirection = 1;

   public ClothingScreen(@Nonnull BaseGirlEntity girl) {
      this.girlId = girl.getGirlId();
      if (DUMMY_SCENE == null) {
         try {
            DUMMY_SCENE = CustomModelEntity.createSceneEntity(this.mc.level, this.girlId, BoneType.HEAD);
         } catch (Throwable t) {
            // headless / world not ready — leave null (drawPart handles it)
         }
      }
      NpcType npcType = NpcType.getNpcType(girl);
      if (npcType == null) {
         npcType = NpcType.JENNY;
      }

      try {
         Constructor constructor = npcType.npcClass.getConstructor(Level.class);
         this.previewGirl = (BaseGirlEntity)constructor.newInstance(this.mc.level);
         this.previewGirl.setLocallyRegistered(true);
      } catch (Exception e) {
         e.printStackTrace();
      }

      // Copy the REAL girl's appearance DNA onto the fresh preview so the sliders
      // start at her ACTUAL values instead of the preview's default appearance.
      // Without this, every wardrobe open showed the default (3,2,2,8,8,...) DNA
      // and the slider values were never consistent with the live girl.
      try {
         if (girl instanceof com.goonercraft.entity.AbstractNpcOnlyEntity) {
            Object dna = girl.getEntityData().get(com.goonercraft.entity.AbstractNpcOnlyEntity.APPEARANCE_DNA);
            this.previewGirl.getEntityData().set(
               com.goonercraft.entity.AbstractNpcOnlyEntity.APPEARANCE_DNA,
               dna == null ? "" : (String) dna
            );
         }
      } catch (Throwable t) {
         // preview girl keeps its default appearance — display-only caveat
      }

      this.refreshCustomParts();
      String modelCode = girl.getCustomModelCode();
      this.previewGirl.getEntityData().set(BaseGirlEntity.CUSTOM_MODEL_KEY, modelCode);
      int customBoneCount = 0;

      for (String partName : this.previewGirl.getCustomPartsSet()) {
         BoneType boneType = ServerWhitelistManager.getBoneType(partName);
         if (BoneType.CUSTOM_BONE.equals(boneType)) {
            customBoneCount++;
         }

         Entry entry = null;
         if (BoneType.CUSTOM_BONE.equals(boneType) && customBoneCount > 1) {
            entry = getCustomPartData(this.previewGirl);
         } else {
            for (Entry existingEntry : bonePartSelections) {
               if (((BoneType)existingEntry.getKey()).equals(boneType)) {
                  entry = existingEntry;
               }
            }
         }

         if (entry != null) {
            bonePartSelections.remove(entry);
            int index = ((List)((Entry)entry.getValue()).getKey()).indexOf(partName);
            if (index == -1) {
               index = 0;
            }

            ((Entry)entry.getValue()).setValue(index);
            bonePartSelections.add(entry);
         }
      }
   }

   @Override
   public void handleMouseInput() {
      super.handleMouseInput();
      this.modelList.handleMouseInput(this.portEventDWheel());
   }

   public static HashSet<String> getCustomBoneNames() {
      HashSet names = new HashSet();

      for (Entry entry : bonePartSelections) {
         if (((List)((Entry)entry.getValue()).getKey()).size() != 1) {
            Entry data = (Entry)entry.getValue();
            List parts = (List)data.getKey();
            Integer index = (Integer)data.getValue();
            names.add(parts.get(index));
         }
      }

      return names;
   }

   public static Entry<BoneType, Entry<List<String>, Integer>> getCustomPartData(BaseGirlEntity girl) {
      ArrayList parts = new ArrayList();
      parts.add("cross");
      parts.addAll(ServerWhitelistManager.getModelParts(girl).get(BoneType.CUSTOM_BONE));
      return new SimpleEntry<>(BoneType.CUSTOM_BONE, new SimpleEntry<>(parts, 0));
   }

   void refreshCustomParts() {
      bonePartSelections.clear();
      List customParts = this.previewGirl.buildCustomPartsData(this.girlId);
      this.partsCount = customParts.size();
      bonePartSelections.addAll(customParts);

      for (BoneType boneType : BoneType.values()) {
         if (boneType != BoneType.GIRL_SPECIFIC) {
            ArrayList parts = new ArrayList();
            parts.add("cross");
            bonePartSelections.add(new SimpleEntry<>(boneType, new SimpleEntry<>(parts, 0)));
         }
      }

      for (Entry modelParts : ServerWhitelistManager.getModelParts(this.previewGirl).entrySet()) {
         Entry entry = null;

         for (Entry existingEntry : bonePartSelections) {
            if (((BoneType)modelParts.getKey()).equals(existingEntry.getKey())) {
               entry = existingEntry;
            }
         }

         if (entry != null) {
            int index = bonePartSelections.indexOf(entry);
            bonePartSelections.remove(entry);
            ((List)((Entry)entry.getValue()).getKey()).addAll((Collection)modelParts.getValue());
            bonePartSelections.add(index, entry);
         }
      }
   }

   @Override
   public void initGui() {
      this.modelList = new CustomModelList(this.mc, this);
   }

   @Override
   public void setWorldAndResolution(Minecraft mc, int width, int height) {
      super.setWorldAndResolution(mc, width, height);
      this.guiX = this.screenX(76.0F);
      this.guiY = this.screenY(89.0F);
      this.modelRotation = 90.0F;
   }

   boolean isMouseOverPart(int mouseX, int mouseY, int left, int top, int right, int bottom) {
      if (mouseX < left) {
         return false;
      } else if (mouseX > right) {
         return false;
      } else {
         return mouseY < top ? false : mouseY <= bottom;
      }
   }

   @Override
   public void drawScreen(int mouseX, int mouseY, float partialTicks) {
      super.drawScreen(mouseX, mouseY, partialTicks);
      if (this.isRendering) {
         currentModelYaw = currentModelYaw + RotationHelper.lerp(targetScrollOffset, scrollOffset, partialTicks);
      }

      this.startRendering();
      this.bindTexture(GUI_TEXTURE);
      int x = this.guiX - this.screenX(15.0F);
      int y = this.guiY - 20;
      this.drawTexturedModalRect(x, y, 100, this.isMouseOverPart(mouseX, mouseY, x, y, x + 20, y + 20) ? 40 : 20, 20, 20);
      if (ServerWhitelistManager.getCustomModelsKey() == null) {
         this.drawBackground(x, mouseX, mouseY);
      }

      this.drawPartRotated(this.guiX, this.guiY, this.modelRotation, this.previewGirl, 1.2345679F);
      this.previewGirl.tick();
      this.modelList.drawScreen(mouseX, mouseY, partialTicks);

      // Draw the small left button column AGAIN on top of the list so the list's
      // background can never hide these buttons (they sit at the left edge).
      this.bindTexture(GUI_TEXTURE);
      int bx = this.guiX - this.screenX(15.0F);
      int by = this.guiY - 20;
      this.drawTexturedModalRect(bx, by, 100, this.isMouseOverPart(mouseX, mouseY, bx, by, bx + 20, by + 20) ? 40 : 20, 20, 20);
      if (ServerWhitelistManager.getCustomModelsKey() == null) {
         this.drawBackground(bx, mouseX, mouseY);
      }
   }

   void drawBackground(int x, int mouseX, int mouseY) {
      int y = this.guiY - 40;
      this.drawTexturedModalRect(x, y, 120, this.isMouseOverPart(mouseX, mouseY, x, y, x + 20, y + 20) ? 40 : 20, 20, 20);
      y -= 20;
      this.drawTexturedModalRect(x, y, 20, this.isMouseOverPart(mouseX, mouseY, x, y, x + 20, y + 20) ? 170 : 150, 20, 20);
      // (the old video tutorial button that sat here is gone: it linked to a dead website)
      // 4th (bottom) button: opens the reskin pack browser. The sheet has NO art
      // at (40,150)/(40,170) (fully transparent in the original PNG too) — use the
      // unused "list" button plate (40,20)/(40,40) so the button is visible again.
      y -= 20;
      this.drawTexturedModalRect(x, y, 40, this.isMouseOverPart(mouseX, mouseY, x, y, x + 20, y + 20) ? 40 : 20, 20, 20);
   }

   @Override
   public boolean doesGuiPauseGame() {
      return false;
   }

   void playClickSound() {
      PortGuiDraw.playClickSound();
      HashSet selectedParts = new HashSet();
      ArrayList girlSpecific = new ArrayList();

      for (Entry entry : bonePartSelections) {
         if (entry.getKey() == BoneType.GIRL_SPECIFIC) {
            girlSpecific.add(((Entry)entry.getValue()).getValue());
         } else {
            Entry data = (Entry)entry.getValue();
            Integer index = (Integer)data.getValue();
            if (index != 0) {
               String partName = (String)((List)data.getKey()).get(index);
               selectedParts.add(partName);
            }
         }
      }

      PacketHandler.networkWrapper.sendToServer(new UploadModelStringPacket(BaseGirlEntity.encodeCustomParts(selectedParts), this.girlId, girlSpecific));
      closeScreen();
   }

   public void onBoneTypeToggle(BoneType boneType, boolean forward, int clickIndex) {
      System.out.println(String.format("[DEBUG toggle] bone=%s forward=%s clickIndex=%d partsCount=%d mSize=%d", boneType, forward, clickIndex, this.partsCount, bonePartSelections.size()));
      PortGuiDraw.playClickSound();
      ArrayList matches = new ArrayList();
      ArrayList indices = new ArrayList();
      int i = 0;

      for (Entry entry : bonePartSelections) {
         if (((BoneType)entry.getKey()).equals(boneType)) {
            matches.add(entry);
            indices.add(i);
         }

         i++;
      }

      if (matches.size() != 0) {
         Entry entry;
         int index;
         if (matches.size() == 1) {
            entry = (Entry)matches.get(0);
            index = (Integer)indices.get(0);
         } else {
            int partIndex;
            if (this.partsCount != 0 && clickIndex <= this.partsCount - 1 + BoneType.getCustomBoneCount()) {
               partIndex = clickIndex;
            } else {
               partIndex = clickIndex - (this.partsCount + BoneType.getCustomBoneCount());
            }

            // guard against out-of-range click indices (multi-custom-bone lists)
            partIndex = Math.max(0, Math.min(partIndex, matches.size() - 1));
            entry = (Entry)matches.get(partIndex);
            index = (Integer)indices.get(partIndex);
         }

         if (entry != null) {
            Entry data = (Entry)entry.getValue();
            int currentIndex = (Integer)data.getValue();
            int partCount = ((List)data.getKey()).size();
            String prevName = (String)((List)data.getKey()).get(currentIndex);
            if (forward) {
               if (++currentIndex >= partCount) {
                  currentIndex = 0;
               }
            } else if (--currentIndex < 0) {
               currentIndex = partCount - 1;
            }
            String nextName = (String)((List)data.getKey()).get(currentIndex);
            System.out.println(String.format("[DEBUG toggle result] bone=%s %s -> %s (idx %d->%d/%d)", boneType, prevName, nextName, (Integer)data.getValue(), currentIndex, partCount));
            if (Minecraft.getInstance().player != null) Minecraft.getInstance().player.sendSystemMessage(Component.literal(String.format("§e%s: %s -> %s", boneType, prevName, nextName)));
            bonePartSelections.set(index, new SimpleEntry<>((BoneType)entry.getKey(), new SimpleEntry<>((List<String>)((Entry)entry.getValue()).getKey(), currentIndex)));
            // Re-sync previewGirl.customPartsData with m's GIRL_SPECIFIC entries.
            // m.set above replaced one entry with a NEW object; rebuilding
            // customPartsData from the current GIRL_SPECIFIC entries keeps both
            // pointing at the SAME shared entry objects, so slider writes
            // (setCustomPartValue -> customPartsData) and the confirm packet
            // (playClickSound -> m) always read the same live values.
            ArrayList girlSpecificEntries = new ArrayList();

            for (Entry girlSpecificEntry : bonePartSelections) {
               if (girlSpecificEntry.getKey() == BoneType.GIRL_SPECIFIC) {
                  girlSpecificEntries.add(girlSpecificEntry);
               }
            }

            this.previewGirl.setCustomPartsData(girlSpecificEntries);
         }
      }
   }

   public void drawPart(int x, int y, float rotation, CustomModelEntity entity) {
      this.drawPartRotated(x, y, rotation, entity, 1.876945F);
   }

   public void drawPreviewModel(CustomModelEntity entity) {
      this.drawPartRotatedScaled(this.guiX, this.guiY, this.modelRotation, entity, 2.876945F, entity.isItemModel ? 1 : 0);
   }

   public void drawHoverText(String text, int x, int y) {
      this.drawHoveringText(text, x, y);
   }

   @Override
   protected void mouseClickMove(int mouseX, int mouseY, int mouseButton, long time) {
      super.mouseClickMove(mouseX, mouseY, mouseButton, time);
      if (mouseButton == 0) {
         if (mouseX >= this.width / 2) {
            int deltaX = mouseX - this.lastMouseX;
            selectedPartIds.add(deltaX);
            this.lastMouseX = mouseX;
         }
      }
   }

   @Override
   protected void mouseClicked(int mouseX, int mouseY, int mouseButton) {
      super.mouseClicked(mouseX, mouseY, mouseButton);
      this.modelList.mouseClicked(mouseX, mouseY, mouseButton);
      if (mouseButton == 0) {
         this.isEditing = true;
         this.isRendering = true;
         this.lastMouseX = mouseX;
         int x = this.guiX - this.screenX(15.0F);
         int y = this.guiY - 20;
         if (this.isMouseOverPart(mouseX, mouseY, x, y, x + 20, y + 20)) {
            this.playClickSound();
         }

         if (ServerWhitelistManager.getCustomModelsKey() == null) {
            y = this.guiY - 40;
            if (this.isMouseOverPart(mouseX, mouseY, x, y, x + 20, y + 20)) {
               PortGuiDraw.playClickSound();
               closeScreen();
               int modelCount = ServerWhitelistManager.getModelCount(true);
               if (modelCount != 0) {
                  ServerWhitelistManager.isGlobalRenderingDisabled = true;
               } else {
                  BaseGirlEntity girl = BaseGirlEntity.getClientGirlEntity(this.girlId);
                  if (girl != null) {
                     openClothingScreen(girl);
                  }
               }
            } else {
               y -= 20;
               if (this.isMouseOverPart(mouseX, mouseY, x, y, x + 20, y + 20)) {
                  File folder = new File(ServerWhitelistManager.getGlobalModelOverride());
                  SceneDebug.log(SceneDebug.CLOTHING, "ClothingScreen: opening folder %s (exists=%s)", folder.getAbsolutePath(), folder.exists());
                  if (folder.exists() || folder.mkdirs()) {
                     Blaze3D.openPath(folder.toPath());
                  }
               } else {
                  y -= 20;
                  if (this.isMouseOverPart(mouseX, mouseY, x, y, x + 20, y + 20)) {
                     PortGuiDraw.playClickSound();
                     com.goonercraft.client.reskin.ReskinBrowserScreen.show(this.mc, null);
                  }
               }
            }
         }
      }
   }

   @Override
   protected void mouseReleased(int mouseX, int mouseY, int mouseButton) {
      super.mouseReleased(mouseX, mouseY, mouseButton);
      if (mouseButton == 0) {
         this.isRendering = false;
         this.isEditing = false;
      }

      this.scrollVelocity = targetScrollOffset;
   }

   int screenX(float percent) {
      return Math.round(this.width * (percent / 100.0F));
   }

   int screenY(float percent) {
      return Math.round(this.height * (percent / 100.0F));
   }

   @Override
   public void onGuiClosed() {
      super.onGuiClosed();
      this.previewGirl.discard(); // old world.removeEntityDangerously (the preview entity was never added)
      selectedPartIds.clear();
      bonePartSelections.clear();
   }

   public BaseGirlEntity getPreviewGirl() {
      return this.previewGirl;
   }

   public void drawPartBackground(int x, int y, int u, int v) {
      this.bindTexture(GUI_TEXTURE);
      this.drawTexturedModalRect(x, y, u, v, 20, 20);
   }

   public void drawPartIcon(int x, int y, int u) {
      this.drawPartBackground(x, y, u, 0);
   }

   public void drawPartAt(int x, int y, Point2D pos) {
      this.drawPartBackground(x, y, pos.x, pos.y);
   }

   void drawPartRotated(int x, int y, float rotation, LivingEntity entity, float scale) {
      this.drawPartRotatedScaled(x, y, rotation, entity, scale, 0);
   }

   /// `rotation` is the old GL scale, `scale` the value the old code passed as partial ticks (a marker for the
   /// renderers); `zOffset` was a depth nudge, meaningless for 26.3's flat GUI.
   void drawPartRotatedScaled(int x, int y, float rotation, LivingEntity entity, float scale, int zOffset) {
      PortGuiEntity.draw(this.portGraphics, x, y, rotation, entity, scale, currentModelYaw, 0.25F);
   }

   void startRendering() {
      if (!this.isRendering) {
         float fps = Minecraft.getInstance().getFps();
         if (fps == 0.0F) {
            fps = 0.1F;
         }

         if (this.scrollVelocity == 0) {
            currentModelYaw = currentModelYaw + this.scrollDirection * 10 / fps;
         } else {
            currentModelYaw = currentModelYaw + this.scrollVelocity / fps;
            this.scrollVelocity = (int)(this.scrollVelocity * (1.0F - 0.25F / fps));
            if (Math.abs(this.scrollVelocity) <= 10) {
               this.scrollDirection = this.scrollVelocity > 0 ? 1 : -1;
               this.scrollVelocity = 0;
            }
         }
      }
   }

   public static void openClothingScreen(@Nonnull BaseGirlEntity girl) {
      Minecraft mc = Minecraft.getInstance();
      if (!(mc.gui.screen() instanceof ClothingScreen)) {
         boolean canUseCustomModels = ServerWhitelistManager.getCustomModelsKey() == null || ServerWhitelistManager.isGlobalRenderingDisabled();
         if (!canUseCustomModels) {
            mc.player
               .sendOverlayMessage(
                  Component.literal("You have to whitelist the server to use its custom models. " + ChatFormatting.YELLOW + "/whitelistserver")
               );
         } else {
            mc.execute(() -> mc.gui.setScreen(new ClothingScreen(girl)));
         }
      }
   }

   public static class ClientEvents {
      @SubscribeEvent
      public void onKeyInput(InputEvent.Key event) {
         if (ClientProxy.keyBindings[1].consumeClick()) {
            if (ServerWhitelistManager.isGlobalRenderingDisabled) {
               ServerWhitelistManager.isGlobalRenderingDisabled = 0 != ServerWhitelistManager.getModelCount(true);
               if (ServerWhitelistManager.isGlobalRenderingDisabled) {
                  return;
               }
            }

            Minecraft mc = Minecraft.getInstance();
            // K key: open the reskin browser (or the download prompt when no
            // packs are installed).
            com.goonercraft.client.reskin.ReskinBrowserScreen.show(mc, null);
         }
      }

      /// Old `ClientTickEvent` listener ran at both tick phases.
      @SubscribeEvent
      public void onClientTick(ClientTickEvent.Pre event) {
         this.portTick();
      }

      @SubscribeEvent
      public void portTickPost(ClientTickEvent.Post event) {
         this.portTick();
      }

      void portTick() {
         ClothingScreen.targetScrollOffset = ClothingScreen.scrollOffset;
         ClothingScreen.scrollOffset = 0;

         for (Integer id : ClothingScreen.selectedPartIds) {
            ClothingScreen.scrollOffset = ClothingScreen.scrollOffset + id;
         }

         ClothingScreen.selectedPartIds.clear();
      }

   }
}
