package net.minex.moment.rec;

import com.github.luben.zstd.Zstd;
import net.minex.moment.capture.CaptureTeeHandler;
import org.jctools.queues.MpscChunkedArrayQueue;

import java.io.ByteArrayOutputStream;
import java.io.Closeable;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.locks.LockSupport;
import java.util.function.ToLongFunction;
import java.util.zip.CRC32C;
import java.util.zip.Deflater;

/**
 * Writes .moment (MOM1) files: a padded header, independently decodable zstd/deflate
 * segments of packet frames, optional additive sections ("PLR" player motion/GUI
 * stream, "MRK" bookmarks), then an index + footer at finalize.
 *
 * <p>Thread model: {@link #offer}, {@link #addPlayerSample}, and {@link #addClientEvent}
 * are safe from producer threads and never block; all file I/O happens on the single
 * writer thread owned by this instance.
 */
public final class MomentWriter implements Closeable {
	public static final int QUEUE_CAPACITY = 65_536;
	// keep the unflushed window small: a hard kill loses at most this much tail
	private static final long SEGMENT_FLUSH_INTERVAL_NANOS = TimeUnit.SECONDS.toNanos(4);
	private static final int SEGMENT_TIME_FLUSH_MIN_BYTES = 4 * 1024;
	private static final long PLR_SIDECAR_INTERVAL_NANOS = TimeUnit.SECONDS.toNanos(10);

	private final Path file;
	private final Path bookmarkSidecar;
	private final Path plrSidecar;
	private final FileChannel channel;
	private final long segmentSizeBytes;
	private final byte payloadAlg;
	private final long maxFileSizeBytes;
	private final int headerSlotLen;
	private final long headerEndOffset;

	private final MpscChunkedArrayQueue<Frame> queue = new MpscChunkedArrayQueue<>(512, QUEUE_CAPACITY);
	private final ConcurrentLinkedQueue<MomentFormat.PlayerSample> sampleQueue = new ConcurrentLinkedQueue<>();
	private final ConcurrentLinkedQueue<MomentFormat.ClientEvent> eventQueue = new ConcurrentLinkedQueue<>();
	private final AtomicInteger queuedCount = new AtomicInteger();
	private final Thread thread;
	private volatile boolean closing;
	private volatile boolean aborting;
	private volatile boolean sizeLimitReached;
	private volatile IOException failure;
	private final AtomicLong dropped = new AtomicLong();
	private final AtomicLong bytesWritten = new AtomicLong();

	private final AtomicReference<MomentFormat.HeaderInfo> pendingHeader = new AtomicReference<>();
	private final CopyOnWriteArrayList<MomentFormat.Bookmark> bookmarks = new CopyOnWriteArrayList<>();
	private final AtomicBoolean bookmarksDirty = new AtomicBoolean();
	private final AtomicReference<CompletableFuture<Snapshot>> pendingSnapshot = new AtomicReference<>();

	// Writer-thread state only.
	private final ByteWriter payload = new ByteWriter(256 * 1024);
	private final ByteWriter segHeaderWriter = new ByteWriter(64);
	private final CRC32C crc = new CRC32C();
	private byte[] compressBuf = new byte[0];
	private Deflater deflater;
	private ByteArrayOutputStream deflateOut;
	private byte[] deflateScratch;

	private long prevT;
	private long lastWrittenT;
	private boolean hasWrittenFrame;
	private int frameCount;
	private int segId;
	private long segStartT;
	private final List<IndexEntry> index = new ArrayList<>();
	private final List<MomentFormat.PlayerSample> playerSamples = new ArrayList<>();
	private final List<MomentFormat.ClientEvent> clientEvents = new ArrayList<>();
	private boolean plrDirty;
	private long lastPlrSidecarNanos;
	private long lastSegmentFlushNanos;

	private record Frame(long t, byte[] data) {
	}

	public record IndexEntry(int segId, long tStartMs, long tEndMs, long bodyOffset, long compLen) {
	}

	public record Snapshot(
			long headerEndOffset,
			long dataEndOffset,
			byte payloadAlg,
			List<IndexEntry> segments,
			List<MomentFormat.Bookmark> bookmarks,
			List<MomentFormat.PlayerSample> playerSamples,
			List<MomentFormat.ClientEvent> clientEvents) {
	}

	public MomentWriter(Path file, MomentFormat.HeaderInfo info) throws IOException {
		this(file, info, MomentFormat.ALG_ZSTD, 0L);
	}

	/** Use {@code alg} = {@link MomentFormat#ALG_DEFLATE} only when the zstd native library failed to load. */
	public MomentWriter(Path file, MomentFormat.HeaderInfo info, byte alg) throws IOException {
		this(file, info, alg, 0L);
	}

	public MomentWriter(Path file, MomentFormat.HeaderInfo info, byte alg, long maxFileSizeBytes) throws IOException {
		this.file = file;
		this.bookmarkSidecar = sidecarPathFor(file);
		this.plrSidecar = plrSidecarPathFor(file);
		this.segmentSizeBytes = info.segmentSizeBytes() > 0 ? info.segmentSizeBytes() : MomentFormat.DEFAULT_SEGMENT_SIZE;
		this.payloadAlg = alg;
		this.maxFileSizeBytes = Math.max(0L, maxFileSizeBytes);

		Path parent = file.toAbsolutePath().getParent();
		if (parent != null) {
			Files.createDirectories(parent);
		}
		channel = FileChannel.open(file, StandardOpenOption.WRITE, StandardOpenOption.CREATE_NEW);

		byte[] json = MomentFormat.toPaddedJsonBytes(info, MomentFormat.HEADER_JSON_MIN_SLOT_BYTES);
		if (json.length > 0xFFFF) {
			channel.close();
			throw new IllegalArgumentException("header JSON exceeds 65535 bytes");
		}
		this.headerSlotLen = json.length;
		ByteWriter head = new ByteWriter(8 + json.length);
		writeMagic(head, MomentFormat.HEADER_MAGIC);
		head.u32((MomentFormat.SPEC_VERSION << 16) | json.length);
		head.bytes(json, 0, json.length);
		writeAll(ByteBuffer.wrap(head.array(), 0, head.length()));
		this.headerEndOffset = 8L + headerSlotLen;
		this.prevT = 0;
		long nowNanos = System.nanoTime();
		this.lastPlrSidecarNanos = nowNanos;
		this.lastSegmentFlushNanos = nowNanos;

		thread = new Thread(this::run, "moment-writer");
		thread.setPriority(Math.max(Thread.MIN_PRIORITY, Thread.NORM_PRIORITY - 1));
		thread.start();
	}

	public static Path sidecarPathFor(Path momentFile) {
		return momentFile.resolveSibling(momentFile.getFileName().toString() + ".mrk.tmp");
	}

	public static Path plrSidecarPathFor(Path momentFile) {
		return momentFile.resolveSibling(momentFile.getFileName().toString() + ".plr.tmp");
	}

	/**
	 * Takes ownership of {@code frame} (the caller must not reuse the array); returns false
	 * when the queue is full, closing, or size-capped.
	 */
	public boolean offer(long tRelMs, byte[] frame) {
		if (closing || aborting || sizeLimitReached || thread == null) {
			return false;
		}
		int prevQueued = queuedCount.getAndIncrement();
		if (!queue.offer(new Frame(tRelMs, frame))) {
			queuedCount.decrementAndGet();
			dropped.incrementAndGet();
			LockSupport.unpark(thread);
			return false;
		}
		if (prevQueued == 0 || (prevQueued & 63) == 0) {
			LockSupport.unpark(thread);
		}
		return true;
	}

	public void addPlayerSample(MomentFormat.PlayerSample sample) {
		if (sample == null || closing || aborting || sizeLimitReached || thread == null) {
			return;
		}
		sampleQueue.offer(sample);
	}

	public void addClientEvent(MomentFormat.ClientEvent event) {
		if (event == null || closing || aborting || sizeLimitReached || thread == null) {
			return;
		}
		eventQueue.offer(event);
		LockSupport.unpark(thread);
	}

	public void updateHeader(MomentFormat.HeaderInfo updated) {
		if (updated == null || closing || aborting) {
			return;
		}
		pendingHeader.set(updated);
		LockSupport.unpark(thread);
	}

	public void addBookmark(MomentFormat.Bookmark bookmark) {
		if (bookmark == null || closing || aborting) {
			return;
		}
		bookmarks.add(bookmark);
		bookmarksDirty.set(true);
		LockSupport.unpark(thread);
	}

	public List<MomentFormat.Bookmark> bookmarks() {
		return Collections.unmodifiableList(new ArrayList<>(bookmarks));
	}

	public int bookmarkCount() {
		return bookmarks.size();
	}

	/**
	 * Asks the writer thread to drain currently queued frames, player poses, and events,
	 * flush the active segment, update any pending header metadata, and return a consistent
	 * snapshot for zero-recompression clip cloning.
	 */
	public CompletableFuture<Snapshot> flushAndSnapshot() {
		CompletableFuture<Snapshot> future = new CompletableFuture<>();
		if (closing || aborting || thread == null || !thread.isAlive()) {
			future.completeExceptionally(new IOException("writer is not active"));
			return future;
		}
		if (!pendingSnapshot.compareAndSet(null, future)) {
			CompletableFuture<Snapshot> existing = pendingSnapshot.get();
			if (existing != null) {
				return existing;
			}
			if (!pendingSnapshot.compareAndSet(null, future)) {
				future.completeExceptionally(new IOException("snapshot request already pending"));
				return future;
			}
		}
		LockSupport.unpark(thread);
		return future;
	}

	public long dropped() {
		return dropped.get();
	}

	public long bytesWritten() {
		return bytesWritten.get();
	}

	public int queueFillPercent() {
		int q = Math.max(0, queuedCount.get());
		return (int) Math.min(100L, (q * 100L) / QUEUE_CAPACITY);
	}

	public byte payloadAlg() {
		return payloadAlg;
	}

	public boolean isSizeLimitReached() {
		return sizeLimitReached;
	}

	public boolean hasFailure() {
		return failure != null;
	}

	public IOException failure() {
		return failure;
	}

	@Override
	public void close() throws IOException {
		if (thread == null) {
			return;
		}
		closing = true;
		LockSupport.unpark(thread);
		try {
			joinWriter();
		} finally {
			channel.close();
		}
		IOException f = failure;
		if (f != null) {
			throw f;
		}
	}

	/** Aborts immediately without finalizing index/footer (used when discarding standby/empty buffers). */
	public void abort() {
		aborting = true;
		closing = true;
		if (thread != null) {
			LockSupport.unpark(thread);
			try {
				joinWriter();
			} catch (IOException e) {
				org.slf4j.LoggerFactory.getLogger("moment").debug("writer join during abort failed: {}", e.toString());
			}
		}
		try {
			channel.close();
		} catch (IOException e) {
			org.slf4j.LoggerFactory.getLogger("moment").debug("channel close during abort failed: {}", e.toString());
		}
		deleteQuietly(bookmarkSidecar);
		deleteQuietly(plrSidecar);
		deleteQuietly(file);
	}

	private void joinWriter() throws IOException {
		try {
			thread.join();
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			throw new IOException("interrupted while finalizing recording", e);
		}
	}

	private void run() {
		try {
			while (!aborting) {
				applyPendingHeader();
				drainPlayerData();
				flushDirtyBookmarksSidecar();
				flushDirtyPlayerSidecar(false);

				CompletableFuture<Snapshot> snapReq = pendingSnapshot.getAndSet(null);
				if (snapReq != null) {
					handleSnapshot(snapReq);
					continue;
				}

				Frame f = pollFrame();
				if (f == null) {
					if (closing && queue.isEmpty()) {
						break;
					}
					if (frameCount > 0 && payload.length() >= SEGMENT_TIME_FLUSH_MIN_BYTES
							&& (System.nanoTime() - lastSegmentFlushNanos) >= SEGMENT_FLUSH_INTERVAL_NANOS) {
						flushSegment();
					}
					LockSupport.parkNanos(TimeUnit.MILLISECONDS.toNanos(2));
					continue;
				}
				append(f);
				if (maxFileSizeBytes > 0 && bytesWritten.get() >= maxFileSizeBytes) {
					sizeLimitReached = true;
					closing = true;
					break;
				}
			}
			if (!aborting) {
				applyPendingHeader();
				drainPlayerData();
				finalizeFile();
			}
		} catch (IOException e) {
			failure = e;
			CompletableFuture<Snapshot> snap = pendingSnapshot.getAndSet(null);
			if (snap != null) {
				snap.completeExceptionally(e);
			}
		} finally {
			while (pollFrame() != null) {
				// drained
			}
			sampleQueue.clear();
			eventQueue.clear();
			if (deflater != null) {
				deflater.end();
				deflater = null;
			}
		}
	}

	private Frame pollFrame() {
		Frame f = queue.poll();
		if (f != null) {
			queuedCount.decrementAndGet();
		}
		return f;
	}

	private void drainPlayerData() {
		MomentFormat.PlayerSample s;
		while ((s = sampleQueue.poll()) != null) {
			playerSamples.add(s);
			plrDirty = true;
		}
		MomentFormat.ClientEvent e;
		while ((e = eventQueue.poll()) != null) {
			clientEvents.add(e);
			plrDirty = true;
		}
	}

	private void handleSnapshot(CompletableFuture<Snapshot> snapReq) {
		try {
			int budget = QUEUE_CAPACITY;
			Frame f;
			while (budget-- > 0 && (f = pollFrame()) != null) {
				append(f);
			}
			drainPlayerData();
			flushSegment();
			applyPendingHeader();
			flushDirtyPlayerSidecar(true);
			long dataEnd = channel.position();
			snapReq.complete(new Snapshot(
					headerEndOffset,
					dataEnd,
					payloadAlg,
					List.copyOf(index),
					List.copyOf(bookmarks),
					List.copyOf(playerSamples),
					List.copyOf(clientEvents)));
		} catch (Throwable t) {
			snapReq.completeExceptionally(t);
			if (t instanceof IOException io) {
				failure = io;
			}
		}
	}

	private void applyPendingHeader() throws IOException {
		MomentFormat.HeaderInfo updated = pendingHeader.getAndSet(null);
		if (updated == null) {
			return;
		}
		byte[] padded = MomentFormat.toPaddedJsonBytes(updated, headerSlotLen);
		if (padded.length != headerSlotLen) {
			return;
		}
		ByteBuffer buf = ByteBuffer.wrap(padded);
		long pos = 8L;
		while (buf.hasRemaining()) {
			pos += channel.write(buf, pos);
		}
	}

	private void flushDirtyBookmarksSidecar() {
		if (!bookmarksDirty.getAndSet(false)) {
			return;
		}
		try {
			List<MomentFormat.Bookmark> snap = new ArrayList<>(bookmarks);
			if (snap.isEmpty()) {
				return;
			}
			writeSidecarAtomically(bookmarkSidecar, MomentFormat.encodeBookmarks(snap));
		} catch (IOException e) {
			org.slf4j.LoggerFactory.getLogger("moment").debug("bookmark sidecar flush failed: {}", e.toString());
		}
	}

	private void flushDirtyPlayerSidecar(boolean force) {
		if (!plrDirty) {
			return;
		}
		long now = System.nanoTime();
		if (!force && now - lastPlrSidecarNanos < PLR_SIDECAR_INTERVAL_NANOS) {
			return;
		}
		plrDirty = false;
		lastPlrSidecarNanos = now;
		try {
			if (playerSamples.isEmpty() && clientEvents.isEmpty()) {
				return;
			}
			byte[] encoded = MomentFormat.encodePlayerData(
					playerSamples, clientEvents, payloadAlg, MomentFormat.ZSTD_LIVE_SIDECAR_LEVEL);
			writeSidecarAtomically(plrSidecar, encoded);
		} catch (IOException e) {
			org.slf4j.LoggerFactory.getLogger("moment").debug("player sidecar flush failed: {}", e.toString());
		}
	}

	private static void writeSidecarAtomically(Path sidecar, byte[] bytes) throws IOException {
		Path tmp = sidecar.resolveSibling(sidecar.getFileName().toString() + ".writing");
		Files.write(tmp, bytes);
		Files.move(tmp, sidecar, StandardCopyOption.REPLACE_EXISTING);
	}

	private void append(Frame f) throws IOException {
		long t = f.t;
		if (hasWrittenFrame && t < lastWrittenT) {
			t = lastWrittenT;
		}
		if (frameCount == 0) {
			segStartT = t;
			prevT = t;
		} else if (t < prevT) {
			t = prevT;
		}
		payload.varint(t - prevT);
		payload.varint(f.data.length);
		payload.bytes(f.data, 0, f.data.length);
		prevT = t;
		lastWrittenT = t;
		hasWrittenFrame = true;
		frameCount++;
		if (payload.length() >= segmentSizeBytes
				|| (payload.length() >= SEGMENT_TIME_FLUSH_MIN_BYTES
						&& (System.nanoTime() - lastSegmentFlushNanos) >= SEGMENT_FLUSH_INTERVAL_NANOS)) {
			flushSegment();
		}
	}

	private void flushSegment() throws IOException {
		if (frameCount == 0) {
			return;
		}
		int uncompressedLen = payload.length();
		byte[] compBuf;
		int compLen;
		if (payloadAlg == MomentFormat.ALG_ZSTD) {
			long boundLong = Zstd.compressBound(uncompressedLen);
			if (boundLong <= 0 || boundLong > Integer.MAX_VALUE) {
				throw new IOException("zstd compressBound overflow: " + boundLong);
			}
			int bound = (int) boundLong;
			if (compressBuf.length < bound) {
				compressBuf = new byte[bound];
			}
			long result = Zstd.compressByteArray(compressBuf, 0, compressBuf.length, payload.array(), 0, uncompressedLen, MomentFormat.ZSTD_LEVEL);
			if (Zstd.isError(result)) {
				throw new IOException("zstd compression failed: " + Zstd.getErrorName(result));
			}
			compBuf = compressBuf;
			compLen = (int) result;
		} else {
			if (deflater == null) {
				deflater = new Deflater(4);
				deflateOut = new ByteArrayOutputStream(Math.max(1024, uncompressedLen / 2 + 64));
				deflateScratch = new byte[64 * 1024];
			} else {
				deflater.reset();
				deflateOut.reset();
			}
			deflater.setInput(payload.array(), 0, uncompressedLen);
			deflater.finish();
			while (!deflater.finished()) {
				int n = deflater.deflate(deflateScratch);
				deflateOut.write(deflateScratch, 0, n);
			}
			compBuf = deflateOut.toByteArray();
			compLen = compBuf.length;
		}

		crc.reset();
		crc.update(compBuf, 0, compLen);
		long segStartPos = channel.position();

		segHeaderWriter.reset();
		writeMagic(segHeaderWriter, MomentFormat.SEG_MAGIC);
		segHeaderWriter.u8(payloadAlg);
		segHeaderWriter.u32(segId);
		segHeaderWriter.u32((int) segStartT);
		segHeaderWriter.u32((int) prevT);
		segHeaderWriter.varint(frameCount);
		segHeaderWriter.varint(compLen);
		segHeaderWriter.u32((int) crc.getValue());
		writeAll(ByteBuffer.wrap(segHeaderWriter.array(), 0, segHeaderWriter.length()));
		writeAll(ByteBuffer.wrap(compBuf, 0, compLen));

		index.add(new IndexEntry(segId, segStartT, prevT, segStartPos, compLen));
		segId++;
		frameCount = 0;
		payload.reset();
		lastSegmentFlushNanos = System.nanoTime();
	}

	private void finalizeFile() throws IOException {
		flushSegment();
		List<MomentFormat.Bookmark> finalBookmarks = new ArrayList<>(bookmarks);
		sortIfNeeded(finalBookmarks, MomentFormat.Bookmark::tRelMs);
		sortIfNeeded(playerSamples, MomentFormat.PlayerSample::tRelMs);
		sortIfNeeded(clientEvents, MomentFormat.ClientEvent::tRelMs);
		writeTailSections(channel, index, playerSamples, clientEvents, finalBookmarks, payloadAlg, crc, bytesWritten);
		channel.force(true);
		deleteQuietly(bookmarkSidecar);
		deleteQuietly(plrSidecar);
	}

	public static void writeShadowClone(
			Path sourcePart,
			Snapshot snapshot,
			MomentFormat.HeaderInfo shadowHeader,
			List<MomentFormat.Bookmark> shadowBookmarks,
			Path outPartFile) throws IOException {
		writeShadowClone(sourcePart, snapshot, shadowHeader, shadowBookmarks, outPartFile, -1L);
	}

	/**
	 * Assembles a standalone clip/shadow .moment file from {@code sourcePart}.
	 *
	 * <p>When {@code shadowHeader.clipStartMs() > 0} on a verified MC 1.21.11 (protocol 774)
	 * stream, performs a low-memory 2-pass streaming pre-clip compaction that strips dead
	 * (unloaded/superseded) chunks, dead (spawned+destroyed) entities, superseded entity moves,
	 * transient pre-clip effects (sounds, particles, explosions, totem pops, animations), and
	 * non-visual packets while preserving 100% of the active world state at {@code clipStartMs},
	 * then re-packs segments at {@link MomentFormat#ZSTD_COMPACT_LEVEL}. Also trims pre-clip
	 * player samples (keeping an interpolation anchor) and transient pre-clip events.
	 *
	 * <p>For full-session saves ({@code clipStartMs <= 0}) or synthetic/non-774 streams,
	 * falls back to zero-recompression raw segment cloning.
	 */
	public static void writeShadowClone(
			Path sourcePart,
			Snapshot snapshot,
			MomentFormat.HeaderInfo shadowHeader,
			List<MomentFormat.Bookmark> shadowBookmarks,
			Path outPartFile,
			long maxRelMs) throws IOException {
		Path parent = outPartFile.toAbsolutePath().getParent();
		if (parent != null) {
			Files.createDirectories(parent);
		}
		byte[] json = MomentFormat.toPaddedJsonBytes(shadowHeader, MomentFormat.HEADER_JSON_MIN_SLOT_BYTES);
		if (json.length > 0xFFFF) {
			throw new IllegalArgumentException("header JSON exceeds 65535 bytes");
		}
		long newHeaderEnd = 8L + json.length;
		long offsetDelta = newHeaderEnd - snapshot.headerEndOffset();

		try (FileChannel src = FileChannel.open(sourcePart, StandardOpenOption.READ);
				FileChannel dst = FileChannel.open(outPartFile,
						StandardOpenOption.WRITE, StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING)) {
			ByteWriter head = new ByteWriter(8 + json.length);
			writeMagic(head, MomentFormat.HEADER_MAGIC);
			head.u32((MomentFormat.SPEC_VERSION << 16) | json.length);
			head.bytes(json, 0, json.length);
			writeChannelAll(dst, ByteBuffer.wrap(head.array(), 0, head.length()), null);

			CRC32C crc = new CRC32C();
			List<IndexEntry> adjusted = null;
			if (shadowHeader.protocol() == CaptureTeeHandler.PROTOCOL_1_21_11
					&& shadowHeader.clipStartMs() > 0L
					&& !snapshot.segments().isEmpty()) {
				long segSize = shadowHeader.segmentSizeBytes() > 0L
						? shadowHeader.segmentSizeBytes()
						: MomentFormat.DEFAULT_SEGMENT_SIZE;
				adjusted = compactShadowSegments(
						src, snapshot.segments(), snapshot.payloadAlg(), segSize,
						shadowHeader.clipStartMs(), dst, crc);
			}

			if (adjusted == null) {
				// Fast zero-recompression raw segment clone fallback.
				dst.position(newHeaderEnd);
				dst.truncate(newHeaderEnd);
				long copyPos = snapshot.headerEndOffset();
				long remaining = Math.max(0L, snapshot.dataEndOffset() - snapshot.headerEndOffset());
				ByteBuffer copyBuf = ByteBuffer.allocate(64 * 1024);
				while (remaining > 0) {
					copyBuf.clear();
					if (remaining < copyBuf.limit()) {
						copyBuf.limit((int) remaining);
					}
					int read = src.read(copyBuf, copyPos);
					if (read < 0) {
						throw new IOException("unexpected EOF while cloning shadow segments");
					}
					copyPos += read;
					remaining -= read;
					copyBuf.flip();
					writeChannelAll(dst, copyBuf, null);
				}
				adjusted = new ArrayList<>(snapshot.segments().size());
				for (IndexEntry e : snapshot.segments()) {
					adjusted.add(new IndexEntry(e.segId(), e.tStartMs(), e.tEndMs(), e.bodyOffset() + offsetDelta, e.compLen()));
				}
			}

			List<MomentFormat.PlayerSample> filteredSamples = filterSamplesForClip(
					snapshot.playerSamples(), shadowHeader.clipStartMs(), maxRelMs);
			List<MomentFormat.ClientEvent> filteredEvents = filterEventsForClip(
					snapshot.clientEvents(), shadowHeader.clipStartMs(), maxRelMs);
			List<MomentFormat.Bookmark> sortedBookmarks = isSorted(shadowBookmarks, MomentFormat.Bookmark::tRelMs)
					? shadowBookmarks
					: sortedCopy(shadowBookmarks, MomentFormat.Bookmark::tRelMs);
			writeTailSections(dst, adjusted, filteredSamples, filteredEvents, sortedBookmarks,
					snapshot.payloadAlg(), crc, null);
			dst.force(true);
		}
	}

	/**
	 * Re-encodes and compacts an existing finalized recording file into {@code outFile},
	 * applying pre-clip compaction (when {@code clipStartMs > 0} and protocol 774), capture-time
	 * packet filtering, PLR v4 encoding, and {@link MomentFormat#ZSTD_COMPACT_LEVEL} compression.
	 */
	public static void compactRecording(Path sourceFile, Path outFile) throws IOException {
		try (MomentReader reader = new MomentReader(sourceFile)) {
			MomentFormat.HeaderInfo hdr = reader.header();
			List<IndexEntry> srcSegments = new ArrayList<>(reader.segments().size());
			for (MomentReader.Segment s : reader.segments()) {
				srcSegments.add(new IndexEntry(s.segId(), s.tStartMs(), s.tEndMs(), s.bodyOffset(), s.compLen()));
			}
			Path parent = outFile.toAbsolutePath().getParent();
			if (parent != null) {
				Files.createDirectories(parent);
			}
			byte[] json = MomentFormat.toPaddedJsonBytes(hdr, MomentFormat.HEADER_JSON_MIN_SLOT_BYTES);
			try (FileChannel src = FileChannel.open(sourceFile, StandardOpenOption.READ);
					FileChannel dst = FileChannel.open(outFile,
							StandardOpenOption.WRITE, StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING)) {
				ByteWriter head = new ByteWriter(8 + json.length);
				writeMagic(head, MomentFormat.HEADER_MAGIC);
				head.u32((MomentFormat.SPEC_VERSION << 16) | json.length);
				head.bytes(json, 0, json.length);
				writeChannelAll(dst, ByteBuffer.wrap(head.array(), 0, head.length()), null);

				CRC32C crc = new CRC32C();
				long segSize = hdr.segmentSizeBytes() > 0L ? hdr.segmentSizeBytes() : MomentFormat.DEFAULT_SEGMENT_SIZE;
				List<IndexEntry> outSegments = null;
				if (hdr.protocol() == CaptureTeeHandler.PROTOCOL_1_21_11 && !srcSegments.isEmpty()) {
					outSegments = compactShadowSegments(
							src, srcSegments, MomentFormat.ALG_ZSTD, segSize,
							Math.max(0L, hdr.clipStartMs()), dst, crc);
				}
				if (outSegments == null) {
					outSegments = recompressSegmentsRaw(src, srcSegments, MomentFormat.ALG_ZSTD, segSize, dst, crc);
				}
				List<MomentFormat.PlayerSample> samples = filterSamplesForClip(
						reader.playerSamples(), hdr.clipStartMs(), hdr.clipEndMs());
				List<MomentFormat.ClientEvent> events = filterEventsForClip(
						reader.clientEvents(), hdr.clipStartMs(), hdr.clipEndMs());
				writeTailSections(dst, outSegments, samples, events, reader.bookmarks(),
						MomentFormat.ALG_ZSTD, crc, null);
				dst.force(true);
			}
		}
	}

	private static List<IndexEntry> recompressSegmentsRaw(
			FileChannel src,
			List<IndexEntry> srcSegments,
			byte payloadAlg,
			long segmentSizeBytes,
			FileChannel dst,
			CRC32C crc) throws IOException {
		List<IndexEntry> outIndex = new ArrayList<>();
		SegmentEmitter emitter = new SegmentEmitter(dst, payloadAlg, segmentSizeBytes, MomentFormat.ZSTD_COMPACT_LEVEL, crc, outIndex);
		for (IndexEntry seg : srcSegments) {
			DecodedSegment decoded = readSegmentRaw(src, seg);
			ByteReader p = new ByteReader(decoded.uncompressed);
			long t = decoded.tStartMs;
			for (long i = 0; i < decoded.frameCount; i++) {
				t += p.varint();
				int len = (int) p.varint();
				int off = p.position();
				emitter.emitSlice(t, decoded.uncompressed, off, len);
				p.position(off + len);
			}
		}
		emitter.flush();
		return outIndex;
	}

	// mc 1.21.11 (protocol 774) two-pass streaming pre-clip compactor

	private static final int CFG_FINISH_CONFIGURATION_S2C = 3;
	private static final int PLAY_BUNDLE = 0;
	private static final int PLAY_ADD_ENTITY = 1;
	private static final int PLAY_ANIMATE = 2;
	private static final int PLAY_BLOCK_DESTRUCTION = 5;
	private static final int PLAY_BLOCK_ENTITY_DATA = 6;
	private static final int PLAY_BLOCK_EVENT = 7;
	private static final int PLAY_BLOCK_UPDATE = 8;
	private static final int PLAY_CLEAR_TITLES = 14;
	private static final int PLAY_DAMAGE_EVENT = 25;
	private static final int PLAY_ENTITY_EVENT = 34;
	private static final int PLAY_ENTITY_POSITION_SYNC = 35;
	private static final int PLAY_EXPLODE = 36;
	private static final int PLAY_FORGET_LEVEL_CHUNK = 37;
	private static final int PLAY_HURT_ANIMATION = 41;
	private static final int PLAY_LEVEL_CHUNK_WITH_LIGHT = 44;
	private static final int PLAY_LEVEL_EVENT = 45;
	private static final int PLAY_LEVEL_PARTICLES = 46;
	private static final int PLAY_LIGHT_UPDATE = 47;
	private static final int PLAY_LOGIN = 48;
	private static final int PLAY_MOVE_ENTITY_POS = 51;
	private static final int PLAY_MOVE_ENTITY_POS_ROT = 52;
	private static final int PLAY_MOVE_MINECART_ALONG_TRACK = 53;
	private static final int PLAY_MOVE_ENTITY_ROT = 54;
	private static final int PLAY_REMOVE_ENTITIES = 75;
	private static final int PLAY_REMOVE_MOB_EFFECT = 76;
	private static final int PLAY_RESPAWN = 80;
	private static final int PLAY_ROTATE_HEAD = 81;
	private static final int PLAY_SECTION_BLOCKS_UPDATE = 82;
	private static final int PLAY_SET_ACTION_BAR_TEXT = 85;
	private static final int PLAY_SET_ENTITY_DATA = 97;
	private static final int PLAY_SET_ENTITY_LINK = 98;
	private static final int PLAY_SET_ENTITY_MOTION = 99;
	private static final int PLAY_SET_EQUIPMENT = 100;
	private static final int PLAY_SET_PASSENGERS = 105;
	private static final int PLAY_SET_SUBTITLE_TEXT = 110;
	private static final int PLAY_SET_TITLE_TEXT = 112;
	private static final int PLAY_SET_TITLES_ANIMATION = 113;
	private static final int PLAY_SOUND_ENTITY = 114;
	private static final int PLAY_SOUND = 115;
	private static final int PLAY_START_CONFIGURATION = 116;
	private static final int PLAY_STOP_SOUND = 117;
	private static final int PLAY_TAKE_ITEM_ENTITY = 122;
	private static final int PLAY_TELEPORT_ENTITY = 123;
	private static final int PLAY_UPDATE_ATTRIBUTES = 129;
	private static final int PLAY_UPDATE_MOB_EFFECT = 130;
	private static final int PLAY_WAYPOINT = 136;

	private static boolean isPreClipTransientPacket(int pid) {
		return switch (pid) {
			case PLAY_BLOCK_DESTRUCTION,
					PLAY_CLEAR_TITLES,
					PLAY_DAMAGE_EVENT,
					PLAY_EXPLODE,
					PLAY_HURT_ANIMATION,
					PLAY_LEVEL_EVENT,
					PLAY_LEVEL_PARTICLES,
					PLAY_SET_ACTION_BAR_TEXT,
					PLAY_SET_SUBTITLE_TEXT,
					PLAY_SET_TITLE_TEXT,
					PLAY_SET_TITLES_ANIMATION,
					PLAY_SOUND_ENTITY,
					PLAY_SOUND,
					PLAY_STOP_SOUND,
					PLAY_TAKE_ITEM_ENTITY,
					PLAY_SET_ENTITY_MOTION,
					PLAY_WAYPOINT -> true;
			default -> false;
		};
	}

	private static boolean isVarIntEntityStatePacket(int pid) {
		return switch (pid) {
			case PLAY_MOVE_MINECART_ALONG_TRACK,
					PLAY_TELEPORT_ENTITY,
					PLAY_SET_ENTITY_DATA,
					PLAY_SET_EQUIPMENT,
					PLAY_SET_PASSENGERS,
					PLAY_UPDATE_ATTRIBUTES,
					PLAY_UPDATE_MOB_EFFECT,
					PLAY_REMOVE_MOB_EFFECT -> true;
			default -> false;
		};
	}

	/**
	 * Streams segments in two passes (metadata scan -> BitSet -> re-packed segments) so peak
	 * memory stays bounded to a single uncompressed segment even for multi-hour recordings.
	 * Returns {@code null} if the source stream is not a valid MC 1.21.11 CONFIG->PLAY stream.
	 */
	private static List<IndexEntry> compactShadowSegments(
			FileChannel src,
			List<IndexEntry> srcSegments,
			byte payloadAlg,
			long segmentSizeBytes,
			long clipStartMs,
			FileChannel dst,
			CRC32C crc) throws IOException {
		BitSet dead = new BitSet();
		Map<Long, IntVec> chunkEpochs = new HashMap<>();
		Map<Integer, IntVec> entityEpochs = new HashMap<>();
		Map<Integer, IntVec> entityPosEpochs = new HashMap<>();
		Map<Integer, Integer> entityLastHeadYaw = new HashMap<>();

		boolean inPlay = false;
		boolean sawPlayStart = false;
		boolean sawLogin = false;
		int localPlayerEntityId = Integer.MIN_VALUE;
		String curDim = null;
		int globalIdx = 0;
		int[] cursor = new int[1];

		// Pass 1: identify dead frames with zero per-frame byte[] allocations.
		for (IndexEntry seg : srcSegments) {
			DecodedSegment decoded = readSegmentRaw(src, seg);
			byte[] uncomp = decoded.uncompressed;
			ByteReader p = new ByteReader(uncomp);
			long t = decoded.tStartMs;
			for (long f = 0; f < decoded.frameCount; f++, globalIdx++) {
				t += p.varint();
				int len = (int) p.varint();
				int off = p.position();
				int end = off + len;
				p.position(end);
				if (len <= 0) {
					continue;
				}
				int pid = readMcVarInt(uncomp, off, end, cursor);
				if (pid < 0) {
					continue;
				}
				int p2 = cursor[0];
				if (!inPlay) {
					if (pid == CFG_FINISH_CONFIGURATION_S2C) {
						inPlay = true;
						sawPlayStart = true;
					} else if (CaptureTeeHandler.isDroppableConfigPacket(pid)) {
						dead.set(globalIdx);
					}
					continue;
				}
				if (pid == PLAY_START_CONFIGURATION) {
					if (clipStartMs > 0L && t < clipStartMs) {
						wipeTrackedWorld(chunkEpochs, entityEpochs, entityPosEpochs, entityLastHeadYaw, dead);
					}
					inPlay = false;
					continue;
				}
				if (CaptureTeeHandler.isDroppablePlayPacket(pid)) {
					dead.set(globalIdx);
					continue;
				}
				if (pid == PLAY_LOGIN && !sawLogin) {
					if (p2 + 4 <= end) {
						localPlayerEntityId = readIntBE(uncomp, p2);
						curDim = parseLoginDimension(uncomp, p2, end);
						sawLogin = true;
					}
					continue;
				}
				if (clipStartMs <= 0L || t >= clipStartMs) {
					continue;
				}

				// Strictly pre-clip (t < clipStartMs) PLAY packets:
				if (pid == PLAY_RESPAWN) {
					String newDim = parseRespawnDimension(uncomp, p2, end);
					if (newDim != null && curDim != null && !newDim.equals(curDim)) {
						wipeTrackedWorld(chunkEpochs, entityEpochs, entityPosEpochs, entityLastHeadYaw, dead);
					}
					if (newDim != null) {
						curDim = newDim;
					}
					continue;
				}
				if (isPreClipTransientPacket(pid)) {
					dead.set(globalIdx);
					continue;
				}
				if (pid == PLAY_ANIMATE) {
					int eid = readMcVarInt(uncomp, p2, end, cursor);
					if (cursor[0] >= 0 && cursor[0] < end) {
						int animId = uncomp[cursor[0]] & 0xFF;
						if (animId != 2) { // Keep WAKE_UP (2); drop transient swings/crits.
							dead.set(globalIdx);
						} else if (!sawLogin || eid != localPlayerEntityId) {
							IntVec ep = entityEpochs.get(eid);
							if (ep != null) {
								ep.add(globalIdx);
							}
						}
					}
					continue;
				}
				if (pid == PLAY_ENTITY_EVENT) {
					if (p2 + 5 <= end) {
						int status = uncomp[p2 + 4] & 0xFF;
						// Preserve persistent op-level / debug-info statuses (22..28); drop transient visuals/totem/hurt.
						if (status < 22 || status > 28) {
							dead.set(globalIdx);
						}
					}
					continue;
				}

				// Chunk lifecycle tracking
				if (pid == PLAY_LEVEL_CHUNK_WITH_LIGHT) {
					if (p2 + 8 <= end) {
						long key = chunkKey(readIntBE(uncomp, p2), readIntBE(uncomp, p2 + 4));
						IntVec prev = chunkEpochs.get(key);
						if (prev != null) {
							prev.markAllDead(dead);
							prev.clear();
							prev.add(globalIdx);
						} else {
							chunkEpochs.put(key, IntVec.of(globalIdx));
						}
					}
					continue;
				}
				if (pid == PLAY_FORGET_LEVEL_CHUNK) {
					if (p2 + 8 <= end) {
						long packed = readLongBE(uncomp, p2);
						long key = chunkKey((int) packed, (int) (packed >>> 32));
						IntVec prev = chunkEpochs.remove(key);
						if (prev != null) {
							prev.markAllDead(dead);
						}
						dead.set(globalIdx);
					}
					continue;
				}
				if (pid == PLAY_LIGHT_UPDATE) {
					int cx = readMcVarInt(uncomp, p2, end, cursor);
					if (cursor[0] >= 0) {
						int cz = readMcVarInt(uncomp, cursor[0], end, cursor);
						if (cursor[0] >= 0) {
							IntVec ch = chunkEpochs.get(chunkKey(cx, cz));
							if (ch != null) {
								ch.add(globalIdx);
							}
						}
					}
					continue;
				}
				if (pid == PLAY_BLOCK_UPDATE || pid == PLAY_BLOCK_ENTITY_DATA || pid == PLAY_BLOCK_EVENT) {
					if (p2 + 8 <= end) {
						long packed = readLongBE(uncomp, p2);
						int bx = (int) (packed >> 38);
						int bz = (int) ((packed << 26) >> 38);
						IntVec ch = chunkEpochs.get(chunkKey(bx >> 4, bz >> 4));
						if (ch != null) {
							ch.add(globalIdx);
						}
					}
					continue;
				}
				if (pid == PLAY_SECTION_BLOCKS_UPDATE) {
					if (p2 + 8 <= end) {
						long packed = readLongBE(uncomp, p2);
						int sx = (int) (packed >> 42);
						int sz = (int) ((packed << 22) >> 42);
						IntVec ch = chunkEpochs.get(chunkKey(sx, sz));
						if (ch != null) {
							ch.add(globalIdx);
						}
					}
					continue;
				}

				// Entity lifecycle tracking
				if (pid == PLAY_ADD_ENTITY) {
					int eid = readMcVarInt(uncomp, p2, end, cursor);
					if (cursor[0] >= 0 && (!sawLogin || eid != localPlayerEntityId)) {
						entityEpochs.put(eid, IntVec.of(globalIdx));
						entityPosEpochs.remove(eid);
						entityLastHeadYaw.remove(eid);
					}
					continue;
				}
				if (pid == PLAY_REMOVE_ENTITIES) {
					int cnt = readMcVarInt(uncomp, p2, end, cursor);
					if (cursor[0] >= 0 && cnt >= 0 && cnt <= 100_000) {
						int pos = cursor[0];
						boolean ok = true;
						boolean allTracked = true;
						int[] eids = new int[cnt];
						for (int k = 0; k < cnt; k++) {
							int eid = readMcVarInt(uncomp, pos, end, cursor);
							if (cursor[0] < 0) {
								ok = false;
								break;
							}
							eids[k] = eid;
							pos = cursor[0];
						}
						if (ok) {
							for (int eid : eids) {
								if (!sawLogin || eid != localPlayerEntityId) {
									IntVec ep = entityEpochs.remove(eid);
									if (ep != null) {
										ep.markAllDead(dead);
										entityPosEpochs.remove(eid);
										entityLastHeadYaw.remove(eid);
									} else {
										allTracked = false;
									}
								} else {
									allTracked = false;
								}
							}
							if (allTracked) {
								dead.set(globalIdx);
							}
						}
					}
					continue;
				}
				if (pid == PLAY_ENTITY_POSITION_SYNC) {
					int eid = readMcVarInt(uncomp, p2, end, cursor);
					if (cursor[0] >= 0 && (!sawLogin || eid != localPlayerEntityId)) {
						IntVec ep = entityEpochs.get(eid);
						if (ep != null) {
							IntVec posEp = entityPosEpochs.get(eid);
							if (posEp != null) {
								posEp.markAllDead(dead);
								posEp.clear();
								posEp.add(globalIdx);
							} else {
								entityPosEpochs.put(eid, IntVec.of(globalIdx));
							}
							ep.add(globalIdx);
						}
					}
					continue;
				}
				if (pid == PLAY_MOVE_ENTITY_POS || pid == PLAY_MOVE_ENTITY_POS_ROT || pid == PLAY_MOVE_ENTITY_ROT) {
					int eid = readMcVarInt(uncomp, p2, end, cursor);
					if (cursor[0] >= 0 && (!sawLogin || eid != localPlayerEntityId)) {
						IntVec ep = entityEpochs.get(eid);
						if (ep != null) {
							entityPosEpochs.computeIfAbsent(eid, k -> new IntVec()).add(globalIdx);
							ep.add(globalIdx);
						}
					}
					continue;
				}
				if (pid == PLAY_ROTATE_HEAD) {
					int eid = readMcVarInt(uncomp, p2, end, cursor);
					if (cursor[0] >= 0 && (!sawLogin || eid != localPlayerEntityId)) {
						IntVec ep = entityEpochs.get(eid);
						if (ep != null) {
							Integer prevHead = entityLastHeadYaw.put(eid, globalIdx);
							if (prevHead != null) {
								dead.set(prevHead);
							}
							ep.add(globalIdx);
						}
					}
					continue;
				}
				if (isVarIntEntityStatePacket(pid)) {
					int eid = readMcVarInt(uncomp, p2, end, cursor);
					if (cursor[0] >= 0 && (!sawLogin || eid != localPlayerEntityId)) {
						IntVec ep = entityEpochs.get(eid);
						if (ep != null) {
							ep.add(globalIdx);
						}
					}
					continue;
				}
				if (pid == PLAY_SET_ENTITY_LINK && p2 + 4 <= end) {
					int eid = readIntBE(uncomp, p2);
					if (!sawLogin || eid != localPlayerEntityId) {
						IntVec ep = entityEpochs.get(eid);
						if (ep != null) {
							ep.add(globalIdx);
						}
					}
				}
			}
		}

		if (!sawPlayStart || !sawLogin) {
			return null;
		}

		// Free Pass-1 tracking maps before Pass 2.
		chunkEpochs.clear();
		entityEpochs.clear();
		entityPosEpochs.clear();
		entityLastHeadYaw.clear();

		// Pass 2: stream surviving frames with clean BUNDLE_DELIMITER pairing into compacted segments.
		List<IndexEntry> outIndex = new ArrayList<>();
		SegmentEmitter emitter = new SegmentEmitter(dst, payloadAlg, segmentSizeBytes, MomentFormat.ZSTD_COMPACT_LEVEL, crc, outIndex);
		inPlay = false;
		boolean inBundle = false;
		Frame bundleStart = null;
		List<Frame> bundleBuf = new ArrayList<>(8);
		globalIdx = 0;

		for (IndexEntry seg : srcSegments) {
			DecodedSegment decoded = readSegmentRaw(src, seg);
			byte[] uncomp = decoded.uncompressed;
			ByteReader p = new ByteReader(uncomp);
			long t = decoded.tStartMs;
			for (long f = 0; f < decoded.frameCount; f++, globalIdx++) {
				t += p.varint();
				int len = (int) p.varint();
				int off = p.position();
				int end = off + len;
				p.position(end);
				if (dead.get(globalIdx)) {
					continue;
				}
				if (len > 0) {
					int pid = readMcVarInt(uncomp, off, end, cursor);
					if (!inPlay) {
						emitter.emitSlice(t, uncomp, off, len);
						if (pid == CFG_FINISH_CONFIGURATION_S2C) {
							inPlay = true;
						}
						continue;
					}
					if (pid == PLAY_START_CONFIGURATION) {
						if (inBundle) {
							for (Frame bf : bundleBuf) {
								emitter.emitSlice(bf.t, bf.data, 0, bf.data.length);
							}
							bundleBuf.clear();
							inBundle = false;
							bundleStart = null;
						}
						emitter.emitSlice(t, uncomp, off, len);
						inPlay = false;
						continue;
					}
					if (pid == PLAY_BUNDLE) {
						if (!inBundle) {
							inBundle = true;
							bundleStart = new Frame(t, Arrays.copyOfRange(uncomp, off, end));
							bundleBuf.clear();
						} else {
							if (bundleBuf.size() >= 2) {
								emitter.emitSlice(bundleStart.t, bundleStart.data, 0, bundleStart.data.length);
								for (Frame bf : bundleBuf) {
									emitter.emitSlice(bf.t, bf.data, 0, bf.data.length);
								}
								emitter.emitSlice(t, uncomp, off, len);
							} else if (bundleBuf.size() == 1) {
								Frame only = bundleBuf.get(0);
								emitter.emitSlice(only.t, only.data, 0, only.data.length);
							}
							bundleBuf.clear();
							inBundle = false;
							bundleStart = null;
						}
						continue;
					}
					if (inBundle) {
						bundleBuf.add(new Frame(t, Arrays.copyOfRange(uncomp, off, end)));
						continue;
					}
				}
				emitter.emitSlice(t, uncomp, off, len);
			}
		}
		if (inBundle) {
			for (Frame bf : bundleBuf) {
				emitter.emitSlice(bf.t, bf.data, 0, bf.data.length);
			}
			bundleBuf.clear();
		}
		emitter.flush();
		return outIndex;
	}

	private static void wipeTrackedWorld(
			Map<Long, IntVec> chunkEpochs,
			Map<Integer, IntVec> entityEpochs,
			Map<Integer, IntVec> entityPosEpochs,
			Map<Integer, Integer> entityLastHeadYaw,
			BitSet dead) {
		for (IntVec v : chunkEpochs.values()) {
			v.markAllDead(dead);
		}
		chunkEpochs.clear();
		for (IntVec v : entityEpochs.values()) {
			v.markAllDead(dead);
		}
		entityEpochs.clear();
		entityPosEpochs.clear();
		entityLastHeadYaw.clear();
	}

	private record DecodedSegment(long tStartMs, long frameCount, byte[] uncompressed) {
	}

	private static DecodedSegment readSegmentRaw(FileChannel src, IndexEntry seg) throws IOException {
		long fileLen = src.size();
		int headLen = (int) Math.min(30, fileLen - seg.bodyOffset());
		if (headLen < 22) {
			throw new IOException("truncated segment header at " + seg.bodyOffset());
		}
		byte[] head = new byte[headLen];
		readChannelFully(src, head, seg.bodyOffset());
		ByteReader r = new ByteReader(head);
		if (r.u8() != 'S' || r.u8() != 'E' || r.u8() != 'G') {
			throw new IOException("bad segment magic at " + seg.bodyOffset());
		}
		byte alg = (byte) r.u8();
		int segId = r.u32();
		long tStart = r.u32() & 0xFFFFFFFFL;
		/* tEnd */ r.u32();
		long frameCount = r.varint();
		long compLen = r.varint();
		/* crc */ r.u32();
		long payloadStart = seg.bodyOffset() + r.position();
		if (compLen < 0 || compLen > Integer.MAX_VALUE || payloadStart + compLen > fileLen) {
			throw new IOException("invalid segment " + segId + " length " + compLen);
		}
		byte[] compressed = new byte[(int) compLen];
		readChannelFully(src, compressed, payloadStart);
		byte[] uncompressed = MomentFormat.decompressPayload(alg, compressed, "compact segment " + segId);
		return new DecodedSegment(tStart, frameCount, uncompressed);
	}

	private static void readChannelFully(FileChannel ch, byte[] dst, long pos) throws IOException {
		ByteBuffer buf = ByteBuffer.wrap(dst);
		long p = pos;
		while (buf.hasRemaining()) {
			int n = ch.read(buf, p);
			if (n < 0) {
				throw new IOException("unexpected EOF at " + p);
			}
			p += n;
		}
	}

	private static final class SegmentEmitter {
		private final FileChannel dst;
		private final byte payloadAlg;
		private final long segmentSizeBytes;
		private final int zstdLevel;
		private final CRC32C crc;
		private final List<IndexEntry> outIndex;
		private final ByteWriter payload = new ByteWriter(1024 * 1024);
		private final ByteWriter segHeader = new ByteWriter(64);
		private byte[] compressBuf = new byte[0];
		private long prevT;
		private long lastWrittenT;
		private boolean hasWrittenFrame;
		private int frameCount;
		private int segId;
		private long segStartT;

		SegmentEmitter(FileChannel dst, byte payloadAlg, long segmentSizeBytes, int zstdLevel,
				CRC32C crc, List<IndexEntry> outIndex) {
			this.dst = dst;
			this.payloadAlg = payloadAlg;
			this.segmentSizeBytes = Math.max(1024L, segmentSizeBytes);
			this.zstdLevel = zstdLevel;
			this.crc = crc;
			this.outIndex = outIndex;
		}

		void emitSlice(long t, byte[] data, int off, int len) throws IOException {
			if (hasWrittenFrame && t < lastWrittenT) {
				t = lastWrittenT;
			}
			if (frameCount == 0) {
				segStartT = t;
				prevT = t;
			} else if (t < prevT) {
				t = prevT;
			}
			payload.varint(t - prevT);
			payload.varint(len);
			payload.bytes(data, off, len);
			prevT = t;
			lastWrittenT = t;
			hasWrittenFrame = true;
			frameCount++;
			if (payload.length() >= segmentSizeBytes) {
				flush();
			}
		}

		void flush() throws IOException {
			if (frameCount == 0) {
				return;
			}
			int uncompressedLen = payload.length();
			byte[] compBuf;
			int compLen;
			if (payloadAlg == MomentFormat.ALG_ZSTD) {
				long boundLong = Zstd.compressBound(uncompressedLen);
				if (boundLong <= 0 || boundLong > Integer.MAX_VALUE) {
					throw new IOException("zstd compressBound overflow: " + boundLong);
				}
				int bound = (int) boundLong;
				if (compressBuf.length < bound) {
					compressBuf = new byte[bound];
				}
				long res = Zstd.compressByteArray(compressBuf, 0, compressBuf.length,
						payload.array(), 0, uncompressedLen, zstdLevel);
				if (Zstd.isError(res)) {
					throw new IOException("zstd compression failed: " + Zstd.getErrorName(res));
				}
				compBuf = compressBuf;
				compLen = (int) res;
			} else {
				Deflater def = new Deflater(6);
				try {
					def.setInput(payload.array(), 0, uncompressedLen);
					def.finish();
					ByteArrayOutputStream out = new ByteArrayOutputStream(Math.max(1024, uncompressedLen / 2));
					byte[] scratch = new byte[64 * 1024];
					while (!def.finished()) {
						int n = def.deflate(scratch);
						out.write(scratch, 0, n);
					}
					compBuf = out.toByteArray();
					compLen = compBuf.length;
				} finally {
					def.end();
				}
			}
			crc.reset();
			crc.update(compBuf, 0, compLen);
			long segStartPos = dst.position();
			segHeader.reset();
			writeMagic(segHeader, MomentFormat.SEG_MAGIC);
			segHeader.u8(payloadAlg);
			segHeader.u32(segId);
			segHeader.u32((int) segStartT);
			segHeader.u32((int) prevT);
			segHeader.varint(frameCount);
			segHeader.varint(compLen);
			segHeader.u32((int) crc.getValue());
			writeChannelAll(dst, ByteBuffer.wrap(segHeader.array(), 0, segHeader.length()), null);
			writeChannelAll(dst, ByteBuffer.wrap(compBuf, 0, compLen), null);

			outIndex.add(new IndexEntry(segId, segStartT, prevT, segStartPos, compLen));
			segId++;
			frameCount = 0;
			payload.reset();
		}
	}

	private static final class IntVec {
		private int[] data = new int[4];
		private int size;

		static IntVec of(int first) {
			IntVec v = new IntVec();
			v.add(first);
			return v;
		}

		void add(int val) {
			if (size == data.length) {
				data = Arrays.copyOf(data, data.length * 2);
			}
			data[size++] = val;
		}

		void clear() {
			size = 0;
		}

		void markAllDead(BitSet dead) {
			for (int i = 0; i < size; i++) {
				dead.set(data[i]);
			}
		}
	}

	private static long chunkKey(int cx, int cz) {
		return (cx & 0xFFFFFFFFL) | ((cz & 0xFFFFFFFFL) << 32);
	}

	private static int readIntBE(byte[] a, int off) {
		return ((a[off] & 0xFF) << 24)
				| ((a[off + 1] & 0xFF) << 16)
				| ((a[off + 2] & 0xFF) << 8)
				| (a[off + 3] & 0xFF);
	}

	private static long readLongBE(byte[] a, int off) {
		return ((long) readIntBE(a, off) << 32) | (readIntBE(a, off + 4) & 0xFFFFFFFFL);
	}

	private static int readMcVarInt(byte[] a, int off, int end, int[] nextPosOut) {
		int result = 0;
		int shift = 0;
		int pos = off;
		while (pos < end && shift < 35) {
			byte b = a[pos++];
			result |= (b & 0x7F) << shift;
			if ((b & 0x80) == 0) {
				nextPosOut[0] = pos;
				return result;
			}
			shift += 7;
		}
		nextPosOut[0] = -1;
		return -1;
	}

	private static String readMcString(byte[] a, int off, int end, int[] nextPosOut) {
		int len = readMcVarInt(a, off, end, nextPosOut);
		if (nextPosOut[0] < 0 || len < 0 || nextPosOut[0] + len > end) {
			nextPosOut[0] = -1;
			return null;
		}
		int start = nextPosOut[0];
		nextPosOut[0] = start + len;
		return new String(a, start, len, StandardCharsets.UTF_8);
	}

	private static String parseLoginDimension(byte[] a, int off, int end) {
		int pos = off + 5; // int entityId + boolean hardcore
		if (pos >= end) {
			return null;
		}
		int[] next = new int[1];
		int dimCount = readMcVarInt(a, pos, end, next);
		if (next[0] < 0 || dimCount < 0 || dimCount > 1000) {
			return null;
		}
		pos = next[0];
		for (int i = 0; i < dimCount; i++) {
			if (readMcString(a, pos, end, next) == null) {
				return null;
			}
			pos = next[0];
		}
		for (int i = 0; i < 3; i++) {
			readMcVarInt(a, pos, end, next); // maxPlayers, viewDistance, simulationDistance
			if (next[0] < 0) {
				return null;
			}
			pos = next[0];
		}
		pos += 3; // reducedDebugInfo, showDeathScreen, doLimitedCrafting
		if (pos >= end) {
			return null;
		}
		return parseRespawnDimension(a, pos, end);
	}

	private static String parseRespawnDimension(byte[] a, int off, int end) {
		int[] next = new int[1];
		readMcVarInt(a, off, end, next); // RegistryEntry<DimensionType> id+1 (0=inline unsupported)
		if (next[0] < 0) {
			return null;
		}
		return readMcString(a, next[0], end, next);
	}

	private static List<MomentFormat.PlayerSample> filterSamplesForClip(
			List<MomentFormat.PlayerSample> all, long clipStartMs, long maxRelMs) {
		List<MomentFormat.PlayerSample> bounded = filterUpTo(all, maxRelMs, MomentFormat.PlayerSample::tRelMs);
		if (clipStartMs <= 0L || bounded.size() <= 2) {
			return bounded;
		}
		long keepFromMs = Math.max(0L, clipStartMs - 1_000L);
		if (bounded.get(0).tRelMs() >= keepFromMs) {
			return bounded;
		}
		MomentFormat.PlayerSample anchor = null;
		List<MomentFormat.PlayerSample> out = new ArrayList<>();
		for (MomentFormat.PlayerSample s : bounded) {
			if (s.tRelMs() < keepFromMs) {
				anchor = s;
			} else {
				if (anchor != null) {
					out.add(anchor);
					anchor = null;
				}
				out.add(s);
			}
		}
		if (anchor != null) {
			out.add(anchor);
		}
		return out;
	}

	private static List<MomentFormat.ClientEvent> filterEventsForClip(
			List<MomentFormat.ClientEvent> all, long clipStartMs, long maxRelMs) {
		List<MomentFormat.ClientEvent> bounded = filterUpTo(all, maxRelMs, MomentFormat.ClientEvent::tRelMs);
		if (clipStartMs <= 0L || bounded.isEmpty()) {
			return bounded;
		}
		List<MomentFormat.ClientEvent> out = new ArrayList<>(bounded.size());
		for (MomentFormat.ClientEvent e : bounded) {
			if (e.tRelMs() >= clipStartMs || !isTransientPreClipEvent(e.type())) {
				out.add(e);
			}
		}
		return out;
	}

	private static boolean isTransientPreClipEvent(int eventType) {
		// Keep EVT_SLOT_CLICK (and screen open/close) before clipStartMs because vanilla servers omit
		// redundant S2C SetSlot packets when client slot-click prediction matches; dropping them would
		// desync pre-clip inventory/hotbar state.
		return eventType == MomentFormat.EVT_SOUND
				|| eventType == MomentFormat.EVT_HAND_SWING
				|| eventType == MomentFormat.EVT_CURSOR_MOVE
				|| eventType == MomentFormat.EVT_CHAT_DRAFT;
	}

	static <T> boolean isSorted(List<T> list, ToLongFunction<T> keyExtractor) {
		int size = list.size();
		if (size <= 1) {
			return true;
		}
		long prev = keyExtractor.applyAsLong(list.get(0));
		for (int i = 1; i < size; i++) {
			long cur = keyExtractor.applyAsLong(list.get(i));
			if (cur < prev) {
				return false;
			}
			prev = cur;
		}
		return true;
	}

	static <T> void sortIfNeeded(List<T> list, ToLongFunction<T> keyExtractor) {
		if (!isSorted(list, keyExtractor)) {
			list.sort(Comparator.comparingLong(keyExtractor));
		}
	}

	private static <T> List<T> sortedCopy(List<T> list, ToLongFunction<T> keyExtractor) {
		List<T> copy = new ArrayList<>(list);
		copy.sort(Comparator.comparingLong(keyExtractor));
		return copy;
	}

	private static <T> List<T> filterUpTo(List<T> all, long maxRelMs, ToLongFunction<T> timeFn) {
		if (all.isEmpty()) {
			return List.of();
		}
		boolean sorted = isSorted(all, timeFn);
		if (maxRelMs < 0L || (sorted && timeFn.applyAsLong(all.get(all.size() - 1)) <= maxRelMs)) {
			return sorted ? all : sortedCopy(all, timeFn);
		}
		List<T> out = new ArrayList<>(all.size());
		for (T item : all) {
			if (timeFn.applyAsLong(item) <= maxRelMs) {
				out.add(item);
			}
		}
		sortIfNeeded(out, timeFn);
		return out;
	}

	private static void writeTailSections(
			FileChannel out,
			List<IndexEntry> index,
			List<MomentFormat.PlayerSample> playerSamples,
			List<MomentFormat.ClientEvent> clientEvents,
			List<MomentFormat.Bookmark> bookmarks,
			byte payloadAlg,
			CRC32C crc,
			AtomicLong bytesCounter) throws IOException {
		if (!playerSamples.isEmpty() || !clientEvents.isEmpty()) {
			byte[] plrBody = MomentFormat.encodePlayerData(playerSamples, clientEvents, payloadAlg);
			writeAdditiveSection(out, MomentFormat.MAGIC_PLR, plrBody, crc, bytesCounter);
		}
		if (!bookmarks.isEmpty()) {
			byte[] mrkBody = MomentFormat.encodeBookmarks(bookmarks);
			writeAdditiveSection(out, MomentFormat.MRK_MAGIC, mrkBody, crc, bytesCounter);
		}

		long indexOffset = out.position();
		ByteWriter idx = new ByteWriter(32 + index.size() * 32);
		writeMagic(idx, MomentFormat.IDX_MAGIC);
		idx.varint(index.size());
		for (IndexEntry e : index) {
			idx.u32(e.segId());
			idx.u32((int) e.tStartMs());
			idx.u32((int) e.tEndMs());
			idx.u64(e.bodyOffset());
			idx.varint(e.compLen());
		}
		int idxLen = idx.length();
		crc.reset();
		crc.update(idx.array(), 0, idxLen);
		writeMagic(idx, MomentFormat.FTR_MAGIC);
		idx.u64(indexOffset);
		idx.u32((int) crc.getValue());

		writeChannelAll(out, ByteBuffer.wrap(idx.array(), 0, idx.length()), bytesCounter);
	}

	private static void writeAdditiveSection(
			FileChannel out,
			byte[] magic,
			byte[] body,
			CRC32C crc,
			AtomicLong bytesCounter) throws IOException {
		crc.reset();
		crc.update(body);
		ByteWriter sec = new ByteWriter(11 + body.length);
		writeMagic(sec, magic);
		sec.u32(body.length);
		sec.bytes(body, 0, body.length);
		sec.u32((int) crc.getValue());
		writeChannelAll(out, ByteBuffer.wrap(sec.array(), 0, sec.length()), bytesCounter);
	}

	private void writeAll(ByteBuffer buf) throws IOException {
		writeChannelAll(channel, buf, bytesWritten);
	}

	private static void writeChannelAll(FileChannel ch, ByteBuffer buf, AtomicLong counter) throws IOException {
		while (buf.hasRemaining()) {
			int n = ch.write(buf);
			if (counter != null && n > 0) {
				counter.addAndGet(n);
			}
		}
	}

	private static void writeMagic(ByteWriter w, byte[] magic) {
		w.bytes(magic, 0, magic.length);
	}

	private static void deleteQuietly(Path path) {
		if (path == null) {
			return;
		}
		try {
			Files.deleteIfExists(path);
		} catch (IOException e) {
			org.slf4j.LoggerFactory.getLogger("moment").debug("could not delete {}: {}", path.getFileName(), e.toString());
		}
	}
}
