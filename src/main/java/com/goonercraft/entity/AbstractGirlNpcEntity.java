package com.goonercraft.entity;

import com.goonercraft.client.entity.PortEntityClient;
import com.goonercraft.entity.ai.GirlFollowGoal;
import com.goonercraft.item.CondomItem;
import com.goonercraft.networking.PlayerActionPacket;
import com.goonercraft.networking.PacketHandler;
import com.goonercraft.networking.SendCompanionHomePacket;
import com.goonercraft.networking.SetNewHomePacket;
import com.goonercraft.util.Reference;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.transfer.item.ItemResource;

/**
 * <b>Role.</b> Base class for the NPC (non-player) girls that follow and fight
 * alongside a player — Jenny, Bia, Luna, Ellie, Bee, Goblin and the rest.
 * Adds a 10-slot inventory ({@link ItemStackHandler}), weapon/bow/armor slots
 * synced via the data manager, an attack-mode parameter and the follow AI
 * ({@link GirlFollowGoal}).
 * <p>
 * <b>State.</b> Data-manager keys {@code WEAPON/BOW/HELMET_SLOT/CHEST_SLOT/LEGS_SLOT/BOOTS_SLOT}
 * (IDs 117..112) mirror {@link #inventory} slots 0..5 every AI tick;
 * {@code ATTACK_MODE} (ID 111) is set by the follow goal (0 = idle, 1 = melee,
 * 2 = bow). {@code TROPHIES} mirrors the loads of the condom garter (slots
 * {@link #TROPHY_FIRST}..+{@link #TROPHY_COUNT}, see {@link #isTrophy}). IDs 111-117 must NOT be reordered — they are a contiguous block
 * above the {@link BaseGirlEntity} keys and are referenced by the client
 * renderer and {@link GirlFollowGoal}.
 * <p>
 * <b>Pitfalls.</b> {@link #updateAITasks()} force-sets {@code HAND_STATES} to
 * {@code "1"} every tick (combat hand-raise flag) — do not "fix" this. The
 * {@code downed} flag is cleared here when the girl has no master; combat
 * downed-state transitions live in {@link GirlFollowGoal.DownedEvents}.
 */
public abstract class AbstractGirlNpcEntity extends BaseGirlEntity implements Companion {
   public int nextAttack = 1;
   public int slashSwordRot;
   public int stabSwordRot = 0;
   public int holdBowRot;
   public Vec3 swordOffsetStab = Vec3.ZERO;
   public boolean downed;
   /// The condom garter: the used condoms she keeps hang filled from a band around her left thigh (the trophies of her
   /// scenes). Slots [#TROPHY_FIRST].. hold one filled condom each ([#isTrophy]); their loads go to the client through
   /// [#TROPHIES] ([#trophyLoads]) for the renderer.
   public static final int TROPHY_FIRST = 7;
   public static final int TROPHY_COUNT = 3;
   /// Her quiver: the arrows her bow shoots (one each, none with Infinity on the bow and plain arrows); no arrows, no bow.
   public static final int ARROW_SLOT = TROPHY_FIRST + TROPHY_COUNT;
   /// Old Forge `ItemStackHandler(7)` (weapon, bow, 4 armor, Luna's rod) plus the 3 garter slots and the quiver; exposed
   /// as `Capabilities.Item.ENTITY` (see [PortEntitySetup]).
   public PortItemStackHandler inventory = new PortItemStackHandler(ARROW_SLOT + 1) {
      @Override
      public boolean isValid(int index, ItemResource resource) {
         return !isTrophySlot(index) || isTrophy(resource.toStack());
      }

      @Override
      public boolean isItemValid(int slot, ItemStack stack) {
         return !isTrophySlot(slot) || isTrophy(stack);
      }

      @Override
      protected int getCapacity(int index, ItemResource resource) {
         return isTrophySlot(index) ? 1 : super.getCapacity(index, resource);
      }

      @Override
      public int getSlotLimit(int slot) {
         return isTrophySlot(slot) ? 1 : super.getSlotLimit(slot);
      }

      @Override
      protected void onContentsChanged(int index, ItemStack previousContents) {
         super.onContentsChanged(index, previousContents);
         if (isTrophySlot(index)) {
            AbstractGirlNpcEntity.this.syncTrophies();
         }
      }
   };
   /// Loads of the garter's condoms, slot by slot, comma separated ("3,4,0"; 0 = empty), see [#trophyLoads].
   public static final EntityDataAccessor<String> TROPHIES = SynchedEntityData.defineId(AbstractGirlNpcEntity.class, EntityDataSerializers.STRING);

   protected AbstractGirlNpcEntity(EntityType<? extends AbstractGirlNpcEntity> type, Level world) {
      super(type, world);
      if (this.inventory.getStackInSlot(0) == ItemStack.EMPTY) {
         this.inventory.setStackInSlot(0, new ItemStack(Items.IRON_SWORD));
      }

      if (this.inventory.getStackInSlot(1) == ItemStack.EMPTY) {
         this.inventory.setStackInSlot(1, new ItemStack(Items.BOW));
         this.inventory.setStackInSlot(ARROW_SLOT, new ItemStack(Items.ARROW, 16));
      }
   }

   @Override
   protected void entityInit() {
      super.entityInit();
      this.entityDataManager.register(TROPHIES, "");
   }

   public static boolean isTrophySlot(int slot) {
      return slot >= TROPHY_FIRST && slot < TROPHY_FIRST + TROPHY_COUNT;
   }

   /// What the garter takes: a used condom (with at least one load in it).
   public static boolean isTrophy(ItemStack stack) {
      return stack.getItem() instanceof CondomItem && CondomItem.fills(stack) > 0;
   }

   /// SERVER: writes the garter's condoms into [#TROPHIES] (`loads/rgb` per slot), on a change of its slots, after
   /// loading, and every second from [#updateAITasks] (the menu changes them through the item transfer API, which
   /// doesn't always call `onContentsChanged` - the garter then never showed).
   void syncTrophies() {
      if (this.level() == null || this.level().isClientSide()) {
         return;
      }

      StringBuilder loads = new StringBuilder();
      for (int i = 0; i < TROPHY_COUNT; i++) {
         if (i > 0) {
            loads.append(',');
         }

         ItemStack stack = TROPHY_FIRST + i < this.inventory.getSlots() ? this.inventory.getStackInSlot(TROPHY_FIRST + i) : ItemStack.EMPTY;
         loads.append(isTrophy(stack) ? CondomItem.fills(stack) + "/" + CondomItem.latexRgb(stack) : "0");
      }

      if (!loads.toString().equals(this.getEntityData().get(TROPHIES))) {
         this.getEntityData().set(TROPHIES, loads.toString());
      }
   }

   /// The loads of the garter's condoms, slot by slot (0 = empty slot); readable on both sides.
   public int[] trophyLoads() {
      int[] loads = new int[TROPHY_COUNT];
      String[] parts = this.getEntityData().get(TROPHIES).split(",");
      for (int i = 0; i < TROPHY_COUNT && i < parts.length; i++) {
         try {
            loads[i] = Math.max(0, Integer.parseInt(parts[i].split("/")[0].trim()));
         } catch (NumberFormatException e) {
            loads[i] = 0;
         }
      }

      return loads;
   }

   @Override
   public PortItemStackHandler inventory() {
      return this.inventory;
   }

   @Override
   public boolean isDowned() {
      return this.downed;
   }

   @Override
   public void setDowned(boolean downed) {
      this.downed = downed;
   }

   @Override
   protected void initEntityAI() {
      super.initEntityAI();
      this.tasks.addTask(1, new GirlFollowGoal(this));
      this.tasks.addTask(4, new com.goonercraft.entity.ai.GirlNightHomeGoal(this));   // home at night
   }

   public void onArriveHome() {
   }

   /**
    * Called on both sides every AI tick. Regenerates the girl (heal + heart
    * particles) every 80 ticks when hurt, clears the {@code downed} flag when
    * unbounded, and re-syncs the inventory slots into the data manager so the
    * client renderer and follow-goal see current equipment.
    * <p>
    * SERVER-side for the heal/particle branch (uses {@link WorldServer});
    * the data-manager writes run on both sides.
    */
   /// The latex colours of the garter's condoms, slot by slot (RGB; plain green when unknown).
   public int[] trophyColors() {
      int[] colors = new int[TROPHY_COUNT];
      String[] parts = this.getEntityData().get(TROPHIES).split(",");
      for (int i = 0; i < TROPHY_COUNT; i++) {
         colors[i] = 0x52D66B;
         String[] slot = i < parts.length ? parts[i].split("/") : new String[0];
         if (slot.length > 1) {
            try {
               colors[i] = Integer.parseInt(slot[1].trim());
            } catch (NumberFormatException ignored) {
               // plain green
            }
         }
      }

      return colors;
   }

   @Override
   public void updateAITasks() {
      super.updateAITasks();
      if (this.tickCount % 20 == 0) {
         this.syncTrophies();
      }

      if (this.tickCount % 80 == 0 && this.getHealth() != this.getMaxHealth()) {
         if (!this.hasMaster()) {
            this.heal(1.0F);
         } else {
            List<Monster> mobs = this.level()
               .getEntitiesOfClass(
                  Monster.class,
                  new AABB(
                     Vec3.atLowerCornerOf(BlockPos.containing(this.getX() - 7.0, this.getY() - 1.0, this.getZ() - 7.0)),
                     Vec3.atLowerCornerOf(BlockPos.containing(this.getX() + 7.0, this.getY() + 1.0, this.getZ() + 7.0))
                  )
               );
            int healAmount = mobs.isEmpty() ? 4 : 1;
            this.heal(healAmount);
            ((ServerLevel)this.level())
               .sendParticles(
                  ParticleTypes.HEART,
                  this.getX(),
                  this.getY() + 1.0 + Reference.RANDOM.nextDouble(),
                  this.getZ(),
                  healAmount,
                  1.0,
                  1.0,
                  1.0,
                  Reference.RANDOM.nextGaussian()
               );
         }
      }

      if (this.downed && !this.hasMaster()) {
         this.downed = false;
      }

      this.getEntityData().set(HAND_STATES, Byte.valueOf("1"));
   }

   /// Her gear to the clients (her model, her menu's gear panel) every tick, AI or not.
   @Override
   public void onUpdate() {
      super.onUpdate();
      Companion.syncGear(this);
   }

   /**
    * CLIENT-side action dispatch from the interaction GUI:
    * {@code followme} binds the acting player as master (via
    * {@link ChangeDataParameterPacket} through {@code changeDataParameterFromClient}),
    * {@code stopfollowme}/{@code gohome} send the girl home, {@code equipment}
    * opens the equipment GUI and {@code setnewhome} stores a new home position.
    * Ordering: the packet names must stay in sync with {@link GirlFollowGoal}
    * and the GUI action strings.
    */
   @Override
   public void doAction(String actionName, UUID playerUuid) {
      Companion.doCompanionAction(this, actionName, playerUuid);
   }

   @Override
   public void onArriveHomeCompanion() {
      this.onArriveHome();
   }

   @Override
   public void writeEntityToNBT(ValueOutput nbt) {
      this.inventory.portSave(nbt, "inventory");
      super.writeEntityToNBT(nbt);
   }

   @Override
   public void readEntityFromNBT(ValueInput nbt) {
      super.readEntityFromNBT(nbt);
      this.inventory.portLoad(nbt, "inventory");
      this.syncTrophies();
   }

}
