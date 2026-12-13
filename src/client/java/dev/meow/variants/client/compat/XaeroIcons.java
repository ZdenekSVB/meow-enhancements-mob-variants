package dev.meow.variants.client.compat;

import dev.meow.variants.MeowVariants;
import dev.meow.variants.VariantConfig;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.Entity;
import xaero.hud.minimap.radar.icon.definition.BuiltInRadarIconDefinitions;

/**
 * Xaero's Minimap caches one radar icon per "variant" of a mob, which it tells apart by the vanilla texture.
 * The icon definitions in assets/xaerominimap point here, so every look gets an icon of its own.
 */
public final class XaeroIcons {
    private XaeroIcons() {
    }

    /** Named in the icon definitions as "variantMethod". */
    public static <E extends Entity> Object variant(Identifier texture, EntityRenderer<? super E, ?> renderer, E entity) {
        var vanilla = BuiltInRadarIconDefinitions.getVariant(texture, renderer, entity);
        if (!VariantConfig.looks().textures) return vanilla;
        var worn = entity.getAttached(MeowVariants.VARIANT);
        return worn == null || worn.equals(MeowVariants.NONE) ? vanilla : new Look(vanilla, worn);
    }

    record Look(Object vanilla, Identifier look) {
        @Override
        public String toString() {
            return vanilla + "%" + look;
        }
    }
}
