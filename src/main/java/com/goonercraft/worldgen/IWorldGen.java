package com.goonercraft.worldgen;

import com.goonercraft.compat.PortSide;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;

/**
 * Interface for world-gen hooks used by ConfigWorldGenHandler.
 */
public interface IWorldGen {
   /// The overworld of the server running when this interface was first used (as in 1.12). [GirlHouseGenerator] takes the
   /// structure templates from the level it places into instead, so a later server never sees a stale level.
   ServerLevel worldServer = PortSide.level(0);
   // 1.12 also called setChunk(null) (no chunk restriction), which is the 26.3 default
   StructurePlaceSettings settings = new StructurePlaceSettings().setIgnoreEntities(false).setMirror(Mirror.NONE).setRotation(Rotation.NONE)
      .addProcessor(PortLegacyStructureProcessor.INSTANCE);   // 1.12 completed doors/plants/beds at runtime
}
