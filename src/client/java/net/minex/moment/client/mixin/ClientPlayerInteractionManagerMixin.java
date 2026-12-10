package net.minex.moment.client.mixin;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayNetworkHandler;
import net.minecraft.client.network.ClientPlayerInteractionManager;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.listener.ClientPlayPacketListener;
import net.minecraft.network.packet.Packet;
import net.minecraft.network.packet.s2c.play.ScreenHandlerSlotUpdateS2CPacket;
import net.minecraft.network.state.PlayStateFactories;
import net.minecraft.registry.DynamicRegistryManager;
import net.minecraft.screen.slot.SlotActionType;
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
@Mixin(ClientPlayerInteractionManager.class)
public class ClientPlayerInteractionManagerMixin {
	@Shadow @Final private MinecraftClient client;
	@Shadow @Final private ClientPlayNetworkHandler networkHandler;

	@Unique
	private static DynamicRegistryManager moment$cachedRegistries;
	@Unique
	private static PacketCodec<ByteBuf, Packet<? super ClientPlayPacketListener>> moment$cachedPlayS2cCodec;

	@Inject(method = "clickSlot(IIILnet/minecraft/screen/slot/SlotActionType;Lnet/minecraft/entity/player/PlayerEntity;)V",
			at = @At("HEAD"))
	private void moment$recordSlotClick(int syncId, int slotId, int button, SlotActionType actionType,
			PlayerEntity player, CallbackInfo ci) {
		if (!ReplayManager.isActive() && actionType != null) {
			ClientboundCapture.recordClientEvent(
					MomentFormat.EVT_SLOT_CLICK,
					slotId,
					(float) button,
					(float) actionType.ordinal(),
					String.valueOf(syncId));
		}
	}

	// Server marks creative slots as already received and skips S2C echo, so record the slot update directly.
	@Inject(method = "clickCreativeStack(Lnet/minecraft/item/ItemStack;I)V", at = @At("HEAD"))
	private void moment$recordCreativeSlotUpdate(ItemStack stack, int slotId, CallbackInfo ci) {
		if (ReplayManager.isActive() || stack == null || slotId < 1 || slotId > 45) {
			return;
		}
		if (client.player == null || !client.player.isInCreativeMode() || networkHandler == null) {
			return;
		}
		CaptureSession session = ClientboundCapture.active();
		if (session == null || !session.hasEnteredPlay() || session.isPaused()) {
			return;
		}
		DynamicRegistryManager registries = networkHandler.getRegistryManager();
		if (registries == null) {
			return;
		}
		byte[] encoded = moment$encodeSlotUpdate(registries, slotId, stack);
		if (encoded != null) {
			session.offerFrame(encoded);
		}
	}

	@Unique
	private static byte[] moment$encodeSlotUpdate(DynamicRegistryManager registries, int slotId, ItemStack stack) {
		PacketCodec<ByteBuf, Packet<? super ClientPlayPacketListener>> codec = moment$cachedPlayS2cCodec;
		if (codec == null || moment$cachedRegistries != registries) {
			codec = PlayStateFactories.S2C.bind(RegistryByteBuf.makeFactory(registries)).codec();
			moment$cachedRegistries = registries;
			moment$cachedPlayS2cCodec = codec;
		}
		ByteBuf buf = Unpooled.buffer(64);
		try {
			codec.encode(buf, new ScreenHandlerSlotUpdateS2CPacket(0, 0, slotId, stack));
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
