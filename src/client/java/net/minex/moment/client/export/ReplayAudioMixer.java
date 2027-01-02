package net.minex.moment.client.export;

import org.lwjgl.stb.STBVorbis;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;
import org.lwjgl.system.libc.LibCStdlib;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.IntBuffer;
import java.nio.ShortBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.Sound;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.sounds.SoundManager;
import net.minecraft.client.sounds.WeighedSoundEvents;
import net.minex.moment.client.compat.VersionCompat;
//? if >=1.21.11 {
import net.minecraft.resources.Identifier;
//? } else {
/*import net.minecraft.resources.ResourceLocation;*/
//? }
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.world.phys.Vec3;

/**
 * Deterministic 48 kHz stereo offline game-audio mixer for exports.
 * Decodes Minecraft Ogg Vorbis sound assets via LWJGL {@link STBVorbis}, applies
 * 3D distance attenuation, stereo panning relative to the active camera, and
 * pitch/speed resampling, then writes a standard 16-bit PCM WAV file for muxing.
 */
public final class ReplayAudioMixer {
	private static final Logger LOGGER = LoggerFactory.getLogger("moment");
	public static final int SAMPLE_RATE = 48_000;
	public static final int CHANNELS = 2;
	private static final int PCM_CACHE_CAPACITY = 64;
	private static final int MAX_OUTPUT_FRAMES = SAMPLE_RATE * 60 * 30; // 30-min safety cap (~550 MB)
	private static final double DUPLICATE_WINDOW_MS = 15.0;
	private static final double DUPLICATE_DIST_SQ = 1.5 * 1.5;
	private static final double CONCURRENCY_WINDOW_MS = 20.0;
	private static final int RECENT_LIMIT = 48;

	private record RecentSound(String soundKey, double timeMs, double x, double y, double z) {
	}

	public record DecodedPcm(float[] samples, int channels, int sampleRate) {
		public static final DecodedPcm EMPTY = new DecodedPcm(new float[0], 1, SAMPLE_RATE);

		public int frameCount() {
			return channels <= 0 ? 0 : samples.length / channels;
		}
	}

	//? if >=1.21.11 {
	private final Map<Identifier, DecodedPcm> pcmCache = new LinkedHashMap<>(64, 0.75f, true) {
	//? } else {
	/*private final Map<ResourceLocation, DecodedPcm> pcmCache = new LinkedHashMap<>(64, 0.75f, true) {*/
	//? }
		@Override
		//? if >=1.21.11 {
		protected boolean removeEldestEntry(Map.Entry<Identifier, DecodedPcm> eldest) {
		//? } else {
		/*protected boolean removeEldestEntry(Map.Entry<ResourceLocation, DecodedPcm> eldest) {*/
		//? }
			return size() > PCM_CACHE_CAPACITY;
		}
	};
	private final Deque<RecentSound> recentSounds = new ArrayDeque<>(RECENT_LIMIT);
	private long activeBucket = Long.MIN_VALUE;
	private int bucketCount;

	private float[] mixBuffer = new float[SAMPLE_RATE * CHANNELS * 2];
	private int totalMixedFrames;
	private int soundCount;

	public synchronized void onSoundPlayed(
			Minecraft client,
			SoundInstance instance,
			double outTimeMs,
			float segmentSpeed,
			float gameAudioVolume
	) {
		if (client == null || instance == null || gameAudioVolume <= 0.01f) {
			return;
		}
		try {
			//? if >=26.4 {
			/*if (!instance.resolveAndSelectSound(client.getSoundManager())) {
				return;
			}
			Sound sound = instance.getSound();
			if (sound == null) {
				return;
			}*/
			//? } else if >=26.3 {
			/*WeighedSoundEvents soundSet = instance.getOrResolve(client.getSoundManager());
			Sound sound = instance.getSound();
			if ((sound == null || sound == SoundManager.EMPTY_SOUND) && soundSet != null) {
				sound = soundSet.getSound(SoundInstance.createUnseededRandom());
			}
			if (sound == null || sound == SoundManager.EMPTY_SOUND) {
				return;
			}*/
			//? } else {
			WeighedSoundEvents soundSet = instance.resolve(client.getSoundManager());
			Sound sound = instance.getSound();
			if ((sound == null || sound == SoundManager.EMPTY_SOUND) && soundSet != null) {
				sound = soundSet.getSound(SoundInstance.createUnseededRandom());
			}
			if (sound == null || sound == SoundManager.EMPTY_SOUND) {
				return;
			}
			//? }
			//? if >=1.21.11 {
			Identifier location = sound.getPath();
			//? } else {
			/*ResourceLocation location = sound.getPath();*/
			//? }
			double sx = instance.isRelative() ? 0.0 : instance.getX();
			double sy = instance.isRelative() ? 0.0 : instance.getY();
			double sz = instance.isRelative() ? 0.0 : instance.getZ();
			if (isDuplicateSound(location.toString(), outTimeMs, sx, sy, sz)) {
				return;
			}
			DecodedPcm pcm = loadAndDecode(client, location);
			if (pcm.frameCount() <= 0) {
				return;
			}

			float baseVol;
			float basePitch;
			if (instance.getSound() != null) {
				baseVol = instance.getVolume();
				basePitch = instance.getPitch();
			} else {
				var rng = SoundInstance.createUnseededRandom();
				baseVol = sound.getVolume() != null ? sound.getVolume().sample(rng) : 1.0f;
				basePitch = sound.getPitch() != null ? sound.getPitch().sample(rng) : 1.0f;
			}
			float catVol = Math.max(0.0f, Math.min(1.0f, client.options.getFinalSoundSourceVolume(instance.getSource())));
			// Match vanilla OpenAL: baseVol > 1.0 expands hearing range only; audible gain is clamped to [0, 1].
			float clampedVol = Math.max(0.0f, Math.min(1.0f, baseVol));
			float masterGain = Math.max(0.0f, clampedVol * catVol * Math.max(0.0f, Math.min(2.0f, gameAudioVolume)));
			if (masterGain <= 0.0005f) {
				return;
			}

			float gainLeft;
			float gainRight;
			if (instance.isRelative() || instance.getAttenuation() == SoundInstance.Attenuation.NONE) {
				gainLeft = masterGain;
				gainRight = masterGain;
			} else {
				Camera cam = VersionCompat.mainCamera(client);
				Vec3 camPos = cam.position();
				double dx = sx - camPos.x;
				double dy = sy - camPos.y;
				double dz = sz - camPos.z;
				double dist = Math.sqrt(dx * dx + dy * dy + dz * dz);
				double attenuationRange = Math.max(1.0, Math.max(1.0f, baseVol) * Math.max(1, sound.getAttenuationDistance()));
				float atten = (float) Math.max(0.0, 1.0 - dist / attenuationRange);
				if (atten <= 0.001f) {
					return;
				}
				//? if >=1.21.11 {
				double yawRad = Math.toRadians(cam.yRot());
				//? } else {
				/*double yawRad = Math.toRadians(cam.getYRot());*/
				//? }
				double rightX = -Math.cos(yawRad);
				double rightZ = -Math.sin(yawRad);
				double horizDist = Math.sqrt(dx * dx + dz * dz);
				double pan = horizDist > 0.01 ? Math.max(-1.0, Math.min(1.0, (dx * rightX + dz * rightZ) / horizDist)) : 0.0;
				double angle = (pan + 1.0) * 0.25 * Math.PI;
				float norm = 1.4142135f;
				float panL = Math.min(1.0f, (float) Math.cos(angle) * norm);
				float panR = Math.min(1.0f, (float) Math.sin(angle) * norm);
				gainLeft = masterGain * atten * panL;
				gainRight = masterGain * atten * panR;
			}

			double pitchRatio = Math.max(0.25, Math.min(4.0, basePitch * Math.max(0.25f, Math.min(4.0f, segmentSpeed))));
			mixDeduped(location.toString(), pcm, outTimeMs, sx, sy, sz, gainLeft, gainRight, pitchRatio);
		} catch (Throwable t) {
			//? if >=1.21.11 {
			LOGGER.debug("skipped offline audio mix for {}: {}", instance.getIdentifier(), t.getMessage());
			//? } else {
			/*LOGGER.debug("skipped offline audio mix for {}: {}", instance.getLocation(), t.getMessage());*/
			//? }
		}
	}

	/**
	 * Checks and records whether {@code soundKey} was already triggered within 15 ms at {@code < 1.5} blocks,
	 * then mixes with concurrency headroom scaling. Exposed for unit testing.
	 */
	public synchronized boolean mixDeduped(
			String soundKey,
			DecodedPcm pcm,
			double startTimeMs,
			double x,
			double y,
			double z,
			float gainLeft,
			float gainRight,
			double pitchRatio
	) {
		if (pcm == null || pcm.frameCount() <= 0 || (gainLeft <= 0.0001f && gainRight <= 0.0001f)) {
			return false;
		}
		if (isDuplicateSound(soundKey, startTimeMs, x, y, z)) {
			return false;
		}
		recordRecentSound(soundKey, startTimeMs, x, y, z);
		float energyScale = concurrencyScale(startTimeMs);
		mixSound(pcm, startTimeMs, gainLeft * energyScale, gainRight * energyScale, pitchRatio);
		return true;
	}

	private boolean isDuplicateSound(String soundKey, double timeMs, double x, double y, double z) {
		if (soundKey == null) {
			return false;
		}
		while (!recentSounds.isEmpty() && timeMs - recentSounds.peekFirst().timeMs() > DUPLICATE_WINDOW_MS) {
			recentSounds.removeFirst();
		}
		for (RecentSound prev : recentSounds) {
			if (Math.abs(timeMs - prev.timeMs()) <= DUPLICATE_WINDOW_MS && soundKey.equals(prev.soundKey())) {
				double dx = x - prev.x();
				double dy = y - prev.y();
				double dz = z - prev.z();
				if (dx * dx + dy * dy + dz * dz < DUPLICATE_DIST_SQ) {
					return true;
				}
			}
		}
		return false;
	}

	private void recordRecentSound(String soundKey, double timeMs, double x, double y, double z) {
		if (soundKey == null) {
			return;
		}
		if (recentSounds.size() >= RECENT_LIMIT) {
			recentSounds.removeFirst();
		}
		recentSounds.addLast(new RecentSound(soundKey, timeMs, x, y, z));
	}

	private float concurrencyScale(double timeMs) {
		long bucket = (long) Math.floor(Math.max(0.0, timeMs) / CONCURRENCY_WINDOW_MS);
		if (bucket != activeBucket) {
			activeBucket = bucket;
			bucketCount = 1;
			return 1.0f;
		}
		bucketCount++;
		if (bucketCount <= 2) {
			return 1.0f;
		}
		return (float) (1.0 / Math.sqrt(1.0 + (bucketCount - 2) * 0.45));
	}

	/** Pure PCM mixing entrypoint (48 kHz stereo output), also used by unit tests. */
	public synchronized void mixSound(
			DecodedPcm pcm,
			double startTimeMs,
			float gainLeft,
			float gainRight,
			double pitchRatio
	) {
		if (pcm == null || pcm.frameCount() <= 0 || (gainLeft <= 0.0001f && gainRight <= 0.0001f)) {
			return;
		}
		int srcFrames = pcm.frameCount();
		int srcChannels = pcm.channels();
		int srcRate = Math.max(8000, pcm.sampleRate());
		double step = (srcRate / (double) SAMPLE_RATE) * Math.max(0.25, Math.min(4.0, pitchRatio));
		int outFrames = Math.max(1, (int) Math.floor((srcFrames - 1) / step) + 1);

		long startFrameLong = Math.max(0L, Math.round(startTimeMs * SAMPLE_RATE / 1000.0));
		if (startFrameLong >= MAX_OUTPUT_FRAMES) {
			return;
		}
		int startFrame = (int) startFrameLong;
		int endFrame = (int) Math.min(MAX_OUTPUT_FRAMES, startFrameLong + outFrames);
		ensureCapacity(endFrame);

		float[] src = pcm.samples();
		for (int i = 0; i < endFrame - startFrame; i++) {
			double srcPos = i * step;
			int idx0 = (int) srcPos;
			if (idx0 >= srcFrames) {
				break;
			}
			int idx1 = Math.min(srcFrames - 1, idx0 + 1);
			float frac = (float) (srcPos - idx0);

			float l;
			float r;
			if (srcChannels == 1) {
				float s0 = src[idx0];
				float s1 = src[idx1];
				float s = s0 + (s1 - s0) * frac;
				l = s;
				r = s;
			} else {
				int b0 = idx0 * srcChannels;
				int b1 = idx1 * srcChannels;
				float l0 = src[b0];
				float l1 = src[b1];
				float r0 = src[b0 + 1];
				float r1 = src[b1 + 1];
				l = l0 + (l1 - l0) * frac;
				r = r0 + (r1 - r0) * frac;
			}
			int outIdx = (startFrame + i) * CHANNELS;
			mixBuffer[outIdx] += l * gainLeft;
			mixBuffer[outIdx + 1] += r * gainRight;
		}

		totalMixedFrames = Math.max(totalMixedFrames, endFrame);
		soundCount++;
	}

	public synchronized boolean hasAudio() {
		return soundCount > 0 && totalMixedFrames > 0;
	}

	public synchronized int soundCount() {
		return soundCount;
	}

	public synchronized int totalMixedFrames() {
		return totalMixedFrames;
	}

	/** Writes the mixed 48 kHz stereo 16-bit PCM WAV file padded/trimmed to {@code targetDurationMs}. */
	public synchronized void writeWav(Path wavPath, long targetDurationMs) throws IOException {
		int targetFrames = targetDurationMs > 0
				? (int) Math.min(MAX_OUTPUT_FRAMES, Math.max(1L, Math.round(targetDurationMs * SAMPLE_RATE / 1000.0)))
				: Math.max(1, totalMixedFrames);
		int dataBytes = targetFrames * CHANNELS * 2;
		Files.createDirectories(wavPath.getParent());

		try (OutputStream out = Files.newOutputStream(wavPath)) {
			byte[] header = new byte[44];
			writeAscii(header, 0, "RIFF");
			writeIntLE(header, 4, 36 + dataBytes);
			writeAscii(header, 8, "WAVE");
			writeAscii(header, 12, "fmt ");
			writeIntLE(header, 16, 16); // PCM chunk size
			writeShortLE(header, 20, (short) 1); // PCM format
			writeShortLE(header, 22, (short) CHANNELS);
			writeIntLE(header, 24, SAMPLE_RATE);
			writeIntLE(header, 28, SAMPLE_RATE * CHANNELS * 2);
			writeShortLE(header, 32, (short) (CHANNELS * 2));
			writeShortLE(header, 34, (short) 16);
			writeAscii(header, 36, "data");
			writeIntLE(header, 40, dataBytes);
			out.write(header);

			byte[] chunk = new byte[16_384];
			int chunkPos = 0;
			int usableFrames = Math.min(targetFrames, mixBuffer.length / CHANNELS);
			for (int f = 0; f < targetFrames; f++) {
				float fl = f < usableFrames ? mixBuffer[f * 2] : 0.0f;
				float fr = f < usableFrames ? mixBuffer[f * 2 + 1] : 0.0f;
				short sl = quantize(fl);
				short sr = quantize(fr);
				chunk[chunkPos++] = (byte) (sl & 0xFF);
				chunk[chunkPos++] = (byte) ((sl >>> 8) & 0xFF);
				chunk[chunkPos++] = (byte) (sr & 0xFF);
				chunk[chunkPos++] = (byte) ((sr >>> 8) & 0xFF);
				if (chunkPos == chunk.length) {
					out.write(chunk, 0, chunkPos);
					chunkPos = 0;
				}
			}
			if (chunkPos > 0) {
				out.write(chunk, 0, chunkPos);
			}
		}
	}

	private static short quantize(float sample) {
		double abs = Math.abs(sample);
		double shaped = abs <= 0.8 ? sample : Math.copySign(0.8 + 0.2 * Math.tanh((abs - 0.8) / 0.2), sample);
		int val = (int) Math.round(Math.max(-1.0, Math.min(1.0, shaped)) * 32767.0);
		return (short) Math.max(-32768, Math.min(32767, val));
	}

	private void ensureCapacity(int frames) {
		int needed = frames * CHANNELS;
		if (needed <= mixBuffer.length) {
			return;
		}
		int nextCap = Math.max(needed, mixBuffer.length * 2);
		float[] grown = new float[nextCap];
		System.arraycopy(mixBuffer, 0, grown, 0, mixBuffer.length);
		mixBuffer = grown;
	}

	//? if >=1.21.11 {
	private DecodedPcm loadAndDecode(Minecraft client, Identifier location) {
	//? } else {
	/*private DecodedPcm loadAndDecode(Minecraft client, ResourceLocation location) {*/
	//? }
		DecodedPcm cached = pcmCache.get(location);
		if (cached != null) {
			return cached;
		}
		DecodedPcm decoded = decodeResource(client, location);
		pcmCache.put(location, decoded);
		return decoded;
	}

	//? if >=1.21.11 {
	private static DecodedPcm decodeResource(Minecraft client, Identifier location) {
	//? } else {
	/*private static DecodedPcm decodeResource(Minecraft client, ResourceLocation location) {*/
	//? }
		Optional<Resource> resOpt = client.getResourceManager().getResource(location);
		if (resOpt.isEmpty()) {
			return DecodedPcm.EMPTY;
		}
		byte[] bytes;
		try (InputStream in = resOpt.get().open()) {
			bytes = in.readAllBytes();
		} catch (IOException e) {
			return DecodedPcm.EMPTY;
		}
		if (bytes.length == 0) {
			return DecodedPcm.EMPTY;
		}
		ByteBuffer direct = MemoryUtil.memAlloc(bytes.length);
		ShortBuffer pcmOut = null;
		try (MemoryStack stack = MemoryStack.stackPush()) {
			direct.put(bytes).flip();
			IntBuffer channels = stack.mallocInt(1);
			IntBuffer sampleRate = stack.mallocInt(1);
			pcmOut = STBVorbis.stb_vorbis_decode_memory(direct, channels, sampleRate);
			if (pcmOut == null) {
				return DecodedPcm.EMPTY;
			}
			int ch = Math.max(1, channels.get(0));
			int sr = Math.max(8000, sampleRate.get(0));
			int totalSamples = pcmOut.remaining();
			float[] samples = new float[totalSamples];
			for (int i = 0; i < totalSamples; i++) {
				samples[i] = pcmOut.get(i) / 32768.0f;
			}
			return new DecodedPcm(samples, ch, sr);
		} catch (Throwable t) {
			LOGGER.debug("STBVorbis failed decoding {}: {}", location, t.getMessage());
			return DecodedPcm.EMPTY;
		} finally {
			if (pcmOut != null) {
				LibCStdlib.free(pcmOut);
			}
			MemoryUtil.memFree(direct);
		}
	}

	private static void writeAscii(byte[] dst, int offset, String ascii) {
		byte[] b = ascii.getBytes(StandardCharsets.US_ASCII);
		System.arraycopy(b, 0, dst, offset, b.length);
	}

	private static void writeIntLE(byte[] dst, int offset, int v) {
		dst[offset] = (byte) (v & 0xFF);
		dst[offset + 1] = (byte) ((v >>> 8) & 0xFF);
		dst[offset + 2] = (byte) ((v >>> 16) & 0xFF);
		dst[offset + 3] = (byte) ((v >>> 24) & 0xFF);
	}

	private static void writeShortLE(byte[] dst, int offset, short v) {
		dst[offset] = (byte) (v & 0xFF);
		dst[offset + 1] = (byte) ((v >>> 8) & 0xFF);
	}
}
