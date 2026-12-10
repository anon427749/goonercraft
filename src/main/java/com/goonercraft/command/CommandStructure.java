package com.goonercraft.command;

import com.goonercraft.compat.CommandBase;
import com.goonercraft.compat.ICommandSender;
import com.goonercraft.compat.PortIds;
import com.goonercraft.worldgen.PortLegacyStructureProcessor;
import java.util.List;
import java.util.Optional;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Vec3i;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;

/// `/goonstructure <name>` (operators, for testing the world and its story): builds one of the mod's structures in front
/// of the player, facing him, with its girl inside - the houses the world generates (`jenny`, `bia`, `ellie`, `luna`:
/// their templates in `data/goonercraft/structure/` carry the girl), the goblin lair's hut and the other templates, and
/// Without a name it lists them.
public class CommandStructure extends CommandBase {
   public static final CommandStructure STRUCTURE_COMMAND = new CommandStructure();
   /// The girls' houses (their type's [com.goonercraft.girl.GirlType#structureOrder]), then the other templates.
   static final List<String> NAMES = java.util.stream.Stream.concat(com.goonercraft.girl.GirlTypes.structureGirls().stream(),
      java.util.stream.Stream.of("alex", "ssa")).toList();

   public String getName() {
      return "goonstructure";
   }

   public String getUsage(ICommandSender sender) {
      return "/goonstructure <" + String.join("|", NAMES) + ">";
   }

   @Override
   public int getRequiredPermissionLevel() {
      return 2;
   }

   @Override
   public List<String> getTabCompletions(MinecraftServer server, ICommandSender sender, String[] args, BlockPos targetPos) {
      return args.length <= 1 ? NAMES : List.of();
   }

   public void execute(MinecraftServer server, ICommandSender sender, String[] args) {
      if (sender.getCommandSenderEntity() instanceof ServerPlayer player && args.length == 2 && args[1].equals("fit") && NAMES.contains(args[0])) {
         this.fit((ServerLevel)player.level(), player, args[0], sender);   // the way world generation sets it into the land
         return;
      }

      if (!(sender.getCommandSenderEntity() instanceof ServerPlayer player) || args.length != 1 || !NAMES.contains(args[0])) {
         sender.sendMessage(Component.literal(ChatFormatting.RED + this.getUsage(sender)));
         return;
      }

      ServerLevel level = (ServerLevel)player.level();
      Direction facing = player.getDirection();
      Optional<StructureTemplate> template = level.getStructureTemplateManager().get(PortIds.of("goonercraft", args[0]));
      if (template.isEmpty()) {
         sender.sendMessage(Component.literal(ChatFormatting.RED + "No structure " + args[0]));
         return;
      }

      // its front (the template's north side) towards him, a few blocks ahead, its floor at his feet
      Rotation rotation = switch (facing) {
         case SOUTH -> Rotation.CLOCKWISE_180;
         case WEST -> Rotation.COUNTERCLOCKWISE_90;
         case EAST -> Rotation.CLOCKWISE_90;
         default -> Rotation.NONE;
      };
      Vec3i size = template.get().getSize(rotation);
      BlockPos ahead = player.blockPosition().relative(facing, 3 + Math.max(size.getX(), size.getZ()) / 2);
      BlockPos corner = ahead.offset(-size.getX() / 2, -1 - com.goonercraft.worldgen.GirlHouseGenerator.sink(args[0]), -size.getZ() / 2);
      BlockPos origin = template.get().getZeroPositionWithTransform(corner, net.minecraft.world.level.block.Mirror.NONE, rotation);
      StructurePlaceSettings settings = new StructurePlaceSettings().setIgnoreEntities(false).setRotation(rotation)
         .addProcessor(PortLegacyStructureProcessor.INSTANCE);
      template.get().placeInWorld(level, origin, origin, settings, level.getRandom(), 2);
      sender.sendMessage(Component.literal(ChatFormatting.YELLOW + "Built " + args[0] + " at " + corner.toShortString()));
   }

   /// `/goonstructure <name> fit`: unrotated, a few blocks ahead, set into the land like world generation does
   /// ([com.goonercraft.worldgen.TerrainFit]: median floor, the hill cut back, the low side filled).
   void fit(ServerLevel level, ServerPlayer player, String name, ICommandSender sender) {
      Optional<StructureTemplate> template = level.getStructureTemplateManager().get(PortIds.of("goonercraft", name));
      if (template.isEmpty()) {
         return;
      }

      Vec3i size = template.get().getSize();
      BlockPos ahead = player.blockPosition().relative(player.getDirection(), 4 + Math.max(size.getX(), size.getZ()) / 2);
      int x0 = ahead.getX() - size.getX() / 2, z0 = ahead.getZ() - size.getZ() / 2;
      com.goonercraft.worldgen.TerrainFit.Spot spot = com.goonercraft.worldgen.TerrainFit.survey(level, x0, z0, size.getX(), size.getZ());
      if (spot == null) {
         sender.sendMessage(Component.literal(ChatFormatting.RED + "Water there"));
         return;
      }

      com.goonercraft.worldgen.TerrainFit.build(level, new com.goonercraft.worldgen.GirlHouseGenerator(name), level.getRandom(), x0, z0, size, spot, null);
      sender.sendMessage(Component.literal(ChatFormatting.YELLOW + "Fitted " + name + " at " + x0 + " " + spot.floor() + " " + z0
         + " (ground spread " + spot.spread() + ")"));
   }
}
