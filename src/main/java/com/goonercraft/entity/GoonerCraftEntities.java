package com.goonercraft.entity;

import com.goonercraft.Main;
import com.goonercraft.PortRegistries;
import com.goonercraft.girl.GirlType;
import com.goonercraft.girl.GirlTypes;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Supplier;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.SpawnPlacementTypes;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.SpawnEggItem;
import net.minecraft.world.level.levelgen.Heightmap;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.entity.EntityAttributeCreationEvent;
import net.neoforged.neoforge.event.entity.RegisterSpawnPlacementsEvent;
import net.neoforged.neoforge.registries.DeferredHolder;

/**
 * <b>Role.</b> One-shot entity registration for the whole mod: every NPC,
 * egg/projectile and filler entity plus the natural spawn rules
 * (slimes in swamps, bees in forests, Manglelie in the Nether).
 * The girls come from the girl registry ({@link GirlTypes}: id, class,
 * category, egg colours, attributes, spawn placement); the id literals here
 * are the other entities (kobold_egg, custom_model, luna_hook,
 * energy_ball, self) and must never collide with a girl's.
 * <p>
 * <b>Pitfalls.</b> Registration order is irrelevant to Forge but the ids
 * must stay stable across versions (they are stored in the world/entities).
 * Spawn-able entities use a 50-block tracking range and egg colors.
 */
public class GoonerCraftEntities {
   // One holder per non-girl entity class, named after the class it creates. A girl's type: `GirlTypes.JENNY.get()`.
   public static DeferredHolder<EntityType<?>, EntityType<KoboldEggEntity>> KoboldEggEntity;
   public static DeferredHolder<EntityType<?>, EntityType<CustomModelEntity>> CustomModelEntity;
   public static DeferredHolder<EntityType<?>, EntityType<LunaHookEntity>> LunaHookEntity;
   public static DeferredHolder<EntityType<?>, EntityType<EnergyBallEntity>> EnergyBallEntity;
   /// The player's own body in solo actions (client-only instances, see [SelfEntity]).
   public static DeferredHolder<EntityType<?>, EntityType<SelfEntity>> SelfEntity;

   /// Living entity types whose attributes come from their class's static `createAttributes()`.
   private static final List<PortAttributes<?>> PORT_ATTRIBUTES = new ArrayList<>();
   /// Spawn eggs with the old 1.12 egg colours (their item models tint a shared egg texture with these).
   public static final List<PortEgg> PORT_EGGS = new ArrayList<>();

   public static void registerEntities() {
      for (GirlType<?> girl : GirlTypes.all()) {
         registerGirl(girl);
         if (girl == GirlTypes.KOBOLD) {   // its old place in the registration order
            KoboldEggEntity = registerEggEntity("kobold_egg", KoboldEggEntity::new, MobCategory.MISC, 4674237);
         }
      }

      CustomModelEntity = registerEggEntity("custom_model", CustomModelEntity::new, MobCategory.MISC, 6281823);
      LunaHookEntity = registerEggEntity("luna_hook", LunaHookEntity::new, MobCategory.MISC, 4768742);
      EnergyBallEntity = registerEggEntity("energy_ball", EnergyBallEntity::new, MobCategory.MISC, 2565153);
      SelfEntity = registerEntity("self", SelfEntity::new, 9100050);

      // Fully qualified: inside this class the simple names refer to the holder fields above.
      for (GirlType<?> girl : GirlTypes.all()) {
         attributes(girl::get, girl.attributes());
         if (girl == GirlTypes.KOBOLD) {
            attributes(() -> KoboldEggEntity.get(), com.goonercraft.entity.KoboldEggEntity::createAttributes);
         }
      }

      attributes(() -> CustomModelEntity.get(), com.goonercraft.entity.CustomModelEntity::createAttributes);
      attributes(() -> EnergyBallEntity.get(), com.goonercraft.entity.EnergyBallEntity::createAttributes);
      attributes(() -> SelfEntity.get(), com.goonercraft.entity.SelfEntity::createAttributes);
   }

   /// A girl type from the registry: her entity type (with a spawn egg when she has egg colours).
   private static <T extends BaseGirlEntity> void registerGirl(GirlType<T> girl) {
      girl.bind(girl.hasSpawnEgg()
         ? registerSpawnEntity(girl.id, girl.factory(), girl.category, girl.legacyId, girl.eggPrimary(), girl.eggSecondary())
         : registerEggEntity(girl.id, girl.factory(), girl.category, girl.legacyId));
   }

   // Natural spawns (old `EntityRegistry.addSpawn`) are data-driven now: `data/goonercraft/neoforge/biome_modifier/*.json`.

   public static void portAttach(IEventBus modBus) {
      modBus.addListener(GoonerCraftEntities::portAttributes);
      modBus.addListener(GoonerCraftEntities::portSpawnPlacements);
   }

   private static void portAttributes(EntityAttributeCreationEvent event) {
      for (PortAttributes<?> entry : PORT_ATTRIBUTES) {
         event.put(entry.type.get(), entry.builder.get().build());
      }
   }

   private static void portSpawnPlacements(RegisterSpawnPlacementsEvent event) {
      for (GirlType<?> girl : GirlTypes.all()) {
         if (girl.naturalSpawn) {
            event.register(girl.get(), SpawnPlacementTypes.ON_GROUND, Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, Mob::checkMobSpawnRules,
               RegisterSpawnPlacementsEvent.Operation.REPLACE);
         }
      }

   }

   @SuppressWarnings({"unchecked", "rawtypes"})
   private static void attributes(Supplier<? extends EntityType<? extends LivingEntity>> type, Supplier<AttributeSupplier.Builder> builder) {
      PORT_ATTRIBUTES.add(new PortAttributes(type, builder));
   }

   // 1.12 registerModEntity(name, class, id, mod, 100 blocks, every tick, no velocity updates)
   private static <T extends Entity> DeferredHolder<EntityType<?>, EntityType<T>> registerEntity(String name, EntityType.EntityFactory<T> factory, int id) {
      return PortRegistries.ENTITY_TYPES.registerEntityType(portName(name), factory, MobCategory.MISC,
         b -> b.sized(0.6F, 1.8F).clientTrackingRange(7).updateInterval(1).setShouldReceiveVelocityUpdates(false));
   }

   // 1.12 registerModEntity(name, class, id, mod, 50 blocks, every tick, velocity updates) + spawn egg colours
   private static <T extends Mob> DeferredHolder<EntityType<?>, EntityType<T>> registerSpawnEntity(
      String name, EntityType.EntityFactory<T> factory, MobCategory category, int id, int eggColor1, int eggColor2
   ) {
      DeferredHolder<EntityType<?>, EntityType<T>> holder = registerEggEntity(name, factory, category, id);
      String egg = portName(name) + "_spawn_egg";
      PortRegistries.ITEMS.registerItem(egg, p -> new PortSpawnEggItem(p.spawnEgg(holder.get())));
      PORT_EGGS.add(new PortEgg(egg, eggColor1, eggColor2));
      return holder;
   }

   // 1.12 registerModEntity(name, class, id, mod, 50 blocks, every tick, velocity updates)
   private static <T extends Entity> DeferredHolder<EntityType<?>, EntityType<T>> registerEggEntity(String name, EntityType.EntityFactory<T> factory, MobCategory category, int id) {
      return PortRegistries.ENTITY_TYPES.registerEntityType(portName(name), factory, category,
         b -> b.sized(0.6F, 1.8F).clientTrackingRange(4).updateInterval(1).setShouldReceiveVelocityUpdates(true));
   }

   /// 1.12 lower-cased registry names automatically; 26.3 rejects upper case.
   private static String portName(String name) {
      return name.toLowerCase(Locale.ROOT);
   }

   private record PortAttributes<T extends LivingEntity>(Supplier<EntityType<T>> type, Supplier<AttributeSupplier.Builder> builder) {
   }

   public record PortEgg(String itemName, int primaryColour, int secondaryColour) {
   }

   /// Spawn egg named "<entity name> Spawn Egg" like 1.12 did, instead of one lang entry per egg.
   public static class PortSpawnEggItem extends SpawnEggItem {
      public PortSpawnEggItem(Properties properties) {
         super(properties);
      }

      @Override
      public Component getName(ItemStack stack) {
         EntityType<?> type = SpawnEggItem.getType(stack);
         return type == null ? super.getName(stack) : Component.translatable("item." + Main.MODID + ".port_spawn_egg", type.getDescription());
      }
   }
}
