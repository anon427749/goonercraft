package com.goonercraft.item;

import com.goonercraft.client.item.PortItemsClient;
import com.goonercraft.PortRegistries;
import com.goonercraft.entity.BaseGirlEntity;
import com.goonercraft.util.ServerWhitelistManager;
import com.goonercraft.util.ThreadNames;
import java.util.Locale;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModLoadingContext;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.event.entity.player.AttackEntityEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent.EntityInteract;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent.LeftClickBlock;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent.LeftClickEmpty;

/// 1.12 switched the model ("npc_editor_wand" / "npc_editor_wand_active") by setting the item damage to 0 / 1 every client tick; 26.3
/// items without durability cannot hold damage, so the same test is the client item model property
/// `goonercraft:port_editor_target` ([PortItemsClient], see [#applyEditor]).
/// The girl wand, a creative tool: right click a girl and pick any installed skin pack that fits her (her skin picker,
/// every pack, free; "Default" takes it off again). Hitting a girl copies her model code and part ids to the clipboard
/// (`code$parts`), so does a left click into the air in your own girl form.
public class NpcEditorWandItem extends Item {
   public static NpcEditorWandItem EDITOR_WAND;

   public NpcEditorWandItem(Item.Properties properties) {
      super(properties.stacksTo(1));
   }

   /// Was the client half of `onUpdate`: 1 when the stack is held and the crosshair is on an editable entity, else 0.
   /// Client only.
   int applyEditor(Entity entity, ItemStack stack) {
      return PortItemsClient.editorTarget(entity, stack) ? 1 : 0;
   }

   @SubscribeEvent
   public void onEntityInteract(EntityInteract event) {
      Entity target = event.getTarget();
      if (target instanceof BaseGirlEntity) {
         if (BaseGirlEntity.isValidGirl(target)) {
            Player player = event.getEntity();
            if (player != null) {
               ItemStack stack = player.getMainHandItem();
               if (stack.getItem() != EDITOR_WAND) {
                  stack = player.getOffhandItem();
               }

               if (stack.getItem() == EDITOR_WAND) {
                  event.setCanceled(true);
                  // once per click: the event comes for both hands
                  if (event.getHand() != net.minecraft.world.InteractionHand.MAIN_HAND && player.getMainHandItem().getItem() == EDITOR_WAND) {
                     return;
                  }

                  if (!creatorAllowed(player)) {
                     return;
                  }

                  // Wand -> girl: her skin picker with every skin pack installed that fits her, free, whoever she
                  // belongs to (SetGirlSkinPacket lets a creative player holding the wand set any of them)
                  if (event.getLevel().isClientSide()) {
                     PortItemsClient.wandPicker((BaseGirlEntity)target);
                  }
               }
            }
         }
      }
   }

   @SubscribeEvent
   public void onAttackEntity(AttackEntityEvent event) {
      Entity target = event.getTarget();
      if (target != null) {
         if (target instanceof BaseGirlEntity) {
            Player player = event.getEntity();
            if (player != null) {
               ItemStack stack = player.getMainHandItem();
               if (stack.getItem() != EDITOR_WAND) {
                  stack = player.getOffhandItem();
               }

               if (stack.getItem() == EDITOR_WAND) {
                  event.setCanceled(true);
                  if (player.level().isClientSide() && creatorAllowed(player)) {
                     BaseGirlEntity girl = (BaseGirlEntity)target;
                     String code = girl.getCustomModelCode();
                     String parts = BaseGirlEntity.encodePartIdList(BaseGirlEntity.getAllPartIdsForGirl(girl.getGirlId()));
                     player.sendSystemMessage(
                        Component.literal(String.format("%s's model-code: %s%s$%s", girl.getDisplayNameText(), ChatFormatting.YELLOW, code, parts))
                     );
                     player.sendSystemMessage(Component.literal(ChatFormatting.ITALIC + "copied to clipboard"));
                     ThreadNames.copyToClipboard(String.format("%s$%s", code, parts));
                  }
               }
            }
         }
      }
   }

   @SubscribeEvent
   public void onLeftClickBlock(LeftClickBlock event) {
      if (this.canEdit(event.getEntity(), event.getLevel())) {
         event.setCanceled(true);
      }
   }

   @SubscribeEvent
   public void onLeftClickEmpty(LeftClickEmpty event) {
      this.canEdit(event.getEntity(), event.getLevel());
   }

   boolean canEdit(Player player, Level world) {
      if (player == null) {
         return false;
      }

      ItemStack stack = player.getMainHandItem();
      if (stack.getItem() != EDITOR_WAND) {
         stack = player.getOffhandItem();
      }

      if (stack.getItem() != EDITOR_WAND) {
         return false;
      } else if (!world.isClientSide()) {
         return true;
      } else {
         player.sendOverlayMessage(Component.literal("you gotta turn into the girl, you want to copy the model-code off"));
         return true;
      }
   }

   /// The wand is a creator tool (pack makers, server admins): it only works in creative mode. In survival a girl's
   /// look is changed with the skins menu of a bonded girl, so the wand doesn't undercut the villager skin shop.
   static boolean creatorAllowed(Player player) {
      if (player.isCreative()) {
         return true;
      }

      if (player.level().isClientSide()) {
         player.sendOverlayMessage(Component.translatable("goonercraft.wand.creative_only"));
      }

      return false;
   }

   public static void register() {
      // 1.12 translation key "npc_editor_wand" (26.3: item.goonercraft.<name>)
      PortRegistries.ITEMS.registerItem("npc_editor_wand".toLowerCase(Locale.ROOT), p -> EDITOR_WAND = new NpcEditorWandItem(p));
      ModLoadingContext.get().getActiveContainer().getEventBus().addListener((BuildCreativeModeTabContentsEvent event) -> {
         if (event.getTabKey() == CreativeModeTabs.OP_BLOCKS) {
            event.accept(EDITOR_WAND);
         }
      });
   }

}
