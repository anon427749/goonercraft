package com.goonercraft.client.model;

import com.goonercraft.compat.PortIds;
import com.goonercraft.entity.BaseGirlEntity;
import net.minecraft.resources.Identifier;

/// Amber's model: Jenny's rig in the Amber Green skin (tools/amber_import.py), a nude and a dressed model
/// (`geo/amber/ambernude|amberdressed.geo.json`, by `OUTFIT_INDEX`), her skin and her one animation file. Jenny's armor
/// bone groups (the model keeps her bone names).
public class AmberModel extends GirlModel<BaseGirlEntity> {
   private static final Identifier[] MODELS = {PortIds.of("goonercraft", "geo/amber/ambernude.geo.json"),
      PortIds.of("goonercraft", "geo/amber/amberdressed.geo.json")};
   private static final Identifier TEXTURE = PortIds.of("goonercraft", "textures/entity/amber/amber.png");
   private static final Identifier ANIMATIONS = PortIds.of("goonercraft", "animations/amber/amber.animation.json");

   @Override
   protected Identifier[] getModelLocations() {
      return MODELS;
   }

   @Override
   public Identifier getModelLocation(BaseGirlEntity entity) {
      int outfit = entity == null ? 0 : entity.getDataManager().get(BaseGirlEntity.OUTFIT_INDEX);
      return MODELS[outfit >= 0 && outfit < MODELS.length ? outfit : 0];
   }

   /// The eye his cum went into stays shut (AmberEntity#cumEye): the closed lid in front, the open eye behind it, like
   /// the packs' own blinks.
   @Override
   public void setLivingAnimations(BaseGirlEntity entity, Integer uniqueID, com.goonercraft.entity.anim.PortAnimationEvent event) {
      super.setLivingAnimations(entity, uniqueID, event);
      if (!(entity instanceof com.goonercraft.entity.AmberEntity amber)) {
         return;
      }

      // her blush lies level with her face and hid the cum on her cheeks: no blush while there is cum on her face
      if (amber.takingFacial() || com.goonercraft.client.fluid.Wetness.cumIn(amber, -0.3F, 1.45F, -0.34F, 0.3F, 2.0F, -0.2F) > 0.05F) {
         PortBone blush = this.getAnimationProcessor().getBone("blush");
         if (blush != null) {
            blush.setPositionZ(1.0F);   // behind her face, as her face animations hide it
         }
      }

      if (amber.takingFacial()) {   // while he comes on her face: eyes shut, mouth open (her face_surprised mouth)
         this.shut("L");
         this.shut("R");
         this.swap("suprisedPikatchu", "smugSmile2");
         return;
      }

      int eye = amber.cumEye();
      if (eye != 0) {
         this.shut(eye == 1 ? "L" : "R");
      }
   }

   /// One eye shut: the closed lid in front, the open eye behind it (the packs' blink).
   void shut(String side) {
      this.swap("closed" + side, "open" + side);
   }

   /// `show` brought to the front of her face, `hide` pushed behind it (how her face animations switch parts).
   void swap(String show, String hide) {
      PortBone front = this.getAnimationProcessor().getBone(show);
      PortBone back = this.getAnimationProcessor().getBone(hide);
      if (front != null && back != null) {
         front.setPositionZ(-1.0F);
         back.setPositionZ(1.0F);
      }
   }

   @Override
   public Identifier getTextureLocation(BaseGirlEntity entity) {
      return TEXTURE;
   }

   @Override
   public Identifier getAnimationFileLocation(BaseGirlEntity entity) {
      return ANIMATIONS;
   }

   @Override
   public String[] HeadArmor() {
      return new String[]{"armorHelmet"};
   }

   @Override
   public String[] TopArmor() {
      return new String[]{"armorShoulderR", "armorShoulderL", "armorChest", "armorBoobs"};
   }

   @Override
   public String[] BottomArmor() {
      return new String[]{"armorBootyR", "armorBootyL", "armorPantsLowL", "armorPantsLowR", "armorPantsUpR", "armorPantsUpL", "armorHip"};
   }

   @Override
   public String[] ShoesArmor() {
      return new String[]{"armorShoesL", "armorShoesR"};
   }
}
