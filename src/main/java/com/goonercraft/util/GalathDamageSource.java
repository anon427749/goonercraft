package com.goonercraft.util;

import com.goonercraft.entity.GalathEntity;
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
 * DamageSource for galath attacks.
 */
public class GalathDamageSource extends DamageSource {
   GalathEntity galathEntity;
   Vec3 sourcePos;

   // 1.12 used the custom message id "galath" only for the death message, which is overridden below
   public GalathDamageSource(GalathEntity galath) {
      super(galath.damageSources().generic().typeHolder(), galath, galath, galath.position());
      this.galathEntity = galath;
      this.sourcePos = galath.position();
   }

   public Component getDeathMessage(LivingEntity victim) {
      return Component.literal(victim.getName().getString() + " was slain by Galath");
   }

   @Override
   public Component getLocalizedDeathMessage(LivingEntity victim) {
      return this.getDeathMessage(victim);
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
