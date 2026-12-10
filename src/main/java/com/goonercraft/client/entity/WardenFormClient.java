package com.goonercraft.client.entity;

import com.goonercraft.potion.WardenForm;
import com.goonercraft.entity.BaseGirlEntity;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.monster.warden.Warden;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderPlayerEvent;

/// CLIENT: the local player drawn as a Warden while [WardenForm] lasts - a client-only Warden (no AI, silent) that
/// follows him every tick inside its own tick, so it walks, turns, flinches and swings with him (as morph mods do),
/// the vanilla player body hidden. Not shown in first person (the camera would sit inside it)
/// nor during a scene (there the girl wears the Warden pack, whose Warden is her partner).
public class WardenFormClient {
   static Warden body;

   @SubscribeEvent
   public void onClientTick(ClientTickEvent.Post event) {
      Minecraft mc = Minecraft.getInstance();
      LocalPlayer player = mc.player;
      boolean wanted = player != null && mc.level != null && WardenForm.active(player) && !player.isDeadOrDying();
      if (!wanted) {
         remove();
         return;
      }

      if (body == null || body.level() != mc.level || body.isRemoved()) {
         remove();
         body = new Warden(EntityTypes.WARDEN, mc.level) {
            // it stands where he does: never in the way of his crosshair (else he clicks his own body, not the girl)
            @Override
            public boolean isPickable() {
               return false;
            }

            @Override
            public boolean canBeHitByProjectile() {
               return false;
            }

            /// Like a morph mod's stand-in: it moves to where he is inside its own tick (after the level stored its
            /// last position), so its walk animation sees the step and plays; it turns with him, flinches when he is
            /// hurt and swings its arms when he attacks.
            @Override
            public void tick() {
               LocalPlayer him = Minecraft.getInstance().player;
               if (him != null) {
                  this.setPos(him.getX(), him.getY(), him.getZ());
                  this.setYRot(him.getYRot());
                  this.setXRot(him.getXRot());
                  if (him.isSwinging() && !this.swingSeen) {   // each swing of his starts its slam once
                     this.attackAnimationState.start(this.tickCount);
                  }

                  this.swingSeen = him.isSwinging();
               }

               super.tick();
               if (him != null) {
                  this.yBodyRot = him.yBodyRot;
                  this.yHeadRot = him.getYHeadRot();
                  this.hurtTime = him.hurtTime;
                  this.setOnGround(him.onGround());
               }
            }

            private boolean swingSeen;
         };

         body.setId(-5000 - player.getId());
         body.setNoAi(true);
         body.setSilent(true);
         mc.level.addEntity(body);
         body.snapTo(player.getX(), player.getY(), player.getZ(), player.getYRot(), player.getXRot());
         body.setYBodyRot(player.yBodyRot);
         body.setYHeadRot(player.getYHeadRot());
      }

      body.setInvisible(shownAsPlayer(mc, player));
   }

   /// Whether he is drawn as the normal player right now: first person, or in a scene (the girl's pack draws him).
   static boolean shownAsPlayer(Minecraft mc, LocalPlayer player) {
      return mc.options.getCameraType().isFirstPerson() && mc.getCameraEntity() == player || BaseGirlEntity.getActiveSceneInfo(player) != null;
   }

   static void remove() {
      if (body != null) {
         body.discard();
         body = null;
      }
   }

   /// The vanilla player body is hidden while the Warden shows him.
   @SubscribeEvent
   public void onRenderPlayer(RenderPlayerEvent.Pre<?> event) {
      Minecraft mc = Minecraft.getInstance();
      if (body != null && !body.isInvisible() && mc.player != null && event.getRenderState().id == mc.player.getId()) {
         event.setCanceled(true);
      }
   }
}
