package dev.meow.variants.client.compat;

import dev.meow.variants.VariantConfig;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.model.EntityModel;

/**
 * Entity Model Features (and packs on it such as Fresh Animations) can give a mob a model of its own. Our
 * textures follow the vanilla layout and our pieces sit on the vanilla parts, so the setting decides what wins.
 */
public final class CustomModels {
    private static final boolean EMF = FabricLoader.getInstance().isModLoaded("entity_model_features");

    private CustomModels() {
    }

    /** Called once from the client entry point. */
    public static void init() {
        if (EMF) EmfHooks.register();
    }

    /** How to draw a look on this model: always {@code ALL} for a vanilla model. */
    public static VariantConfig.CustomModels mode(EntityModel<?> model) {
        if (!EMF) return VariantConfig.CustomModels.ALL;
        var mode = VariantConfig.looks().customModels;
        // With VANILLA, EMF itself draws mobs that wear a look with the vanilla model (see EmfHooks).
        if (mode == VariantConfig.CustomModels.VANILLA) return VariantConfig.CustomModels.ALL;
        return EmfHooks.customized(model) ? mode : VariantConfig.CustomModels.ALL;
    }
}
