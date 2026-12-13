package dev.meow.variants.client;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.meow.variants.MeowVariants;
import java.io.IOException;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.fabricmc.fabric.api.client.rendering.v1.RenderStateDataKey;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;

/**
 * The parts of a look that stick out of the mob (a cactus arm, crystals, a hat brim): small boxes pinned to the
 * mob's own model parts, read from {@code extras/<asset path>.json} next to the variant's texture. The
 * vanilla model is left as it is; {@link ExtrasLayer} draws the boxes on top of it.
 *
 * <p>{@code {"bones": {"head": [{"motion": "sway", "pivot": [x, y, z], "rotation": [x, y, z], "boxes": [...]}]}}},
 * in the part's own space, in pixels; rotation is in degrees round the pivot. A box is either
 * {@code [x, y, z, w, h, d, rgb, glow]} (one colour) or {@code {"box": [x, y, z, w, h, d], "uv": [u, v], "glow": 1}},
 * painted like a vanilla model part from the look's own sheet {@code textures/<asset path>_extras.png}, whose size
 * the file gives as {@code "texture": [w, h]}. A piece sways or pulses round its pivot; glowing boxes are drawn at
 * full light.
 *
 * <p>A look can have kits instead ({@code extras/<asset path>/kit_<n>.json}, see art/VariantKits.java): each of its
 * mobs wears one of them, picked by UUID; a kit replaces the look's own pieces.
 */
public final class VariantExtras {
    /** The pieces to draw on the mob this frame; absent when its look has none. */
    public static final RenderStateDataKey<List<Piece>> EXTRAS = RenderStateDataKey.create();

    /** Plain white, tinted with each box's colour. */
    static final Identifier TEXTURE = MeowVariants.id("textures/entity/extras_white.png");

    public enum Motion { NONE, SWAY, PULSE }

    /** One thing sticking out of one model part: its boxes, grouped by colour, glow and sheet. */
    public record Piece(String bone, Motion motion, float pivotX, float pivotY, float pivotZ, float rotX, float rotY, float rotZ,
                        float phase, List<Boxes> boxes, List<ItemSpot> items) {
        boolean turned() {
            return rotX != 0 || rotY != 0 || rotZ != 0;
        }
    }

    /** Boxes drawn alike: tinted white ({@code sheet} null) or painted from the look's sheet (colour white). */
    public record Boxes(int color, boolean glow, Identifier sheet, ModelPart part) {
    }

    /**
     * A real game item the piece carries (a pickaxe on the back): drawn as in an item frame, at {@code at} pixels.
     * With {@code "hand": "right"} or {@code "left"} the mob holds it like a sword instead, unless that hand is full.
     */
    public record ItemSpot(ItemStack stack, HumanoidArm hand, float x, float y, float z, float rotX, float rotY, float rotZ, float scale) {
    }

    /** The items of all pieces, in order, ready to draw this frame. */
    public static final RenderStateDataKey<List<ItemStackRenderState>> ITEMS = RenderStateDataKey.create();

    /** Asset id to its pieces, empty when the look has none. Cleared on resource reload. */
    private static final Map<Identifier, List<Piece>> LOADED = new ConcurrentHashMap<>();

    /** Asset id to its kits, empty when its mobs all look alike. Cleared on resource reload. */
    private static final Map<Identifier, List<Identifier>> KITS = new ConcurrentHashMap<>();

    private VariantExtras() {
    }

    public static List<Piece> of(LivingEntity entity) {
        var asset = kit(VariantTextures.asset(entity, false), entity.getUUID());
        if (asset == null) return null;
        var pieces = LOADED.computeIfAbsent(asset, VariantExtras::load);
        return pieces.isEmpty() ? null : pieces;
    }

    /**
     * The kit this mob wears when its look has kits ({@code extras/<asset path>/kit_0.json}, {@code kit_1}, ...), else
     * the look itself. Picked by UUID, so a mob keeps its kit and every client sees the same one.
     */
    public static Identifier kit(Identifier asset, UUID id) {
        if (asset == null) return null;
        var kits = KITS.computeIfAbsent(asset, VariantExtras::kits);
        if (kits.isEmpty()) return asset;
        return kits.get(Math.floorMod(id.getLeastSignificantBits() ^ id.getMostSignificantBits() >>> 7, kits.size()));
    }

    private static List<Identifier> kits(Identifier asset) {
        var resources = Minecraft.getInstance().getResourceManager();
        var kits = new ArrayList<Identifier>();
        for (int n = 0; ; n++) {
            var kit = asset.withSuffix("/kit_" + n);
            if (resources.getResource(kit.withPath(path -> "extras/" + path + ".json")).isEmpty()) break;
            kits.add(kit);
        }
        return List.copyOf(kits);
    }

    /** Render states for the items the pieces hold, or null when they hold none. */
    public static List<ItemStackRenderState> items(LivingEntity entity, List<Piece> pieces) {
        if (pieces == null || pieces.stream().allMatch(piece -> piece.items().isEmpty())) return null;
        var resolver = Minecraft.getInstance().getItemModelResolver();
        var states = new ArrayList<ItemStackRenderState>();
        for (var piece : pieces)
            for (var spot : piece.items()) {
                var state = new ItemStackRenderState();
                var context = spot.hand() == null ? ItemDisplayContext.FIXED
                    : spot.hand() == HumanoidArm.LEFT ? ItemDisplayContext.THIRD_PERSON_LEFT_HAND : ItemDisplayContext.THIRD_PERSON_RIGHT_HAND;
                resolver.updateForLiving(state, spot.stack(), context, entity);
                states.add(state);
            }
        return states;
    }

    static void forget() {
        LOADED.clear();
        KITS.clear();
    }

    private static List<Piece> load(Identifier asset) {
        var file = asset.withPath(path -> "extras/" + path + ".json");
        var resource = Minecraft.getInstance().getResourceManager().getResource(file);
        if (resource.isEmpty()) return List.of();
        try (var reader = resource.get().openAsReader()) {
            var json = JsonParser.parseReader(reader).getAsJsonObject();
            var sheet = asset.withPath(path -> "textures/" + path + "_extras.png");
            int sheetW = 64, sheetH = 64;
            if (json.has("texture")) {
                sheetW = json.getAsJsonArray("texture").get(0).getAsInt();
                sheetH = json.getAsJsonArray("texture").get(1).getAsInt();
            }
            var pieces = new ArrayList<Piece>();
            for (var bone : json.getAsJsonObject("bones").entrySet()) {
                for (var element : bone.getValue().getAsJsonArray()) {
                    var piece = element.getAsJsonObject();
                    var motion = switch (piece.has("motion") ? piece.get("motion").getAsString() : "none") {
                        case "sway" -> Motion.SWAY;
                        case "pulse" -> Motion.PULSE;
                        default -> Motion.NONE;
                    };
                    var pivot = piece.getAsJsonArray("pivot");
                    var rotation = piece.has("rotation") ? piece.getAsJsonArray("rotation") : null;
                    // Key: colour (24 bits), glow (bit 32), painted from the sheet (bit 33).
                    var groups = new LinkedHashMap<Long, List<ModelPart.Cube>>();
                    for (var entry : piece.getAsJsonArray("boxes"))
                        add(groups, entry, sheetW, sheetH);
                    var boxes = new ArrayList<Boxes>();
                    groups.forEach((key, cubes) -> {
                        boolean painted = (key >> 33 & 1) != 0;
                        boxes.add(new Boxes(painted ? -1 : 0xFF000000 | (int) (key & 0xFFFFFF), (key >> 32 & 1) != 0,
                            painted ? sheet : null, new ModelPart(cubes, Map.of())));
                    });
                    var items = new ArrayList<ItemSpot>();
                    if (piece.has("items")) for (var entry : piece.getAsJsonArray("items")) {
                        var spot = entry.getAsJsonObject();
                        var item = BuiltInRegistries.ITEM.getValue(Identifier.parse(spot.get("item").getAsString()));
                        var hand = !spot.has("hand") ? null : "left".equals(spot.get("hand").getAsString()) ? HumanoidArm.LEFT : HumanoidArm.RIGHT;
                        var at = spot.has("at") ? spot.getAsJsonArray("at") : null;
                        var turn = spot.has("rotation") ? spot.getAsJsonArray("rotation") : null;
                        items.add(new ItemSpot(new ItemStack(item), hand, at == null ? 0 : at.get(0).getAsFloat(), at == null ? 0 : at.get(1).getAsFloat(),
                            at == null ? 0 : at.get(2).getAsFloat(), angle(turn, 0), angle(turn, 1), angle(turn, 2),
                            spot.has("scale") ? spot.get("scale").getAsFloat() : 1));
                    }
                    pieces.add(new Piece(bone.getKey(), motion, pivot.get(0).getAsFloat(), pivot.get(1).getAsFloat(),
                        pivot.get(2).getAsFloat(), angle(rotation, 0), angle(rotation, 1), angle(rotation, 2),
                        pieces.size() * 1.7f, List.copyOf(boxes), List.copyOf(items)));
                }
            }
            return List.copyOf(pieces);
        } catch (IOException | RuntimeException e) {
            MeowVariants.LOGGER.warn("Could not read the extras {}: {}", file, e.toString());
            return List.of();
        }
    }

    private static void add(Map<Long, List<ModelPart.Cube>> groups, JsonElement entry, int sheetW, int sheetH) {
        if (entry.isJsonArray()) {
            var box = entry.getAsJsonArray();
            boolean glow = box.size() > 7 && box.get(7).getAsInt() != 0;
            long key = (box.get(6).getAsInt() & 0xFFFFFFL) | (glow ? 1L << 32 : 0);
            groups.computeIfAbsent(key, ignored -> new ArrayList<>()).add(cube(box, 0, 0, 16, 16, false));
            return;
        }
        JsonObject painted = entry.getAsJsonObject();
        var uv = painted.getAsJsonArray("uv");
        boolean glow = painted.has("glow") && painted.get("glow").getAsInt() != 0;
        boolean mirror = painted.has("mirror") && painted.get("mirror").getAsBoolean();
        long key = 0xFFFFFFL | (glow ? 1L << 32 : 0) | 1L << 33;
        groups.computeIfAbsent(key, ignored -> new ArrayList<>())
            .add(cube(painted.getAsJsonArray("box"), uv.get(0).getAsInt(), uv.get(1).getAsInt(), sheetW, sheetH, mirror));
    }

    private static ModelPart.Cube cube(JsonArray box, int u, int v, int sheetW, int sheetH, boolean mirror) {
        float x = box.get(0).getAsFloat(), y = box.get(1).getAsFloat(), z = box.get(2).getAsFloat();
        float w = box.get(3).getAsFloat(), h = box.get(4).getAsFloat(), d = box.get(5).getAsFloat();
        return new ModelPart.Cube(u, v, x, y, z, w, h, d, 0, 0, 0, mirror, sheetW, sheetH, EnumSet.allOf(Direction.class));
    }

    private static float angle(JsonArray rotation, int axis) {
        return rotation == null ? 0 : (float) Math.toRadians(rotation.get(axis).getAsFloat());
    }
}
