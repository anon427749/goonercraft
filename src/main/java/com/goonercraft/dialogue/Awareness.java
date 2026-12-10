package com.goonercraft.dialogue;

import com.goonercraft.entity.BaseGirlEntity;
import com.goonercraft.progress.Bond;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.npc.villager.Villager;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;

/// SERVER, game bus: what the girls notice of him and remember ([Dialogue#remember]) - their lines bring it up later
/// (`memory` conditions). The rest they see when he talks to them (his health, the weather, who else is around).
///
/// | memory | when |
/// |---|---|
/// | `villager_killed` | he killed a villager within 48 blocks of her |
/// | `hurt` | he hit her (also costs bond) |
/// | `scenes` | a service with her finished ([Bond#served]) |
/// | `birth` | she gave birth to his child |
///
/// It also gives the girls their ambient lines ([#onServerTick]).
public class Awareness {
   static final double SEES = 48.0;
   /// Ambient lines: she must be this close and see him; then a pause before she speaks again (per girl and player),
   /// and a pause between any two remarks he hears.
   static final double NEAR = 6.0;
   static final long GIRL_PAUSE_MS = 120_000L;
   static final long PLAYER_PAUSE_MS = 30_000L;
   private final java.util.Map<String, Long> lastBark = new java.util.HashMap<>();

   /// Every two seconds: a girl close to a player who can see him may say something ([Dialogue#bark]).
   @SubscribeEvent
   public void onServerTick(net.neoforged.neoforge.event.tick.ServerTickEvent.Post event) {
      Banter.tick(event.getServer());   // two girls near him talking to each other
      if (event.getServer().getTickCount() % 40 != 0) {
         return;
      }

      this.weather(event.getServer());

      long now = net.minecraft.util.Util.getMillis();
      for (ServerPlayer player : event.getServer().getPlayerList().getPlayers()) {
         if (now - this.lastBark.getOrDefault(player.getStringUUID(), 0L) < PLAYER_PAUSE_MS || player.isSpectator()) {
            continue;
         }

         for (BaseGirlEntity girl : player.level().getEntitiesOfClass(BaseGirlEntity.class, player.getBoundingBox().inflate(NEAR))) {
            String key = player.getStringUUID() + girl.getUUID();
            if (now - this.lastBark.getOrDefault(key, 0L) < GIRL_PAUSE_MS || girl.runningScene() != null || !girl.hasLineOfSight(player)) {
               continue;
            }

            this.lastBark.put(key, now);   // asked: she won't be asked again for a while, said something or not
            if (Dialogue.bark(player, girl)) {
               this.lastBark.put(player.getStringUUID(), now);
               break;
            }
         }
      }
   }

   @SubscribeEvent
   public void onDeath(LivingDeathEvent event) {
      if (event.getEntity() instanceof ServerPlayer dead) {   // the girls hear of it ("recent": {"died": 1})
         Dialogue.event(dead, "died");
         Dialogue.event(dead, "died_" + howDied(event.getSource()));
         Dialogue.diedMidTalk(dead);   // a question of hers was up: she asks again after
      }

      if (event.getEntity() instanceof Villager villager && event.getSource().getEntity() instanceof ServerPlayer player) {
         for (BaseGirlEntity girl : villager.level().getEntitiesOfClass(BaseGirlEntity.class, villager.getBoundingBox().inflate(SEES))) {
            Dialogue.remember(player, girl, "villager_killed", 1);
         }
      }
   }

   /// How he died, for `died_<how>`.
   static String howDied(net.minecraft.world.damagesource.DamageSource source) {
      String type = source.getMsgId();
      if (type.contains("lava")) {
         return "lava";
      } else if (type.contains("fire") || type.contains("Fire")) {
         return "fire";
      } else if (type.contains("fall")) {
         return "fall";
      } else if (type.contains("drown")) {
         return "drowned";
      } else if (type.contains("explosion")) {
         return "explosion";
      } else if (source.getEntity() != null) {
         return "mob";
      }

      return "other";
   }

   /// He went to another world: the girls hear of it (`nether`, `end`, back `home`).
   @SubscribeEvent
   public void onTravel(net.neoforged.neoforge.event.entity.player.PlayerEvent.PlayerChangedDimensionEvent event) {
      if (event.getEntity() instanceof ServerPlayer player) {
         String to = event.getTo().identifier().getPath();
         Dialogue.event(player, to.equals("the_nether") ? "nether" : to.equals("the_end") ? "end" : "home");
      }
   }

   /// The weather turned: girls who see him may say something about it (lines `"on": "rain_start"` / `"rain_stop"`).
   private boolean wasRaining;

   void weather(net.minecraft.server.MinecraftServer server) {
      net.minecraft.server.level.ServerLevel overworld = server.overworld();
      boolean raining = overworld.isRaining();
      if (raining == this.wasRaining) {
         return;
      }

      this.wasRaining = raining;
      String what = raining ? "rain_start" : "rain_stop";
      for (ServerPlayer player : overworld.players()) {
         Dialogue.event(player, what);
         for (BaseGirlEntity girl : overworld.getEntitiesOfClass(BaseGirlEntity.class, player.getBoundingBox().inflate(16.0),
            g -> g.runningScene() == null && g.hasLineOfSight(player))) {
            if (Dialogue.react(player, girl, what, 1)) {
               break;   // one remark about it is enough
            }
         }
      }
   }

   @SubscribeEvent
   public void onHurt(LivingIncomingDamageEvent event) {
      if (event.getEntity() instanceof BaseGirlEntity girl && event.getSource().getEntity() instanceof ServerPlayer player
         && !girl.level().isClientSide()) {
         Dialogue.remember(player, girl, "hurt", 1);
         Bond.add(player, girl, -2);
      }
   }
}
