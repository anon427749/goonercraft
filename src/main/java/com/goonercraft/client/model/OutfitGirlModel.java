package com.goonercraft.client.model;

import com.goonercraft.entity.anim.PortAnimationEvent;
import com.goonercraft.compat.PortIds;
import com.goonercraft.entity.BaseGirlEntity;
import com.goonercraft.entity.DataSceneGirlEntity;
import net.minecraft.resources.Identifier;

/// Geckolib model of the girls built after the port from another girl's rig (enderwoman, villager woman, Amalyth -
/// `tools/<girl>_model.py`): one geometry for every outfit slot, her own texture and animations
/// (`geo/<folder>/<folder>.geo.json`, `textures/entity/<folder>/<folder>.png`,
/// `animations/<folder>/<folder>.animation.json`). Her outfit is a set of bones shown while she is dressed (outfit index
/// 1), hidden while nude (0, scenes); while dressed her detail bones are hidden instead.
public class OutfitGirlModel extends GirlModel<BaseGirlEntity> {
   static final String[] DETAILS = {"nipple2", "nipple3", "nippleL", "nippleR", "vagina"};   // nippleL/R: Galath's rig (Amalyth)

   final Identifier model;
   final Identifier texture;
   final String folder;
   /// Texture variants ([DataSceneGirlEntity#textureVariant], the villager woman's biome types), made on first use.
   final java.util.Map<String, Identifier> variants = new java.util.HashMap<>();
   final Identifier animations;
   final String[] outfit;
   /// Body bones the outfit replaces while she is dressed (the enderwoman's nude breasts under her dressed bust).
   String[] nudeOnly = {};

   public OutfitGirlModel(String folder, String... outfit) {
      this.model = PortIds.of("goonercraft", "geo/" + folder + "/" + folder + ".geo.json");
      this.folder = folder;
      this.texture = PortIds.of("goonercraft", "textures/entity/" + folder + "/" + folder + ".png");
      this.animations = PortIds.of("goonercraft", "animations/" + folder + "/" + folder + ".animation.json");
      this.outfit = outfit;
      this.modelLocations = this.getModelLocations();   // GirlModel read them before this constructor set the paths
   }

   /// Body bones hidden while she is dressed (in addition to the nipples and vagina).
   public OutfitGirlModel nudeOnly(String... bones) {
      this.nudeOnly = bones;
      return this;
   }

   @Override
   protected Identifier[] getModelLocations() {
      return new Identifier[]{this.model, this.model, this.model};
   }

   @Override
   public Identifier getTextureLocation(BaseGirlEntity entity) {
      String variant = entity instanceof DataSceneGirlEntity girl ? girl.textureVariant() : "";
      if (variant.isEmpty()) {
         return this.texture;
      }

      return this.variants.computeIfAbsent(variant, v -> PortIds.of("goonercraft", "textures/entity/" + this.folder + "/" + this.folder + "_" + v + ".png"));
   }

   @Override
   public Identifier getAnimationFileLocation(BaseGirlEntity entity) {
      return this.animations;
   }

   @Override
   public void setLivingAnimations(BaseGirlEntity entity, Integer uniqueID, PortAnimationEvent event) {
      super.setLivingAnimations(entity, uniqueID, event);
      boolean dressed = entity.getEntityData().get(BaseGirlEntity.OUTFIT_INDEX) != 0;
      GirlAnimationProcessor<BaseGirlEntity> processor = this.getAnimationProcessor();
      for (String name : this.outfit) {
         if (name.endsWith("*")) {   // a prefix: every bone whose name starts with it (the enderwoman's dress shells)
            String prefix = name.substring(0, name.length() - 1);
            for (PortBone bone : processor.getModelRendererList()) {
               if (bone.getName().startsWith(prefix)) {
                  bone.setHidden(!dressed);
               }
            }

            continue;
         }

         PortBone bone = processor.getBone(name);
         if (bone != null) {
            bone.setHidden(!dressed);
         }
      }

      for (String name : java.util.stream.Stream.concat(java.util.Arrays.stream(DETAILS), java.util.Arrays.stream(this.nudeOnly)).toList()) {
         PortBone bone = processor.getBone(name);
         if (bone != null) {
            bone.setHidden(dressed);
         }
      }

      this.jiggle(entity, processor);
      if (entity instanceof com.goonercraft.entity.AmalythEntity amalyth) {
         hoard(amalyth, processor);
         bankAndLean(amalyth, processor);   // no coded wing beat on top: her flight animation beats them, as Galath's
      }
   }

   /// Amalyth's gold hoard (`tools/amalyth_hoard.py`): shown only in her hoard scenes (animations named bind_ or hoard_).
   static void hoard(com.goonercraft.entity.AmalythEntity amalyth, GirlAnimationProcessor<BaseGirlEntity> processor) {
      PortBone bone = processor.getBone("amaHoard");
      if (bone != null) {
         var anim = amalyth.actionController == null ? null : amalyth.actionController.getCurrentAnimation();
         bone.setHidden(anim == null || !(anim.animationName.contains("bind_") || anim.animationName.contains("hoard_")));
      }

      PortBone bed = processor.getBone("amaBed");   // the bed she stomps up for her missionary (tools/amalyth_rework.py)
      if (bed != null) {
         var anim = amalyth.actionController == null ? null : amalyth.actionController.getCurrentAnimation();
         bed.setHidden(anim == null || !anim.animationName.contains(".mis_"));
      }
   }

   /// Amalyth ridden: she banks into turns and leans with her speed (AmalythEntity#tickBank), turning her whole rig on its
   /// root bone around his seat (so she rolls under him instead of swinging around her feet). Set every frame, back to
   /// level and the rig's own pivot when he is off.
   static void bankAndLean(com.goonercraft.entity.AmalythEntity amalyth, GirlAnimationProcessor<BaseGirlEntity> processor) {
      PortBone root = processor.getBone("rotationTool");
      if (root == null) {
         return;
      }

      float partial = net.minecraft.client.Minecraft.getInstance().getDeltaTracker().getGameTimeDeltaPartialTick(false);
      float bank = net.minecraft.util.Mth.lerp(partial, amalyth.bankO, amalyth.bank);
      float lean = net.minecraft.util.Mth.lerp(partial, amalyth.leanO, amalyth.lean);
      boolean tilted = Math.abs(bank) > 0.05F || Math.abs(lean) > 0.05F;
      if (!tilted && !amalyth.rootTilted) {   // not banking: her animation keeps the root (the binding reclines her on it)
         return;
      }

      amalyth.rootTilted = tilted;
      root.setPivotY(tilted ? SEAT_PIXELS : ROOT_PIVOT_Y);
      root.setRotationX(lean * net.minecraft.util.Mth.DEG_TO_RAD * LEAN_SIGN);
      root.setRotationZ(bank * net.minecraft.util.Mth.DEG_TO_RAD * BANK_SIGN);
   }

   /// Her root bone's pivot in her geometry (pixels) and his seat height (AmalythEntity#SEAT, 1.35 blocks).
   static final float ROOT_PIVOT_Y = 1.21F;
   static final float SEAT_PIXELS = 21.6F;
   /// A positive rotation of her root bone leans her back and rolls her to her left (measured on the screenshots of
   /// porttest.AmalythRideCheck), so both are turned round: + lean is nose down, + bank rolls her right.
   static final float LEAN_SIGN = -1.0F;
   static final float BANK_SIGN = -1.0F;

   /// Chest and butt bounce with the body's motion; a model with other soft parts adds its own.
   protected void jiggle(BaseGirlEntity entity, GirlAnimationProcessor<BaseGirlEntity> processor) {
      PortJiggle.apply(entity, processor);
   }
}
