package com.goonercraft.compat;

import java.util.EnumSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.function.Supplier;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

/// Drop-in replacement for Forge 1.12's `SimpleNetworkWrapper` on top of NeoForge payloads.
///
/// Usage stays the same as 1.12: `registerMessage(Handler.class, Msg.class, id, Side.X)` (call it from the mod
/// constructor), then `sendToServer` / `sendTo` / `sendToAll` / `sendToAllAround` / `sendToAllTracking` /
/// `sendToDimension`. Each message class becomes one payload type `<modid>:<class name lowercased>`.
public final class SimpleNetworkWrapper {
   private final String namespace;
   private final Map<Class<?>, Entry<?>> entries = new LinkedHashMap<>();
   private final Map<Class<?>, CustomPacketPayload.Type<Payload>> types = new IdentityHashMap<>();

   public SimpleNetworkWrapper(String namespace, IEventBus modBus) {
      this.namespace = namespace;
      modBus.addListener(this::onRegisterPayloads);
   }

   public <REQ extends IMessage, REPLY extends IMessage> void registerMessage(
      Class<? extends IMessageHandler<REQ, REPLY>> handlerClass, Class<REQ> messageClass, int discriminator, Side side
   ) {
      @SuppressWarnings("unchecked")
      Entry<REQ> entry = (Entry<REQ>)this.entries.computeIfAbsent(messageClass, c -> new Entry<>(messageClass));
      IMessageHandler<REQ, REPLY> handler = newInstance(handlerClass);
      if (side == Side.CLIENT) {
         entry.clientHandler = handler;
      } else {
         entry.serverHandler = handler;
      }
      entry.sides.add(side);
   }

   private void onRegisterPayloads(RegisterPayloadHandlersEvent event) {
      PayloadRegistrar registrar = event.registrar("1");
      for (Entry<?> entry : this.entries.values()) {
         this.register(registrar, entry);
      }
   }

   private <T extends IMessage> void register(PayloadRegistrar registrar, Entry<T> entry) {
      String path = entry.messageClass.getName().substring(entry.messageClass.getName().lastIndexOf('.') + 1)
         .replace('$', '_').toLowerCase(Locale.ROOT);
      CustomPacketPayload.Type<Payload> type = new CustomPacketPayload.Type<>(Identifier.fromNamespaceAndPath(this.namespace, path));
      this.types.put(entry.messageClass, type);
      Supplier<T> factory = () -> newInstance(entry.messageClass);
      StreamCodec<RegistryFriendlyByteBuf, Payload> codec = StreamCodec.of(
         (buf, payload) -> payload.message.toBytes(buf),
         buf -> {
            T message = factory.get();
            message.fromBytes(buf);
            return new Payload(type, message);
         }
      );
      boolean toClient = entry.sides.contains(Side.CLIENT);
      boolean toServer = entry.sides.contains(Side.SERVER);
      if (toClient && toServer) {
         registrar.playBidirectional(type, codec, (p, ctx) -> this.handle(entry.serverHandler, p, ctx), (p, ctx) -> this.handle(entry.clientHandler, p, ctx));
      } else if (toClient) {
         registrar.playToClient(type, codec, (p, ctx) -> this.handle(entry.clientHandler, p, ctx));
      } else {
         registrar.playToServer(type, codec, (p, ctx) -> this.handle(entry.serverHandler, p, ctx));
      }
   }

   @SuppressWarnings({"unchecked", "rawtypes"})
   private void handle(IMessageHandler handler, Payload payload, IPayloadContext ctx) {
      IMessage reply = handler.onMessage(payload.message, new MessageContext(ctx));
      if (reply != null) {
         ctx.reply(this.wrap(reply));
      }
   }

   private Payload wrap(IMessage message) {
      CustomPacketPayload.Type<Payload> type = this.types.get(message.getClass());
      if (type == null) {
         throw new IllegalStateException("Unregistered message " + message.getClass().getName());
      }
      return new Payload(type, message);
   }

   public void sendToServer(IMessage message) {
      com.goonercraft.client.network.ClientPayloads.sendToServer(this.wrap(message));
   }

   public void sendTo(IMessage message, ServerPlayer player) {
      PacketDistributor.sendToPlayer(player, this.wrap(message));
   }

   public void sendToAll(IMessage message) {
      PacketDistributor.sendToAllPlayers(this.wrap(message));
   }

   public void sendToAllAround(IMessage message, TargetPoint point) {
      ServerLevel level = this.level(point);
      if (level != null) {
         PacketDistributor.sendToPlayersNear(level, null, point.x, point.y, point.z, point.range, this.wrap(message));
      }
   }

   /// 1.12 semantics: everyone tracking the entity (the entity itself, if a player, is not included).
   public void sendToAllTracking(IMessage message, Entity entity) {
      PacketDistributor.sendToPlayersTrackingEntity(entity, this.wrap(message));
   }

   /// 1.12 semantics for the TargetPoint overload: players near the point.
   public void sendToAllTracking(IMessage message, TargetPoint point) {
      this.sendToAllAround(message, point);
   }

   public void sendToDimension(IMessage message, int dimensionId) {
      ServerLevel level = PortSide.level(dimensionId);
      if (level != null) {
         PacketDistributor.sendToPlayersInDimension(level, this.wrap(message));
      }
   }

   private ServerLevel level(TargetPoint point) {
      MinecraftServer server = PortSide.server();
      return server == null ? null : server.getLevel(point.dimension);
   }

   private static <T> T newInstance(Class<T> cls) {
      try {
         var ctor = cls.getDeclaredConstructor();
         ctor.setAccessible(true);
         return ctor.newInstance();
      } catch (ReflectiveOperationException e) {
         throw new IllegalStateException("Needs a no-arg constructor: " + cls.getName(), e);
      }
   }

   private static final class Entry<T extends IMessage> {
      final Class<T> messageClass;
      final EnumSet<Side> sides = EnumSet.noneOf(Side.class);
      IMessageHandler<T, ?> clientHandler;
      IMessageHandler<T, ?> serverHandler;

      Entry(Class<T> messageClass) {
         this.messageClass = messageClass;
      }
   }

   /// One payload class carries every message; its `type` differs per message class.
   public record Payload(CustomPacketPayload.Type<Payload> type, IMessage message) implements CustomPacketPayload {
   }
}
