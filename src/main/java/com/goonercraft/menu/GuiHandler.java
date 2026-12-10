package com.goonercraft.menu;

import com.goonercraft.PortRegistries;
import com.goonercraft.compat.PortNetGui;
import com.goonercraft.entity.BaseGirlEntity;
import com.goonercraft.entity.LunaEntity;
import java.util.ConcurrentModificationException;
import java.util.UUID;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.common.extensions.IMenuTypeExtension;
import net.neoforged.neoforge.registries.DeferredHolder;

/**
 * Forge {@link IGuiHandler} routing girl GUI ids to their screens/containers.
 * <p>
 * <b>GUI ids.</b> 0 = girl equipment (server:
 * {@link GirlInventoryContainer2} for Luna / {@link ChestContainer} otherwise;
 * client: {@link GirlInventoryContainerGui} / {@link GirlInventoryContainerGui2})
 * and 1 = girl 27-slot chest (server: {@link GirlInventoryContainer}; client:
 * {@link ChestContainerGui}). The entity is located by matching its block
 * position against the packet's x/y/z; UUIDs are random per open — the GUI
 * closes by matching the container instance in the static container lists.
 * <p>
 * Server and client sides must return container/screen pairs with the same
 * slot layout or vanilla sync desyncs. Both methods swallow
 * {@link ConcurrentModificationException} while scanning the shared girl list.
 */
/// Was the 1.12 `IGuiHandler`. GUI id 0 = entity equipment ([GirlInventoryContainer2] for [LunaEntity], [ChestContainer] otherwise),
/// id 1 = entity inventory ([GirlInventoryContainer]). Each container class now has its own [MenuType]; the server writes the GUI id,
/// the old x/y/z and the entity's network id into the open packet so the client builds the same container.
public class GuiHandler {
   public static DeferredHolder<MenuType<?>, MenuType<ChestContainer>> PORT_EQUIPMENT_MENU;
   public static DeferredHolder<MenuType<?>, MenuType<GirlInventoryContainer2>> PORT_EQUIPMENT_ROD_MENU;
   public static DeferredHolder<MenuType<?>, MenuType<GirlInventoryContainer>> PORT_INVENTORY_MENU;

   public GuiHandler() {
   }

   public GuiHandler(boolean unused) {
      this.onGuiOpen();
   }

   void onGuiOpen() {
   }

   /// Called at mod construction (both sides).
   public static void portRegisterMenus() {
      PORT_EQUIPMENT_MENU = PortRegistries.MENU_TYPES.register("equipment", () -> IMenuTypeExtension.create(
         (containerId, inventory, data) -> (ChestContainer)portClientMenu(0, containerId, inventory, data)));
      PORT_EQUIPMENT_ROD_MENU = PortRegistries.MENU_TYPES.register("equipment_rod", () -> IMenuTypeExtension.create(
         (containerId, inventory, data) -> (GirlInventoryContainer2)portClientMenu(1, containerId, inventory, data)));
      PORT_INVENTORY_MENU = PortRegistries.MENU_TYPES.register("inventory", () -> IMenuTypeExtension.create(
         (containerId, inventory, data) -> (GirlInventoryContainer)portClientMenu(2, containerId, inventory, data)));
      PortNetGui.opener = GuiHandler::portOpenGui;
   }

   // the client's menu -> screen bindings (was `getClientGuiElement`): client.gui.MenuScreens

   /// Old `player.openGui(Main.instance, id, world, x, y, z)` (installed as [PortNetGui#opener]).
   /// Only the server opens menus; on the client the server's open packet does it.
   public static void portOpenGui(Player player, int id, Level world, int x, int y, int z) {
      if (!(player instanceof ServerPlayer serverPlayer)) {
         return;
      }

      BaseGirlEntity target = PortNetGui.target instanceof BaseGirlEntity known ? known : portFindEntity(id, false, x, y, z);
      if (target == null) {
         return;
      }

      int entityId = target.getId();
      serverPlayer.openMenu(
         new SimpleMenuProvider((containerId, inventory, p) -> getServerGuiElement(containerId, id, p, target), Component.empty()),
         buf -> {
            buf.writeVarInt(id);
            buf.writeInt(x);
            buf.writeInt(y);
            buf.writeInt(z);
            buf.writeVarInt(entityId);
         });
   }

   /// Finds the entity the old handler looked for: a [BaseGirlEntity] of the given side standing at x/y/z
   /// (GUI id 1 also needs it to be a [Container]).
   static BaseGirlEntity portFindEntity(int id, boolean clientSide, int x, int y, int z) {
      try {
         for (BaseGirlEntity girl : BaseGirlEntity.getGirlEntityList(true)) {
            if (girl.level().isClientSide() == clientSide
               && girl.blockPosition().getX() == x
               && girl.blockPosition().getY() == y
               && girl.blockPosition().getZ() == z
               && (id != 1 || girl instanceof Container)) {
               return girl;
            }
         }
      } catch (ConcurrentModificationException cme) {
      }

      return null;
   }

   /**
    * SERVER-side: builds the server container for the given GUI id by scanning
    * the girl entity list for the girl at the packet position (server-side
    * entities only).
    *
    * @return the container, or {@code null} if no girl matches
    */
   public static AbstractContainerMenu getServerGuiElement(int containerId, int id, Player player, Level world, int x, int y, int z) {
      return getServerGuiElement(containerId, id, player, portFindEntity(id, false, x, y, z));
   }

   /// [#getServerGuiElement] for this girl (the one the client's menu is built for too: same entity id).
   static AbstractContainerMenu getServerGuiElement(int containerId, int id, Player player, BaseGirlEntity found) {
      if (id == 0) {
         BaseGirlEntity girl = found;
         if (girl != null) {
            if (girl instanceof LunaEntity) {
               return new GirlInventoryContainer2(containerId, (LunaEntity)girl, player.getInventory(), UUID.randomUUID());
            }

            return new ChestContainer(containerId, girl, player.getInventory(), UUID.randomUUID());
         }
      }

      if (id == 1) {
         BaseGirlEntity girl2 = found instanceof Container ? found : null;
         if (girl2 != null) {
            Container girlInventory = (Container)girl2;
            return new GirlInventoryContainer(containerId, player.getInventory(), girlInventory, player, UUID.randomUUID());
         }
      }

      return null;
   }

   /**
    * CLIENT-side: builds the matching GUI screen for the given id by scanning
    * the client-side girl list for the girl at the packet position.
    *
    * @return the screen, or {@code null} if no girl matches
    */
   /// Client half of the old handler: builds the client container for the menu the server opened.
   static AbstractContainerMenu portClientMenu(int menuKind, int containerId, Inventory inventory, RegistryFriendlyByteBuf data) {
      int id = data.readVarInt();
      int x = data.readInt();
      int y = data.readInt();
      int z = data.readInt();
      int entityId = data.readVarInt();
      Player player = inventory.player;
      BaseGirlEntity target = null;
      Entity byId = player.level().getEntity(entityId);
      if (byId instanceof BaseGirlEntity found && (id != 1 || found instanceof Container)) {
         target = found;
      }

      if (target == null) {
         target = portFindEntity(id, true, x, y, z);
      }

      // menuKind: 0 = ChestContainer, 1 = GirlInventoryContainer2, 2 = GirlInventoryContainer (must match the type the server opened)
      if (menuKind == 1) {
         return new GirlInventoryContainer2(containerId, target instanceof LunaEntity rod ? rod : null, inventory, UUID.randomUUID());
      }

      if (menuKind == 0) {
         return new ChestContainer(containerId, target, inventory, UUID.randomUUID());
      }

      return new GirlInventoryContainer(containerId, inventory, target instanceof Container c ? c : null, player, UUID.randomUUID());
   }

}
