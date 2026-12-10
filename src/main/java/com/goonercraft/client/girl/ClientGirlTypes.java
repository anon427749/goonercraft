package com.goonercraft.client.girl;

import com.goonercraft.client.model.AllieNpcModel;
import com.goonercraft.client.model.BeeNpcModel;
import com.goonercraft.client.model.BiaNpcModel;
import com.goonercraft.client.model.BlazeGirlModel;
import com.goonercraft.client.model.CatNpcModel;
import com.goonercraft.client.model.ChildNpcModel;
import com.goonercraft.client.model.EllieNpcModel;
import com.goonercraft.client.model.AmberModel;
import com.goonercraft.client.model.ElliotModel;
import com.goonercraft.client.model.EnderwomanModel;
import com.goonercraft.client.model.GalathNpcModel;
import com.goonercraft.client.model.GoblinNpcModel;
import com.goonercraft.client.model.JennyNpcModel;
import com.goonercraft.client.model.KoboldNpcModel;
import com.goonercraft.client.model.ManglelieNpcModel;
import com.goonercraft.client.model.OutfitGirlModel;
import com.goonercraft.client.model.SlimeNpcModel;
import com.goonercraft.client.model.SnowGirlModel;
import com.goonercraft.client.model.VillagerWomanModel;
import com.goonercraft.client.renderer.AllieRenderer;
import com.goonercraft.client.renderer.BeeRenderer;
import com.goonercraft.client.renderer.BiaRenderer;
import com.goonercraft.client.renderer.BlazeGirlRenderer;
import com.goonercraft.client.renderer.EllieRenderer;
import com.goonercraft.client.renderer.GalathRenderer;
import com.goonercraft.client.renderer.GlowGirlRenderer;
import com.goonercraft.client.renderer.GoblinRenderer;
import com.goonercraft.client.renderer.JennyRenderer;
import com.goonercraft.client.renderer.KoboldRenderer;
import com.goonercraft.client.renderer.LunaRenderer;
import com.goonercraft.client.renderer.ManglelieRenderer;
import com.goonercraft.client.renderer.OutfitGirlRenderer;
import com.goonercraft.client.renderer.SlimeRenderer;
import com.goonercraft.compat.PortIds;
import com.goonercraft.entity.BaseGirlEntity;
import com.goonercraft.girl.GirlType;
import com.goonercraft.girl.GirlTypes;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.world.entity.EntityType;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;

/// CLIENT: the client half of the girl registry ([GirlTypes]), by the same id: her renderer (model and shadow / offset
/// constant) and her x-ray preset and skin. [#register] fails loudly for a girl type without a renderer.
public final class ClientGirlTypes {
   /// What the client knows of one girl type.
   private record Entry(EntityRendererProvider<?> renderer, String xrayPreset, int xraySkin) {
   }

   private static final Map<String, Entry> ENTRIES = new HashMap<>();

   static {
      // Renderer constructors take the Context first, then the same arguments as in 1.12 (model, offset).
      girl(GirlTypes.JENNY, ctx -> new JennyRenderer(ctx, new JennyNpcModel(), -0.15));
      girl(GirlTypes.ELLIE, ctx -> new EllieRenderer(ctx, new EllieNpcModel(), 0.05));
      girl(GirlTypes.SLIME, ctx -> new SlimeRenderer(ctx, new SlimeNpcModel(), -0.2));
      girl(GirlTypes.SNOW_GIRL, ctx -> new SlimeRenderer(ctx, new SnowGirlModel(), -0.2));
      girl(GirlTypes.BLAZE_GIRL, ctx -> new BlazeGirlRenderer(ctx, new BlazeGirlModel(), 0.05));
      // eyes, hair ends, trims shine; her x-ray is Jenny's (human), with her own skin
      girl(GirlTypes.ENDERWOMAN, ctx -> new GlowGirlRenderer<>(ctx, new EnderwomanModel(), 0.05,
         PortIds.of("goonercraft", "textures/entity/ender/ender_glow.png")), "jenny", 0xded4e8);
      girl(GirlTypes.VILLAGER_WOMAN, ctx -> new OutfitGirlRenderer<>(ctx,
         new VillagerWomanModel("villTop", "villShoulderL", "villShoulderR", "villBlouse", "villPuffL", "villPuffR", "villCorset",
            "villSkirt", "villApron", "villApron2", "villBootL", "villBootR"), -0.1), null, 0xe2b18e);
      girl(GirlTypes.AMALYTH, ctx -> new OutfitGirlRenderer<>(ctx,
         new OutfitGirlModel("amalyth", "braBoobL", "braBoobR", "slip", "amaBandeau", "amaWaist", "amaCupL", "amaCupR"), 0.1), null, 0xa898de);
      girl(GirlTypes.BIA, ctx -> new BiaRenderer(ctx, new BiaNpcModel(), -0.4));
      girl(GirlTypes.BEE, ctx -> new BeeRenderer(ctx, new BeeNpcModel(), -0.4));
      girl(GirlTypes.LUNA, ctx -> new LunaRenderer<>(ctx, new CatNpcModel(), -0.4));
      girl(GirlTypes.ALLIE, ctx -> new AllieRenderer(ctx, new AllieNpcModel(), -0.4));
      girl(GirlTypes.KOBOLD, ctx -> new KoboldRenderer(ctx, new KoboldNpcModel(), -0.4));
      girl(GirlTypes.GOBLIN, ctx -> new GoblinRenderer(ctx, new GoblinNpcModel(), -0.6));
      girl(GirlTypes.GALATH, ctx -> new GalathRenderer(ctx, new GalathNpcModel(), -0.05));
      girl(GirlTypes.MANGLELIE, ctx -> new ManglelieRenderer(ctx, new ManglelieNpcModel(), -0.05));
      girl(GirlTypes.ELLIOT, ctx -> new OutfitGirlRenderer<>(ctx, new ElliotModel(), -0.15), null, 0xf1c9a5);
      girl(GirlTypes.AMBER, ctx -> new OutfitGirlRenderer<>(ctx, new AmberModel(), -0.15), null, 0xf4c39a);
      // The nine daughters: Luna's renderer, each on her own baked Luna-rig model/texture/animation folder.
      girl(GirlTypes.JENNY_CHILD, ctx -> new LunaRenderer<>(ctx, new ChildNpcModel("jenny_child"), -0.4));
      girl(GirlTypes.ELLIE_CHILD, ctx -> new LunaRenderer<>(ctx, new ChildNpcModel("ellie_child"), -0.4));
      girl(GirlTypes.BIA_CHILD, ctx -> new LunaRenderer<>(ctx, new ChildNpcModel("bia_child"), -0.4));
      girl(GirlTypes.AMBER_CHILD, ctx -> new LunaRenderer<>(ctx, new ChildNpcModel("amber_child"), -0.4));
      girl(GirlTypes.BLAZE_GIRL_CHILD, ctx -> new LunaRenderer<>(ctx, new ChildNpcModel("blaze_girl_child"), -0.4));
      girl(GirlTypes.SLIME_CHILD, ctx -> new LunaRenderer<>(ctx, new ChildNpcModel("slime_child"), -0.4));
      girl(GirlTypes.SNOW_GIRL_CHILD, ctx -> new LunaRenderer<>(ctx, new ChildNpcModel("snow_girl_child"), -0.4));
      girl(GirlTypes.ENDERWOMAN_CHILD, ctx -> new LunaRenderer<>(ctx, new ChildNpcModel("enderwoman_child"), -0.4));
      girl(GirlTypes.VILLAGER_WOMAN_CHILD, ctx -> new LunaRenderer<>(ctx, new ChildNpcModel("villager_woman_child"), -0.4));
   }

   private ClientGirlTypes() {
   }

   private static <T extends BaseGirlEntity> void girl(GirlType<T> type, EntityRendererProvider<T> renderer) {
      girl(type, renderer, null, -1);
   }

   /// `xrayPreset`: the x-ray anatomy she borrows (`XrayCfg` preset name), null for her own (her id). `xraySkin`: the
   /// skin colour her texture shows when a scene borrows another girl's anatomy, -1 for the preset's.
   private static <T extends BaseGirlEntity> void girl(GirlType<T> type, EntityRendererProvider<T> renderer, String xrayPreset, int xraySkin) {
      if (ENTRIES.put(type.id, new Entry(renderer, xrayPreset == null ? type.id : xrayPreset, xraySkin)) != null) {
         throw new IllegalStateException("two client entries for girl type " + type.id);
      }
   }

   /// Registers every girl type's renderer (from `RenderHandler`).
   @SuppressWarnings({"unchecked", "rawtypes"})
   public static void register(EntityRenderersEvent.RegisterRenderers event) {
      for (GirlType<?> type : GirlTypes.all()) {
         Entry entry = ENTRIES.get(type.id);
         if (entry == null) {
            throw new IllegalStateException("girl type " + type.id + " has no renderer in ClientGirlTypes");
         }

         event.registerEntityRenderer((EntityType)type.get(), (EntityRendererProvider)entry.renderer);
      }
   }

   /// The x-ray preset for an x-ray block's `girl` (a girl id or her asset folder: `cat` is Luna); a name that is no
   /// girl stays as it is (a preset by name, or the default).
   public static String xrayPreset(String girl) {
      GirlType<?> type = GirlTypes.byName(girl);
      Entry entry = type == null ? null : ENTRIES.get(type.id);
      return entry == null ? girl : entry.xrayPreset;
   }

   /// The skin colour her own texture shows (a scene that borrows another girl's anatomy keeps her own skin), or -1.
   public static int xraySkin(String id) {
      Entry entry = ENTRIES.get(id);
      return entry == null ? -1 : entry.xraySkin;
   }
}
