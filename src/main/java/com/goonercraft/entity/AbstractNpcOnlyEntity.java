package com.goonercraft.entity;

import com.goonercraft.util.Reference;
import net.minecraft.core.BlockPos;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.Level;

/**
 * <b>Role.</b> Base class for NPC-only girls that expose their appearance as a
 * packed model-code "DNA" string and a synced action/target pair — currently
 * {@link GoblinEntity}.
 * <p>
 * <b>State.</b> Data-manager keys with EXPLICIT ids — do not reorder or
 * re-id: {@link #CURRENT_ACTION} (119) = skin/body color name,
 * {@link #ACTION_TARGET_POS} (120) = eye color packed as {@link BlockPos},
 * {@link #APPEARANCE_DNA} (121) = the model-code DNA string. The DNA is
 * registered only on the server (or non-{@link SexWorldClient} worlds);
 * {@code tickClientDataCheck()} detects data-manager changes client-side and
 * clears the renderer's bone-color cache.
 * <p>
 * <b>Pitfalls.</b> The DNA format is a
 * dash-separated, zero-padded number list (see {@link #appendPaddedNumber}),
 * consumed by {@link #getModelCodeParts} and the renderer; {@link GoblinEntity}
 * appends a trailing segment (index 9) that holds the model-part index.
 */
public abstract class AbstractNpcOnlyEntity extends BaseGirlEntity {
   public static final EntityDataAccessor<String> CURRENT_ACTION = SynchedEntityData.defineId(AbstractNpcOnlyEntity.class, EntityDataSerializers.STRING);
   public static final EntityDataAccessor<BlockPos> ACTION_TARGET_POS = SynchedEntityData.defineId(AbstractNpcOnlyEntity.class, EntityDataSerializers.BLOCK_POS);
   public static final EntityDataAccessor<String> APPEARANCE_DNA = SynchedEntityData.defineId(AbstractNpcOnlyEntity.class, EntityDataSerializers.STRING);
   String lastCachedAction = null;
   String lastCachedDNA = null;
   BlockPos lastCachedTargetPos = null;

   protected AbstractNpcOnlyEntity(EntityType<? extends AbstractNpcOnlyEntity> type, Level world) {
      super(type, world);
   }

   /// Subclasses register CURRENT_ACTION / ACTION_TARGET_POS themselves (like in 1.12).
   @Override
   protected void entityInit() {
      super.entityInit();
      this.entityDataManager.register(APPEARANCE_DNA, this.buildModelCodeDNA(new StringBuilder()));
   }

   @Override
   public void onUpdate() {
      super.onUpdate();
      this.tickClientDataCheck();
   }

   /**
    * CLIENT-side: caches the synced action/DNA/target triplet and clears the
    * renderer's bone-color cache whenever any element changes. Prevents stale
    * colors after skin/eye/wardrobe edits on the server.
    */
   void tickClientDataCheck() {
      if (this.level().isClientSide()) {
         String action = this.getEntityData().get(CURRENT_ACTION);
         String dna = this.getEntityData().get(APPEARANCE_DNA);
         BlockPos targetPos = this.getEntityData().get(ACTION_TARGET_POS);
         if (this.lastCachedAction == null) {
            this.lastCachedAction = action;
            this.lastCachedDNA = dna;
            this.lastCachedTargetPos = targetPos;
         } else {
            if (!this.lastCachedDNA.equals(dna) || !this.lastCachedAction.equals(action) || !this.lastCachedTargetPos.equals(targetPos)) {
               this.clearBoneColors();
            }

            this.lastCachedAction = action;
            this.lastCachedDNA = dna;
            this.lastCachedTargetPos = targetPos;
         }
      }
   }

   protected abstract void clearBoneColors();

   abstract String buildModelCodeDNA(StringBuilder builder);

   /**
    * Appends {@code value} as a zero-padded (2-digit) dash-terminated segment
    * of the model-code DNA string. Keeps every DNA segment a fixed width so
    * the string can be split by {@code "-"} and indexed positionally.
    */
   public static void appendPaddedNumber(StringBuilder builder, int number) {
      if (number < 10) {
         builder.append(0);
      }

      builder.append(number);
      builder.append("-");
   }

   /**
    * Appends a uniformly-random segment in {@code [0, bound]} as a padded
    * dash-terminated DNA segment (used for randomization of trait ranges).
    */
   public static void appendRandomSegment(StringBuilder builder, int bound) {
      int digit = Reference.RANDOM.nextInt(bound + 1);
      if (digit < 10) {
         builder.append(0);
      }

      builder.append(digit);
      builder.append("-");
   }

   /**
    * Appends a Gaussian-weighted gene segment: samples a value from a
    * bell-curve over [-2.5, 2.5] and writes its two fractional digits as the
    * DNA segment (drives naturally-distributed trait values like size).
    */
   public static void appendRandomGene(StringBuilder builder) {
      double weight = Reference.RANDOM.nextDouble();
      double geneValue = Math.pow(Math.E, -Math.pow(-2.5 + 5.0 * weight, 2.0));
      String formatted = String.format("%.2f", geneValue);
      String[] parts = formatted.split("\\.");
      if (parts.length < 2) {
         parts = formatted.split(",");
      }

      formatted = parts[1];
      builder.append(formatted).append("-");
   }

   public static void appendPaddedLetter(StringBuilder builder, int bound) {
      int digit = Reference.RANDOM.nextInt(bound);
      if (digit < 10) {
         builder.append(0);
      }

      builder.append(digit);
      builder.append("-");
   }

   /// Works for AbstractNpcOnlyEntity and former kobold player form entities (1.12 shared the data id between their part-code keys).
   public static String[] getModelCodeParts(BaseGirlEntity girl) {
      return girl.getEntityData().get(girl.portPartsKey()).split("-");
   }

}
