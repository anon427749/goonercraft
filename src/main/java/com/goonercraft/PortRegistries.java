package com.goonercraft;

import net.minecraft.core.particles.ParticleType;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.alchemy.Potion;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

/// Every registry the mod adds entries to. Classes add their entries from their static `register()` methods
/// (called from [Main]); the registers are attached to the mod bus once all of them ran.
public final class PortRegistries {
   public static final DeferredRegister.Items ITEMS = com.goonercraft.compat.OldModId.track(DeferredRegister.createItems(Main.MODID));
   public static final DeferredRegister.Blocks BLOCKS = com.goonercraft.compat.OldModId.track(DeferredRegister.createBlocks(Main.MODID));
   public static final DeferredRegister.Entities ENTITY_TYPES = com.goonercraft.compat.OldModId.track(DeferredRegister.createEntities(Main.MODID));
   public static final DeferredRegister<SoundEvent> SOUND_EVENTS = com.goonercraft.compat.OldModId.track(DeferredRegister.create(Registries.SOUND_EVENT, Main.MODID));
   public static final DeferredRegister<MobEffect> MOB_EFFECTS = com.goonercraft.compat.OldModId.track(DeferredRegister.create(Registries.MOB_EFFECT, Main.MODID));
   public static final DeferredRegister<Potion> POTIONS = com.goonercraft.compat.OldModId.track(DeferredRegister.create(Registries.POTION, Main.MODID));
   public static final DeferredRegister<ParticleType<?>> PARTICLE_TYPES = com.goonercraft.compat.OldModId.track(DeferredRegister.create(Registries.PARTICLE_TYPE, Main.MODID));
   /// Small pink hearts drifting up round anyone horny (the horny potion's effect particles: a girl it is on, or him).
   public static final net.neoforged.neoforge.registries.DeferredHolder<ParticleType<?>, net.minecraft.core.particles.SimpleParticleType> HORNY_PARTICLE =
      PARTICLE_TYPES.register("horny", () -> new net.minecraft.core.particles.SimpleParticleType(false));
   public static final DeferredRegister<MenuType<?>> MENU_TYPES = com.goonercraft.compat.OldModId.track(DeferredRegister.create(Registries.MENU, Main.MODID));
   public static final DeferredRegister<CreativeModeTab> CREATIVE_MODE_TABS = com.goonercraft.compat.OldModId.track(DeferredRegister.create(Registries.CREATIVE_MODE_TAB, Main.MODID));
   public static final DeferredRegister.DataComponents DATA_COMPONENTS = com.goonercraft.compat.OldModId.track(DeferredRegister.createDataComponents(Registries.DATA_COMPONENT_TYPE, Main.MODID));
   /// 1.12 listed only a few items, spread over vanilla tabs (kept); this tab lists every item and spawn egg of the mod.
   public static final DeferredHolder<CreativeModeTab, CreativeModeTab> PORT_TAB = CREATIVE_MODE_TABS.register("port_tab", () -> CreativeModeTab.builder()
      .title(Component.literal(ModList.get().getModContainerById(Main.MODID).map(mod -> mod.getModInfo().getDisplayName()).orElse(Main.MODID)))
      .icon(() -> ITEMS.getEntries().iterator().next().get().getDefaultInstance())
      .displayItems((parameters, output) -> {
         for (var item : ITEMS.getEntries()) {
            output.accept(item.get());
         }

         // the condoms that only exist as variants: used ones (1-4 loads), fire / ice, every dye colour
         for (String kind : new String[]{"", "fire", "ice", "rainbow"}) {
            for (int fills = kind.isEmpty() ? 1 : 0; fills <= 4; fills++) {
               output.accept(com.goonercraft.item.CondomItem.withFills(fills, kind + "|-1"));
            }
         }

         for (net.minecraft.world.item.DyeColor dye : net.minecraft.world.item.DyeColor.values()) {
            output.accept(com.goonercraft.item.CondomItem.withFills(0, "|" + (dye.getTextureDiffuseColor() & 0xFFFFFF)));
         }

         // the mod's potions in every bottle: the horny potion's strengths and the Warden potion
         java.util.List<net.minecraft.core.Holder<net.minecraft.world.item.alchemy.Potion>> potions = new java.util.ArrayList<>(
            com.goonercraft.potion.HornyPotion.STRENGTHS);
         potions.add(com.goonercraft.genderfluid.GenderFluid.POTION_TYPE);
         potions.add(com.goonercraft.genderfluid.GenderFluid.IRIDESCENT);
         for (net.minecraft.world.item.Item bottle : new net.minecraft.world.item.Item[]{net.minecraft.world.item.Items.POTION,
               net.minecraft.world.item.Items.SPLASH_POTION, net.minecraft.world.item.Items.LINGERING_POTION}) {
            for (var potion : potions) {
               output.accept(net.minecraft.world.item.alchemy.PotionContents.createItemStack(bottle, potion));
            }
         }
      })
      .build());

   private PortRegistries() {
   }

   static void attach(IEventBus modBus) {
      ITEMS.register(modBus);
      BLOCKS.register(modBus);
      ENTITY_TYPES.register(modBus);
      SOUND_EVENTS.register(modBus);
      MOB_EFFECTS.register(modBus);
      POTIONS.register(modBus);
      PARTICLE_TYPES.register(modBus);
      MENU_TYPES.register(modBus);
      CREATIVE_MODE_TABS.register(modBus);
      DATA_COMPONENTS.register(modBus);
   }
}
