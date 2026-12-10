package com.goonercraft.client.self;

import com.goonercraft.Main;
import com.goonercraft.client.fluid.FluidDrops;
import com.goonercraft.entity.GoonerCraftEntities;
import com.goonercraft.entity.SelfEntity;
import com.goonercraft.networking.SelfShowPacket;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderPlayerEvent;

/// CLIENT: the other players' own bodies ([SelfActions] runs on each player's own client only): his dick out in normal
/// play, his solo with its strokes, sounds and cum, as his client shares them ([SelfShowPacket]). Each is a
/// [SelfEntity] in his skin ([SelfEntity#skinOf]) that follows him; during a solo his vanilla body is hidden.
@EventBusSubscriber(modid = Main.MODID, value = Dist.CLIENT)
public final class RemoteSelves {
   /// By the player's entity id: his body here.
   static final Map<Integer, SelfEntity> BODIES = new HashMap<>();
   private static ClientLevel level;

   private RemoteSelves() {
   }

   /// From the server: what another player shows now, or something that just happened at his body.
   public static void on(SelfShowPacket packet) {
      Minecraft mc = Minecraft.getInstance();
      if (mc.level == null || mc.player == null || packet.player == mc.player.getId()) {
         return;
      }

      reset(mc.level);
      if (packet.kind == SelfShowPacket.STATE) {
         state(mc, packet);
         return;
      }

      SelfEntity body = BODIES.get(packet.player);
      Entity entity = mc.level.getEntity(packet.player);
      if (body == null || !(entity instanceof Player player)) {
         return;
      }

      switch (packet.what) {
         case SelfShowPacket.SPURT -> FluidDrops.spurt(SelfActions.tipOf(body), new Vec3(packet.a, packet.b, packet.c), packet.d,
            (int)Math.round(14 * packet.e + 8), FluidDrops.REF_VOLUME * 8.0 * packet.e, body);
         case SelfShowPacket.DRIBBLE -> SelfActions.dribble(body, packet.e);
         case SelfShowPacket.PRECUM -> FluidDrops.emit(SelfActions.tipOf(body), new Vec3(0.0, -0.004, 0.0), FluidDrops.REF_VOLUME * packet.e, body, 6);
         case SelfShowPacket.SOUND -> {
            if (!packet.text.isEmpty() && packet.text.length() < 64) {
               mc.level.playLocalSound(player.getX(), player.getY() + 0.8, player.getZ(),
                  net.minecraft.sounds.SoundEvent.createVariableRangeEvent(net.minecraft.resources.Identifier.fromNamespaceAndPath("goonercraft", packet.text)),
                  net.minecraft.sounds.SoundSource.PLAYERS, packet.d, packet.e, false);
            }
         }
         default -> {
         }
      }
   }

   private static void state(Minecraft mc, SelfShowPacket packet) {
      SelfEntity body = BODIES.get(packet.player);
      if (packet.what == SelfShowPacket.NONE) {
         remove(mc.level, packet.player);
         return;
      }

      if (!(mc.level.getEntity(packet.player) instanceof Player player)) {
         return;   // not here (yet): the server sends it again when he comes near
      }

      if (body == null || body.isRemoved() || body.level() != mc.level) {
         body = new SelfEntity(GoonerCraftEntities.SelfEntity.get(), mc.level);
         body.setId(-3000 - packet.player);
         body.skinOf = player.getUUID();
         SelfActions.follow(body, player);
         mc.level.addEntity(body);
         BODIES.put(packet.player, body);
      }

      body.dickOnly = packet.what == SelfShowPacket.DICK;
      body.pose = packet.pose();
      body.setCondom(packet.condom);
      body.setCondomLook(packet.look());
   }

   private static void remove(ClientLevel level, int player) {
      SelfEntity body = BODIES.remove(player);
      if (body != null && level != null) {
         level.removeEntity(body.getId(), Entity.RemovalReason.DISCARDED);
      }
   }

   /// A new level (another world, another dimension): the bodies of the old one are gone.
   private static void reset(ClientLevel now) {
      if (level != now) {
         BODIES.clear();
         level = now;
      }
   }

   /// Every tick: each body where its player is (lowered when he sneaks, hidden where his hips are elsewhere).
   @SubscribeEvent
   public static void onClientTick(ClientTickEvent.Post event) {
      Minecraft mc = Minecraft.getInstance();
      if (mc.level == null) {
         BODIES.clear();
         level = null;
         return;
      }

      reset(mc.level);
      for (Iterator<Map.Entry<Integer, SelfEntity>> it = BODIES.entrySet().iterator(); it.hasNext(); ) {
         Map.Entry<Integer, SelfEntity> entry = it.next();
         SelfEntity body = entry.getValue();
         if (!(mc.level.getEntity(entry.getKey()) instanceof Player player) || player.isRemoved()) {
            mc.level.removeEntity(body.getId(), Entity.RemovalReason.DISCARDED);
            it.remove();
            continue;
         }

         SelfActions.follow(body, player);
         if (body.dickOnly && player.isCrouching()) {
            body.setPos(body.getX(), body.getY() - 0.2, body.getZ());
            body.yo -= 0.2;
            body.yOld -= 0.2;
         }

         body.visible = !player.isSwimming() && !player.isFallFlying() && !player.isSleeping() && !player.isPassenger()
            && !player.isInvisible() && !player.isSpectator();
      }
   }

   /// During his solo his vanilla body is hidden: his body here shows him.
   @SubscribeEvent
   public static void onRenderPlayer(RenderPlayerEvent.Pre<?> event) {
      SelfEntity body = BODIES.get(event.getRenderState().id);
      if (body != null && !body.dickOnly && body.visible) {
         event.setCanceled(true);
      }
   }
}
