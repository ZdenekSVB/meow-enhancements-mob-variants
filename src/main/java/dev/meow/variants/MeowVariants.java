package dev.meow.variants;

import dev.meow.variants.condition.PlaceConditions;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentSyncPredicate;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;
import net.fabricmc.fabric.api.event.registry.DynamicRegistries;
import net.minecraft.core.Registry;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.entity.Mob;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class MeowVariants implements ModInitializer {
    public static final String MOD_ID = "meow_variants";
    public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

    /** Data-driven: {@code data/<namespace>/meow_variants/mob_variant/<name>.json}. */
    public static final ResourceKey<Registry<MobVariant>> VARIANTS = ResourceKey.createRegistryKey(id("mob_variant"));

    /** Stored once a mob has been looked at and keeps its ordinary look, so it is never chosen again. */
    public static final Identifier NONE = id("none");

    /** Which variant a mob wears. Saved with the mob and sent to everyone who sees it. */
    public static final AttachmentType<Identifier> VARIANT = AttachmentRegistry.create(id("variant"), builder -> builder
        .persistent(Identifier.CODEC)
        .syncWith(Identifier.STREAM_CODEC, AttachmentSyncPredicate.all()));

    public static Identifier id(String path) {
        return Identifier.fromNamespaceAndPath(MOD_ID, path);
    }

    @Override
    public void onInitialize() {
        VariantConfig.load();
        PlaceConditions.register();
        VariantCreativeTab.init();
        DynamicRegistries.registerSynced(VARIANTS, MobVariant.CODEC, MobVariant.NETWORK_CODEC);
        ServerEntityEvents.ENTITY_LOAD.register((entity, level) -> {
            if (entity instanceof Mob mob) VariantPicker.assign(mob, level);
        });
        // After the picker, so a mob loading for the first time already wears its look.
        VariantEffects.register();
        CommandRegistrationCallback.EVENT.register((dispatcher, context, selection) ->
            VariantCommand.register(dispatcher, context));
    }
}
