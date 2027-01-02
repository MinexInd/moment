package net.minex.moment.client.replay;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.CloudStatus;
//? if >=1.21.11 {
import net.minecraft.client.GraphicsPreset;
//? } else {
/*import net.minecraft.client.GraphicsStatus;*/
//? }
import net.minecraft.client.Minecraft;
import net.minecraft.server.level.ParticleStatus;
import net.minex.moment.client.compat.VersionCompat;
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
	public static Snapshot apply(Minecraft client, RenderProfile profile) {
		Snapshot before = snapshot(client);
		applyState(client, profile);
		return before;
	}

	/** Applies the option & environment fields only; keyframes are resolved by the playback clock. */
	public static void applyState(Minecraft client, RenderProfile profile) {
		if (profile == null) {
			EnvironmentOverride.clear();
			return;
		}
		EnvironmentOverride.apply(profile);
		if (profile.isEmpty()) {
			return;
		}
		if (profile.fov != null) {
			client.options.fov().set(clamp(profile.fov, 30, 120));
		}
		if (profile.renderDistance != null) {
			client.options.renderDistance().set(clamp(profile.renderDistance, 2, 32));
		}
		if (profile.simulationDistance != null) {
			client.options.simulationDistance().set(clamp(profile.simulationDistance, 2, 32));
		}
		if (profile.gamma != null) {
			client.options.gamma().set(Math.max(0.0, Math.min(1.0, profile.gamma)));
		}
		if (profile.smoothLighting != null) {
			client.options.ambientOcclusion().set(profile.smoothLighting);
		}
		if (profile.bobbing != null) {
			client.options.bobView().set(profile.bobbing);
		}
		if (profile.entityShadows != null) {
			client.options.entityShadows().set(profile.entityShadows);
		}
		if (profile.graphics != null) {
			//? if >=1.21.11 {
			setEnum(profile.graphics, GraphicsPreset.class, client.options.graphicsPreset()::set);
			//? } else {
			/*setEnum(profile.graphics, GraphicsStatus.class, client.options.graphicsMode()::set);*/
			//? }
		}
		if (profile.particles != null) {
			setEnum(profile.particles, ParticleStatus.class, client.options.particles()::set);
		}
		if (profile.clouds != null) {
			setEnum(profile.clouds, CloudStatus.class, client.options.cloudStatus()::set);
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

	public static void restore(Minecraft client, Snapshot snapshot) {
		EnvironmentOverride.clear();
		if (snapshot == null) {
			return;
		}
		client.options.fov().set(snapshot.fov);
		client.options.renderDistance().set(snapshot.renderDistance);
		client.options.simulationDistance().set(snapshot.simulationDistance);
		client.options.gamma().set(snapshot.gamma);
		client.options.ambientOcclusion().set(snapshot.smoothLighting);
		client.options.bobView().set(snapshot.bobbing);
		client.options.entityShadows().set(snapshot.entityShadows);
		//? if >=1.21.11 {
		setEnum(snapshot.graphics, GraphicsPreset.class, client.options.graphicsPreset()::set);
		//? } else {
		/*setEnum(snapshot.graphics, GraphicsStatus.class, client.options.graphicsMode()::set);*/
		//? }
		setEnum(snapshot.particles, ParticleStatus.class, client.options.particles()::set);
		setEnum(snapshot.clouds, CloudStatus.class, client.options.cloudStatus()::set);
		applyPacks(client, snapshot.resourcePacks);
		ShaderPacks.restoreState(snapshot.shaderState);
	}

	public static void applyStateWithFallback(Minecraft client, RenderProfile profile, Snapshot baseline) {
		applyState(client, profile);
		if (baseline != null && (profile == null || profile.shaderPack == null) && ShaderPacks.wasTouchedInSession()) {
			ShaderPacks.restoreState(baseline.shaderState);
		}
	}

	private static void applyPacks(Minecraft client, List<String> packs) {
		if (packs == null || packs.equals(client.options.resourcePacks)) {
			return;
		}
		silentPackReload = true;
		client.getResourcePackRepository().setSelected(packs);
		client.options.updateResourcePacks(client.getResourcePackRepository());
		if (VersionCompat.overlay(client) == null) {
			silentPackReload = false;
		}
	}

	public static Snapshot snapshot(Minecraft client) {
		return new Snapshot(
				new ArrayList<>(client.options.resourcePacks),
				client.options.fov().get(),
				client.options.renderDistance().get(),
				client.options.simulationDistance().get(),
				client.options.gamma().get(),
				client.options.ambientOcclusion().get(),
				client.options.bobView().get(),
				client.options.entityShadows().get(),
				//? if >=1.21.11 {
				client.options.graphicsPreset().get().name(),
				//? } else {
				/*client.options.graphicsMode().get().name(),*/
				//? }
				client.options.particles().get().name(),
				client.options.cloudStatus().get().name(),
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
