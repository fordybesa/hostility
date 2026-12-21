package dev.mobvariants;

import com.mojang.serialization.Codec;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentSyncPredicate;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.resources.Identifier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Map;

public class MobVariants implements ModInitializer {
	public static final String MOD_ID = "mobvariants";
	public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

	/** Stored on each mob: the variant id, or "none" once the mob has been rolled. Saved with the entity and synced to clients. */
	public static final AttachmentType<String> VARIANT = AttachmentRegistry.create(
			id("variant"),
			builder -> builder
					.persistent(Codec.STRING)
					.syncWith(ByteBufCodecs.STRING_UTF8, AttachmentSyncPredicate.all()));

	public static volatile Map<String, Variant> variants = Map.of();
	public static volatile VariantLoader.Settings settings = new VariantLoader.Settings(1.0, true);

	@Override
	public void onInitialize() {
		settings = VariantLoader.Settings.load();
		variants = VariantLoader.load();
		LOGGER.info("Loaded {} mob variants", variants.size());
		VariantEvents.register();
	}

	public static Identifier id(String path) {
		return Identifier.fromNamespaceAndPath(MOD_ID, path);
	}
}
