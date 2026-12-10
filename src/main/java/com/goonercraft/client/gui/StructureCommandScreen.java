package com.goonercraft.client.gui;

import com.goonercraft.client.renderer.DragonStaffRenderer;
import com.goonercraft.client.compat.PortGuiDraw;
import com.goonercraft.compat.PortIds;
import com.goonercraft.networking.CancelTaskPacket;
import com.goonercraft.networking.FallTreePacket;
import com.goonercraft.networking.MinePacket;
import com.goonercraft.networking.PacketHandler;
import com.goonercraft.networking.SendBlocksPacket;
import com.goonercraft.networking.SetTribeFollowModePacket;
import com.goonercraft.util.ThreadNames;
import com.goonercraft.client.renderer.StructureMarkerRenderer;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import javax.annotation.Nullable;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.Identifier;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;

/**
 * Direction-pad command screen for the dragon staff: while the player holds
 * the mouse in one of four quadrants and releases (closes the screen), a
 * context-dependent command fires — bottom-left = mark/unmark the targeted
 * chest/bed ({@link SendBlocksPacket}), top-left = toggle tribe follow mode
 * ({@link SetTribeFollowModePacket}), bottom-right = toggle the staff's
 * rendering mode ({@link DragonStaffRenderer#toggleStaffRendering()}),
 * top-right = fell the targeted log / mine the targeted breakable block
 * ({@link FallTreePacket} / {@link MinePacket} / {@link CancelTaskPacket}).
 * <p>
 * Which quadrants are offered depends on the looked-at block: chest/bed
 * enable the mark command, logs and breakable materials (clay/rock/sand/
 * ground, within 3 blocks of ground support and below the player) enable the
 * mine command. Closing the screen commits the action with the highest
 * quadrant accumulation — must fire exactly once.
 * <p>
 * CLIENT-side only; any mouse release closes the screen.
 */
public class StructureCommandScreen extends PortGuiScreen {
   static final Identifier GUI_TEXTURE = PortIds.of("goonercraft", "textures/gui/command.png");
   /// Old materials CLAY / ROCK / SAND / GROUND; 26.3 has no materials, the closest are the pickaxe / shovel tags.
   static final HashSet<TagKey<Block>> breakableMaterials = new HashSet<>(
      Arrays.asList(BlockTags.MINEABLE_WITH_PICKAXE, BlockTags.MINEABLE_WITH_SHOVEL)
   );
   public static boolean isErasing = false;
   float animProgress = 0.0F;
   float animBottomLeft = 0.0F;
   float animTopLeft = 0.0F;
   float animBottomRight = 0.0F;
   float animTopRight = 0.0F;
   BlockState targetBlockState;
   BlockPos targetBlockPos;
   Direction targetFacing;

   public StructureCommandScreen() {
      Minecraft mc = Minecraft.getInstance();
      if (mc.hitResult instanceof BlockHitResult blockHit) {
         this.targetBlockPos = blockHit.getBlockPos();
         this.targetFacing = blockHit.getDirection().getOpposite();
      } else {
         this.targetFacing = Direction.NORTH;
      }

      if (this.targetBlockPos == null) {
         this.targetBlockPos = BlockPos.ZERO;
      }

      this.targetBlockState = mc.level.getBlockState(this.targetBlockPos);
   }

   static boolean portIsDiggable(BlockState state) {
      for (TagKey<Block> tag : breakableMaterials) {
         if (state.is(tag)) {
            return true;
         }
      }

      return false;
   }

   /**
    * Commits the command of the most-accumulated quadrant (see class javadoc).
    * No-op when the player closed without holding a quadrant.
    */
   @Override
   public void onGuiClosed() {
      super.onGuiClosed();
      List animations = Arrays.asList(this.animBottomLeft, this.animTopLeft, this.animBottomRight, this.animTopRight);
      float maxAnim = (Float) Collections.max((List<Float>) (List) animations);
      if (maxAnim != 0.0F) {
         if (this.animBottomLeft == maxAnim) {
            this.updateTargetState();
         }

         if (this.animTopLeft == maxAnim) {
            this.toggleFollowMode();
         }

         if (this.animBottomRight == maxAnim) {
            this.toggleStaffView();
         }

         if (this.animTopRight == maxAnim) {
            this.handleLogBlock();
         }
      }
   }

   /**
    * Toggles the mark state of the targeted chest/bed: sends
    * {@link SendBlocksPacket} with the inverse of the current
    * {@link StructureMarkerRenderer} mark. Only valid for beds and chests.
    */
   void updateTargetState() {
      BlockState state = this.mc.level.getBlockState(this.targetBlockPos);
      if (state.getBlock() instanceof BedBlock || state.getBlock() instanceof ChestBlock) {
         PacketHandler.networkWrapper.sendToServer(new SendBlocksPacket(this.targetBlockPos, !StructureMarkerRenderer.isMarked(this.targetBlockPos)));
      }
   }

   /**
    * Sends {@link SetTribeFollowModePacket} with the inverted current erasing
    * flag ({@code isErasing}).
    */
   void toggleFollowMode() {
      PacketHandler.networkWrapper.sendToServer(new SetTribeFollowModePacket(!isErasing));
   }

   /**
    * Toggles the dragon staff's renderer mode ({@link DragonStaffRenderer}).
    */
   void toggleStaffView() {
      DragonStaffRenderer.toggleStaffRendering();
   }

   /**
    * Log command: for a targeted log, sends {@link FallTreePacket}, or
    * {@link CancelTaskPacket} when the position is already marked; same for a
    * minable material via {@link MinePacket}. Exactly one packet per close.
    */
   void handleLogBlock() {
      if (this.targetBlockState.is(BlockTags.LOGS)) {
         if (StructureMarkerRenderer.isMarked(this.targetBlockPos)) {
            PacketHandler.networkWrapper.sendToServer(new CancelTaskPacket(this.targetBlockPos));
            return;
         }

         PacketHandler.networkWrapper.sendToServer(new FallTreePacket(this.targetBlockPos));
      }

      Object[] materialTarget = this.getTargetMaterial();
      if (materialTarget != null) {
         if (StructureMarkerRenderer.isMarked(this.targetBlockPos)) {
            PacketHandler.networkWrapper.sendToServer(new CancelTaskPacket(this.targetBlockPos));
            return;
         }

         PacketHandler.networkWrapper.sendToServer(new MinePacket((BlockPos)materialTarget[0], (Direction)materialTarget[1]));
      }
   }

   /**
    * Resolves the mining target for the looked-at block.
    *
    * @return {@code [groundPos, facing]} if the target material is breakable,
    *         the player is at/below the target, and the ground support is at
    *         most 3 blocks below; otherwise {@code null}
    */
   @Nullable
   Object[] getTargetMaterial() {
      BlockState material = this.mc.level.getBlockState(this.targetBlockPos);
      LocalPlayer player = this.mc.player;
      if (!portIsDiggable(material)) {
         return null;
      }

      if (player.blockPosition().getY() > this.targetBlockPos.getY()) {
         return null;
      }

      BlockPos groundPos = this.targetBlockPos;

      while (
         this.mc.level.getBlockState(groundPos.below().offset(this.targetFacing.getOpposite().getUnitVec3i())).getBlock()
            == Blocks.AIR
      ) {
         groundPos = groundPos.below();
      }

      return this.targetBlockPos.getY() - groundPos.getY() > 3 ? null : new Object[]{groundPos, this.targetFacing};
   }

   /**
    * Draws the four quadrant buttons with entrance animation and per-quadrant
    * hover accumulation (the values {@link #onGuiClosed()} reads). Only the
    * quadrants valid for the targeted block are offered, and active states
    * (erasing/staff rendering/marked) overlay a highlight icon.
    */
   @Override
   public void drawScreen(int mouseX, int mouseY, float partialTicks) {
      super.drawScreen(mouseX, mouseY, partialTicks);
      this.animProgress = Math.min(1.0F, this.animProgress + PortGuiDraw.tickLength() / 5.0F);
      float tickLength = PortGuiDraw.tickLength();
      float scale = (float)this.easeOutBack(this.animProgress);
      float offset = (1.0F - scale) * 100.0F;
      this.animBottomLeft = this.animBottomLeft + (mouseX < this.width / 2 && mouseY > this.height / 2 ? 1 : -1) * tickLength;
      this.animTopLeft = this.animTopLeft + (mouseX < this.width / 2 && mouseY < this.height / 2 ? 1 : -1) * tickLength;
      this.animBottomRight = this.animBottomRight + (mouseX > this.width / 2 && mouseY > this.height / 2 ? 1 : -1) * tickLength;
      this.animTopRight = this.animTopRight + (mouseX > this.width / 2 && mouseY < this.height / 2 ? 1 : -1) * tickLength;
      this.animBottomLeft = ThreadNames.clampFloat(this.animBottomLeft, 0.0F, 1.0F);
      this.animTopLeft = ThreadNames.clampFloat(this.animTopLeft, 0.0F, 1.0F);
      this.animBottomRight = ThreadNames.clampFloat(this.animBottomRight, 0.0F, 1.0F);
      this.animTopRight = ThreadNames.clampFloat(this.animTopRight, 0.0F, 1.0F);
      var pose = this.portGraphics.pose();
      pose.pushMatrix();
      pose.translate(this.width / 2.0F, this.height / 2.0F);
      pose.scale(scale, scale);
      this.bindTexture(GUI_TEXTURE);
      pose.pushMatrix();
      pose.scale(1.0F + this.animTopLeft * 0.5F, 1.0F + this.animTopLeft * 0.5F);
      this.drawTexturedModalRect(-62.0F + offset - this.animTopLeft * 15.0F, -62.0F + offset - this.animTopLeft * 15.0F, 0, 0, 64, 64);
      this.drawTopLeft(offset);
      if (isErasing) {
         this.drawTexturedModalRect(-62.0F + offset - this.animTopLeft * 15.0F, -62.0F + offset - this.animTopLeft * 15.0F, 128, 64, 64, 64);
      }

      pose.popMatrix();
      pose.pushMatrix();
      pose.scale(1.0F + this.animBottomRight * 0.5F, 1.0F + this.animBottomRight * 0.5F);
      this.drawTexturedModalRect(-2.0F - offset + this.animBottomRight * 15.0F, -2.0F - offset + this.animBottomRight * 15.0F, 0, 0, 64, 64);
      this.drawBottomRight(offset);
      if (DragonStaffRenderer.isRenderingStaff()) {
         this.drawTexturedModalRect(-2.0F - offset + this.animBottomRight * 15.0F, -2.0F - offset + this.animBottomRight * 15.0F, 128, 64, 64, 64);
      }

      pose.popMatrix();
      Block block = this.targetBlockState.getBlock();
      boolean isChest = block instanceof ChestBlock;
      boolean isBed = block instanceof BedBlock;
      if (isChest || isBed) {
         pose.pushMatrix();
         pose.scale(1.0F + this.animBottomLeft * 0.5F, 1.0F + this.animBottomLeft * 0.5F);
         this.drawTexturedModalRect(-62.0F + offset - this.animBottomLeft * 15.0F, -2.0F - offset + this.animBottomLeft * 15.0F, 0, 0, 64, 64);
         if (isChest) {
            this.drawBottomLeft(offset);
         }

         if (isBed) {
            this.setBuildProgress(offset);
         }

         if (StructureMarkerRenderer.isMarked(this.targetBlockPos)) {
            this.drawTexturedModalRect(-62.0F + offset - this.animBottomLeft * 15.0F, -2.0F - offset + this.animBottomLeft * 15.0F, 128, 64, 64, 64);
         }

         pose.popMatrix();
      }

      boolean isLog = this.targetBlockState.is(BlockTags.LOGS);
      boolean hasMaterialTarget = this.getTargetMaterial() != null;
      if (isLog || hasMaterialTarget) {
         pose.pushMatrix();
         pose.scale(1.0F + this.animTopRight * 0.5F, 1.0F + this.animTopRight * 0.5F);
         this.drawTexturedModalRect(-2.0F - offset + this.animTopRight * 15.0F, -62.0F + offset - this.animTopRight * 15.0F, 0, 0, 64, 64);
         if (isLog) {
            this.setEraseProgress(offset);
         }

         if (hasMaterialTarget) {
            this.drawTopRight(offset);
         }

         if (StructureMarkerRenderer.isMarked(this.targetBlockPos)) {
            this.drawTexturedModalRect(-2.0F - offset + this.animTopRight * 15.0F, -62.0F + offset - this.animTopRight * 15.0F, 128, 64, 64, 64);
         }

         pose.popMatrix();
      }

      pose.popMatrix();
   }

   void drawBottomRight(float offset) {
      this.drawTexturedModalRect(-2.0F - offset + this.animBottomRight * 15.0F, -2.0F - offset + this.animBottomRight * 15.0F, 192, 64, 64, 64);
   }

   void drawTopLeft(float offset) {
      this.drawTexturedModalRect(-62.0F + offset - this.animTopLeft * 15.0F, -62.0F + offset - this.animTopLeft * 15.0F, 64, 64, 64, 64);
   }

   void setEraseProgress(float offset) {
      this.drawTexturedModalRect(-2.0F - offset + this.animTopRight * 15.0F, -62.0F + offset - this.animTopRight * 15.0F, 64, 0, 64, 64);
   }

   void drawTopRight(float offset) {
      this.drawTexturedModalRect(-2.0F - offset + this.animTopRight * 15.0F, -62.0F + offset - this.animTopRight * 15.0F, 128, 0, 64, 64);
   }

   void setBuildProgress(float offset) {
      this.drawTexturedModalRect(-62.0F + offset - this.animBottomLeft * 15.0F, -2.0F - offset + this.animBottomLeft * 15.0F, 0, 64, 64, 64);
   }

   void drawBottomLeft(float offset) {
      this.drawTexturedModalRect(-62.0F + offset - this.animBottomLeft * 15.0F, -2.0F - offset + this.animBottomLeft * 15.0F, 192, 0, 64, 64);
   }

   double easeOutBack(double t) {
      double c1 = 1.70158;
      double c3 = 2.70158;
      return 1.0 + c3 * Math.pow(t - 1.0, 3.0) + c1 * Math.pow(t - 1.0, 2.0);
   }

   /**
    * Any mouse release closes the screen, committing the held quadrant's
    * command ({@link #onGuiClosed()}).
    */
   @Override
   protected void mouseReleased(int mouseX, int mouseY, int mouseButton) {
      closeScreen();
      super.mouseReleased(mouseX, mouseY, mouseButton);
   }

   @Override
   public boolean doesGuiPauseGame() {
      return false;
   }

}
