package com.goonercraft.client.model;

import com.goonercraft.entity.BaseGirlEntity;
import com.goonercraft.entity.Pregnancy;

/// CLIENT: the pregnant belly ([Pregnancy]) - her `pregBelly` bone shows, full size, while she is pregnant. Called per
/// frame from [GirlModel] for every girl (no bone, nothing to do).
public final class PregnancyBelly {
   private PregnancyBelly() {
   }

   public static void apply(BaseGirlEntity girl, GirlAnimationProcessor<?> processor) {
      PortBone belly = processor.getBone("pregBelly");
      if (belly == null) {
         return;
      }

      belly.setHidden(!Pregnancy.isPregnant(girl));
   }
}
