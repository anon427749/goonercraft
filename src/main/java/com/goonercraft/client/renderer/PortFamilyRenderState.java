package com.goonercraft.client.renderer;

import javax.annotation.Nullable;
import org.joml.Matrix4f;

/// Render state of [GoblinRenderer] and the former player goblin renderer. 1.12 set some renderer fields in `doRender` and read them while
/// drawing the same entity right after; extraction and drawing are separate phases now, so those values travel with
/// the state and are put back into the renderer fields at submit time.
public class PortFamilyRenderState extends PortGeoEntityState {
   /// Renderer field `isShoulderIdle` at extraction.
   public boolean portFlagA;
   /// Renderer field `isBeingPickedUp` at extraction.
   public boolean portFlagB;
   /// Renderer field `isFirstPersonView` (former player goblin renderer) at extraction.
   public boolean portFlagC;
   /// Renderer field `lightLevel` at extraction.
   public float portLight;
   /// Renderer field `currentYawOffset` (partial ticks) at extraction.
   public float portPartialTicks;
   /// Static `GoblinRenderer.currentActionValue` (yaw passed to the old doRender) at extraction.
   public float portYaw;
   /// Old GL matrix changes made around `super.doRenderEntity` (relative to the old render origin), or null.
   @Nullable
   public Matrix4f portPreTransform;
   /// True when extracted for a render inside `SubmitCustomGeometryEvent` (old `RenderWorldLastEvent` renderEntity
   /// calls at x/y/z = 0): the pose stack is at the camera, not at the entity.
   public boolean portCustomPass;
}
