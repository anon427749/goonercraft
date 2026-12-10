package com.goonercraft.command;

import com.goonercraft.compat.CommandBase;
import com.goonercraft.compat.ICommandSender;
import com.goonercraft.entity.BaseGirlEntity;
import com.goonercraft.progress.Bond;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

/// `/bond <level 0-4>` (operators, for testing): sets his bond with the nearest girl (within 8 blocks) to the start of
/// that level ([Bond]). `/bond max`: devoted, everything her lines can offer opened (her own scene offers, not a fixed
/// Jenny list), already talked and slept with a few
/// times - and with no girl near, a Jenny is spawned first. A wild Amalyth is bound to him as if he had beaten her.
public class CommandBond extends CommandBase {
   public static final CommandBond BOND_COMMAND = new CommandBond();

   public String getName() {
      return "bond";
   }

   public String getUsage(ICommandSender sender) {
      return "/bond <0-4|max>";
   }

   @Override
   public int getRequiredPermissionLevel() {
      return 2;
   }

   public void execute(MinecraftServer server, ICommandSender sender, String[] args) {
      if (!(sender.getCommandSenderEntity() instanceof ServerPlayer player) || args.length != 1) {
         sender.sendMessage(Component.literal(ChatFormatting.RED + this.getUsage(sender)));
         return;
      }

      boolean max = args[0].equals("max");
      int level;
      try {
         level = max ? Bond.MAX : Math.max(0, Math.min(Bond.MAX, Integer.parseInt(args[0])));
      } catch (NumberFormatException e) {
         sender.sendMessage(Component.literal(ChatFormatting.RED + this.getUsage(sender)));
         return;
      }

      BaseGirlEntity nearest = null;
      for (BaseGirlEntity girl : player.level().getEntitiesOfClass(BaseGirlEntity.class, player.getBoundingBox().inflate(8.0))) {
         if (nearest == null || girl.distanceToSqr(player) < nearest.distanceToSqr(player)) {
            nearest = girl;
         }
      }

      if (nearest == null && max) {
         nearest = com.goonercraft.girl.GirlTypes.JENNY.get().spawn(player.level(),
            player.blockPosition().relative(player.getDirection(), 2), net.minecraft.world.entity.EntitySpawnReason.COMMAND);
      }

      if (nearest == null) {
         sender.sendMessage(Component.literal(ChatFormatting.RED + "No girl within 8 blocks"));
         return;
      }

      if (max) {   // her story gates (lover, devoted behind her scenes) open too: max stopped at friend before
         com.goonercraft.dialogue.Dialogue.openGates(player, nearest);
      }

      com.goonercraft.entity.BondLock.take(player, nearest);   // she bonds with him now, whoever it was
      Bond.add(player, nearest, Bond.THRESHOLDS[level] - Bond.stored(player, nearest));
      if (max) {
         if (nearest instanceof com.goonercraft.entity.AmalythEntity amalyth && !amalyth.hasMaster()) {   // a boss: bound as if beaten
            amalyth.bind(player.level(), player.getUUID());
         }

         java.util.Set<String> actions = new java.util.LinkedHashSet<>(java.util.List.of("strip", "followme", "setnewhome", "garter"));
         actions.addAll(com.goonercraft.dialogue.Dialogue.allOffers(nearest));   // her own offers (Ellie: facefuck, cowgirl, missionary)
         for (String action : actions) {
            Bond.open(player, nearest, action);
         }

         Bond.talked(player, nearest);
         int scenes = com.goonercraft.dialogue.Dialogue.memory(player, nearest, "scenes");
         com.goonercraft.dialogue.Dialogue.remember(player, nearest, "scenes", Math.max(0, 3 - scenes));
      }

      int reached = Bond.level(player, nearest);   // the level he really has: a story gate can hold it below the asked one
      net.minecraft.network.chat.MutableComponent message = Component.literal(ChatFormatting.YELLOW + "Bond with " + nearest.getName().getString() + ": ")
         .append(Bond.name(reached));
      if (reached < level) {
         message.append(Component.literal(ChatFormatting.GRAY + " (her story scene opens the next level, /bond max skips it)"));
      }

      sender.sendMessage(message);
   }
}
