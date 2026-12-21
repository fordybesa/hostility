package dev.mobvariants;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.io.Reader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.stream.Stream;

/**
 * Loads variants from the mod jar first, then from config/mobvariants/*.json.
 * A config file can add new variants, replace a bundled one (same id), or remove one with "enabled": false.
 */
public final class VariantLoader {
	private VariantLoader() {
	}

	public static Map<String, Variant> load() {
		Map<String, Variant> variants = new LinkedHashMap<>();

		FabricLoader.getInstance().getModContainer(MobVariants.MOD_ID).ifPresent(container ->
				container.findPath("data/mobvariants/variants.json").ifPresent(path -> read(path, variants)));

		Path dir = FabricLoader.getInstance().getConfigDir().resolve(MobVariants.MOD_ID);
		try {
			Files.createDirectories(dir);
			try (Stream<Path> files = Files.list(dir)) {
				files.filter(p -> p.getFileName().toString().endsWith(".json"))
						.filter(p -> !p.getFileName().toString().equals("settings.json"))
						.sorted()
						.forEach(p -> read(p, variants));
			}
		} catch (IOException e) {
			MobVariants.LOGGER.warn("Could not read the config folder {}", dir, e);
		}
		return variants;
	}

	private static void read(Path path, Map<String, Variant> out) {
		try (Reader reader = Files.newBufferedReader(path)) {
			JsonElement root = JsonParser.parseReader(reader);
			JsonArray array = root.isJsonArray() ? root.getAsJsonArray() : new JsonArray();
			if (root.isJsonObject()) {
				array.add(root);
			}
			for (JsonElement element : array) {
				JsonObject object = element.getAsJsonObject();
				try {
					if (object.has("enabled") && !object.get("enabled").getAsBoolean()) {
						out.remove(object.get("id").getAsString());
						continue;
					}
					Variant variant = Variant.fromJson(object);
					out.put(variant.id(), variant);
				} catch (RuntimeException e) {
					MobVariants.LOGGER.warn("Skipping a broken variant entry in {}: {}", path, e.toString());
				}
			}
		} catch (IOException | RuntimeException e) {
			MobVariants.LOGGER.warn("Could not read {}: {}", path, e.toString());
		}
	}

	/** Small global settings file: config/mobvariants/settings.json. */
	public record Settings(double chanceMultiplier, boolean showNames) {
		public static Settings load() {
			Path file = FabricLoader.getInstance().getConfigDir().resolve(MobVariants.MOD_ID).resolve("settings.json");
			try {
				if (!Files.exists(file)) {
					Files.createDirectories(file.getParent());
					Files.writeString(file, "{\n  \"chance_multiplier\": 1.0,\n  \"show_names\": true\n}\n");
				}
				try (Reader reader = Files.newBufferedReader(file)) {
					JsonObject o = JsonParser.parseReader(reader).getAsJsonObject();
					return new Settings(
							o.has("chance_multiplier") ? o.get("chance_multiplier").getAsDouble() : 1.0,
							!o.has("show_names") || o.get("show_names").getAsBoolean());
				}
			} catch (IOException | RuntimeException e) {
				MobVariants.LOGGER.warn("Could not read settings.json, using defaults: {}", e.toString());
				return new Settings(1.0, true);
			}
		}
	}
}
