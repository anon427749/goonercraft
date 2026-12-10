package com.goonercraft.item;

import com.geckolib.animatable.GeoAnimatable;
import com.geckolib.animatable.GeoItem;
import com.geckolib.animatable.client.GeoRenderProvider;
import com.geckolib.animatable.instance.AnimatableInstanceCache;
import com.geckolib.animatable.manager.AnimatableManager;
import com.geckolib.animation.RawAnimation;
import com.geckolib.animation.object.LoopType;
import com.geckolib.animation.object.PlayState;
import com.geckolib.renderer.GeoItemRenderer;
import com.geckolib.util.GeckoLibUtil;
import com.goonercraft.Main;
import com.goonercraft.PortRegistries;
import com.goonercraft.entity.anim.GirlAnimationController;
import com.goonercraft.entity.anim.PortAnimationEvent;
import com.goonercraft.entity.AmalythEntity;
import com.goonercraft.entity.AmalythSummons;
import com.goonercraft.util.SoundHandler;
import java.util.function.Consumer;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.particles.PowerParticleOption;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ItemUseAnimation;
import net.minecraft.world.item.Rarity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;

/// The queen's crystal: Amalyth's binding artifact, a small end crystal turning in a black and gold claw cage on an
/// obsidian plinth (model, texture, animations: `tools/artifact_models.py`). She hands it over once she is bound.
///
/// It calls her as Galath's horn calls Galath: he lifts it over his head with both arms
/// ([com.goonercraft.client.ArtifactPoses]) while the crystal spins up (`animation.amalyth_crystal.raise`), her call
/// sounds, a ring of her purple embers sweeps out over the ground, a stream of dragon's breath runs from it to where she
/// will stand, and after [#CALL_TICKS] she rises there ([AmalythSummons#summon]). One click is enough: the call runs on in
/// [#RAISING] (server ticks, [Events#onPlayerTick]) whether or not he keeps holding the button; holding only keeps
/// the arms up pose. Used on her, she goes back into it ([AmalythSummons#dismiss]). In creative it works without having
/// bound her first, as the horn does.
public class AmalythCrystalItem extends Item implements GeoItem {
   public static Item CRYSTAL;
   /// How long he holds it up (ticks), and how long after he used it she comes (the horn's 3 s and 4 s).
   static final int RAISE_TICKS = 60;
   static final int CALL_TICKS = 80;
   /// The ember ring (ticks into the call) and how far it runs; the stream of breath to where she will stand.
   static final int RING_FROM = 5, RING_TO = 38, STREAM_FROM = 20, STREAM_TO = 60;
   static final double RING_RADIUS = 6.0;
   /// SERVER: players raising the crystal, by UUID, and the game tick they started.
   static final java.util.Map<java.util.UUID, Long> RAISING = new java.util.HashMap<>();
   private final AnimatableInstanceCache cache = GeckoLibUtil.createInstanceCache(this);

   public AmalythCrystalItem(Item.Properties properties) {
      super(properties.stacksTo(1).rarity(Rarity.EPIC));
   }

   public static void register() {
      PortRegistries.ITEMS.registerItem("amalyth_crystal", p -> CRYSTAL = new AmalythCrystalItem(p));
   }

   @Override
   public InteractionResult use(Level level, Player player, InteractionHand hand) {
      if (level instanceof ServerLevel && player instanceof ServerPlayer server) {
         if (RAISING.containsKey(server.getUUID())) {
            return InteractionResult.FAIL;   // already on its way
         }

         if (!AmalythSummons.canSummon(server)) {
            server.sendOverlayMessage(Component.translatable(AmalythSummons.hasBound(server) ? "goonercraft.crystal.out" : "goonercraft.crystal.empty"));
            level.playSound(null, player.getX(), player.getY(), player.getZ(), SoundHandler.MISC_BEEW[0], SoundSource.PLAYERS, 1.0F, 1.0F);
            return InteractionResult.FAIL;
         }

         // the horn's own sound, with her dragon's voice and the crystal's ring under it in place of the goat horn
         level.playSound(null, player.getX(), player.getY(), player.getZ(), SoundHandler.MISC_WEOWEO[1], SoundSource.PLAYERS, 0.6F, 1.0F);
         level.playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.AMETHYST_BLOCK_RESONATE, SoundSource.PLAYERS, 2.0F, 0.55F);
         level.playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.ENDER_DRAGON_GROWL, SoundSource.PLAYERS, 0.5F, 0.8F);
         RAISING.put(server.getUUID(), level.getGameTime());
      }

      player.startUsingItem(hand);
      return InteractionResult.CONSUME;
   }

   @Override
   public ItemUseAnimation getUseAnimation(ItemStack stack) {
      return ItemUseAnimation.NONE;   // his arms come from ArtifactPoses (both raised)
   }

   @Override
   public int getUseDuration(ItemStack stack, LivingEntity user) {
      return RAISE_TICKS;
   }

   /// SERVER, each tick of the call: the ring of embers running out over the ground from his feet, then the stream of
   /// dragon's breath from the crystal over his head down to where she will stand.
   static void raiseTick(ServerLevel server, ServerPlayer user, int held) {
      if (held >= RING_FROM && held <= RING_TO) {
         double radius = (held - RING_FROM) / (double)(RING_TO - RING_FROM) * RING_RADIUS;
         int points = 10 + (int)(radius * 7.0);
         double turn = server.getGameTime() * 0.37;
         for (int i = 0; i < points; i++) {
            double a = turn + i * Math.PI * 2.0 / points;
            double x = user.getX() + Math.cos(a) * radius, z = user.getZ() + Math.sin(a) * radius;
            server.sendParticles(PowerParticleOption.create(ParticleTypes.DRAGON_BREATH, 1.0F), x, user.getY() + 0.15, z, 1, 0.05, 0.05, 0.05, 0.005);
            if (i % 5 == 0) {
               server.sendParticles(ParticleTypes.END_ROD, x, user.getY() + 0.3, z, 1, 0.05, 0.1, 0.05, 0.01);
            }
         }
      }

      if (held >= STREAM_FROM && held <= STREAM_TO) {
         Vec3 look = user.getLookAngle();
         Vec3 from = user.position().add(look.x * 0.5 - look.z * 0.35, held < RAISE_TICKS && user.isUsingItem() ? 2.5 : 1.1, look.z * 0.5 + look.x * 0.35);
         Vec3 to = AmalythSummons.summonSpot(user).add(0.0, 1.0, 0.0);
         double f = (held - STREAM_FROM) / (double)(STREAM_TO - STREAM_FROM);
         Vec3 at = from.lerp(to, f).add(0.0, Math.sin(f * Math.PI) * 0.35, 0.0);   // in a shallow arc, coiling as it goes
         double coil = held * 0.9;
         Vec3 side = new Vec3(-look.z, 0.0, look.x).normalize().scale(Math.cos(coil) * 0.18).add(0.0, Math.sin(coil) * 0.18, 0.0);
         server.sendParticles(ParticleTypes.REVERSE_PORTAL, at.x + side.x, at.y + side.y, at.z + side.z, 2, 0.02, 0.02, 0.02, 0.0);
         server.sendParticles(ParticleTypes.REVERSE_PORTAL, at.x - side.x, at.y - side.y, at.z - side.z, 2, 0.02, 0.02, 0.02, 0.0);
         if (held % 3 == 0 && f > 0.15) {   // (not in his face)
            server.sendParticles(PowerParticleOption.create(ParticleTypes.DRAGON_BREATH, 1.0F), at.x, at.y, at.z, 1, 0.02, 0.02, 0.02, 0.0);
         }
      }
   }

   /// SERVER, when the call is over: she comes.
   static void raiseDone(ServerLevel server, ServerPlayer player) {
      AmalythSummons.summon(player);
   }

   @Override
   public void inventoryTick(ItemStack stack, ServerLevel level, net.minecraft.world.entity.Entity owner, net.minecraft.world.entity.@org.jspecify.annotations.Nullable EquipmentSlot slot) {
      if (owner instanceof ServerPlayer player && player.tickCount % 10 == 0) {   // it glints while she waits inside, as the horn
         boolean ready = AmalythSummons.canSummon(player);
         if (!Boolean.valueOf(ready).equals(stack.get(net.minecraft.core.component.DataComponents.ENCHANTMENT_GLINT_OVERRIDE))) {
            stack.set(net.minecraft.core.component.DataComponents.ENCHANTMENT_GLINT_OVERRIDE, ready);
         }
      }
   }

   @Override
   public void appendHoverText(ItemStack stack, Item.TooltipContext context, net.minecraft.world.item.component.TooltipDisplay display,
      Consumer<Component> tooltip, net.minecraft.world.item.TooltipFlag flag) {
      Boolean ready = stack.get(net.minecraft.core.component.DataComponents.ENCHANTMENT_GLINT_OVERRIDE);
      if (ready != null) {
         tooltip.accept(Component.translatable(ready ? "goonercraft.crystal.state.in" : "goonercraft.crystal.state.out")
            .withStyle(ready ? net.minecraft.ChatFormatting.LIGHT_PURPLE : net.minecraft.ChatFormatting.GOLD));
      }
   }

   // ------------------------------------------------------------------ 3D model
   @Override
   public void createGeoRenderer(Consumer<GeoRenderProvider> consumer) {
      consumer.accept(com.goonercraft.client.item.ItemRenderProviders.amalythCrystal());
   }

   @Override
   public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
      controllers.add(new GirlAnimationController<>(this, "controller", 4.0F, this::predicate));
   }

   /// Client: idle, the crystal turns and bobs in its cage; while he holds it up, it rises and spins up.
   protected <A extends GeoAnimatable> PlayState predicate(PortAnimationEvent<A> event) {
      boolean raised = com.goonercraft.client.ArtifactPoses.raisingCrystal();
      event.getController().setAnimation(raised
         ? RawAnimation.begin().then("animation.amalyth_crystal.raise", LoopType.HOLD_ON_LAST_FRAME)
         : RawAnimation.begin().then("animation.amalyth_crystal.idle", LoopType.LOOP));
      return PlayState.CONTINUE;
   }

   @Override
   public AnimatableInstanceCache getAnimatableInstanceCache() {
      return this.cache;
   }

   /// Used on his Amalyth: she goes back into the crystal.
   @EventBusSubscriber(modid = Main.MODID)
   public static final class Events {
      private Events() {
      }

      /// The raise runs here, not in the item's use callbacks, so letting go of the button doesn't stop it.
      @SubscribeEvent
      public static void onPlayerTick(net.neoforged.neoforge.event.tick.PlayerTickEvent.Post event) {
         if (!(event.getEntity() instanceof ServerPlayer player) || RAISING.isEmpty()) {
            return;
         }

         Long start = RAISING.get(player.getUUID());
         if (start == null) {
            return;
         }

         ServerLevel level = (ServerLevel)player.level();
         int held = (int)(level.getGameTime() - start);
         if (held < 0 || held >= CALL_TICKS || !player.isAlive()) {
            RAISING.remove(player.getUUID());
            if (held >= CALL_TICKS && player.isAlive()) {
               raiseDone(level, player);
            }

            return;
         }

         raiseTick(level, player, held);
      }

      @SubscribeEvent
      public static void onEntityInteract(PlayerInteractEvent.EntityInteract event) {
         if (CRYSTAL == null || !event.getItemStack().is(CRYSTAL) || !(event.getTarget() instanceof AmalythEntity amalyth)) {
            return;
         }

         event.setCanceled(true);
         event.setCancellationResult(InteractionResult.SUCCESS);
         if (event.getEntity() instanceof ServerPlayer player) {
            AmalythSummons.dismiss(player, amalyth);
         }
      }
   }
}
