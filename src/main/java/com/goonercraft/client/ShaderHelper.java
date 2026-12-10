package com.goonercraft.client;

import com.goonercraft.Main;
import com.goonercraft.compat.PortIds;
import com.mojang.blaze3d.pipeline.RenderTarget;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelTargetBundle;
import net.minecraft.client.renderer.PostChain;
import net.minecraft.resources.Identifier;

/**
 * Owns the outline shader for girl entities. Holds the loaded
 * {@link ShaderGroup} and the {@code final} framebuffer so the mod's renderers
 * can draw girls with the outline post-process applied.
 * <p>
 * CLIENT-side only. See {@link #initOutlineShader()} for failure semantics —
 * consumers must treat a {@code null} group as "shader unavailable".
 */
/// 1.12 loaded a `ShaderGroup` post effect and registered it as the spectator shader of [com.goonercraft.entity.BaseGirlEntity].
/// 26.3: post chains come from the shader manager (`assets/<ns>/post_effect/<name>.json`, id without folder and
/// suffix); spectator shaders are registered per entity type with `RegisterEntitySpectatorShadersEvent`.
public class ShaderHelper {
   public static PostChain outlineShaderGroup;
   static final Identifier entityShader = portPostChainId(PortIds.of("goonercraft", "shaders/post/outline.json"));
   /// The chain's "final" target is internal to [PostChain] in 26.3; kept for API shape, stays null.
   static RenderTarget outlineFramebuffer;

   /// Old `shaders/post/<name>.json` location → 26.3 post chain id `<name>`.
   static Identifier portPostChainId(Identifier old) {
      String path = old.getPath();
      if (path.startsWith("shaders/post/")) {
         path = path.substring("shaders/post/".length());
      }

      if (path.endsWith(".json")) {
         path = path.substring(0, path.length() - ".json".length());
      }

      return old.withPath(path);
   }

   /**
    * Loads and registers the outline post-processing shader
    * ({@code shaders/post/outline.json}) for {@link BaseGirlEntity}, so girls
    * render with the outline effect, and caches the shader group + "final"
    * framebuffer.
    * <p>
    * CLIENT-side, called once at init. Safe to fail: when shaders are
    * unsupported or the JSON is malformed it only logs a warning and leaves
    * {@code outlineShaderGroup} {@code null} — render code must null-check
    * before using it. Requires a GL context (do not call before the display is
    * created).
    */
   public static void initOutlineShader() {
      Minecraft mc = Minecraft.getInstance();
      try {
         outlineShaderGroup = mc.getShaderManager().getPostChain(entityShader, LevelTargetBundle.MAIN_TARGETS);
         if (outlineShaderGroup == null) {
            Main.LOGGER.warn("Shaders not supported");
         } else {
            System.out.println("succ registered the outline shader :)");
         }
      } catch (RuntimeException jsone) {
         Main.LOGGER.warn("Failed to load shader: {}", entityShader, jsone);
      }
   }

}
