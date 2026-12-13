package dev.meow.variants.client;

import dev.meow.variants.MeowVariants;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import net.fabricmc.fabric.api.client.rendering.v1.RenderStateDataKey;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.LivingEntity;

/** Turns the variant a mob wears into the texture to draw it with. */
public final class VariantTextures {
    /** Texture replacing the mob's own one for this frame; absent means the ordinary look. */
    public static final RenderStateDataKey<Identifier> TEXTURE = RenderStateDataKey.create();

    /** The pixels of the look that glow in the dark ({@code <texture>_glow.png}); absent when none do. */
    public static final RenderStateDataKey<Identifier> GLOW = RenderStateDataKey.create();

    /** Asset id to its texture file, empty when no resource pack has it. Cleared on resource reload. */
    private static final Map<Identifier, Optional<Identifier>> FILES = new ConcurrentHashMap<>(), GLOWS = new ConcurrentHashMap<>(),
        ICONS = new ConcurrentHashMap<>();

    private VariantTextures() {
    }

    public static Identifier of(LivingEntity entity, boolean baby) {
        var asset = asset(entity, baby);
        return asset == null ? null : FILES.computeIfAbsent(asset, VariantTextures::file).orElse(null);
    }

    /** The glowing pixels of the grown-up look, or null when it has none. */
    public static Identifier glow(LivingEntity entity) {
        var asset = asset(entity, false);
        return asset == null ? null : GLOWS.computeIfAbsent(asset, id -> file(id.withSuffix("_glow"))).orElse(null);
    }

    /** The map icon of the look ({@code textures/entity_icon/...}), or null when it has none. */
    public static Identifier icon(LivingEntity entity) {
        var asset = asset(entity, false);
        if (asset == null) return null;
        return ICONS.computeIfAbsent(asset, id -> {
            var file = id.withPath(path -> "textures/entity_icon/" + path.substring(path.indexOf('/') + 1) + ".png");
            return Minecraft.getInstance().getResourceManager().getResource(file).map(resource -> file);
        }).orElse(null);
    }

    /** Whether the mob wears a look this game can draw. */
    public static boolean wears(LivingEntity entity) {
        return asset(entity, false) != null;
    }

    /** The asset id of the variant the mob wears, or null when it wears none. */
    static Identifier asset(LivingEntity entity, boolean baby) {
        var worn = entity.getAttached(MeowVariants.VARIANT);
        if (worn == null || worn.equals(MeowVariants.NONE)) return null;
        var registry = entity.registryAccess().lookup(MeowVariants.VARIANTS);
        if (registry.isEmpty()) return null;
        var variant = registry.get().getValue(worn);
        if (variant == null) return null;
        // Babies of some mobs use their own texture layout, so they only change when the variant has one for them.
        return baby ? variant.babyAssetId().orElse(null) : variant.assetId();
    }

    static void forgetFiles() {
        FILES.clear();
        GLOWS.clear();
        ICONS.clear();
    }

    private static Optional<Identifier> file(Identifier asset) {
        var file = asset.withPath(path -> "textures/" + path + ".png");
        return Minecraft.getInstance().getResourceManager().getResource(file).map(resource -> file);
    }
}
