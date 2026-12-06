package net.minex.moment.rec;

import com.github.luben.zstd.Zstd;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.DataFormatException;
import java.util.zip.Deflater;
import java.util.zip.Inflater;

/** Constants, bookmarks, local-player stream types, and header JSON contract of the .moment container. */
public final class MomentFormat {
	public static final int SPEC_VERSION = 3;
	public static final int PLR_VERSION = 4;
	public static final String FILE_EXTENSION = ".moment";
	public static final String LEGACY_EXTENSION = ".mrec";
	public static final byte ALG_ZSTD = 1;
	public static final byte ALG_DEFLATE = 2;
	// small segments and low zstd level bound capture memory and flush stalls
	public static final int ZSTD_LEVEL = 2;
	public static final int ZSTD_LIVE_SIDECAR_LEVEL = 1;
	public static final int ZSTD_COMPACT_LEVEL = 5;
	public static final int DEFAULT_SEGMENT_SIZE = 2 * 1024 * 1024;
	public static final int HEADER_JSON_MIN_SLOT_BYTES = 768;

	static final byte[] HEADER_MAGIC = {'M', 'O', 'M', '1'};
	static final byte[] LEGACY_HEADER_MAGIC = {'M', 'R', 'c', '1'};
	static final byte[] SEG_MAGIC = {'S', 'E', 'G'};
	public static final byte[] MAGIC_PLR = {'P', 'L', 'R'};
	static final byte[] MRK_MAGIC = {'M', 'R', 'K'};
	static final byte[] IDX_MAGIC = {'I', 'D', 'X'};
	static final byte[] FTR_MAGIC = {'F', 'T', 'R'};

	public static boolean isRecordingFileName(String name) {
		return name != null && (name.endsWith(FILE_EXTENSION) || name.endsWith(LEGACY_EXTENSION));
	}

	public static boolean isHeaderMagic(byte[] head) {
		if (head == null || head.length < 4) {
			return false;
		}
		boolean current = true;
		boolean legacy = true;
		for (int i = 0; i < 4; i++) {
			if (head[i] != HEADER_MAGIC[i]) current = false;
			if (head[i] != LEGACY_HEADER_MAGIC[i]) legacy = false;
		}
		return current || legacy;
	}

	public static final int FLAG_ON_GROUND         = 1 << 0;
	public static final int FLAG_SPRINTING         = 1 << 1;
	public static final int FLAG_SNEAKING          = 1 << 2;
	public static final int FLAG_GLIDING           = 1 << 3;
	public static final int FLAG_SWIMMING          = 1 << 4;
	public static final int FLAG_USING_ITEM        = 1 << 5;
	public static final int FLAG_ACTIVE_OFFHAND    = 1 << 6;
	public static final int FLAG_IN_WATER          = 1 << 7;
	public static final int FLAG_HAND_SWINGING     = 1 << 8;
	public static final int FLAG_SWING_OFFHAND     = 1 << 9;
	public static final int FLAG_PERSPECTIVE_SHIFT = 10; // 2 bits: 0=FIRST, 1=THIRD_BACK, 2=THIRD_FRONT
	public static final int FLAG_PERSPECTIVE_MASK  = 0x3 << FLAG_PERSPECTIVE_SHIFT;

	public static final int EVT_HAND_SWING   = 1; // intArg: 0=main, 1=offhand
	public static final int EVT_HOTBAR_SLOT  = 2; // intArg: 0..8
	public static final int EVT_SCREEN_OPEN  = 3; // text: "inventory"|"creative"|"chat"|"container"|"other"
	public static final int EVT_SCREEN_CLOSE = 4;
	public static final int EVT_CURSOR_MOVE  = 5; // floatA=normX (0..1), floatB=normY (0..1), intArg=buttonsMask
	public static final int EVT_CHAT_DRAFT   = 6; // text: draft string
	public static final int EVT_SLOT_CLICK   = 7; // intArg=slotId, floatA=button, floatB=actionTypeOrdinal, text=syncId
	public static final int EVT_SOUND        = 8; // intArg=soundCategoryOrdinal, floatA=volume, floatB=pitch, text="ns:path|x|y|z"

	public record Bookmark(long tRelMs, String label, String kind) {
		public Bookmark {
			label = label == null ? "" : label;
			kind = kind == null || kind.isBlank() ? "bookmark" : kind;
		}
	}

	public record PlayerSample(
			long tRelMs, double x, double y, double z,
			float yaw, float pitch, float headYaw, float bodyYaw,
			int selectedSlot, int poseOrdinal, int flags,
			float handSwingProgress, int itemUseTicks,
			float limbSpeed, float limbPos, float leaningPitch,
			int hurtTime, int glidingTicks,
			float equipMain, float equipOff, int swingSerial,
			float velX, float velY, float velZ) {
		public PlayerSample(
				long tRelMs, double x, double y, double z,
				float yaw, float pitch, float headYaw, float bodyYaw,
				int selectedSlot, int poseOrdinal, int flags,
				float handSwingProgress, int itemUseTicks,
				float limbSpeed, float limbPos, float leaningPitch,
				int hurtTime, int glidingTicks) {
			this(tRelMs, x, y, z, yaw, pitch, headYaw, bodyYaw,
					selectedSlot, poseOrdinal, flags, handSwingProgress, itemUseTicks,
					limbSpeed, limbPos, leaningPitch, hurtTime, glidingTicks,
					1.0f, 1.0f, 0, 0.0f, 0.0f, 0.0f);
		}

		public PlayerSample(
				long tRelMs, double x, double y, double z,
				float yaw, float pitch, float headYaw, float bodyYaw,
				int selectedSlot, int poseOrdinal, int flags,
				float handSwingProgress, int itemUseTicks) {
			this(tRelMs, x, y, z, yaw, pitch, headYaw, bodyYaw,
					selectedSlot, poseOrdinal, flags, handSwingProgress, itemUseTicks,
					0.0f, 0.0f, 0.0f, 0, 0);
		}
	}

	public record ClientEvent(
			long tRelMs, int type, int intArg, float floatA, float floatB, String text) {
		public ClientEvent {
			text = text == null ? "" : text;
		}
	}

	record PlayerData(List<PlayerSample> samples, List<ClientEvent> events) {
	}

	public record HeaderInfo(
			String gameVersion,
			int protocol,
			long adapterSet,
			long createdEpochUtc,
			String serverName,
			String worldName,
			String dimension,
			String playerName,
			long segmentSizeBytes,
			String replayId,
			boolean playable,
			String clipType,
			long clipStartMs,
			long clipEndMs) {
		public HeaderInfo {
			gameVersion = gameVersion == null ? "" : gameVersion;
			serverName = serverName == null ? "" : serverName;
			worldName = worldName == null ? "" : worldName;
			dimension = dimension == null ? "" : dimension;
			playerName = playerName == null ? "" : playerName;
			replayId = replayId == null ? "" : replayId;
			clipType = clipType == null || clipType.isBlank() ? "session" : clipType;
		}

		public HeaderInfo(String gameVersion, int protocol, long adapterSet, long createdEpochUtc, String serverName,
				String dimension, long segmentSizeBytes, String replayId) {
			this(gameVersion, protocol, adapterSet, createdEpochUtc, serverName, "", dimension, "",
					segmentSizeBytes, replayId, true, "session", 0L, -1L);
		}

		public HeaderInfo(String gameVersion, int protocol, long adapterSet, long createdEpochUtc, String serverName,
				String dimension, long segmentSizeBytes) {
			this(gameVersion, protocol, adapterSet, createdEpochUtc, serverName, "", dimension, "",
					segmentSizeBytes, "", true, "session", 0L, -1L);
		}

		public HeaderInfo withContext(String serverName, String worldName, String dimension, String playerName) {
			return new HeaderInfo(gameVersion, protocol, adapterSet, createdEpochUtc, serverName, worldName,
					dimension, playerName, segmentSizeBytes, replayId, playable, clipType, clipStartMs, clipEndMs);
		}

		public HeaderInfo withClip(String clipType, long clipStartMs, long clipEndMs) {
			return withClip(replayId, createdEpochUtc, clipType, clipStartMs, clipEndMs);
		}

		public HeaderInfo withClip(String newReplayId, long createdEpochUtc, String clipType, long clipStartMs, long clipEndMs) {
			return new HeaderInfo(gameVersion, protocol, adapterSet, createdEpochUtc, serverName, worldName,
					dimension, playerName, segmentSizeBytes, newReplayId, playable, clipType, clipStartMs, clipEndMs);
		}

		public HeaderInfo withShadowClip(String newReplayId, long createdEpochUtc, long clipStartMs, long clipEndMs) {
			return withClip(newReplayId, createdEpochUtc, "shadow", clipStartMs, clipEndMs);
		}
	}

	private MomentFormat() {
	}

	static String toJson(HeaderInfo h) {
		StringBuilder sb = new StringBuilder(384);
		sb.append('{');
		sb.append("\"gameVersion\":\"").append(jsonEscape(h.gameVersion())).append("\",");
		sb.append("\"protocol\":").append(h.protocol()).append(',');
		sb.append("\"adapterSet\":").append(h.adapterSet()).append(',');
		sb.append("\"createdEpochUtc\":").append(h.createdEpochUtc()).append(',');
		sb.append("\"serverName\":\"").append(jsonEscape(h.serverName())).append("\",");
		sb.append("\"worldName\":\"").append(jsonEscape(h.worldName())).append("\",");
		sb.append("\"dimension\":\"").append(jsonEscape(h.dimension())).append("\",");
		sb.append("\"playerName\":\"").append(jsonEscape(h.playerName())).append("\",");
		sb.append("\"segmentSizeBytes\":").append(h.segmentSizeBytes()).append(',');
		sb.append("\"replayId\":\"").append(jsonEscape(h.replayId())).append("\",");
		sb.append("\"playable\":").append(h.playable()).append(',');
		sb.append("\"clipType\":\"").append(jsonEscape(h.clipType())).append("\",");
		sb.append("\"clipStartMs\":").append(h.clipStartMs()).append(',');
		sb.append("\"clipEndMs\":").append(h.clipEndMs()).append(',');
		// Filled in by the finalize step; while live, the FTR at the end of the file
		// is the authoritative location of the index.
		sb.append("\"indexOffset\":0");
		sb.append('}');
		return sb.toString();
	}

	/**
	 * Serializes header JSON padded with spaces before the closing brace to at least
	 * {@code slotSize} bytes so live sessions can update server/world/dimension in-place
	 * once PLAY begins without shifting segment offsets.
	 */
	static byte[] toPaddedJsonBytes(HeaderInfo h, int slotSize) {
		byte[] raw = toJson(h).getBytes(StandardCharsets.UTF_8);
		if (slotSize <= raw.length) {
			return raw;
		}
		byte[] padded = new byte[slotSize];
		System.arraycopy(raw, 0, padded, 0, raw.length - 1);
		for (int i = raw.length - 1; i < slotSize - 1; i++) {
			padded[i] = ' ';
		}
		padded[slotSize - 1] = '}';
		return padded;
	}

	static HeaderInfo fromJson(String json) {
		Map<String, String> fields = new HashMap<>();
		int i = 0;
		int n = json.length();
		int[] end = new int[1];
		while (i < n) {
			if (json.charAt(i) != '"') {
				i++;
				continue;
			}
			String key = parseString(json, i, end);
			i = end[0];
			while (i < n && json.charAt(i) != ':') {
				i++;
			}
			i++;
			while (i < n && Character.isWhitespace(json.charAt(i))) {
				i++;
			}
			if (i < n && json.charAt(i) == '"') {
				fields.put(key, parseString(json, i, end));
				i = end[0];
			} else {
				int j = i;
				while (j < n && json.charAt(j) != ',' && json.charAt(j) != '}') {
					j++;
				}
				fields.put(key, json.substring(Math.min(i, n), j).trim());
				i = j;
			}
		}
		return new HeaderInfo(
				fields.getOrDefault("gameVersion", ""),
				parseInt(fields.get("protocol"), 0),
				parseLong(fields.get("adapterSet"), 0L),
				parseLong(fields.get("createdEpochUtc"), 0L),
				fields.getOrDefault("serverName", ""),
				fields.getOrDefault("worldName", ""),
				fields.getOrDefault("dimension", ""),
				fields.getOrDefault("playerName", ""),
				parseLong(fields.get("segmentSizeBytes"), DEFAULT_SEGMENT_SIZE),
				fields.getOrDefault("replayId", ""),
				Boolean.parseBoolean(fields.getOrDefault("playable", "false")),
				fields.getOrDefault("clipType", "session"),
				parseLong(fields.get("clipStartMs"), 0L),
				parseLong(fields.get("clipEndMs"), -1L));
	}

	static byte[] encodeBookmarks(List<Bookmark> bookmarks) {
		ByteWriter w = new ByteWriter(32 + bookmarks.size() * 24);
		w.varint(bookmarks.size());
		for (Bookmark b : bookmarks) {
			w.u64(b.tRelMs());
			w.stringUtf8(b.label());
			w.stringUtf8(b.kind());
		}
		byte[] out = new byte[w.length()];
		System.arraycopy(w.array(), 0, out, 0, w.length());
		return out;
	}

	static List<Bookmark> decodeBookmarks(byte[] body) {
		ByteReader r = new ByteReader(body);
		long count = r.varint();
		if (count < 0 || count > 100_000) {
			throw new IllegalStateException("invalid bookmark count " + count);
		}
		List<Bookmark> out = new ArrayList<>((int) count);
		for (long i = 0; i < count; i++) {
			long tRelMs = r.u64();
			String label = r.stringUtf8();
			String kind = r.stringUtf8();
			out.add(new Bookmark(tRelMs, label, kind));
		}
		return out;
	}

	private static final double PLR_POS_SCALE = 10_000.0;   // 1e-4 block precision
	private static final double PLR_ANGLE_SCALE = 100.0;    // 0.01 deg precision
	private static final double PLR_ANIM_SCALE = 1_000.0;   // 1e-3 anim/velocity precision

	static byte[] encodePlayerData(List<PlayerSample> samples, List<ClientEvent> events, byte alg) throws IOException {
		return encodePlayerData(samples, events, alg, ZSTD_COMPACT_LEVEL);
	}

	static byte[] encodePlayerData(List<PlayerSample> samples, List<ClientEvent> events, byte alg, int zstdLevel) throws IOException {
		int nSamples = samples.size();
		int nEvents = events.size();
		ByteWriter raw = new ByteWriter(Math.max(256, nSamples * 32 + nEvents * 24));
		raw.varint(nSamples);
		if (nSamples > 0) {
			// PLR v4: columnar delta + zigzag-varlong quantized streams compress 3-4x better under zstd.
			writeLongColumn(raw, samples, PlayerSample::tRelMs);
			writeDoubleColumn(raw, samples, PlayerSample::x, PLR_POS_SCALE);
			writeDoubleColumn(raw, samples, PlayerSample::y, PLR_POS_SCALE);
			writeDoubleColumn(raw, samples, PlayerSample::z, PLR_POS_SCALE);
			writeFloatColumn(raw, samples, PlayerSample::yaw, PLR_ANGLE_SCALE);
			writeFloatColumn(raw, samples, PlayerSample::pitch, PLR_ANGLE_SCALE);
			writeFloatColumn(raw, samples, PlayerSample::headYaw, PLR_ANGLE_SCALE);
			writeFloatColumn(raw, samples, PlayerSample::bodyYaw, PLR_ANGLE_SCALE);
			writeIntColumn(raw, samples, PlayerSample::selectedSlot);
			writeIntColumn(raw, samples, PlayerSample::poseOrdinal);
			writeIntColumn(raw, samples, PlayerSample::flags);
			writeFloatColumn(raw, samples, PlayerSample::handSwingProgress, PLR_ANIM_SCALE);
			writeIntColumn(raw, samples, PlayerSample::itemUseTicks);
			writeFloatColumn(raw, samples, PlayerSample::limbSpeed, PLR_ANIM_SCALE);
			writeFloatColumn(raw, samples, PlayerSample::limbPos, PLR_ANIM_SCALE);
			writeFloatColumn(raw, samples, PlayerSample::leaningPitch, PLR_ANIM_SCALE);
			writeIntColumn(raw, samples, PlayerSample::hurtTime);
			writeIntColumn(raw, samples, PlayerSample::glidingTicks);
			writeFloatColumn(raw, samples, PlayerSample::equipMain, PLR_ANIM_SCALE);
			writeFloatColumn(raw, samples, PlayerSample::equipOff, PLR_ANIM_SCALE);
			writeIntColumn(raw, samples, s -> Math.max(0, s.swingSerial()));
			writeFloatColumn(raw, samples, PlayerSample::velX, PLR_ANIM_SCALE);
			writeFloatColumn(raw, samples, PlayerSample::velY, PLR_ANIM_SCALE);
			writeFloatColumn(raw, samples, PlayerSample::velZ, PLR_ANIM_SCALE);
		}
		raw.varint(nEvents);
		long prevEventT = 0L;
		for (ClientEvent e : events) {
			writeSignedVarLong(raw, e.tRelMs() - prevEventT);
			prevEventT = e.tRelMs();
			raw.varint(e.type());
			writeSignedVarLong(raw, e.intArg());
			raw.f32(e.floatA());
			raw.f32(e.floatB());
			raw.stringUtf8(e.text());
		}

		byte[] compressed;
		byte usedAlg = alg;
		if (usedAlg == ALG_ZSTD) {
			long bound = Zstd.compressBound(raw.length());
			if (bound <= 0 || bound > Integer.MAX_VALUE) {
				throw new IOException("zstd compressBound overflow for PLR: " + bound);
			}
			byte[] tmp = new byte[(int) bound];
			long n = Zstd.compressByteArray(tmp, 0, tmp.length, raw.array(), 0, raw.length(), zstdLevel);
			if (Zstd.isError(n)) {
				throw new IOException("zstd PLR compression failed: " + Zstd.getErrorName(n));
			}
			compressed = new byte[(int) n];
			System.arraycopy(tmp, 0, compressed, 0, (int) n);
		} else {
			usedAlg = ALG_DEFLATE;
			Deflater def = new Deflater(6);
			try {
				def.setInput(raw.array(), 0, raw.length());
				def.finish();
				ByteArrayOutputStream out = new ByteArrayOutputStream(Math.max(128, raw.length() / 2));
				byte[] scratch = new byte[16 * 1024];
				while (!def.finished()) {
					int n = def.deflate(scratch);
					out.write(scratch, 0, n);
				}
				compressed = out.toByteArray();
			} finally {
				def.end();
			}
		}

		byte[] body = new byte[2 + compressed.length];
		body[0] = (byte) PLR_VERSION; // PLR payload version 4 (columnar delta+quantized)
		body[1] = usedAlg;
		System.arraycopy(compressed, 0, body, 2, compressed.length);
		return body;
	}

	static PlayerData decodePlayerData(byte[] body) throws IOException {
		if (body == null || body.length < 2) {
			throw new IOException("truncated PLR payload");
		}
		int version = body[0] & 0xFF;
		if (version < 1 || version > PLR_VERSION) {
			throw new IOException("unsupported PLR version " + version);
		}
		byte alg = body[1];
		byte[] compressed = new byte[body.length - 2];
		System.arraycopy(body, 2, compressed, 0, compressed.length);
		byte[] uncompressed = decompressPayload(alg, compressed, "PLR");

		ByteReader r = new ByteReader(uncompressed);
		if (version == 4) {
			return decodePlayerDataV4(r);
		}
		long sampleCount = r.varint();
		if (sampleCount < 0 || sampleCount > 5_000_000) {
			throw new IOException("invalid PLR sample count " + sampleCount);
		}
		List<PlayerSample> samples = new ArrayList<>((int) Math.min(sampleCount, 4096));
		for (long i = 0; i < sampleCount; i++) {
			long tRelMs = r.u64();
			double x = r.f64();
			double y = r.f64();
			double z = r.f64();
			float yaw = r.f32();
			float pitch = r.f32();
			float headYaw = r.f32();
			float bodyYaw = r.f32();
			int selectedSlot = (int) r.varint();
			int poseOrdinal = (int) r.varint();
			int flags = r.u32();
			float handSwingProgress = r.f32();
			int itemUseTicks = (int) r.varint();
			if (version >= 2) {
				float limbSpeed = r.f32();
				float limbPos = r.f32();
				float leaningPitch = r.f32();
				int hurtTime = (int) r.varint();
				int glidingTicks = (int) r.varint();
				if (version >= 3) {
					float equipMain = r.f32();
					float equipOff = r.f32();
					int swingSerial = (int) r.varint();
					float velX = r.f32();
					float velY = r.f32();
					float velZ = r.f32();
					samples.add(new PlayerSample(
							tRelMs, x, y, z, yaw, pitch, headYaw, bodyYaw,
							selectedSlot, poseOrdinal, flags, handSwingProgress, itemUseTicks,
							limbSpeed, limbPos, leaningPitch, hurtTime, glidingTicks,
							equipMain, equipOff, swingSerial, velX, velY, velZ));
				} else {
					samples.add(new PlayerSample(
							tRelMs, x, y, z, yaw, pitch, headYaw, bodyYaw,
							selectedSlot, poseOrdinal, flags, handSwingProgress, itemUseTicks,
							limbSpeed, limbPos, leaningPitch, hurtTime, glidingTicks));
				}
			} else {
				samples.add(new PlayerSample(
						tRelMs, x, y, z, yaw, pitch, headYaw, bodyYaw,
						selectedSlot, poseOrdinal, flags, handSwingProgress, itemUseTicks));
			}
		}

		long eventCount = r.varint();
		if (eventCount < 0 || eventCount > 5_000_000) {
			throw new IOException("invalid PLR event count " + eventCount);
		}
		List<ClientEvent> events = new ArrayList<>((int) Math.min(eventCount, 1024));
		for (long i = 0; i < eventCount; i++) {
			long tRelMs = r.u64();
			int type = (int) r.varint();
			int intArg = r.u32();
			float floatA = r.f32();
			float floatB = r.f32();
			String text = r.stringUtf8();
			events.add(new ClientEvent(tRelMs, type, intArg, floatA, floatB, text));
		}
		return new PlayerData(samples, events);
	}

	private static PlayerData decodePlayerDataV4(ByteReader r) throws IOException {
		long sampleCountLong = r.varint();
		if (sampleCountLong < 0 || sampleCountLong > 5_000_000) {
			throw new IOException("invalid PLR sample count " + sampleCountLong);
		}
		int n = (int) sampleCountLong;
		List<PlayerSample> samples = new ArrayList<>(Math.min(n, 4096));
		if (n > 0) {
			long[] tRelMs = readLongColumn(r, n);
			double[] x = readDoubleColumn(r, n, PLR_POS_SCALE);
			double[] y = readDoubleColumn(r, n, PLR_POS_SCALE);
			double[] z = readDoubleColumn(r, n, PLR_POS_SCALE);
			float[] yaw = readFloatColumn(r, n, PLR_ANGLE_SCALE);
			float[] pitch = readFloatColumn(r, n, PLR_ANGLE_SCALE);
			float[] headYaw = readFloatColumn(r, n, PLR_ANGLE_SCALE);
			float[] bodyYaw = readFloatColumn(r, n, PLR_ANGLE_SCALE);
			int[] selectedSlot = readIntColumn(r, n);
			int[] poseOrdinal = readIntColumn(r, n);
			int[] flags = readIntColumn(r, n);
			float[] handSwingProgress = readFloatColumn(r, n, PLR_ANIM_SCALE);
			int[] itemUseTicks = readIntColumn(r, n);
			float[] limbSpeed = readFloatColumn(r, n, PLR_ANIM_SCALE);
			float[] limbPos = readFloatColumn(r, n, PLR_ANIM_SCALE);
			float[] leaningPitch = readFloatColumn(r, n, PLR_ANIM_SCALE);
			int[] hurtTime = readIntColumn(r, n);
			int[] glidingTicks = readIntColumn(r, n);
			float[] equipMain = readFloatColumn(r, n, PLR_ANIM_SCALE);
			float[] equipOff = readFloatColumn(r, n, PLR_ANIM_SCALE);
			int[] swingSerial = readIntColumn(r, n);
			float[] velX = readFloatColumn(r, n, PLR_ANIM_SCALE);
			float[] velY = readFloatColumn(r, n, PLR_ANIM_SCALE);
			float[] velZ = readFloatColumn(r, n, PLR_ANIM_SCALE);
			for (int i = 0; i < n; i++) {
				samples.add(new PlayerSample(
						tRelMs[i], x[i], y[i], z[i],
						yaw[i], pitch[i], headYaw[i], bodyYaw[i],
						selectedSlot[i], poseOrdinal[i], flags[i],
						handSwingProgress[i], itemUseTicks[i],
						limbSpeed[i], limbPos[i], leaningPitch[i],
						hurtTime[i], glidingTicks[i],
						equipMain[i], equipOff[i], swingSerial[i],
						velX[i], velY[i], velZ[i]));
			}
		}

		long eventCount = r.varint();
		if (eventCount < 0 || eventCount > 5_000_000) {
			throw new IOException("invalid PLR event count " + eventCount);
		}
		List<ClientEvent> events = new ArrayList<>((int) Math.min(eventCount, 1024));
		long prevEventT = 0L;
		for (long i = 0; i < eventCount; i++) {
			long tRelMs = prevEventT + readSignedVarLong(r);
			prevEventT = tRelMs;
			int type = (int) r.varint();
			int intArg = (int) readSignedVarLong(r);
			float floatA = r.f32();
			float floatB = r.f32();
			String text = r.stringUtf8();
			events.add(new ClientEvent(tRelMs, type, intArg, floatA, floatB, text));
		}
		return new PlayerData(samples, events);
	}

	@FunctionalInterface
	private interface LongExtractor {
		long get(PlayerSample s);
	}

	@FunctionalInterface
	private interface IntExtractor {
		int get(PlayerSample s);
	}

	@FunctionalInterface
	private interface DoubleExtractor {
		double get(PlayerSample s);
	}

	@FunctionalInterface
	private interface FloatExtractor {
		float get(PlayerSample s);
	}

	private static long quantize(double value, double scale) {
		if (!Double.isFinite(value)) {
			return 0L;
		}
		double scaled = value * scale;
		if (scaled >= 4.0e18) {
			return 4_000_000_000_000_000_000L;
		}
		if (scaled <= -4.0e18) {
			return -4_000_000_000_000_000_000L;
		}
		return Math.round(scaled);
	}

	private static void writeLongColumn(ByteWriter w, List<PlayerSample> samples, LongExtractor fn) {
		long prev = 0L;
		for (int i = 0, n = samples.size(); i < n; i++) {
			long cur = fn.get(samples.get(i));
			writeSignedVarLong(w, cur - prev);
			prev = cur;
		}
	}

	private static void writeIntColumn(ByteWriter w, List<PlayerSample> samples, IntExtractor fn) {
		long prev = 0L;
		for (int i = 0, n = samples.size(); i < n; i++) {
			long cur = fn.get(samples.get(i));
			writeSignedVarLong(w, cur - prev);
			prev = cur;
		}
	}

	private static void writeDoubleColumn(ByteWriter w, List<PlayerSample> samples, DoubleExtractor fn, double scale) {
		long prev = 0L;
		for (int i = 0, n = samples.size(); i < n; i++) {
			long cur = quantize(fn.get(samples.get(i)), scale);
			writeSignedVarLong(w, cur - prev);
			prev = cur;
		}
	}

	private static void writeFloatColumn(ByteWriter w, List<PlayerSample> samples, FloatExtractor fn, double scale) {
		long prev = 0L;
		for (int i = 0, n = samples.size(); i < n; i++) {
			long cur = quantize(fn.get(samples.get(i)), scale);
			writeSignedVarLong(w, cur - prev);
			prev = cur;
		}
	}

	private static long[] readLongColumn(ByteReader r, int n) {
		long[] out = new long[n];
		long acc = 0L;
		for (int i = 0; i < n; i++) {
			acc += readSignedVarLong(r);
			out[i] = acc;
		}
		return out;
	}

	private static int[] readIntColumn(ByteReader r, int n) {
		int[] out = new int[n];
		long acc = 0L;
		for (int i = 0; i < n; i++) {
			acc += readSignedVarLong(r);
			out[i] = (int) acc;
		}
		return out;
	}

	private static double[] readDoubleColumn(ByteReader r, int n, double scale) {
		double[] out = new double[n];
		long acc = 0L;
		for (int i = 0; i < n; i++) {
			acc += readSignedVarLong(r);
			out[i] = acc / scale;
		}
		return out;
	}

	private static float[] readFloatColumn(ByteReader r, int n, double scale) {
		float[] out = new float[n];
		long acc = 0L;
		for (int i = 0; i < n; i++) {
			acc += readSignedVarLong(r);
			out[i] = (float) (acc / scale);
		}
		return out;
	}

	static void writeSignedVarLong(ByteWriter w, long v) {
		long u = (v << 1) ^ (v >> 63);
		while ((u & ~0x7FL) != 0L) {
			w.u8((int) ((u & 0x7FL) | 0x80L));
			u >>>= 7;
		}
		w.u8((int) u);
	}

	static long readSignedVarLong(ByteReader r) {
		long result = 0L;
		int shift = 0;
		while (true) {
			if (shift > 63) {
				throw new IllegalStateException("malformed signed varlong");
			}
			int b = r.u8();
			result |= (long) (b & 0x7F) << shift;
			if ((b & 0x80) == 0) {
				return (result >>> 1) ^ -(result & 1L);
			}
			shift += 7;
		}
	}

	static byte[] decompressPayload(byte alg, byte[] compressed, String context) throws IOException {
		if (alg == ALG_ZSTD) {
			if (compressed.length == 0) {
				throw new IOException("empty zstd payload in " + context);
			}
			long size = Zstd.getFrameContentSize(compressed);
			if (size < 0 || size > 512L * 1024 * 1024) {
				throw new IOException("bad zstd frame content size in " + context);
			}
			byte[] uncompressed = new byte[(int) size];
			long res = Zstd.decompress(uncompressed, compressed);
			if (Zstd.isError(res)) {
				throw new IOException("zstd decompress failed in " + context + ": " + Zstd.getErrorName(res));
			}
			return uncompressed;
		}
		if (alg != ALG_DEFLATE) {
			throw new IOException("unknown compression algorithm " + alg + " in " + context);
		}
		Inflater inf = new Inflater();
		inf.setInput(compressed);
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		byte[] scratch = new byte[64 * 1024];
		try {
			while (!inf.finished()) {
				int n = inf.inflate(scratch);
				if (n == 0) {
					throw new IOException("truncated deflate payload in " + context);
				}
				out.write(scratch, 0, n);
			}
		} catch (DataFormatException e) {
			throw new IOException("bad deflate payload in " + context, e);
		} finally {
			inf.end();
		}
		return out.toByteArray();
	}

	private static int parseInt(String s, int fallback) {
		if (s == null || s.isEmpty()) {
			return fallback;
		}
		try {
			return Integer.parseInt(s);
		} catch (NumberFormatException e) {
			return fallback;
		}
	}

	private static long parseLong(String s, long fallback) {
		if (s == null || s.isEmpty()) {
			return fallback;
		}
		try {
			return Long.parseLong(s);
		} catch (NumberFormatException e) {
			return fallback;
		}
	}

	private static String parseString(String s, int start, int[] endOut) {
		StringBuilder sb = new StringBuilder();
		int i = start + 1;
		while (i < s.length()) {
			char c = s.charAt(i);
			if (c == '"') {
				endOut[0] = i + 1;
				return sb.toString();
			}
			if (c == '\\' && i + 1 < s.length()) {
				i++;
				char e = s.charAt(i);
				switch (e) {
					case '"' -> sb.append('"');
					case '\\' -> sb.append('\\');
					case '/' -> sb.append('/');
					case 'b' -> sb.append('\b');
					case 'f' -> sb.append('\f');
					case 'n' -> sb.append('\n');
					case 't' -> sb.append('\t');
					case 'r' -> sb.append('\r');
					case 'u' -> {
						if (i + 4 >= s.length()) {
							throw new IllegalStateException("truncated unicode escape");
						}
						try {
							sb.append((char) Integer.parseInt(s.substring(i + 1, i + 5), 16));
						} catch (NumberFormatException ex) {
							throw new IllegalStateException("bad unicode escape", ex);
						}
						i += 4;
					}
					default -> throw new IllegalStateException("bad escape \\" + e);
				}
			} else {
				sb.append(c);
			}
			i++;
		}
		throw new IllegalStateException("unterminated string");
	}

	private static String jsonEscape(String s) {
		StringBuilder sb = new StringBuilder(s.length());
		for (int i = 0; i < s.length(); i++) {
			char c = s.charAt(i);
			switch (c) {
				case '"' -> sb.append("\\\"");
				case '\\' -> sb.append("\\\\");
				case '\n' -> sb.append("\\n");
				case '\r' -> sb.append("\\r");
				case '\t' -> sb.append("\\t");
				default -> {
					if (c < 0x20) {
						sb.append(String.format("\\u%04x", (int) c));
					} else {
						sb.append(c);
					}
				}
			}
		}
		return sb.toString();
	}
}
