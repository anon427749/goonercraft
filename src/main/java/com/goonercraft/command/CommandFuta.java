package com.goonercraft.command;

import com.goonercraft.entity.BaseGirlEntity;
import com.goonercraft.entity.GalathEntity;
import com.goonercraft.util.ThreadNames;
import java.util.ConcurrentModificationException;
import com.goonercraft.compat.CommandBase;
import com.goonercraft.compat.ICommandSender;
import net.minecraft.server.MinecraftServer;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.particles.PowerParticleOption;
import net.minecraft.util.RandomSource;
import net.minecraft.world.phys.Vec3;
import net.minecraft.network.chat.Component;
import net.minecraft.ChatFormatting;
import com.goonercraft.compat.IClientCommand;

/**
 * <b>Role.</b> Client-side toggle for the Galath futa feature: {@code /futa
 * true|false} sets {@link com.goonercraft.ClientConfig#FUTA} (saved in the client
 * config; it was the file {@code goonercraft/futa}) and spawns dragon-breath particles at the
 * {@code cockParticles} bone of every local Galath. Registered by
 * {@link ClientProxy}.
 */
public class CommandFuta extends CommandBase implements IClientCommand {
   static final int PARTICLE_COUNT = 10;
   static final float PARTICLE_SPREAD = 0.025F;
   public static final CommandFuta FUTA_COMMAND = new CommandFuta();

   public String getName() {
      return "futa";
   }

   public String getUsage(ICommandSender sender) {
      return "/futa <true|false>";
   }

   public void execute(MinecraftServer server, ICommandSender sender, String[] args) {
      if (args.length < 1) {
         this.executeFuta(sender);
      } else {
         String arg = args[0].toLowerCase();
         if (!"true".equals(arg) && !"false".equals(arg)) {
            this.executeFuta(sender);
            return;
         }

         com.goonercraft.ClientConfig.FUTA.set("true".equals(arg));
         com.goonercraft.ClientConfig.FUTA.save();

         try {
            for (BaseGirlEntity girl : BaseGirlEntity.getGirlEntityList(true)) {
               if (!girl.isRemoved() && girl.level().isClientSide() && girl instanceof GalathEntity) {
                  Vec3 bonePos = girl.getCachedBoneOffset("cockParticles").add(girl.position());
                  RandomSource random = girl.getRandom();

                  for (int i = 0; i < 10; i++) {
                     girl.level()
                        .addParticle(
                           PowerParticleOption.create(ParticleTypes.DRAGON_BREATH, 1.0F),
                           bonePos.x,
                           bonePos.y,
                           bonePos.z,
                           random.nextFloat() * 0.025F * ThreadNames.randomSign(),
                           random.nextFloat() * 0.025F * ThreadNames.randomSign(),
                           random.nextFloat() * 0.025F * ThreadNames.randomSign()
                        );
                  }
               }
            }
         } catch (ConcurrentModificationException cme) {
         }
      }
   }

   void executeFuta(ICommandSender sender) {
      sender.sendMessage(
         Component.literal(
            String.format(
               "%sYou can either do %s/futa true %sor %s/futa false", ChatFormatting.YELLOW, ChatFormatting.GRAY, ChatFormatting.YELLOW, ChatFormatting.GRAY
            )
         )
      );
   }

   public boolean allowUsageWithoutPrefix(ICommandSender sender, String args) {
      return false;
   }

}
