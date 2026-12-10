package com.goonercraft.item;

import com.mojang.serialization.Codec;
import com.goonercraft.PortRegistries;
import java.util.function.Consumer;
import com.goonercraft.entity.BaseGirlEntity;
import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.Consumables;
import net.minecraft.world.item.component.TooltipDisplay;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.registries.DeferredHolder;

/// Condom (roadmap 7): string, slimeball, string in a row. In the dick slot ([DickSlot], else the offhand) when a
/// penetration scene starts, she wears it on him for the scene ([com.goonercraft.entity.Pregnancy]): no
/// pregnancy from that scene, and it comes back with one more load in it ([#FILLS], its sprite and tooltip show how full
/// it is). At 3 loads it tears at the finish half the time, at 4 always - torn, it is gone and the load goes into her as
/// if there was none. Right-click puts an unused one on; a filled one can be drunk ([#finishUsingItem]).
public class CondomItem extends Item {
   public static CondomItem CONDOM;
   /// Loads in a used condom (absent = unused; unused condoms stack, used ones don't).
   public static DeferredHolder<DataComponentType<?>, DataComponentType<Integer>> FILLS;
   /// `fire` or `ice` (crafted with blaze powder / magma cream / a fire charge, or packed / blue ice): the elemental
   /// condoms. A fire one keeps him safe from the snow girl's cold, an ice one from the blaze girl's heat; a normal one
   /// burns up in her / freezes and shatters ([com.goonercraft.entity.CondomElements]). Absent: a normal
   /// condom. Colour: any dye ([DataComponents#DYED_COLOR], the item is in `#minecraft:dyeable`).
   public static DeferredHolder<DataComponentType<?>, DataComponentType<String>> KIND;
   /// Loads at which it may tear at the finish ([#TEAR_CHANCE]) and at which it always tears.
   public static final int RISKY = 3;
   public static final int WORN_OUT = 4;
   public static final float TEAR_CHANCE = 0.5F;
   /// The "colour" of a rainbow condom where one RGB is passed around (the garter's loads): not a colour, the drawing
   /// paints the flag's [#STRIPES] round it instead.
   public static final int RAINBOW = -2;
   /// The rainbow condom's stripes (RGB), the pride flag's six, running along its length; its sprite
   /// (`condom_latex_rainbow*.png`) has them too.
   public static final int[] STRIPES = {0xE40303, 0xFF8C00, 0xFFED00, 0x008026, 0x004CFF, 0x732982};

   /// The stripe of side `side` of `sides` round a condom.
   public static int stripe(int side, int sides) {
      return STRIPES[Math.min(STRIPES.length - 1, side * STRIPES.length / Math.max(1, sides))];
   }

   /// An RGB as drawn where one colour stands for the whole condom (the garter's knots): a rainbow one's red.
   public static int shown(int rgb) {
      return rgb == RAINBOW ? STRIPES[0] : rgb;
   }

   public CondomItem(Item.Properties properties) {
      super(properties);
   }

   public static void register() {
      FILLS = PortRegistries.DATA_COMPONENTS.registerComponentType("condom_fills", builder -> builder.persistent(Codec.INT).networkSynchronized(ByteBufCodecs.VAR_INT));
      KIND = PortRegistries.DATA_COMPONENTS.registerComponentType("condom_kind", builder -> builder.persistent(Codec.STRING).networkSynchronized(ByteBufCodecs.STRING_UTF8));
      PortRegistries.ITEMS.registerItem("condom", p -> CONDOM = new CondomItem(p.stacksTo(16)));
   }

   /// Loads in this condom (0 = unused).
   public static int fills(ItemStack stack) {
      Integer fills = stack.get(FILLS.get());
      return fills == null ? 0 : fills;
   }

   /// `fire`, `ice` or "" (normal).
   public static String kind(ItemStack stack) {
      String kind = KIND == null ? null : stack.get(KIND.get());
      return kind == null ? "" : kind;
   }

   /// Its dye colour (RGB), or -1 for none.
   public static int color(ItemStack stack) {
      net.minecraft.world.item.component.DyedItemColor dyed = stack.get(DataComponents.DYED_COLOR);
      return dyed == null ? -1 : dyed.rgb();
   }

   /// Its latex colour (RGB): its dye, red-orange (fire), pale blue (ice), else the green of a plain one - as the scenes'
   /// condom draws it (`GirlRenderer.latexColor`).
   public static int latexRgb(ItemStack stack) {
      return switch (kind(stack)) {
         case "fire" -> 0xF2542A;
         case "ice" -> 0xA8E6FF;
         case "rainbow" -> RAINBOW;
         default -> color(stack) >= 0 ? color(stack) : 0x52D66B;
      };
   }

   /// Its look for a scene (`kind|rgb`, rgb -1 = none), kept on the girl ([BaseGirlEntity#CONDOM_LOOK]) while he wears it.
   public static String look(ItemStack stack) {
      return kind(stack) + "|" + color(stack);
   }

   /// A single condom with this many loads and this look (`kind|rgb`): the one he wore, given back.
   public static ItemStack withFills(int fills, String look) {
      ItemStack stack = withFills(fills);
      String[] parts = look == null ? new String[0] : look.split("[|]", -1);
      if (parts.length > 0 && !parts[0].isEmpty()) {
         stack.set(KIND.get(), parts[0]);
      }

      if (parts.length > 1 && !parts[1].isEmpty() && !"-1".equals(parts[1])) {
         stack.set(DataComponents.DYED_COLOR, new net.minecraft.world.item.component.DyedItemColor(Integer.parseInt(parts[1])));
      }

      return stack;
   }

   /// A single condom with this many loads (a filled one can be drunk, see [#finishUsingItem]).
   public static ItemStack withFills(int fills) {
      ItemStack stack = new ItemStack(CONDOM);
      if (fills > 0) {
         stack.set(FILLS.get(), fills);
         stack.set(DataComponents.CONSUMABLE, Consumables.DEFAULT_DRINK);
      }

      return stack;
   }

   /// Right-click: an unused condom goes on (into the [DickSlot], the one worn before back into the inventory); a filled
   /// one is drunk.
   @Override
   public InteractionResult use(Level level, Player player, InteractionHand hand) {
      ItemStack stack = player.getItemInHand(hand);
      if (fills(stack) > 0) {
         if (!stack.has(DataComponents.CONSUMABLE)) {
            stack.set(DataComponents.CONSUMABLE, Consumables.DEFAULT_DRINK);   // filled before condoms were drinkable
         }

         return super.use(level, player, hand);
      }

      // not mid-scene: the scene's condom is already on him and goes back into the dick slot when it ends
      if (BaseGirlEntity.getActiveSceneInfo(player) != null) {
         return InteractionResult.PASS;
      }

      if (com.goonercraft.potion.WardenForm.active(player)) {   // no condom fits a Warden
         if (!level.isClientSide()) {
            player.sendOverlayMessage(Component.translatable("goonercraft.warden.no_condom"));
         }

         return InteractionResult.FAIL;
      }

      InteractionResult result = DickSlot.putOn(player, hand);   // both sides, like an armor swap
      if (result == InteractionResult.FAIL) {
         return result;
      }

      if (!level.isClientSide()) {
         player.sendOverlayMessage(Component.translatable("goonercraft.condom.equipped"));
      }

      level.playSound(player, player.getX(), player.getY(), player.getZ(), SoundEvents.ARMOR_EQUIP_LEATHER, SoundSource.PLAYERS, 1.0F, 1.2F);
      return result;
   }

   /// Drinking a filled condom (it is gone afterwards): more loads, more food and stronger effects - and a full one makes
   /// girls nearby notice.
   ///
   /// | loads | food | effects |
   /// |---|---|---|
   /// | 1 | 2 | Regeneration I 5 s |
   /// | 2 | 3 | Regeneration I 10 s, Strength I 30 s |
   /// | 3 | 4 | Strength I + Speed I 60 s, Nausea 4 s, burp |
   /// | 4 | 6 | Strength II 60 s, Absorption I 120 s, Nausea 8 s, burp, hearts over girls within 8 blocks |
   @Override
   public ItemStack finishUsingItem(ItemStack stack, Level level, LivingEntity entity) {
      int fills = fills(stack);
      if (!level.isClientSide() && fills > 0 && entity instanceof Player player) {
         int[] food = {0, 2, 3, 4, 6};
         player.getFoodData().eat(food[Math.min(fills, WORN_OUT)], 0.6F);
         switch (Math.min(fills, WORN_OUT)) {
            case 1 -> player.addEffect(new MobEffectInstance(MobEffects.REGENERATION, 5 * 20, 0));
            case 2 -> {
               player.addEffect(new MobEffectInstance(MobEffects.REGENERATION, 10 * 20, 0));
               player.addEffect(new MobEffectInstance(MobEffects.STRENGTH, 30 * 20, 0));
            }
            case 3 -> {
               player.addEffect(new MobEffectInstance(MobEffects.STRENGTH, 60 * 20, 0));
               player.addEffect(new MobEffectInstance(MobEffects.SPEED, 60 * 20, 0));
               player.addEffect(new MobEffectInstance(MobEffects.NAUSEA, 4 * 20, 0));
            }
            default -> {
               player.addEffect(new MobEffectInstance(MobEffects.STRENGTH, 60 * 20, 1));
               player.addEffect(new MobEffectInstance(MobEffects.ABSORPTION, 120 * 20, 0));
               player.addEffect(new MobEffectInstance(MobEffects.NAUSEA, 8 * 20, 0));
               if (level instanceof ServerLevel server) {
                  for (BaseGirlEntity girl : server.getEntitiesOfClass(BaseGirlEntity.class, player.getBoundingBox().inflate(8.0))) {
                     server.sendParticles(ParticleTypes.HEART, girl.getX(), girl.getY() + girl.getBbHeight() + 0.2, girl.getZ(), 4, 0.3, 0.2, 0.3, 0.0);
                  }
               }
            }
         }

         if (fills >= RISKY) {
            level.playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.PLAYER_BURP, SoundSource.PLAYERS, 0.8F, 0.9F + level.getRandom().nextFloat() * 0.2F);
         }

         player.sendOverlayMessage(Component.translatable("goonercraft.condom.drunk." + Math.min(fills, WORN_OUT)));
         if (player instanceof net.minecraft.server.level.ServerPlayer server) {   // the girls who saw it remember; the nearest says so
            java.util.List<BaseGirlEntity> saw = new java.util.ArrayList<>(level.getEntitiesOfClass(BaseGirlEntity.class, player.getBoundingBox().inflate(12.0),
               girl -> girl.hasLineOfSight(player) && girl.runningScene() == null));
            saw.sort(java.util.Comparator.comparingDouble(girl -> girl.distanceToSqr(player)));
            boolean said = false;
            for (BaseGirlEntity girl : saw) {
               if (said) {
                  com.goonercraft.dialogue.Dialogue.remember(server, girl, "drank", 1);
               } else {
                  said = com.goonercraft.dialogue.Dialogue.react(server, girl, "drank", fills);
               }
            }
         }
      }

      return super.finishUsingItem(stack, level, entity);
   }

   /// Whether it tears when he finishes with it now (rolled once per finish).
   public static boolean tears(int fills, float roll) {
      return fills >= WORN_OUT || fills >= RISKY && roll < TEAR_CHANCE;
   }

   @Override
   public void appendHoverText(ItemStack stack, Item.TooltipContext context, TooltipDisplay display, Consumer<Component> tooltip, TooltipFlag flag) {
      int fills = fills(stack);
      if (!kind(stack).isEmpty()) {
         tooltip.accept(Component.translatable("goonercraft.condom.kind." + kind(stack)).withStyle("fire".equals(kind(stack)) ? ChatFormatting.RED : "rainbow".equals(kind(stack)) ? ChatFormatting.LIGHT_PURPLE : ChatFormatting.AQUA));
      }

      if (fills == 0) {
         tooltip.accept(Component.translatable("goonercraft.condom.tooltip.unused").withStyle(ChatFormatting.GRAY));
         return;
      }

      tooltip.accept(Component.translatable("goonercraft.condom.tooltip.used", fills).withStyle(ChatFormatting.GRAY));
      tooltip.accept(Component.translatable("goonercraft.condom.tooltip.drink").withStyle(ChatFormatting.DARK_GRAY));
      if (fills >= WORN_OUT) {
         tooltip.accept(Component.translatable("goonercraft.condom.tooltip.will_tear").withStyle(ChatFormatting.RED));
      } else if (fills >= RISKY) {
         tooltip.accept(Component.translatable("goonercraft.condom.tooltip.may_tear").withStyle(ChatFormatting.GOLD));
      }
   }
}
