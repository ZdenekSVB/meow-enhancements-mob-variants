package dev.meow.variants.client;

import dev.meow.variants.MeowVariants;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.resource.v1.ResourceLoader;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.resources.ResourceManagerReloadListener;

public final class MeowVariantsClient implements ClientModInitializer {
    @Override
    public void onInitializeClient() {
        ResourceLoader.get(PackType.CLIENT_RESOURCES).registerReloadListener(MeowVariants.id("variant_textures"),
            (ResourceManagerReloadListener) manager -> VariantTextures.forgetFiles());
    }
}
