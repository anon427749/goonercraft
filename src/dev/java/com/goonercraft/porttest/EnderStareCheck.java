package com.goonercraft.porttest;

import com.goonercraft.Main;
import com.goonercraft.entity.EnderwomanEntity;
import java.util.Locale;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.client.Screenshot;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

/// Dev-only check of the enderwoman's mechanic (`/portshots stare`, `tools/run_client.ps1 -Shots stare`): the player
/// in survival, one fresh enderwoman per case, and whether she blinked away (moved more than [#MOVED] blocks):
/// - `eyes`: stared in the eyes from 7 blocks - she must blink (screenshot `portshot_enderwoman_stare.png` first),
/// - `feet`: looked at her feet from 7 blocks - she must stay,
/// - `pumpkin`: stared in the eyes with a carved pumpkin on - she must stay,
/// - `close`: stared in the eyes from 2 blocks (talking to her) - she must stay,
/// - `projectile`: hit by a thrown projectile - she must blink and take no damage,
/// - `water`: standing in water - she must blink out of it.
/// A blink must land within 25 blocks (10 to 20 away, at most 10 up or down). One
/// `PORTSHOT stare case=<name> blinked=<yes|no> moved=<blocks> health=<hp> OK|FAIL` line per case; creative again
/// at the end.
final class EnderStareCheck {
   private static final String TAG = "PORTSHOT stare";
   private static final String[] CASES = {"eyes", "feet", "pumpkin", "close", "projectile", "water"};
   private static final int CASE_TICKS = 70;
   private static final double MOVED = 4.0;

   private final Vec3 home;
   private int index = -1;
   private int ticks;
   private volatile int girlId = -1;
   private volatile Vec3 spawn;
   private int failures;

   EnderStareCheck(Vec3 home) {
      this.home = home;
   }

   /// One client tick; true when every case is done.
   boolean tick(Minecraft mc) {
      if (this.index < 0 || this.ticks >= CASE_TICKS) {
         if (this.index >= 0) {
            this.report(mc);
         }

         if (++this.index >= CASES.length) {
            this.command("item replace entity @p armor.head with air");
            this.command("gamemode creative @p");
            this.server(level -> this.discard(level));
            Main.LOGGER.info(TAG + " summary cases=" + CASES.length + " failed=" + this.failures);
            return true;
         }

         if (this.index == 0) {
            // room to blink: a floor 24 blocks around the player (the shots' own floor is 8)
            BlockPos h = BlockPos.containing(this.home);
            this.command(String.format(Locale.ROOT, "fill %d %d %d %d %d %d stone", h.getX() - 24, h.getY() - 1, h.getZ() - 24, h.getX() + 24, h.getY() - 1, h.getZ() + 24));
            this.command(String.format(Locale.ROOT, "fill %d %d %d %d %d %d air", h.getX() - 24, h.getY(), h.getZ() - 24, h.getX() + 24, h.getY() + 3, h.getZ() + 24));
         }

         this.ticks = 0;
         this.begin(mc);
         return false;
      }

      this.ticks++;
      String name = CASES[this.index];
      Entity girl = this.girlId < 0 ? null : mc.level.getEntity(this.girlId);
      if (girl != null && !name.equals("projectile") && !name.equals("water")) {
         // keep looking: at her eyes, or at her feet
         double y = name.equals("feet") ? girl.getY() + 0.1 : girl.getEyeY();
         Vec3 eye = mc.player.getEyePosition();
         double dx = girl.getX() - eye.x;
         double dz = girl.getZ() - eye.z;
         double dy = y - eye.y;
         mc.player.setYRot((float)(Mth.atan2(dz, dx) * (180.0 / Math.PI)) - 90.0F);
         mc.player.setXRot((float)(-(Mth.atan2(dy, Math.sqrt(dx * dx + dz * dz)) * (180.0 / Math.PI))));
         mc.player.yHeadRot = mc.player.getYRot();
      }

      if (name.equals("eyes") && this.ticks == 7) {
         Screenshot.grab(mc.gameDirectory, "portshot_enderwoman_stare.png", mc.gameRenderer.mainRenderTarget(), 1, message -> {
         });
      }

      if (name.equals("projectile") && this.ticks == 15) {
         this.server(level -> {
            Entity server = level.getEntity(this.girlId);
            net.minecraft.server.level.ServerPlayer player = level.getServer().getPlayerList().getPlayers().get(0);
            if (server != null) {
               server.hurtServer(level, level.damageSources().thrown(player, player), 2.0F);
            }
         });
      }

      if (name.equals("water") && this.ticks == 15) {
         this.server(level -> {
            Entity server = level.getEntity(this.girlId);
            if (server != null) {
               this.command(String.format(Locale.ROOT, "setblock %d %d %d water", server.getBlockX(), server.getBlockY(), server.getBlockZ()));
            }
         });
      }

      return false;
   }

   /// A fresh enderwoman for the case, 7 blocks in front of the player (2 for `close`), the player set up for it.
   private void begin(Minecraft mc) {
      String name = CASES[this.index];
      double distance = name.equals("close") ? 2.0 : 7.0;   // on the cleared floor (8 blocks around the player)
      Vec3 at = this.home.add(0.0, 0.0, -distance);
      this.command("gamemode survival @p");
      this.command("effect give @p minecraft:resistance 30 4 true");
      this.command(name.equals("pumpkin") ? "item replace entity @p armor.head with minecraft:carved_pumpkin" : "item replace entity @p armor.head with air");
      this.command(String.format(Locale.ROOT, "tp @p %.3f %.3f %.3f 180 0", this.home.x, this.home.y, this.home.z));
      this.server(level -> {
         this.discard(level);
         int x = (int)Math.floor(at.x);
         int y = (int)Math.floor(at.y);
         int z = (int)Math.floor(at.z);
         this.command(String.format(Locale.ROOT, "fill %d %d %d %d %d %d air replace water", x - 1, y, z - 1, x + 1, y + 1, z + 1));
         EnderwomanEntity girl = new EnderwomanEntity(level);
         girl.snapTo(at.x, at.y, at.z, 0.0F, 0.0F);
         level.addFreshEntity(girl);
         this.girlId = girl.getId();
         this.spawn = at;
      });
   }

   private void report(Minecraft mc) {
      String name = CASES[this.index];
      this.server(level -> {
         Entity girl = level.getEntity(this.girlId);
         double moved = girl == null || this.spawn == null ? -1.0 : girl.position().distanceTo(this.spawn);
         boolean blinked = moved > MOVED;
         boolean expected = name.equals("eyes") || name.equals("projectile") || name.equals("water");
         float health = girl instanceof net.minecraft.world.entity.LivingEntity living ? living.getHealth() : -1.0F;
         float max = girl instanceof net.minecraft.world.entity.LivingEntity living ? living.getMaxHealth() : -1.0F;
         boolean ok = blinked == expected && moved < 25.0 && (!name.equals("projectile") || health >= max);
         if (!ok) {
            this.failures++;
         }

         Main.LOGGER.info(String.format(Locale.ROOT, "%s case=%s blinked=%s moved=%.1f health=%.0f/%.0f %s", TAG, name, blinked ? "yes" : "no", moved, health, max,
            ok ? "OK" : "FAIL"));
      });
   }

   private void discard(ServerLevel level) {
      Entity girl = this.girlId < 0 ? null : level.getEntity(this.girlId);
      if (girl != null) {
         girl.discard();
      }

      this.girlId = -1;
   }

   private void server(java.util.function.Consumer<ServerLevel> task) {
      Minecraft mc = Minecraft.getInstance();
      IntegratedServer server = mc.getSingleplayerServer();
      net.minecraft.resources.ResourceKey<net.minecraft.world.level.Level> dimension = mc.level.dimension();
      server.execute(() -> task.accept(server.getLevel(dimension)));
   }

   private void command(String command) {
      IntegratedServer server = Minecraft.getInstance().getSingleplayerServer();
      server.execute(() -> server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), command));
   }
}
