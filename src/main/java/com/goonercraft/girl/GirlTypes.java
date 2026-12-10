package com.goonercraft.girl;

import com.goonercraft.entity.AllieEntity;
import com.goonercraft.entity.AmalythEntity;
import com.goonercraft.entity.BaseGirlEntity;
import com.goonercraft.entity.AmberEntity;
import com.goonercraft.entity.AmberChildEntity;
import com.goonercraft.entity.ElliotEntity;
import com.goonercraft.entity.BeeEntity;
import com.goonercraft.entity.BiaEntity;
import com.goonercraft.entity.BiaChildEntity;
import com.goonercraft.entity.BlazeGirlEntity;
import com.goonercraft.entity.BlazeGirlChildEntity;
import com.goonercraft.entity.EllieEntity;
import com.goonercraft.entity.EllieChildEntity;
import com.goonercraft.entity.EnderwomanEntity;
import com.goonercraft.entity.EnderwomanChildEntity;
import com.goonercraft.entity.GalathEntity;
import com.goonercraft.entity.GoblinEntity;
import com.goonercraft.entity.JennyEntity;
import com.goonercraft.entity.JennyChildEntity;
import com.goonercraft.entity.KoboldEntity;
import com.goonercraft.entity.LunaEntity;
import com.goonercraft.entity.ManglelieEntity;
import com.goonercraft.entity.SlimeEntity;
import com.goonercraft.entity.SlimeChildEntity;
import com.goonercraft.entity.SnowGirlEntity;
import com.goonercraft.entity.SnowGirlChildEntity;
import com.goonercraft.entity.VillagerWomanEntity;
import com.goonercraft.entity.VillagerWomanChildEntity;
import com.goonercraft.girl.GirlType.Heart;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;
import java.util.function.ToIntFunction;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.MobCategory;

/// The girl registry (RESTRUCTURE phase 5): one entry per girl type, in registration order. Adding a girl:
/// `docs/ADDING_A_GIRL.md`.
///
/// What lives where:
///  - **here (code facts, needed before any data is loaded, or saved in worlds):** her id, entity class and factory,
///    attributes, mob category, old numeric id, spawn egg colours, asset folder, natural spawn placement, her
///    LewdHeart (an item: items register at mod construction, before data packs), her element (condom rules), whether
///    Gender Fluid offers her, her `/goonstructure` house, her reskin folder names. Each list that used to name the
///    girls is a query below; a list that only had some of them is a field on the type, and its order (where the old
///    list had its own) is a position in that field.
///  - **`client.girl.ClientGirlTypes` (client only, same id):** her renderer and model, her x-ray preset and skin.
///  - **data (content, `data/goonercraft/`):** name, index order and chapter, animation group, fertility, services and
///    prices (`characters/<id>.json`), scenes (`scenes/<id>/`), dialogue (`dialogue/<id>.json`), natural spawn biomes
///    (`neoforge/biome_modifier/`); lang `character.<id>.*`; sounds `girls.<name>.*`.
///  - **still in her own Java:** her behaviour (menus, hooks, AI), including the `instanceof <Girl>Entity` checks of
///    girls that act on each other (Galath and Manglelie, the kobold tribe, the goblins).
public final class GirlTypes {
   private static final List<GirlType<?>> ALL = new ArrayList<>();
   private static final Map<String, GirlType<?>> BY_ID = new LinkedHashMap<>();

   public static final GirlType<JennyEntity> JENNY = add(GirlType.builder("jenny", JennyEntity.class, JennyEntity::new, JennyEntity::createAttributes, 177013)
      .egg(3286592, 12655237).heart(Heart.STORY).genderFluid(0).structure(0).reskin(0, "jenny"));
   public static final GirlType<EllieEntity> ELLIE = add(GirlType.builder("ellie", EllieEntity.class, EllieEntity::new, EllieEntity::createAttributes, 228922)
      .egg(1447446, 9961472).heart(Heart.STORY).genderFluid(1).structure(2).reskin(1, "ellie"));
   public static final GirlType<SlimeEntity> SLIME = add(GirlType.builder("slime", SlimeEntity.class, SlimeEntity::new, SlimeEntity::createAttributes, 168597)
      .egg(13167780, 8244330).naturalSpawn().genderFluid(6).reskin(9, "slime"));
   public static final GirlType<SnowGirlEntity> SNOW_GIRL = add(GirlType.builder("snow_girl", SnowGirlEntity.class, SnowGirlEntity::new,
      SnowGirlEntity::createAttributes, 9100001).egg(15988735, 15301888).assets("snow").naturalSpawn().element("ice").genderFluid(13));
   public static final GirlType<BlazeGirlEntity> BLAZE_GIRL = add(GirlType.builder("blaze_girl", BlazeGirlEntity.class, BlazeGirlEntity::new,
      BlazeGirlEntity::createAttributes, 9100002).egg(16167425, 16775294).assets("blaze").naturalSpawn().element("fire").genderFluid(11));
   public static final GirlType<EnderwomanEntity> ENDERWOMAN = add(GirlType.builder("enderwoman", EnderwomanEntity.class, EnderwomanEntity::new,
      EnderwomanEntity::createAttributes, 9100003).egg(1447446, 13396991).assets("ender").naturalSpawn().genderFluid(12));
   public static final GirlType<VillagerWomanEntity> VILLAGER_WOMAN = add(GirlType.builder("villager_woman", VillagerWomanEntity.class, VillagerWomanEntity::new,
      VillagerWomanEntity::createAttributes, 9100004).egg(7883578, 4757054).assets("villager").naturalSpawn().genderFluid(14));
   public static final GirlType<AmalythEntity> AMALYTH = add(GirlType.builder("amalyth", AmalythEntity.class, AmalythEntity::new, AmalythEntity::createAttributes, 9100005)
      .egg(1709342, 11555048).naturalSpawn());   // a boss: no Gender Fluid form (too strong)
   public static final GirlType<BiaEntity> BIA = add(GirlType.builder("bia", BiaEntity.class, BiaEntity::new, BiaEntity::createAttributes, 230053)
      .egg(7488816, 7254603).heart(Heart.STORY).genderFluid(4).structure(1).reskin(4, "bia"));
   public static final GirlType<BeeEntity> BEE = add(GirlType.builder("bee", BeeEntity.class, BeeEntity::new, BeeEntity::createAttributes, 4663354)
      .egg(16701032, 4400155).naturalSpawn().genderFluid(3).reskin(3, "bee"));
   public static final GirlType<LunaEntity> LUNA = add(GirlType.builder("luna", LunaEntity.class, LunaEntity::new, LunaEntity::createAttributes, 6816463)
      .egg(7881787, 7940422).assets("cat").heart(Heart.STORY).genderFluid(5).structure(3).reskin(8, "luna").reskin(10, "cat"));
   public static final GirlType<AllieEntity> ALLIE = add(GirlType.builder("allie", AllieEntity.class, AllieEntity::new, AllieEntity::createAttributes, 5614613)
      .heart(Heart.STORY).genderFluid(2).reskin(2, "allie"));
   public static final GirlType<KoboldEntity> KOBOLD = add(GirlType.builder("kobold", KoboldEntity.class, KoboldEntity::new, KoboldEntity::createAttributes, 5648456)
      .genderFluid(7).reskin(7, "kobold"));   // a tribe, not one girl: talks, gives no heart
   public static final GirlType<GoblinEntity> GOBLIN = add(GirlType.builder("goblin", GoblinEntity.class, GoblinEntity::new, GoblinEntity::createAttributes, 4567275)
      .egg(39424, 19456).genderFluid(8).structure(4).reskin(6, "goblin"));
   public static final GirlType<GalathEntity> GALATH = add(GirlType.builder("galath", GalathEntity.class, GalathEntity::new, GalathEntity::createAttributes, 314351)
      .category(MobCategory.MONSTER).egg(16711680, 16711680).reskin(5, "galath"));   // a boss: no Gender Fluid form (too strong)
   /// No Gender Fluid: her scenes are her part of Galath's.
   public static final GirlType<ManglelieEntity> MANGLELIE = add(GirlType.builder("manglelie", ManglelieEntity.class, ManglelieEntity::new,
      ManglelieEntity::createAttributes, 618151).category(MobCategory.AMBIENT).egg(16382457, 8485574).naturalSpawn().reskin(11, "manglelie"));   // in the Nether wastes, or born to her Galath
   /// Ellie's brother: his cherry cottage in the Cherry Grove (worldgen.ConfigWorldGenHandler).
   public static final GirlType<ElliotEntity> ELLIOT = add(GirlType.builder("elliot", ElliotEntity.class, ElliotEntity::new, ElliotEntity::createAttributes, 9100006)
      .egg(15915424, 3026486).heart(Heart.STORY).structure(5).reskin(12, "elliot").genderFluid(15));
   /// The archer, Ellie's friend: her autumn cottage in the Dappled Forest (worldgen.ConfigWorldGenHandler).
   public static final GirlType<AmberEntity> AMBER = add(GirlType.builder("amber", AmberEntity.class, AmberEntity::new, AmberEntity::createAttributes, 9100007)
      .egg(15237926, 16316664).heart(Heart.STORY).structure(6).genderFluid(16));

   // The nine daughters born via Pregnancy#bear: Luna's rig, AI and animations, each with her own baked look and id.
   // Birth only - no spawn egg, no reskin, no Lewd Heart, no Gender Fluid slot, no house, never a wild spawn.
   public static final GirlType<JennyChildEntity> JENNY_CHILD = add(GirlType.builder("jenny_child", JennyChildEntity.class, JennyChildEntity::new,
      JennyChildEntity::createAttributes, 9100008));
   public static final GirlType<EllieChildEntity> ELLIE_CHILD = add(GirlType.builder("ellie_child", EllieChildEntity.class, EllieChildEntity::new,
      EllieChildEntity::createAttributes, 9100009));
   public static final GirlType<BiaChildEntity> BIA_CHILD = add(GirlType.builder("bia_child", BiaChildEntity.class, BiaChildEntity::new,
      BiaChildEntity::createAttributes, 9100010));
   public static final GirlType<AmberChildEntity> AMBER_CHILD = add(GirlType.builder("amber_child", AmberChildEntity.class, AmberChildEntity::new,
      AmberChildEntity::createAttributes, 9100011));
   public static final GirlType<BlazeGirlChildEntity> BLAZE_GIRL_CHILD = add(GirlType.builder("blaze_girl_child", BlazeGirlChildEntity.class,
      BlazeGirlChildEntity::new, BlazeGirlChildEntity::createAttributes, 9100012));
   public static final GirlType<SlimeChildEntity> SLIME_CHILD = add(GirlType.builder("slime_child", SlimeChildEntity.class, SlimeChildEntity::new,
      SlimeChildEntity::createAttributes, 9100013));
   public static final GirlType<SnowGirlChildEntity> SNOW_GIRL_CHILD = add(GirlType.builder("snow_girl_child", SnowGirlChildEntity.class,
      SnowGirlChildEntity::new, SnowGirlChildEntity::createAttributes, 9100014));
   public static final GirlType<EnderwomanChildEntity> ENDERWOMAN_CHILD = add(GirlType.builder("enderwoman_child", EnderwomanChildEntity.class,
      EnderwomanChildEntity::new, EnderwomanChildEntity::createAttributes, 9100015));
   public static final GirlType<VillagerWomanChildEntity> VILLAGER_WOMAN_CHILD = add(GirlType.builder("villager_woman_child", VillagerWomanChildEntity.class,
      VillagerWomanChildEntity::new, VillagerWomanChildEntity::createAttributes, 9100016));

   private GirlTypes() {
   }

   private static <T extends BaseGirlEntity> GirlType<T> add(GirlType.Builder<T> builder) {
      GirlType<T> type = builder.build();
      if (BY_ID.put(type.id, type) != null) {
         throw new IllegalStateException("two girl types named " + type.id);
      }

      ALL.add(type);
      return type;
   }

   /// Every girl type, in registration order.
   public static List<GirlType<?>> all() {
      return Collections.unmodifiableList(ALL);
   }

   /// By entity id path (`snow_girl`), or null.
   public static GirlType<?> byId(String id) {
      return BY_ID.get(id);
   }

   /// By entity id path, else by asset folder (`snow`, `cat`), or null.
   public static GirlType<?> byName(String name) {
      GirlType<?> type = BY_ID.get(name);
      if (type != null || name == null) {
         return type;
      }

      for (GirlType<?> candidate : ALL) {
         if (candidate.assetFolder.equals(name)) {
            return candidate;
         }
      }

      return null;
   }

   /// Her type (by her entity id), or null (not a girl, or the player's own body).
   public static GirlType<?> of(Entity entity) {
      return entity instanceof BaseGirlEntity girl ? BY_ID.get(girl.sceneFolder()) : null;
   }

   /// Her element (`fire`, `ice`) or null.
   public static String element(BaseGirlEntity girl) {
      GirlType<?> type = of(girl);
      return type == null ? null : type.element;
   }

   // ============================================================ the lists other code reads

   /// The girls Gender Fluid's picker offers, in the picker's order.
   public static String[] genderFluidGirls() {
      return ids(t -> t.genderFluidOrder >= 0, t -> t.genderFluidOrder).toArray(String[]::new);
   }

   /// The girls who give a Lewd Heart (any five different ones make the Lewd Lighter); registration order.
   public static List<String> storyGirls() {
      return ids(t -> t.heart == Heart.STORY, t -> 0);
   }

   /// The bond girls: one of their hearts counts.
   public static List<String> bondGirls() {
      return ids(t -> t.heart == Heart.BOND, t -> 0);
   }

   /// Every girl with an LewdHeart, in recipe order (the story girls, then the bond girls).
   public static List<String> heartGirls() {
      List<String> out = new ArrayList<>(storyGirls());
      out.addAll(bondGirls());
      return out;
   }

   /// The girls with a house template for `/goonstructure`, in its order.
   public static List<String> structureGirls() {
      return ids(t -> t.structureOrder >= 0, t -> t.structureOrder);
   }

   /// Every folder name a reskin pack may target, in the reskin browser's chip order.
   public static List<String> reskinFolders() {
      List<GirlType.Reskin> all = new ArrayList<>();
      for (GirlType<?> type : ALL) {
         all.addAll(type.reskins);
      }

      all.sort(Comparator.comparingInt(GirlType.Reskin::order));
      return all.stream().map(GirlType.Reskin::folder).toList();
   }

   /// The ids of the matching types, sorted by `order` (stable: ties keep registration order).
   private static List<String> ids(Predicate<GirlType<?>> filter, ToIntFunction<GirlType<?>> order) {
      return ALL.stream().filter(filter).sorted(Comparator.comparingInt(order)).map(t -> t.id).toList();
   }
}
