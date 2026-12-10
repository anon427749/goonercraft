package com.goonercraft.networking;

import com.goonercraft.entity.BaseGirlEntity;
import com.goonercraft.util.IBeddableSexGirl;
import com.goonercraft.util.SceneDebug;
import io.netty.buffer.ByteBuf;
import java.util.UUID;
import com.goonercraft.compat.PortSide;
import com.goonercraft.compat.ByteBufUtils;
import com.goonercraft.compat.IMessage;
import com.goonercraft.compat.IMessageHandler;
import com.goonercraft.compat.MessageContext;

/**
 * CLIENT -&gt; SERVER: asks a beddable girl ({@link IBeddableSexGirl}) to walk to
 * the nearest bed and begin her bed scene.
 * <p>
 * Used by the {@code anal}/{@code doggy} choices (Bia) and the {@code sex}
 * choice (Luna): after the girl's {@code startChosenScene()} picks the hand-state, the client
 * sends this packet, and the SERVER handler calls
 * {@link IBeddableSexGirl#goToSexBed()} which finds a bed, sets
 * {@code TARGET_POS}/{@code YAW_ROTATION}, and starts the walk; on arrival the
 * girl anchors and enters {@code WAIT_CAT}/{@code ANAL_WAIT} to pick up the
 * scene.
 * <p>
 * <b>Pitfall:</b> Luna's {@code startChosenScene()} "sex" case sends this packet together
 * with a full {@link ResetGirlPacket} (jar-faithful) — the reset clears the
 * interaction partner before the walk, and the girl re-binds it on arrival.
 * Do not reorder.
 */
public class SendGirlToSexPacket implements IMessage {
   boolean isValid;
   UUID girlUUID;

   public SendGirlToSexPacket() {
      this.isValid = false;
   }

   public SendGirlToSexPacket(UUID girlUUID) {
      this.girlUUID = girlUUID;
   }

   public void fromBytes(ByteBuf buf) {
      this.girlUUID = UUID.fromString(ByteBufUtils.readUTF8String(buf));
      this.isValid = true;
   }

   public void toBytes(ByteBuf buf) {
      ByteBufUtils.writeUTF8String(buf, this.girlUUID.toString());
   }

   public static class Handler implements IMessageHandler<SendGirlToSexPacket, IMessage> {
      public IMessage onMessage(SendGirlToSexPacket packet, MessageContext ctx) {
         if (!packet.isValid) {
            System.out.println("received an invalid message @SendGirlToSex :(");
            return null;
         } else {
            PortSide.runOnServer(() -> {
               for (BaseGirlEntity girl : BaseGirlEntity.girlList(packet.girlUUID)) {
                  if (!girl.level().isClientSide() && girl instanceof IBeddableSexGirl) {
                     SceneDebug.log(SceneDebug.PACKETS, "SendGirlToSexPacket: %s -> goToSexBed (action=%s anchored=%s)", girl.getDisplayNameText(), girl.getCurrentAction(), girl.isAnchored());
                     ((IBeddableSexGirl)girl).goToSexBed();
                  }
               }
            });
            return null;
         }
      }

   }
}
