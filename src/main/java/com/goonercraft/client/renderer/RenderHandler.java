package com.goonercraft.client.renderer;

import com.goonercraft.client.girl.ClientGirlTypes;
import com.goonercraft.client.model.CustomModelEntityModel;
import com.goonercraft.client.model.HorseAnatomy;
import com.goonercraft.client.model.KoboldEggModel;
import com.goonercraft.entity.GoonerCraftEntities;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.equine.Horse;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;

/**
 * Registers all entity renderers with the RenderManager (CLIENT). The girls' renderers are in
 * {@link ClientGirlTypes} (one entry per girl type); the other entities' here.
 */
public class RenderHandler {
   /// Renderer constructors take the [net.minecraft.client.renderer.entity.EntityRendererProvider.Context] first,
   /// followed by the same arguments as in 1.12 (model, offset).
   public static void register(EntityRenderersEvent.RegisterRenderers event) {
      ClientGirlTypes.register(event);
      net.neoforged.neoforge.common.NeoForge.EVENT_BUS.register(new com.goonercraft.client.renderer.AmalythVfx());   // her fight effects
      net.neoforged.neoforge.common.NeoForge.EVENT_BUS.register(new com.goonercraft.client.renderer.AmalythEffects());   // her magic circles, her breath
      net.neoforged.neoforge.common.NeoForge.EVENT_BUS.register(new com.goonercraft.client.renderer.BossFxRenderer());   // both bosses' attack warnings, shake, sparks
      event.registerEntityRenderer(GoonerCraftEntities.KoboldEggEntity.get(), ctx -> new KoboldEggRenderer(ctx, new KoboldEggModel()));
      event.registerEntityRenderer(GoonerCraftEntities.SelfEntity.get(),
         ctx -> new com.goonercraft.client.renderer.SelfRenderer(ctx, new com.goonercraft.client.model.SelfModel(), 0.0));
      event.registerEntityRenderer(GoonerCraftEntities.LunaHookEntity.get(), LunaHookRenderer::new);
      event.registerEntityRenderer(GoonerCraftEntities.CustomModelEntity.get(), ctx -> new CustomModelRenderer(ctx, new CustomModelEntityModel()));
      event.registerEntityRenderer(GoonerCraftEntities.EnergyBallEntity.get(), EnergyBallRenderer::new);
      // reskins every horse (HorseAnatomy); vanilla's HorseRenderer has no HORSE constant to key off any more, only the registry
      @SuppressWarnings("unchecked")
      EntityType<Horse> horse = (EntityType<Horse>)BuiltInRegistries.ENTITY_TYPE.getValue(Identifier.withDefaultNamespace("horse"));
      event.registerEntityRenderer(horse, HorseAnatomyRenderer::new);
   }

   /// [HorseAnatomy]'s extra body layer (its own model id, so vanilla's [net.minecraft.client.model.geom.ModelLayers#HORSE]
   /// stays untouched for anything still baking it - the markings/armor/saddle layers above do).
   public static void registerLayers(EntityRenderersEvent.RegisterLayerDefinitions event) {
      event.registerLayerDefinition(HorseAnatomy.LAYER, HorseAnatomy::createBodyLayer);
   }
}
