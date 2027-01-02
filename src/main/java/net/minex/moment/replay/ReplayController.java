package net.minex.moment.replay;

import io.netty.channel.ChannelDuplexHandler;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.embedded.EmbeddedChannel;
import net.minecraft.core.RegistryAccess;
import net.minecraft.network.PacketDecoder;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.UnconfiguredPipelineHandler;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.configuration.ClientboundFinishConfigurationPacket;
import net.minecraft.network.protocol.configuration.ConfigurationProtocols;
import net.minecraft.network.protocol.game.GameProtocols;
import net.minex.moment.rec.MomentReader;
import net.minex.moment.replay.ReplayLog;

import java.io.IOException;
import java.nio.file.Path;

/**
 * Headless replay verification: boots a recording back through the real inbound decoder
 * chain on an embedded channel. The recorded frames are post-splitter
 * payloads, so the pipeline is decoder + sink only. Phase changes follow
 * vanilla's own mechanism: the decoder replaces itself with an inbound
 * configurer when a transition packet decodes, and the next state gets
 * installed by writing a DecoderTransitioner through the pipeline.
 */
public final class ReplayController implements AutoCloseable {
	private final MomentReader reader;
	private final EmbeddedChannel channel;
	private final PacketSink sink = new PacketSink();
	private final RegistryAccess playRegistries;
	private volatile boolean boundary;

	public ReplayController(MomentReader reader, RegistryAccess playRegistries) {
		this.reader = reader;
		this.playRegistries = playRegistries;
		// recordings start at configuration entry by design (config-phase capture);
		// login frames never exist in the file, so boot straight into config
		this.channel = new EmbeddedChannel(new PacketDecoder<>(ConfigurationProtocols.CLIENTBOUND), sink);
	}

	/** Feeds every recorded frame as fast as the decoder can take it. */
	public void pumpAll() throws IOException {
		long frameIndex = 0;
		for (MomentReader.Segment segment : reader.segments()) {
			for (MomentReader.Frame frame : reader.readSegment(segment)) {
				if (boundary) {
					return;
				}
				try {
					channel.writeInbound(io.netty.buffer.Unpooled.wrappedBuffer(frame.data()));
				} catch (Exception e) {
					sink.failed(frameIndex, e);
					return;
				}
				frameIndex++;
			}
		}
	}

	/** One-line decode outcome for chat and logs. */
	public String summary() {
		return sink.describe();
	}

	/** Proof entry: decode-hammer a recording at max speed and log counts. */
	public static String replayFile(Path file, RegistryAccess playRegistries) throws Exception {
		try (MomentReader reader = new MomentReader(file);
				ReplayController controller = new ReplayController(reader, playRegistries)) {
			controller.pumpAll();
			controller.sink.report(file.toString());
			return controller.summary();
		}
	}

	@Override
	public void close() throws Exception {
		try {
			channel.finishAndReleaseAll();
		} finally {
			reader.close();
		}
	}

	private final class PacketSink extends ChannelDuplexHandler {
		// phase 1 is configuration; play is 2. no login frames exist by design
		private int phase = 1;
		private final int[] counts = new int[3];
		private long stoppedAt = -1;
		private Exception failure;

		@Override
		public void channelRead(ChannelHandlerContext ctx, Object msg) throws Exception {
			if (!(msg instanceof Packet<?> packet)) {
				return;
			}
			if (packet instanceof ClientboundFinishConfigurationPacket) {
				if (playRegistries == null) {
					ReplayLog.LOGGER.info("play boundary reached: configuration decoded ({} packets)", counts[1]);
					boundary = true;
					return;
				}
				// the decoder already swapped itself for an inbound configurer;
				// the transitioner is how vanilla installs the next-state decoder
				channel.writeOutbound(UnconfiguredPipelineHandler.setupInboundProtocol(
						GameProtocols.CLIENTBOUND_TEMPLATE.bind(RegistryFriendlyByteBuf.decorator(playRegistries))));
				phase = 2;
				ReplayLog.LOGGER.info("play state bound: decoding play frames with the live registry manager");
				return;
			}
			if (packet.isTerminal()) {
				// e.g. a reconfiguration request; later slices may follow it
				ReplayLog.LOGGER.info("phase-changing packet {} reached; stopping decode", packet.getClass().getSimpleName());
				boundary = true;
				return;
			}
			counts[Math.min(phase, 2)]++;
		}

		void report(String file) {
			ReplayLog.LOGGER.info(
					"replay decode [{}]: login={} config={} play={} total={}",
					Path.of(file).getFileName(),
					counts[0], counts[1], counts[2],
					counts[0] + counts[1] + counts[2]);
		}

		void failed(long frameIndex, Exception e) {
			stoppedAt = frameIndex;
			failure = e;
			ReplayLog.LOGGER.error("replay decode failed at frame {} (config={} play={})",
					frameIndex, counts[1], counts[2], e);
		}

		String describe() {
			String base = "config=" + counts[1] + " play=" + counts[2] + " total=" + (counts[0] + counts[1] + counts[2]);
			if (failure != null) {
				return base + ", stopped at frame " + stoppedAt + " (" + failure.getClass().getSimpleName() + ")";
			}
			return boundary ? base + ", stopped at phase boundary" : base + ", complete";
		}
	}
}
