package net.minex.moment.client.replay;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.option.CloudRenderMode;
import net.minecraft.client.option.GraphicsMode;
import net.minecraft.particle.ParticlesMode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/** Per-replay render settings: resource packs, shader pack, environment, and video options. */
public final class RenderProfiles {
	private static final Logger LOGGER = LoggerFactory.getLogger("moment");
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
	private static volatile boolean silentPackReload;

	private RenderProfiles() {
	}

	public static boolean isSilentPackReload() {
		return silentPackReload;
	}

	public static void finishSilentPackReload() {
		silentPackReload = false;
	}

	static Path directory() {
		return FabricLoader.getInstance().getGameDir().resolve("moment").resolve("profiles");
	}

	private static Path file(String replayId) {
		String safe = replayId == null || replayId.isBlank() ? "legacy" : replayId.replaceAll("[^a-zA-Z0-9._-]", "_");
		return directory().resolve(safe + ".json");
	}

	public static RenderProfile load(String replayId) {
		Path file = file(replayId);
		if (!Files.isRegularFile(file)) {
			String safe = replayId == null || replayId.isBlank() ? "legacy" : replayId.replaceAll("[^a-zA-Z0-9._-]", "_");
			Path legacy = FabricLoader.getInstance().getGameDir().resolve("mcrec").resolve("profiles").resolve(safe + ".json");
			if (!Files.isRegularFile(legacy)) {
				return new RenderProfile();
			}
			file = legacy;
		}
		try {
			RenderProfile profile = GSON.fromJson(Files.readString(file, StandardCharsets.UTF_8), RenderProfile.class);
			return profile == null ? new RenderProfile() : profile;
		} catch (Exception e) {
			LOGGER.warn("could not read render profile {}", file, e);
			return new RenderProfile();
		}
	}

	public static void save(String replayId, RenderProfile profile) {
		Path file = file(replayId);
		try {
			Files.createDirectories(file.getParent());
			Files.writeString(file, GSON.toJson(profile), StandardCharsets.UTF_8);
		} catch (IOException e) {
			LOGGER.error("could not save render profile {}", file, e);
		}
	}

	/** Applies the profile and returns what was there before, so playback can put it back. */
	public static Snapshot apply(MinecraftClient client, RenderProfile profile) {
		Snapshot before = snapshot(client);
		applyState(client, profile);
		return before;
	}

	/** Applies the option & environment fields only; keyframes are resolved by the playback clock. */
	public static void applyState(MinecraftClient client, RenderProfile profile) {
		if (profile == null) {
			EnvironmentOverride.clear();
			return;
		}
		EnvironmentOverride.apply(profile);
		if (profile.isEmpty()) {
			return;
		}
		if (profile.fov != null) {
			client.options.getFov().setValue(clamp(profile.fov, 30, 120));
		}
		if (profile.renderDistance != null) {
			client.options.getViewDistance().setValue(clamp(profile.renderDistance, 2, 32));
		}
		if (profile.simulationDistance != null) {
			client.options.getSimulationDistance().setValue(clamp(profile.simulationDistance, 2, 32));
		}
		if (profile.gamma != null) {
			client.options.getGamma().setValue(Math.max(0.0, Math.min(1.0, profile.gamma)));
		}
		if (profile.smoothLighting != null) {
			client.options.getAo().setValue(profile.smoothLighting);
		}
		if (profile.bobbing != null) {
			client.options.getBobView().setValue(profile.bobbing);
		}
		if (profile.entityShadows != null) {
			client.options.getEntityShadows().setValue(profile.entityShadows);
		}
		if (profile.graphics != null) {
			setEnum(profile.graphics, GraphicsMode.class, client.options.getPreset()::setValue);
		}
		if (profile.particles != null) {
			setEnum(profile.particles, ParticlesMode.class, client.options.getParticles()::setValue);
		}
		if (profile.clouds != null) {
			setEnum(profile.clouds, CloudRenderMode.class, client.options.getCloudRenderMode()::setValue);
		}
		if (profile.resourcePacks != null) {
			applyPacks(client, profile.resourcePacks);
		}
		if (profile.shaderPack != null) {
			ShaderPacks.apply(profile.shaderPack);
		}
	}

	public static void saveKeyframe(String replayId, long atMs, RenderProfile settings) {
		RenderProfile base = load(replayId);
		base.putKeyframe(atMs, settings);
		save(replayId, base);
	}

	public static void restore(MinecraftClient client, Snapshot snapshot) {
		EnvironmentOverride.clear();
		if (snapshot == null) {
			return;
		}
		client.options.getFov().setValue(snapshot.fov);
		client.options.getViewDistance().setValue(snapshot.renderDistance);
		client.options.getSimulationDistance().setValue(snapshot.simulationDistance);
		client.options.getGamma().setValue(snapshot.gamma);
		client.options.getAo().setValue(snapshot.smoothLighting);
		client.options.getBobView().setValue(snapshot.bobbing);
		client.options.getEntityShadows().setValue(snapshot.entityShadows);
		setEnum(snapshot.graphics, GraphicsMode.class, client.options.getPreset()::setValue);
		setEnum(snapshot.particles, ParticlesMode.class, client.options.getParticles()::setValue);
		setEnum(snapshot.clouds, CloudRenderMode.class, client.options.getCloudRenderMode()::setValue);
		applyPacks(client, snapshot.resourcePacks);
		ShaderPacks.restoreState(snapshot.shaderState);
	}

	public static void applyStateWithFallback(MinecraftClient client, RenderProfile profile, Snapshot baseline) {
		applyState(client, profile);
		if (baseline != null && (profile == null || profile.shaderPack == null) && ShaderPacks.wasTouchedInSession()) {
			ShaderPacks.restoreState(baseline.shaderState);
		}
	}

	private static void applyPacks(MinecraftClient client, List<String> packs) {
		if (packs == null || packs.equals(client.options.resourcePacks)) {
			return;
		}
		silentPackReload = true;
		client.getResourcePackManager().setEnabledProfiles(packs);
		client.options.refreshResourcePacks(client.getResourcePackManager());
		if (client.getOverlay() == null) {
			silentPackReload = false;
		}
	}

	public static Snapshot snapshot(MinecraftClient client) {
		return new Snapshot(
				new ArrayList<>(client.options.resourcePacks),
				client.options.getFov().getValue(),
				client.options.getViewDistance().getValue(),
				client.options.getSimulationDistance().getValue(),
				client.options.getGamma().getValue(),
				client.options.getAo().getValue(),
				client.options.getBobView().getValue(),
				client.options.getEntityShadows().getValue(),
				client.options.getPreset().getValue().name(),
				client.options.getParticles().getValue().name(),
				client.options.getCloudRenderMode().getValue().name(),
				ShaderPacks.captureState());
	}

	private static <T extends Enum<T>> void setEnum(String name, Class<T> type, java.util.function.Consumer<T> setter) {
		try {
			setter.accept(Enum.valueOf(type, name));
		} catch (IllegalArgumentException e) {
			LOGGER.warn("unknown {} value {} in render profile", type.getSimpleName(), name);
		}
	}

	private static int clamp(int value, int min, int max) {
		return Math.max(min, Math.min(max, value));
	}

	public record Snapshot(List<String> resourcePacks, int fov, int renderDistance, int simulationDistance,
			double gamma, boolean smoothLighting, boolean bobbing, boolean entityShadows,
			String graphics, String particles, String clouds, ShaderPacks.State shaderState) {
	}
}
