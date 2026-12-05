package dev.meow.variants.client;

import com.google.gson.JsonParser;
import dev.meow.variants.MeowVariants;
import java.io.IOException;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import net.fabricmc.fabric.api.client.rendering.v1.RenderStateDataKey;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.core.Direction;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.LivingEntity;

/**
 * The parts of a look that stick out of the mob (a hat brim, branches, icicles): small boxes pinned to the
 * mob's own model parts, read from {@code extras/<asset path>.json} next to the variant's texture. The
 * vanilla model is left as it is; {@link ExtrasLayer} draws the boxes on top of it.
 */
public final class VariantExtras {
    /** The boxes to draw on the mob this frame; absent when its look has none. */
    public static final RenderStateDataKey<List<Piece>> EXTRAS = RenderStateDataKey.create();

    /** Plain white, tinted with each piece's colour. */
    static final Identifier TEXTURE = MeowVariants.id("textures/entity/extras_white.png");

    /** The boxes of one colour on one model part, in that part's own space. */
    public record Piece(String bone, int color, ModelPart part) {
    }

    /** Asset id to its pieces, empty when the look has none. Cleared on resource reload. */
    private static final Map<Identifier, List<Piece>> LOADED = new ConcurrentHashMap<>();

    private VariantExtras() {
    }

    public static List<Piece> of(LivingEntity entity) {
        var asset = VariantTextures.asset(entity, false);
        if (asset == null) return null;
        var pieces = LOADED.computeIfAbsent(asset, VariantExtras::load);
        return pieces.isEmpty() ? null : pieces;
    }

    static void forget() {
        LOADED.clear();
    }

    private static List<Piece> load(Identifier asset) {
        var file = asset.withPath(path -> "extras/" + path + ".json");
        var resource = Minecraft.getInstance().getResourceManager().getResource(file);
        if (resource.isEmpty()) return List.of();
        try (var reader = resource.get().openAsReader()) {
            var pieces = new ArrayList<Piece>();
            var bones = JsonParser.parseReader(reader).getAsJsonObject().getAsJsonObject("bones");
            for (var bone : bones.entrySet()) {
                var byColor = new LinkedHashMap<Integer, List<ModelPart.Cube>>();
                for (var element : bone.getValue().getAsJsonArray()) {
                    var box = element.getAsJsonArray();
                    float x = box.get(0).getAsFloat(), y = box.get(1).getAsFloat(), z = box.get(2).getAsFloat();
                    float w = box.get(3).getAsFloat(), h = box.get(4).getAsFloat(), d = box.get(5).getAsFloat();
                    byColor.computeIfAbsent(box.get(6).getAsInt(), ignored -> new ArrayList<>())
                        .add(new ModelPart.Cube(0, 0, x, y, z, w, h, d, 0, 0, 0, false, 16, 16, EnumSet.allOf(Direction.class)));
                }
                byColor.forEach((color, cubes) ->
                    pieces.add(new Piece(bone.getKey(), 0xFF000000 | color, new ModelPart(cubes, Map.of()))));
            }
            return List.copyOf(pieces);
        } catch (IOException | RuntimeException e) {
            MeowVariants.LOGGER.warn("Could not read the extras {}: {}", file, e.toString());
            return List.of();
        }
    }
}
