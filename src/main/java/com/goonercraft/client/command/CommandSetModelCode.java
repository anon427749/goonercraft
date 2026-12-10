package com.goonercraft.client.command;

import com.goonercraft.entity.BaseGirlEntity;
import com.goonercraft.networking.PacketHandler;
import com.goonercraft.networking.UploadModelStringPacket;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import com.goonercraft.compat.CommandBase;
import com.goonercraft.compat.ICommandSender;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.network.chat.Component;
import net.minecraft.ChatFormatting;
import com.goonercraft.compat.IClientCommand;

/**
 * <b>Role.</b> {@code /setmodelcode} — client-side upload of a custom model code
 * (and optional {@code $}-separated part-id list) for the targeted girl. The payload is
 * sent via {@link UploadModelStringPacket} to the server for validation and
 * persistence.
 */
public class CommandSetModelCode extends CommandBase implements IClientCommand {
   public static final CommandSetModelCode SET_MODEL_CODE_COMMAND = new CommandSetModelCode();

   public boolean allowUsageWithoutPrefix(ICommandSender sender, String args) {
      return false;
   }

   public String getName() {
      return "setmodelcode";
   }

   public String getUsage(ICommandSender sender) {
      return "/setmodelcode";
   }

   public boolean checkPermission(MinecraftServer server, ICommandSender sender) {
      return true;
   }

   public void execute(MinecraftServer server, ICommandSender sender, String[] args) {
      Minecraft mc = Minecraft.getInstance();
      LocalPlayer player = mc.player;
      String modelCode = "";
      String parts = "";
      if (args.length > 0) {
         String[] partsArr = args[0].split("\\$");
         modelCode = partsArr[0];
         if (partsArr.length > 1) {
            parts = partsArr[1];
         }
      }

      HitResult rayTrace = Minecraft.getInstance().hitResult;
      BaseGirlEntity target = this.getTargetGirl(rayTrace);
      if (target == null) {
         player.sendOverlayMessage(Component.literal("You gotta transform into the girl you want to apply the model-code to"));
      } else if ("".equals(parts)) {
         PacketHandler.networkWrapper.sendToServer(new UploadModelStringPacket(modelCode, target.getGirlId()));
         player.sendOverlayMessage(Component.literal(this.getModelCodeText(target)));
      } else {
         PacketHandler.networkWrapper.sendToServer(new UploadModelStringPacket(modelCode, target.getGirlId(), BaseGirlEntity.decodePartIdList(parts)));
         player.sendOverlayMessage(Component.literal(this.getModelCodeText(target)));
      }
   }

   String getModelCodeText(BaseGirlEntity girl) {
      return ChatFormatting.YELLOW + "applied model code to this " + girl.getDisplayNameText();
   }

   BaseGirlEntity getTargetGirl(HitResult target) {
      if (target == null) {
         return null;
      }

      Entity entityHit = target instanceof EntityHitResult entityResult ? entityResult.getEntity() : null;
      return BaseGirlEntity.isValidGirl(entityHit) ? (BaseGirlEntity)entityHit : null;
   }

}
