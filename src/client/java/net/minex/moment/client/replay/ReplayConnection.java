package net.minex.moment.client.replay;

import io.netty.channel.ChannelFutureListener;
import io.netty.channel.embedded.EmbeddedChannel;
import net.minecraft.network.ClientConnection;
import net.minecraft.network.NetworkSide;
import net.minecraft.network.handler.NetworkStateTransitions;
import net.minecraft.network.handler.PacketBundleHandler;
import net.minecraft.network.handler.PacketBundler;
import net.minecraft.network.handler.PacketUnbundler;
import net.minecraft.network.listener.PacketListener;
import net.minecraft.network.packet.Packet;
import net.minecraft.network.state.NetworkState;
import net.minex.moment.mixin.ClientConnectionAccessor;
import net.minex.moment.replay.ReplayLink;

/**
 * A connection with no socket: the replay pump writes decoded frames straight
 * into an embedded channel, and outgoing packets are dropped instead of sent.
 * Phase swaps are applied inline, because there is no Netty event loop to hop to.
 */
final class ReplayConnection extends ClientConnection implements ReplayLink {
	private long sentPackets;

	ReplayConnection() {
		super(NetworkSide.CLIENTBOUND);
	}

	@Override
	public <T extends PacketListener> void transitionInbound(NetworkState<T> state, T packetListener) {
		((ClientConnectionAccessor) (Object) this).moment$setPacketListener(packetListener);
		NetworkStateTransitions.DecoderTransitioner transitioner = NetworkStateTransitions.decoderTransitioner(state);
		PacketBundleHandler bundleHandler = state.bundleHandler();
		if (bundleHandler != null) {
			PacketBundler bundler = new PacketBundler(bundleHandler);
			transitioner = transitioner.andThen(context -> context.pipeline().addAfter("decoder", "bundler", bundler));
		}
		channel().writeOutbound(transitioner);
	}

	@Override
	public void transitionOutbound(NetworkState<?> newState) {
		NetworkStateTransitions.EncoderTransitioner transitioner = NetworkStateTransitions.encoderTransitioner(newState);
		PacketBundleHandler bundleHandler = newState.bundleHandler();
		if (bundleHandler != null) {
			PacketUnbundler unbundler = new PacketUnbundler(bundleHandler);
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
