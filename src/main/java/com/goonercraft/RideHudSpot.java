package com.goonercraft;

/// Where the ride HUDs sit ([com.goonercraft.client.gui.AmalythRideHud], [com.goonercraft.client.gui.GalathFlightHud]): the setting `rideHudSpot` (Settings tab of the mod's
/// window). Top middle by default; top left, top right, or above the hotbar (where they were).
public enum RideHudSpot {
   TOP,
   TOP_LEFT,
   TOP_RIGHT,
   HOTBAR;

   /// The HUD's middle x and its top y for a HUD `width` wide on a `screenW` x `screenH` GUI.
   public static int[] place(int screenW, int screenH, int width) {
      RideHudSpot spot = ClientConfig.SPEC.isLoaded() ? ClientConfig.RIDE_HUD_SPOT.get() : TOP;
      return switch (spot) {
         case TOP -> new int[]{screenW / 2, 10};
         case TOP_LEFT -> new int[]{6 + width / 2, 10};
         case TOP_RIGHT -> new int[]{screenW - 6 - width / 2, 10};
         case HOTBAR -> new int[]{screenW / 2, screenH - 86};   // above the hearts and food
      };
   }

   /// The next spot (the settings row cycles through them).
   public RideHudSpot next() {
      return values()[(this.ordinal() + 1) % values().length];
   }
}
