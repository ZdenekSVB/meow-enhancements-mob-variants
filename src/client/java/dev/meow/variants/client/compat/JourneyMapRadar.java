package dev.meow.variants.client.compat;

import dev.meow.variants.MeowVariants;
import dev.meow.variants.VariantConfig;
import dev.meow.variants.client.VariantTextures;
import journeymap.api.v2.client.IClientAPI;
import journeymap.api.v2.client.IClientPlugin;
import journeymap.api.v2.common.JourneyMapPlugin;
import journeymap.api.v2.common.event.ClientEventRegistry;
import net.minecraft.world.entity.LivingEntity;

/** JourneyMap (entry point "journeymap"): a mob with a look shows the face of its look on the map's radar. */
@JourneyMapPlugin(apiVersion = "2.0.0")
public final class JourneyMapRadar implements IClientPlugin {
    @Override
    public void initialize(IClientAPI api) {
        ClientEventRegistry.ENTITY_RADAR_UPDATE_EVENT.subscribe(MeowVariants.MOD_ID, event -> {
            if (!VariantConfig.looks().textures) return;
            var wrapped = event.getWrappedEntity();
            if (!(wrapped.getEntityRef().get() instanceof LivingEntity entity)) return;
            var icon = VariantTextures.icon(entity);
            if (icon != null) wrapped.setEntityIconLocation(icon);
        });
    }

    @Override
    public String getModId() {
        return MeowVariants.MOD_ID;
    }
}
