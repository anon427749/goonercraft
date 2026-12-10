package com.goonercraft.util;

import com.goonercraft.entity.BaseGirlEntity;
import net.minecraft.network.chat.Component;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageType;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * DamageSource for succubus-style drain attacks (Galath's leech, Amalyth's catch): the one damage a player takes
 * from the girl of his scene ({@link GirlCombatProtection}).
 */
public class SuccubusDamageSource extends DamageSource {
   BaseGirlEntity galathEntity;
   Vec3 sourcePos;

   // 1.12 used the custom message id "galath" only for the death message, which is overridden below
   public SuccubusDamageSource(BaseGirlEntity galath) {
      super(galath.damageSources().generic().typeHolder(), galath, galath, galath.position());
      this.galathEntity = galath;
      this.sourcePos = galath.position();
   }

   public Component getDeathMessage(LivingEntity victim) {
      return Component.literal(victim.getName().getString() + " got his cum drained by a Succubus");
   }

   @Override
   public Component getLocalizedDeathMessage(LivingEntity victim) {
      return this.getDeathMessage(victim);
   }

   public boolean isUnblockable() {
      return true;
   }

   public boolean canHarmInCreative() {
      return true;
   }

   // 1.12 isUnblockable / canHarmInCreative are damage type tags in 26.3
   @Override
   public boolean is(TagKey<DamageType> tag) {
      if (tag == DamageTypeTags.BYPASSES_ARMOR && this.isUnblockable()) {
         return true;
      }

      return tag == DamageTypeTags.BYPASSES_INVULNERABILITY && this.canHarmInCreative() ? true : super.is(tag);
   }

   @Nullable
   public Entity getImmediateSource() {
      return this.galathEntity;
   }

   @Nullable
   public Entity getTrueSource() {
      return this.galathEntity;
   }

   @Nullable
   public Vec3 getDamageLocation() {
      return this.sourcePos;
   }
}
