package com.goonercraft.util;

import com.goonercraft.block.SexFireBlock;
import com.goonercraft.item.AlliesLampItem;
import com.goonercraft.item.DragonStaffItem;
import com.goonercraft.item.GalathCoinItem;
import com.goonercraft.item.KoboldEggItem;
import com.goonercraft.item.LunaRodItem;
import com.goonercraft.item.NpcEditorWandItem;
import com.goonercraft.item.TribeEggItem;
import com.goonercraft.potion.HornyPotion;

/**
 * Registers the mod's items (girl wand, dragon staff, tribe egg, ...).
 */
public class ItemRegistrationHandler {
   public static void registerAll() {
      HornyPotion.register();
      // com.goonercraft.potion.WardenForm.register();   // the Warden potion is out of the game for now (its scenes too)
      com.goonercraft.genderfluid.GenderFluid.register();
      AlliesLampItem.register();
      DragonStaffItem.register();
      TribeEggItem.register();
      GalathCoinItem.register();
      NpcEditorWandItem.register();
      KoboldEggItem.register();
      SexFireBlock.register();
      com.goonercraft.block.LewdFireBlock.register();
      LunaRodItem.register();
      com.goonercraft.item.CondomItem.register();
      com.goonercraft.item.WardenCondomItem.register();
      com.goonercraft.item.LewdHeartItem.register();
      com.goonercraft.item.AmalythCrystalItem.register();
      com.goonercraft.item.MarkerItem.register();
   }
}
