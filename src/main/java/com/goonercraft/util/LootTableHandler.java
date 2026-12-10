package com.goonercraft.util;

import com.goonercraft.compat.PortIds;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.storage.loot.LootTable;

/**
 * <b>Role.</b> Registration points for the mod's loot tables (Jenny, Ellie,
 * Slime, Bia) in {@link LootTableList}; referenced when those girls drop loot.
 * Static-only holder — no logic.
 */
public class LootTableHandler {
   public static final ResourceKey<LootTable> JENNY_TABLE = ResourceKey.create(Registries.LOOT_TABLE, PortIds.of("goonercraft", "jenny"));
   public static final ResourceKey<LootTable> ELLIE_TABLE = ResourceKey.create(Registries.LOOT_TABLE, PortIds.of("goonercraft", "ellie"));
   public static final ResourceKey<LootTable> SLIME_TABLE = ResourceKey.create(Registries.LOOT_TABLE, PortIds.of("goonercraft", "slime"));
   public static final ResourceKey<LootTable> BIA_TABLE = ResourceKey.create(Registries.LOOT_TABLE, PortIds.of("goonercraft", "bia"));
}
