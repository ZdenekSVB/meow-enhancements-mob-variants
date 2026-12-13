package dev.meow.variants.client.compat;

import dev.meow.variants.MeowVariants;
import dev.meow.variants.VariantConfig;
import dev.meow.variants.client.VariantTextures;
import net.minecraft.client.model.EntityModel;
import net.minecraft.world.entity.LivingEntity;
import traben.entity_model_features.EMFAnimationApi;

/** Touches Entity Model Features classes, so it is loaded only when that mod is. */
final class EmfHooks {
    private EmfHooks() {
    }

    static void register() {
        try {
            EMFAnimationApi.registerVanillaModelCondition(entity -> VariantConfig.looks().customModels == VariantConfig.CustomModels.VANILLA
                && VariantConfig.looks().textures && entity instanceof LivingEntity living && VariantTextures.wears(living));
        } catch (Exception | LinkageError e) {
            MeowVariants.LOGGER.warn("Could not hook into Entity Model Features; looks are drawn on its models", e);
        }
    }

    static boolean customized(EntityModel<?> model) {
        return EMFAnimationApi.isModelCustomizedByEMF(model);
    }
}
