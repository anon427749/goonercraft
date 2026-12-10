package com.goonercraft.client.renderer;

import com.goonercraft.util.Reference;
import com.goonercraft.compat.PortIds;
import com.goonercraft.item.DragonStaffItem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import java.util.ArrayList;
import java.util.ConcurrentModificationException;
import java.util.HashSet;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Vec3i;
import net.minecraft.resources.Identifier;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.ChestBlock;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.SubmitCustomGeometryEvent;

/// Client only (registered from [ForgeEventHandler#registerDebugWindow]). Draws the marked blocks as textured boxes seen through walls.
/**
 * <b>Role.</b> CLIENT-only overlay markers for tribe-managed blocks: the
 * dragon-staff UI and the {@link SendBlocksPacket} flow add/remove {@link BlockPos}s
 * from {@code markerPositions}; while the player holds the dragon staff, every
 * marked position gets a colored marker quad drawn in world space (blue = bed,
 * green = chest, red = mine target).
 * <p>
 * <b>State.</b> {@link Reference#cameraPosPrevious/Current} are advanced in
 * {@link #onClientTick} and consumed for render interpolation —
 * {@code StructureMarkerRenderer} is the only writer of those fields.
 * <p>
 * <b>Pitfall.</b> {@link #renderMarkers()} iterates the shared set during
 * world render; the concurrent-modification guard is required because
 * {@link SendBlocksPacket} handlers can mutate the set from the netty thread.
 */
public class StructureMarkerRenderer {
   static final Vec3i COLOR_RED = new Vec3i(255, 0, 0);
   static final Vec3i COLOR_GREEN = new Vec3i(0, 255, 0);
   static final Vec3i COLOR_BLUE = new Vec3i(0, 0, 255);
   static final Identifier MARK_TEXTURE = PortIds.of("goonercraft", "textures/mark.png");
   static HashSet<BlockPos> markerPositions = new HashSet<>();
   static Minecraft mc = Minecraft.getInstance();

   public static void clearMarkers() {
      markerPositions.clear();
   }

   public static boolean isMarked(BlockPos pos) {
      return markerPositions.contains(pos);
   }

   /// Old immediate-mode draw (no culling, no depth test, POSITION_TEX_COLOR quads) → one see-through textured
   /// submission; `poseStack` is at the camera position as in [SubmitCustomGeometryEvent].
   public static void renderMarkers(PoseStack poseStack, SubmitNodeCollector collector, net.minecraft.world.phys.Vec3 cameraPos) {
      List<BlockPos> markers;
      try {
         markers = new ArrayList<>(markerPositions);
      } catch (ConcurrentModificationException exception) {
         return;
      }

      if (markers.isEmpty()) {
         return;
      }

      poseStack.pushPose();
      poseStack.translate(-cameraPos.x, -cameraPos.y, -cameraPos.z);
      collector.submitCustomGeometry(poseStack, RenderTypes.textSeeThrough(MARK_TEXTURE), (pose, buffer) -> {
         for (BlockPos pos : markers) {
            Vec3i color = getBlockColor(pos);
            drawMarkerFace(new PortQuads(pose, buffer), pos, color.getX(), color.getY(), color.getZ());
         }
      });
      poseStack.popPose();
   }

   static Vec3i getBlockColor(BlockPos pos) {
      Block block = Minecraft.getInstance().level.getBlockState(pos).getBlock();
      if (block instanceof BedBlock) {
         return COLOR_BLUE;
      } else {
         return block instanceof ChestBlock ? COLOR_GREEN : COLOR_RED;
      }
   }

   /// Collects the old `pos().tex().color().endVertex()` calls; every finished quad is also emitted with the reverse
   /// winding because the 26.3 pipeline culls back faces (1.12 disabled culling here).
   static final class PortQuads {
      final PoseStack.Pose pose;
      final VertexConsumer buffer;
      final float[] quad = new float[4 * 9];
      int count;

      PortQuads(PoseStack.Pose pose, VertexConsumer buffer) {
         this.pose = pose;
         this.buffer = buffer;
      }

      PortQuads pos(double x, double y, double z) {
         int i = this.count * 9;
         this.quad[i] = (float)x;
         this.quad[i + 1] = (float)y;
         this.quad[i + 2] = (float)z;
         return this;
      }

      PortQuads tex(double u, double v) {
         int i = this.count * 9;
         this.quad[i + 3] = (float)u;
         this.quad[i + 4] = (float)v;
         return this;
      }

      PortQuads color(int red, int green, int blue, int alpha) {
         int i = this.count * 9;
         this.quad[i + 5] = red;
         this.quad[i + 6] = green;
         this.quad[i + 7] = blue;
         this.quad[i + 8] = alpha;
         return this;
      }

      void endVertex() {
         if (++this.count == 4) {
            this.count = 0;
            for (int v = 0; v < 4; v++) {
               this.emit(v);
            }

            for (int v = 3; v >= 0; v--) {
               this.emit(v);
            }
         }
      }

      private void emit(int v) {
         int i = v * 9;
         this.buffer
            .addVertex(this.pose, this.quad[i], this.quad[i + 1], this.quad[i + 2])
            .setUv(this.quad[i + 3], this.quad[i + 4])
            .setColor((int)this.quad[i + 5], (int)this.quad[i + 6], (int)this.quad[i + 7], (int)this.quad[i + 8]);
      }
   }

   static void drawMarkerFace(PortQuads buffer, BlockPos pos, int red, int green, int blue) {
      buffer.pos(pos.getX(), pos.getY() + 1, pos.getZ())
         .tex(0.0, 1.0)
         .color(red, green, blue, 255)
         .endVertex();
      buffer.pos(1 + pos.getX(), pos.getY() + 1, pos.getZ())
         .tex(1.0, 1.0)
         .color(red, green, blue, 255)
         .endVertex();
      buffer.pos(1 + pos.getX(), pos.getY(), pos.getZ())
         .tex(1.0, 0.0)
         .color(red, green, blue, 255)
         .endVertex();
      buffer.pos(pos.getX(), pos.getY(), pos.getZ())
         .tex(0.0, 0.0)
         .color(red, green, blue, 255)
         .endVertex();
      buffer.pos(pos.getX(), pos.getY() + 1, 1 + pos.getZ())
         .tex(0.0, 1.0)
         .color(red, green, blue, 255)
         .endVertex();
      buffer.pos(1 + pos.getX(), pos.getY() + 1, 1 + pos.getZ())
         .tex(1.0, 1.0)
         .color(red, green, blue, 255)
         .endVertex();
      buffer.pos(1 + pos.getX(), pos.getY(), 1 + pos.getZ())
         .tex(1.0, 0.0)
         .color(red, green, blue, 255)
         .endVertex();
      buffer.pos(pos.getX(), pos.getY(), 1 + pos.getZ())
         .tex(0.0, 0.0)
         .color(red, green, blue, 255)
         .endVertex();
      buffer.pos(1 + pos.getX(), pos.getY() + 1, pos.getZ())
         .tex(0.0, 1.0)
         .color(red, green, blue, 255)
         .endVertex();
      buffer.pos(1 + pos.getX(), pos.getY() + 1, 1 + pos.getZ())
         .tex(1.0, 1.0)
         .color(red, green, blue, 255)
         .endVertex();
      buffer.pos(1 + pos.getX(), pos.getY(), 1 + pos.getZ())
         .tex(1.0, 0.0)
         .color(red, green, blue, 255)
         .endVertex();
      buffer.pos(1 + pos.getX(), pos.getY(), pos.getZ())
         .tex(0.0, 0.0)
         .color(red, green, blue, 255)
         .endVertex();
      buffer.pos(pos.getX(), pos.getY() + 1, pos.getZ())
         .tex(0.0, 1.0)
         .color(red, green, blue, 255)
         .endVertex();
      buffer.pos(pos.getX(), pos.getY() + 1, 1 + pos.getZ())
         .tex(1.0, 1.0)
         .color(red, green, blue, 255)
         .endVertex();
      buffer.pos(pos.getX(), pos.getY(), 1 + pos.getZ())
         .tex(1.0, 0.0)
         .color(red, green, blue, 255)
         .endVertex();
      buffer.pos(pos.getX(), pos.getY(), pos.getZ())
         .tex(0.0, 0.0)
         .color(red, green, blue, 255)
         .endVertex();
      buffer.pos(pos.getX(), pos.getY(), 1 + pos.getZ())
         .tex(0.0, 1.0)
         .color(red, green, blue, 255)
         .endVertex();
      buffer.pos(1 + pos.getX(), pos.getY(), 1 + pos.getZ())
         .tex(1.0, 1.0)
         .color(red, green, blue, 255)
         .endVertex();
      buffer.pos(1 + pos.getX(), pos.getY(), pos.getZ())
         .tex(1.0, 0.0)
         .color(red, green, blue, 255)
         .endVertex();
      buffer.pos(pos.getX(), pos.getY(), pos.getZ())
         .tex(0.0, 0.0)
         .color(red, green, blue, 255)
         .endVertex();
      buffer.pos(pos.getX(), pos.getY() + 1, 1 + pos.getZ())
         .tex(0.0, 1.0)
         .color(red, green, blue, 255)
         .endVertex();
      buffer.pos(1 + pos.getX(), pos.getY() + 1, 1 + pos.getZ())
         .tex(1.0, 1.0)
         .color(red, green, blue, 255)
         .endVertex();
      buffer.pos(1 + pos.getX(), pos.getY() + 1, pos.getZ())
         .tex(1.0, 0.0)
         .color(red, green, blue, 255)
         .endVertex();
      buffer.pos(pos.getX(), pos.getY() + 1, pos.getZ())
         .tex(0.0, 0.0)
         .color(red, green, blue, 255)
         .endVertex();
   }

   public static void renderMarkers(HashSet<BlockPos> markers) {
      markerPositions.addAll(markers);
   }

   public static void setMarkers(HashSet<BlockPos> markers) {
      markerPositions.removeAll(markers);
   }

   // 1.12 RenderWorldLastEvent → SubmitCustomGeometryEvent (GL state changes are part of the render type now)
   @SubscribeEvent
   public void onRenderWorldLast(SubmitCustomGeometryEvent event) {
      if (mc.player == null) {
         return;
      }

      ItemStack stack = mc.player.getItemInHand(InteractionHand.MAIN_HAND);
      if (stack.getItem() != DragonStaffItem.DRAGON_STAFF) {
         stack = mc.player.getItemInHand(InteractionHand.OFF_HAND);
      }

      if (stack.getItem() == DragonStaffItem.DRAGON_STAFF) {
         renderMarkers(event.getPoseStack(), event.getSubmitNodeCollector(), event.getLevelRenderState().cameraRenderState.pos);
      }
   }

   @SubscribeEvent
   public void onClientTick(ClientTickEvent.Post event) {
      LocalPlayer player = Minecraft.getInstance().player;
      if (player != null) {
         Reference.cameraPosPrevious = Reference.cameraPosCurrent;
         Reference.cameraPosCurrent = player.position();
      }
   }

}
