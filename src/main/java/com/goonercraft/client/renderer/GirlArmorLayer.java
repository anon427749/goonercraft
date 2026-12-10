package com.goonercraft.client.renderer;

import com.geckolib.cache.model.cuboid.GeoCube;
import com.geckolib.cache.model.GeoQuad;
import com.geckolib.cache.model.GeoVertex;
import com.goonercraft.client.model.PortBone;
import com.goonercraft.client.model.GirlModel;
import com.goonercraft.entity.PortArmor;
import com.goonercraft.entity.BaseGirlEntity;
import com.goonercraft.entity.AbstractGirlNpcEntity;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.DyedItemColor;
import net.minecraft.world.item.equipment.EquipmentAsset;
import net.minecraft.world.item.equipment.EquipmentAssets;
import org.joml.Vector4f;

/// CLIENT: the armour a girl wears drawn on her own bones: which piece covers a bone, its material tint (the
/// texture's material columns), the netherite lookalike's UV box, and the armour pass over her custom bones.
final class GirlArmorLayer {
   private GirlArmorLayer() {
   }

   /**
    * Armor tint for {@code armor*} bones of NPC girls with an outfit: gold
    * (alpha 72/4096), iron/chain (144/4096), or leather tinted by the armor's
    * dye color. Returns the unchanged base color otherwise. The alpha encodes
    * the armor overlay strength.
    */
   static Vector4f calculateBoneArmorColor(GirlRenderer<?> renderer, String boneName, float r, float g, float b) {
      ItemStack armorStack = armorPiece(renderer, boneName);
      if (armorStack.isEmpty()) {
         return renderer.createOverlayColor(r, g, b);
      }

      ResourceKey<EquipmentAsset> armorMaterial = PortArmor.material(armorStack);
      float overlayStrength = 0.0F;
      float[] newerTint = PortArmor.newerArmorTint(armorMaterial);
      if (armorMaterial == EquipmentAssets.NETHERITE && renderer.uvWindow != null) {
         // its own texture, made from the diamond column (NetheriteArmor)
         overlayStrength = 0.0F;
      } else if (newerTint != null) {
         // Port: netherite / copper / turtle -> tinted iron column (they showed the diamond column before)
         overlayStrength = 2.0F;
         r *= newerTint[0];
         g *= newerTint[1];
         b *= newerTint[2];
      } else if (armorMaterial == EquipmentAssets.GOLD) {
         overlayStrength = 1.0F;
      } else if (armorMaterial == EquipmentAssets.IRON) {
         overlayStrength = 2.0F;
      } else if (armorMaterial == EquipmentAssets.CHAINMAIL) {   // its own see-through column (it showed iron before)
         overlayStrength = 3.0F;
      } else if (armorMaterial == EquipmentAssets.LEATHER) {
         overlayStrength = 4.0F;
         int dyeColor = DyedItemColor.getOrDefault(armorStack, DyedItemColor.LEATHER_COLOR);
         float rTint = (dyeColor >> 16 & 0xFF) / 255.0F;
         float gTint = (dyeColor >> 8 & 0xFF) / 255.0F;
         float bTint = (dyeColor & 0xFF) / 255.0F;
         r *= rTint;
         g *= gTint;
         b *= bTint;
      }

      // an alpha of 0 means "no armor" to the caller: netherite on the diamond column still needs its children as armor
      return new Vector4f(r, g, b, overlayStrength == 0.0F ? 1.0E-9F : 72.0F * overlayStrength / 4096.0F);
   }

   /// The UVs a bone and its children use (u0, v0, u1, v1; normalized, the diamond column).
   static float[] uvBounds(PortBone bone) {
      float[] box = {Float.MAX_VALUE, Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE};
      uvBounds(bone, box);
      return box[0] > box[2] ? null : box;
   }

   /// The armor item an `armor*` bone of an NPC girl shows (empty when none, or she is undressed).
   static ItemStack armorPiece(GirlRenderer<?> renderer, String boneName) {
      if (!boneName.startsWith("armor") || !(renderer.renderEntity instanceof com.goonercraft.entity.Companion)
         || renderer.renderEntity.getDataManager().get(BaseGirlEntity.OUTFIT_INDEX) == 0 || !(renderer.getGeoModel() instanceof GirlModel girlModel)) {
         return ItemStack.EMPTY;
      }

      ItemStack stack = girlModel.getItemStackForBone(renderer.renderEntity, boneName);
      return PortArmor.isArmor(stack) ? stack : ItemStack.EMPTY;
   }

   private static void uvBounds(PortBone bone, float[] box) {
      for (GeoCube cube : bone.childCubes) {
         for (GeoQuad quad : cube.quads()) {
            if (quad == null) {
               continue;
            }

            for (GeoVertex vertex : quad.vertices()) {
               box[0] = Math.min(box[0], vertex.texU());
               box[1] = Math.min(box[1], vertex.texV());
               box[2] = Math.max(box[2], vertex.texU());
               box[3] = Math.max(box[3], vertex.texV());
            }
         }
      }

      for (PortBone child : bone.childBones) {
         uvBounds(child, box);
      }
   }

   static void renderArmorBones(GirlRenderer<?> renderer, PortGeoBuffer buffer, PortBone bone, float r, float g, float b, float a, double overlayAlpha) {
      String boneName = bone.getName();
      if (boneName.equals("weapon")) {
         renderer.renderHeldItem(buffer, bone);
      }

      if (boneName.equals("ballL") || boneName.equals("ballR") || boneName.equals("cock")) {
         a = 1.0F;
      }

      renderer.onBoneProcessing(buffer, bone.getName(), bone);
      GirlRenderer.MATRIX_STACK.push();
      GirlRenderer.MATRIX_STACK.translate(bone);
      GirlRenderer.MATRIX_STACK.moveToPivot(bone);
      GirlRenderer.MATRIX_STACK.rotate(bone);
      GirlRenderer.MATRIX_STACK.scale(bone);
      GirlRenderer.MATRIX_STACK.moveBackFromPivot(bone);
      if (!bone.isHidden) {
         if (!renderer.activeCustomPartBones.contains(boneName)) {
            for (GeoCube cube : bone.childCubes) {
               GirlRenderer.MATRIX_STACK.push();
               renderer.currentRenderingBone = bone;
               renderer.renderCubeGeometry(buffer, cube, r, g, b, a, overlayAlpha);
               GirlRenderer.MATRIX_STACK.pop();
            }
         }

         renderer.portOwnCubesDone(buffer, bone);
         for (PortBone childBone : bone.childBones) {
            renderer.renderCustomBones(buffer, childBone, r, g, b, a, overlayAlpha);
         }
      }

      GirlRenderer.MATRIX_STACK.pop();
   }
}
