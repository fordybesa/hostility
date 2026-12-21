package dev.mobvariants;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.ArrayList;
import java.util.List;

/** One variant definition, read from JSON. See data/mobvariants/variants.json for examples. */
public record Variant(
		String id,
		String displayName,
		String entity,
		List<String> biomeTags,
		double chance,
		double healthMultiplier,
		double speedMultiplier,
		double attackDamageBonus,
		List<JsonObject> abilities) {

	public static Variant fromJson(JsonObject o) {
		String id = o.get("id").getAsString();
		List<String> biomes = new ArrayList<>();
		if (o.has("biomes")) {
			for (JsonElement e : o.getAsJsonArray("biomes")) {
				biomes.add(e.getAsString());
			}
		}
		List<JsonObject> abilities = new ArrayList<>();
		if (o.has("abilities")) {
			for (JsonElement e : o.getAsJsonArray("abilities")) {
				abilities.add(e.getAsJsonObject());
			}
		}
		return new Variant(
				id,
				o.has("name") ? o.get("name").getAsString() : id,
				o.get("entity").getAsString(),
				biomes,
				num(o, "chance", 0.25),
				num(o, "health_multiplier", 1.0),
				num(o, "speed_multiplier", 1.0),
				num(o, "attack_damage_bonus", 0.0),
				abilities);
	}

	private static double num(JsonObject o, String key, double fallback) {
		return o.has(key) ? o.get(key).getAsDouble() : fallback;
	}
}
