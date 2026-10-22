package net.minex.moment.client.replay;

import net.fabricmc.loader.api.FabricLoader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.lang.reflect.Method;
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

	private ShaderPacks() {
	}

	static boolean available() {
		return AVAILABLE;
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

	static String current() {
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

	/** Empty name turns shaders off; anything else selects that shaderpack and enables shaders. */
	static void apply(String packName) {
		if (!AVAILABLE) {
			return;
		}
		boolean enable = packName != null && !packName.isEmpty();
		if (enable == enabled() && (!enable || packName.equals(current()))) {
			return;
		}
		try {
			Object config = config();
			if (packName != null && !packName.isEmpty()) {
				config.getClass().getMethod("setShaderPackName", String.class).invoke(config, packName);
			}
			Object api = Class.forName("net.irisshaders.iris.api.v0.IrisApi").getMethod("getInstance").invoke(null);
			Object apiConfig = api.getClass().getMethod("getConfig").invoke(api);
			apiConfig.getClass().getMethod("setShadersEnabledAndApply", boolean.class)
					.invoke(apiConfig, packName != null && !packName.isEmpty());
		} catch (Throwable t) {
			warn(t);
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
		} catch (Exception ignored) {
		}
		try (Stream<Path> files = Files.list(dir)) {
			files.filter(path -> Files.isRegularFile(path)
							&& path.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".zip"))
					.map(path -> path.getFileName().toString())
					.forEach(names::add);
		} catch (Exception ignored) {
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
