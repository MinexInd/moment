package net.minex.moment.client.mixin;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.core.RegistryAccess;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundContainerSetSlotPacket;
import net.minecraft.network.protocol.game.GameProtocols;
import net.minecraft.world.entity.player.Player;
//? if >=26.1 {
/*import net.minecraft.world.inventory.ContainerInput;*/
//? } else {
import net.minecraft.world.inventory.ClickType;
//? }
import net.minecraft.world.item.ItemStack;
import net.minex.moment.capture.CaptureSession;
import net.minex.moment.capture.ClientboundCapture;
import net.minex.moment.client.replay.ReplayManager;
import net.minex.moment.rec.MomentFormat;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Captures inventory/container slot clicks and creative slot edits during live gameplay. */
@Mixin(MultiPlayerGameMode.class)
public class ClientPlayerInteractionManagerMixin {
	@Shadow @Final private Minecraft minecraft;
	@Shadow @Final private ClientPacketListener connection;

	@Unique
	private static RegistryAccess moment$cachedRegistries;
	@Unique
	private static StreamCodec<ByteBuf, Packet<? super ClientGamePacketListener>> moment$cachedPlayS2cCodec;

	//? if >=26.1 {
	/*@Inject(method = "handleContainerInput(IIILnet/minecraft/world/inventory/ContainerInput;Lnet/minecraft/world/entity/player/Player;)V",
			at = @At("HEAD"))
	private void moment$recordSlotClick(int syncId, int slotId, int button, ContainerInput actionType,
			Player player, CallbackInfo ci) {
		if (!ReplayManager.isActive() && actionType != null) {
			ClientboundCapture.recordClientEvent(
					MomentFormat.EVT_SLOT_CLICK,
					slotId,
					(float) button,
					(float) actionType.ordinal(),
					String.valueOf(syncId));
		}
	}*/
	//? } else {
	@Inject(method = "handleInventoryMouseClick(IIILnet/minecraft/world/inventory/ClickType;Lnet/minecraft/world/entity/player/Player;)V",
			at = @At("HEAD"))
	private void moment$recordSlotClick(int syncId, int slotId, int button, ClickType actionType,
			Player player, CallbackInfo ci) {
		if (!ReplayManager.isActive() && actionType != null) {
			ClientboundCapture.recordClientEvent(
					MomentFormat.EVT_SLOT_CLICK,
					slotId,
					(float) button,
					(float) actionType.ordinal(),
					String.valueOf(syncId));
		}
	}
	//? }

	// Server marks creative slots as already received and skips S2C echo, so record the slot update directly.
	@Inject(method = "handleCreativeModeItemAdd(Lnet/minecraft/world/item/ItemStack;I)V", at = @At("HEAD"))
	private void moment$recordCreativeSlotUpdate(ItemStack stack, int slotId, CallbackInfo ci) {
		if (ReplayManager.isActive() || stack == null || slotId < 1 || slotId > 45) {
			return;
		}
		if (minecraft.player == null || !minecraft.player.hasInfiniteMaterials() || connection == null) {
			return;
		}
		CaptureSession session = ClientboundCapture.active();
		if (session == null || !session.hasEnteredPlay() || session.isPaused()) {
			return;
		}
		RegistryAccess registries = connection.registryAccess();
		if (registries == null) {
			return;
		}
		byte[] encoded = moment$encodeSlotUpdate(registries, slotId, stack);
		if (encoded != null) {
			session.offerFrame(encoded);
		}
	}

	@Unique
	private static byte[] moment$encodeSlotUpdate(RegistryAccess registries, int slotId, ItemStack stack) {
		StreamCodec<ByteBuf, Packet<? super ClientGamePacketListener>> codec = moment$cachedPlayS2cCodec;
		if (codec == null || moment$cachedRegistries != registries) {
			codec = GameProtocols.CLIENTBOUND_TEMPLATE.bind(RegistryFriendlyByteBuf.decorator(registries)).codec();
			moment$cachedRegistries = registries;
			moment$cachedPlayS2cCodec = codec;
		}
		ByteBuf buf = Unpooled.buffer(64);
		try {
			codec.encode(buf, new ClientboundContainerSetSlotPacket(0, 0, slotId, stack));
			byte[] out = new byte[buf.readableBytes()];
			buf.readBytes(out);
			return out;
		} catch (Throwable ignored) {
			return null;
		} finally {
			buf.release();
		}
	}
}
