package com.goonercraft.client;

import com.goonercraft.Main;
import com.goonercraft.networking.PacketHandler;
import com.goonercraft.networking.UnlockSkinsPacket;
import com.goonercraft.reskin.GirlSkins;
import com.goonercraft.reskin.ReskinEntry;
import com.goonercraft.reskin.SkinShop;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterClientCommandsEvent;

/// CLIENT: `/skins all` unlocks every skin pack in the player's reskin folder for him (so his girls can wear any of
/// them through their Skin tab), `/skins clear` locks them all again. A client command: only his client knows which
/// packs he has; the server unlocks them ([UnlockSkinsPacket], operators and creative players only).
@EventBusSubscriber(modid = Main.MODID, value = Dist.CLIENT)
public final class SkinCommands {
   private SkinCommands() {
   }

   @SubscribeEvent
   public static void onRegister(RegisterClientCommandsEvent event) {
      event.getDispatcher().register(Commands.literal("skins")
         .then(Commands.literal("all").executes(ctx -> {
            List<String> ids = new ArrayList<>();
            for (ReskinEntry pack : com.goonercraft.client.reskin.ReskinManager.INSTANCE.scan()) {
               if (!pack.girls.isEmpty()) {
                  ids.add(GirlSkins.unlockId(pack.girlSummary(), SkinShop.packId(pack)));
               }
            }

            if (ids.isEmpty()) {
               ctx.getSource().sendFailure(Component.translatable("goonercraft.skins.none"));
               return 0;
            }

            PacketHandler.networkWrapper.sendToServer(new UnlockSkinsPacket(false, ids));
            return ids.size();
         }))
         .then(Commands.literal("clear").executes(ctx -> {
            PacketHandler.networkWrapper.sendToServer(new UnlockSkinsPacket(true, List.of()));
            return 1;
         })));
   }
}
