package dev.meow.variants.client;

import dev.meow.variants.MeowVariants;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.rendering.v1.LivingEntityRenderLayerRegistrationCallback;
import net.fabricmc.fabric.api.resource.v1.ResourceLoader;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.resources.ResourceManagerReloadListener;

public final class MeowVariantsClient implements ClientModInitializer {
    @Override
    public void onInitializeClient() {
        dev.meow.variants.client.compat.CustomModels.init();
        ResourceLoader.get(PackType.CLIENT_RESOURCES).registerReloadListener(MeowVariants.id("variant_textures"),
            (ResourceManagerReloadListener) manager -> {
                VariantTextures.forgetFiles();
                VariantExtras.forget();
            });
        LivingEntityRenderLayerRegistrationCallback.EVENT.register((type, renderer, helper, context) -> helper.register(extras(renderer)));
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static RenderLayer extras(LivingEntityRenderer renderer) {
        return new ExtrasLayer(renderer);
    }
}
