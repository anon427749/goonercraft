package com.goonercraft.networking;

import com.goonercraft.Main;
import com.goonercraft.compat.Side;
import com.goonercraft.compat.SimpleNetworkWrapper;
import net.neoforged.bus.api.IEventBus;

/**
 * Registers every mod packet on the {@code "goonercraftchannel"} simple channel.
 * <p>
 * <b>CRITICAL:</b> packet IDs are assigned sequentially by
 * {@link #nextPacketId()} at registration time. The ID order IS the wire
 * protocol — it is shared with the built (SRG-reobfuscated) jar and any
 * saved/connected session. Never reorder, insert, or remove registrations
 * without a full client+server redeploy, and never change the channel name.
 * <p>
 * The scene-critical packets (see their class docs): {@link KoboldStatePacket}
 * (scene entry), {@link ChangeDataParameterPacket} (data-manager bridge),
 * {@link ResetGirlPacket} (scene end), {@link SendGirlToSexPacket} (bed
 * scenes), {@link TeleportPlayerPacket} (scene camera positioning),
 * {@link SetPlayerMovementPacket} (movement lock restore).
 */
public class PacketHandler {
   public static SimpleNetworkWrapper networkWrapper;
   private static int nextId = 0;

   private static int nextPacketId() {
      return nextId++;
   }

   /// 1.12 used one named channel; payload ids are now `<modid>:<message class name>`.
   public static void register(IEventBus modBus) {
      networkWrapper = new SimpleNetworkWrapper(Main.MODID, modBus);
      networkWrapper.registerMessage(SendChatMessagePacket.Handler.class, SendChatMessagePacket.class, nextPacketId(), Side.CLIENT);
      networkWrapper.registerMessage(SendChatMessagePacket.Handler.class, SendChatMessagePacket.class, nextPacketId(), Side.SERVER);
      networkWrapper.registerMessage(SetPlayerMovementPacket.Handler.class, SetPlayerMovementPacket.class, nextPacketId(), Side.CLIENT);
      networkWrapper.registerMessage(TeleportPlayerPacket.Handler.class, TeleportPlayerPacket.class, nextPacketId(), Side.SERVER);
      networkWrapper.registerMessage(SendGirlToSexPacket.Handler.class, SendGirlToSexPacket.class, nextPacketId(), Side.SERVER);
      networkWrapper.registerMessage(SetPlayerForGirlPacket.Handler.class, SetPlayerForGirlPacket.class, nextPacketId(), Side.SERVER);
      networkWrapper.registerMessage(KoboldStatePacket.Handler.class, KoboldStatePacket.class, nextPacketId(), Side.SERVER);
      networkWrapper.registerMessage(ResetControllerPacket.Handler.class, ResetControllerPacket.class, nextPacketId(), Side.CLIENT);
      networkWrapper.registerMessage(ResetControllerPacket.Handler.class, ResetControllerPacket.class, nextPacketId(), Side.SERVER);
      networkWrapper.registerMessage(ResetGirlPacket.Handler.class, ResetGirlPacket.class, nextPacketId(), Side.SERVER);
      networkWrapper.registerMessage(ChangeDataParameterPacket.Handler.class, ChangeDataParameterPacket.class, nextPacketId(), Side.SERVER);
      networkWrapper.registerMessage(PlayerActionPacket.Handler.class, PlayerActionPacket.class, nextPacketId(), Side.SERVER);
      networkWrapper.registerMessage(SendCompanionHomePacket.Handler.class, SendCompanionHomePacket.class, nextPacketId(), Side.SERVER);
      networkWrapper.registerMessage(SetNewHomePacket.Handler.class, SetNewHomePacket.class, nextPacketId(), Side.SERVER);
      networkWrapper.registerMessage(UploadInventoryToServerPacket.Handler.class, UploadInventoryToServerPacket.class, nextPacketId(), Side.SERVER);
      networkWrapper.registerMessage(RemoveItemsPacket.Handler.class, RemoveItemsPacket.class, nextPacketId(), Side.SERVER);
      networkWrapper.registerMessage(SummonAlliePacket.Handler.class, SummonAlliePacket.class, nextPacketId(), Side.SERVER);
      networkWrapper.registerMessage(UploadInventoryToServerPacket2.Handler.class, UploadInventoryToServerPacket2.class, nextPacketId(), Side.SERVER);
      networkWrapper.registerMessage(MakeRichWishPacket.Handler.class, MakeRichWishPacket.class, nextPacketId(), Side.SERVER);
      networkWrapper.registerMessage(BeeOpenChestPacket.Handler.class, BeeOpenChestPacket.class, nextPacketId(), Side.SERVER);
      networkWrapper.registerMessage(CatActivateFishingPacket.Handler.class, CatActivateFishingPacket.class, nextPacketId(), Side.SERVER);
      networkWrapper.registerMessage(CatEatingDonePacket.Handler.class, CatEatingDonePacket.class, nextPacketId(), Side.SERVER);
      networkWrapper.registerMessage(CatThrowAwayItemPacket.Handler.class, CatThrowAwayItemPacket.class, nextPacketId(), Side.SERVER);
      networkWrapper.registerMessage(ClaimTribePacket.Handler.class, ClaimTribePacket.class, nextPacketId(), Side.SERVER);
      networkWrapper.registerMessage(GetTribeUiValuesPacket.Handler.class, GetTribeUiValuesPacket.class, nextPacketId(), Side.SERVER);
      networkWrapper.registerMessage(GetTribeUiValuesPacket.Handler.class, GetTribeUiValuesPacket.class, nextPacketId(), Side.CLIENT);
      networkWrapper.registerMessage(SetTribeFollowModePacket.Handler.class, SetTribeFollowModePacket.class, nextPacketId(), Side.SERVER);
      networkWrapper.registerMessage(FallTreePacket.Handler.class, FallTreePacket.class, nextPacketId(), Side.SERVER);
      networkWrapper.registerMessage(SendBlocksPacket.Handler.class, SendBlocksPacket.class, nextPacketId(), Side.CLIENT);
      networkWrapper.registerMessage(SendBlocksPacket.Handler.class, SendBlocksPacket.class, nextPacketId(), Side.SERVER);
      networkWrapper.registerMessage(CancelTaskPacket.Handler.class, CancelTaskPacket.class, nextPacketId(), Side.SERVER);
      networkWrapper.registerMessage(SpawnParticlePacket.Handler.class, SpawnParticlePacket.class, nextPacketId(), Side.CLIENT);
      networkWrapper.registerMessage(SendEggPacket.Handler.class, SendEggPacket.class, nextPacketId(), Side.SERVER);
      networkWrapper.registerMessage(MinePacket.Handler.class, MinePacket.class, nextPacketId(), Side.SERVER);
      networkWrapper.registerMessage(UploadModelStringPacket.Handler.class, UploadModelStringPacket.class, nextPacketId(), Side.SERVER);
      networkWrapper.registerMessage(GalathRapePouncePacket.Handler.class, GalathRapePouncePacket.class, nextPacketId(), Side.SERVER);
      networkWrapper.registerMessage(UnknownPacket.Handler.class, UnknownPacket.class, nextPacketId(), Side.SERVER);
      networkWrapper.registerMessage(UnknownPacket.Handler.class, UnknownPacket.class, nextPacketId(), Side.CLIENT);
      networkWrapper.registerMessage(DownloadServerModelPacket.Handler.class, DownloadServerModelPacket.class, nextPacketId(), Side.SERVER);
      networkWrapper.registerMessage(DownloadServerModelPacket.Handler.class, DownloadServerModelPacket.class, nextPacketId(), Side.CLIENT);
      networkWrapper.registerMessage(SpawnEnergyBallParticlesPacket2.Handler.class, SpawnEnergyBallParticlesPacket2.class, nextPacketId(), Side.CLIENT);
      networkWrapper.registerMessage(GalathBackOffRapePacket.Handler.class, GalathBackOffRapePacket.class, nextPacketId(), Side.SERVER);
      networkWrapper.registerMessage(InformOfOwnershipPacket.Handler.class, InformOfOwnershipPacket.class, nextPacketId(), Side.CLIENT);
      networkWrapper.registerMessage(RequestRidingPacket.Handler.class, RequestRidingPacket.class, nextPacketId(), Side.SERVER);
      networkWrapper.registerMessage(SpawnEnergyBallParticlesPacket.Handler.class, SpawnEnergyBallParticlesPacket.class, nextPacketId(), Side.CLIENT);
      networkWrapper.registerMessage(SetPlayerCamPacket.Handler.class, SetPlayerCamPacket.class, nextPacketId(), Side.CLIENT);
      networkWrapper.registerMessage(SyncDataPacket.Handler.class, SyncDataPacket.class, nextPacketId(), Side.CLIENT);
      networkWrapper.registerMessage(UseHornyPotionPacket.Handler.class, UseHornyPotionPacket.class, nextPacketId(), Side.SERVER);
      networkWrapper.registerMessage(SelfActionPacket.Handler.class, SelfActionPacket.class, nextPacketId(), Side.SERVER);
      networkWrapper.registerMessage(SelfStatePacket.Handler.class, SelfStatePacket.class, nextPacketId(), Side.CLIENT);
      networkWrapper.registerMessage(BuySkinPacket.Handler.class, BuySkinPacket.class, nextPacketId(), Side.SERVER);
      networkWrapper.registerMessage(SetGirlSkinPacket.Handler.class, SetGirlSkinPacket.class, nextPacketId(), Side.SERVER);
      networkWrapper.registerMessage(DialoguePacket.Handler.class, DialoguePacket.class, nextPacketId(), Side.CLIENT);
      networkWrapper.registerMessage(DialogueChoicePacket.Handler.class, DialogueChoicePacket.class, nextPacketId(), Side.SERVER);
      networkWrapper.registerMessage(GalathVfxPacket.Handler.class, GalathVfxPacket.class, nextPacketId(), Side.CLIENT);
      networkWrapper.registerMessage(BossFxPacket.Handler.class, BossFxPacket.class, nextPacketId(), Side.CLIENT);
      networkWrapper.registerMessage(com.goonercraft.genderfluid.GenderFluidPacket.Handler.class, com.goonercraft.genderfluid.GenderFluidPacket.class, nextPacketId(), Side.CLIENT);
      networkWrapper.registerMessage(com.goonercraft.genderfluid.GenderFluidPacket.Handler.class, com.goonercraft.genderfluid.GenderFluidPacket.class, nextPacketId(), Side.SERVER);
      networkWrapper.registerMessage(SceneControlPacket.Handler.class, SceneControlPacket.class, nextPacketId(), Side.CLIENT);
      networkWrapper.registerMessage(SceneControlPacket.Handler.class, SceneControlPacket.class, nextPacketId(), Side.SERVER);
      networkWrapper.registerMessage(PaintPacket.Handler.class, PaintPacket.class, nextPacketId(), Side.SERVER);
      networkWrapper.registerMessage(SelfShowPacket.Handler.class, SelfShowPacket.class, nextPacketId(), Side.CLIENT);
      networkWrapper.registerMessage(SelfShowPacket.Handler.class, SelfShowPacket.class, nextPacketId(), Side.SERVER);
      networkWrapper.registerMessage(UnlockSkinsPacket.Handler.class, UnlockSkinsPacket.class, nextPacketId(), Side.SERVER);
      networkWrapper.registerMessage(PregnancyPrefPacket.Handler.class, PregnancyPrefPacket.class, nextPacketId(), Side.SERVER);
      networkWrapper.registerMessage(CatchCirclePacket.Handler.class, CatchCirclePacket.class, nextPacketId(), Side.CLIENT);
      networkWrapper.registerMessage(CatchCirclePacket.Handler.class, CatchCirclePacket.class, nextPacketId(), Side.SERVER);
   }
}
