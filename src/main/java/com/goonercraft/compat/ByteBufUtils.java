package com.goonercraft.compat;

import io.netty.buffer.ByteBuf;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.VarInt;
import net.minecraft.world.item.ItemStack;

/// Replacement for Forge 1.12's `ByteBufUtils`. Wire format differs from 1.12 but both ends are this mod.
public final class ByteBufUtils {
   private ByteBufUtils() {
   }

   public static String readUTF8String(ByteBuf buf) {
      return new FriendlyByteBuf(buf).readUtf();
   }

   public static void writeUTF8String(ByteBuf buf, String value) {
      new FriendlyByteBuf(buf).writeUtf(value);
   }

   public static int readVarInt(ByteBuf buf, int maxSize) {
      return VarInt.read(buf);
   }

   public static void writeVarInt(ByteBuf buf, int value, int maxSize) {
      VarInt.write(buf, value);
   }

   public static CompoundTag readTag(ByteBuf buf) {
      return FriendlyByteBuf.readNbt(buf);
   }

   public static void writeTag(ByteBuf buf, CompoundTag tag) {
      FriendlyByteBuf.writeNbt(buf, tag);
   }

   /// Needs the `RegistryFriendlyByteBuf` that [SimpleNetworkWrapper] always passes to messages.
   public static ItemStack readItemStack(ByteBuf buf) {
      return ItemStack.OPTIONAL_STREAM_CODEC.decode((RegistryFriendlyByteBuf)buf);
   }

   public static void writeItemStack(ByteBuf buf, ItemStack stack) {
      ItemStack.OPTIONAL_STREAM_CODEC.encode((RegistryFriendlyByteBuf)buf, stack);
   }
}
