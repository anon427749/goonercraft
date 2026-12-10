package com.goonercraft.compat;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import java.util.Collections;
import java.util.List;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.permissions.Permission;
import net.minecraft.server.permissions.PermissionLevel;

/// Replacement for 1.12's `CommandBase`: the old `getName` / `getUsage` / `execute(server, sender, args)` /
/// `getTabCompletions` methods keep working; [#register] turns the command into a Brigadier literal with one
/// greedy string argument that is split on spaces like 1.12 did.
public abstract class CommandBase {
   public abstract String getName();

   public abstract String getUsage(ICommandSender sender);

   public abstract void execute(MinecraftServer server, ICommandSender sender, String[] args) throws CommandException;

   /// 1.12 default was 4 (ops only). Client commands ignore this.
   public int getRequiredPermissionLevel() {
      return 4;
   }

   public List<String> getAliases() {
      return Collections.emptyList();
   }

   public List<String> getTabCompletions(MinecraftServer server, ICommandSender sender, String[] args, BlockPos targetPos) {
      return Collections.emptyList();
   }

   public void register(CommandDispatcher<CommandSourceStack> dispatcher) {
      boolean client = this instanceof IClientCommand;
      int level = this.getRequiredPermissionLevel();
      for (String name : this.portNames()) {
         dispatcher.register(Commands.literal(name)
            .requires(src -> client || level <= 0 || src.permissions().hasPermission(new Permission.HasCommandLevel(PermissionLevel.byId(level))))
            .executes(ctx -> this.portRun(ctx, new String[0]))
            .then(Commands.argument("args", StringArgumentType.greedyString())
               .suggests((ctx, builder) -> {
                  String[] args = builder.getRemaining().split(" ", -1);
                  ICommandSender sender = new ICommandSender(ctx.getSource());
                  String prefix = builder.getRemaining().substring(0, builder.getRemaining().length() - args[args.length - 1].length());
                  for (String s : this.getTabCompletions(ctx.getSource().getServer(), sender, args, sender.getPosition())) {
                     builder.suggest(prefix + s);
                  }
                  return builder.buildFuture();
               })
               .executes(ctx -> this.portRun(ctx, StringArgumentType.getString(ctx, "args").trim().split(" +")))));
      }
   }

   private List<String> portNames() {
      List<String> names = new java.util.ArrayList<>();
      names.add(this.getName());
      names.addAll(this.getAliases());
      return names;
   }

   private int portRun(CommandContext<CommandSourceStack> ctx, String[] args) {
      ICommandSender sender = new ICommandSender(ctx.getSource());
      try {
         this.execute(ctx.getSource().getServer(), sender, args);
         return 1;
      } catch (CommandException e) {
         ctx.getSource().sendFailure(Component.literal(e.getMessage()));
         return 0;
      }
   }

   // 1.12 static helpers used by commands
   public static int parseInt(String input) throws CommandException {
      try {
         return Integer.parseInt(input);
      } catch (NumberFormatException e) {
         throw new CommandException("'" + input + "' is not a valid number");
      }
   }

   public static double parseDouble(String input) throws CommandException {
      try {
         return Double.parseDouble(input);
      } catch (NumberFormatException e) {
         throw new CommandException("'" + input + "' is not a valid number");
      }
   }

   public static boolean parseBoolean(String input) throws CommandException {
      if ("true".equals(input) || "1".equals(input)) {
         return true;
      }
      if ("false".equals(input) || "0".equals(input)) {
         return false;
      }
      throw new CommandException("'" + input + "' is not true or false");
   }

   public static List<String> getListOfStringsMatchingLastWord(String[] args, String... options) {
      String last = args.length == 0 ? "" : args[args.length - 1].toLowerCase(java.util.Locale.ROOT);
      List<String> out = new java.util.ArrayList<>();
      for (String option : options) {
         if (option.toLowerCase(java.util.Locale.ROOT).startsWith(last)) {
            out.add(option);
         }
      }
      return out;
   }

   public static List<String> getListOfStringsMatchingLastWord(String[] args, java.util.Collection<?> options) {
      return getListOfStringsMatchingLastWord(args, options.stream().map(String::valueOf).toArray(String[]::new));
   }
}
