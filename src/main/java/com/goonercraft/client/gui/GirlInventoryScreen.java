package com.goonercraft.client.gui;

import com.goonercraft.client.compat.PortGuiDraw;
import com.goonercraft.compat.PortIds;
import com.goonercraft.compat.PortNetItemMeta;
import com.goonercraft.entity.AbstractGirlNpcEntity;
import com.goonercraft.entity.BaseGirlEntity;
import com.goonercraft.networking.PacketHandler;
import com.goonercraft.networking.RemoveItemsPacket;
import com.goonercraft.networking.UseHornyPotionPacket;
import com.goonercraft.potion.HornyPotion;
import com.goonercraft.util.RotationHelper;
import com.goonercraft.util.SoundHandler;
import javax.annotation.Nullable;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.network.chat.Component;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;

/**
 * The girl interaction menu: the "action.names.*" button list (follow me / go
 * home / set new home / equipment plus the girl's dynamic action buttons with
 * item costs) shown when right-clicking a girl. Buttons are sent to the server
 * via {@code girl.doAction(actionName, playerUUID)}, which drives the girl's
 * state machine (actions requiring a boy cam/anchor etc.).
 * <p>
 * <b>Cost handling.</b> Dynamic action buttons (id >= 5) may carry an item
 * cost ({@code actionCosts}); non-creative players must own a matching stack
 * or the action is refused with a chat line and a sad sound. The button click
 * also removes the paid items via {@link RemoveItemsPacket}.
 * <p>
 * CLIENT-side only. The girl's equipment is previewed from her
 * {@link EntityDataManager} entries ({@code WEAPON}, {@code BOW},
 * {@code HELMET_SLOT}, ...) with animated slide-in. Closing the screen calls
 * {@code girl.ac()} to reset the interaction state.
 * <p>
 * <b>Pitfall (button overflow fix):</b> the static-button and action-button
 * Y counters must stay {@code int}. A decompiler artifact typed them
 * {@code byte}, so the 3rd button (Y = 130) overflowed to a negative Y and
 * the bottom buttons (incl. "equipment", the armour display) vanished from
 * screen. Jar-verified against the original: it uses plain {@code int}
 * ({@code iinc} in bytecode, no {@code i2b}).
 */
public class GirlInventoryScreen extends PortGuiScreen implements GirlScreen {
   final BaseGirlEntity girl;
   final Player player;
   final String[] actionNames;
   @Nullable
   final ItemStack[] actionCosts;
   static final Identifier GUI_TEXTURE = PortIds.of("goonercraft", "textures/gui/girlinventory.png");
   SynchedEntityData dataManager;
   final boolean isReady;
   /// "Talk" (always on top of her services, always works: [com.goonercraft.dialogue.Dialogue#talk]) and the
   /// Esc button top right.
   static final int TALK_ID = 60;
   /// "Ask about...": what he can ask her (the world, the others, herself).
   static final int ASK_ID = 62;
   static final int ESC_ID = 61;
   /// A villager woman's skin trade on the left of her menu, else null.
   @Nullable
   final SkinTradePanel skinTrade;
   float animProgress = 0.0F;
   float animProgress2 = 0.0F;
   String[] labelIds = new String[]{"action.names.followme", "action.names.stopfollowme", "action.names.gohome", "action.names.setnewhome", "action.names.equipment"};
   int[] scrollOffsets = new int[]{0, 0, 0, 0, 0};
   int[] buttonWidths = new int[]{64, 80, 47, 32, 96};
   int[] starCounts = new int[]{4, 4, 5, 5, 4};
   int[] maxScrollOffsets = new int[]{50, 90, 50, 80, 60};

   /// Only her dialogue box with its choices: no Talk row, no bond bar (the goblin's offer after a catch,
   /// [com.goonercraft.client.entity.PortEntityClient#goblinOffer]).
   public boolean offerOnly;

   public GirlInventoryScreen(BaseGirlEntity girl, Player player) {
      this.skinTrade = null;
      this.girl = girl;
      this.player = player;
      this.actionNames = new String[0];
      this.actionCosts = new ItemStack[0];
      this.isReady = true;
      this.dataManager = girl.getEntityData();
   }

   public GirlInventoryScreen(BaseGirlEntity girl, Player player, String[] actionNames, @Nullable ItemStack[] actionCosts, boolean isReady) {
      this.skinTrade = girl instanceof com.goonercraft.entity.VillagerWomanEntity woman ? new SkinTradePanel(woman, player) : null;
      this.girl = girl;
      this.player = player;
      this.actionNames = actionNames;
      this.actionCosts = actionCosts;
      this.isReady = isReady;
      this.dataManager = girl.getEntityData();
   }

   @Override
   public boolean doesGuiPauseGame() {
      return false;
   }

   /**
    * Releases the girl's interaction state ({@code girl.ac()}) when the menu
    * closes, so the girl returns to idle behavior. Must not be removed —
    * without it the girl stays locked in interaction mode.
    */
   /// Set while her name or drawing screen takes over: she stays with him (that screen comes back here).
   boolean handingOff;

   @Override
   public void onGuiClosed() {
      super.onGuiClosed();
      if (this.handingOff) {
         this.handingOff = false;
         return;
      }

      if (this.girl != null) {   // she stops coming to him; walked off in the middle of a talk: she says so
         int why = DialogueBox.waitingForAnswer(this.girl.getId()) ? com.goonercraft.networking.DialogueChoicePacket.LEFT
            : com.goonercraft.networking.DialogueChoicePacket.CLOSED;
         PacketHandler.networkWrapper.sendToServer(new com.goonercraft.networking.DialogueChoicePacket(this.girl.getId(), "", why));
         DialogueBox.close(this.girl.getId());
      }
      DialogueBox.close(this.girl.getId());
      this.girl.onInteractionMenuClosed();
   }

   /**
    * Button handler. For costed dynamic actions (non-creative): validates the
    * player has a stack matching the cost (item, count, metadata), removes it
    * via {@link RemoveItemsPacket} and executes; otherwise refuses with a chat
    * line and sad sound. Static buttons (id < 5) execute directly.
    * Under the horny potion a paid action is free instead: nothing is taken, the
    * potion is used up and the girl skips her PAYMENT step ({@link UseHornyPotionPacket}).
    */
   @Override
   protected void actionPerformed(PortGuiButton button) {
      if (button.id >= DialogueBox.FIRST_ID && button.id < DialogueBox.FIRST_ID + 4) {   // an answer to what she said
         DialogueBox.choose(button.id);
         return;
      }

      if (button.id == ESC_ID) {
         closeScreen();
         return;
      }

      if (button.id == TALK_ID) {
         PacketHandler.networkWrapper.sendToServer(new com.goonercraft.networking.DialogueChoicePacket(this.girl.getId(), "", -1));
         return;
      }

      if (button.id == ASK_ID) {
         PacketHandler.networkWrapper.sendToServer(new com.goonercraft.networking.DialogueChoicePacket(this.girl.getId(), "",
            com.goonercraft.networking.DialogueChoicePacket.ASK));
         return;
      }

      String needs = button.id < 5 ? this.labelIds[button.id] : button.id - 5 < this.actionNames.length ? this.actionNames[button.id - 5] : "";
      String why = button.id >= 5 ? this.blocked(needs) : com.goonercraft.progress.Bond.allows(this.player, this.girl, needs) ? null : "goonercraft.bond.locked";
      if (why != null) {
         this.player.sendOverlayMessage(Component.translatable(why, this.girl.getName(), this.neededItemName(needs)));
         return;
      }

      if (this.skinTrade != null && button.id >= SkinTradePanel.FIRST_ID) {
         this.skinTrade.onButton(button.id);
         return;
      }

      // the village woman only does it somewhere private: she says so (and offers to follow him) before anything is paid
      if (button.id >= 5 && this.girl instanceof com.goonercraft.entity.VillagerWomanEntity woman) {
         com.goonercraft.scene.SceneDefinition wanted = this.girl.scenes().byMenu(needs);
         if (wanted != null && woman.askForRoom(wanted, this.player)) {
            return;
         }
      }

      // vaginal sex wants a condom on him (his dick slot) until he is devoted to her; nothing is paid before that
      if (button.id >= 5 && com.goonercraft.progress.Bond.wantsCondom(this.player, this.girl, this.girl.scenes().byMenu(needs))
         && !(com.goonercraft.item.DickSlot.worn(this.player).getItem() instanceof com.goonercraft.item.CondomItem)) {
         // she says so in her box (the server picks her line; girls without lines get the old notice)
         PacketHandler.networkWrapper.sendToServer(new com.goonercraft.networking.DialogueChoicePacket(this.girl.getId(), "",
            com.goonercraft.networking.DialogueChoicePacket.CONDOM));
         this.girl.playSound(SoundHandler.GIRLS_JENNY_SADOH[1]);
         return;
      }

      if (this.portIsPaid(button.id) && this.player.hasEffect(HornyPotion.HORNY_POTION)) {
         PacketHandler.networkWrapper.sendToServer(new UseHornyPotionPacket(this.girl.getGirlId()));
         this.onButtonClick(button);
         return;
      }

      ItemStack cost = this.cost(button.id);
      if (this.portIsPaid(button.id) && cost.isEmpty()) {   // devoted: she does it for him, no payment step
         PacketHandler.networkWrapper.sendToServer(new UseHornyPotionPacket(this.girl.getGirlId(), true));
         this.onButtonClick(button);
         return;
      }

      if (!cost.isEmpty() && !this.player.getAbilities().instabuild) {
         for (ItemStack stack : this.player.getInventory().getNonEquipmentItems()) {
            if (stack.getItem().equals(cost.getItem())
               && stack.getCount() >= cost.getCount()
               && PortNetItemMeta.get(stack) == PortNetItemMeta.get(cost)) {
               PacketHandler.networkWrapper.sendToServer(new RemoveItemsPacket(this.player.getUUID(), cost));
               this.onButtonClick(button);
               return;
            }
         }

         this.player.sendSystemMessage(Component.literal("<" + this.girl.getName().getString() + "> you cannot afford that..."));
         this.girl.playSound(SoundHandler.GIRLS_JENNY_SADOH[1]);
      } else {
         this.onButtonClick(button);
      }
   }

   /// Whether menu button `id` costs something (dynamic action with a non-empty price).
   boolean portIsPaid(int id) {
      return id >= 5 && !this.girl.playerOwned() && this.actionCosts != null && id - 5 < this.actionCosts.length && this.actionCosts[id - 5] != null && !this.actionCosts[id - 5].isEmpty();
   }

   /// What button `id` costs him now: her price, lowered by their bond ([com.goonercraft.progress.Bond#price]).
   ItemStack cost(int id) {
      return this.portIsPaid(id) ? com.goonercraft.progress.Bond.price(this.player, this.girl, this.actionCosts[id - 5]) : ItemStack.EMPTY;
   }

   /// Port test harness ([com.goonercraft.porttest.PortSceneTest]): the scene options of this menu.
   public String[] portOptions() {
      return this.actionNames.clone();
   }

   /// Port test harness: presses the buy button of skin `row` in a villager woman's trade panel.
   public boolean portBuySkin(int row) {
      return this.skinTrade != null && this.skinTrade.onButton(SkinTradePanel.FIRST_ID + row);
   }

   /// Port test harness: the girl this menu belongs to.
   public BaseGirlEntity portGirl() {
      return this.girl;
   }

   /// Port test harness: presses scene option `index` exactly like its button (payment check included).
   public void portChoose(int index) {
      this.actionPerformed(new PortGuiButton(this, index + 5, 0, 0, 1, 1, ""));
   }

   /**
    * Executes the clicked action on the girl
    * ({@code girl.doAction(actionName, player.getPersistentID())}) and closes
    * the screen. This is the single funnel for every interaction button — the
    * action name must match the {@code action.names.*} translation keys the
    * server-side {@code doAction} switches on.
    */
   void onButtonClick(PortGuiButton button) {
      String actionName;
      if (button.id < 5) {
         actionName = this.labelIds[button.id];
      } else {
         actionName = this.actionNames[button.id - 5];
      }

      if (com.goonercraft.client.JoinClient.menuAction(this.girl, actionName)) {
         closeScreen();   // asked her partner to let him join
         return;
      }

      if (this.girl.creativeAction(actionName, this.player)) {
         closeScreen();   // a wild girl's scene, a creative player testing it
         return;
      }

      if (!com.goonercraft.client.genderfluid.GenderFluidClient.inviteInstead(this.girl, actionName)) {   // a player is her: he is asked
         this.girl.doAction(actionName, this.player.getUUID());
      }

      closeScreen();
   }

   /**
    * Rebuilds the button list every frame: dynamic action buttons slide in
    * from the right (numbered, with their price in a chip - UI framework
    * style, see {@link #portPriceChip}), then
    * the static interaction buttons and the girl preview animate in. Button
    * layout depends on two staged animation progress values.
    */
   @Override
   public void drawScreen(int mouseX, int mouseY, float partialTicks) {
      this.lastMouseX = mouseX;
      this.lastMouseY = mouseY;
      // a villager woman's skin trade, on the left instead of the companion buttons (drawn under the widgets)
      int panelX = (int)RotationHelper.lerp(-SkinTradePanel.WIDTH - 10, 10.0F, this.animProgress);
      if (this.skinTrade != null) {
         this.skinTrade.draw(this.portGraphics, panelX, 30, mouseX, mouseY);
      }

      super.drawScreen(mouseX, mouseY, partialTicks);
      this.buttonList.clear();
      int screenWidth = this.width;
      int screenHeight = this.height;
      this.animProgress = Math.min(1.0F, this.animProgress + PortGuiDraw.tickLength() / 5.0F);
      if (this.animProgress == 1.0F) {
         this.animProgress2 = Math.min(1.0F, this.animProgress2 + PortGuiDraw.tickLength() / 5.0F);
      }


      int rowW = this.rowWidth();   // as wide as her longest label needs, not more
      int buttonX = (int)RotationHelper.lerp(-30.0F, rowW, this.animProgress);
      int[] rows = this.rows();
      // Galath's specials (fly, strip / dress) on the left, in the middle of the screen's height, past her gear panel
      // and companion icons, sliding in from the left like her scenes do from the right
      int leftX = (int)RotationHelper.lerp(-120.0F, 64.0F, this.animProgress);
      int specials = 0;
      for (int i = 0; i < this.actionNames.length; i++) {
         if (this.special(this.actionNames[i])) {
            specials++;
         }
      }
      int specialRow = 0;
      for (int i = 0; i < this.actionNames.length; i++) {
         String name = this.actionNames[i];
         if (!this.special(name)) {
            continue;
         }
         int y = screenHeight / 2 - (specials * 30 - 10) / 2 + specialRow++ * 30;   // rows 30 apart, as on the right
         this.buttonList.add(new PortGuiButton(this, i + 5, leftX, y, 120, 20, label(name))
            .special(new ItemStack(name.equals("ride") || name.equals(com.goonercraft.entity.AmalythEntity.RIDE) ? net.minecraft.world.item.Items.PHANTOM_MEMBRANE
               : name.equals("strip") ? net.minecraft.world.item.Items.LEATHER_CHESTPLATE : net.minecraft.world.item.Items.CHAINMAIL_CHESTPLATE),
               name.equals("ride") || name.equals(com.goonercraft.entity.AmalythEntity.RIDE) ? 0x9B4DFF : 0xFF5FB4));
      }

      for (int r = 0; r < rows.length; r++) {
         int id = rows[r];
         int y = screenHeight - (70 + (rows.length - 1 - r) * 30);   // first row on top
         if (id == TALK_ID || id == ASK_ID) {
            this.buttonList.add(new PortGuiButton(this, id, screenWidth - buttonX - 6, y, rowW, 20, I18n.get(id == TALK_ID ? "goonercraft.menu.talk" : "goonercraft.menu.ask"))
               .legacy(ItemStack.EMPTY, null, 0, 0.0F));
            continue;
         }

         String name = this.actionNames[id - 5];
         String label = label(name);
         String why = this.blocked(name);
         boolean locked = why != null;
         boolean mystery = locked && !this.slave() && "goonercraft.bond.locked".equals(why);
         if (mystery) {   // she hasn't offered it yet: a mystery, greyed out, no price
            label = "???";
         }

         PortGuiButton button = new PortGuiButton(this, id, screenWidth - buttonX - 6, y, rowW, 20, label);
         if (!locked) {
            this.portPriceChip(button, id);
         } else {
            button.legacy(ItemStack.EMPTY, null, 0, 0.0F);
         }

         if (locked) {
            button.active = false;
            if (!mystery && mouseX >= button.getX() && mouseX < button.getX() + rowW && mouseY >= y && mouseY < y + 20) {
               this.portGraphics.setTooltipForNextFrame(Minecraft.getInstance().font, Component.translatable(why, this.girl.getName(), this.neededItemName(name)), mouseX, mouseY);
            }
         }

         this.buttonList.add(button);
      }

      // Esc, top right: leaves her menu (like the key)
      this.buttonList.add(new PortGuiButton(this, ESC_ID, screenWidth - 34, 6, 28, 16, "Esc").themed(ItemStack.EMPTY, null, 0));

      // a badge of the girl above her scene buttons (the married villager woman: ring + double prices), sliding in with them
      String note = this.girl instanceof com.goonercraft.entity.DataSceneGirlEntity sceneGirl ? sceneGirl.menuNote() : null;
      if (note != null && this.actionNames.length > 0) {
         int top = screenHeight - (70 + 30 * this.actionNames.length);
         boolean married = !(this.girl instanceof com.goonercraft.entity.VillagerWomanEntity woman) || woman.isMarried();
         SkinTradePanel.marriedBadge(this.portGraphics, I18n.get(note), screenWidth - buttonX - 6 + rowW, Math.max(4, top - 16), married);
      }

      if (this.isReady) {
         this.drawGirlPreview(mouseX, mouseY);
      }

      if (!this.offerOnly && this.slave()) {
         this.drawSlaveTitle(screenWidth);
      } else if (!this.offerOnly && this.talks()) {
         this.drawBondBar(screenWidth);
      }

      if (this.isReady) {
         this.drawHealth(mouseX, mouseY);
      }

      DialogueBox.draw(this.portGraphics, this.girl.getId(), screenWidth, screenHeight, mouseX, mouseY);
      if (this.skinTrade != null) {
         this.skinTrade.drawOverlay(this.portGraphics, screenWidth, screenHeight);   // her skin shown big, over all of it
      }
   }

   /// The width of the menu rows: her longest label (or Talk, "???") plus the label's padding, 70 to 120.
   int rowWidth() {
      net.minecraft.client.gui.Font font = Minecraft.getInstance().font;
      int widest = Math.max(font.width(I18n.get("goonercraft.menu.talk")), font.width("???"));
      for (String name : this.actionNames) {
         if (!this.special(name)) {
            widest = Math.max(widest, font.width(label(name)));
         }
      }

      return Math.max(70, Math.min(120, widest + 16));
   }

   /// Galath bound to him: no bond (she is his tamed slave: every scene of hers is open, the top says so), her ride and
   /// strip / dress are special buttons above her scenes, and her threesome waits for her Manglelie.
   boolean slave() {
      return (this.girl instanceof com.goonercraft.entity.GalathEntity || this.girl instanceof com.goonercraft.entity.AmalythEntity)
         && this.girl.hasMaster();   // the bound bosses: Galath, and Amalyth the same way
   }

   static final java.util.Set<String> SPECIAL = java.util.Set.of("ride", "strip", "dress", com.goonercraft.entity.AmalythEntity.RIDE);

   boolean special(String name) {
      return this.slave() && SPECIAL.contains(name);
   }

   /// The item action `name` needs in his hand that he isn't holding (character file `requires.holding`), or null.
   @Nullable
   net.minecraft.world.item.Item neededItem(String name) {
      com.goonercraft.scene.SceneDefinition scene = this.girl.scenes().byMenu(name);
      if (scene == null) {
         return null;
      }

      com.goonercraft.character.CharacterDefinition.Service service = this.girl.scenes().service(scene);
      return service.heldBy(this.player) ? null : service.holding;
   }

   /// The name of [#neededItem] for the lock text (`%2$s`), empty when nothing is needed.
   Component neededItemName(String name) {
      net.minecraft.world.item.Item item = name == null ? null : this.neededItem(name);
      return item == null ? Component.empty() : new ItemStack(item).getHoverName();
   }

   /// Why action `name` can't be picked now (a translation key), or null when it can.
   @Nullable
   String blocked(String name) {
      if (this.slave()) {
         return name.equals("threesome") && this.girl instanceof com.goonercraft.entity.GalathEntity galath && galath.getMangleliePartner(false) == null
            ? "goonercraft.menu.needs_manglelie" : null;
      }

      if (!com.goonercraft.progress.Bond.allows(this.player, this.girl, name)) {
         return "goonercraft.bond.locked";
      }

      // a tamed bee's chest button: greyed until he gave her one
      if (this.girl instanceof com.goonercraft.entity.BeeEntity bee && com.goonercraft.entity.BeeEntity.CHEST_ACTION.equals(name)
         && !bee.getEntityData().get(com.goonercraft.entity.BeeEntityBase.HAS_CHEST)) {
         return "goonercraft.bee.needs_chest";
      }

      // a scene that needs an item in his hand (character file `requires.holding`: the kobold's mating press, the staff)
      if (this.neededItem(name) != null) {
         return "goonercraft.menu.needs_holding";
      }

      // Ellie only rides or lies down with him when she's horny (the horny potion's hug), as in 1.12
      return this.girl instanceof com.goonercraft.entity.EllieEntity ellie && ellie.needsHorny(name) ? "goonercraft.menu.needs_horny" : null;
   }

   /// The label of action `name`: Galath's actions are short ids (`ride`), the others translation keys.
   static String label(String name) {
      return I18n.get(name.contains(".") ? name : "action.names." + name);
   }

   /// Her title on top instead of the bond bar: her name ("<player>'s sex slave" until he renames her), the name button
   /// left of it. Her tag over her head is hidden meanwhile ([#showsName]).
   void drawSlaveTitle(int screenWidth) {
      net.minecraft.client.gui.Font font = Minecraft.getInstance().font;
      Component title = this.slaveTitle();
      int w = font.width(title);
      int x = (screenWidth - w) / 2;
      this.portGraphics.fill(x - 8, 3, x + w + 8, 17, 0xC01E1522);
      this.portGraphics.fill(x - 8, 16, x + w + 8, 17, 0xFFFF5FB4);
      this.portGraphics.text(font, title, x, 6, 0xFFFF8CC8, true);
      if (LookTabs.nameOpen(this.player, this.girl)) {
         this.bondButton(this.slaveNameX(), 1, new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.NAME_TAG), com.goonercraft.girl.Pronouns.key(this.girl, "goonercraft.paint.rename"));
      }
   }

   private Component slaveTitle() {
      String name = this.girl.getName().getString();
      return name.isEmpty() ? Component.translatable("goonercraft.menu.tamed_slave") : Component.literal(name);
   }

   /// The left edge of the name button beside [#slaveTitle].
   private int slaveNameX() {
      return (this.width - Minecraft.getInstance().font.width(this.slaveTitle())) / 2 - 8 - 22;
   }

   /// Whether the open menu shows this girl's name itself (a bound boss girl's): no tag over her head then.
   public static boolean showsName(net.minecraft.world.entity.Entity girl) {
      return Minecraft.getInstance().gui.screen() instanceof GirlInventoryScreen menu && menu.girl == girl && !menu.offerOnly && menu.slave();
   }

   /// Whether she talks (a Talk row, a bond bar): a villager woman only offers her services for emeralds (and her skin
   /// shop on the left), and a wild girl (snow girl, slime, untamed bee; STORY.md: no talk, no bond) only has her scenes.
   /// A tamed bee has no lines either: her chest, her scene, follow and home.
   boolean talks() {
      return !this.girl.wildGirl() && !(this.girl instanceof com.goonercraft.entity.BeeEntity) && !this.girl.playerOwned() && this.girl.getCurrentAction() == com.goonercraft.entity.Action.NULL;   // mid-scene: only the join
   }

   /// Her menu's rows top to bottom: Talk, then undressing (strip / dress up), then her other services in their order.
   int[] rows() {
      if (this.offerOnly) {
         return new int[0];
      }

      boolean talks = this.talks();
      int specials = 0;   // Galath's special ones are on the left, not in these rows
      for (String name : this.actionNames) {
         if (this.special(name)) {
            specials++;
         }
      }
      int[] rows = new int[this.actionNames.length - specials + (talks ? 1 : 0)];
      int n = 0;
      if (talks) {   // "Ask about..." is part of Talk now (her box offers it when her line ends): one row less
         rows[n++] = TALK_ID;
      }
      for (int i = 0; i < this.actionNames.length; i++) {
         if (!this.special(this.actionNames[i]) && (this.actionNames[i].equals("action.names.strip") || this.actionNames[i].equals("action.names.dressup"))) {
            rows[n++] = i + 5;
         }
      }

      for (int i = 0; i < this.actionNames.length; i++) {
         if (!this.special(this.actionNames[i]) && !this.actionNames[i].equals("action.names.strip") && !this.actionNames[i].equals("action.names.dressup")) {
            rows[n++] = i + 5;
         }
      }

      return rows;
   }

   /// Above her gear panel: her life (Minecraft's heart and the number).
   void drawHealth(int mouseX, int mouseY) {
      int panelX = (int)RotationHelper.lerp(-30.0F, 120.0F, this.animProgress) - 113;
      net.minecraft.client.gui.Font font = Minecraft.getInstance().font;
      // in hearts, like his own (a heart is 2 health): a human girl shows 10, as he does
      float hearts = Math.round(this.girl.getHealth()) / 2.0F;
      String life = hearts == (int)hearts ? String.valueOf((int)hearts) : String.valueOf(hearts);
      int lifeWidth = 9 + 2 + font.width(life);
      int lx = panelX + (32 - lifeWidth) / 2;
      this.portGraphics.blitSprite(net.minecraft.client.renderer.RenderPipelines.GUI_TEXTURED, Identifier.withDefaultNamespace("hud/heart/container"), lx, 48, 9, 9);
      this.portGraphics.blitSprite(net.minecraft.client.renderer.RenderPipelines.GUI_TEXTURED, Identifier.withDefaultNamespace("hud/heart/full"), lx, 48, 9, 9);
      this.portGraphics.text(font, life, lx + 11, 49, 0xFFFFFFFF, true);
      if (mouseX >= lx && mouseX < lx + lifeWidth && mouseY >= 47 && mouseY < 58) {
         this.portGraphics.setTooltipForNextFrame(font, Component.translatable("goonercraft.menu.health", this.girl.getName(),
            life, (int)Math.ceil(this.girl.getMaxHealth() / 2.0F)), mouseX, mouseY);
      }

   }

   /// His bond with her, on top: Minecraft's experience bar (filled by the points into the level), the level number on it
   /// in green like the XP level, the level's name above.
   void drawBondBar(int screenWidth) {
      int points = com.goonercraft.progress.Bond.points(this.player, this.girl);
      int level = com.goonercraft.progress.Bond.level(points);
      int x = (screenWidth - 182) / 2;
      int y = 18;
      this.portGraphics.blitSprite(net.minecraft.client.renderer.RenderPipelines.GUI_TEXTURED,
         net.minecraft.resources.Identifier.withDefaultNamespace("hud/experience_bar_background"), x, y, 182, 5);
      int filled = (int)(com.goonercraft.progress.Bond.progress(points) * 183.0F);
      if (filled > 0) {
         this.portGraphics.blitSprite(net.minecraft.client.renderer.RenderPipelines.GUI_TEXTURED,
            net.minecraft.resources.Identifier.withDefaultNamespace("hud/experience_bar_progress"), 182, 5, 0, 0, x, y, filled, 5);
      }

      net.minecraft.client.gui.Font font = net.minecraft.client.Minecraft.getInstance().font;
      String number = String.valueOf(level);
      int nx = (screenWidth - font.width(number)) / 2;
      for (int[] d : new int[][]{{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
         this.portGraphics.text(font, number, nx + d[0], y - 3 + d[1], 0xFF000000, false);
      }

      this.portGraphics.text(font, number, nx, y - 3, 0xFF80FF20, false);
      Component title = Component.translatable("goonercraft.bond.title", com.goonercraft.progress.Bond.name(level));
      this.portGraphics.text(font, title, (screenWidth - font.width(title)) / 2, y - 14, 0xFFFFFFFF, true);
      if (LookTabs.nameOpen(this.player, this.girl)) {   // Devoted (or his bound boss girl): her name, left of the bar
         this.bondButton(x - 24, y - 8, new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.NAME_TAG), com.goonercraft.girl.Pronouns.key(this.girl, "goonercraft.paint.rename"));
      }

      if (level >= com.goonercraft.progress.Bond.MAX) {   // Devoted: the marker, right of it
         this.bondButton(x + 186, y - 8, new net.minecraft.world.item.ItemStack(com.goonercraft.item.MarkerItem.MARKER), com.goonercraft.girl.Pronouns.key(this.girl, "goonercraft.paint.draw"));
      }
   }

   private int lastMouseX, lastMouseY;

   private void bondButton(int x, int y, net.minecraft.world.item.ItemStack icon, String tip) {
      boolean hover = this.lastMouseX >= x && this.lastMouseX < x + 20 && this.lastMouseY >= y && this.lastMouseY < y + 20;
      // the grey buttons of her menu (the same sprites as its rows)
      this.portGraphics.blitSprite(net.minecraft.client.renderer.RenderPipelines.GUI_TEXTURED,
         net.minecraft.resources.Identifier.withDefaultNamespace(hover ? "widget/button_highlighted" : "widget/button"), x, y, 20, 20);
      this.portGraphics.item(icon, x + 2, y + 2);
      if (hover) {
         boolean marker = !tip.contains("paint.draw") || com.goonercraft.item.MarkerItem.has(this.player);
         this.portGraphics.setTooltipForNextFrame(net.minecraft.client.Minecraft.getInstance().font,
            Component.translatable(marker ? tip : com.goonercraft.girl.Pronouns.key(this.girl, "goonercraft.paint.need_marker")), this.lastMouseX, this.lastMouseY);
      }
   }

   /// A click on the name or drawing button by the bond bar (Devoted; the name also on his bound boss girl): true if it was one.
   private boolean bondButtonClick(int mouseX, int mouseY) {
      boolean devoted = com.goonercraft.progress.Bond.level(com.goonercraft.progress.Bond.points(this.player, this.girl)) >= com.goonercraft.progress.Bond.MAX;
      boolean name = LookTabs.nameOpen(this.player, this.girl);
      if (!this.offerOnly && this.slave()) {   // his bound boss girl: the name button beside her title
         int left = this.slaveNameX();
         if (!name || mouseX < left || mouseX >= left + 20 || mouseY < 1 || mouseY >= 21) {
            return false;
         }

         this.handingOff = true;
         net.minecraft.client.Minecraft.getInstance().gui.setScreen(new com.goonercraft.client.paint.RenameScreen(this.girl, this));
         return true;
      }

      if (this.offerOnly || !this.talks() || !devoted && !name) {
         return false;
      }

      int x = (this.width - 182) / 2;
      int y = 10;
      if (mouseY < y || mouseY >= y + 20) {
         return false;
      }

      if (name && mouseX >= x - 24 && mouseX < x - 4) {
         this.handingOff = true;
         net.minecraft.client.Minecraft.getInstance().gui.setScreen(new com.goonercraft.client.paint.RenameScreen(this.girl, this));
         return true;
      }

      if (devoted && mouseX >= x + 186 && mouseX < x + 206) {
         if (!com.goonercraft.item.MarkerItem.has(this.player)) {
            return true;
         }

         this.handingOff = true;
         com.goonercraft.client.paint.PaintScreen.open(this.girl, this);
         return true;
      }

      return false;
   }

   /// The price of action button `id` as the 1.12 tag left of the button (item + "2x" in a tooltip box, sliding out
   /// once the buttons are in): white when the player can pay, red when not, "free" under the horny potion or when
   /// devoted; no tag for free actions.
   void portPriceChip(PortGuiButton button, int id) {
      if (this.portIsPaid(id) && this.player.hasEffect(HornyPotion.HORNY_POTION)) {
         button.legacy(ItemStack.EMPTY, I18n.get("goonercraft.potion.free"), com.goonercraft.client.gui.ui.UiTheme.GOOD, this.animProgress2);
      } else if (this.portIsPaid(id) && this.cost(id).isEmpty()) {   // devoted: free for him
         button.legacy(ItemStack.EMPTY, I18n.get("goonercraft.bond.free"), com.goonercraft.client.gui.ui.UiTheme.GOOD, this.animProgress2);
      } else if (this.portIsPaid(id)) {
         ItemStack cost = this.cost(id);
         boolean affordable = this.player.getAbilities().instabuild || this.player.getInventory().countItem(cost.getItem()) >= cost.getCount();
         button.legacy(cost, cost.getCount() + "x", affordable ? com.goonercraft.client.gui.ui.UiTheme.GOLD : com.goonercraft.client.gui.ui.UiTheme.BAD, this.animProgress2);
      } else {
         button.legacy(ItemStack.EMPTY, null, 0, 0.0F);
      }
   }

   /// Left click only: on one of her choices picks it, elsewhere on her box goes on (finishes typing, next page, puts it
   /// away); everything else is the menu's buttons. The right click does nothing here.
   @Override
   protected void mouseClicked(int mouseX, int mouseY, int mouseButton) {
      if (mouseButton != 0) {
         return;
      }

      if (this.skinTrade != null && this.skinTrade.mouseClicked(mouseX, mouseY)) {   // also closes the big preview
         return;
      }

      if (DialogueBox.click(this.girl.getId(), this.width, this.height, mouseX, mouseY)) {
         return;
      }

      if (this.bondButtonClick(mouseX, mouseY)) {
         return;
      }

      super.mouseClicked(mouseX, mouseY, mouseButton);
   }

   /// Number keys 1..9 pick the rows (shown before their labels; 1 is Talk); Enter / Space and the arrows (W S A D) talk
   /// ([DialogueBox#advance], [DialogueBox#move]).
   @Override
   public boolean keyPressed(net.minecraft.client.input.KeyEvent event) {
      int key = event.key();
      if ((key == com.mojang.blaze3d.platform.InputConstants.KEY_RETURN || key == com.mojang.blaze3d.platform.InputConstants.KEY_NUMPADENTER
            || key == com.mojang.blaze3d.platform.InputConstants.KEY_SPACE) && DialogueBox.advance(this.girl.getId())) {
         return true;
      }

      int by = switch (key) {
         case com.mojang.blaze3d.platform.InputConstants.KEY_UP, com.mojang.blaze3d.platform.InputConstants.KEY_LEFT,
            com.mojang.blaze3d.platform.InputConstants.KEY_W, com.mojang.blaze3d.platform.InputConstants.KEY_A -> -1;
         case com.mojang.blaze3d.platform.InputConstants.KEY_DOWN, com.mojang.blaze3d.platform.InputConstants.KEY_RIGHT,
            com.mojang.blaze3d.platform.InputConstants.KEY_S, com.mojang.blaze3d.platform.InputConstants.KEY_D -> 1;
         default -> 0;
      };
      if (by != 0 && DialogueBox.move(this.girl.getId(), by)) {
         return true;
      }

      int index = event.key() - com.mojang.blaze3d.platform.InputConstants.KEY_1;
      int[] rows = this.rows();
      if (index >= 0 && index < 9 && index < rows.length && this.animProgress >= 1.0F) {
         com.goonercraft.client.compat.PortGuiDraw.playClickSound();
         this.actionPerformed(new PortGuiButton(this, rows[index], 0, 0, 1, 1, ""));
         return true;
      }

      return super.keyPressed(event);
   }

   /**
    * Draws the girl's equipped items (weapon/bow/armor from the data manager)
    * and the five static action buttons with animated star icons; the
    * follow/equipment buttons get a per-button scroll offset driven by mouse
    * hover. Matches the original jar exactly: when the girl has a master the
    * "follow me" button is skipped (id 0 → 1), otherwise "stop following" is
    * skipped (id 1 → 2); the button box starts narrow (width 23 + scroll
    * offset) and its label only appears once the hover scroll exceeds 14 —
    * the buttons slide open under the cursor. The Y counter must be an
    * {@code int}: a decompiler artifact typed it {@code byte}, which overflowed
    * at the 3rd button (130 > 127 → negative Y) and hid the bottom buttons.
    */
   void drawGirlPreview(int mouseX, int mouseY) {
      if (this.girl.playerOwned()) {   // a player (Gender Fluid): no gear of hers, no following, no home
         return;
      }

      // a tamed bee wears nothing: no gear panel, no equipment button (follow and home only)
      boolean gearless = this.girl instanceof com.goonercraft.entity.BeeEntity;
      // her gear on its panel (the panel under it: it covered the items before), Minecraft's empty-slot icons where she
      // has none, and the item's tooltip on hover
      int itemX = (int)RotationHelper.lerp(-30.0F, 120.0F, this.animProgress);
      this.bindTexture(GUI_TEXTURE);
      if (!gearless) {
         this.drawTexturedModalRect(itemX - 113, 60, 0, 0, 32, 130);
      }

      for (int i = 0; i < (gearless ? 0 : GEAR.length); i++) {
         ItemStack stack = (ItemStack)this.dataManager.get(GEAR[i]);
         int y = GEAR_Y[i];
         if (stack.isEmpty()) {
            this.portGraphics.blitSprite(net.minecraft.client.renderer.RenderPipelines.GUI_TEXTURED, GEAR_ICONS[i], itemX - 105, y, 16, 16);
         } else {
            this.portGraphics.item(stack, itemX - 105, y);
            if (mouseX >= itemX - 105 && mouseX < itemX - 89 && mouseY >= y && mouseY < y + 16) {
               this.portGraphics.setTooltipForNextFrame(Minecraft.getInstance().font, stack, mouseX, mouseY);
            }
         }
      }

      if (this.animProgress2 != 0.0F) {
         boolean hasMaster = !((String)this.dataManager.get(BaseGirlEntity.MASTER)).equals("");
         int xStart = 35;
         int y = 70;

         for (int id = 0; id < (gearless ? 4 : 5); id++) {
            if (id == 0 && hasMaster) {
               id = 1;
            } else if (id == 1 && !hasMaster) {
               id = 2;
            }

            if (mouseX >= xStart && mouseX <= xStart + 23 + this.scrollOffsets[id] && mouseY >= y && mouseY <= y + 20) {
               this.scrollOffsets[id] = Math.min(this.maxScrollOffsets[id], this.scrollOffsets[id] + 7);
            } else {
               this.scrollOffsets[id] = Math.max(0, this.scrollOffsets[id] - 7);
            }

            StringBuilder label = new StringBuilder(I18n.get(this.labelIds[id]));

            for (int star = 0; star < this.starCounts[id]; star++) {
               label.append(" ");
            }

            this.bindTexture(GUI_TEXTURE);
            this.drawTexturedModalRect(this.scrollOffsets[id] + xStart - 18 + (int)RotationHelper.lerp(0.0F, 23.0F, this.animProgress2), y + 2, this.buttonWidths[id], 0, 16, 16);
            String buttonText = this.scrollOffsets[id] > 14 ? label.toString() : "";
            PortGuiButton side = new PortGuiButton(this, id, xStart + 1, y, (int)(RotationHelper.lerp(0.0F, 23.0F, this.animProgress2) + (float)this.scrollOffsets[id]), 20, buttonText)
               .themed(ItemStack.EMPTY, null, 0);
            side.active = com.goonercraft.progress.Bond.allows(this.player, this.girl, this.labelIds[id]);   // above his bond: greyed out
            if (!side.active && mouseX >= xStart && mouseX <= xStart + 23 && mouseY >= y && mouseY <= y + 20) {   // why
               this.portGraphics.setTooltipForNextFrame(Minecraft.getInstance().font, java.util.List.of(
                  Component.translatable(this.labelIds[id]).getVisualOrderText(),
                  Component.translatable("goonercraft.bond.locked", this.girl.getName()).withStyle(net.minecraft.ChatFormatting.GRAY).getVisualOrderText()),
                  mouseX, mouseY);
            }
            this.buttonList.add(side);
            y += 30;
         }

      }
   }

   /// Her gear on the panel left of the companion buttons: weapon, bow, then the armor, top to bottom.
   static final net.minecraft.network.syncher.EntityDataAccessor<?>[] GEAR = {AbstractGirlNpcEntity.WEAPON, AbstractGirlNpcEntity.BOW,
      AbstractGirlNpcEntity.HELMET_SLOT, AbstractGirlNpcEntity.CHEST_SLOT, AbstractGirlNpcEntity.LEGS_SLOT, AbstractGirlNpcEntity.BOOTS_SLOT};
   static final int[] GEAR_Y = {68, 87, 109, 127, 146, 166};
   static final Identifier[] GEAR_ICONS = {Identifier.withDefaultNamespace("container/slot/sword"), Identifier.fromNamespaceAndPath("goonercraft", "container/slot/bow"),
      Identifier.withDefaultNamespace("container/slot/helmet"), Identifier.withDefaultNamespace("container/slot/chestplate"),
      Identifier.withDefaultNamespace("container/slot/leggings"), Identifier.withDefaultNamespace("container/slot/boots")};


   @Override
   public BaseGirlEntity screenGirl() {
      return this.girl;
   }
}
