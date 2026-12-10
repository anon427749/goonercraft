package com.goonercraft.mixin;

import java.util.List;
import java.util.Map;
import net.minecraft.client.model.geom.ModelPart;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/// A model part's cubes and children, for [com.goonercraft.client.fluid.ModelFluid] (it walks a posed model like
/// `ModelPart.render`, visible parts only, to know where every cube face is drawn).
@Mixin(ModelPart.class)
public interface PortModelPartAccessor {
   @Accessor("cubes")
   List<ModelPart.Cube> goonercraft$cubes();

   @Accessor("children")
   Map<String, ModelPart> goonercraft$children();
}
