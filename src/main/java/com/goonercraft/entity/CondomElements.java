package com.goonercraft.entity;

import com.goonercraft.scene.SceneDefinition;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.player.Player;

/// SERVER: the elemental girls and their condoms (roadmap 7), run by [Pregnancy] for every scene:
///
/// | girl | without protection | protects | a normal condom |
/// |---|---|---|---|
/// | blaze girl | burns him: fire damage every 1.5 s | an ice condom, or Fire Resistance | burns up on entry |
/// | snow girl | freezes him: freeze damage every 1.5 s | a fire condom | freezes and shatters on entry |
///
/// It all starts when he is in her ([#inside]: her step is past the entry), not when the scene starts - so the x-ray
/// shows the condom burning up / shattering on him and she doesn't hurt him while she is still getting into position.
/// Burning / shattering shows for [#DESTROY_TICKS] ([BaseGirlEntity#CONDOM_BURNING] / [BaseGirlEntity#CONDOM_FREEZING],
/// drawn as spots spreading over it, see `GirlRenderer.drawLatex`); then it is gone - the scene goes on as without a
/// condom (the load goes into her) and nothing comes back. A fire condom in the blaze girl and an ice one in the snow girl
/// hold, but don't protect him.
public final class CondomElements {
   static final int DESTROY_TICKS = 40;
   static final int DAMAGE_EVERY = 30;

   private CondomElements() {
   }

   /// `fire` (blaze girl), `ice` (snow girl) or null: her type's element ([com.goonercraft.girl.GirlType#element]).
   static String element(BaseGirlEntity girl) {
      return com.goonercraft.girl.GirlTypes.element(girl);
   }

   /// The condom kind that protects against her element.
   static String antidote(String element) {
      return "fire".equals(element) ? "ice" : "fire";
   }

   /// Whether he is in her now: her step is a thrusting one - past `start` in the x-ray's mapping, or (no x-ray) a
   /// looping step. A start whose x-ray names the moment he enters (`enter`, seconds into the step) counts from then:
   /// he is in her well before her start animation ends, and the condom should go when the x-ray shows him going in.
   static boolean inside(BaseGirlEntity girl, SceneDefinition scene, Pregnancy.Watch watch) {
      SceneDefinition.Step step = scene == null ? null : scene.stepOf(girl.getCurrentAction());
      if (step == null) {
         return false;
      }

      if (!step.name.equals(watch.step)) {
         watch.step = step.name;
         watch.stepSince = watch.ticks;
      }

      String simAction = scene.xray == null ? null : scene.xray.steps.get(step.name);
      if ("start".equals(simAction) && scene.xray.enter >= 0.0) {
         return (watch.ticks - watch.stepSince) / 20.0 >= scene.xray.enter;
      }

      return simAction != null ? !"start".equals(simAction) : step.loop;
   }

   /// Whether her partner is safe from her element right now: a whole condom of the other element (a fire condom in the
   /// snow girl, an ice one in the blaze girl), or Fire Resistance against the blaze girl.
   static boolean protects(BaseGirlEntity girl, Player player, Pregnancy.Watch watch) {
      String element = element(girl);
      if (element == null || player == null) {
         return false;
      }

      String kind = watch == null ? "" : watch.look.split("[|]", -1)[0];
      boolean condom = watch != null && watch.condom >= 0 && watch.condom != BaseGirlEntity.CONDOM_WARDEN && antidote(element).equals(kind)
         && watch.condom != BaseGirlEntity.CONDOM_BURNING && watch.condom != BaseGirlEntity.CONDOM_FREEZING;
      return condom;   // only the right condom keeps her heat / cold off him (the user: "fire and ice condom needed")
   }

   /// Every server tick of the scene (`watch.ticks` counts them): once he is in her a normal condom starts burning up /
   /// freezing and is gone [#DESTROY_TICKS] later; an unprotected partner takes damage while in her. Updates
   /// `watch.condom` (and returns whether it changed).
   static boolean tick(BaseGirlEntity girl, ServerLevel level, Player player, Pregnancy.Watch watch) {
      String element = element(girl);
      if (element == null || player == null) {
         return false;
      }

      String kind = watch.look.split("[|]", -1)[0];
      int before = watch.condom;
      boolean inside = inside(girl, watch.scene, watch);
      boolean normal = watch.condom >= 0 && watch.condom < BaseGirlEntity.CONDOM_BURNING && watch.condom != BaseGirlEntity.CONDOM_TORN;
      if (inside && normal && watch.destroyStart < 0 && !element.equals(kind) && !antidote(element).equals(kind)) {
         watch.destroyStart = watch.ticks;
         watch.condom = "fire".equals(element) ? BaseGirlEntity.CONDOM_BURNING : BaseGirlEntity.CONDOM_FREEZING;
      }

      boolean destroying = watch.condom == BaseGirlEntity.CONDOM_BURNING || watch.condom == BaseGirlEntity.CONDOM_FREEZING;
      if (destroying && watch.ticks - watch.destroyStart >= DESTROY_TICKS) {
         player.sendOverlayMessage(Component.translatable(watch.condom == BaseGirlEntity.CONDOM_BURNING ? com.goonercraft.girl.Pronouns.key(girl, "goonercraft.condom.burnt") : "goonercraft.condom.shattered"));
         watch.condom = -1;
      }

      boolean protectedByCondom = watch.condom >= 0 && watch.condom != BaseGirlEntity.CONDOM_WARDEN && antidote(element).equals(kind)
         && watch.condom != BaseGirlEntity.CONDOM_BURNING && watch.condom != BaseGirlEntity.CONDOM_FREEZING;
      boolean protectedByPotion = false;
      if (inside && !protectedByCondom && !protectedByPotion && ++watch.insideTicks % DAMAGE_EVERY == 0) {
         player.hurtServer(level, "fire".equals(element) ? level.damageSources().inFire() : level.damageSources().freeze(), 1.0F);
      }

      return watch.condom != before;
   }
}
