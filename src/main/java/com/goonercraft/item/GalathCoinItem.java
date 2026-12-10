package com.goonercraft.item;

import com.goonercraft.client.item.GalathCoinClient;
import com.geckolib.animatable.GeoAnimatable;
import com.geckolib.animatable.GeoItem;
import com.geckolib.animatable.client.GeoRenderProvider;
import com.geckolib.animatable.instance.AnimatableInstanceCache;
import com.geckolib.animatable.manager.AnimatableManager;
import com.geckolib.animation.RawAnimation;
import com.geckolib.animation.object.PlayState;
import com.geckolib.renderer.GeoItemRenderer;
import com.geckolib.util.GeckoLibUtil;
import com.goonercraft.PortRegistries;
import com.goonercraft.entity.anim.PortAnimationEvent;
import com.goonercraft.entity.anim.GirlAnimationController;
import com.goonercraft.entity.Action;
import com.goonercraft.entity.BaseGirlEntity;
import com.goonercraft.entity.GalathEntity;
import com.goonercraft.networking.PacketHandler;
import com.goonercraft.networking.InformOfOwnershipPacket;
import com.goonercraft.util.SoundHandler;
import com.goonercraft.util.VectorMath;
import com.goonercraft.save.GalathOwnersData;
import com.goonercraft.util.RotationHelper;
import java.util.ConcurrentModificationException;
import java.util.Locale;
import java.util.UUID;
import java.util.function.Consumer;
import javax.annotation.Nullable;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.particles.PowerParticleOption;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent.PlayerChangedDimensionEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent.EntityInteract;

/// 1.12 → 26.3: player `getEntityData()` → `getPersistentData()`; `world.playSound(x, y, z, ..., false)` (a local
/// client sound) → `playLocalSound`; `onUpdate` keeps its shape: the server half runs from `inventoryTick`, the
/// client half from [PortGeoItemsClient]; the 1.12 `@SideOnly(CLIENT)` code that touches client classes (local
/// player, particle engine) is in [GalathCoinClient]. The TEISR is the GeckoLib 5 render provider ([GalathCoinRenderer]); item model
/// definition `items/galath_coin.json` (1.12 model "galath_coin").
/**
 * <b>Role.</b> The Galath coin — binds a defeated succubus to her victor
 * (ownership via {@link GalathOwnersData}) and summons/dismisses her.
 * <p>
 * <b>Flow.</b> Right-click starts a 4-second summon window (activation time in
 * the player's entity data); on the client, energy particles stream from the
 * coin to the summon point; after the window the server spawns the
 * {@link GalathEntity} ({@link #writeCooldownNBT} SERVER branch) and grants
 * ownership. Right-clicking the owned Galath starts the de-summon animation;
 * the summon/de-summon particle visuals run client-side while the timestamps
 * advance on both sides.
 * <p>
 * <b>Pitfalls.</b> The timing keys ({@code goonercraft:galath_coin_activation_time},
 * {@code ..._deactivation_time}, {@code ..._de_summoning_animation_time}) are
 * the single source of truth for the animation state machine — both sides must
 * agree on the 4000/1000/3000 ms windows or the girl desyncs. The client-side
 * {@link #clientOwned} mirrors ownership; see
 * {@link InformOfOwnershipPacket}.
 */
public class GalathCoinItem extends Item implements GeoItem {
   /// CLIENT: whether this player owns a Galath (sent by the server, [com.goonercraft.networking.InformOfOwnershipPacket]).
   /// Gates the coin's use and look. Not saved.
   public static boolean clientOwned = true;
   public static GalathCoinItem GALATH_COIN;
   public static final long SUMMON_DURATION = 4000L;
   public static final long ANIMATION_START_DELAY = 1000L;
   public static final long ANIMATION_END_DELAY = 3000L;
   public static final float HORIZONTAL_OFFSET = 0.1F;
   public static final float BASE_VERTICAL_OFFSET = -0.01F;
   public static final float PITCH_MULTIPLIER = 0.0015F;
   public static final float SPAWN_DISTANCE = 2.0F;
   public static final float HEIGHT_OFFSET = 1.5F;
   public static final float PARTICLE_VELOCITY = 0.03F;
   public static final float PARTICLE_COUNT = 100.0F;
   public static final float PARTICLE_VELOCITY_SPREAD = 0.2F;
   public static final float PARTICLE_SPAWN_SPREAD = 1.5F;
   public static final String ACTIVATION_TIME_KEY = "goonercraft:galath_coin_activation_time";
   public static final String DEACTIVATION_TIME_KEY = "goonercraft:galath_coin_deactivation_time";
   public static final String DE_SUMMON_ANIMATION_KEY = "goonercraft:galath_coin_de_summoning_animation_time";
   public static final String DESCRIPTION = "Beaten and freed from Amalyth's mark, the succubus snaps off the horn the seal was burned into and gives it to her master. Blowing the horn calls her, using it on her sends her away again";
   private final AnimatableInstanceCache animationFactory = GeckoLibUtil.createInstanceCache(this);
   GirlAnimationController<GalathCoinItem> controller;

   public GalathCoinItem(Item.Properties properties) {
      // old maxStackSize = 1
      super(properties.stacksTo(1));
   }

   public static void register() {
      // 1.12 translation key "galath_coin" (26.3: item.goonercraft.<name>); 1.12 put it in no creative tab
      PortRegistries.ITEMS.registerItem("galath_coin".toLowerCase(Locale.ROOT), p -> GALATH_COIN = new GalathCoinItem(p));
   }

   /// Old `setTileEntityItemStackRenderer(new GalathCoinRenderer())`.
   @Override
   public void createGeoRenderer(Consumer<GeoRenderProvider> consumer) {
      consumer.accept(com.goonercraft.client.item.ItemRenderProviders.galathCoin());
   }

   @Override
   public InteractionResult use(Level world, Player player, InteractionHand hand) {
      CompoundTag entityData = player.getPersistentData();
      InteractionResult result = InteractionResult.FAIL;
      if (entityData.getLongOr("goonercraft:galath_coin_deactivation_time", 0L) != 0L) {
         return result;
      } else if (entityData.getLongOr("goonercraft:galath_coin_activation_time", 0L) != 0L) {
         return result;
      } else if (state(player.getItemInHand(hand)) == State.LOST || !world.isClientSide() && GalathOwnersData.isLost(player.getUUID())) {
         world.playLocalSound(player.getX(), player.getY(), player.getZ(), net.minecraft.sounds.SoundEvents.GOAT_HORN_SOUND_VARIANTS.get(7).value(), SoundSource.PLAYERS, 0.4F, 0.5F, false);
         if (!world.isClientSide()) {
            player.sendOverlayMessage(net.minecraft.network.chat.Component.translatable("galath.horn.empty").withStyle(net.minecraft.ChatFormatting.GRAY));
         }

         return InteractionResult.FAIL;
      } else if (!this.canSummon(world, player)) {
         world.playLocalSound(player.getX(), player.getY(), player.getZ(), SoundHandler.MISC_BEEW[0], SoundSource.PLAYERS, 1.0F, 1.0F, false);
         return InteractionResult.SUCCESS;
      } else {
         world.playLocalSound(player.getX(), player.getY(), player.getZ(), SoundHandler.MISC_WEOWEO[1], SoundSource.PLAYERS, 0.6F, 1.0F, false);
         entityData.putLong("goonercraft:galath_coin_activation_time", System.currentTimeMillis());
         player.startUsingItem(hand);   // he lifts the horn to his lips and blows (the goat horn's pose)
         if (world instanceof ServerLevel level) {
            hornCall(level, player);
         }

         return InteractionResult.CONSUME;
      }
   }

   /// How long he blows the horn (ticks).
   static final int HORN_TICKS = 60;

   @Override
   public net.minecraft.world.item.ItemUseAnimation getUseAnimation(ItemStack stack) {
      return net.minecraft.world.item.ItemUseAnimation.TOOT_HORN;
   }

   @Override
   public int getUseDuration(ItemStack stack, net.minecraft.world.entity.LivingEntity user) {
      return HORN_TICKS;
   }

   /// SERVER: her horn's call, heard by everyone around: a goat horn played low and long under a dragon's growl.
   static void hornCall(ServerLevel level, Player player) {
      level.playSound(null, player.getX(), player.getY(), player.getZ(), net.minecraft.sounds.SoundEvents.GOAT_HORN_SOUND_VARIANTS.get(1).value(),
         SoundSource.PLAYERS, 3.0F, 0.55F);
      level.playSound(null, player.getX(), player.getY(), player.getZ(), net.minecraft.sounds.SoundEvents.ENDER_DRAGON_GROWL, SoundSource.PLAYERS, 0.35F, 0.7F);
   }

   /// SERVER, while the call rolls out: a ring of nether embers sweeps out over the ground from his feet (6 blocks in
   /// 1.5 s), with a few lava pops as it starts.
   static void hornShockwave(ServerLevel level, Player player, long elapsed) {
      if (elapsed < 250L || elapsed > 1900L) {
         return;
      }

      double radius = (elapsed - 250L) / 1650.0 * 6.0;
      int points = 10 + (int)(radius * 7.0);
      double turn = level.getGameTime() * 0.37;
      for (int i = 0; i < points; i++) {
         double a = turn + i * Math.PI * 2.0 / points;
         double x = player.getX() + Math.cos(a) * radius, z = player.getZ() + Math.sin(a) * radius;
         level.sendParticles(i % 3 == 0 ? ParticleTypes.SOUL_FIRE_FLAME : ParticleTypes.FLAME, x, player.getY() + 0.15, z, 1, 0.05, 0.05, 0.05, 0.01);
         if (i % 4 == 0) {
            level.sendParticles(ParticleTypes.SMALL_FLAME, x, player.getY() + 0.4, z, 1, 0.1, 0.2, 0.1, 0.02);
         }
      }

      if (elapsed < 450L) {
         level.sendParticles(ParticleTypes.LAVA, player.getX(), player.getY() + 0.3, player.getZ(), 3, 0.6, 0.1, 0.6, 0.0);
      }
   }

   boolean canSummon(Level world, Player player) {
      return !world.isClientSide() ? !GalathOwnersData.hasOwner(player.getUUID()) : !clientOwned;
   }

   @SubscribeEvent
   public void onEntityInteract(EntityInteract event) {
      Player player = event.getEntity();
      ItemStack stack = player.getItemInHand(event.getHand());
      if (GALATH_COIN.equals(stack.getItem())) {
         Entity target = event.getTarget();
         if (target instanceof GalathEntity) {
            GalathEntity galath = (GalathEntity)target;
            if (player.getUUID().equals(galath.getMasterUUID())) {
               player.level()
                  .playLocalSound(
                     player.getX(), player.getY(), player.getZ(), SoundHandler.MISC_WEOWEO[0], SoundSource.PLAYERS, 1.0F, 1.0F, false
                  );
               player.getPersistentData().putLong("goonercraft:galath_coin_deactivation_time", System.currentTimeMillis());
               if (!player.level().isClientSide() && galath.getCurrentAction() != Action.GALATH_DE_SUMMON) {
                  sendBack(galath);   // she goes back into her horn
               }

               event.setCanceled(true);
            }
         }
      }
   }

   @Override
   public void inventoryTick(ItemStack stack, ServerLevel level, Entity owner, @Nullable EquipmentSlot slot) {
      this.onUpdate(stack, level, owner, -1, slot == EquipmentSlot.MAINHAND);
      if (owner instanceof Player player) {
         showState(stack, GalathOwnersData.isLost(player.getUUID()) ? State.LOST : GalathOwnersData.hasOwner(player.getUUID()) ? State.OUT : State.IN);
      }
   }

   /// Where her horn's Galath is, for its holder: inside it (ready to call), out in the world, or dead (it is empty).
   public enum State {
      IN, OUT, LOST
   }

   /// SERVER: the horn shows where she is: it glints while she is inside, its look (`custom_model_data` string `in`, `out`
   /// or `lost`, picked by `items/galath_coin.json`) and its tooltip line follow too.
   static void showState(ItemStack stack, State state) {
      if (state(stack) == state && stack.has(net.minecraft.core.component.DataComponents.CUSTOM_MODEL_DATA)) {
         return;
      }

      stack.set(net.minecraft.core.component.DataComponents.CUSTOM_MODEL_DATA, new net.minecraft.world.item.component.CustomModelData(
         java.util.List.of(), java.util.List.of(), java.util.List.of(state.name().toLowerCase(Locale.ROOT)), java.util.List.of()));
      stack.set(net.minecraft.core.component.DataComponents.ENCHANTMENT_GLINT_OVERRIDE, state == State.IN);
   }

   /// The state the horn shows (IN for a horn that hasn't been in an inventory yet).
   public static State state(ItemStack stack) {
      net.minecraft.world.item.component.CustomModelData data = stack.get(net.minecraft.core.component.DataComponents.CUSTOM_MODEL_DATA);
      String name = data == null ? null : data.getString(0);
      return "lost".equals(name) ? State.LOST : "out".equals(name) ? State.OUT : State.IN;
   }

   @Override
   public void appendHoverText(ItemStack stack, Item.TooltipContext context, net.minecraft.world.item.component.TooltipDisplay display,
      Consumer<net.minecraft.network.chat.Component> tooltip, net.minecraft.world.item.TooltipFlag flag) {
      State state = state(stack);
      tooltip.accept(net.minecraft.network.chat.Component.translatable("galath.horn.state." + state.name().toLowerCase(Locale.ROOT))
         .withStyle(state == State.IN ? net.minecraft.ChatFormatting.LIGHT_PURPLE : state == State.OUT ? net.minecraft.ChatFormatting.GOLD : net.minecraft.ChatFormatting.DARK_GRAY));
   }

   /// Old `onUpdate` (server: [#inventoryTick]; client: [PortGeoItemsClient] for the local player).
   public void onUpdate(ItemStack stack, Level world, Entity entity, int slot, boolean selected) {
      if (entity instanceof Player) {
         Player player = (Player)entity;
         CompoundTag entityData = player.getPersistentData();
         long activationTime = entityData.getLongOr("goonercraft:galath_coin_activation_time", 0L);
         long deactivationTime = entityData.getLongOr("goonercraft:galath_coin_deactivation_time", 0L);
         long now = System.currentTimeMillis();
         this.writeCooldownNBT(player, entityData, now, activationTime);   // (not for her send-off: it summoned a second her)
         if (deactivationTime != 0L && now > deactivationTime + 4000L) {
            entityData.putLong("goonercraft:galath_coin_deactivation_time", 0L);
            entityData.putBoolean("goonercraft:galath_coin_de_summoning_animation_time", false);
         }

         if (world.isClientSide()) {
            this.isSummonWindow(player, now, activationTime);
            this.isCooldownElapsed(player, now, deactivationTime);
            if (player.isUsingItem() && player.getUseItem() == stack && player.tickCount % 2 == 0) {   // embers off the horn
               Vec3 mouth = player.getEyePosition().add(player.getLookAngle().scale(0.5));
               world.addParticle(ParticleTypes.SMALL_FLAME, mouth.x, mouth.y - 0.1, mouth.z, 0.0, 0.02, 0.0);
            }
         } else if (activationTime != 0L && world instanceof ServerLevel level) {
            hornShockwave(level, player, now - activationTime);
         }
      }
   }

   /// Client only.
   void isCooldownElapsed(Player player, long now, long startTime) {
      if (startTime != 0L) {
         if (now > startTime + 1000L && now < startTime + 3000L) {
            GalathEntity galath = null;

            try {
               for (BaseGirlEntity girl : BaseGirlEntity.getGirlEntityList(player.level())) {
                  if (!girl.isDead() && girl.level().isClientSide() && girl instanceof GalathEntity && player.equals(girl.getMasterPlayer())) {
                     galath = (GalathEntity)girl;
                     break;
                  }
               }
            } catch (ConcurrentModificationException cme) {
            }

            if (galath != null) {
               Vec3 targetPos = galath.getTargetPosition().add(0.0, 1.5, 0.0);
               Vec3 eyePos = player.position().add(0.0, player.getEyeHeight(), 0.0);
               Vec3 coinPos = eyePos.add(
                  VectorMath.rotateByYaw((player.getMainHandItem().getItem().equals(GALATH_COIN) ? 1 : -1) * 0.1F, -0.01F + player.getXRot() * 0.0015F, 0.0, player.yBodyRot)
               );
               float progress = (float)(now - startTime - 1000L) / 2000.0F;
               Vec3 lerpedPos = RotationHelper.lerpVec3dDouble(targetPos, coinPos, progress);
               GalathCoinClient.portAddBreath(player.level(), lerpedPos.x, lerpedPos.y, lerpedPos.z, 0.2F);
            }
         }
      }
   }

   /// Client only.
   void handleCoinClick(Player player) {
      if (GalathCoinClient.portIsLocalPlayer(player.getUUID())) {
         clientOwned = true;
      }
   }

   /// Client only.
   void isSummonWindow(Player player, long now, long startTime) {
      if (now > startTime + 1000L && now < startTime + 3000L) {
         Vec3 eyePos = player.position().add(0.0, player.getEyeHeight(), 0.0);
         Vec3 coinPos = eyePos.add(
            VectorMath.rotateByYaw((player.getMainHandItem().getItem().equals(GALATH_COIN) ? 1 : -1) * 0.1F, -0.01F + player.getXRot() * 0.0015F, 0.0, player.yBodyRot)
         );
         Vec3 summonPos = eyePos.add(player.getLookAngle().normalize().scale(2.0));
         float progress = (float)(now - startTime - 1000L) / 2000.0F;
         Vec3 lerpedPos = RotationHelper.lerpVec3dDouble(coinPos, summonPos, progress);
         GalathCoinClient.portAddBreath(player.level(), lerpedPos.x, lerpedPos.y, lerpedPos.z, 0.2F);
      }
   }

   @SubscribeEvent
   public void onPlayerChangedDimension(PlayerChangedDimensionEvent event) {
      Player player = event.getEntity();
      if (!player.level().isClientSide()) {
         UUID ownerUuid = GalathOwnersData.getOwnerOf(player);
         BaseGirlEntity girl = BaseGirlEntity.getServerGirlEntity(ownerUuid);
         if (girl != null) {
            GalathOwnersData.updateMangleliePartner((GalathEntity)girl);
            PacketHandler.networkWrapper.sendTo(new InformOfOwnershipPacket(false), (ServerPlayer)player);
         }
      }
   }

   void writeCooldownNBT(Player player, CompoundTag entityData, long now, long startTime) {
      if (startTime != 0L) {
         if (now - startTime > 4000L) {
            entityData.putLong("goonercraft:galath_coin_activation_time", 0L);
            Vec3 eyePos = player.position().add(0.0, player.getEyeHeight(), 0.0);
            Vec3 summonPos = eyePos.add(player.getLookAngle().normalize().scale(2.0));
            RandomSource random = player.getRandom();

            for (int i = 0; i < 100.0F; i++) {
               // old world.spawnParticle (does nothing on the server, like 26.3 addParticle)
               player.level()
                  .addParticle(
                     PowerParticleOption.create(ParticleTypes.DRAGON_BREATH, 1.0F),
                     summonPos.x,
                     summonPos.y,
                     summonPos.z,
                     (2.0F * random.nextFloat() - 1.0F) * 0.2F,
                     (2.0F * random.nextFloat() - 1.0F) * 0.2F,
                     (2.0F * random.nextFloat() - 1.0F) * 0.2F
                  );
            }

            Level world = player.level();
            if (world.isClientSide()) {
               this.handleCoinClick(player);
            } else {
               // in front of him at his feet (from his eyes along his look it was in the ground when he looked down)
               Vec3 flat = player.getLookAngle().multiply(1.0, 0.0, 1.0);
               Vec3 front = player.position().add(flat.lengthSqr() < 1.0E-4 ? Vec3.ZERO : flat.normalize().scale(2.5));
               GalathEntity galath = new GalathEntity(player.level(), player, front);
               Vec3 spot = galath.sceneSpot(front);   // on open floor: her circle lies on the ground
               if (!player.level().noCollision(galath, galath.getBoundingBox().move(spot.subtract(galath.position())))) {
                  spot = player.position();   // no room in front of him: where he stands
               }
               galath.setPositionAndUpdate(spot.x, spot.y, spot.z);
               galath.setYawRotation(player.getYRot() + 180.0F);   // facing him as she rises
               GalathOwnersData.grantOwnership(player, galath);
               GalathOwnersData.restorePregnancy(player.getUUID(), galath);   // still pregnant from before her horn
               player.level().addFreshEntity(galath);
               if (GalathOwnersData.isManglelieOwned(player.getUUID())) {
                  galath.canStartPussyLicking();
               }
            }
         }
      }
   }

   /// SERVER: she goes back into her horn: her desummon, then (GalathEntity#tickReturn) she is gone from the world and
   /// her horn holds her again.
   public static void sendBack(GalathEntity galath) {
      deSummonGalath(galath);
      galath.returnTicks = 1;
   }

   public static void deSummonGalath(GalathEntity galath) {
      galath.setCurrentAction(Action.GALATH_DE_SUMMON);
      galath.markDespawned();
      galath.setAnchored(true);
      galath.setTargetPosition(galath.getPositionVector());
      galath.setYawRotation(galath.getYRot());
   }

   /// Client only.
   public static void summonGalathFor(UUID ownerUuid, GalathEntity galath) {
      Level world = galath.level();
      Vec3 basePos = galath.isAnchored() ? galath.getTargetPosition() : galath.getPositionVector();
      Vec3 targetPos = basePos.add(0.0, 1.5, 0.0);
      RandomSource random = galath.getRNG();

      for (int i = 0; i < 100.0F; i++) {
         Vec3 offset = new Vec3((random.nextFloat() * 2.0F - 1.0F) * 1.5F, (random.nextFloat() * 2.0F - 1.0F) * 1.5F, (random.nextFloat() * 2.0F - 1.0F) * 1.5F);
         Vec3 spawnPos = targetPos.add(offset);
         Vec3 velocity = offset.scale(-0.03F);
         world.addParticle(
            PowerParticleOption.create(ParticleTypes.DRAGON_BREATH, 1.0F),
            spawnPos.x,
            spawnPos.y,
            spawnPos.z,
            velocity.x,
            velocity.y,
            velocity.z
         );
      }

      if (GalathCoinClient.portIsLocalPlayer(ownerUuid)) {
         clientOwned = false;
      }
   }

   public static void summonForPlayer(Player player, GalathEntity galath) {
      summonGalathFor(player.getUUID(), galath);
   }

   @Override
   public void registerControllers(AnimatableManager.ControllerRegistrar data) {
      this.controller = new GirlAnimationController<>(this, "controller", 0.0F, this::animationPredicate);
      data.add(this.controller);
   }

   /// Client only (runs during rendering).
   protected <segs extends GeoAnimatable> PlayState animationPredicate(PortAnimationEvent<segs> event) {
      CompoundTag entityData = GalathCoinClient.portLocalData();
      if (entityData.getLongOr("goonercraft:galath_coin_activation_time", 0L) == 0L && entityData.getLongOr("goonercraft:galath_coin_deactivation_time", 0L) == 0L) {
         event.getController().clearAnimationCache();
         return PlayState.STOP;
      } else {
         this.controller.setAnimation(RawAnimation.begin().thenPlay("animation.galath_coin.summon"));
         return PlayState.CONTINUE;
      }
   }

   @Override
   public AnimatableInstanceCache getAnimatableInstanceCache() {
      return this.animationFactory;
   }

   /// Old `getFactory()`.
   public AnimatableInstanceCache getFactory() {
      return this.animationFactory;
   }
}
