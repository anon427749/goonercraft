package com.goonercraft.potion;

import com.goonercraft.PortRegistries;
import com.goonercraft.item.DickSlot;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectCategory;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.alchemy.Potion;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.entity.living.MobEffectEvent;
import net.neoforged.neoforge.registries.DeferredHolder;

/// The Warden form (idea 2026-11-02): the Warden potion turns the player into a Warden for a while. Brewed from a
/// mundane potion and an echo shard (`data/goonercraft/recipe/brewing/warden_potion.json`; gunpowder and dragon's breath
/// make the splash and lingering ones).
///  - Turning (and turning back) plays a short transformation: the Warden's emerge rumble and roar, a burst of sculk
///    souls and a sonic boom puff around him, a few seconds of darkness.
///  - While it lasts he is drawn as a Warden ([WardenFormClient]) and the girls offer their Warden scenes instead of
///    the normal ones (scene files with `"form": "warden"`, [com.goonercraft.entity.GirlScenes#bookable]); in
///    those she wears the Warden pack, so the pack's Warden is her partner.
///  - No condom fits him: a worn one comes off into his inventory and none can be put on, so he can get girls pregnant.
public class WardenForm extends MobEffect {
   public static DeferredHolder<MobEffect, MobEffect> WARDEN_FORM;
   public static DeferredHolder<Potion, Potion> POTION_TYPE;
   /// How long one potion lasts (ticks): five minutes.
   static final int DURATION = 6000;

   public WardenForm() {
      super(MobEffectCategory.NEUTRAL, 0x0F4C5C);
   }

   public static void register() {
      WARDEN_FORM = PortRegistries.MOB_EFFECTS.register("warden_form", WardenForm::new);
      POTION_TYPE = PortRegistries.POTIONS.register("warden_potion", () -> new Potion("warden_potion", new MobEffectInstance(WARDEN_FORM, DURATION)));
   }

   /// Whether this player is a Warden right now (both sides; the client knows its own player's effects).
   public static boolean active(Player player) {
      return WARDEN_FORM != null && player != null && player.hasEffect(WARDEN_FORM);
   }

   @SubscribeEvent
   public void onAdded(MobEffectEvent.Added event) {
      if (event.getEntity() instanceof ServerPlayer player && event.getEffectInstance().is(WARDEN_FORM) && event.getOldEffectInstance() == null) {
         transform(player, true);
         ItemStack condom = DickSlot.worn(player);
         if (!condom.isEmpty()) {   // no condom fits a Warden
            DickSlot.wear(player, ItemStack.EMPTY);
            if (!player.getInventory().add(condom)) {
               player.spawnAtLocation((ServerLevel)player.level(), condom);
            }

            player.sendOverlayMessage(Component.translatable("goonercraft.warden.condom_off"));
         }
      }
   }

   @SubscribeEvent
   public void onExpired(MobEffectEvent.Expired event) {
      if (event.getEntity() instanceof ServerPlayer player && event.getEffectInstance() != null && event.getEffectInstance().is(WARDEN_FORM)) {
         transform(player, false);
      }
   }

   @SubscribeEvent
   public void onRemoved(MobEffectEvent.Remove event) {
      if (event.getEntity() instanceof ServerPlayer player && event.getEffectInstance() != null && event.getEffectInstance().is(WARDEN_FORM)) {
         transform(player, false);
      }
   }

   /// The transformation: rumble and roar (or the dig-down sound turning back), sculk souls and a sonic boom puff,
   /// darkness for a moment.
   static void transform(ServerPlayer player, boolean into) {
      ServerLevel level = (ServerLevel)player.level();
      double x = player.getX();
      double y = player.getY();
      double z = player.getZ();
      if (into) {
         level.playSound(null, x, y, z, SoundEvents.WARDEN_EMERGE, SoundSource.PLAYERS, 1.0F, 1.1F);
         level.playSound(null, x, y, z, SoundEvents.WARDEN_ROAR, SoundSource.PLAYERS, 0.8F, 1.0F);
         player.addEffect(new MobEffectInstance(MobEffects.DARKNESS, 60, 0, false, false));
      } else {
         level.playSound(null, x, y, z, SoundEvents.WARDEN_DIG, SoundSource.PLAYERS, 0.8F, 1.3F);
      }

      level.sendParticles(ParticleTypes.SCULK_SOUL, x, y + 1.0, z, 40, 0.6, 1.0, 0.6, 0.05);
      level.sendParticles(ParticleTypes.SONIC_BOOM, x, y + 1.2, z, 1, 0.0, 0.0, 0.0, 0.0);
   }
}
