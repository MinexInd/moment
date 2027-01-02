package net.minex.moment.client.replay;

import io.netty.channel.ChannelFutureListener;
import io.netty.channel.embedded.EmbeddedChannel;
import net.minecraft.network.Connection;
import net.minecraft.network.PacketBundlePacker;
import net.minecraft.network.PacketBundleUnpacker;
import net.minecraft.network.PacketListener;
import net.minecraft.network.ProtocolInfo;
import net.minecraft.network.UnconfiguredPipelineHandler;
import net.minecraft.network.protocol.BundlerInfo;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;
import net.minex.moment.mixin.ClientConnectionAccessor;
import net.minex.moment.replay.ReplayLink;

/**
 * A connection with no socket: the replay pump writes decoded frames straight
 * into an embedded channel, and outgoing packets are dropped instead of sent.
 * Phase swaps are applied inline, because there is no Netty event loop to hop to.
 */
final class ReplayConnection extends Connection implements ReplayLink {
	private long sentPackets;

	ReplayConnection() {
		super(PacketFlow.CLIENTBOUND);
	}

	@Override
	public <T extends PacketListener> void setupInboundProtocol(ProtocolInfo<T> state, T packetListener) {
		((ClientConnectionAccessor) (Object) this).moment$setPacketListener(packetListener);
		UnconfiguredPipelineHandler.InboundConfigurationTask transitioner = UnconfiguredPipelineHandler.setupInboundProtocol(state);
		BundlerInfo bundleHandler = state.bundlerInfo();
		if (bundleHandler != null) {
			PacketBundlePacker bundler = new PacketBundlePacker(bundleHandler);
			transitioner = transitioner.andThen(context -> context.pipeline().addAfter("decoder", "bundler", bundler));
		}
		channel().writeOutbound(transitioner);
	}

	@Override
	public void setupOutboundProtocol(ProtocolInfo<?> newState) {
		UnconfiguredPipelineHandler.OutboundConfigurationTask transitioner = UnconfiguredPipelineHandler.setupOutboundProtocol(newState);
		BundlerInfo bundleHandler = newState.bundlerInfo();
		if (bundleHandler != null) {
			PacketBundleUnpacker unbundler = new PacketBundleUnpacker(bundleHandler);
			transitioner = transitioner.andThen(context -> context.pipeline().addAfter("encoder", "unbundler", unbundler));
		}
		channel().writeOutbound(transitioner);
	}

	@Override
	public void send(Packet<?> packet, ChannelFutureListener listener, boolean flush) {
		// playback has no server: every C2S packet is intentionally discarded
		sentPackets++;
	}

	@Override
	public void send(Packet<?> packet) {
		send(packet, null, true);
	}

	@Override
	public void send(Packet<?> packet, ChannelFutureListener listener) {
		send(packet, listener, true);
	}

	private EmbeddedChannel channel() {
		return (EmbeddedChannel) ((ClientConnectionAccessor) (Object) this).moment$getChannel();
	}

	long sentPackets() {
		return sentPackets;
	}
}
