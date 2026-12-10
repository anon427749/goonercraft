package com.goonercraft.client.item;

import com.goonercraft.Main;
import com.goonercraft.entity.BaseGirlEntity;
import com.goonercraft.entity.LunaEntity;
import com.mojang.serialization.MapCodec;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.item.properties.conditional.ConditionalItemModelProperty;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.EntityHitResult;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.RegisterConditionalItemModelPropertyEvent;
import org.jspecify.annotations.Nullable;

/// Client-only parts of [LunaRodItem] and [NpcEditorWandItem]: the item model properties that replace their 1.12 model
/// switches (use them as `"property": "goonercraft:port_rod_cast"` / `"goonercraft:port_editor_target"` in a
/// `minecraft:condition` item model), and the editor screen call.
public final class PortItemsClient {
   private PortItemsClient() {
   }

   public static void portRegister(IEventBus modBus) {
      modBus.addListener(PortItemsClient::registerProperties);
   }

   static void registerProperties(RegisterConditionalItemModelPropertyEvent event) {
      event.register(Identifier.fromNamespaceAndPath(Main.MODID, "port_rod_cast"), PortRodCast.MAP_CODEC);
      event.register(Identifier.fromNamespaceAndPath(Main.MODID, "port_editor_target"), PortEditorTarget.MAP_CODEC);
   }

   /// Old `NpcEditorWandItem.applyEditor`: held in a hand and the crosshair entity is editable.
   public static boolean editorTarget(Entity entity, ItemStack stack) {
      if (entity instanceof Player player) {
         if (stack != player.getMainHandItem() && stack != player.getOffhandItem()) {
            return false;
         }

         return Minecraft.getInstance().hitResult instanceof EntityHitResult hit && BaseGirlEntity.isValidGirl(hit.getEntity());
      }

      return false;
   }

   static void showEditor(String name) {
      com.goonercraft.client.reskin.ReskinBrowserScreen.show(Minecraft.getInstance(), name);
   }

   /// The girl wand on a girl: her skin picker with every installed pack that fits her.
   public static void wandPicker(com.goonercraft.entity.BaseGirlEntity girl) {
      com.goonercraft.client.gui.SkinPickerScreen.openAll(girl, Minecraft.getInstance().player);
   }


   /// Old 1.12 property "cast" of [LunaRodItem].
   public record PortRodCast() implements ConditionalItemModelProperty {
      public static final MapCodec<PortRodCast> MAP_CODEC = MapCodec.unit(new PortRodCast());

      @Override
      public boolean get(ItemStack itemStack, @Nullable ClientLevel level, @Nullable LivingEntity owner, int seed, ItemDisplayContext displayContext) {
         if (owner == null) {
            return false;
         } else if (!(owner instanceof LunaEntity)) {
            return false;
         } else {
            return owner.getEntityData().get(LunaEntity.IS_ROD_CAST);
         }
      }

      @Override
      public MapCodec<PortRodCast> type() {
         return MAP_CODEC;
      }
   }

   /// Old item damage 1 of [NpcEditorWandItem].
   public record PortEditorTarget() implements ConditionalItemModelProperty {
      public static final MapCodec<PortEditorTarget> MAP_CODEC = MapCodec.unit(new PortEditorTarget());

      @Override
      public boolean get(ItemStack itemStack, @Nullable ClientLevel level, @Nullable LivingEntity owner, int seed, ItemDisplayContext displayContext) {
         return owner != null && editorTarget(owner, itemStack);
      }

      @Override
      public MapCodec<PortEditorTarget> type() {
         return MAP_CODEC;
      }
   }
}
