package com.goonercraft.client.entity;

import com.goonercraft.entity.CustomModelEntity;
import com.goonercraft.entity.BaseGirlEntity;
import com.goonercraft.Main;
import com.goonercraft.client.gui.GirlInventoryScreen;
import com.goonercraft.client.model.PortBone;
import com.goonercraft.client.model.PortMatrixStack;
import com.goonercraft.client.model.GirlModel;
import com.goonercraft.client.model.GirlAnimationProcessor;
import com.goonercraft.client.model.GirlModelBase;
import com.goonercraft.client.renderer.GirlRenderer;
import com.goonercraft.client.renderer.CustomModelRenderer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import javax.annotation.Nullable;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.core.HolderLookup;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

/// Client-only helpers of the entity base classes (old `@SideOnly(Side.CLIENT)` code). Only ever called from code
/// paths that run on the client; never reference it from code that also runs on a dedicated server unguarded.
public final class PortEntityClient {
   private PortEntityClient() {
   }

   /// Typed as `Player` so common classes calling this never need the client-only `LocalPlayer` class to verify.
   public static Player localPlayer() {
      return Minecraft.getInstance().player;
   }

   public static Vec3 playerPosition() {
      LocalPlayer player = Minecraft.getInstance().player;
      return player == null ? Vec3.ZERO : player.position();
   }

   /// Old `uuid.equals(Minecraft.getMinecraft().player.getPersistentID())`.
   public static boolean isLocalPlayer(@Nullable UUID uuid) {
      LocalPlayer player = Minecraft.getInstance().player;
      return player != null && uuid != null && player.getUUID().equals(uuid);
   }

   public static List<BaseGirlEntity> clientEntities() {
      List<BaseGirlEntity> list = new ArrayList<>();
      if (Minecraft.getInstance().level != null) {
         for (Entity entity : Minecraft.getInstance().level.entitiesForRendering()) {
            if (entity instanceof BaseGirlEntity girl) {
               list.add(girl);
            }
         }
      }

      return list;
   }

   /// Old `Minecraft.getMinecraft().player.sendMessage(text)` (local chat line).
   public static void chat(Component message) {
      LocalPlayer player = Minecraft.getInstance().player;
      if (player != null) {
         Minecraft.getInstance().gui.chatListener().handleSystemMessage(message, false);
      }
   }

   public static void openInteraction(BaseGirlEntity girl, Player player) {
      Minecraft.getInstance().gui.setScreen(new GirlInventoryScreen(girl, player));
   }

   public static void openInteraction(BaseGirlEntity girl, Player player, String[] options, @Nullable ItemStack[] rewards, boolean dressUp) {
      if (girl.playerOwned()) {   // a player is her (Gender Fluid): nothing to pay
         rewards = null;
      }

      Minecraft.getInstance().gui.setScreen(new GirlInventoryScreen(girl, player, options, rewards, dressUp));
   }

   /// The goblin he caught makes her offer in her dialogue box (it was two raw buttons, "use her" / "take ur stuff
   /// back"): his gold back, or her. The picked choice goes to her `doAction` like the buttons did.
   public static void goblinOffer(BaseGirlEntity goblin, Player player, ItemStack stolen) {
      openInteraction(goblin, player, new String[0], null, false);
      if (Minecraft.getInstance().gui.screen() instanceof com.goonercraft.client.gui.GirlInventoryScreen menu) {
         menu.offerOnly = true;
      }

      String item = stolen.isEmpty() ? net.minecraft.client.resources.language.I18n.get("goonercraft.goblin.offer.stuff") : stolen.getHoverName().getString();
      com.goonercraft.client.gui.DialogueBox.showLocal(goblin.getId(), goblin.getName().getString(),
         net.minecraft.client.resources.language.I18n.get("goonercraft.goblin.offer", item),
         java.util.List.of(net.minecraft.client.resources.language.I18n.get("goonercraft.goblin.offer.use"),
            net.minecraft.client.resources.language.I18n.get("goonercraft.goblin.offer.back", item)),
         "flirty", 34.0F, 1.3F, index -> {
            goblin.doAction(index == 0 ? "use her" : "take ur stuff back", player.getUUID());
            Minecraft.getInstance().gui.setScreen(null);
         });
   }

   /// Old `mc.gameSettings.thirdPersonView == 0`.
   public static boolean isFirstPerson() {
      return Minecraft.getInstance().options.getCameraType().isFirstPerson();
   }

   /// Old `thirdPersonView = 0; entityRenderer.loadEntityShader(renderViewEntity)`.
   public static void resetToFirstPerson() {
      Minecraft mc = Minecraft.getInstance();
      mc.options.setCameraType(CameraType.FIRST_PERSON);
      mc.gameRenderer.checkEntityPostEffect(mc.getCameraEntity());
   }

   public static Vec3 renderCustomModelTransform(CustomModelEntity scene, LivingEntity entity, BaseGirlEntity girl, float partialTicks) {
      return CustomModelRenderer.getSceneEntityPosition(Minecraft.getInstance(), scene, entity, girl, partialTicks);
   }

   @Nullable
   public static HolderLookup.Provider registries() {
      Minecraft mc = Minecraft.getInstance();
      return mc.level == null ? null : mc.level.registryAccess();
   }

   /// The GeckoLib model used to render `girl` (old `getGeoModelProvider()` of its renderer).
   @Nullable
   public static GirlModelBase<? extends BaseGirlEntity> model(BaseGirlEntity girl) {
      EntityRenderer<?, ?> render = Minecraft.getInstance().getEntityRenderDispatcher().getRenderer(girl);
      if (render instanceof GirlRenderer<?> renderer && renderer.getGeoModel() instanceof GirlModelBase<?> model) {
         return (GirlModelBase<? extends BaseGirlEntity>)model;
      }

      return null;
   }

   /// Old `BaseGirlEntity.getBoneMatrixStack`: model-space transform of `boneName` from the last render pass of `girl`.
   public static PortMatrixStack boneMatrix(BaseGirlEntity girl, String boneName, boolean usePivots) {
      GirlAnimationProcessor<?> processor = girl.getAnimationProcessor();
      PortBone bone = processor == null ? null : processor.getBone(boneName);
      if (bone == null) {
         if (!GirlModel.CAMERA_PLACEMENTS.contains(boneName) && processor != null && processor.portBakedModel() != null) {
            Main.LOGGER.warn(String.format("The bone '%s' does not exist on %s. Bone model matrix couldn't be calculated", boneName, girl.getDisplayNameText()));
            girl.boneTrackingList.remove(boneName);
         }

         return new PortMatrixStack();
      }

      List<PortBone> chain = new ArrayList<>();
      PortBone bone6 = bone;

      while (bone6.parent != null) {
         PortBone parent = bone6.parent;
         chain.add(parent);
         bone6 = parent;
      }

      Collections.reverse(chain);
      PortMatrixStack matrixStack = new PortMatrixStack();
      if (girl.isAnchored()) {
         matrixStack.rotateY((float)(-Math.toRadians(girl.getYawRotation().floatValue())));
      } else if (usePivots) {
         float partialTicks = Minecraft.getInstance().getDeltaTracker().getGameTimeDeltaPartialTick(false);
         matrixStack.rotateY((float)(-Math.toRadians(Mth.lerp(partialTicks, girl.yBodyRotO, girl.yBodyRot))));
      }

      for (PortBone chainBone : chain) {
         matrixStack.portApplyBone(chainBone);
      }

      matrixStack.translate(bone);
      matrixStack.moveToPivot(bone);
      matrixStack.rotate(bone);
      matrixStack.scale(bone);
      return matrixStack;
   }
}
