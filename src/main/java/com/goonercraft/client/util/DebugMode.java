package com.goonercraft.client.util;

import com.goonercraft.util.KoboldTask;
import com.goonercraft.util.KoboldManager;
import com.goonercraft.save.GalathOwnersData;
import com.goonercraft.client.renderer.GoblinRenderer;
import com.goonercraft.client.renderer.KoboldRenderer;
import com.goonercraft.entity.BaseGirlEntity;
import com.goonercraft.entity.KoboldEntity;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.UUID;
import java.util.Map.Entry;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.AABB;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.neoforge.client.event.ClientChatEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;

/**
 * <b>Role.</b> Developer-only debug tooling, active only in a deobfuscated
 * (dev) environment — see {@link #isDeobfuscated()}. Registers client chat
 * commands ({@code set N value}, {@code get N}, {@code time}, {@code girls},
 * {@code kobs}, {@code setcumtime}, {@code resetcolor}) and prints tribe-task
 * diagnostics when a kobold is hurt. The shared dev-float array {@code devFloats} is a
 * tuning surface for renderer constants; keep all debug logging behind the
 * deobfuscated check so obfuscated builds never touch it.
 */
public class DebugMode {
   static final int debugFlag = 60;
   public static float[] devFloats;

   public DebugMode() {
      if (isDeobfuscated()) {
         devFloats = new float[60];
      }
   }

   /// Old `Launch.blackboard.get("fml.deobfuscatedEnvironment")`.
   public static boolean isDeobfuscated() {
      return !FMLEnvironment.isProduction();
   }

   /// The 1.12 `@SideOnly(Side.CLIENT)` handlers of this class; registered on the client only (see [ForgeEventHandler]).
   public static class PortClient {
      @SubscribeEvent
      public void onDebugResetColor(ClientChatEvent event) {
         if (isDeobfuscated()) {
            if ("resetcolor".equalsIgnoreCase(event.getMessage())) {
               KoboldRenderer.clearBoneColors();
               GoblinRenderer.clearBoneColors();
            }
         }
      }

      @SubscribeEvent
      public void onDebugSetCommand(ClientChatEvent event) {
         if (isDeobfuscated()) {
            String message = event.getOriginalMessage();
            String[] parts = message.split(" ");
            if (parts.length == 3) {
               if ("set".equalsIgnoreCase(parts[0])) {
                  int index;
                  float value;
                  try {
                     index = Integer.parseInt(parts[1]);
                     value = Float.parseFloat(parts[2]);
                     if (devFloats.length - 1 < index) {
                        return;
                     }
                  } catch (Exception exception) {
                     return;
                  }

                  Minecraft.getInstance()
                     .player
                     .sendSystemMessage(Component.literal(String.format("%sSet dev float N.%s from %s to %s", ChatFormatting.GRAY, index, devFloats[index], value)));
                  devFloats[index] = value;
                  event.setCanceled(true);
               }
            }
         }
      }

      @SubscribeEvent
      public void onDebugGetCommand(ClientChatEvent event) {
         if (isDeobfuscated()) {
            String message = event.getOriginalMessage();
            String[] parts = message.split(" ");
            if (parts.length == 2) {
               if ("get".equalsIgnoreCase(parts[0])) {
                  int index;
                  try {
                     index = Integer.parseInt(parts[1]);
                     if (devFloats.length - 1 < index) {
                        return;
                     }
                  } catch (Exception exception) {
                     return;
                  }

                  Minecraft.getInstance()
                     .player
                     .sendSystemMessage(Component.literal(String.format("%sdev float N.%s is %s", ChatFormatting.YELLOW, index, devFloats[index])));
                  event.setCanceled(true);
               }
            }
         }
      }

      // 1.12 LivingHurtEvent → LivingIncomingDamageEvent
      @SubscribeEvent
      public void onLivingHurt(LivingIncomingDamageEvent event) {
         if (isDeobfuscated()) {
            LocalPlayer player = Minecraft.getInstance().player;
            LivingEntity hurtEntity = event.getEntity();
            if (hurtEntity instanceof KoboldEntity && player != null) {
               KoboldEntity kobold = (KoboldEntity)hurtEntity;
               UUID tribeUuid = KoboldManager.getTribeUUID(player.getUUID());
               // Port: dev-only diagnostics assumed the local player owns a tribe (NPE otherwise; also in 1.12)
               if (tribeUuid == null || KoboldManager.getTribeTasks(tribeUuid) == null) {
                  return;
               }

               for (KoboldTask task : KoboldManager.getTribeTasks(tribeUuid)) {
                  this.sendDebugMessage("task: " + task.getTaskType().name());
                  this.sendDebugMessage("workers involved: ");

                  for (KoboldEntity worker : task.getWorkers()) {
                     this.sendDebugMessage(worker.getDisplayNameText() + " " + worker.getGirlId());
                  }
               }

               this.sendDebugMessage("tribe contains my exact reference: " + KoboldManager.getTribeMembersList(tribeUuid).contains(kobold));
               this.sendDebugMessage("tribe contains my ID: ");
               boolean memberFound = false;

               for (KoboldEntity member : KoboldManager.getTribeMembersList(tribeUuid)) {
                  if (member.getGirlId().equals(kobold.getGirlId())) {
                     memberFound = true;
                  }
               }

               boolean savedFound = false;

               for (Entry entry : KoboldManager.getTribeSavedPositions(tribeUuid, player.level()).entrySet()) {
                  if (((UUID)entry.getKey()).equals(kobold.getGirlId())) {
                     savedFound = true;
                  }
               }

               this.sendDebugMessage("loaded : " + memberFound);
               this.sendDebugMessage("saved : " + savedFound);
            }
         }
      }

      @SubscribeEvent
      public void onDebugTimeCommand(ClientChatEvent event) {
         if (isDeobfuscated()) {
            String command = event.getOriginalMessage().toLowerCase();
            LocalPlayer player = Minecraft.getInstance().player;
            if ("time".equals(command)) {
               player.sendSystemMessage(Component.literal(String.valueOf(player.level().getGameTime())));
            }

            if ("girls".equals(command)) {
               List girls = new ArrayList();
               for (Entity entity : Minecraft.getInstance().level.entitiesForRendering()) {
                  if (entity instanceof BaseGirlEntity) {
                     girls.add(entity);
                  }
               }

               player.sendSystemMessage(Component.literal(String.valueOf(girls.size())));

               for (BaseGirlEntity girl : (java.util.Collection<BaseGirlEntity>) (girls) ) {
                  System.out.printf("%s at %s %s %s\n", girl, girl.getX(), girl.getY(), girl.getZ());
               }
            }

            if ("kobs".equals(command)) {
               UUID tribeUuid = KoboldManager.getTribeUUID(player.getUUID());
               int memberCount = KoboldManager.getTribeMemberCount(tribeUuid);

               for (KoboldEntity kobold : KoboldManager.getTribeMembersList(tribeUuid)) {
                  this.sendDebugMessage(
                     String.format(
                        "alive member %s at %s world.isremote? %s isdead %s girlID %s entityID %s",
                        kobold.getDisplayNameText(),
                        kobold.blockPosition(),
                        kobold.level().isClientSide(),
                        kobold.isRemoved(),
                        kobold.getGirlId(),
                        kobold.getId()
                     )
                  );
                  this.sendDebugMessage(
                     player.level().getEntitiesOfClass(KoboldEntity.class, new AABB(kobold.blockPosition())).isEmpty()
                        ? "couldn't be located"
                        : "appears to actually exist"
                  );
               }

               HashMap savedPositions = KoboldManager.getTribeSavedPositions(tribeUuid, player.level());

               for (Entry entry : (java.util.Set<Entry>) savedPositions.entrySet()) {
                  this.sendDebugMessage(String.format("saved pos of %s at %s", ((UUID)entry.getKey()).toString(), ((BlockPos)entry.getValue()).toString()));
               }

               this.sendDebugMessage("total amount members: " + memberCount);
            }

            if (command.startsWith("setcumtime ")) {
               String[] parts = command.split(" ");

               long cumTime;
               try {
                  cumTime = Long.parseLong(parts[1]);
               } catch (NullPointerException exception) {
                  System.out.println("long: " + parts[1]);
                  exception.printStackTrace();
                  return;
               }

               GalathOwnersData.saveCumTime(player.getUUID(), cumTime);
               player.sendSystemMessage(Component.literal("set to: " + cumTime));
            }
         }
      }

      void sendDebugMessage(String message) {
         Minecraft.getInstance().player.sendSystemMessage(Component.literal(message));
      }
   }

}
