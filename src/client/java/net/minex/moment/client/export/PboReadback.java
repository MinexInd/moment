package net.minex.moment.client.export;

//? if >=26.3 {
/*import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.commands.CommandEncoder;
import com.mojang.renderpearl.api.commands.GpuFence;
import com.mojang.renderpearl.api.device.GpuDevice;
import com.mojang.renderpearl.api.textures.GpuTexture;*/
//? } else {
import com.mojang.blaze3d.buffers.GpuBuffer;
//? if >=26.2 {
/*import com.mojang.blaze3d.buffers.GpuBufferSlice;*/
//? }
import com.mojang.blaze3d.buffers.GpuFence;
import com.mojang.blaze3d.systems.CommandEncoder;
import com.mojang.blaze3d.systems.GpuDevice;
import com.mojang.blaze3d.textures.GpuTexture;
//? }
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.ByteBuffer;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.function.Consumer;

/**
 * 3-slot asynchronous GPU-to-CPU pixel readback ring using Blaze3D GpuBuffers and GpuFences.
 * Reads raw bottom-up RGBA8 directly from the main framebuffer's color attachment so FFmpeg
 * performs the vertical flip on its filter thread with zero CPU pixel-loop overhead.
 */
public final class PboReadback implements AutoCloseable {
	private static final Logger LOGGER = LoggerFactory.getLogger("moment");
	private static final int SLOT_COUNT = 3;
	private static final int MAX_BUFFER_POOL_SIZE = 10;
	private static final long POOL_MEMORY_BUDGET_BYTES = 96L * 1024L * 1024L;
	private static final long FENCE_TIMEOUT_NS = 5_000_000_000L;
	private static final Runnable NOOP = () -> {
	};

	private static final class Slot {
		GpuBuffer buffer;
		GpuFence fence;
		boolean inFlight;
	}

	private final Slot[] slots = new Slot[SLOT_COUNT];
	private ArrayBlockingQueue<byte[]> bytePool = new ArrayBlockingQueue<>(MAX_BUFFER_POOL_SIZE);
	private int cursor;
	private int width;
	private int height;
	private int frameBytes;
	private boolean closed;

	public PboReadback() {
		for (int i = 0; i < SLOT_COUNT; i++) {
			slots[i] = new Slot();
		}
	}

	public int width() {
		return width;
	}

	public int height() {
		return height;
	}

	public int frameBytes() {
		return frameBytes;
	}

	/**
	 * Schedules async readback of {@code framebuffer} into the next ring slot.
	 * If that slot already holds an earlier frame, its fence is awaited, mapped,
	 * copied into a pooled byte array, and passed to {@code frameSink}.
	 */
	public void capture(RenderTarget framebuffer, Consumer<byte[]> frameSink) {
		if (closed || framebuffer == null) {
			return;
		}
		GpuTexture color = framebuffer.getColorTexture();
		if (color == null || color.isClosed()) {
			throw new IllegalStateException("Framebuffer has no active color attachment");
		}
		int w = color.getWidth(0);
		int h = color.getHeight(0);
		//? if >=26.2 {
		/*int bpp = color.getFormat().blockSize();*/
		//? } else {
		int bpp = color.getFormat().pixelSize();
		//? }
		if (w <= 0 || h <= 0 || bpp != 4) {
			throw new IllegalStateException("Unsupported framebuffer format: " + w + "x" + h + " bpp=" + bpp);
		}
		if (w != width || h != height) {
			if (width != 0) {
				throw new IllegalStateException("Framebuffer size changed mid-render ("
						+ width + "x" + height + " -> " + w + "x" + h + ")");
			}
			allocateRing(w, h, bpp);
		}

		CommandEncoder encoder = RenderSystem.getDevice().createCommandEncoder();
		Slot slot = slots[cursor];
		if (slot.inFlight) {
			finishSlot(encoder, slot, frameSink);
		}

		//? if >=26.4 {
		/*encoder.copyTextureToBuffer(color, slot.buffer, 0L, 0);*/
		//? } else if >=1.21.11 {
		encoder.copyTextureToBuffer(color, slot.buffer, 0L, NOOP, 0);
		//? } else {
		/*encoder.copyTextureToBuffer(color, slot.buffer, 0, NOOP, 0);*/
		//? }
		slot.fence = encoder.createFence();
		slot.inFlight = true;
		cursor = (cursor + 1) % SLOT_COUNT;
	}

	/** Flushes all remaining in-flight PBO slots in submission order. */
	public void drain(Consumer<byte[]> frameSink) {
		if (closed || width <= 0) {
			return;
		}
		CommandEncoder encoder = RenderSystem.getDevice().createCommandEncoder();
		for (int i = 0; i < SLOT_COUNT; i++) {
			Slot slot = slots[(cursor + i) % SLOT_COUNT];
			if (slot.inFlight) {
				finishSlot(encoder, slot, frameSink);
			}
		}
	}

	public byte[] borrowBuffer() {
		byte[] buf = bytePool.poll();
		return buf != null && buf.length == frameBytes ? buf : new byte[frameBytes];
	}

	public void recycleBuffer(byte[] buf) {
		if (!closed && buf != null && buf.length == frameBytes) {
			bytePool.offer(buf);
		}
	}

	private void allocateRing(int w, int h, int bpp) {
		this.width = w;
		this.height = h;
		this.frameBytes = w * h * bpp;
		GpuDevice device = RenderSystem.getDevice();
		int usage = GpuBuffer.USAGE_MAP_READ | GpuBuffer.USAGE_COPY_DST;
		for (int i = 0; i < SLOT_COUNT; i++) {
			final int slotIndex = i;
			slots[i].buffer = device.createBuffer(() -> "moment-pbo-" + slotIndex, usage, frameBytes);
			slots[i].inFlight = false;
			slots[i].fence = null;
		}
		int poolCap = Math.max(4, Math.min(MAX_BUFFER_POOL_SIZE, (int) (POOL_MEMORY_BUDGET_BYTES / Math.max(1, frameBytes))));
		this.bytePool = new ArrayBlockingQueue<>(poolCap);
		for (int i = 0; i < Math.min(4, poolCap); i++) {
			bytePool.offer(new byte[frameBytes]);
		}
		LOGGER.debug("allocated {}x{} PBO readback ring ({} bytes/frame)", w, h, frameBytes);
	}

	private void finishSlot(CommandEncoder encoder, Slot slot, Consumer<byte[]> frameSink) {
		try {
			if (slot.fence != null) {
				boolean signalled = slot.fence.awaitCompletion(FENCE_TIMEOUT_NS);
				if (!signalled) {
					LOGGER.warn("GPU readback fence timed out after 5s; mapping anyway");
				}
			}
			//? if >=26.2 {
			/*try (GpuBufferSlice.MappedView view = slot.buffer.map(true, false)) {*/
			//? } else {
			try (GpuBuffer.MappedView view = encoder.mapBuffer(slot.buffer, true, false)) {
			//? }
				ByteBuffer data = view.data();
				byte[] out = borrowBuffer();
				int len = Math.min(out.length, data.remaining());
				data.get(out, 0, len);
				frameSink.accept(out);
			}
		} finally {
			if (slot.fence != null) {
				try {
					slot.fence.close();
				} catch (Exception ignored) {
					// fence close cleanup
				}
				slot.fence = null;
			}
			slot.inFlight = false;
		}
	}

	@Override
	public void close() {
		if (closed) {
			return;
		}
		closed = true;
		for (Slot slot : slots) {
			if (slot.fence != null) {
				try {
					slot.fence.close();
				} catch (Exception ignored) {
					// best-effort cleanup
				}
				slot.fence = null;
			}
			if (slot.buffer != null && !slot.buffer.isClosed()) {
				try {
					slot.buffer.close();
				} catch (Exception ignored) {
					// best-effort cleanup
				}
				slot.buffer = null;
			}
			slot.inFlight = false;
		}
		bytePool.clear();
	}
}
