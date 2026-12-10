package com.goonercraft.item;

import com.geckolib.animatable.GeoItem;
import com.geckolib.animatable.client.GeoRenderProvider;
import com.geckolib.animatable.instance.AnimatableInstanceCache;
import com.geckolib.animatable.manager.AnimatableManager;
import com.geckolib.renderer.GeoItemRenderer;
import com.geckolib.util.GeckoLibUtil;
import com.goonercraft.PortRegistries;
import com.goonercraft.compat.PortNetItemMeta;
import com.goonercraft.entity.EyeAndKoboldColor;
import com.goonercraft.entity.KoboldEggEntity;
import java.util.Locale;
import java.util.UUID;
import java.util.function.Consumer;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent.RightClickBlock;

/// 1.12 → 26.3: the metadata variant is [PortNetItemMeta] (custom data), the `"tribeID"` string of the old stack NBT is
/// read from the custom data too. The TEISR is the GeckoLib 5 render provider ([KoboldEggItemRenderer]); item model definition
/// `items/kobold_egg_item.json` (1.12 mesh definition "kobold_egg_item" for every variant).
/**
 * <b>Role.</b> Kobold egg — placing it spawns a {@link KoboldEggEntity} colored
 * by the item's metadata (wool color); a {@code tribeID} NBT tag (written by
 * {@link SendEggPacket}) binds the hatched kobold to that tribe.
 */
public class KoboldEggItem extends Item implements GeoItem {
   private final AnimatableInstanceCache animationFactory = GeckoLibUtil.createInstanceCache(this);
   public static KoboldEggItem KOBOLD_EGG_ITEM;

   public KoboldEggItem(Item.Properties properties) {
      // old setMaxStackSize(1)
      super(properties.stacksTo(1));
   }

   public static void register() {
      // 1.12 translation key "kobold_egg_item" (26.3: item.goonercraft.<name>); 1.12 put it in no creative tab
      PortRegistries.ITEMS.registerItem("kobold_egg_item".toLowerCase(Locale.ROOT), p -> KOBOLD_EGG_ITEM = new KoboldEggItem(p));
      // old MinecraftForge.EVENT_BUS.register(KoboldEggItem.class) (static onRightClickBlock)
      NeoForge.EVENT_BUS.addListener(RightClickBlock.class, KoboldEggItem::onRightClickBlock);
   }

   @Override
   public void registerControllers(AnimatableManager.ControllerRegistrar animationData) {
   }

   @Override
   public AnimatableInstanceCache getAnimatableInstanceCache() {
      return this.animationFactory;
   }

   /// Old `getFactory()`.
   public AnimatableInstanceCache getFactory() {
      return this.animationFactory;
   }

   /// Old `setTileEntityItemStackRenderer(new KoboldEggItemRenderer())`.
   @Override
   public void createGeoRenderer(Consumer<GeoRenderProvider> consumer) {
      consumer.accept(com.goonercraft.client.item.ItemRenderProviders.koboldEgg());
   }

   public static void onRightClickBlock(RightClickBlock event) {
      Level world = event.getLevel();
      ItemStack stack = event.getItemStack();
      Vec3 hitVec = event.getHitVec().getLocation();
      if (!world.isClientSide()) {
         if (stack.getItem() == KOBOLD_EGG_ITEM) {
            KoboldEggEntity egg = new KoboldEggEntity(world);
            egg.setPos(hitVec.x, hitVec.y, hitVec.z);
            egg.getEntityData().set(KoboldEggEntity.EGG_COLOR, EyeAndKoboldColor.getColorByWoolId(PortNetItemMeta.get(stack)).toString());
            CustomData tag = stack.get(DataComponents.CUSTOM_DATA);
            if (tag != null) {
               String tribeIdString = tag.copyTag().getStringOr("tribeID", "");
               if (!"".equals(tribeIdString)) {
                  egg.tribeId = UUID.fromString(tribeIdString);
               }
            }

            world.addFreshEntity(egg);
            stack.shrink(1);
         }
      }
   }
}
