package com.goonercraft.client.network;

import net.minecraft.client.Minecraft;
import com.goonercraft.networking.DialoguePacket;

/// Client-only half of [DialoguePacket] (was its nested `PortClient`): a dedicated server never loads it.
public final class DialoguePacketClient {
   public static void handle(DialoguePacket packet) {
      Minecraft.getInstance().execute(() -> {
         if (packet.close) {
            com.goonercraft.client.gui.DialogueBox.close(packet.girl);
         } else if (com.goonercraft.dialogue.Dialogue.BUBBLE.equals(packet.line)) {   // over her head, not in her box
            com.goonercraft.client.renderer.SpeechBubbles.say(packet.girl, packet.text);
         } else {
            String text = packet.translate ? net.minecraft.client.resources.language.I18n.get(packet.text) : packet.text;
            com.goonercraft.client.gui.DialogueBox.show(packet.girl, packet.name, text, packet.choices, packet.line,
               packet.face, packet.cps, packet.pitch);
         }
      });
   }
}
