package com.goonercraft.girl;

import com.goonercraft.entity.BaseGirlEntity;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.neoforged.neoforge.registries.DeferredHolder;

/// One girl type: everything the code needs to know about her that isn't content (see [GirlTypes] for what lives
/// where). Built once per girl in [GirlTypes]; the lists that used to name every girl (Gender Fluid's picker, the
/// LewdHearts, the story, the reskin folders, the structure command, the elemental condoms, [com.goonercraft.entity.NpcType])
/// read these fields. Client-only facts (her renderer, her x-ray preset) are in `client.girl.ClientGirlTypes`, by the
/// same [#id].
public final class GirlType<T extends BaseGirlEntity> {
   /// What she does for the portal seal: her LewdHeart is one of the four the Ember Lighter needs (`STORY`), or one of
   /// the "one of these" bond hearts (`BOND`), or she has none.
   public enum Heart {
      NONE,
      STORY,
      BOND
   }

   /// Her entity id path (`goonercraft:<id>`): also the folder of her scene, character and dialogue files and her
   /// lang keys. Saved in worlds: never change it.
   public final String id;
   public final Class<T> entityClass;
   final EntityType.EntityFactory<T> factory;
   public final MobCategory category;
   /// The 1.12 numeric entity id (the [com.goonercraft.entity.NpcType] number for the 1.12 girls, `91000xx` for the new
   /// ones). Not used by the registration any more; kept as the girl's old number.
   public final int legacyId;
   /// Spawn egg colours, or null: no spawn egg (Allie comes from her lamp, the kobold from her egg).
   final int[] egg;
   final Supplier<AttributeSupplier.Builder> attributes;
   /// Her folder under `geckolib/models`, `geckolib/animations` and `textures/entity` (`snow` for `snow_girl`). The
   /// character file's `animation_group` names the same folder (content; this is the code's copy, needed before any
   /// data is loaded: the reskin scanner, the x-ray's folder names).
   public final String assetFolder;
   /// Spawns on her own (biome modifier in `data/goonercraft/neoforge/biome_modifier/`): registers her spawn placement.
   public final boolean naturalSpawn;
   public final Heart heart;
   /// `fire` (burns him, burns up normal condoms), `ice` (freezes him, shatters them) or null: [com.goonercraft.entity.CondomElements].
   public final String element;
   /// Position in Gender Fluid's picker, or -1: not offered.
   public final int genderFluidOrder;
   /// Position in `/goonstructure`'s list (her house template `data/goonercraft/structure/<id>.nbt`), or -1: none.
   public final int structureOrder;
   /// Folder names a reskin pack may use for her (`assets/goonercraft/geo/<folder>/`), with their position in the
   /// reskin browser's chips.
   final List<Reskin> reskins;

   DeferredHolder<EntityType<?>, EntityType<T>> holder;

   record Reskin(int order, String folder) {
   }

   private GirlType(Builder<T> b) {
      this.id = b.id;
      this.entityClass = b.entityClass;
      this.factory = b.factory;
      this.category = b.category;
      this.legacyId = b.legacyId;
      this.egg = b.egg;
      this.attributes = b.attributes;
      this.assetFolder = b.assetFolder == null ? b.id : b.assetFolder;
      this.naturalSpawn = b.naturalSpawn;
      this.heart = b.heart;
      this.element = b.element;
      this.genderFluidOrder = b.genderFluidOrder;
      this.structureOrder = b.structureOrder;
      this.reskins = List.copyOf(b.reskins);
   }

   /// Her entity type (after registration).
   public EntityType<T> get() {
      return this.holder.get();
   }

   public DeferredHolder<EntityType<?>, EntityType<T>> holder() {
      return this.holder;
   }

   /// Called once by [com.goonercraft.entity.GoonerCraftEntities#registerEntities] with her registered entity type.
   public void bind(DeferredHolder<EntityType<?>, EntityType<T>> holder) {
      if (this.holder != null) {
         throw new IllegalStateException("girl type " + this.id + " registered twice");
      }

      this.holder = holder;
   }

   public boolean hasSpawnEgg() {
      return this.egg != null;
   }

   public int eggPrimary() {
      return this.egg[0];
   }

   public int eggSecondary() {
      return this.egg[1];
   }

   public Supplier<AttributeSupplier.Builder> attributes() {
      return this.attributes;
   }

   public EntityType.EntityFactory<T> factory() {
      return this.factory;
   }

   @Override
   public String toString() {
      return this.id;
   }

   static <T extends BaseGirlEntity> Builder<T> builder(String id, Class<T> entityClass, EntityType.EntityFactory<T> factory,
      Supplier<AttributeSupplier.Builder> attributes, int legacyId) {
      return new Builder<>(id, entityClass, factory, attributes, legacyId);
   }

   static final class Builder<T extends BaseGirlEntity> {
      final String id;
      final Class<T> entityClass;
      final EntityType.EntityFactory<T> factory;
      final Supplier<AttributeSupplier.Builder> attributes;
      final int legacyId;
      MobCategory category = MobCategory.CREATURE;
      int[] egg;
      String assetFolder;
      boolean naturalSpawn;
      Heart heart = Heart.NONE;
      String element;
      int genderFluidOrder = -1;
      int structureOrder = -1;
      final List<Reskin> reskins = new ArrayList<>();

      Builder(String id, Class<T> entityClass, EntityType.EntityFactory<T> factory, Supplier<AttributeSupplier.Builder> attributes, int legacyId) {
         this.id = id;
         this.entityClass = entityClass;
         this.factory = factory;
         this.attributes = attributes;
         this.legacyId = legacyId;
      }

      Builder<T> category(MobCategory category) {
         this.category = category;
         return this;
      }

      Builder<T> egg(int primary, int secondary) {
         this.egg = new int[] {primary, secondary};
         return this;
      }

      Builder<T> assets(String folder) {
         this.assetFolder = folder;
         return this;
      }

      Builder<T> naturalSpawn() {
         this.naturalSpawn = true;
         return this;
      }

      Builder<T> heart(Heart heart) {
         this.heart = heart;
         return this;
      }

      Builder<T> element(String element) {
         this.element = element;
         return this;
      }

      Builder<T> genderFluid(int order) {
         this.genderFluidOrder = order;
         return this;
      }

      Builder<T> structure(int order) {
         this.structureOrder = order;
         return this;
      }

      /// A reskin folder name for her at this chip position (her id, and her asset folder where it differs).
      Builder<T> reskin(int order, String folder) {
         this.reskins.add(new Reskin(order, folder));
         return this;
      }

      GirlType<T> build() {
         return new GirlType<>(this);
      }
   }
}
