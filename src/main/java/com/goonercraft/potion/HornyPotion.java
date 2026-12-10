package com.goonercraft.potion;

import com.goonercraft.PortRegistries;
import com.goonercraft.compat.PortIds;
import com.goonercraft.entity.ai.GirlAiBase;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectCategory;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.item.alchemy.Potion;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.tick.EntityTickEvent;
import net.neoforged.neoforge.registries.DeferredHolder;

/// The horny potion (effect + potion type; registry holders, so [#HORNY_POTION] / [#POTION_TYPE] go straight into the
/// 26.3 effect APIs).
///
/// Since the potion rework (2026-11-01, roadmap 6) it no longer turns the player into a girl. Drunk, it pays for **one**
/// service: the next paid menu option is free (no items taken), the potion is used up and the girl skips her PAYMENT
/// step - see `GirlInventoryScreen.actionPerformed`, `UseHornyPotionPacket`, `BaseGirlEntity.servesFree()`. Lasts
/// 3 minutes if unused.
/// Thrown or splashed it works like in 1.12: girls under it serve for free too, slimes and bees get horny, villagers and
/// animals breed, a snowman turns into the snow girl (`SnowGolemConversion`).
///
/// Brewing (data, `data/goonercraft/recipe/brewing/horny_*.json`): a mundane potion + a used condom; the loads in it set
/// how long it lasts ([#STRENGTHS]: 1 load 1:30, 2 loads 3:00, 3 loads 5:00, 4 loads 8:00). Gunpowder -> splash,
/// dragon's breath -> lingering.
public class HornyPotion extends MobEffect {
   public static DeferredHolder<MobEffect, MobEffect> HORNY_POTION;
   public static DeferredHolder<Potion, Potion> POTION_TYPE;
   /// Every strength, by the loads in the condom it was brewed with (1..4): how long it lasts unused. Index 1 is
   /// [#POTION_TYPE] (`horny_potion`, the 2 load one, kept so existing bottles stay).
   public static final java.util.List<DeferredHolder<Potion, Potion>> STRENGTHS = new java.util.ArrayList<>();
   public static final String[] STRENGTH_IDS = {"short_horny_potion", "horny_potion", "long_horny_potion", "very_long_horny_potion"};
   static final int[] STRENGTH_TICKS = {1800, 3600, 6000, 9600};
   /// Old `setPotionName(name)`: the translation key of the effect.
   private final String portName;

   public HornyPotion() {
      this("", false, 0, 0, 0);
   }

   public HornyPotion(String name, boolean isBadEffect, int liquidColor, int iconX, int iconY) {
      // its particles: a few small pink hearts (not the potion swirl)
      super(isBadEffect ? MobEffectCategory.HARMFUL : MobEffectCategory.BENEFICIAL, liquidColor,
         instance -> com.goonercraft.PortRegistries.HORNY_PARTICLE.get());
      this.portName = name;
      // 1.12 setIconIndex(iconX, iconY) picked the icon from the old effect atlas; 26.3 uses the sprite
      // textures/mob_effect/<registry path>.png instead.
   }

   @Override
   public String getDescriptionId() {
      return this.portName == null || this.portName.isEmpty() ? super.getDescriptionId() : this.portName;
   }

   public static void register() {
      // 1.12 registry name: new ResourceLocation(modid + ":" + name)
      HORNY_POTION = PortRegistries.MOB_EFFECTS.register(PortIds.of("goonercraft:" + "horny potion").getPath(), () -> new HornyPotion("horny potion", false, 16736968, 0, 0));
      for (int i = 0; i < STRENGTH_IDS.length; i++) {
         String id = STRENGTH_IDS[i];
         int ticks = STRENGTH_TICKS[i];
         STRENGTHS.add(PortRegistries.POTIONS.register(id, () -> new Potion(
            "horny_potion", new MobEffectInstance(HORNY_POTION, ticks, 0, false, false, true), new MobEffectInstance(MobEffects.NAUSEA, 200, 1))));
      }

      POTION_TYPE = STRENGTHS.get(1);
   }

   // 1.12 LivingUpdateEvent → EntityTickEvent.Pre
   @SubscribeEvent
   public void onLivingUpdate(EntityTickEvent.Pre event) {
      if (event.getEntity() instanceof Villager) {
         Villager villager = (Villager)event.getEntity();
         if (villager.hasEffect(HORNY_POTION)) {
            villager.goalSelector.addGoal(2, new GirlAiBase(villager));
            villager.removeEffect(HORNY_POTION);
         }
      }

      if (event.getEntity() instanceof Animal) {
         Animal animal = (Animal)event.getEntity();
         if (animal.hasEffect(HORNY_POTION)) {
            if (animal.getAge() >= 0) {
               animal.setAge(0);
               animal.resetLove();
               animal.setInLove(animal.level().getNearestPlayer(animal, 30.0));
            }

            animal.removeEffect(HORNY_POTION);
         }
      }
   }

}
