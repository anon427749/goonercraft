package com.goonercraft.entity;

import com.goonercraft.Main;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.core.UUIDUtil;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.syncher.EntityDataSerializer;
import net.minecraft.world.entity.EntityType;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.capabilities.RegisterCapabilitiesEvent;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.NeoForgeRegistries;

/// Common registration needed by the entity base classes. The lead calls [#portRegister] once from the mod constructor.
///
///   - [#OPTIONAL_UUID]: replacement for the removed 1.12 `DataSerializers.OPTIONAL_UNIQUE_ID` (synced `Optional<UUID>`).
///   - Item handler capability: old `hasCapability/getCapability(ITEM_HANDLER_CAPABILITY)` on [AbstractGirlNpcEntity] / [BeeEntityBase]
///     is now `Capabilities.Item.ENTITY` and `Capabilities.Item.ENTITY_AUTOMATION` (any side), returning their
///     `inventory` ([PortItemStackHandler] is a `ResourceHandler<ItemResource>`).
public final class PortEntitySetup {
   private static final DeferredRegister<EntityDataSerializer<?>> SERIALIZERS = com.goonercraft.compat.OldModId.track(DeferredRegister.create(NeoForgeRegistries.Keys.ENTITY_DATA_SERIALIZERS, Main.MODID));

   /// Synced `Optional<UUID>` (old `DataSerializers.OPTIONAL_UNIQUE_ID`, with `java.util.Optional` instead of Guava's).
   public static final EntityDataSerializer<Optional<UUID>> OPTIONAL_UUID = EntityDataSerializer.forValueType(ByteBufCodecs.optional(UUIDUtil.STREAM_CODEC));

   /// Synced `int[]` (a girl's marker paint, [BaseGirlEntity#PAINT]).
   public static final EntityDataSerializer<int[]> INT_ARRAY = EntityDataSerializer.forValueType(net.minecraft.network.codec.StreamCodec.of(
      (buf, value) -> {
         buf.writeVarInt(value.length);
         for (int v : value) {
            buf.writeInt(v);
         }
      },
      buf -> {
         int n = buf.readVarInt();
         if (n < 0 || n > com.goonercraft.paint.Paint.MAX_INTS) {
            throw new IllegalArgumentException("paint too long: " + n);
         }

         int[] value = new int[n];
         for (int i = 0; i < n; i++) {
            value[i] = buf.readInt();
         }

         return value;
      }));

   static {
      SERIALIZERS.register("optional_uuid", () -> OPTIONAL_UUID);
      SERIALIZERS.register("int_array", () -> INT_ARRAY);
   }

   private PortEntitySetup() {
   }

   public static void portRegister(IEventBus modBus) {
      SERIALIZERS.register(modBus);
      modBus.addListener(PortEntitySetup::portCapabilities);
   }

   private static PortItemStackHandler portInventory(Object entity) {
      if (entity instanceof com.goonercraft.entity.Companion mob) {
         return mob.inventory();
      }

      return entity instanceof BeeEntityBase mob ? mob.inventory : null;
   }

   @SuppressWarnings({"unchecked", "rawtypes"})
   private static void portCapabilities(RegisterCapabilitiesEvent event) {
      for (EntityType<?> type : BuiltInRegistries.ENTITY_TYPE) {
         if (!Main.MODID.equals(BuiltInRegistries.ENTITY_TYPE.getKey(type).getNamespace())) {
            continue;
         }

         event.registerEntity(Capabilities.Item.ENTITY, (EntityType)type, (entity, context) -> portInventory(entity));
         event.registerEntity(Capabilities.Item.ENTITY_AUTOMATION, (EntityType)type, (entity, context) -> portInventory(entity));
      }
   }
}
