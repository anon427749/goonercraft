package com.goonercraft.networking;

import com.goonercraft.entity.BaseGirlEntity;
import com.goonercraft.entity.Action;
import com.goonercraft.util.SceneDebug;
import io.netty.buffer.ByteBuf;
import java.util.UUID;
import net.minecraft.world.phys.Vec3;
import com.goonercraft.compat.PortSide;
import com.goonercraft.compat.ByteBufUtils;
import com.goonercraft.compat.IMessage;
import com.goonercraft.compat.IMessageHandler;
import com.goonercraft.compat.MessageContext;

/**
 * CLIENT -&gt; SERVER bridge that writes a single entity data-manager entry on
 * the server girl identified by {@link #girlUUID}.
 * <p>
 * This is how every client-side scene mutation reaches the server. Supported
 * parameter names:
 * <ul>
 *   <li>{@code "currentAction"} — sets {@link BaseGirlEntity#CUR_ACTION}
 *       (guarded: ATTACK only allowed from NULL).</li>
 *   <li>{@code "animationFollowUp"} — sets {@link BaseGirlEntity#GIRL_HAND_STATES},
 *       the scene-entry hand-state consumed by each girl's {@code startChosenScene()}.</li>
 *   <li>{@code "playerSheHasSexWith"} — sets/clears
 *       {@link BaseGirlEntity#INTERACTION_PARTNER_UUID}.</li>
 *   <li>{@code "targetPos"} — sets {@link BaseGirlEntity#TARGET_POS}
 *       (value is {@code xfyfz}-formatted).</li>
 *   <li>{@code "shouldbeattargetpos"} — sets {@link BaseGirlEntity#IS_ANCHORED}.</li>
 *   <li>{@code "currentModel"} — sets {@link BaseGirlEntity#OUTFIT_INDEX}.</li>
 *   <li>{@code "master"}, {@code "walk speed"}, {@code "pregnant"} — master
 *       UUID, walk state, slime horny level respectively.</li>
 * </ul>
 * Who may send which key (her partner, her master, the player at her menu) is checked on the server by
 * {@link GirlChangeRules}; a refused change is dropped and logged once.
 * <p>
 * <b>Scene flow position:</b> the entry chain is
 * {@code doAction} (client) -&gt; this packet (animationFollowUp) -&gt;
 * {@link KoboldStatePacket} (dismount/position) -&gt; {@code updateAITasks}
 * lerp -&gt; anchored -&gt; {@code startChosenScene()} reads GIRL_HAND_STATES and starts the
 * scene action.
 */
public class ChangeDataParameterPacket implements IMessage {
   boolean isValid;
   UUID girlUUID;
   String parameterName;
   String value;

   public ChangeDataParameterPacket() {
      this.isValid = false;
   }

   public ChangeDataParameterPacket(UUID girlUUID, String parameterName, String value) {
      this.girlUUID = girlUUID;
      this.parameterName = parameterName;
      this.value = value;
      this.isValid = true;
   }

   public void fromBytes(ByteBuf buf) {
      this.girlUUID = UUID.fromString(ByteBufUtils.readUTF8String(buf));
      this.parameterName = ByteBufUtils.readUTF8String(buf);
      this.value = ByteBufUtils.readUTF8String(buf);
      this.isValid = true;
   }

   public void toBytes(ByteBuf buf) {
      ByteBufUtils.writeUTF8String(buf, this.girlUUID.toString());
      ByteBufUtils.writeUTF8String(buf, this.parameterName);
      ByteBufUtils.writeUTF8String(buf, this.value == null ? "null" : this.value);
   }

   public static class Handler implements IMessageHandler<ChangeDataParameterPacket, IMessage> {
      public IMessage onMessage(ChangeDataParameterPacket packet, MessageContext ctx) {
         if (!packet.isValid) {
            System.out.println("received an invalid message @ChangeDataParameter :(");
            return null;
         } else {
            net.minecraft.server.level.ServerPlayer sender = ctx.getServerHandler().player;
            PortSide.runOnServer(() -> {
               BaseGirlEntity girl = BaseGirlEntity.getServerGirlEntity(packet.girlUUID);
               if (girl == null) {
                  return;
               }

               // who may change what: GirlChangeRules (server scenes: only her partner changes her action in a step)
               String refusal = GirlChangeRules.refusal(girl, sender, packet.parameterName, packet.value);
               if (refusal == null && "joinRequest".equals(packet.parameterName)) {
                  com.goonercraft.entity.JoinScenes.request(sender, girl);   // asks her partner
               } else if (refusal == null && "joinLeave".equals(packet.parameterName)) {
                  com.goonercraft.entity.JoinScenes.leave(sender, girl);
               } else if (refusal == null && "joinFinish".equals(packet.parameterName)) {
                  com.goonercraft.entity.JoinScenes.finish(sender, girl);   // his meter went over: he finishes
               } else if (refusal == null && "creativeScene".equals(packet.parameterName)) {
                  girl.startCreativeScene(sender, packet.value);   // a creative player testing a wild girl
               } else if (refusal == null) {
                  apply(girl, packet.parameterName, packet.value);
               } else {
                  GirlChangeRules.logRefused(girl, sender, packet.parameterName, packet.value, refusal);
               }
            });
            return null;
         }
      }

   }

   /// SERVER: one change her client code asked for (also run directly when her menu code runs on the server).
   public static void apply(BaseGirlEntity girl, String parameterName, String value) {
      value = value == null ? "null" : value;
      SceneDebug.log(SceneDebug.PACKETS, "ChangeDataParameter: %s param=%s value=%s (remote=%s)", girl.getDisplayNameText(), parameterName, value, girl.level().isClientSide());
      switch (parameterName) {
         case "currentModel":
            girl.getEntityData().set(BaseGirlEntity.OUTFIT_INDEX, Integer.valueOf(value));
            break;
         case "currentAction":
            if (Action.valueOf(value) != Action.ATTACK || girl.getCurrentAction() == Action.NULL) {
               girl.setCurrentAction(Action.valueOf(value));
            }
            break;
         case "animationFollowUp":
            girl.getEntityData().set(BaseGirlEntity.GIRL_HAND_STATES, value);
            break;
         case "sceneVariant":
            girl.getEntityData().set(BaseGirlEntity.SCENE_VARIANT, value);
            break;
         case "playerSheHasSexWith":
            girl.setInteractionPlayerUUID(value.equals("null") ? null : UUID.fromString(value));
            break;
         case "targetPos":
            String[] parts = value.split("f");
            girl.setTargetPosition(new Vec3(Double.parseDouble(parts[0]), Double.parseDouble(parts[1]), Double.parseDouble(parts[2])));
            break;
         case "master":
            girl.getEntityData().set(BaseGirlEntity.MASTER, value);
            break;
         case "walk speed":
            girl.getEntityData().set(BaseGirlEntity.WALK_SPEED, value);
            break;
         case "galathStrip":   // her menu's Strip / Dress (GalathEntity#STRIPPED)
            if (girl instanceof com.goonercraft.entity.GalathEntity galath) {
               galath.getEntityData().set(com.goonercraft.entity.GalathEntity.STRIPPED, Boolean.parseBoolean(value));
            } else if (girl instanceof com.goonercraft.entity.AmalythEntity amalyth) {
               amalyth.stripFor(Boolean.parseBoolean(value));
            }
            break;
         case "frostbite":   // the snow girl's cold: a thrust inside her hurts
            if (girl instanceof com.goonercraft.entity.SnowGirlEntity snow) {
               snow.frostbite();
            }
            break;
         case "scorch":   // the blaze girl's heat: a thrust inside her burns
            if (girl instanceof com.goonercraft.entity.BlazeGirlEntity blaze) {
               blaze.scorch();
            }
            break;
         case "villagerFollow":   // the village woman follows him to a private room (or stops)
            if (girl instanceof com.goonercraft.entity.VillagerWomanEntity woman) {
               woman.setFollowing(value);
            }
            break;
         case "shouldbeattargetpos":
            girl.getEntityData().set(BaseGirlEntity.IS_ANCHORED, Boolean.valueOf(value));
            break;
         default:
            break;
      }
   }
}
