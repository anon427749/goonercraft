package com.goonercraft.command;

import com.goonercraft.entity.BaseGirlEntity;
import com.goonercraft.entity.GoblinEntity;
import java.util.ConcurrentModificationException;
import com.goonercraft.compat.CommandBase;
import com.goonercraft.compat.ICommandSender;
import com.goonercraft.compat.PortSide;
import net.minecraft.world.entity.Entity;
import net.minecraft.server.MinecraftServer;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.ChatFormatting;

/**
 * <b>Role.</b> {@code /locatenearestgoblinlair} — finds the closest goblin lair
 * (a {@link GoblinEntity} flagged {@code isQueen}) to the sender and prints its
 * coordinates; rejects the Nether/End outright. Registered by
 * {@link Main#onWorldStart}.
 */
public class CommandLocateGoblinLair extends CommandBase {
   public static final CommandLocateGoblinLair LOCATE_GOBLIN_LAIR_COMMAND = new CommandLocateGoblinLair();

   public String getName() {
      return "locatenearestgoblinlair";
   }

   public String getUsage(ICommandSender sender) {
      return "/locatenearestgoblinlair";
   }

   public void execute(MinecraftServer server, ICommandSender sender, String[] args) {
      Entity target = sender.getCommandSenderEntity();
      if (target != null && PortSide.dimensionId(target.level()) != 0) {
         sender.sendMessage(
            Component.literal(
               ChatFormatting.YELLOW
                  + "goblin lairs don't exist in the "
                  + (PortSide.dimensionId(target.level()) == -1 ? ChatFormatting.RED + "Nether" : ChatFormatting.DARK_PURPLE + "End")
            )
         );
      } else {
         GoblinEntity lair = null;

         try {
            for (BaseGirlEntity girl : BaseGirlEntity.getGirlEntityList()) {
               if (girl instanceof GoblinEntity) {
                  GoblinEntity goblin = (GoblinEntity)girl;
                  if (goblin.isQueen) {
                     if (lair == null) {
                        lair = goblin;
                     } else if (portDistanceSq(goblin, sender.getPosition()) < portDistanceSq(lair, sender.getPosition())) {
                        lair = goblin;
                     }
                  }
               }
            }
         } catch (ConcurrentModificationException e) {
         }

         if (lair == null) {
            sender.sendMessage(Component.literal(ChatFormatting.RED + "No goblin lair nearby"));
         } else {
            BlockPos pos = lair.blockPosition();
            sender.sendMessage(
               Component.literal(
                  String.format(
                     "%sgoblin lair found at %s%s %s%s %s%s",
                     ChatFormatting.YELLOW,
                     ChatFormatting.RED,
                     pos.getX(),
                     ChatFormatting.GREEN,
                     pos.getY(),
                     ChatFormatting.BLUE,
                     pos.getZ()
                  )
               )
            );
         }
      }
   }

   /// Old 1.12 `entity.getDistanceSq(BlockPos)`: squared distance from the entity position to the block corner.
   static double portDistanceSq(Entity entity, BlockPos pos) {
      return entity.distanceToSqr(pos.getX(), pos.getY(), pos.getZ());
   }
}
