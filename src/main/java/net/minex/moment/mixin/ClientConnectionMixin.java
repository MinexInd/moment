package net.minex.moment.mixin;

import io.netty.channel.Channel;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelPipeline;
import net.minecraft.network.BandwidthDebugMonitor;
import net.minecraft.network.Connection;
import net.minecraft.network.ConnectionProtocol;
import net.minecraft.network.DisconnectionDetails;
import net.minecraft.network.PacketListener;
import net.minecraft.network.ProtocolInfo;
import net.minecraft.network.protocol.PacketFlow;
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

@Mixin(Connection.class)
public abstract class ClientConnectionMixin {
	@Shadow
	private Channel channel;

	@Shadow
	@Final
	private PacketFlow receiving;

	@Inject(method = "configureSerialization", at = @At("TAIL"))
	private static void moment$insertTee(ChannelPipeline pipeline, PacketFlow side, boolean local, @Nullable BandwidthDebugMonitor packetSizeLogger, CallbackInfo info) {
		if (side == PacketFlow.CLIENTBOUND) {
			moment$ensureTeeBeforeDecoder(pipeline);
		}
	}

	@Inject(method = "setupCompression", at = @At("TAIL"))
	private void moment$onCompressionChanged(int compressionThreshold, boolean rejectsBadPackets, CallbackInfo info) {
		if (this instanceof ReplayLink || this.receiving != PacketFlow.CLIENTBOUND || this.channel == null) {
			return;
		}
		moment$ensureTeeBeforeDecoder(this.channel.pipeline());
	}

	// hook HEAD so the new session is active before vanilla switches the Netty decoder
	@Inject(method = "setupInboundProtocol", at = @At("HEAD"))
	private <T extends PacketListener> void moment$onTransitionInbound(ProtocolInfo<T> state, T packetListener, CallbackInfo info) {
		if (this instanceof ReplayLink || this.receiving != PacketFlow.CLIENTBOUND || state.flow() != PacketFlow.CLIENTBOUND) {
			return;
		}
		ConnectionProtocol phase = state.id();
		if (phase != ConnectionProtocol.CONFIGURATION && phase != ConnectionProtocol.PLAY) {
			return;
		}
		if (this.channel != null) {
			moment$ensureTeeBeforeDecoder(this.channel.pipeline());
		}
		ClientboundCapture.onListenerTransition(phase, this.channel);
	}

	@Inject(method = "channelActive", at = @At("TAIL"))
	private void moment$onChannelActive(ChannelHandlerContext context, CallbackInfo info) {
		if (this instanceof ReplayLink || this.receiving != PacketFlow.CLIENTBOUND) {
			return;
		}
		Channel ch = this.channel != null ? this.channel : context.channel();
		if (ch != null) {
			ClientboundCapture.bindOwnerChannelIfMissing(ch);
		}
	}

	@Inject(method = "disconnect(Lnet/minecraft/network/DisconnectionDetails;)V", at = @At("HEAD"))
	private void moment$onDisconnect(DisconnectionDetails info, CallbackInfo ci) {
		if (this instanceof ReplayLink || this.receiving != PacketFlow.CLIENTBOUND) {
			return;
		}
		if (this.channel != null) {
			ClientboundCapture.onConnectionClosed(this.channel);
		}
	}

	@Inject(method = "channelInactive", at = @At("TAIL"))
	private void moment$onChannelInactive(ChannelHandlerContext context, CallbackInfo info) {
		if (this instanceof ReplayLink || this.receiving != PacketFlow.CLIENTBOUND) {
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
