package com.goonercraft.mixin;

import com.goonercraft.entity.BaseGirlEntity;
import com.goonercraft.genderfluid.GenderFluid;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/// A player who is a girl (Gender Fluid) sees her, not his hidden body, in the inventory's model box (survival and
/// creative), turned toward the cursor like his would be. The box turns an entity by writing the angles into its render
/// state after it was made; a girl's renderer reads them from the girl herself (when the screen is drawn), so she showed
/// her world facing (her back, mostly). She gets the same angles when her state is made.
@Mixin(InventoryScreen.class)
public abstract class PortInventoryEntityMixin {
   /// The box's cursor angles for the entity drawn now (vanilla's: atan of the cursor's offset / 40).
   private static float portTurn;
   private static float portTilt;

   @ModifyVariable(method = "extractEntityInInventoryFollowsMouse", at = @At("HEAD"), argsOnly = true)
   private static LivingEntity portGirlInBox(LivingEntity entity) {
      Minecraft mc = Minecraft.getInstance();
      if (entity != null && entity == mc.player) {
         BaseGirlEntity girl = GenderFluid.girlOf(mc.player);
         if (girl != null && !girl.isRemoved()) {
            return girl;
         }
      }

      return entity;
   }

   /// Dev checks only ([com.goonercraft.util.DevHooks#boxMouse], set by the dev GenderFluidMoveTest): a fixed cursor for the box.
   @ModifyVariable(method = "extractEntityInInventoryFollowsMouse", at = @At("HEAD"), argsOnly = true, ordinal = 1)
   private static float portTestMouseX(float mouseX) {
      float[] test = com.goonercraft.util.DevHooks.boxMouse;
      return test != null ? test[0] : mouseX;
   }

   @ModifyVariable(method = "extractEntityInInventoryFollowsMouse", at = @At("HEAD"), argsOnly = true, ordinal = 2)
   private static float portTestMouseY(float mouseY) {
      float[] test = com.goonercraft.util.DevHooks.boxMouse;
      return test != null ? test[1] : mouseY;
   }

   @Inject(method = "extractEntityInInventoryFollowsMouse", at = @At("HEAD"))
   private static void portCursorAngles(GuiGraphicsExtractor graphics, int x0, int y0, int x1, int y1, int scale, float yOffset,
      float mouseX, float mouseY, LivingEntity entity, CallbackInfo ci) {
      if (com.goonercraft.util.DevHooks.boxMouse != null) {
         com.goonercraft.Main.LOGGER.info("PORTTEST boxmouse {} {} box {} {} {} {}", mouseX, mouseY, x0, y0, x1, y1);
      }

      portTurn = (float)Math.atan(((x0 + x1) / 2.0F - mouseX) / 40.0F);
      portTilt = (float)Math.atan(((y0 + y1) / 2.0F - mouseY) / 40.0F);
   }

   @Inject(method = "extractRenderState(Lnet/minecraft/world/entity/LivingEntity;)Lnet/minecraft/client/renderer/entity/state/EntityRenderState;", at = @At("HEAD"))
   private static void portGirlFacing(LivingEntity entity, CallbackInfoReturnable<EntityRenderState> cir) {
      if (entity instanceof BaseGirlEntity girl) {
         portSave(girl);
         float body = 180.0F + portTurn * 20.0F;
         float head = 180.0F + portTurn * 40.0F;
         girl.yBodyRot = body;
         girl.yBodyRotO = body;
         girl.setYRot(head);
         girl.yRotO = head;
         girl.setYHeadRot(head);
         girl.yHeadRotO = head;
         // her head tips much further than a player's for the same pitch (the cursor over the slots below her bowed it to
         // the floor): a gentler nod
         float pitch = net.minecraft.util.Mth.clamp(-portTilt * 20.0F * 0.4F, -10.0F, 6.0F);
         girl.setXRot(pitch);
         girl.xRotO = pitch;
      }
   }

   /// The box's head pitch, written into her state after it was made: her big head bowed to the floor with the cursor over
   /// the slots below her (where it mostly is). A gentler nod for a girl.
   @org.spongepowered.asm.mixin.injection.ModifyArg(method = "renderEntityInInventoryFollowsAngle", at = @At(value = "INVOKE",   // NeoForge's split
      target = "Lnet/minecraft/client/gui/GuiGraphicsExtractor;entity(Lnet/minecraft/client/renderer/entity/state/EntityRenderState;FLorg/joml/Vector3fc;Lorg/joml/Quaternionfc;Lorg/joml/Quaternionfc;IIII)V"),
      index = 0)
   private static EntityRenderState portGirlNod(EntityRenderState state) {
      if (state instanceof com.goonercraft.client.renderer.PortGeoEntityState geo && geo.portEntity instanceof BaseGirlEntity
         && state instanceof net.minecraft.client.renderer.entity.state.LivingEntityRenderState living) {
         living.xRot = net.minecraft.util.Mth.clamp(living.xRot * 0.4F, -10.0F, 6.0F);
      }

      return state;
   }

   @Inject(method = "extractRenderState(Lnet/minecraft/world/entity/LivingEntity;)Lnet/minecraft/client/renderer/entity/state/EntityRenderState;", at = @At("RETURN"))
   private static void portGirlFacingBack(LivingEntity entity, CallbackInfoReturnable<EntityRenderState> cir) {
      // her model is drawn later than this (with the rest of the screen) and reads her facing then, so she keeps the box's:
      // a player's idle girl body snaps back onto him at the next frame's start, a picker preview is in no world; only a
      // girl in a scene gets hers back
      if (entity instanceof BaseGirlEntity girl && girl.playerOwned() && GenderFluid.busy(girl)) {
         portRestore(girl);
      }
   }

   /// Her own facing while the box borrows her (fields, not a nested class: a mixin's package can't be loaded).
   private static final float[] portSaved = new float[8];

   private static void portSave(BaseGirlEntity girl) {
      float[] v = {girl.yBodyRot, girl.yBodyRotO, girl.getYRot(), girl.yRotO, girl.getYHeadRot(), girl.yHeadRotO, girl.getXRot(), girl.xRotO};
      System.arraycopy(v, 0, portSaved, 0, 8);
   }

   private static void portRestore(BaseGirlEntity girl) {
      float[] v = portSaved;
      girl.yBodyRot = v[0];
      girl.yBodyRotO = v[1];
      girl.setYRot(v[2]);
      girl.yRotO = v[3];
      girl.setYHeadRot(v[4]);
      girl.yHeadRotO = v[5];
      girl.setXRot(v[6]);
      girl.xRotO = v[7];
   }
}
