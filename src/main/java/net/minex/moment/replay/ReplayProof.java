package net.minex.moment.replay;

import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.registry.DynamicRegistryManager;
import net.minex.moment.capture.CaptureSession;
import net.minex.moment.capture.ClientboundCapture;
import net.minex.moment.rec.MomentFormat;
import net.minex.moment.rec.MomentReader;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;

public final class ReplayProof {
	private ReplayProof() {
	}

	public static String runLatest(DynamicRegistryManager playRegistries) {
		Path dir = FabricLoader.getInstance().getGameDir().resolve("moment").resolve("recordings");
		if (!Files.isDirectory(dir)) {
			return "no complete config recording found";
		}
		// Skip the active live recording; check newest playable recordings.
		CaptureSession active = ClientboundCapture.active();
		Path activeFile = active == null ? null : active.file().toAbsolutePath().normalize();
		List<Path> candidates;
		try (var stream = Files.list(dir)) {
			candidates = stream
					.filter(p -> MomentFormat.isRecordingFileName(p.getFileName().toString()))
					.filter(p -> activeFile == null || !p.toAbsolutePath().normalize().equals(activeFile))
					.sorted(Comparator.comparingLong((Path p) -> p.toFile().lastModified()).reversed())
					.toList();
		} catch (Exception e) {
			ReplayLog.LOGGER.error("replay proof failed to list recordings", e);
			return "failed to list recordings";
		}
		Path latest = null;
		for (Path candidate : candidates) {
			if (isPlayable(candidate)) {
				latest = candidate;
				break;
			}
		}
		if (latest == null) {
			ReplayLog.LOGGER.info("replay proof: no playable recordings found in {}", dir);
			return "no complete config recording found";
		}
		try {
			long start = System.currentTimeMillis();
			String summary = ReplayController.replayFile(latest, playRegistries);
			ReplayLog.LOGGER.info("replay proof done in {} ms", System.currentTimeMillis() - start);
			return latest.getFileName() + ": " + summary;
		} catch (Exception e) {
			ReplayLog.LOGGER.error("replay proof failed", e);
			return "failed: " + e.getClass().getSimpleName();
		}
	}

	private static boolean isPlayable(Path file) {
		if (file.getFileName().toString().startsWith("live-config-")) {
			return true;
		}
		try (MomentReader reader = new MomentReader(file)) {
			return reader.header().playable();
		} catch (IOException e) {
			return false;
		}
	}
}
