package dev.meow.variants.client.compat;

import dev.lambdaurora.lambdynlights.api.DynamicLightsContext;
import dev.lambdaurora.lambdynlights.api.DynamicLightsInitializer;
import dev.lambdaurora.lambdynlights.api.entity.luminance.EntityLuminance;
import dev.lambdaurora.lambdynlights.api.item.ItemLightSourceManager;
import dev.meow.variants.LookCatalog;
import dev.meow.variants.MeowVariants;
import dev.meow.variants.VariantConfig;
import java.util.HashSet;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;

/**
 * LambDynamicLights (entry point "lambdynlights:initializer"): a look with {@code light} in its data lights up
 * the blocks around the mob, the miner's lamp most of all.
 */
public final class DynamicLights implements DynamicLightsInitializer {
    @Override
    public void onInitializeDynamicLights(DynamicLightsContext context) {
        context.entityLightSourceManager().onRegisterEvent().register(registration -> {
            var types = new HashSet<EntityType<?>>();
            for (var look : LookCatalog.looks()) BuiltInRegistries.ENTITY_TYPE.getOptional(look.entity()).ifPresent(types::add);
            for (var type : types) registration.register(type, LookLight.INSTANCE);
        });
    }

    /** Light of the look the mob wears; 0 for mobs without one. */
    static final class LookLight implements EntityLuminance {
        static final LookLight INSTANCE = new LookLight();
        private static final Type TYPE = Type.registerSimple(MeowVariants.id("look"), INSTANCE);

        @Override
        public Type type() {
            return TYPE;
        }

        @Override
        public int getLuminance(ItemLightSourceManager items, Entity entity) {
            if (!VariantConfig.looks().dynamicLight || !VariantConfig.looks().textures) return 0;
            var worn = entity.getAttached(MeowVariants.VARIANT);
            if (worn == null || worn.equals(MeowVariants.NONE)) return 0;
            return entity.registryAccess().lookup(MeowVariants.VARIANTS)
                .map(registry -> registry.getValue(worn)).map(variant -> variant.light()).orElse(0);
        }
    }
}
