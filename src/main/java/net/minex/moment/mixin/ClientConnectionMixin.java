package net.minex.moment.mixin;

import io.netty.channel.Channel;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelPipeline;
import net.minecraft.network.ClientConnection;
import net.minecraft.network.DisconnectionInfo;
import net.minecraft.network.NetworkPhase;
import net.minecraft.network.NetworkSide;
import net.minecraft.network.handler.PacketSizeLogger;
import net.minecraft.network.listener.PacketListener;
import net.minecraft.network.state.NetworkState;
import net.minex.moment.capture.CaptureTeeHandler;
import net.minex.moment.capture.ClientboundCapture;
import net.minex.moment.replay.ReplayLink;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ClientConnection.class)
public abstract class ClientConnectionMixin {
	@Shadow
	private Channel channel;

	@Shadow
	@Final
	private NetworkSide side;

	@Inject(method = "addHandlers", at = @At("TAIL"))
	private static void moment$insertTee(ChannelPipeline pipeline, NetworkSide side, boolean local, @Nullable PacketSizeLogger packetSizeLogger, CallbackInfo info) {
		if (side == NetworkSide.CLIENTBOUND) {
			moment$ensureTeeBeforeDecoder(pipeline);
		}
	}

	@Inject(method = "setCompressionThreshold", at = @At("TAIL"))
	private void moment$onCompressionChanged(int compressionThreshold, boolean rejectsBadPackets, CallbackInfo info) {
		if (this instanceof ReplayLink || this.side != NetworkSide.CLIENTBOUND || this.channel == null) {
			return;
		}
		moment$ensureTeeBeforeDecoder(this.channel.pipeline());
	}

	// hook HEAD so the new session is active before vanilla switches the Netty decoder
	@Inject(method = "transitionInbound", at = @At("HEAD"))
	private <T extends PacketListener> void moment$onTransitionInbound(NetworkState<T> state, T packetListener, CallbackInfo info) {
		if (this instanceof ReplayLink || this.side != NetworkSide.CLIENTBOUND || state.side() != NetworkSide.CLIENTBOUND) {
			return;
		}
		NetworkPhase phase = state.id();
		if (phase != NetworkPhase.CONFIGURATION && phase != NetworkPhase.PLAY) {
			return;
		}
		if (this.channel != null) {
			moment$ensureTeeBeforeDecoder(this.channel.pipeline());
		}
		ClientboundCapture.onListenerTransition(phase, this.channel);
	}

	@Inject(method = "channelActive", at = @At("TAIL"))
	private void moment$onChannelActive(ChannelHandlerContext context, CallbackInfo info) {
		if (this instanceof ReplayLink || this.side != NetworkSide.CLIENTBOUND) {
			return;
		}
		Channel ch = this.channel != null ? this.channel : context.channel();
		if (ch != null) {
			ClientboundCapture.bindOwnerChannelIfMissing(ch);
		}
	}

	@Inject(method = "disconnect(Lnet/minecraft/network/DisconnectionInfo;)V", at = @At("HEAD"))
	private void moment$onDisconnect(DisconnectionInfo info, CallbackInfo ci) {
		if (this instanceof ReplayLink || this.side != NetworkSide.CLIENTBOUND) {
			return;
		}
		if (this.channel != null) {
			ClientboundCapture.onConnectionClosed(this.channel);
		}
	}

	@Inject(method = "channelInactive", at = @At("TAIL"))
	private void moment$onChannelInactive(ChannelHandlerContext context, CallbackInfo info) {
		if (this instanceof ReplayLink || this.side != NetworkSide.CLIENTBOUND) {
			return;
		}
		Channel ch = this.channel != null ? this.channel : context.channel();
		if (ch != null) {
			ClientboundCapture.onConnectionClosed(ch);
		}
	}

	@Unique
	private static void moment$ensureTeeBeforeDecoder(@Nullable ChannelPipeline pipeline) {
		if (pipeline == null) {
			return;
		}
		String anchor = pipeline.get("decoder") != null
				? "decoder"
				: (pipeline.get("inbound_config") != null ? "inbound_config" : null);
		if (anchor != null) {
			// reposition right before decoder/inbound_config if compression or protocol mods shifted it
			java.util.List<String> names = pipeline.names();
			int teeIdx = names.indexOf(CaptureTeeHandler.NAME);
			int anchorIdx = names.indexOf(anchor);
			if (teeIdx >= 0 && teeIdx == anchorIdx - 1) {
				return;
			}
			if (teeIdx >= 0) {
				pipeline.remove(CaptureTeeHandler.NAME);
			}
			pipeline.addBefore(anchor, CaptureTeeHandler.NAME, new CaptureTeeHandler());
			return;
		}
		if (pipeline.get(CaptureTeeHandler.NAME) != null) {
			return;
		}
		if (pipeline.get("decompress") != null) {
			pipeline.addAfter("decompress", CaptureTeeHandler.NAME, new CaptureTeeHandler());
		} else if (pipeline.get("splitter") != null) {
			pipeline.addAfter("splitter", CaptureTeeHandler.NAME, new CaptureTeeHandler());
		}
	}
}
