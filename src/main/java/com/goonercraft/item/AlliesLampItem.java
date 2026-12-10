package com.goonercraft.item;

import com.goonercraft.client.item.AlliesLampClient;
import com.geckolib.animatable.GeoAnimatable;
import com.geckolib.animatable.GeoItem;
import com.geckolib.animatable.client.GeoRenderProvider;
import com.geckolib.animatable.instance.AnimatableInstanceCache;
import com.geckolib.animatable.manager.AnimatableManager;
import com.geckolib.animation.RawAnimation;
import com.geckolib.animation.object.LoopType;
import com.geckolib.animation.object.PlayState;
import com.geckolib.renderer.GeoItemRenderer;
import com.geckolib.util.GeckoLibUtil;
import com.goonercraft.Main;
import com.goonercraft.PortRegistries;
import com.goonercraft.entity.anim.PortAnimationEvent;
import com.goonercraft.entity.anim.GirlAnimationController;
import com.goonercraft.entity.Action;
import com.goonercraft.entity.BaseGirlEntity;
import com.goonercraft.entity.AllieEntity;
import com.goonercraft.util.VectorMath;
import com.goonercraft.util.WorldUtils;
import com.goonercraft.util.RotationHelper;
import com.goonercraft.client.util.HandlePlayerMovement;
import java.util.ConcurrentModificationException;
import java.util.HashSet;
import java.util.Locale;
import java.util.function.Consumer;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.TooltipDisplay;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.storage.loot.BuiltInLootTables;
import net.minecraft.world.level.storage.loot.LootPool;
import net.minecraft.world.level.storage.loot.LootTable;
import net.minecraft.world.level.storage.loot.entries.EmptyLootItem;
import net.minecraft.world.level.storage.loot.entries.LootItem;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModLoadingContext;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.event.LootTableLoadEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent.PlayerLoggedOutEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent.RightClickItem;

/// 1.12 → 26.3:
///   - stack NBT → custom data (`"goonercraftUses"` = uses, see [#USES_KEY]; the "user" UUID written by `PlayerIds` is stored with
///     `CustomData.update` + `UUIDUtil.CODEC` and never read here);
///   - `onUpdate` keeps its shape: the server half runs from `inventoryTick`, the client half (1.12 also ticked the
///     local player's inventory) from [PortGeoItemsClient];
///   - the 1.12 TEISR is the GeckoLib 5 render provider ([AlliesLampRenderer]); item model definition `items/allies_lamp.json`;
///   - the instance listeners (registered by `ForgeEventHandler`) keep the loot table hook; the client-only HUD hook is in
///     [AlliesLampClient].
/**
 * <b>Role.</b> The Allies lamp — summons an {@link AllieEntity} over a
 * 95-tick rub animation (3 wishes per stack, tracked in {@code goonercraftUses} NBT).
 * <p>
 * <b>Flow.</b> Right-click starts {@code goonercraftAllieInUse} on the player's
 * entity data; {@link #onUpdate} advances the tick counter (client shows the
 * rub animation + ramping particles, server spawns the Allie at the lamp offset
 * at tick 95). {@code AlliesLampItem.Events} handles the right-click start (blocked
 * while an Allie holds the same lamp instance) and resets the
 * flag on logout. The lamp is also injected into dungeon/mineshaft loot tables.
 * <p>
 * <b>Pitfall.</b> The {@code goonercraftAllieInUse} flag lives on the *player's*
 * entity data and gates the first-person hand render
 * ({@link AlliesLampItem#onPre}) — it must be reset on logout or the player's
 * hand stays hidden after a disconnect.
 */
public class AlliesLampItem extends Item implements GeoItem {
   static final String ALLIE_IN_USE_KEY = "goonercraftAllieInUse";
   static final String ALLIE_IN_USE_TICKS_KEY = "goonercraftAllieInUseTicks";
   public static final String USES_KEY = "goonercraftUses";
   public static final String ALLIE_ID_KEY = "goonercraftAllieID";
   static final Integer SUMMON_TICK = 95;
   static final Integer PARTICLE_START_TICK = 50;
   public static final int PARTICLE_COUNT = 150;
   public static final float PARTICLE_SPREAD = 0.75F;
   /// Weight of the empty entry of the extra loot pool, see [#onLootTableLoad].
   static final int PORT_LOOT_EMPTY_WEIGHT = 95;
   public static AlliesLampItem ALLIES_LAMP;
   private final AnimatableInstanceCache animationFactory = GeckoLibUtil.createInstanceCache(this);
   GirlAnimationController<AlliesLampItem> controller;

   public AlliesLampItem(Item.Properties properties) {
      // old setMaxStackSize(1)
      super(properties.stacksTo(1));
   }

   public static void register() {
      // 1.12 translation key "allies_lamp" (26.3: item.goonercraft.<name>)
      PortRegistries.ITEMS.registerItem("allies_lamp".toLowerCase(Locale.ROOT), p -> ALLIES_LAMP = new AlliesLampItem(p));
      // old setCreativeTab(CreativeTabs.MISC)
      ModLoadingContext.get().getActiveContainer().getEventBus().addListener((BuildCreativeModeTabContentsEvent event) -> {
         if (event.getTabKey() == CreativeModeTabs.INGREDIENTS) {
            event.accept(ALLIES_LAMP);
         }
      });
   }

   /// Old `setTileEntityItemStackRenderer(new AlliesLampRenderer())` (1.12 model "allies_lamp").
   @Override
   public void createGeoRenderer(Consumer<GeoRenderProvider> consumer) {
      consumer.accept(com.goonercraft.client.item.ItemRenderProviders.alliesLamp());
   }

   /// Old LootTableLoadEvent hook: 1.12 added the item (weight 5) to the main pool of four chest tables. 26.3 pools are
   /// immutable, so when that pool exists a separate pool with the same rolls is added, holding the item (weight 5)
   /// and an empty entry ([#PORT_LOOT_EMPTY_WEIGHT]), which approximates the old chance.
   @SubscribeEvent
   public void onLootTableLoad(LootTableLoadEvent event) {
      // STORY.md: her lamp is only in desert temples now (so he has to find a desert), in about every second chest
      // there, so one temple almost always has it
      if (event.getKey().equals(BuiltInLootTables.DESERT_PYRAMID) && event.getTable().getPool("port_" + "goonercraft:allies_lamp") == null) {
         event.getTable()
            .addPool(
               LootPool.lootPool()
                  .name("port_" + "goonercraft:allies_lamp")
                  .setRolls(net.minecraft.core.Holder.direct(new net.minecraft.world.level.storage.loot.providers.number.ints.ConstantValue(1)))
                  .add(LootItem.lootTableItem(ALLIES_LAMP).setWeight(1).setQuality(0))
                  .add(EmptyLootItem.emptyItem().setWeight(1))
                  .build()
            );
      }
   }

   @Override
   public void registerControllers(AnimatableManager.ControllerRegistrar data) {
      this.controller = new GirlAnimationController<>(this, "controller", 2.0F, this::animationPredicate);
      data.add(this.controller);
   }

   @Override
   public AnimatableInstanceCache getAnimatableInstanceCache() {
      return this.animationFactory;
   }

   /// Wishes used so far (rich or one of her scenes). Rubbing the lamp and talking to her are free.
   public static final String WISHES_KEY = "goonercraftWishes";

   public static int wishesLeft(CompoundTag tag) {
      return Math.max(0, 3 - tag.getIntOr(com.goonercraft.compat.OldModId.key(tag, WISHES_KEY), 0));   // key: lamps from before the rename (sexmodWishes)
   }

   @Override
   public void appendHoverText(ItemStack stack, Item.TooltipContext context, TooltipDisplay display, Consumer<Component> tooltip, TooltipFlag flag) {
      CustomData tag = stack.get(DataComponents.CUSTOM_DATA);
      if (tag != null) {
         switch (wishesLeft(tag.copyTag())) {
            case 0:
               tooltip.accept(Component.literal("no wishes left, but she still comes to talk"));
               break;
            case 1:
               tooltip.accept(Component.literal("1 wish left"));
               break;
            case 2:
               tooltip.accept(Component.literal("2 wishes left"));
         }
      }
   }

   /// Client only (runs during rendering).
   protected <segs extends GeoAnimatable> PlayState animationPredicate(PortAnimationEvent<segs> event) {
      boolean inUse = AlliesLampClient.portLocalInUse();
      if (!inUse) {
         event.getController().clearAnimationCache();
         return PlayState.STOP;
      } else {
         event.getController().setAnimation(RawAnimation.begin().then("animation.lamp.rub", LoopType.HOLD_ON_LAST_FRAME));
         return PlayState.CONTINUE;
      }
   }

   @Override
   public void inventoryTick(ItemStack stack, ServerLevel level, Entity owner, @Nullable EquipmentSlot slot) {
      this.onUpdate(stack, level, owner, -1, slot == EquipmentSlot.MAINHAND);
   }

   /// Old `onUpdate` (server: [#inventoryTick]; client: [PortGeoItemsClient] for the local player).
   public void onUpdate(ItemStack stack, Level world, Entity entity, int slot, boolean selected) {
      if (entity instanceof Player) {
         Player player = (Player)entity;
         CompoundTag entityData = entity.getPersistentData();
         if (stack.equals(player.getMainHandItem()) || stack.equals(player.getOffhandItem())) {
            boolean inUse = entityData.getBooleanOr("goonercraftAllieInUse", false);
            int ticks = entityData.getIntOr("goonercraftAllieInUseTicks", 0);
            if (inUse) {
               entityData.putInt("goonercraftAllieInUseTicks", ticks + 1);
               if (ticks > PARTICLE_START_TICK && ticks < SUMMON_TICK) {
                  double progress = (float)(ticks - PARTICLE_START_TICK) / (SUMMON_TICK - PARTICLE_START_TICK);
                  progress = RotationHelper.easeInOutQuad(progress);
                  // old player.eyeHeight (the standing eye height)
                  Vec3 offset = new Vec3(0.0, player.getEyeHeight(Pose.STANDING) * (1.0 - progress), 0.0);
                  WorldUtils.spawnParticles(world, ParticleTypes.ENCHANTED_HIT, this.getLampOffset(player).add(offset), (int)(progress * 150.0), progress * 0.75, progress);
               }

               if (ticks >= SUMMON_TICK) {
                  WorldUtils.spawnParticles(world, ParticleTypes.ENCHANTED_HIT, this.getLampOffset(player), 150, 0.75, 2.0);
                  entityData.putBoolean("goonercraftAllieInUse", false);
                  entityData.putInt("goonercraftAllieInUseTicks", 0);
                  if (world.isClientSide()) {
                     HandlePlayerMovement.setMovementLock(false);
                  } else {
                     // rubbing is free: it only calls her (the first rub plays her big entrance). Her 3 wishes are
                     // spent when one is granted (AllieEntity#spendWish), talking to her never costs one
                     CustomData.update(DataComponents.CUSTOM_DATA, stack, tag -> com.goonercraft.compat.OldModId.upgradeKeys(tag).putInt("goonercraftRubs", tag.getIntOr("goonercraftRubs", 0) + 1));
                     // the same Allie every time this lamp is rubbed: her bond, memories and talks belong to her UUID
                     ItemStack lamp = player.getMainHandItem();
                     java.util.UUID allieId = com.goonercraft.compat.OldModId.upgradeKeys(lamp.getOrDefault(net.minecraft.core.component.DataComponents.CUSTOM_DATA, net.minecraft.world.item.component.CustomData.EMPTY)
                        .copyTag()).read("goonercraftAllieId", net.minecraft.core.UUIDUtil.CODEC).orElse(null);   // upgradeKeys: lamps from before the rename
                     if (allieId == null) {
                        java.util.UUID fresh = java.util.UUID.randomUUID();
                        net.minecraft.world.item.component.CustomData.update(net.minecraft.core.component.DataComponents.CUSTOM_DATA, lamp,
                           tag -> tag.store("goonercraftAllieId", net.minecraft.core.UUIDUtil.CODEC, fresh));
                        allieId = fresh;
                     }

                     if (player.level() instanceof net.minecraft.server.level.ServerLevel server && server.getEntity(allieId) != null) {
                        server.getEntity(allieId).discard();   // an earlier summon still around
                     }

                     AllieEntity allie = new AllieEntity(player.level(), lamp.copy());
                     allie.setUUID(allieId);
                     allie.setInteractionPlayerUUID(player.getUUID());
                     Vec3 offset2 = this.getLampOffset(player);
                     allie.setPositionAndRotation(offset2.x, offset2.y, offset2.z, player.getYRot() + 180.0F, player.getXRot());
                     allie.setTargetPosition(allie.getPositionVector());
                     allie.setYawRotation(player.getYRot() + 180.0F);
                     allie.setAnchored(true);
                     allie.setNoGravity(true);
                     allie.noPhysics = true;
                     player.level().addFreshEntity(allie);
                     BlockPos pos = allie.getPosition().offset(0, -1, 0);
                     if (allie.level().getBlockState(pos).getBlock().equals(Blocks.SAND)) {
                        allie.setCurrentAction(Action.SUMMON_SAND);
                     } else {
                        allie.setCurrentAction(allie.hasLampItem() ? Action.SUMMON : Action.SUMMON_NORMAL);
                     }

                  }
               }
            }
         }
      }
   }

   Vec3 getLampOffset(Player player) {
      return player.position().add(VectorMath.rotateByYaw(new Vec3(0.0, 0.0, 2.0), player.yHeadRot));
   }

   /// Old `getFactory()`.
   public AnimatableInstanceCache getFactory() {
      return this.animationFactory;
   }

   public static class Events {
      @SubscribeEvent
      public void onPlayerLoggedOut(PlayerLoggedOutEvent event) {
         event.getEntity().getPersistentData().putBoolean("goonercraftAllieInUse", false);
      }

      @SubscribeEvent
      public void onRightClickItem(RightClickItem event) {
         Player player = event.getEntity();
         InteractionHand hand = event.getHand();
         ItemStack stack = player.getItemInHand(hand);
         // HandlePlayerMovement is client only; it is only reached on the client
         if (!player.level().isClientSide() || HandlePlayerMovement.isSneakingState()) {
            if (!player.level().isClientSide()) {
               try {
                  for (BaseGirlEntity girl : BaseGirlEntity.getGirlEntityList(player.level())) {
                     if (!girl.isDead() && girl instanceof AllieEntity) {
                        AllieEntity allie = (AllieEntity)girl;
                        ItemStack lampStack = allie.getDataManager().get(AllieEntity.LAMP_ITEM);
                        if (stack.equals(lampStack)) {
                           return;
                        }
                     }
                  }
               } catch (ConcurrentModificationException cme) {
               }
            }

            if (stack.getItem() == AlliesLampItem.ALLIES_LAMP) {
               {   // never used up: after her 3 wishes she still comes (only "make me rich" is gone)
                  CompoundTag entityData = player.getPersistentData();
                  boolean inUse = entityData.getBooleanOr("goonercraftAllieInUse", false);
                  if (!inUse) {
                     entityData.putBoolean("goonercraftAllieInUse", true);
                     entityData.putInt("goonercraftAllieInUseTicks", 0);
                  }
               }
            }
         }
      }
   }
}
