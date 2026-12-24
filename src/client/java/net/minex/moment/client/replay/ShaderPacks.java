package net.minex.moment.client.replay;

import net.fabricmc.loader.api.FabricLoader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.stream.Stream;

/** Optional reflection bridge for shader packs so compilation keeps no hard dependency. */
final class ShaderPacks {
	private static final Logger LOGGER = LoggerFactory.getLogger("moment");
	private static final boolean AVAILABLE = FabricLoader.getInstance().isModLoaded("iris");
	private static boolean warned;
	private static boolean touchedInSession;

	record State(boolean enabled, String packName) {
		static final State DISABLED = new State(false, "");
	}

	private ShaderPacks() {
	}

	static boolean available() {
		return AVAILABLE;
	}

	static boolean wasTouchedInSession() {
		return touchedInSession;
	}

	static void clearSessionTouched() {
		touchedInSession = false;
	}

	static List<String> list() {
		if (!AVAILABLE) {
			return List.of();
		}
		try {
			Class<?> iris = Class.forName("net.irisshaders.iris.Iris");
			Object manager = iris.getMethod("getShaderpacksDirectoryManager").invoke(null);
			@SuppressWarnings("unchecked")
			List<String> names = (List<String>) manager.getClass().getMethod("enumerate").invoke(manager);
			return names.stream().sorted(String.CASE_INSENSITIVE_ORDER).toList();
		} catch (Throwable t) {
			warn(t);
			return fallbackList();
		}
	}

	static boolean enabled() {
		if (!AVAILABLE) {
			return false;
		}
		try {
			Object config = config();
			return (Boolean) config.getClass().getMethod("areShadersEnabled").invoke(config);
		} catch (Throwable t) {
			warn(t);
			return false;
		}
	}

	/** Returns the configured pack name in Iris (even when shaders are currently disabled). */
	static String configuredPackName() {
		if (!AVAILABLE) {
			return "";
		}
		try {
			Object config = config();
			Optional<?> name = (Optional<?>) config.getClass().getMethod("getShaderPackName").invoke(config);
			return name.map(Object::toString).orElse("");
		} catch (Throwable t) {
			warn(t);
			return "";
		}
	}

	/** Returns the active shaderpack name, or empty string when shaders are disabled. */
	static String activePack() {
		return enabled() ? configuredPackName() : "";
	}

	static State captureState() {
		if (!AVAILABLE) {
			return State.DISABLED;
		}
		return new State(enabled(), configuredPackName());
	}

	/** Empty name turns shaders off; anything else selects that shaderpack and enables shaders. */
	static void apply(String packName) {
		if (!AVAILABLE) {
			return;
		}
		boolean enable = packName != null && !packName.isEmpty();
		boolean curEnabled = enabled();
		String curPack = configuredPackName();
		if (enable == curEnabled && (!enable || packName.equals(curPack))) {
			return;
		}
		try {
			Object config = config();
			if (enable) {
				config.getClass().getMethod("setShaderPackName", String.class).invoke(config, packName);
			}
			Object api = Class.forName("net.irisshaders.iris.api.v0.IrisApi").getMethod("getInstance").invoke(null);
			Object apiConfig = api.getClass().getMethod("getConfig").invoke(api);
			apiConfig.getClass().getMethod("setShadersEnabledAndApply", boolean.class).invoke(apiConfig, enable);
			touchedInSession = true;
		} catch (Throwable t) {
			warn(t);
		}
	}

	static void restoreState(State state) {
		if (!AVAILABLE || state == null) {
			touchedInSession = false;
			return;
		}
		boolean curEnabled = enabled();
		String curPack = configuredPackName();
		String targetPack = state.packName() == null ? "" : state.packName();
		// Avoid touching Iris or writing iris.properties if the replay never changed shaders.
		if (!touchedInSession && curEnabled == state.enabled() && (!state.enabled() || targetPack.equals(curPack))) {
			return;
		}
		try {
			Object config = config();
			if (!targetPack.equals(curPack) && !targetPack.isEmpty()) {
				config.getClass().getMethod("setShaderPackName", String.class).invoke(config, targetPack);
			}
			if (curEnabled != state.enabled() || (state.enabled() && !targetPack.equals(curPack))) {
				Object api = Class.forName("net.irisshaders.iris.api.v0.IrisApi").getMethod("getInstance").invoke(null);
				Object apiConfig = api.getClass().getMethod("getConfig").invoke(api);
				apiConfig.getClass().getMethod("setShadersEnabledAndApply", boolean.class)
						.invoke(apiConfig, state.enabled());
			} else if (!targetPack.equals(curPack) && !targetPack.isEmpty()) {
				config.getClass().getMethod("save").invoke(config);
			}
		} catch (Throwable t) {
			warn(t);
		} finally {
			touchedInSession = false;
		}
	}

	private static Object config() throws Exception {
		Class<?> iris = Class.forName("net.irisshaders.iris.Iris");
		return iris.getMethod("getIrisConfig").invoke(null);
	}

	private static List<String> fallbackList() {
		Path dir = FabricLoader.getInstance().getGameDir().resolve("shaderpacks");
		if (!Files.isDirectory(dir)) {
			return List.of();
		}
		List<String> names = new ArrayList<>();
		try (Stream<Path> files = Files.list(dir)) {
			files.filter(Files::isDirectory)
					.map(path -> path.getFileName().toString())
					.forEach(names::add);
		} catch (Exception e) {
			warn(e);
		}
		try (Stream<Path> files = Files.list(dir)) {
			files.filter(path -> Files.isRegularFile(path)
							&& path.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".zip"))
					.map(path -> path.getFileName().toString())
					.forEach(names::add);
		} catch (Exception e) {
			warn(e);
		}
		names.sort(String.CASE_INSENSITIVE_ORDER);
		return names;
	}

	private static void warn(Throwable t) {
		if (warned) {
			return;
		}
		warned = true;
		LOGGER.warn("shader control unavailable: {}", t.toString());
	}
}
