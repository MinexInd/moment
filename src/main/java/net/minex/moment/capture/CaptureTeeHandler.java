package net.minex.moment.capture;

import io.netty.buffer.ByteBuf;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelInboundHandlerAdapter;
import net.minecraft.SharedConstants;

/**
 * Sits in the client connection pipeline directly before "decoder" (or "inbound_config"),
 * seeing post-decrypt, post-decompress, protocol-translated wire frames.
 */
public final class CaptureTeeHandler extends ChannelInboundHandlerAdapter {
	public static final String NAME = "moment_tee";

	/** MC 1.21.11 protocol version for which the S2C packet IDs below are verified. */
	public static final int PROTOCOL_1_21_11 = 774;

	private static final boolean PROTOCOL_774_ACTIVE = detectProtocol774();

	// Verified MC 1.21.11 (protocol 774) S2C packets that break replay or carry zero visual value.
	private static final boolean[] DROPPABLE_CONFIG_S2C = buildDroppableConfigTable();
	private static final boolean[] DROPPABLE_PLAY_S2C = buildDroppablePlayTable();

	private static boolean detectProtocol774() {
		try {
			return SharedConstants.getProtocolVersion() == PROTOCOL_1_21_11;
		} catch (Throwable ignored) {
			return true;
		}
	}

	private static boolean[] buildDroppableConfigTable() {
		boolean[] drop = new boolean[24];
		drop[2]  = true; // CommonPackets.DISCONNECT (DisconnectS2CPacket)
		drop[4]  = true; // CommonPackets.KEEP_ALIVE_S2C (KeepAliveS2CPacket)
		drop[5]  = true; // CommonPackets.PING (CommonPingS2CPacket)
		drop[8]  = true; // CommonPackets.RESOURCE_PACK_POP (ResourcePackRemoveS2CPacket)
		drop[9]  = true; // CommonPackets.RESOURCE_PACK_PUSH (ResourcePackSendS2CPacket)
		drop[10] = true; // CommonPackets.STORE_COOKIE (StoreCookieS2CPacket)
		drop[11] = true; // CommonPackets.TRANSFER (ServerTransferS2CPacket)
		drop[15] = true; // CommonPackets.CUSTOM_REPORT_DETAILS (CustomReportDetailsS2CPacket)
		drop[16] = true; // CommonPackets.SERVER_LINKS (ServerLinksS2CPacket)
		return drop;
	}

	private static boolean[] buildDroppablePlayTable() {
		boolean[] drop = new boolean[140];
		drop[3]   = true; // PlayPackets.AWARD_STATS (StatisticsS2CPacket)
		drop[4]   = true; // PlayPackets.BLOCK_CHANGED_ACK (PlayerActionResponseS2CPacket)
		drop[11]  = true; // PlayPackets.CHUNK_BATCH_FINISHED (ChunkSentS2CPacket)
		drop[12]  = true; // PlayPackets.CHUNK_BATCH_START (StartChunkSendS2CPacket)
		drop[15]  = true; // PlayPackets.COMMAND_SUGGESTIONS (CommandSuggestionsS2CPacket)
		// Keep PlayPackets.COMMANDS (16) so replayed ChatScreen keeps real command syntax highlighting.
		drop[21]  = true; // CookiePackets.COOKIE_REQUEST (CookieRequestS2CPacket)
		drop[23]  = true; // PlayPackets.CUSTOM_CHAT_COMPLETIONS (ChatSuggestionsS2CPacket)
		drop[26]  = true; // PlayPackets.BLOCK_VALUE_DEBUG (BlockValueDebugS2CPacket)
		drop[27]  = true; // PlayPackets.CHUNK_VALUE_DEBUG (ChunkValueDebugS2CPacket)
		drop[28]  = true; // PlayPackets.ENTITY_VALUE_DEBUG (EntityValueDebugS2CPacket)
		drop[29]  = true; // PlayPackets.EVENT_DEBUG (EventDebugS2CPacket)
		drop[30]  = true; // PlayPackets.DEBUG_SAMPLE (DebugSampleS2CPacket)
		drop[32]  = true; // CommonPackets.DISCONNECT (DisconnectS2CPacket) - must not disconnect replay
		drop[39]  = true; // PlayPackets.GAME_TEST_HIGHLIGHT_POS (GameTestHighlightPosS2CPacket)
		drop[43]  = true; // CommonPackets.KEEP_ALIVE_S2C (KeepAliveS2CPacket)
		drop[59]  = true; // CommonPackets.PING (CommonPingS2CPacket)
		drop[60]  = true; // PingPackets.PONG_RESPONSE (PingResultS2CPacket)
		drop[72]  = true; // PlayPackets.RECIPE_BOOK_ADD (RecipeBookAddS2CPacket)
		drop[73]  = true; // PlayPackets.RECIPE_BOOK_REMOVE (RecipeBookRemoveS2CPacket)
		drop[74]  = true; // PlayPackets.RECIPE_BOOK_SETTINGS (RecipeBookSettingsS2CPacket)
		drop[78]  = true; // CommonPackets.RESOURCE_PACK_POP (ResourcePackRemoveS2CPacket)
		drop[79]  = true; // CommonPackets.RESOURCE_PACK_PUSH (ResourcePackSendS2CPacket)
		drop[83]  = true; // PlayPackets.SELECT_ADVANCEMENTS_TAB (SelectAdvancementTabS2CPacket)
		drop[84]  = true; // PlayPackets.SERVER_DATA (ServerMetadataS2CPacket)
		drop[116] = true; // PlayPackets.START_CONFIGURATION (EnterReconfigurationS2CPacket)
		drop[118] = true; // CommonPackets.STORE_COOKIE (StoreCookieS2CPacket)
		drop[121] = true; // PlayPackets.TAG_QUERY (NbtQueryResponseS2CPacket)
		drop[124] = true; // PlayPackets.TEST_INSTANCE_BLOCK_STATUS (TestInstanceBlockStatusS2CPacket)
		drop[127] = true; // CommonPackets.TRANSFER (ServerTransferS2CPacket)
		drop[128] = true; // PlayPackets.UPDATE_ADVANCEMENTS (AdvancementUpdateS2CPacket)
		drop[134] = true; // CommonPackets.CUSTOM_REPORT_DETAILS (CustomReportDetailsS2CPacket)
		drop[135] = true; // CommonPackets.SERVER_LINKS (ServerLinksS2CPacket)
		return drop;
	}

	public static boolean isDroppableConfigPacket(int packetId) {
		return packetId >= 0 && packetId < DROPPABLE_CONFIG_S2C.length && DROPPABLE_CONFIG_S2C[packetId];
	}

	public static boolean isDroppablePlayPacket(int packetId) {
		return packetId >= 0 && packetId < DROPPABLE_PLAY_S2C.length && DROPPABLE_PLAY_S2C[packetId];
	}

	/** Non-destructive VarInt peek from a Netty {@link ByteBuf}; returns -1 if malformed. */
	static int peekVarInt(ByteBuf buf) {
		int idx = buf.readerIndex();
		int end = buf.writerIndex();
		int result = 0;
		int shift = 0;
		while (idx < end && shift < 35) {
			byte b = buf.getByte(idx++);
			result |= (b & 0x7F) << shift;
			if ((b & 0x80) == 0) {
				return result;
			}
			shift += 7;
		}
		return -1;
	}

	@Override
	public void channelRead(ChannelHandlerContext ctx, Object msg) throws Exception {
		if (msg instanceof ByteBuf buf && buf.isReadable()) {
			CaptureSession session = ClientboundCapture.activeForChannel(ctx.channel());
			if (session != null && !session.isPaused()) {
				if (PROTOCOL_774_ACTIVE) {
					int packetId = peekVarInt(buf);
					boolean drop = session.hasEnteredPlay()
							? isDroppablePlayPacket(packetId)
							: isDroppableConfigPacket(packetId);
					if (drop) {
						super.channelRead(ctx, msg);
						return;
					}
				}
				byte[] data = new byte[buf.readableBytes()];
				buf.getBytes(buf.readerIndex(), data);
				session.offerFrame(data);
			}
		}
		super.channelRead(ctx, msg);
	}

	@Override
	public void channelInactive(ChannelHandlerContext ctx) throws Exception {
		ClientboundCapture.onConnectionClosed(ctx.channel());
		super.channelInactive(ctx);
	}
}
