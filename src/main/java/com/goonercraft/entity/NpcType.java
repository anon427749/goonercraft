package com.goonercraft.entity;

import com.goonercraft.girl.GirlType;
import com.goonercraft.girl.GirlTypes;
import com.goonercraft.util.Reference;
import net.minecraft.world.entity.Entity;

/**
 * <b>Role.</b> The 1.12 girl types by their old names: the constant names are
 * saved (NpcNamesData, the server whitelist's girl names), so they stay.
 * Class and numeric id come from the girl registry ({@link GirlTypes}).
 * {@link #getNpcType(Entity)}
 * resolves the type of any girl entity; the type names are used by
 * the "goonercraft:GirlSpecific" / "goonercraft:CustomModel"
 * per-player data keys (suffixed with the npc type name).
 * A new girl gets no constant here: only the 1.12 girls have one.
 * <p>
 * <b>Pitfalls.</b> The {@code npcID} values ({@code GirlType.legacyId}) are the
 * old 1.12 entity ids: do not renumber. {@link #getNpcTypeByName(String)} falls back
 * to {@link #JENNY} for unknown names. {@link #MANGLELIE} is NPC-only
 * ({@code isNpcOnly}); KOBOLD and GOBLIN set {@code hasSpecifics}.
 */
public enum NpcType {
   JENNY(GirlTypes.JENNY, false, false),
   ELLIE(GirlTypes.ELLIE, false, false),
   BIA(GirlTypes.BIA, false, false),
   SLIME(GirlTypes.SLIME, false, false),
   BEE(GirlTypes.BEE, false, false),
   ALLIE(GirlTypes.ALLIE, false, false),
   LUNA(GirlTypes.LUNA, false, false),
   KOBOLD(GirlTypes.KOBOLD, false, true),
   GOBLIN(GirlTypes.GOBLIN, false, true),
   GALATH(GirlTypes.GALATH, false, false),
   MANGLELIE(GirlTypes.MANGLELIE);

   public final int npcID;
   public final Class<? extends BaseGirlEntity> npcClass;
   public final boolean isNpcOnly;
   public final int editorID;
   public final boolean hasSpecifics;

   NpcType(GirlType<?> girl, boolean isNpcOnly, boolean hasSpecifics) {
      this.npcID = girl.legacyId;
      this.npcClass = girl.entityClass;
      this.isNpcOnly = isNpcOnly;
      this.hasSpecifics = hasSpecifics;
      this.editorID = Reference.EDITOR_ID_COUNTER++;
   }

   NpcType(GirlType<?> girl) {
      this(girl, true, false);
   }

   public static NpcType getNpcTypeByName(String name) {
      for (NpcType type : values()) {
         if (type.toString().equalsIgnoreCase(name)) {
            return type;
         }
      }

      return JENNY;
   }

   public static NpcType getNpcType(Entity entity) {
      if (!(entity instanceof BaseGirlEntity)) {
         return null;
      }

      BaseGirlEntity girl = (BaseGirlEntity)entity;
      Class clazz = girl.getClass();

      for (NpcType type : values()) {
         if (clazz.equals(type.npcClass)) {
            return type;
         }
      }

      return null;
   }

}
