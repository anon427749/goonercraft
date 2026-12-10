package com.goonercraft.util;

import com.goonercraft.entity.BaseGirlEntity;

/// What production code asks the dev tests (the `dev` source set, `src/dev/java`: `porttest`, the dev bridge) for.
/// The release jar has no dev code, so everything here stays at its default (off / no-op); a dev client's
/// `porttest.DevSetup` installs the real hooks at client setup. Production never names a dev class.
public final class DevHooks {
   /// The client's clock follows a faster server tick rate (scene test `speed=N`; `PortFastClockMixin`).
   public static volatile boolean fastClock;
   /// Test clients: no sound engine reloads for a "changed" audio device (mixin/PortQuietSoundMixin).
   public static volatile boolean quietSound;
   /// A fixed cursor for the Gender Fluid inventory box (dev move check; `PortInventoryEntityMixin`), or null.
   public static volatile float[] boxMouse;
   /// Called with a girl's render yaws each time her render state is extracted (the scene test watches one girl).
   public static volatile RenderYaw renderYaw = (girl, bodyRot, headRelative) -> {
   };

   private DevHooks() {
   }

   public interface RenderYaw {
      void accept(BaseGirlEntity girl, float bodyRot, float headRelative);
   }
}
