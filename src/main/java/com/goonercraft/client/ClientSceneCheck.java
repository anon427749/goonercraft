package com.goonercraft.client;

import com.goonercraft.Main;
import com.goonercraft.scene.SceneCheck;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.locale.Language;

/// CLIENT: runs [SceneCheck] against the client's assets and lang (the server has neither).
public final class ClientSceneCheck {
   private ClientSceneCheck() {
   }

   public static List<SceneCheck.Report> run() {
      return SceneCheck.checkAll(Minecraft.getInstance().getResourceManager(), Language.getInstance()::has);
   }

   /// After the scenes arrive: problems go to the log, so a broken scene file shows up without a test run.
   public static void logProblems() {
      try {
         SceneCheck.logProblems(Minecraft.getInstance().getResourceManager(), Language.getInstance()::has);
      } catch (RuntimeException exception) {
         Main.LOGGER.warn("Scene check failed: {}", exception.toString());
      }
   }
}
