package net.minex.moment.rec;

import java.io.Closeable;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.zip.CRC32C;

/**
 * Reads .moment (MOM1) and legacy .mrec (MRc1) files. Supports O(1) index reads,
 * additive sections ("PLR" player motion/GUI stream, "MRK" bookmarks, and skipping
 * unknown magics between segments and IDX), plus salvage scanning when torn.
 */
public final class MomentReader implements Closeable {
	public record Frame(long tRelMs, byte[] data) {
	}

	/** bodyOffset points at the segment's "SEG" magic. payloadAlg is only known after parsing the segment header. */
	public record Segment(int segId, long tStartMs, long tEndMs, long bodyOffset, long compLen) {
	}

	// magic(3) + alg(1) + segId(4) + tStart(4) + tEnd(4) + frameCount varint(<=5) + compLen varint(<=5) + crc(4)
	private static final int MAX_SEG_HEADER = 30;
	private static final int MIN_SEG_HEADER = 22;
	private static final int FOOTER_LEN = 15;
	private static final int MAX_ADDITIVE_SECTION_BYTES = 64 * 1024 * 1024;

	private final Path file;
	private final FileChannel channel;
	private final MomentFormat.HeaderInfo header;
	private final List<Segment> segments = new ArrayList<>();
	private final List<MomentFormat.Bookmark> bookmarks = new ArrayList<>();
	private final List<MomentFormat.PlayerSample> playerSamples = new ArrayList<>();
	private final List<MomentFormat.ClientEvent> clientEvents = new ArrayList<>();
	private final boolean salvaged;
	private final int skippedSegments;
	private final long indexOffset;
	private final long durationMs;
	private final long fileLen;
	private final int jsonLen;

	public MomentReader(Path file) throws IOException {
		this.file = file;
		channel = FileChannel.open(file, StandardOpenOption.READ);
		fileLen = channel.size();

		byte[] head = new byte[8];
		readFully(head, 0);
		if (!MomentFormat.isHeaderMagic(head)) {
			channel.close();
			throw new IOException("not a .moment recording (bad magic)");
		}
		ByteReader h = new ByteReader(head);
		h.position(4);
		int versionAndLen = h.u32();
		int spec = versionAndLen >>> 16;
		if (spec != MomentFormat.SPEC_VERSION) {
			channel.close();
			throw new IOException("unsupported recording spec version " + spec);
		}
		jsonLen = versionAndLen & 0xFFFF;
		if (8L + jsonLen > fileLen) {
			channel.close();
			throw new IOException("truncated recording header");
		}
		byte[] json = new byte[jsonLen];
		readFully(json, 8);
		try {
			header = MomentFormat.fromJson(new String(json, java.nio.charset.StandardCharsets.UTF_8));
		} catch (RuntimeException e) {
			channel.close();
			throw new IOException("malformed recording header JSON", e);
		}

		long footerStart = fileLen - FOOTER_LEN;
		boolean footerValid = false;
		long idxOffset = -1;
		if (footerStart > 8 + jsonLen) {
			byte[] ftr = new byte[FOOTER_LEN];
			readFully(ftr, footerStart);
			ByteReader f = new ByteReader(ftr);
			if (magicAt(ftr, 0, MomentFormat.FTR_MAGIC)) {
				f.position(3);
				idxOffset = f.u64();
				int expectedCrc = f.u32();
				if (idxOffset >= 8L + jsonLen && idxOffset < footerStart) {
					int idxLen = (int) (footerStart - idxOffset);
					byte[] idxBytes = new byte[idxLen];
					readFully(idxBytes, idxOffset);
					CRC32C crc = new CRC32C();
					crc.update(idxBytes);
					if ((int) crc.getValue() == expectedCrc && idxLen >= 3
							&& idxBytes[0] == 'I' && idxBytes[1] == 'D' && idxBytes[2] == 'X') {
						try {
							parseIndex(new ByteReader(idxBytes));
						} catch (RuntimeException e) {
							channel.close();
							throw new IOException("malformed recording index", e);
						}
						footerValid = true;
					}
				}
			}
		}
		if (footerValid) {
			salvaged = false;
			skippedSegments = 0;
			indexOffset = idxOffset;
			readAdditiveSections(afterSegmentsOffset(), idxOffset);
		} else {
			indexOffset = -1;
			skippedSegments = salvageScan();
			salvaged = true;
			loadBookmarkSidecarFallback();
			loadPlayerSidecarFallback();
		}
		long maxEnd = 0;
		for (Segment s : segments) {
			if (s.tEndMs() > maxEnd) {
				maxEnd = s.tEndMs();
			}
		}
		this.durationMs = maxEnd;
	}

	private long afterSegmentsOffset() throws IOException {
		if (segments.isEmpty()) {
			return 8L + jsonLen;
		}
		Segment last = segments.get(segments.size() - 1);
		int headLen = (int) Math.min(MAX_SEG_HEADER, fileLen - last.bodyOffset());
		if (headLen < MIN_SEG_HEADER) {
			return 8L + jsonLen;
		}
		byte[] head = new byte[headLen];
		readFully(head, last.bodyOffset());
		ByteReader r = new ByteReader(head);
		if (!matchMagic(r, MomentFormat.SEG_MAGIC)) {
			return 8L + jsonLen;
		}
		r.u8(); // alg
		r.u32(); // segId
		r.u32(); // tStart
		r.u32(); // tEnd
		r.varint(); // frameCount
		long compLen = r.varint();
		r.u32(); // crc
		return last.bodyOffset() + r.position() + compLen;
	}

	private void readAdditiveSections(long startPos, long endLimit) throws IOException {
		long pos = startPos;
		while (pos + 11 <= endLimit) {
			long next = tryReadAdditiveSection(pos, endLimit);
			if (next < 0) {
				break;
			}
			pos = next;
		}
	}

	/**
	 * Attempts to read one [magic(3)][u32 bodyLen][body][u32 crc32c] additive section at {@code pos}.
	 * Returns the next offset on success, or {@code -1} if invalid/truncated.
	 */
	private long tryReadAdditiveSection(long pos, long limit) throws IOException {
		if (pos + 11 > limit) {
			return -1;
		}
		byte[] secHead = new byte[7];
		readFully(secHead, pos);
		ByteReader r = new ByteReader(secHead);
		byte[] magic = new byte[3];
		r.bytes(magic, 0, 3);
		long bodyLen = r.u32() & 0xFFFFFFFFL;
		if (!isPrintableMagic(magic) || bodyLen > MAX_ADDITIVE_SECTION_BYTES || pos + 7 + bodyLen + 4 > limit) {
			return -1;
		}
		byte[] body = new byte[(int) bodyLen];
		readFully(body, pos + 7);
		byte[] crcBytes = new byte[4];
		readFully(crcBytes, pos + 7 + bodyLen);
		int expectedCrc = new ByteReader(crcBytes).u32();
		CRC32C crc = new CRC32C();
		crc.update(body);
		if ((int) crc.getValue() != expectedCrc) {
			return -1;
		}
		if (magic[0] == 'M' && magic[1] == 'R' && magic[2] == 'K') {
			try {
				mergeBookmarks(MomentFormat.decodeBookmarks(body));
			} catch (RuntimeException ignored) {
				// Malformed MRK payload should not block reading the recording.
			}
		} else if (magic[0] == 'P' && magic[1] == 'L' && magic[2] == 'R') {
			try {
				MomentFormat.PlayerData data = MomentFormat.decodePlayerData(body);
				mergePlayerData(data);
			} catch (IOException | RuntimeException ignored) {
				// Malformed PLR payload should not block reading the recording.
			}
		}
		return pos + 7 + bodyLen + 4;
	}

	private void loadBookmarkSidecarFallback() {
		List<Path> candidates = List.of(
				MomentWriter.sidecarPathFor(file),
				file.resolveSibling(file.getFileName().toString().replaceFirst("\\.(moment|mrec)$", "") + ".mrk.tmp"));
		for (Path sidecar : candidates) {
			if (!Files.isRegularFile(sidecar)) {
				continue;
			}
			try {
				byte[] data = Files.readAllBytes(sidecar);
				if (data.length > 0 && data.length <= MAX_ADDITIVE_SECTION_BYTES) {
					mergeBookmarks(MomentFormat.decodeBookmarks(data));
				}
			} catch (IOException | RuntimeException e) {
				org.slf4j.LoggerFactory.getLogger("moment").debug("ignoring corrupt sidecar {}: {}", sidecar.getFileName(), e.toString());
			}
		}
	}

	private void loadPlayerSidecarFallback() {
		if (!playerSamples.isEmpty() || !clientEvents.isEmpty()) {
			return;
		}
		List<Path> candidates = List.of(
				MomentWriter.plrSidecarPathFor(file),
				file.resolveSibling(file.getFileName().toString().replaceFirst("\\.(moment|mrec)$", "") + ".plr.tmp"));
		for (Path sidecar : candidates) {
			if (!Files.isRegularFile(sidecar)) {
				continue;
			}
			try {
				byte[] data = Files.readAllBytes(sidecar);
				if (data.length > 0 && data.length <= MAX_ADDITIVE_SECTION_BYTES) {
					mergePlayerData(MomentFormat.decodePlayerData(data));
					return;
				}
			} catch (IOException | RuntimeException e) {
				org.slf4j.LoggerFactory.getLogger("moment").debug("ignoring corrupt sidecar {}: {}", sidecar.getFileName(), e.toString());
			}
		}
	}

	private void mergeBookmarks(List<MomentFormat.Bookmark> incoming) {
		if (incoming == null || incoming.isEmpty()) {
			return;
		}
		Set<MomentFormat.Bookmark> unique = new LinkedHashSet<>(bookmarks);
		unique.addAll(incoming);
		bookmarks.clear();
		bookmarks.addAll(unique);
		bookmarks.sort(Comparator.comparingLong(MomentFormat.Bookmark::tRelMs));
	}

	private void mergePlayerData(MomentFormat.PlayerData data) {
		if (data == null) {
			return;
		}
		if (!data.samples().isEmpty()) {
			playerSamples.clear();
			playerSamples.addAll(data.samples());
			playerSamples.sort(Comparator.comparingLong(MomentFormat.PlayerSample::tRelMs));
		}
		if (!data.events().isEmpty()) {
			clientEvents.clear();
			clientEvents.addAll(data.events());
			clientEvents.sort(Comparator.comparingLong(MomentFormat.ClientEvent::tRelMs));
		}
	}

	private void parseIndex(ByteReader r) {
		r.position(3);
		long count = r.varint();
		for (long i = 0; i < count; i++) {
			int segId = r.u32();
			long tStart = r.u32() & 0xFFFFFFFFL;
			long tEnd = r.u32() & 0xFFFFFFFFL;
			long bodyOffset = r.u64();
			long compLen = r.varint();
			segments.add(new Segment(segId, tStart, tEnd, bodyOffset, compLen));
		}
	}

	/**
	 * Walks "SEG" magics from the end of the header, keeping every segment whose
	 * header parses and whose payload CRC matches, then reads any trailing additive
	 * sections ("PLR", "MRK", etc.). Returns 1 when a torn tail was cut off, 0 otherwise.
	 */
	private int salvageScan() throws IOException {
		long pos = 8L + jsonLen;
		long lastGoodEnd = pos;
		List<Segment> found = new ArrayList<>();
		while (pos + MIN_SEG_HEADER <= fileLen) {
			if (matchMagicAt(pos, MomentFormat.MAGIC_PLR)
					|| matchMagicAt(pos, MomentFormat.MRK_MAGIC)
					|| matchMagicAt(pos, MomentFormat.IDX_MAGIC)) {
				break;
			}
			if (!matchMagicAt(pos, MomentFormat.SEG_MAGIC)) {
				pos++;
				continue;
			}
			Long end = tryParseSegment(pos, found);
			if (end == null) {
				pos++;
				continue;
			}
			pos = end;
			lastGoodEnd = pos;
		}
		segments.addAll(found);

		// Parse valid additive sections ("PLR", "MRK", etc.) placed between last SEG and EOF/IDX.
		long secPos = lastGoodEnd;
		while (secPos + 11 <= fileLen) {
			if (matchMagicAt(secPos, MomentFormat.IDX_MAGIC)) {
				lastGoodEnd = fileLen;
				break;
			}
			long next = tryReadAdditiveSection(secPos, fileLen);
			if (next < 0) {
				break;
			}
			secPos = next;
			lastGoodEnd = secPos;
		}
		return lastGoodEnd < fileLen ? 1 : 0;
	}

	private static boolean isPrintableMagic(byte[] magic) {
		for (byte b : magic) {
			if (b < 'A' || b > 'Z') {
				return false;
			}
		}
		return true;
	}

	/** Parses the segment header at {@code pos}; on success appends to {@code out} and returns the end position. */
	private Long tryParseSegment(long pos, List<Segment> out) throws IOException {
		int headLen = (int) Math.min(MAX_SEG_HEADER, fileLen - pos);
		if (headLen < MIN_SEG_HEADER) {
			return null;
		}
		byte[] head = new byte[headLen];
		readFully(head, pos);
		ByteReader r = new ByteReader(head);
		if (!matchMagic(r, MomentFormat.SEG_MAGIC)) {
			return null;
		}
		byte alg = (byte) r.u8();
		int segId = r.u32();
		long tStart = r.u32() & 0xFFFFFFFFL;
		long tEnd = r.u32() & 0xFFFFFFFFL;
		long frameCount = r.varint();
		long compLen = r.varint();
		if (r.remaining() < 4) {
			return null;
		}
		int expectedCrc = r.u32();
		if (alg != MomentFormat.ALG_ZSTD && alg != MomentFormat.ALG_DEFLATE) {
			return null;
		}
		if (compLen < 0 || compLen > fileLen) {
			return null;
		}
		long payloadStart = pos + 3 + 1 + 4 + 4 + 4 + varintSize(frameCount) + varintSize(compLen) + 4;
		if (payloadStart + compLen > fileLen) {
			return null;
		}
		byte[] compressed = new byte[(int) compLen];
		readFully(compressed, payloadStart);
		CRC32C crc = new CRC32C();
		crc.update(compressed);
		if ((int) crc.getValue() != expectedCrc) {
			return null;
		}
		out.add(new Segment(segId, tStart, tEnd, pos, compLen));
		return payloadStart + compLen;
	}

	/** Decompresses and parses one segment into its frames. */
	public List<Frame> readSegment(Segment s) throws IOException {
		byte[] head = new byte[MAX_SEG_HEADER];
		int toRead = (int) Math.min(MAX_SEG_HEADER, fileLen - s.bodyOffset());
		if (toRead < MIN_SEG_HEADER) {
			throw new IOException("truncated segment header at " + s.bodyOffset());
		}
		readFully(head, 0, toRead, s.bodyOffset());
		ByteReader r = new ByteReader(head);
		if (!matchMagic(r, MomentFormat.SEG_MAGIC)) {
			throw new IOException("bad segment magic at " + s.bodyOffset());
		}
		byte alg = (byte) r.u8();
		if (alg != MomentFormat.ALG_ZSTD && alg != MomentFormat.ALG_DEFLATE) {
			throw new IOException("segment at " + s.bodyOffset() + " uses unknown payload algorithm " + alg);
		}
		int segId = r.u32();
		long tStart = r.u32() & 0xFFFFFFFFL;
		/* tEnd */ r.u32();
		long frameCount = r.varint();
		long compLen = r.varint();
		int expectedCrc = r.u32();
		if (compLen != s.compLen()) {
			throw new IOException("segment " + segId + " length mismatch (index says " + s.compLen() + ")");
		}
		if (compLen > Integer.MAX_VALUE) {
			throw new IOException("segment " + segId + " payload too large: " + compLen);
		}
		long payloadStart = s.bodyOffset() + r.position();

		byte[] compressed = new byte[(int) compLen];
		readFully(compressed, payloadStart);
		CRC32C crc = new CRC32C();
		crc.update(compressed);
		if ((int) crc.getValue() != expectedCrc) {
			throw new IOException("segment " + segId + " payload CRC mismatch");
		}
		byte[] uncompressed = MomentFormat.decompressPayload(alg, compressed, "segment " + segId);

		ByteReader p = new ByteReader(uncompressed);
		List<Frame> frames = new ArrayList<>((int) Math.min(Math.max(frameCount, 16L), 262_144L));
		long t = tStart;
		try {
			for (long i = 0; i < frameCount; i++) {
				t += p.varint();
				long len = p.varint();
				if (len < 0 || len > p.remaining()) {
					throw new IOException("segment " + segId + " frame " + i + " has invalid length " + len);
				}
				byte[] data = new byte[(int) len];
				p.bytes(data, 0, (int) len);
				frames.add(new Frame(t, data));
			}
		} catch (IllegalStateException e) {
			throw new IOException("malformed segment " + segId, e);
		}
		return frames;
	}

	public MomentFormat.HeaderInfo header() {
		return header;
	}

	public List<Segment> segments() {
		return segments;
	}

	public List<MomentFormat.Bookmark> bookmarks() {
		return Collections.unmodifiableList(bookmarks);
	}

	public List<MomentFormat.PlayerSample> playerSamples() {
		return Collections.unmodifiableList(playerSamples);
	}

	public List<MomentFormat.ClientEvent> clientEvents() {
		return Collections.unmodifiableList(clientEvents);
	}

	public long durationMs() {
		return durationMs;
	}

	public boolean salvaged() {
		return salvaged;
	}

	public int skippedSegments() {
		return skippedSegments;
	}

	public long indexOffset() {
		return indexOffset;
	}

	private int varintSize(long v) {
		int n = 1;
		while ((v & ~0x7FL) != 0) {
			v >>>= 7;
			n++;
		}
		return n;
	}

	private static boolean matchMagic(ByteReader r, byte[] magic) {
		for (byte m : magic) {
			if ((byte) r.u8() != m) {
				return false;
			}
		}
		return true;
	}

	private boolean matchMagicAt(long pos, byte[] magic) throws IOException {
		if (pos + magic.length > fileLen) {
			return false;
		}
		byte[] m = new byte[magic.length];
		readFully(m, pos);
		return magicAt(m, 0, magic);
	}

	private void readFully(byte[] dst, long filePos) throws IOException {
		readFully(dst, 0, dst.length, filePos);
	}

	private void readFully(byte[] dst, int off, int len, long filePos) throws IOException {
		ByteBuffer buf = ByteBuffer.wrap(dst, off, len);
		long p = filePos;
		while (buf.hasRemaining()) {
			int n = channel.read(buf, p);
			if (n < 0) {
				throw new IOException("unexpected end of file at " + p);
			}
			p += n;
		}
	}

	private static boolean magicAt(byte[] data, int pos, byte[] magic) {
		for (int i = 0; i < magic.length; i++) {
			if (data[pos + i] != magic[i]) {
				return false;
			}
		}
		return true;
	}

	@Override
	public void close() throws IOException {
		channel.close();
	}
}
