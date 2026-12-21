package dev.mobvariants;

import com.google.gson.JsonObject;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.TagKey;
import net.minecraft.util.RandomSource;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/**
 * All server-side behaviour: rolling a variant when a mob first loads, applying stats, and running abilities.
 * Everything uses Fabric API events, so no mixins are needed.
 */
public final class VariantEvents {
	private static final String NONE = "none";

	/** Variant mobs currently loaded, with one cooldown slot (game time) per ability. Server thread only. */
	private static final Map<Mob, long[]> ACTIVE = new IdentityHashMap<>();

	private VariantEvents() {
	}

	public static void register() {
		ServerEntityEvents.ENTITY_LOAD.register(VariantEvents::onLoad);
		ServerEntityEvents.ENTITY_UNLOAD.register((entity, level) -> {
			if (entity instanceof Mob mob) {
				ACTIVE.remove(mob);
			}
		});
		ServerTickEvents.END_LEVEL_TICK.register(VariantEvents::onLevelTick);
		ServerLivingEntityEvents.AFTER_DAMAGE.register(VariantEvents::onDamage);
		ServerLivingEntityEvents.AFTER_DEATH.register(VariantEvents::onDeath);
	}

	// ---- rolling ---------------------------------------------------------------------------------------------

	private static void onLoad(Entity entity, ServerLevel level) {
		if (!(entity instanceof Mob mob)) {
			return;
		}
		String id = mob.getAttached(MobVariants.VARIANT);
		if (id == null) {
			id = roll(mob, level);
			mob.setAttached(MobVariants.VARIANT, id);
			Variant fresh = MobVariants.variants.get(id);
			if (fresh != null) {
				applyNewVariant(mob, fresh);
			}
		}
		Variant variant = MobVariants.variants.get(id);
		if (variant != null) {
			ACTIVE.put(mob, new long[variant.abilities().size()]);
		}
	}

	private static String roll(Mob mob, ServerLevel level) {
		String type = BuiltInRegistries.ENTITY_TYPE.getKey(mob.getType()).toString();
		Holder<Biome> biome = level.getBiome(mob.blockPosition());
		RandomSource random = mob.getRandom();
		double multiplier = MobVariants.settings.chanceMultiplier();
		for (Variant variant : MobVariants.variants.values()) {
			if (!variant.entity().equals(type) || !inBiome(variant, biome)) {
				continue;
			}
			if (random.nextDouble() < variant.chance() * multiplier) {
				return variant.id();
			}
		}
		return NONE;
	}

	private static boolean inBiome(Variant variant, Holder<Biome> biome) {
		if (variant.biomeTags().isEmpty()) {
			return true;
		}
		for (String tag : variant.biomeTags()) {
			try {
				if (biome.is(TagKey.create(Registries.BIOME, Identifier.parse(tag)))) {
					return true;
				}
			} catch (RuntimeException e) {
				MobVariants.LOGGER.warn("Variant {} has an invalid biome tag '{}'", variant.id(), tag);
			}
		}
		return false;
	}

	private static void applyNewVariant(Mob mob, Variant variant) {
		modify(mob, Attributes.MAX_HEALTH, variant.healthMultiplier() - 1.0, AttributeModifier.Operation.ADD_MULTIPLIED_BASE, "health");
		modify(mob, Attributes.MOVEMENT_SPEED, variant.speedMultiplier() - 1.0, AttributeModifier.Operation.ADD_MULTIPLIED_BASE, "speed");
		modify(mob, Attributes.ATTACK_DAMAGE, variant.attackDamageBonus(), AttributeModifier.Operation.ADD_VALUE, "damage");
		mob.setHealth(mob.getMaxHealth());

		// Temporary until variants have their own looks: show the variant name above the mob.
		if (MobVariants.settings.showNames() && mob.getCustomName() == null) {
			mob.setCustomName(Component.literal(variant.displayName()));
			mob.setCustomNameVisible(true);
		}
	}

	private static void modify(Mob mob, Holder<Attribute> attribute, double amount, AttributeModifier.Operation operation, String name) {
		if (amount == 0.0) {
			return;
		}
		AttributeInstance instance = mob.getAttribute(attribute);
		if (instance != null) {
			instance.addPermanentModifier(new AttributeModifier(MobVariants.id("variant_" + name), amount, operation));
		}
	}

	// ---- abilities -------------------------------------------------------------------------------------------

	private static void onLevelTick(ServerLevel level) {
		if (ACTIVE.isEmpty()) {
			return;
		}
		long now = level.getGameTime();
		for (Mob mob : new ArrayList<>(ACTIVE.keySet())) {
			if (mob.level() != level || mob.isRemoved() || !mob.isAlive() || mob.tickCount % 5 != 0) {
				continue;
			}
			Variant variant = variantOf(mob);
			long[] cooldowns = ACTIVE.get(mob);
			if (variant == null || cooldowns == null) {
				continue;
			}
			List<JsonObject> abilities = variant.abilities();
			for (int i = 0; i < abilities.size() && i < cooldowns.length; i++) {
				if (cooldowns[i] > now) {
					continue;
				}
				JsonObject ability = abilities.get(i);
				switch (str(ability, "type")) {
					case "aura_effect" -> {
						aura(mob, level, ability);
						cooldowns[i] = now + (long) num(ability, "interval", 40);
					}
					case "leap" -> {
						if (leap(mob, ability)) {
							cooldowns[i] = now + (long) num(ability, "cooldown", 100);
						}
					}
					default -> {
					}
				}
			}
		}
	}

	private static void aura(Mob mob, ServerLevel level, JsonObject ability) {
		Holder<MobEffect> effect = effect(str(ability, "effect"));
		if (effect == null) {
			return;
		}
		double radius = num(ability, "radius", 4);
		int duration = (int) num(ability, "duration", 100);
		int amplifier = (int) num(ability, "amplifier", 0);
		for (Player player : level.players()) {
			if (player.isSpectator() || player.isCreative()) {
				continue;
			}
			if (player.distanceToSqr(mob) <= radius * radius) {
				player.addEffect(new MobEffectInstance(effect, duration, amplifier));
			}
		}
	}

	private static boolean leap(Mob mob, JsonObject ability) {
		LivingEntity target = mob.getTarget();
		if (target == null || !target.isAlive() || !mob.onGround()) {
			return false;
		}
		double dx = target.getX() - mob.getX();
		double dz = target.getZ() - mob.getZ();
		double horizontal = Math.sqrt(dx * dx + dz * dz);
		if (horizontal < 0.001 || horizontal > num(ability, "range", 8) || horizontal < num(ability, "min_range", 3)) {
			return false;
		}
		double strength = num(ability, "strength", 0.9);
		mob.setDeltaMovement(dx / horizontal * strength, num(ability, "height", 0.45), dz / horizontal * strength);
		mob.hasImpulse = true;
		return true;
	}

	private static void onDamage(LivingEntity victim, DamageSource source, float baseDamage, float damage, boolean blocked) {
		if (blocked || damage <= 0 || !(source.getEntity() instanceof Mob attacker)) {
			return;
		}
		Variant variant = variantOf(attacker);
		if (variant == null) {
			return;
		}
		for (JsonObject ability : variant.abilities()) {
			if (!"on_hit_effect".equals(str(ability, "type"))) {
				continue;
			}
			if (attacker.getRandom().nextDouble() >= num(ability, "chance", 1.0)) {
				continue;
			}
			Holder<MobEffect> effect = effect(str(ability, "effect"));
			if (effect != null) {
				victim.addEffect(new MobEffectInstance(effect, (int) num(ability, "duration", 100), (int) num(ability, "amplifier", 0)));
			}
		}
	}

	private static void onDeath(LivingEntity entity, DamageSource source) {
		if (!(entity instanceof Mob mob) || !(mob.level() instanceof ServerLevel level)) {
			return;
		}
		Variant variant = variantOf(mob);
		if (variant == null) {
			return;
		}
		for (JsonObject ability : variant.abilities()) {
			if ("death_explosion".equals(str(ability, "type"))) {
				// NONE = hurts entities but does not break blocks.
				level.explode(mob, mob.getX(), mob.getY(), mob.getZ(), (float) num(ability, "power", 1.5), Level.ExplosionInteraction.NONE);
			}
		}
	}

	// ---- helpers ---------------------------------------------------------------------------------------------

	private static Variant variantOf(Mob mob) {
		String id = mob.getAttached(MobVariants.VARIANT);
		return id == null ? null : MobVariants.variants.get(id);
	}

	private static Holder<MobEffect> effect(String id) {
		try {
			return BuiltInRegistries.MOB_EFFECT.get(Identifier.parse(id)).orElse(null);
		} catch (RuntimeException e) {
			return null;
		}
	}

	private static String str(JsonObject o, String key) {
		return o.has(key) ? o.get(key).getAsString() : "";
	}

	private static double num(JsonObject o, String key, double fallback) {
		return o.has(key) ? o.get(key).getAsDouble() : fallback;
	}
}
