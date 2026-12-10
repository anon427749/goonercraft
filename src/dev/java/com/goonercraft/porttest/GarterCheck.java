package com.goonercraft.porttest;

import com.goonercraft.Main;
import com.goonercraft.menu.GirlInventorySlot;
import com.goonercraft.entity.AbstractGirlNpcEntity;
import com.goonercraft.entity.BaseGirlEntity;
import com.goonercraft.entity.GoonerCraftEntities;
import com.goonercraft.item.CondomItem;
import com.goonercraft.progress.Bond;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

/// Dev-only check of the condom garter (`/portshots garter`): Jenny with the garter open, a used condom in the player's
/// hotbar, her equipment menu opened like her menu's button does, the condom clicked into her first garter slot, the
/// menu closed and opened again - her garter slot read on the server and in the reopened menu after each step, and once
/// more after she is saved and loaded. One `PORTSHOT gartercheck step=<name> ... OK|FAIL` line per step.
final class GarterCheck {
   private static final String TAG = "PORTSHOT gartercheck";
   private final Vec3 home;
   private final List<Runnable> steps;
   private int index;
   private int ticks;
   private volatile int girlId = -1;

   GarterCheck(Vec3 home) {
      this.home = home;
      this.steps = List.of(this::setup, this::open, this::pick, this::place, this::close, this::serverAfterClose, this::open, this::reopened,
         this::closeAgain, this::saveLoad);
   }

   boolean tick(Minecraft mc) {
      if (++this.ticks < 30) {
         return false;
      }

      if (this.index >= this.steps.size()) {
         return true;
      }

      this.ticks = 0;
      this.steps.get(this.index++).run();
      return false;
   }

   private void setup() {
      this.command("gamemode survival @p");
      this.command("clear @p");
      this.server(level -> {
         ServerPlayer player = player(level);
         BaseGirlEntity jenny = com.goonercraft.girl.GirlTypes.JENNY.get().spawn(level, player.blockPosition().relative(player.getDirection(), 2), EntitySpawnReason.COMMAND);
         if (jenny instanceof net.minecraft.world.entity.Mob mob) {
            mob.setNoAi(true);
         }

         com.goonercraft.dialogue.Dialogue.openGates(player, jenny);
         Bond.add(player, jenny, Bond.THRESHOLDS[Bond.MAX] - Bond.points(player, jenny));
         for (String action : new String[]{"strip", "followme", "setnewhome", "garter"}) {
            Bond.open(player, jenny, action);
         }

         player.getInventory().setItem(0, CondomItem.withFills(2));
         this.girlId = jenny.getId();
         this.log("setup", jenny != null, "girl=" + this.girlId + " condom=" + player.getInventory().getItem(0));
      });
   }

   private void open() {
      Minecraft mc = Minecraft.getInstance();
      net.minecraft.world.entity.Entity girl = mc.level.getEntity(this.girlId);
      if (girl instanceof BaseGirlEntity jenny) {
         jenny.doAction("action.names.equipment", mc.player.getUUID());
         com.goonercraft.client.gui.PortGuiScreen.closeScreen();   // as her menu's button does right after
      }

      this.log("open", girl != null, "client girl=" + girl);
   }

   private int trophySlot(AbstractContainerMenu menu) {
      for (int i = 0; i < menu.slots.size(); i++) {
         Slot slot = menu.slots.get(i);
         if (slot instanceof GirlInventorySlot && slot.getContainerSlot() == AbstractGirlNpcEntity.TROPHY_FIRST) {
            return i;
         }
      }

      return -1;
   }

   private void pick() {
      Minecraft mc = Minecraft.getInstance();
      AbstractContainerMenu menu = mc.player.containerMenu;
      int hotbar = -1;
      for (int i = 0; i < menu.slots.size(); i++) {
         if (!(menu.slots.get(i) instanceof GirlInventorySlot) && menu.slots.get(i).getItem().getItem() instanceof CondomItem) {
            hotbar = i;
         }
      }

      this.log("menu", menu != mc.player.inventoryMenu && this.trophySlot(menu) >= 0, "screen=" + mc.gui.screen() + " slots=" + menu.slots.size()
         + " trophy=" + this.trophySlot(menu) + " condomAt=" + hotbar);
      if (hotbar >= 0) {
         mc.gameMode.handleContainerInput(menu.containerId, hotbar, 0, ContainerInput.PICKUP, mc.player);
      }
   }

   private void place() {
      Minecraft mc = Minecraft.getInstance();
      AbstractContainerMenu menu = mc.player.containerMenu;
      int trophy = this.trophySlot(menu);
      this.log("carried", menu.getCarried().getItem() instanceof CondomItem, "carried=" + menu.getCarried());
      if (trophy >= 0) {
         mc.gameMode.handleContainerInput(menu.containerId, trophy, 0, ContainerInput.PICKUP, mc.player);
      }

      this.serverSlot("server_after_place");
   }

   private void close() {
      Minecraft mc = Minecraft.getInstance();
      AbstractContainerMenu menu = mc.player.containerMenu;
      int trophy = this.trophySlot(menu);
      this.log("client_after_place", trophy >= 0 && !menu.getSlot(trophy).getItem().isEmpty(), "slot=" + (trophy >= 0 ? menu.getSlot(trophy).getItem() : "-"));
      mc.player.closeContainer();
   }

   private void serverAfterClose() {
      this.serverSlot("server_after_close");
   }

   private void reopened() {
      Minecraft mc = Minecraft.getInstance();
      AbstractContainerMenu menu = mc.player.containerMenu;
      int trophy = this.trophySlot(menu);
      this.log("client_reopened", trophy >= 0 && !menu.getSlot(trophy).getItem().isEmpty(), "slot=" + (trophy >= 0 ? menu.getSlot(trophy).getItem() : "-"));
      this.serverSlot("server_reopened");
   }

   private void closeAgain() {
      Minecraft.getInstance().player.closeContainer();
   }

   private void saveLoad() {
      this.server(level -> {
         if (level.getEntity(this.girlId) instanceof AbstractGirlNpcEntity npc) {
            net.minecraft.world.level.storage.TagValueOutput out = net.minecraft.world.level.storage.TagValueOutput.createWithoutContext(
               net.minecraft.util.ProblemReporter.DISCARDING);
            npc.saveWithoutId(out);
            net.minecraft.nbt.CompoundTag tag = out.buildResult();
            AbstractGirlNpcEntity copy = (AbstractGirlNpcEntity)npc.getType().create(level, EntitySpawnReason.COMMAND);
            copy.load(net.minecraft.world.level.storage.TagValueInput.create(net.minecraft.util.ProblemReporter.DISCARDING, level.registryAccess(), tag));
            ItemStack loaded = copy.inventory.getStackInSlot(AbstractGirlNpcEntity.TROPHY_FIRST);
            this.log("save_load", !loaded.isEmpty(), "slot=" + loaded + " fills=" + CondomItem.fills(loaded));
            copy.discard();
         }
      });
   }

   private void serverSlot(String step) {
      this.server(level -> {
         if (level.getEntity(this.girlId) instanceof AbstractGirlNpcEntity npc) {
            ItemStack stack = npc.inventory.getStackInSlot(AbstractGirlNpcEntity.TROPHY_FIRST);
            this.log(step, !stack.isEmpty(), "slot=" + stack + " trophies=" + npc.getEntityData().get(AbstractGirlNpcEntity.TROPHIES));
         }
      });
   }

   private static ServerPlayer player(ServerLevel level) {
      return level.getServer().getPlayerList().getPlayers().get(0);
   }

   private void log(String step, boolean ok, String detail) {
      Main.LOGGER.info(String.format(Locale.ROOT, "%s step=%s %s %s", TAG, step, detail, ok ? "OK" : "FAIL"));
   }

   private void server(Consumer<ServerLevel> task) {
      Minecraft mc = Minecraft.getInstance();
      IntegratedServer server = mc.getSingleplayerServer();
      net.minecraft.resources.ResourceKey<net.minecraft.world.level.Level> dimension = mc.level.dimension();
      server.execute(() -> task.accept(server.getLevel(dimension)));
   }

   private void command(String command) {
      IntegratedServer server = Minecraft.getInstance().getSingleplayerServer();
      server.execute(() -> server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), command));
   }
}
