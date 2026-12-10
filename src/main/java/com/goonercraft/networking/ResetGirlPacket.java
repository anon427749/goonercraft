package com.goonercraft.networking;

import com.goonercraft.entity.BaseGirlEntity;
import com.goonercraft.util.SceneDebug;
import io.netty.buffer.ByteBuf;
import java.util.UUID;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.level.Level;
import com.goonercraft.compat.PortSide;
import com.goonercraft.compat.ByteBufUtils;
import com.goonercraft.compat.IMessage;
import com.goonercraft.compat.IMessageHandler;
import com.goonercraft.compat.MessageContext;
import com.goonercraft.compat.Side;

/**
 * Scene-end packet, CLIENT -&gt; SERVER.
 * <p>
 * <b>The {@code resetPose} flag is INVERTED relative to intuition</b>
 * (jar-verified against the original bytecode):
 * <ul>
 *   <li><b>single-arg ctor</b> {@code ResetGirlPacket(uuid)} = resetPose
 *       {@code false} = <b>FULL scene-end reset</b>: restores the interacting
 *       player's physics ({@link Handler#resetGirls}) AND releases the girl
 *       ({@link Handler#resetGirl} — re-adds AI tasks, un-anchors, clears the
 *       interaction partner, restores gravity/noClip, teleports her to air).</li>
 *   <li><b>two-arg ctor</b> {@code ResetGirlPacket(uuid, true)} = resetPose
 *       {@code true} = <b>player-only reset</b> used by strip/doggy
 *       transitions where the girl keeps her pose.</li>
 * </ul>
 * <p>
 * The natural scene end sends the single-arg form: the cum animation's
 * {@code xxx_cumDone} sound keyframe calls
 * {@link BaseGirlEntity#resetCameraAndPhysics()} -&gt;
 * {@code resetLocalPlayerClientState()} which sends this packet with the
 * girl's UUID. The R-Shift keybind ({@code SexSceneKeyHandler}) sends it too.
 * <p>
 * <b>Pitfall:</b> this boolean was once inverted in the remap — the full
 * reset only ran on {@code true}, so every natural scene end left the girl
 * anchored/noGravity/still-interacting. Never "fix" the branch condition
 * without re-verifying against the original jar.
 */
public class ResetGirlPacket implements IMessage {
   boolean isValid;
   UUID girlUUID;
   boolean resetPose;

   public ResetGirlPacket() {
      this.isValid = false;
   }

   public ResetGirlPacket(UUID girlUUID) {
      this.girlUUID = girlUUID;
      this.resetPose = false;
      this.isValid = true;
   }

   public ResetGirlPacket(UUID girlUUID, boolean resetPose) {
      this.girlUUID = girlUUID;
      this.resetPose = resetPose;
      this.isValid = true;
   }

   public void fromBytes(ByteBuf buf) {
      this.girlUUID = UUID.fromString(ByteBufUtils.readUTF8String(buf));
      this.resetPose = buf.readBoolean();
      this.isValid = true;
   }

   public void toBytes(ByteBuf buf) {
      ByteBufUtils.writeUTF8String(buf, this.girlUUID.toString());
      buf.writeBoolean(this.resetPose);
      this.isValid = true;
   }

   public static class Handler implements IMessageHandler<ResetGirlPacket, IMessage> {
      public static void resetGirl(BaseGirlEntity girl) {
         SceneDebug.log(SceneDebug.RESET, "ResetGirlPacket.resetGirl %s remote=%s anchored=%s action=%s interact=%s", girl.getDisplayNameText(), girl.level().isClientSide(), girl.isAnchored(), girl.getCurrentAction(), girl.getInteractionPlayerUUID());
         girl.reinitTasks();
         girl.setAnchored(false);
         girl.setInteractionPlayerUUID(null);
         girl.cameraOriginPos = null;
         girl.setNoGravity(false);
         girl.noPhysics = false;
         Level world = girl.level();
         Vec3 pos = girl.position();

         while (!world.getBlockState(BlockPos.containing(pos.x, pos.y, pos.z)).isAir()) {
            pos = pos.add(0.0, 1.0, 0.0);
         }

         girl.teleportTo(pos.x, pos.y, pos.z);
      }

      public static void resetGirls(ServerPlayer player) {
         if (player != null) {
            Level world = player.level();
            Vec3 pos = player.position();

            while (!world.getBlockState(BlockPos.containing(pos.x, pos.y, pos.z)).isAir()) {
               pos = pos.add(0.0, 1.0, 0.0);
            }

            player.teleportTo(pos.x, pos.y, pos.z);
            player.setInvisible(false);
            player.noPhysics = false;
            player.setNoGravity(false);
            player.getAbilities().flying = false;
            PacketHandler.networkWrapper.sendTo(new SetPlayerMovementPacket(true), player);
         }
      }

      public IMessage onMessage(ResetGirlPacket packet, MessageContext ctx) {
         if (packet.isValid && ctx.side == Side.SERVER) {
            PortSide.runOnServer(() -> {
               for (BaseGirlEntity girl : BaseGirlEntity.girlList(packet.girlUUID)) {
                  if (!girl.level().isClientSide()) {
                     SceneDebug.log(SceneDebug.RESET, "ResetGirlPacket.onMessage girl=%s resetPose=%s action=%s anchored=%s interact=%s", girl.getDisplayNameText(), packet.resetPose, girl.getCurrentAction(), girl.isAnchored(), girl.getInteractionPlayerUUID());
                     if (girl.getInteractionPlayerUUID() != null) {
                        resetGirls(PortSide.server().getPlayerList().getPlayer(girl.getInteractionPlayerUUID()));
                     }

                     // Faithful to the original 1.12.2 mod (verified against its jar
                     // bytecode): resetGirl() runs when resetPose == FALSE. The
                     // single-arg packet is the full scene-end reset (player
                     // physics via resetGirls + girl release via resetGirl); the
                     // two-arg TRUE packet is the player-only reset used by
                     // strip/doggy transitions where the girl keeps her pose.
                     if (!packet.resetPose) {
                        resetGirl(girl);
                     }
                  }
               }
            });
            return null;
         } else {
            System.out.println("recieved an unvalid message @ResetGirl :(");
            return null;
         }
      }

   }
}
