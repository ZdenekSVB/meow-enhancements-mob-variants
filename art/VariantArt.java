import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.zip.ZipFile;
import javax.imageio.ImageIO;

/**
 * Variant designs. Each one starts from the player's vanilla texture (so nothing drawn by Mojang is kept in
 * this repository), recolours it and then draws the design on top: clothes, patterns, growth. Parts that
 * stick out of the vanilla model (flowers, hat brims, crystals) are listed as extras.
 *
 * A hand-drawn PNG at the same path under the overrides folder always wins; the design is then skipped.
 *
 * Usage: java art/VariantArt.java <minecraft client jar> <output assets folder> <overrides assets folder> [sheet.png [page template.html chooser.html [per mob]]]
 *        java art/VariantArt.java <minecraft client jar> palette <entity texture, e.g. zombie/zombie>
 */
public final class VariantArt {
    private static final String TEXTURES = "assets/meow_variants/textures/entity/";

    // ---- Texture layout --------------------------------------------------------------------------------------

    record Rect(int u, int v, int w, int h) {
    }

    /** A model box unwrapped the vanilla way, from its texture offset and size. */
    record Box(int u, int v, int w, int h, int d) {
        Rect front() {
            return new Rect(u + d, v + d, w, h);
        }

        Rect back() {
            return new Rect(u + d + w + d, v + d, w, h);
        }

        Rect right() {
            return new Rect(u, v + d, d, h);
        }

        Rect left() {
            return new Rect(u + d + w, v + d, d, h);
        }

        Rect top() {
            return new Rect(u + d, v, w, d);
        }

        Rect[] sides() {
            return new Rect[] {front(), left(), back(), right()};
        }
    }

    private static final Box HEAD = new Box(0, 0, 8, 8, 8), HAT = new Box(32, 0, 8, 8, 8);
    private static final Box CREEPER_BODY = new Box(16, 16, 8, 12, 4), CREEPER_LEG = new Box(0, 16, 4, 6, 4);
    private static final Box BODY = new Box(16, 16, 8, 12, 4);
    private static final Box ZOMBIE_ARM = new Box(40, 16, 4, 12, 4), ZOMBIE_LEG = new Box(0, 16, 4, 12, 4);
    private static final Box BONE_ARM = new Box(40, 16, 2, 12, 2), BONE_LEG = new Box(0, 16, 2, 12, 2);
    private static final Box ENDER_BODY = new Box(32, 16, 8, 12, 4), ENDER_LIMB = new Box(56, 0, 2, 30, 2);
    private static final Box SPIDER_HEAD = new Box(32, 4, 8, 8, 8), SPIDER_NECK = new Box(0, 0, 6, 6, 6);
    private static final Box SPIDER_ABDOMEN = new Box(0, 12, 10, 8, 12), SPIDER_LEG = new Box(18, 0, 16, 2, 2);

    // ---- Drawing operations ----------------------------------------------------------------------------------

    /** Which pixels of the vanilla texture an operation touches, judged by their original colour. */
    interface Zone {
        boolean has(float hue, float saturation, float value);

        Zone ALL = (h, s, v) -> true;

        static Zone hue(float from, float to, float minSaturation) {
            return (h, s, v) -> s >= minSaturation && h >= from && h < to;
        }
    }

    interface Op {
        void apply(BufferedImage original, BufferedImage image);
    }

    /** Recolours a zone along a dark-to-light ramp, keeping every pixel's place in the original shading. */
    static Op ramp(Zone zone, int... stops) {
        return (original, image) -> {
            float low = 1, high = 0;
            for (int y = 0; y < original.getHeight(); y++) {
                for (int x = 0; x < original.getWidth(); x++) {
                    int argb = original.getRGB(x, y);
                    if (!in(zone, argb)) continue;
                    low = Math.min(low, luma(argb));
                    high = Math.max(high, luma(argb));
                }
            }
            for (int y = 0; y < original.getHeight(); y++) {
                for (int x = 0; x < original.getWidth(); x++) {
                    int argb = original.getRGB(x, y);
                    if (!in(zone, argb)) continue;
                    float t = high > low ? (luma(argb) - low) / (high - low) : 0.5f;
                    image.setRGB(x, y, argb & 0xFF000000 | along(stops, t));
                }
            }
        };
    }

    /** Soft patches (moss, mud, soot) that keep the shading underneath. No rects means everywhere. */
    static Op patches(int colour, float coverage, float size, float strength, int seed, Rect... rects) {
        return (original, image) -> each(original, rects, (x, y) -> {
            if (noise(x / size, y / size, seed) <= coverage)
                image.setRGB(x, y, tint(image.getRGB(x, y), colour, strength, luma(original.getRGB(x, y))));
        });
    }

    /** Single scattered pixels (spines, frost, spores). No rects means everywhere. */
    static Op specks(int colour, float density, float strength, int seed, Rect... rects) {
        return (original, image) -> each(original, rects, (x, y) -> {
            if (hash(x, y, seed) <= density)
                image.setRGB(x, y, tint(image.getRGB(x, y), colour, strength, luma(original.getRGB(x, y))));
        });
    }

    /** Pixel art drawn onto a face; '.' leaves the pixel as it is. Also paints over transparent pixels. */
    static Op paint(Rect face, int dx, int dy, Map<Character, Integer> palette, String... rows) {
        return (original, image) -> {
            for (int y = 0; y < rows.length; y++) {
                for (int x = 0; x < rows[y].length(); x++) {
                    char key = rows[y].charAt(x);
                    if (key == '.') continue;
                    int px = face.u() + dx + x, py = face.v() + dy + y;
                    if (px >= 0 && py >= 0 && px < image.getWidth() && py < image.getHeight())
                        image.setRGB(px, py, key == 'x' ? 0 : 0xFF000000 | palette.get(key));
                }
            }
        };
    }

    /** Solid cloth or metal with a little woven unevenness; covers transparent pixels too. */
    static Op fill(int colour, int shade, int seed, Rect... rects) {
        return band(0, Integer.MAX_VALUE, colour, shade, seed, rects);
    }

    /** Some rows of every given face, for bands that run around a head or body. */
    static Op band(int row, int height, int colour, int shade, int seed, Rect... rects) {
        return (original, image) -> {
            for (var r : rects)
                for (int y = r.v() + row; y < r.v() + Math.min(r.h(), (long) row + height); y++)
                    for (int x = r.u(); x < r.u() + r.w(); x++)
                        image.setRGB(x, y, 0xFF000000 | (hash(x, y, seed) < 0.3f ? shade : colour));
        };
    }

    /** Darker vertical ribs, like the ridges of a cactus. */
    static Op ribs(int period, int colour, float strength, Rect... rects) {
        return (original, image) -> {
            for (var r : rects)
                for (int y = r.v(); y < r.v() + r.h(); y++)
                    for (int x = r.u(); x < r.u() + r.w(); x++)
                        if ((x - r.u()) % period == period / 2 && original.getRGB(x, y) >>> 24 != 0)
                            image.setRGB(x, y, tint(image.getRGB(x, y), colour, strength, luma(original.getRGB(x, y))));
        };
    }

    /** Rings along a limb that runs sideways in the texture. */
    static Op rings(int period, int width, int colour, float strength, Rect... rects) {
        return (original, image) -> {
            for (var r : rects)
                for (int y = r.v(); y < r.v() + r.h(); y++)
                    for (int x = r.u(); x < r.u() + r.w(); x++)
                        if ((x - r.u() + 1) % period < width && original.getRGB(x, y) >>> 24 != 0)
                            image.setRGB(x, y, tint(image.getRGB(x, y), colour, strength, luma(original.getRGB(x, y))));
        };
    }

    /** Layered rock: wavy horizontal strata. Offset keeps the layers running on from the part above. */
    static Op strata(int offset, int seed, int[] colours, Rect... rects) {
        int[] heights = {2, 1, 2, 1, 3, 1, 2, 2, 1, 3};
        return (original, image) -> {
            for (var r : rects) {
                for (int x = r.u(); x < r.u() + r.w(); x++) {
                    int wobble = noise((x - r.u()) / 3f, offset, seed) < 0.5f ? 0 : 1;
                    for (int y = r.v(); y < r.v() + r.h(); y++) {
                        if (original.getRGB(x, y) >>> 24 == 0) continue;
                        int level = y - r.v() + offset + wobble, layer = 0;
                        while (level >= heights[layer % heights.length]) level -= heights[layer++ % heights.length];
                        image.setRGB(x, y, tint(image.getRGB(x, y), colours[layer % colours.length], 0.85f, luma(original.getRGB(x, y))));
                    }
                }
            }
        };
    }

    /** Something climbing from the bottom of a face with a ragged edge: mud, sand, frost. */
    static Op rise(int colour, int height, int seed, Rect... rects) {
        return (original, image) -> {
            for (var r : rects) {
                for (int x = r.u(); x < r.u() + r.w(); x++) {
                    int top = height + Math.round((hash(x, r.v(), seed) - 0.5f) * 3);
                    for (int up = 0; up < Math.min(top, r.h()); up++) {
                        int y = r.v() + r.h() - 1 - up;
                        if (original.getRGB(x, y) >>> 24 == 0) continue;
                        float strength = 0.95f - 0.45f * up / Math.max(1, top);
                        image.setRGB(x, y, tint(image.getRGB(x, y), colour, strength, luma(original.getRGB(x, y))));
                    }
                }
            }
        };
    }

    /** Something lying on top of a face and running down a little: snow, slime. */
    static Op drip(int colour, int depth, int seed, Rect... rects) {
        return (original, image) -> {
            for (var r : rects) {
                for (int x = r.u(); x < r.u() + r.w(); x++) {
                    float roll = hash(x, r.v(), seed);
                    int down = depth + (roll > 0.65f ? 1 : 0) - (roll < 0.25f ? 1 : 0);
                    for (int y = r.v(); y < r.v() + Math.min(down, r.h()); y++)
                        if (original.getRGB(x, y) >>> 24 != 0)
                            image.setRGB(x, y, tint(image.getRGB(x, y), colour, 0.92f, 0.5f + luma(original.getRGB(x, y)) / 2));
                }
            }
        };
    }

    /** Vines hanging from the top edge of a face. */
    static Op vines(int light, int dark, float density, int seed, Rect... rects) {
        return (original, image) -> {
            for (var r : rects) {
                for (int x = r.u(); x < r.u() + r.w(); x++) {
                    if (hash(x, r.v(), seed) > density) continue;
                    int length = 3 + (int) (hash(x, r.v() + 1, seed) * (r.h() - 3));
                    for (int y = r.v(); y < r.v() + Math.min(length, r.h()); y++)
                        if (original.getRGB(x, y) >>> 24 != 0)
                            image.setRGB(x, y, 0xFF000000 | ((y - r.v()) % 3 == 1 ? dark : light));
                }
            }
        };
    }

    /** Bandage seams: stepped lines winding around a limb. */
    static Op wraps(int colour, float strength, Rect... rects) {
        return (original, image) -> {
            for (var r : rects)
                for (int y = r.v(); y < r.v() + r.h(); y++)
                    for (int x = r.u(); x < r.u() + r.w(); x++)
                        if ((y - r.v() + (x - r.u()) / 3) % 3 == 2 && original.getRGB(x, y) >>> 24 != 0)
                            image.setRGB(x, y, tint(image.getRGB(x, y), colour, strength, luma(original.getRGB(x, y))));
        };
    }

    /** Mortar lines of brickwork; the joints shift by half a brick on every other row. */
    static Op bricks(int height, int width, int colour, float strength, Rect... rects) {
        return (original, image) -> {
            for (var r : rects) {
                for (int y = r.v(); y < r.v() + r.h(); y++) {
                    for (int x = r.u(); x < r.u() + r.w(); x++) {
                        int row = (y - r.v()) / height;
                        boolean joint = (y - r.v()) % height == height - 1 || (x - r.u() + row % 2 * (width / 2)) % width == width - 1;
                        if (joint && original.getRGB(x, y) >>> 24 != 0)
                            image.setRGB(x, y, tint(image.getRGB(x, y), colour, strength, luma(original.getRGB(x, y))));
                    }
                }
            }
        };
    }

    /** Fades a face out towards its bottom by punching more and more holes into it, for ghosts and mirages. */
    static Op dissolve(int from, int seed, Rect... rects) {
        return (original, image) -> {
            for (var r : rects)
                for (int y = r.v() + from; y < r.v() + r.h(); y++)
                    for (int x = r.u(); x < r.u() + r.w(); x++)
                        if (hash(x, y, seed) < 0.9f * (y - r.v() - from + 1) / (r.h() - from + 1)) image.setRGB(x, y, 0);
        };
    }

    /** How strongly a material lies over a pixel of a face, 0 to 1. */
    interface Cover {
        float at(Rect face, int x, int y);

        Cover ALL = (face, x, y) -> 1;

        /** Irregular blobs, like moss. */
        static Cover blobs(float coverage, float size, int seed) {
            return (face, x, y) -> noise(x / size, y / size, seed) <= coverage ? 1 : 0;
        }

        /** Lying on top of a face with a ragged lower edge, like snow. */
        static Cover settled(int depth, int seed) {
            return (face, x, y) -> y - face.v() < depth + Math.round((hash(x, face.v(), seed) - 0.5f) * 3) ? 1 : 0;
        }

        /** Climbing from the bottom of a face and thinning out upwards, like mud. */
        static Cover climbing(int height, int seed) {
            return (face, x, y) -> {
                int up = face.v() + face.h() - 1 - y, top = height + Math.round((hash(x, face.v(), seed) - 0.5f) * 3);
                return up < top ? 1 - 0.35f * up / Math.max(1, top) : 0;
            };
        }
    }

    /**
     * Lays a vanilla block texture over the mob, lit by the mob's own light and dark, so the mob looks made of
     * or covered with what lies around it. Read from the game at build time. No rects means everywhere.
     */
    static Op material(String block, float strength, Cover cover, Rect... rects) {
        var tile = block(block);
        return (original, image) -> {
            float[] range = lumaRange(original);
            for (var r : rects.length == 0 ? new Rect[] {new Rect(0, 0, original.getWidth(), original.getHeight())} : rects) {
                for (int y = r.v(); y < r.v() + r.h(); y++) {
                    for (int x = r.u(); x < r.u() + r.w(); x++) {
                        int argb = original.getRGB(x, y), grain = tile.getRGB((x - r.u()) % tile.getWidth(), (y - r.v()) % tile.getWidth());
                        float amount = strength * cover.at(r, x, y);
                        if (argb >>> 24 == 0 || grain >>> 24 == 0 || amount <= 0) continue;
                        float light = Math.clamp((luma(argb) - range[0]) / Math.max(0.001f, range[1] - range[0]), 0, 1);
                        image.setRGB(x, y, argb & 0xFF000000 | mix(image.getRGB(x, y) & 0xFFFFFF, scale(grain, 0.72f + 0.45f * light), amount));
                    }
                }
            }
        };
    }

    /** Puts the original pixels of a zone back, for eyes that a material must not cover. */
    static Op keep(Zone zone) {
        return (original, image) -> each(original, new Rect[0], (x, y) -> {
            if (in(zone, original.getRGB(x, y))) image.setRGB(x, y, original.getRGB(x, y));
        });
    }

    /** Puts back the darkest original pixels (eyes, mouths) after patterns were drawn over them. */
    static Op keepDark(float below, int colour, Rect... rects) {
        return (original, image) -> each(original, rects, (x, y) -> {
            if (luma(original.getRGB(x, y)) < below) image.setRGB(x, y, 0xFF000000 | colour);
        });
    }

    interface Pixel {
        void at(int x, int y);
    }

    /** Visits the opaque original pixels of the given faces, or of the whole texture when none are given. */
    private static void each(BufferedImage original, Rect[] rects, Pixel pixel) {
        var areas = rects.length == 0 ? new Rect[] {new Rect(0, 0, original.getWidth(), original.getHeight())} : rects;
        for (var r : areas)
            for (int y = r.v(); y < r.v() + r.h(); y++)
                for (int x = r.u(); x < r.u() + r.w(); x++)
                    if (original.getRGB(x, y) >>> 24 != 0) pixel.at(x, y);
    }

    static Map<Character, Integer> pal(Object... pairs) {
        var palette = new HashMap<Character, Integer>();
        for (int i = 0; i < pairs.length; i += 2) palette.put((Character) pairs[i], (Integer) pairs[i + 1]);
        return palette;
    }

    static Rect[] join(Rect[]... groups) {
        var all = new ArrayList<Rect>();
        for (var group : groups) all.addAll(List.of(group));
        return all.toArray(Rect[]::new);
    }

    // ---- Designs ---------------------------------------------------------------------------------------------

    /** A piece that sticks out of the vanilla model. Position is relative to the front face of the named part. */
    record Extra(String part, int x, int y, Map<Character, Integer> palette, String... rows) {
    }

    static final class Design {
        final String mob, name, title, place;
        final List<Op> colours = new ArrayList<>(), details = new ArrayList<>();
        final List<Extra> extras = new ArrayList<>();

        Design(String mob, String name, String title, String place) {
            this.mob = mob;
            this.name = name;
            this.title = title;
            this.place = place;
        }

        /** Recolouring that also suits the baby texture, whose layout differs. */
        Design colour(Op... ops) {
            colours.addAll(List.of(ops));
            return this;
        }

        /** Drawn on named faces of the adult texture only. */
        Design detail(Op... ops) {
            details.addAll(List.of(ops));
            return this;
        }

        Design extra(String part, int x, int y, Map<Character, Integer> palette, String... rows) {
            extras.add(new Extra(part, x, y, palette, rows));
            return this;
        }
    }

    private static final Zone ZOMBIE_SKIN = Zone.hue(70, 165, 0.12f);
    private static final Zone ZOMBIE_SHIRT = Zone.hue(165, 215, 0.12f);
    private static final Zone ZOMBIE_TROUSERS = Zone.hue(215, 300, 0.12f);
    private static final Zone ZOMBIE_BODY = (h, s, v) -> s >= 0.12f;
    /** Everything but the red eyes. */
    private static final Zone SPIDER_BODY = (h, s, v) -> !(s >= 0.8f && (h < 15 || h > 345));
    /** Everything but the few white pixels of the face. */
    private static final Zone ENDERMAN_BODY = (h, s, v) -> v < 0.9f;

    private static List<Design> designs() {
        var all = new ArrayList<Design>();
        creepers(all);
        zombies(all);
        skeletons(all);
        spiders(all);
        endermen(all);
        return all;
    }

    private static void creepers(List<Design> all) {
        Rect[] head = HEAD.sides(), body = CREEPER_BODY.sides(), legs = CREEPER_LEG.sides();
        Rect[] whole = join(head, body, legs);
        Rect face = HEAD.front();

        // Hides among cacti: ribbed and spiny, with a flower and two stubby arms.
        all.add(new Design("creeper", "desert", "kaktusový", "poušť")
            .colour(ramp(Zone.ALL, 0x0B2A14, 0x1F5A2A, 0x3E7F34, 0x5E9E3E, 0x86BE5A))
            .detail(ribs(3, 0x143F1E, 0.6f, whole), specks(0xECE8B8, 0.07f, 0.95f, 11, whole),
                keepDark(0.3f, 0x0A160C, face))
            .extra("head", 4, -2, pal('p', 0xF06FA8, 'P', 0xD9488A, 'y', 0xF6DA4A), ".pP.", "pPyP")
            .extra("body", 8, 1, pal('g', 0x5E9E3E, 'G', 0x2F6B2A), ".gG", ".gG", ".gG", "gGG", "gGg")
            .extra("body", -3, 5, pal('g', 0x5E9E3E, 'G', 0x2F6B2A), "Gg.", "Gg.", "GGg"));

        // Layered like the mesa cliffs it walks on.
        int[] mesa = {0xB55A2B, 0x8E3B2A, 0xD9C2A0, 0xC88A32, 0xA04F2E, 0x6E4A36, 0xB55A2B, 0xE0A860};
        all.add(new Design("creeper", "badlands", "vrstvený", "badlands")
            .colour(ramp(Zone.ALL, 0x1A0E0A, 0x6E2F1C, 0xB0552C, 0xD58A4A, 0xF0C690))
            .detail(strata(0, 12, mesa, head), strata(8, 12, mesa, body), strata(20, 12, mesa, legs),
                keepDark(0.3f, 0x1A0E0A, face))
            .extra("head", 2, -4, pal('b', 0x7A5A32, 'B', 0x5A3E20), "b.b..", ".bB.b", "..bB.", "..B.."));

        // Snow on its head, icicles under the chin.
        all.add(new Design("creeper", "snowy", "ledový", "sníh")
            .colour(ramp(Zone.ALL, 0x10202C, 0x4F7896, 0x8FB8D2, 0xCFE4F0, 0xF6FBFF))
            .detail(drip(0xFFFFFF, 2, 13, head), drip(0xFFFFFF, 1, 14, legs), fill(0xFFFFFF, 0xE4EEF4, 13, HEAD.top()),
                paint(CREEPER_BODY.front(), 0, 0, pal('i', 0xE4F6FF, 'I', 0xB8DCF0), "iI.i.Ii.", "i....I..", ".....i.."),
                paint(CREEPER_BODY.back(), 0, 0, pal('i', 0xE4F6FF, 'I', 0xB8DCF0), ".iI.i..I", ".i.....i", ".I......"),
                specks(0xFFFFFF, 0.05f, 0.8f, 15, body), keepDark(0.3f, 0x0C1620, face))
            .extra("head", -1, -2, pal('w', 0xFFFFFF, 'W', 0xDCE8F0), "..wwwwww..", "wwWwwwwWww"));

        // Overgrown: vines, a crown of leaves and one big flower.
        all.add(new Design("creeper", "jungle", "zarostlý", "džungle")
            .colour(ramp(Zone.ALL, 0x06150A, 0x174A1A, 0x2B7424, 0x58A62C, 0xA8D85A))
            .detail(patches(0x1C4A14, 0.25f, 2.6f, 0.6f, 14, whole), vines(0x8CD83E, 0x3F8F2A, 0.3f, 15, body),
                vines(0x8CD83E, 0x3F8F2A, 0.2f, 16, HEAD.left(), HEAD.right(), HEAD.back()),
                rise(0x2A5A1E, 2, 17, legs), keepDark(0.3f, 0x06150A, face))
            .extra("head", 0, -2, pal('l', 0x5FBE30, 'L', 0x2F7F22), ".lL..lL.", "lLlLlLLl")
            .extra("head", 5, -4, pal('r', 0xE0443C, 'R', 0xB42A2A, 'y', 0xF6DA4A), ".r.", "ryR", ".R."));

        // Half sunk in mud, wearing a lily pad.
        all.add(new Design("creeper", "swamp", "bahenní", "bažina")
            .colour(ramp(Zone.ALL, 0x0C120A, 0x2F3E26, 0x4E6036, 0x7C8A50, 0xB4BA84))
            .detail(rise(0x3A2A1A, 5, 16, body), rise(0x3A2A1A, 7, 17, legs), drip(0x4F8A3A, 1, 18, head),
                patches(0x4F8A3A, 0.14f, 2.4f, 0.6f, 19, body), keepDark(0.3f, 0x0C120A, face))
            .extra("head", 0, -1, pal('P', 0x3A9A3C, 'p', 0x226E2A), ".pPPPPPp")
            .extra("head", 3, -3, pal('w', 0xF6ECF2, 'W', 0xE8A8C8, 'y', 0xF6DA4A), ".w.", "WyW"));

        // Living stone with a dripstone spike and glowing lichen.
        all.add(new Design("creeper", "cave", "krápníkový", "jeskyně")
            .colour(ramp(Zone.ALL, 0x08080A, 0x2A2A30, 0x4A4A52, 0x6E6E78, 0x9C9CA6))
            .detail(paint(CREEPER_BODY.front(), 0, 1, pal('c', 0x16161A), "..c.....", "..cc....", "...c....", "...cc.c.", "....c.c.", "....cc.."),
                paint(CREEPER_BODY.back(), 0, 2, pal('c', 0x16161A), ".....c..", "....cc..", "....c...", "...cc..."),
                patches(0x7FD8B0, 0.1f, 2.2f, 0.85f, 21, join(body, legs)), specks(0xB8F0D4, 0.02f, 0.9f, 22, whole),
                keepDark(0.3f, 0x08080A, face))
            .extra("head", 3, -3, pal('d', 0xA88668, 'D', 0x7A5C48), ".d..", ".dD.", "dDDd")
            .extra("head", 0, -1, pal('d', 0xA88668), "d"));
    }

    private static void zombies(List<Design> all) {
        Rect[] hat = HAT.sides(), arms = ZOMBIE_ARM.sides(), legs = ZOMBIE_LEG.sides(), body = BODY.sides();
        Rect face = HEAD.front(), chest = BODY.front(), arm = ZOMBIE_ARM.front();

        // A wanderer: head cloth with a red cord, pale robe, rope belt, wrapped forearms.
        all.add(new Design("zombie", "desert", "poutník", "poušť")
            .colour(ramp(ZOMBIE_SKIN, 0x4A4420, 0x7A7238, 0xA39A54, 0xC8BE78),
                ramp(ZOMBIE_SHIRT, 0x7A6E54, 0xA89A78, 0xD0C4A0, 0xECE4C8),
                ramp(ZOMBIE_TROUSERS, 0x4A3826, 0x6B5236, 0x8E7250, 0xAE9270))
            .detail(fill(0xE8DEC0, 0xCDC2A0, 21, HAT.top(), HAT.back(), HAT.left(), HAT.right()),
                paint(HAT.front(), 0, 0, pal('C', 0xE8DEC0, 'c', 0xCDC2A0), "CCCCCCCC", "CcCCCcCC", "CCCCCCCC", "C......C", "C......C", "c......c", "c......c"),
                band(2, 1, 0x9E3A2E, 0x7A2A22, 22, hat),
                band(9, 1, 0x6B4A2A, 0x503620, 23, body), paint(chest, 5, 10, pal('b', 0x6B4A2A), "b", "b"),
                band(6, 1, 0xE8DEC0, 0xCDC2A0, 24, arms), band(8, 2, 0xE8DEC0, 0xCDC2A0, 25, arms),
                specks(0xD8C28A, 0.04f, 0.5f, 26, legs)));

        // Froze in its winter clothes: fur hat, fur-trimmed coat, icicles on the chin.
        var fur = pal('F', 0x6B4A2E, 'f', 0x553822, 'w', 0xF4F4F4, 'W', 0xD4DCE2);
        all.add(new Design("zombie", "snowy", "zmrzlý", "sníh")
            .colour(ramp(ZOMBIE_SKIN, 0x2A3E4C, 0x5E8296, 0x8FB4C6, 0xC2E0EC),
                ramp(ZOMBIE_SHIRT, 0x3A2616, 0x5E4026, 0x7E5A38, 0x9C744C),
                ramp(ZOMBIE_TROUSERS, 0x1E2430, 0x323C50, 0x48566E, 0x60708C))
            .detail(fill(0x6B4A2E, 0x553822, 31, HAT.top(), HAT.back()),
                paint(HAT.front(), 0, 0, fur, "FFFFFFFF", "FfFFFFfF", "wWwwWwwW", "f......f", "f......f", "f......f"),
                paint(HAT.left(), 0, 0, fur, "FFfFFFFF", "FFFFFfFF", "wwWwwWww", "FFfFF...", "FfFFF...", "FFFFf..."),
                paint(HAT.right(), 0, 0, fur, "FFFFfFFF", "FfFFFFFF", "wWwwWwww", "...FFfFF", "...FFFfF", "...fFFFF"),
                band(2, 1, 0xF4F4F4, 0xD4DCE2, 32, HAT.back()),
                band(0, 9, 0x7E5A38, 0x6A4A2C, 33, arms), band(9, 1, 0xF4F4F4, 0xD4DCE2, 34, arms),
                band(0, 2, 0xF4F4F4, 0xD4DCE2, 35, body), band(10, 2, 0xF4F4F4, 0xD4DCE2, 36, body),
                paint(chest, 3, 2, pal('s', 0x553822), "s", "s", "s", "s", "s", "s", "s", "s"),
                paint(face, 0, 7, pal('i', 0xE4F6FF, 'I', 0xB8DCF0), ".iI.iI.."),
                specks(0xF4FAFF, 0.05f, 0.8f, 37, legs)));

        // An explorer the jungle kept: pith helmet, khaki shirt, a vine across the chest.
        all.add(new Design("zombie", "jungle", "průzkumník", "džungle")
            .colour(ramp(ZOMBIE_SKIN, 0x10301A, 0x245A28, 0x3C8434, 0x62AA44),
                ramp(ZOMBIE_SHIRT, 0x5A4E2A, 0x857640, 0xA8985A, 0xC8BA7C),
                ramp(ZOMBIE_TROUSERS, 0x2E2A16, 0x4A4424, 0x666036, 0x847C4C))
            .detail(fill(0xE4DAB4, 0xCFC49A, 41, HAT.top()), band(0, 3, 0xE4DAB4, 0xCFC49A, 42, hat),
                band(3, 1, 0x6B5232, 0x503C22, 43, hat), paint(HAT.front(), 0, 0, pal(), "x......x"),
                paint(chest, 0, 0, pal('v', 0x3F9A2A, 'l', 0x8CD83E), "v.......", ".v......", ".lv.....", "...v....", "....vl..", "....v...", ".....v..", "......vl", ".......v"),
                paint(chest, 5, 2, pal('p', 0x857640), "pp"),
                patches(0x2C6A1E, 0.2f, 2.4f, 0.65f, 44, legs), patches(0x2C6A1E, 0.12f, 2.4f, 0.65f, 45, arms))
            .extra("head", -1, 3, pal('h', 0xCFC49A, 'H', 0xE4DAB4), "hHHHHHHHHh"));

        // Crawled out of the bog: mud to the waist, one eye grown over, a mushroom on the shoulder.
        all.add(new Design("zombie", "swamp", "bahenní", "bažina")
            .colour(ramp(ZOMBIE_SKIN, 0x1A2A22, 0x345246, 0x52786A, 0x7AA090),
                ramp(ZOMBIE_SHIRT, 0x2A2216, 0x4A3C28, 0x6A5840, 0x8A765A),
                ramp(ZOMBIE_TROUSERS, 0x1A1C10, 0x2E321E, 0x464C2E, 0x5E6640))
            .detail(rise(0x3A2A1A, 9, 51, legs), rise(0x3A2A1A, 3, 52, body), rise(0x3A2A1A, 3, 53, arms),
                drip(0x4F8A3A, 2, 54, HEAD.sides()), fill(0x4F8A3A, 0x3A6E2C, 55, HEAD.top()),
                paint(face, 4, 3, pal('g', 0x4F8A3A, 'G', 0x3A6E2C), ".gG.", "GggG", ".Gg."),
                patches(0x4F8A3A, 0.14f, 2.2f, 0.7f, 56, body))
            .extra("head", 1, -1, pal('P', 0x3A9A3C, 'p', 0x226E2A), "pPPPPp")
            .extra("arm", 0, -3, pal('m', 0xB8865E, 'M', 0x8E6040, 's', 0xE4DAC4), "mMm.", "MmmM", ".ss."));

        // A miner who never came back up: helmet with a lamp, braces, coal dust.
        all.add(new Design("zombie", "cave", "horník", "jeskyně")
            .colour(ramp(ZOMBIE_SKIN, 0x2E362E, 0x5C6A5C, 0x8A9A8A, 0xB6C4B4),
                ramp(ZOMBIE_SHIRT, 0x2A3038, 0x475260, 0x667486, 0x8896A8),
                ramp(ZOMBIE_TROUSERS, 0x1E2026, 0x33363E, 0x4A4E58, 0x646874))
            .detail(patches(0x16161A, 0.16f, 2.2f, 0.6f, 64, join(body, arms, HEAD.sides())),
                fill(0xE2B62A, 0xC89C1E, 61, HAT.top()), band(0, 3, 0xE2B62A, 0xC89C1E, 62, hat),
                band(3, 1, 0xA87E14, 0x8E6A10, 63, hat),
                paint(HAT.front(), 0, 0, pal('L', 0xFFF6C0, 'l', 0xFFE27A, 'k', 0x4A4A4A), "x......x", "..kLLk..", "..klLk.."),
                paint(chest, 0, 0, pal('s', 0x4A3A22, 'b', 0x8E6A10), ".s....s.", ".s....s.", ".s....s.", ".s....s.", ".s....s.", ".s....s.", ".s....s.", ".s....s.", ".s....s.", "ssbssbss"))
            .extra("head", -1, 3, pal('y', 0xA87E14), "y........y"));

        // Wrapped for the tomb, found inside desert pyramids.
        all.add(new Design("zombie", "mummy", "mumie", "pyramida")
            .colour(ramp(ZOMBIE_BODY, 0x5A4E36, 0x8E8060, 0xBCAE8A, 0xE0D6B4))
            .detail(wraps(0x6E6044, 0.75f, join(HEAD.sides(), body, arms, legs)),
                paint(face, 0, 3, pal('g', 0x4E7B36, 'G', 0x3E692D, 'd', 0x141414), ".gGgggG.", ".ddgGdd."),
                specks(0xC8B078, 0.04f, 0.6f, 71, legs))
            .extra("arm", 0, 12, pal('w', 0xE0D6B4, 'W', 0xBCAE8A), "w", "W", "w"));
    }

    private static void skeletons(List<Design> all) {
        Rect[] hat = HAT.sides();
        Rect face = HEAD.front(), ribs = BODY.front();

        // Desert rider: indigo head cloth and a sash across the ribs.
        var indigo = pal('B', 0x2E4A8A, 'b', 0x223868);
        all.add(new Design("skeleton", "desert", "jezdec", "poušť")
            .colour(ramp(Zone.ALL, 0x3A2C1A, 0x9A8456, 0xD2BE8E, 0xEEE2BC, 0xFBF6E0))
            .detail(specks(0x9A7E4A, 0.05f, 0.5f, 83),
                fill(0x2E4A8A, 0x223868, 81, HAT.top(), HAT.back()), band(0, 3, 0x2E4A8A, 0x223868, 82, hat),
                paint(HAT.right(), 0, 3, indigo, "...BbBB.", "....BBb.", "....bB..", ".....B.."),
                paint(HAT.front(), 0, 3, indigo, "B......b"),
                paint(ribs, 0, 0, indigo, "BB......", ".Bb.....", "..BB....", "...bB...", "....BB..", ".....Bb.", "......BB", ".......b"))
            .extra("head", 8, 3, indigo, "B", "b", "B"));

        // Outlaw of the mesa: hat with a brim and a red neckerchief.
        all.add(new Design("skeleton", "badlands", "psanec", "badlands")
            .colour(ramp(Zone.ALL, 0x2A1810, 0x8A5A40, 0xC49A78, 0xE6CCAE, 0xF8ECDA))
            .detail(fill(0x6B4526, 0x553418, 91, HAT.top()), band(0, 2, 0x6B4526, 0x553418, 92, hat),
                band(2, 1, 0x2A1A10, 0x1E120A, 93, hat), paint(HAT.front(), 0, 0, pal(), "x......x"),
                paint(ribs, 0, 0, pal('R', 0xB8322A, 'r', 0x8A2420), "RRrRRRRR", ".RRRrRR.", "..RrRR..", "...RR..."))
            .extra("head", -2, 3, pal('H', 0x6B4526, 'h', 0x553418), "hHHHHHHHHHHh")
            .extra("head", -2, 2, pal('h', 0x553418), "h..........h"));

        // The jungle grew through it: moss, a vine around the ribs, a flower in one eye.
        var vine = pal('v', 0x3F9A2A, 'l', 0x8CD83E);
        all.add(new Design("skeleton", "jungle", "zarostlý", "džungle")
            .colour(ramp(Zone.ALL, 0x141A10, 0x5E6A4A, 0x9CA884, 0xC8D0B0, 0xE8ECD8))
            .detail(patches(0x3D6B2A, 0.28f, 2.2f, 0.8f, 101),
                paint(face, 5, 3, pal('p', 0xF06FA8, 'P', 0xD9488A, 'y', 0xF6DA4A), ".p.", "PyP", ".p."),
                paint(ribs, 0, 1, vine, "......vl", "....vv..", "..vv....", "lv......", ".v......", "..vv....", "....vl..", ".....v.."),
                paint(BONE_ARM.front(), 0, 2, vine, "v.", ".v", "lv", "v.", ".v"),
                paint(BONE_LEG.front(), 0, 5, vine, ".v", "v.", "vl", ".v"))
            .extra("head", 1, -2, pal('l', 0x5FBE30, 'L', 0x2F7F22), ".l..L.", "lLl.lL"));

        // Lay in a geode so long that amethyst grew on it.
        var amethyst = pal('a', 0xC89CF4, 'A', 0x8A5CD0, 'd', 0x5E3A9A);
        all.add(new Design("skeleton", "cave", "krystalový", "jeskyně")
            .colour(ramp(Zone.ALL, 0x0C0C10, 0x34343C, 0x5A5A66, 0x868694, 0xB6B6C4))
            .detail(specks(0xE8E8F4, 0.04f, 0.8f, 111),
                paint(face, 0, 4, pal('e', 0x8A4CE0, 'E', 0xC89CF4), ".eE..Ee."),
                paint(face, 0, 0, amethyst, "aA......", "A......."),
                paint(ribs, 5, 2, amethyst, ".a", "aA", ".A"))
            .extra("head", 0, -3, amethyst, ".a..", "aA.a", "AdaA")
            .extra("body", 6, -1, amethyst, ".a.", "aAd"));
    }

    private static void spiders(List<Design> all) {
        Rect[] legs = {SPIDER_LEG.front(), SPIDER_LEG.back(), SPIDER_LEG.top(), new Rect(36, 0, 16, 2)};
        Rect back = SPIDER_ABDOMEN.top(), head = SPIDER_HEAD.top();

        // Desert tarantula: ringed legs and a dark arrow down its back.
        all.add(new Design("spider", "desert", "tarantule", "poušť")
            .colour(ramp(SPIDER_BODY, 0x2A1C10, 0x7A5A36, 0xB08C56, 0xD6BA84, 0xF0E0B4))
            .detail(rings(5, 2, 0x3E2A18, 0.85f, legs),
                paint(back, 0, 0, pal('d', 0x4A3220, 'D', 0x33200F), "....dd....", "...dDDd...", "....dd....", "..d.DD.d..", "...dDDd...", "....dd....", "..d.DD.d..", "...dDDd...", "....dd....", "...dDDd...", "....dd...."),
                paint(head, 0, 1, pal('d', 0x4A3220), "...dd...", "..d..d..")));

        // Snow spider with a frost star on its back.
        all.add(new Design("spider", "snowy", "sněžný", "sníh")
            .colour(ramp(SPIDER_BODY, 0x16222E, 0x5C7890, 0xA2BED0, 0xDCEAF2, 0xFFFFFF))
            .detail(specks(0xFFFFFF, 0.06f, 0.8f, 121), rings(8, 1, 0x5FA8E0, 0.7f, legs),
                paint(back, 0, 0, pal('b', 0x5FA8E0, 'B', 0x3E82C0), "....bb....", "..b.BB.b..", "...bBBb...", "b...BB...b", ".bb.BB.bb.", "...BBBB...", "...BBBB...", ".bb.BB.bb.", "b...BB...b", "...bBBb...", "..b.BB.b..", "....bb....")));

        // Warning colours: black with yellow rings and an hourglass.
        all.add(new Design("spider", "jungle", "jedovatý", "džungle")
            .colour(ramp(SPIDER_BODY, 0x050806, 0x121E14, 0x1E3020, 0x304A30, 0x4E6E48))
            .detail(rings(5, 2, 0xF2D21E, 0.95f, legs),
                paint(back, 0, 1, pal('y', 0xF2D21E, 'Y', 0xC8A410, 'r', 0xE0362A), "..yyYyyy..", "...yyYy...", "....yy....", "....rr....", "....rr....", "....yy....", "...yYyy...", "..yyyYyy..", "..........", ".y......y."),
                paint(head, 0, 1, pal('y', 0xF2D21E), "..y..y..")));

        // A walking rotten log: moss carpet and mushrooms on its back.
        all.add(new Design("spider", "swamp", "mechový", "bažina")
            .colour(ramp(SPIDER_BODY, 0x0E120A, 0x2E3620, 0x4C5632, 0x747C4C, 0xA6AA7A))
            .detail(patches(0x4F8A3A, 0.5f, 2.6f, 0.85f, 131, back, SPIDER_ABDOMEN.left(), SPIDER_ABDOMEN.right()),
                patches(0x4F8A3A, 0.25f, 2f, 0.8f, 132, head, SPIDER_NECK.top()),
                specks(0x6FAE48, 0.12f, 0.8f, 133, legs))
            .extra("abdomen", 1, 2, pal('m', 0xC89A6E, 'M', 0x8E6040), ".m.", "mMm", ".m.")
            .extra("abdomen", 6, 6, pal('r', 0xD0483A, 'w', 0xF4ECE4), "rw", "wr")
            .extra("abdomen", 3, 9, pal('m', 0xC89A6E, 'M', 0x8E6040), "mM"));

        // Never saw daylight: pale and almost see-through.
        all.add(new Design("spider", "cave", "bledý", "jeskyně")
            .colour(ramp(SPIDER_BODY, 0x4A3A3A, 0x9A8482, 0xCDB8B2, 0xE8DAD2, 0xF8F0EA))
            .detail(rings(5, 1, 0xD08E90, 0.7f, legs),
                paint(back, 0, 1, pal('p', 0xE0B0AE, 'P', 0xC88A8A), "....pp....", "...pppp...", "...pPPp...", "..ppPPpp..", "..pPPPPp..", "..ppPPpp..", "...pPPp...", "...pppp...", "....pp....")));
    }

    private static void endermen(List<Design> all) {
        Rect[] limbs = ENDER_LIMB.sides(), body = ENDER_BODY.sides(), head = HEAD.sides();
        Rect chest = ENDER_BODY.front(), limb = ENDER_LIMB.front();

        // Warped forest: glowing veins and a fungus on its head.
        var teal = pal('t', 0x1FA898, 'T', 0x45E6CC);
        all.add(new Design("enderman", "warped", "houbový", "warped les")
            .colour(ramp(ENDERMAN_BODY, 0x000404, 0x0E2E2C))
            .detail(paint(chest, 0, 0, teal, "........", ".t......", ".t...t..", ".Tt..t..", "..t.tT..", "..t.t...", "..tTt...", "...t....", "...t..t.", "...tt.T.", "....ttt.", ".....t.."),
                paint(ENDER_BODY.back(), 0, 1, teal, "....t...", "....tT..", ".t...t..", ".tt..t..", "..Tttt..", "...t....", "...t...."),
                paint(limb, 0, 4, teal, "t.", "t.", "T.", ".t", ".t", ".t", "..", "..", "t.", "tT", ".t", ".t", "..", "..", ".T", ".t", "t.", "t."),
                specks(0x45E6CC, 0.03f, 0.85f, 141, join(limbs, head)))
            .extra("head", 4, -3, pal('t', 0x14B49C, 'T', 0x0E8474, 'o', 0xF28A2A, 's', 0xD8E4D8), "tot.", "TtTt", ".s..")
            .extra("head", 0, -2, pal('t', 0x14B49C, 'T', 0x0E8474), "t.T", "T.t"));

        // Scorched in the Nether: cracks that glow like embers.
        var ember = pal('o', 0xE8501A, 'O', 0xFFB02E);
        all.add(new Design("enderman", "nether", "žhnoucí", "nether")
            .colour(ramp(ENDERMAN_BODY, 0x060202, 0x241412))
            .detail(paint(chest, 0, 0, ember, "........", "..o.....", "..oO....", "...O..o.", "...oO.o.", "....O.O.", ".o..oOo.", ".O...o..", ".oO.....", "..O.....", "..o....."),
                paint(ENDER_BODY.back(), 0, 2, ember, ".....o..", "....oO..", "....O...", "..o.o...", "..Oo....", "...o...."),
                paint(limb, 0, 6, ember, ".o", ".O", "o.", "o.", "..", "..", "..", "..", "o.", "O.", "Oo", ".o", "..", "..", "..", ".o", ".O", ".o"),
                paint(HEAD.front(), 6, 0, ember, "o.", "O.", ".o"),
                specks(0xE8501A, 0.02f, 0.85f, 151, join(limbs, head))));

        // Frost climbs up its legs and snow settles on its head.
        all.add(new Design("enderman", "snowy", "omrzlý", "sníh")
            .colour(ramp(ENDERMAN_BODY, 0x000306, 0x1A2636))
            .detail(rise(0xCFE8F6, 11, 161, limbs), drip(0xFFFFFF, 1, 162, head), fill(0xFFFFFF, 0xE4EEF4, 163, HEAD.top()),
                specks(0xDCEFFA, 0.07f, 0.85f, 164, body), specks(0xDCEFFA, 0.05f, 0.85f, 165, limbs))
            .extra("head", 0, -1, pal('w', 0xFFFFFF, 'W', 0xDCE8F0), "wwWwwwWw"));

        // Sand piles up on it wherever it stands still.
        all.add(new Design("enderman", "desert", "zavátý", "poušť")
            .colour(ramp(ENDERMAN_BODY, 0x040200, 0x2A2014))
            .detail(rise(0xD8BE84, 12, 171, limbs), rise(0xD8BE84, 2, 172, body), drip(0xD8BE84, 1, 173, head),
                specks(0xD8BE84, 0.06f, 0.8f, 174, body), specks(0xD8BE84, 0.04f, 0.8f, 175, head)));
    }

    /**
     * Every place drawn in two more ways, so each can be chosen on its own on the chooser page:
     * A characters (the designs above), B the body takes on the place's material (texture only),
     * C the body changes shape. Only the chosen ones will stay; none of these is written into the mod.
     */
    private static Map<String, List<Design>> approaches() {
        var other = new LinkedHashMap<String, List<Design>>();
        creeperOthers(other);
        zombieOthers(other);
        skeletonOthers(other);
        spiderOthers(other);
        endermanOthers(other);
        return other;
    }

    private static Design alt(String mob, String title) {
        return new Design(mob, "", title, "");
    }

    private static final int[] MESA = {0xB55A2B, 0x8E3B2A, 0xD9C2A0, 0xC88A32, 0xA04F2E, 0x6E4A36, 0xB55A2B, 0xE0A860};
    private static final Map<Character, Integer> ICE = pal('i', 0xBFE6FA, 'I', 0x7FC4EC, 'w', 0xF4FBFF);
    private static final Map<Character, Integer> AMETHYST = pal('a', 0xC89CF4, 'A', 0x8A5CD0, 'd', 0x5E3A9A);
    private static final Map<Character, Integer> VINE = pal('v', 0x3F9A2A, 'l', 0x8CD83E);
    private static final Map<Character, Integer> LEAF = pal('l', 0x5FBE30, 'L', 0x2F7F22, 'b', 0x7A5636, 'B', 0x4A3220);
    private static final Map<Character, Integer> ROCK = pal('k', 0x7A7A86, 'K', 0x4A4A52);
    private static final Map<Character, Integer> SHROOM = pal('m', 0xC89A6E, 'M', 0x8E6040, 'r', 0xC0392B, 'R', 0x962D22, 'w', 0xF4ECE4);

    private static void creeperOthers(Map<String, List<Design>> other) {
        Rect[] head = HEAD.sides(), body = CREEPER_BODY.sides(), legs = CREEPER_LEG.sides();
        Rect[] whole = join(head, body, legs);
        Rect face = HEAD.front(), chest = CREEPER_BODY.front(), spine = CREEPER_BODY.back();
        int[] sandstone = {0xD8C48C, 0xC2A86A, 0xE8DCAC, 0xB4964E, 0xDCCB96, 0xCDB67E};
        var cactus = pal('g', 0x5E9E3E, 'G', 0x2F6B2A, 's', 0xECE8B8);
        var crack = pal('c', 0x4A1E12);
        other.put("creeper/desert", List.of(
            alt("creeper", "pískovcový")
                .colour(ramp(Zone.ALL, 0x3A2C14, 0x9A8250, 0xCDB67E, 0xE6D8A6, 0xF6EEC8))
                .detail(strata(0, 31, sandstone, head), strata(8, 31, sandstone, body), strata(20, 31, sandstone, legs),
                    paint(chest, 0, 2, pal('c', 0x6E5A30), ".....c..", "....cc..", "....c...", "...cc...", "...c....", "...c...."),
                    paint(face, 0, 0, pal('c', 0x6E5A30), "c.......", "cc......"),
                    rise(0xF0E4B8, 3, 32, legs), specks(0x8A6E3A, 0.05f, 0.6f, 33, whole), keepDark(0.3f, 0x2A1E0C, face)),
            alt("creeper", "obří kaktus")
                .colour(ramp(Zone.ALL, 0x0B2A14, 0x1F5A2A, 0x3E7F34, 0x5E9E3E, 0x86BE5A))
                .detail(ribs(3, 0x143F1E, 0.6f, whole), specks(0xECE8B8, 0.07f, 0.95f, 11, whole), keepDark(0.3f, 0x0A160C, face))
                .extra("body", 8, -3, cactus, ".gGg.", ".gGg.", "sgGg.", ".gGg.", ".gGgs", ".gGg.", "gGGg.", "gGgg.")
                .extra("body", -4, 1, cactus, "gGg.", "gGg.", "gGgs", "gGg.", "gGGg", "ggGg")
                .extra("head", 1, -2, cactus, ".gGGg.", "gGgGGg")
                .extra("head", -1, 1, cactus, "s", ".", ".", ".", "s")
                .extra("head", 8, 3, cactus, "s", ".", ".", "s")
                .extra("head", 2, -4, pal('p', 0xF06FA8, 'P', 0xD9488A, 'y', 0xF6DA4A), ".pP.", "pPyP")
                .extra("body", 9, -5, pal('p', 0xF2D21E, 'P', 0xE89A1E), "pP", "Pp")
                .extra("body", -4, -1, pal('p', 0xE0443C, 'P', 0xB42A2A, 'y', 0xF6DA4A), "pyP", ".P.")));
        other.put("creeper/badlands", List.of(
            alt("creeper", "jílový")
                .colour(ramp(Zone.ALL, 0x2A120C, 0x7E3A22, 0xB4582E, 0xD27A44, 0xEAA56A))
                .detail(paint(chest, 0, 0, crack, "..c.....", "..c..c..", ".cc..c..", ".c..cc..", "cc..c...", "....c.cc", "...cc.c.", "..cc..c.", "..c..cc.", ".cc..c..", ".c...c.."),
                    paint(spine, 0, 1, crack, "....c...", "...cc...", "...c..c.", "..cc.cc.", "..c..c..", ".cc..c..", ".c...cc."),
                    paint(HEAD.left(), 0, 0, crack, "...c....", "..cc....", ".cc.....", ".c......"),
                    paint(HEAD.right(), 0, 3, crack, ".....c..", "....cc..", "....c...", "...cc..."),
                    rise(0xEAA56A, 2, 71, legs), keepDark(0.3f, 0x2A120C, face)),
            alt("creeper", "skalní věž")
                .colour(ramp(Zone.ALL, 0x1A0E0A, 0x6E2F1C, 0xB0552C, 0xD58A4A, 0xF0C690))
                .detail(strata(0, 12, MESA, head), strata(8, 12, MESA, body), strata(20, 12, MESA, legs), keepDark(0.3f, 0x1A0E0A, face))
                .extra("head", 0, -7, pal('o', 0xB55A2B, 'r', 0x8E3B2A, 'w', 0xD9C2A0, 'y', 0xC88A32), "..oooo..", ".rrrrrr.", "..wwww..", "...yy...", "...oo...", "..rrrr..", ".oooooo.")
                .extra("body", 8, 3, pal('g', 0xF2D21E, 'G', 0xC8A410), "g", "G")
                .extra("body", -1, 7, pal('g', 0xF2D21E, 'G', 0xC8A410), "G", "g")
                .extra("body", 8, 9, pal('g', 0xF2D21E), "g")));
        other.put("creeper/snowy", List.of(
            alt("creeper", "z ledu")
                .colour(ramp(Zone.ALL, 0x16305A, 0x2E5E9A, 0x5E9AD0, 0x9CCBEE, 0xDDF2FF))
                .detail(paint(chest, 0, 0, pal('w', 0xF4FBFF), "w.......", ".w......", ".ww.....", "...w....", "...w..w.", "....ww..", "....w...", "...w....", "..w....."),
                    paint(spine, 0, 2, pal('w', 0xF4FBFF), "......w.", ".....ww.", "....w...", "...ww...", "...w...."),
                    specks(0xFFFFFF, 0.05f, 0.9f, 72, whole), keepDark(0.3f, 0x0A1A36, face)),
            alt("creeper", "rampouchový")
                .colour(ramp(Zone.ALL, 0x10202C, 0x4F7896, 0x8FB8D2, 0xCFE4F0, 0xF6FBFF))
                .detail(drip(0xFFFFFF, 2, 13, head), specks(0xFFFFFF, 0.05f, 0.8f, 15, body), keepDark(0.3f, 0x0C1620, face))
                .extra("head", -1, -4, ICE, "..i....I..", ".iI.i..Ii.", ".IIiIi.IIw", "iIIiIIiIIi")
                .extra("body", 8, -1, ICE, "i..", "Ii.", "IIi", "Iw.", "i..")
                .extra("body", -3, 3, ICE, "..i", ".iI", "iII", ".wI", "..i")));
        other.put("creeper/jungle", List.of(
            alt("creeper", "bambusový")
                .colour(ramp(Zone.ALL, 0x10300E, 0x3A7A1E, 0x6AA82C, 0x9CCB44, 0xD2E88A))
                .detail(ribs(4, 0x2E5E18, 0.35f, whole),
                    band(3, 1, 0x2E5E18, 0x244C12, 73, body), band(4, 1, 0xC8E67A, 0xB4D666, 74, body),
                    band(8, 1, 0x2E5E18, 0x244C12, 75, body), band(9, 1, 0xC8E67A, 0xB4D666, 76, body),
                    band(2, 1, 0x2E5E18, 0x244C12, 77, legs), band(7, 1, 0x2E5E18, 0x244C12, 78, head),
                    paint(chest, 5, 5, LEAF, "l.", "lL", ".L"), keepDark(0.3f, 0x0A1E08, face)),
            alt("creeper", "masožravka")
                .colour(ramp(Zone.ALL, 0x06150A, 0x174A1A, 0x2B7424, 0x58A62C, 0xA8D85A))
                .detail(patches(0x1C4A14, 0.25f, 2.6f, 0.6f, 14, whole), keepDark(0.3f, 0x06150A, face))
                .extra("head", -3, -3, pal('r', 0xE0443C, 'R', 0xB42A2A), "....rR..Rr....", "..rRRRrrRRRr..", ".rRRrRRRRrRRr.", "rRr........rRr", "rRR........RRr",
                    ".rR........Rr.", ".rR........Rr.", "rRR........RRr", "rRr........rRr", ".rR........Rr.", "..r........r..")
                .extra("body", 8, 2, VINE, "v.", "vl", ".v", ".v", "v.", "v.")
                .extra("body", -2, 3, VINE, ".v", "lv", "v.", "v.", ".v")));
        other.put("creeper/swamp", List.of(
            alt("creeper", "slizový")
                .colour(ramp(Zone.ALL, 0x12300E, 0x2E6A22, 0x52A03A, 0x7CCB58, 0xB8F09A))
                .detail(paint(chest, 1, 2, pal('d', 0x2E6A22, 'D', 0x1E4E18), "dddddd", "dDDDDd", "dDDDDd", "dDDDDd", "dDDDDd", "dDDDDd", "dddddd"),
                    paint(chest, 0, 0, pal('w', 0xDCFFD0), "ww......", "w......."), paint(face, 0, 0, pal('w', 0xDCFFD0), "ww......", "w......."),
                    keepDark(0.3f, 0x0C2408, face)),
            alt("creeper", "mangrovový")
                .colour(ramp(Zone.ALL, 0x140C08, 0x3E2A1C, 0x6A4A30, 0x8E6A48, 0xB89468))
                .detail(ribs(2, 0x2A1A10, 0.45f, whole), patches(0x4F8A3A, 0.18f, 2.4f, 0.7f, 79, whole), keepDark(0.3f, 0x140C08, face))
                .extra("leg", -3, 3, LEAF, "..b........b..", ".bB........Bb.", "bB..........Bb")
                .extra("head", -2, -4, LEAF, "lLl......lLl", "LlL.b..b.LlL", ".lb......bl.", "..bB....Bb..")));
        other.put("creeper/cave", List.of(
            alt("creeper", "rudný")
                .colour(ramp(Zone.ALL, 0x08080A, 0x2A2A30, 0x4A4A52, 0x6E6E78, 0x9C9CA6))
                .detail(paint(chest, 0, 1, pal('r', 0xE0362A, 'R', 0xA01E1A, 'd', 0x4AEDD9, 'D', 0x2CB8A8, 'g', 0xF2D21E, 'G', 0xC8A410),
                        ".rR.....", ".Rr...d.", "......Dd", "........", "..gG....", "..Gg....", "......rR", ".dD...R.", ".Dd....."),
                    paint(HEAD.left(), 1, 1, pal('g', 0xF2D21E, 'G', 0xC8A410), "gG", "Gg"),
                    paint(HEAD.right(), 4, 4, pal('d', 0x4AEDD9, 'D', 0x2CB8A8), "dD", "Dd"),
                    paint(spine, 2, 3, pal('r', 0xE0362A, 'R', 0xA01E1A), "rR", "Rr"), keepDark(0.3f, 0x08080A, face)),
            alt("creeper", "ametystový")
                .colour(ramp(Zone.ALL, 0x0C0816, 0x2E2440, 0x4E4068, 0x76659A, 0xA898CC))
                .detail(paint(chest, 0, 2, AMETHYST, "...a....", "...aA...", "..aA....", "..A.....", "..Aa..a.", ".....aA.", ".....A.."), keepDark(0.3f, 0x0C0816, face))
                .extra("head", 0, -4, AMETHYST, "..a..A..", ".aA.aAd.", "aAdaAAda", "AAdAAdAA")
                .extra("body", 8, 0, AMETHYST, "a..", "Aa.", "AdA", "Ad.")
                .extra("body", -2, 5, AMETHYST, ".a", "aA", "dA")));
    }

    private static void zombieOthers(Map<String, List<Design>> other) {
        Rect[] head = HEAD.sides(), arms = ZOMBIE_ARM.sides(), legs = ZOMBIE_LEG.sides(), body = BODY.sides();
        Rect face = HEAD.front(), chest = BODY.front(), arm = ZOMBIE_ARM.front();
        var crack = pal('c', 0x3A2A16);
        other.put("zombie/desert", List.of(
            alt("zombie", "vyprahlý")
                .colour(ramp(ZOMBIE_SKIN, 0x4A3A22, 0x8A6E44, 0xB89A66, 0xD8C08E), ramp(ZOMBIE_SHIRT, 0x56645E, 0x82948C, 0xAEBCB2, 0xD2DCD2),
                    ramp(ZOMBIE_TROUSERS, 0x4A4658, 0x6E6A80, 0x928EA4, 0xB4B0C2))
                .detail(paint(face, 0, 1, crack, "..c.....", ".cc.....", ".c......"), paint(arm, 0, 5, crack, ".c..", ".cc.", "..c.", "..c."),
                    rise(0xD8C28A, 5, 81, legs), specks(0xD8C28A, 0.06f, 0.6f, 82, join(body, arms))),
            alt("zombie", "písečný")
                .colour(ramp(ZOMBIE_SKIN, 0x4A4420, 0x7A7238, 0xA39A54, 0xC8BE78), ramp(ZOMBIE_SHIRT, 0x8A744A, 0xB29A66, 0xD2BC88, 0xEADCB0),
                    ramp(ZOMBIE_TROUSERS, 0x7A6238, 0xA2884E, 0xC6AC70, 0xE2CE98))
                .detail(patches(0xE2CE98, 0.3f, 2.4f, 0.7f, 83, join(body, arms, legs)),
                    paint(chest, 2, 3, pal('b', 0xF0E8D0, 'd', 0x5A4A2A), "bbbb", "d..d", "bbbb", "d..d", "bbbb"))
                .extra("leg", -3, 9, pal('s', 0xE2CE98, 'S', 0xC6AC70), "...sSssSsSs...", ".sSsSSsSsSsSs.", "sSsSsSsSSsSsSs")
                .extra("body", 8, -4, pal('g', 0x5E9E3E, 'G', 0x2F6B2A, 's', 0xECE8B8), ".gG.", "sgG.", ".gG.", ".gGs", ".gG.")
                .extra("arm", -1, -2, pal('s', 0xE2CE98, 'S', 0xC6AC70), "sSs.", "SsSs")));
        other.put("zombie/snowy", List.of(
            alt("zombie", "omrzlý")
                .colour(ramp(ZOMBIE_SKIN, 0x2A3E4C, 0x5E8296, 0x8FB4C6, 0xC2E0EC), ramp(ZOMBIE_SHIRT, 0x1E3A44, 0x356270, 0x528A98, 0x7AB2C0),
                    ramp(ZOMBIE_TROUSERS, 0x22264A, 0x363C6E, 0x4E5690, 0x6C76B0))
                .detail(drip(0xFFFFFF, 2, 41, head), fill(0xFFFFFF, 0xE4EEF4, 42, HEAD.top()), drip(0xFFFFFF, 1, 43, body), drip(0xFFFFFF, 2, 44, arms),
                    rise(0xCFE8F6, 5, 45, legs), rise(0xCFE8F6, 4, 46, arms),
                    paint(face, 0, 7, pal('i', 0xE4F6FF, 'I', 0xB8DCF0), ".iI.iI.."), paint(face, 5, 4, pal('w', 0xE8F8FF, 'W', 0xA8D8F0), "wW"),
                    specks(0xF4FAFF, 0.06f, 0.8f, 47, join(body, legs))),
            alt("zombie", "ledovec")
                .colour(ramp(ZOMBIE_SKIN, 0x2A3E4C, 0x5E8296, 0x8FB4C6, 0xC2E0EC), ramp(ZOMBIE_SHIRT, 0x1E3A44, 0x356270, 0x528A98, 0x7AB2C0),
                    ramp(ZOMBIE_TROUSERS, 0x22264A, 0x363C6E, 0x4E5690, 0x6C76B0))
                .detail(patches(0xBFE6FA, 0.35f, 2.6f, 0.75f, 51, join(body, arms, legs)), drip(0xFFFFFF, 1, 52, head))
                .extra("head", 0, -3, ICE, ".i...I..", "iI.i.Iw.", "IiIwiIIi")
                .extra("arm", -1, -3, ICE, ".iw.", "iIIi", "IiiI")
                .extra("body", 7, -4, ICE, "...i.", "..iIw", ".iIIi", "iIiiI")
                .extra("arm", -1, 11, ICE, "iIiIi", "i.I.i", "..i..")
                .extra("leg", -1, 9, ICE, "IiiIwIIiiI", "iIIiIiiIIi", "IiIiIIiIwI")));
        other.put("zombie/jungle", List.of(
            alt("zombie", "mechový")
                .colour(ramp(ZOMBIE_SKIN, 0x10301A, 0x245A28, 0x3C8434, 0x62AA44), ramp(ZOMBIE_SHIRT, 0x2A3A1E, 0x46602E, 0x648442, 0x86A85E),
                    ramp(ZOMBIE_TROUSERS, 0x2A2416, 0x463C24, 0x625436, 0x80704C))
                .detail(patches(0x2C6A1E, 0.35f, 2.4f, 0.75f, 84), vines(0x8CD83E, 0x3F8F2A, 0.35f, 85, arms),
                    vines(0x8CD83E, 0x3F8F2A, 0.25f, 86, body), drip(0x3F8F2A, 1, 87, head)),
            alt("zombie", "rozkvetlý")
                .colour(ramp(ZOMBIE_SKIN, 0x10301A, 0x245A28, 0x3C8434, 0x62AA44), ramp(ZOMBIE_SHIRT, 0x5A4E2A, 0x857640, 0xA8985A, 0xC8BA7C),
                    ramp(ZOMBIE_TROUSERS, 0x2E2A16, 0x4A4424, 0x666036, 0x847C4C))
                .detail(patches(0x2C6A1E, 0.2f, 2.4f, 0.65f, 88, join(body, legs)))
                .extra("head", 1, -7, pal('p', 0xF06FA8, 'P', 0xD9488A, 'y', 0xF6DA4A, 'v', 0x3F9A2A), ".pPPp.", "pPyyPp", "pPyyPp", ".pPPp.", "..vv..", "..v...", "..vv..")
                .extra("arm", -2, -2, LEAF, ".lLl.", "lLLlL", ".lL..")
                .extra("body", 7, -2, LEAF, ".lLl.", "LlLLl", "..Ll.")
                .extra("arm", 0, 12, VINE, "v...", "vl..", ".v..", ".v..", "v...")));
        other.put("zombie/swamp", List.of(
            alt("zombie", "rašelinový")
                .colour(ramp(ZOMBIE_SKIN, 0x1E140C, 0x4A3420, 0x6E5034, 0x8E6E4C), ramp(ZOMBIE_SHIRT, 0x16140E, 0x2E2A1E, 0x464030, 0x5E5844),
                    ramp(ZOMBIE_TROUSERS, 0x120F0A, 0x241F16, 0x383124, 0x4C4434))
                .detail(fill(0xA8501E, 0x8A3E14, 91, HEAD.top()), drip(0xA8501E, 2, 92, head), patches(0x0E0C08, 0.15f, 2.2f, 0.6f, 93, join(body, arms, legs)),
                    specks(0x4F8A3A, 0.05f, 0.8f, 94, join(body, legs))),
            alt("zombie", "houbový")
                .colour(ramp(ZOMBIE_SKIN, 0x1A2A22, 0x345246, 0x52786A, 0x7AA090), ramp(ZOMBIE_SHIRT, 0x2A2216, 0x4A3C28, 0x6A5840, 0x8A765A),
                    ramp(ZOMBIE_TROUSERS, 0x1A1C10, 0x2E321E, 0x464C2E, 0x5E6640))
                .detail(patches(0x4F8A3A, 0.14f, 2.2f, 0.7f, 95, body), rise(0x3A2A1A, 5, 96, legs))
                .extra("head", -2, -4, SHROOM, "..rrRrrrrR..", ".rwrrrRrwrr.", "rrrRrwrrrrRr", "RrrrrrrRrrrr")
                .extra("arm", -2, 2, SHROOM, "mMm", ".Mm")
                .extra("body", 8, 5, SHROOM, "mMm", "Mm.")));
        other.put("zombie/cave", List.of(
            alt("zombie", "bledý")
                .colour(ramp(ZOMBIE_SKIN, 0x5A6460, 0x8E9A96, 0xBCC6C2, 0xE2EAE6), ramp(ZOMBIE_SHIRT, 0x34383C, 0x52585E, 0x727A80, 0x969EA4),
                    ramp(ZOMBIE_TROUSERS, 0x26262C, 0x3C3C44, 0x54545E, 0x6E6E7A))
                .detail(paint(face, 0, 3, pal('d', 0x101014), ".dd..dd.", ".dd..dd."),
                    paint(chest, 0, 0, pal('w', 0xD8D8E0), "w......w", ".w....w.", "..w..w..", "w..ww..."),
                    patches(0x7FD8B0, 0.1f, 2.2f, 0.85f, 97, join(body, arms, legs))),
            alt("zombie", "kamenný")
                .colour(ramp(ZOMBIE_SKIN, 0x2E362E, 0x5C6A5C, 0x8A9A8A, 0xB6C4B4), ramp(ZOMBIE_SHIRT, 0x26262C, 0x44444C, 0x64646E, 0x868692),
                    ramp(ZOMBIE_TROUSERS, 0x1E2026, 0x33363E, 0x4A4E58, 0x646874))
                .detail(paint(face, 4, 0, ROCK, "kKkK", "KkKk", "kKkk", "Kkk.", "kKK.", "kk.."), patches(0x4A4A52, 0.3f, 2.4f, 0.8f, 98, join(body, arms)))
                .extra("arm", -1, 8, ROCK, "kKkKkK", "KkKkKk", "kKkKkK", "KkkKkK", ".KkKk.")
                .extra("arm", 0, -3, ROCK, ".k..", ".Kk.", "kKKk")
                .extra("body", 8, -3, ROCK, ".k..", "kK..", "kKKk")));
        other.put("zombie/mummy", List.of(
            alt("zombie", "socha")
                .colour(ramp(ZOMBIE_BODY, 0x4A3A1C, 0x9A8250, 0xCDB67E, 0xE6D8A6))
                .detail(paint(chest, 1, 2, pal('h', 0x6E5A30), "h.hh.h", "hh..h.", "......", ".h.hh.", "h..h.h", "hh.h.."),
                    paint(face, 0, 3, pal('d', 0x2A1E0C), ".dd..dd.", ".dd..dd."), specks(0x8A6E3A, 0.05f, 0.6f, 102)),
            alt("zombie", "strážce hrobky")
                .colour(ramp(ZOMBIE_SKIN, 0x08080C, 0x1A1A22, 0x2C2C38, 0x44445A), ramp(ZOMBIE_SHIRT, 0x0E0E14, 0x1E1E28, 0x30303E, 0x48485A),
                    ramp(ZOMBIE_TROUSERS, 0xA89A78, 0xD0C4A0, 0xE8E0C8, 0xF8F4E4))
                .detail(band(0, 2, 0xE8B82A, 0xC8961A, 103, body), paint(chest, 0, 2, pal('t', 0x1FA8A0, 'g', 0xE8B82A), ".tgttgt.", "..gttg.."),
                    band(9, 1, 0xE8B82A, 0xC8961A, 104, body), band(8, 1, 0xE8B82A, 0xC8961A, 105, arms),
                    paint(face, 0, 4, pal('e', 0xF2D21E), ".ee..ee."))
                .extra("head", 0, -5, pal('k', 0x1A1A22, 'K', 0x2C2C38, 'g', 0xE8B82A), "k......k", "kK....Kk", "kK....Kk", "kKg..gKk", "kKK..KKk")));
    }

    private static void skeletonOthers(Map<String, List<Design>> other) {
        Rect[] head = HEAD.sides(), arms = BONE_ARM.sides(), legs = BONE_LEG.sides(), body = BODY.sides();
        Rect face = HEAD.front(), chest = BODY.front();
        var bone = pal('b', 0xD2BE8E, 'B', 0x9A8456, 's', 0x3A1E12);
        other.put("skeleton/desert", List.of(
            alt("skeleton", "vybělený")
                .colour(ramp(Zone.ALL, 0x4A4234, 0xB4AA96, 0xE2DCCC, 0xF6F2E8, 0xFFFFFF))
                .detail(paint(face, 0, 0, pal('c', 0x6E6654), "....c...", "...cc...", "...c...."), rise(0xD8BE84, 5, 111, legs), rise(0xD8BE84, 3, 112, arms),
                    specks(0xD8BE84, 0.05f, 0.7f, 113)),
            alt("skeleton", "štíří")
                .colour(ramp(Zone.ALL, 0x3A2C1A, 0x9A8456, 0xD2BE8E, 0xEEE2BC, 0xFBF6E0))
                .detail(specks(0x9A7E4A, 0.05f, 0.5f, 114))
                .extra("head", 8, -6, bone, "sBb....", "s.bBb..", "....bB.", ".....bB", ".....bB", ".....bB", "....bB.", "....bB.", "...bB..", "..bB...", ".bB....")
                .extra("arm", -1, 11, bone, ".B.", "bBb", "b.b")
                .extra("body", 7, 11, bone, ".B.", "bBb", "b.b")));
        other.put("skeleton/badlands", List.of(
            alt("skeleton", "jílový")
                .colour(ramp(Zone.ALL, 0x2A1810, 0x8A5A40, 0xC49A78, 0xE6CCAE, 0xF8ECDA))
                .detail(strata(0, 121, MESA, head), strata(8, 121, MESA, join(body, arms)), strata(20, 121, MESA, legs), keepDark(0.33f, 0x2A1810, face)),
            alt("skeleton", "rohatý")
                .colour(ramp(Zone.ALL, 0x2A1810, 0x8A5A40, 0xC49A78, 0xE6CCAE, 0xF8ECDA))
                .detail(specks(0x8A3A22, 0.06f, 0.6f, 122))
                .extra("head", -5, -2, pal('h', 0xE6CCAE, 'H', 0xC49A78, 'd', 0x8A5A40), "h................h", "hH..............Hh", ".hHh..........hHh.", "..dHHh......hHHd..", "....dH......Hd....")));
        other.put("skeleton/jungle", List.of(
            alt("skeleton", "kořenový")
                .colour(ramp(Zone.ALL, 0x140C06, 0x4A3220, 0x7A5636, 0xA27C52, 0xC8A677))
                .detail(ribs(2, 0x3A2616, 0.45f, join(head, body, arms, legs)), paint(face, 0, 1, pal('r', 0x3A2616), "..rr....", ".r..r...", "..rr...."),
                    paint(chest, 6, 1, LEAF, "lL", "L."), paint(BONE_ARM.front(), 0, 3, LEAF, "l.", "Ll"), keepDark(0.33f, 0x140C06, face)),
            alt("skeleton", "parohatý")
                .colour(ramp(Zone.ALL, 0x141A10, 0x5E6A4A, 0x9CA884, 0xC8D0B0, 0xE8ECD8))
                .detail(patches(0x3D6B2A, 0.2f, 2.2f, 0.8f, 131), paint(chest, 2, 3, pal('o', 0xE89A1E, 'O', 0xFFD24A), ".oo.", "oOOo", "oOOo", ".oo."))
                .extra("head", -3, -6, LEAF, "l.b........b.l", "Llb..b..b..blL", ".bB..b..b..Bb.", "..bB.b..b.Bb..", "...bBb..bBb...", "....bB..Bb....")
                .extra("arm", 0, 12, VINE, "v.", "vl", ".v", "v.")));
        var stone = pal('d', 0xA88668, 'D', 0x7A5C48);
        other.put("skeleton/cave", List.of(
            alt("skeleton", "zkamenělý")
                .colour(ramp(Zone.ALL, 0x0C0C10, 0x34343C, 0x5A5A66, 0x868694, 0xB6B6C4))
                .detail(specks(0xE8E8F4, 0.05f, 0.8f, 61), patches(0x7FD8B0, 0.13f, 2.2f, 0.85f, 62), drip(0xD8D8E4, 1, 63, head),
                    paint(face, 0, 1, pal('v', 0x1A1A20), ".....v..", "......v.", "......vv"), paint(chest, 2, 7, pal('w', 0xC8C8D0), "w..w", ".ww.", "w.w.")),
            alt("skeleton", "krápníkový")
                .colour(ramp(Zone.ALL, 0x1A120E, 0x4A382C, 0x7A5E4A, 0xA88668, 0xD2B494))
                .detail(paint(face, 0, 4, pal('o', 0xE8501A, 'O', 0xFFB02E), ".oO..Oo."), paint(chest, 0, 7, stone, "d..dD..d", ".d.DD.d.", "....d..."))
                .extra("head", -1, -4, stone, "d........d", "dD......Dd", ".dD....Dd.", "..d....d..")
                .extra("arm", -2, -3, stone, "..d.", ".dD.", "dDDd")
                .extra("body", 7, -3, stone, ".d..", ".Dd.", "dDDd")));
    }

    private static void spiderOthers(Map<String, List<Design>> other) {
        Rect[] legs = {SPIDER_LEG.front(), SPIDER_LEG.back(), SPIDER_LEG.top(), new Rect(36, 0, 16, 2)};
        Rect back = SPIDER_ABDOMEN.top(), head = SPIDER_HEAD.top();
        var chitin = pal('t', 0xB08C56, 'T', 0x7A5A36, 's', 0x2A1206);
        other.put("spider/desert", List.of(
            alt("spider", "písečný")
                .colour(ramp(SPIDER_BODY, 0x4A3A1E, 0xA89060, 0xD2BE8A, 0xEADCB0, 0xF8F0D4))
                .detail(paint(back, 0, 1, pal('d', 0xB89E66), ".dd....dd.", "d..dddd..d", "..........", ".ddd..ddd.", "d...dd...d", "..........", "..dddddd..", "dd......dd", "..........", ".dd.dd.dd."),
                    specks(0x8A6E3A, 0.06f, 0.6f, 141)),
            alt("spider", "štíří")
                .colour(ramp(SPIDER_BODY, 0x2A1C10, 0x7A5A36, 0xB08C56, 0xD6BA84, 0xF0E0B4))
                .detail(rings(5, 2, 0x3E2A18, 0.85f, legs))
                .extra("abdomen", 3, 12, chitin, ".tT.", ".tT.", ".Tt.", "tT..", "Tt..", ".tT.", "..ss")
                .extra("head", -2, -4, chitin, ".tT......Tt.", "tT.t....t.Tt", "tT........Tt", ".tT......Tt.")));
        other.put("spider/snowy", List.of(
            alt("spider", "polární")
                .colour(ramp(SPIDER_BODY, 0x3A4048, 0x8E98A2, 0xC8D0D8, 0xECF0F4, 0xFFFFFF))
                .detail(paint(back, 0, 1, pal('d', 0x4A525C, 'D', 0x2E343C), ".d......d.", "...dD.....", "......d...", ".D........", "....d..Dd.", "..d.......", "......D...", ".dD.....d.", "....d.....", "..D....d.."),
                    rings(16, 3, 0x2E343C, 0.9f, legs)),
            alt("spider", "ledový")
                .colour(ramp(SPIDER_BODY, 0x16222E, 0x5C7890, 0xA2BED0, 0xDCEAF2, 0xFFFFFF))
                .detail(specks(0xFFFFFF, 0.06f, 0.8f, 142))
                .extra("abdomen", -3, -2, ICE, "......i..I......", ".i....iI.Ii...i.", ".Ii..........iI.", "..I..........I..", "................", "iI............Ii", ".i............i.",
                    "................", "................", "iIi..........iIi", ".I............I.", "................", "..i..........i..", ".iI..........Ii.", ".I....i..i....I.", "......Ii.iI.....")));
        other.put("spider/jungle", List.of(
            alt("spider", "listový")
                .colour(ramp(SPIDER_BODY, 0x0E2A0E, 0x2A6A1E, 0x4A9A2C, 0x7CC444, 0xB8E67A))
                .detail(paint(back, 0, 0, pal('v', 0x1E4E16, 'l', 0xC8EE8A), "....vv....", "...lvvl...", ".v..vv..v.", "..v.vv.v..", "...vvvv...", ".v..vv..v.", "..v.vv.v..", "...vvvv...", ".v..vv..v.", "..v.vv.v..", "...vvvv...", "....vv...."),
                    rings(6, 1, 0x6A4A2A, 0.8f, legs)),
            alt("spider", "květinový")
                .colour(ramp(SPIDER_BODY, 0x3A1028, 0x8A2A5E, 0xD0589A, 0xF09AC6, 0xFFE0F0))
                .detail(paint(back, 3, 4, pal('y', 0xF6DA4A, 'Y', 0xE8A81E), ".yy.", "yYYy", "yYYy", ".yy."), rings(5, 2, 0x2F7F22, 0.9f, legs))
                .extra("abdomen", -4, -3, pal('p', 0xF09AC6, 'P', 0xD0589A, 'w', 0xFFE0F0), ".......pPPp.......", "..pPp..pwwP..pPp..", ".pPwPp.pPPp.pPwPp.", ".pPPp........pPPp.", "..pp..........pp..",
                    "..................", "pPp............pPp", "PwPp..........pPwP", "PwPp..........pPwP", "pPp............pPp", "..................", "..pp..........pp..", ".pPPp........pPPp.",
                    ".pPwPp.pPPp.pPwPp.", "..pPp..pwwP..pPp..", ".......pPPp.......")));
        other.put("spider/swamp", List.of(
            alt("spider", "bahenní")
                .colour(ramp(SPIDER_BODY, 0x120C08, 0x3A2A1C, 0x5E4630, 0x86684A, 0xB4946E))
                .detail(patches(0x2A1E12, 0.25f, 2.6f, 0.7f, 152), specks(0x7CCB3A, 0.08f, 0.9f, 151, back, head),
                    paint(back, 0, 2, pal('w', 0xD8C8A8), ".w........", "ww........", "..........", "......w...", ".......w..")),
            alt("spider", "rákosový")
                .colour(ramp(SPIDER_BODY, 0x0E120A, 0x2E3620, 0x4C5632, 0x747C4C, 0xA6AA7A))
                .detail(patches(0x4F8A3A, 0.5f, 2.6f, 0.85f, 131, back))
                .extra("abdomen", 1, 6, pal('r', 0x6FAE48, 'R', 0x3A6E2C, 'c', 0x6A4226, 'C', 0x4A2C16), "..c.....", ".cC..c..", ".Cc.cC..", "..r.Cc..", "..r..r..", ".rR..r..", ".R..rR..", "....R...", "....r...")
                .extra("abdomen", 0, 1, pal('P', 0x3A9A3C, 'p', 0x226E2A, 'w', 0xF6ECF2), ".pPp", "pPwP", "PPp.", ".p..")));
        other.put("spider/cave", List.of(
            alt("spider", "kamenný")
                .colour(ramp(SPIDER_BODY, 0x08080A, 0x2A2A30, 0x4A4A52, 0x6E6E78, 0x9C9CA6))
                .detail(patches(0x7FD8B0, 0.12f, 2.2f, 0.85f, 161, back, head), paint(back, 2, 2, pal('c', 0x16161A), "..c...", ".cc...", ".c..c.", "....cc", ".....c", "..c...", "..cc.."),
                    specks(0xC8C8D4, 0.04f, 0.8f, 162)),
            alt("spider", "ametystový")
                .colour(ramp(SPIDER_BODY, 0x0C0816, 0x2E2440, 0x4E4068, 0x76659A, 0xA898CC))
                .detail(rings(5, 1, 0xC89CF4, 0.9f, legs))
                .extra("abdomen", 1, 1, AMETHYST, "..a...A.", ".aA..aAd", "aAd..AdA", ".A.a..A.", "..aAa...", ".aAdAa..", "..AdA.a.", "...A.aAd", ".....AdA")));
    }

    private static void endermanOthers(Map<String, List<Design>> other) {
        Rect[] limbs = ENDER_LIMB.sides(), body = ENDER_BODY.sides(), head = HEAD.sides();
        Rect chest = ENDER_BODY.front(), limb = ENDER_LIMB.front();
        var teal = pal('t', 0x14B49C, 'T', 0x0E8474, 'o', 0xF28A2A);
        var fire = pal('o', 0xE8501A, 'O', 0xFFB02E, 'y', 0xFFE27A);
        var aurora = pal('g', 0x3AE08A, 't', 0x2AC8C8, 'v', 0x8A6AE8);
        var amber = pal('a', 0xE8A83A, 'A', 0xFFD880);
        other.put("enderman/warped", List.of(
            alt("enderman", "kůra")
                .colour(ramp(ENDERMAN_BODY, 0x0E0616, 0x3A2440))
                .detail(ribs(3, 0x1FA898, 0.55f, join(body, head)), ribs(2, 0x1FA898, 0.4f, limbs), specks(0x45E6CC, 0.03f, 0.85f, 171)),
            alt("enderman", "houbová hlava")
                .colour(ramp(ENDERMAN_BODY, 0x000404, 0x0E2E2C))
                .detail(specks(0x45E6CC, 0.04f, 0.85f, 172))
                .extra("head", -3, -5, teal, "....tttttt....", "..ttTtotttTt..", ".tTtttttTtott.", "ttottTtttttTtt", "TtttttttotttTT")
                .extra("arm", -1, 30, teal, "t.", "tT", ".t", ".T", "t.")
                .extra("body", 8, 30, teal, ".t", "Tt", "t.", "T.")));
        other.put("enderman/nether", List.of(
            alt("enderman", "čedičový")
                .colour(ramp(ENDERMAN_BODY, 0x08080A, 0x34343C))
                .detail(ribs(2, 0x5A5A66, 0.5f, join(body, head)), specks(0x4AC8F0, 0.03f, 0.9f, 173),
                    paint(chest, 0, 4, pal('s', 0x4AC8F0, 'S', 0x9AE6FF), "...sS...", "..sSSs..", "..sSSs..", "...Ss...")),
            alt("enderman", "plamenný")
                .colour(ramp(ENDERMAN_BODY, 0x060202, 0x241412))
                .detail(rise(0xE8501A, 8, 174, limbs), specks(0xFFB02E, 0.04f, 0.9f, 175))
                .extra("head", -1, -5, fire, "...o...O..", ".o.O..oO..", ".Oo.O.OyO.", "oOyOoOyyOo", "OyyOyOyyyO")
                .extra("arm", -1, -2, fire, "o.O", "OyO")
                .extra("body", 8, -2, fire, "O.o", "OyO")));
        other.put("enderman/snowy", List.of(
            alt("enderman", "polární záře")
                .colour(ramp(ENDERMAN_BODY, 0x02040C, 0x101A34))
                .detail(paint(chest, 0, 0, aurora, "g.......", "gg......", ".gt.....", "..tt....", "..tt...g", "...tv.gg", "...vv.g.", "....vvt.", "....vtt.", ".....t..", ".....tv.", "......v."),
                    paint(limb, 0, 3, aurora, "g.", "g.", ".t", ".t", "..", "..", "v.", "v.", ".v", "..", "..", ".g", ".g", "t.", "t."),
                    specks(0xFFFFFF, 0.03f, 0.9f, 176)),
            alt("enderman", "ledové drápy")
                .colour(ramp(ENDERMAN_BODY, 0x000306, 0x1A2636))
                .detail(rise(0xCFE8F6, 6, 177, limbs))
                .extra("head", -1, -4, ICE, ".i..I...i.", ".Ii.Ii.iI.", "iIiIIiIIiI", "IiIwIIiIwI")
                .extra("arm", -1, 30, ICE, "IiI", "I.I", "i.i")
                .extra("body", 7, 30, ICE, "IiI", "I.I", "i.i")
                .extra("arm", -1, -2, ICE, ".i.", "iIi")
                .extra("body", 7, -2, ICE, ".i.", "iIi")));
        other.put("enderman/desert", List.of(
            alt("enderman", "skleněný")
                .colour(ramp(ENDERMAN_BODY, 0x0A0600, 0x3E2A0E))
                .detail(paint(chest, 0, 0, amber, "a.......", "a.......", ".a......", ".aA.....", "..a.....", "........", "......a.", "......a.", ".....aA.", ".....a.."),
                    paint(limb, 0, 2, amber, "a.", "a.", "A.", "..", "..", "..", "..", ".a", ".a", ".A"), paint(HEAD.front(), 0, 0, amber, "aA......"),
                    specks(0xFFD880, 0.02f, 0.9f, 178)),
            alt("enderman", "písečný vír")
                .colour(ramp(ENDERMAN_BODY, 0x040200, 0x2A2014))
                .detail(rise(0xD8BE84, 6, 179, limbs))
                .extra("leg", -4, 18, pal('s', 0xE2CE98, 'S', 0xC6AC70), "....sSsS......", "......sSsSs...", "...sSsS.......", "..sS....sSsS..", ".....sSsSs....", ".sSsS.....sSs.",
                    "....sSsSsS....", "sSsS.....sSsSs", "..sSsSsSsSs...", "sSsSs...sSsSsS", ".sSsSsSsSsSsS.", "sSsSsSsSsSsSsS")));
    }

    /** What was chosen on the chooser page so far, by its letters: A designs(), B C approaches(), D E F secondRound(), G H I thirdRound(), J K L fourthRound(), M N O fifthRound(), P Q R sixthRound(), S T U seventhRound(), V W Y eighthRound(), then ninthRound() and tenthRound() (letters follow on in each place). X is never a letter: it means none of these. */
    private static final Map<String, String> KEPT = Map.ofEntries(
        Map.entry("creeper/desert", "BC"), Map.entry("creeper/badlands", "AC"), Map.entry("creeper/snowy", "CG"), Map.entry("creeper/jungle", "HJ"),
        Map.entry("creeper/swamp", "AG"), Map.entry("creeper/cave", "CI"),
        Map.entry("zombie/snowy", "CVW"), Map.entry("zombie/jungle", "UW"), Map.entry("zombie/swamp", "AJ"), Map.entry("zombie/cave", "AI"), Map.entry("zombie/mummy", "ADE"),
        Map.entry("skeleton/desert", "IL"), Map.entry("skeleton/badlands", "AB"), Map.entry("skeleton/jungle", "FG"), Map.entry("skeleton/cave", "AJ"),
        Map.entry("spider/desert", "GHI"), Map.entry("spider/snowy", "CE"), Map.entry("spider/jungle", "AD"), Map.entry("spider/swamp", "BE"), Map.entry("spider/cave", "CD"),
        Map.entry("enderman/warped", "AD"), Map.entry("enderman/nether", "JM"), Map.entry("enderman/snowy", "OP"), Map.entry("enderman/desert", "JN"));

    /**
     * Second round, for the places that do not have two chosen looks yet (a structure such as the pyramid
     * only gets small variations of its one look): D, E and F, each coming at the place from another side
     * than the first three did, mostly its animals, its buildings and its magic.
     */
    private static Map<String, List<Design>> secondRound() {
        var more = new LinkedHashMap<String, List<Design>>();
        creeperMore(more);
        zombieMore(more);
        skeletonMore(more);
        spiderMore(more);
        endermanMore(more);
        return more;
    }

    private static final Map<Character, Integer> GOLD = pal('g', 0xF2D21E, 'G', 0xC8A410);
    private static final Map<Character, Integer> SNOW = pal('w', 0xFFFFFF, 'W', 0xDCE8F0);
    private static final Map<Character, Integer> AURORA = pal('g', 0x3AE08A, 't', 0x2AC8C8, 'v', 0x8A6AE8);
    private static final Map<Character, Integer> SOUL = pal('c', 0x45E6FF, 'C', 0xC8FAFF, 't', 0x1A8AB0);
    private static final Map<Character, Integer> SCULK = pal('c', 0x29DFEB, 'C', 0x9FF8FF, 'd', 0x0E6A78);
    private static final Map<Character, Integer> BLOOM = pal('p', 0xF06FA8, 'P', 0xD9488A, 'y', 0xF6DA4A);
    private static final Map<Character, Integer> FEATHER = pal('r', 0xD0342A, 'R', 0x9A1E1A, 'b', 0x2A7AD0, 'B', 0x1A4E9A, 'y', 0xF2C21E, 'Y', 0xC89C1E);

    private static void creeperMore(Map<String, List<Design>> more) {
        Rect[] head = HEAD.sides(), body = CREEPER_BODY.sides(), legs = CREEPER_LEG.sides();
        Rect[] whole = join(head, body, legs);
        Rect face = HEAD.front(), chest = CREEPER_BODY.front(), spine = CREEPER_BODY.back(), foot = CREEPER_LEG.front();
        more.put("creeper/snowy", List.of(
            alt("creeper", "lední medvěd")
                .colour(ramp(Zone.ALL, 0x6E6A60, 0xB8B4A8, 0xE0DCD0, 0xF4F2EA, 0xFFFFFF))
                .detail(specks(0xCFC8B8, 0.08f, 0.5f, 201, whole), paint(foot, 0, 5, pal('c', 0x2A2A2E), "c.cc"), keepDark(0.3f, 0x1A1A1E, face))
                .extra("head", -1, -2, pal('w', 0xF4F2EA, 'd', 0x8A8478), "ww......ww", "wd......dw")
                .extra("body", 8, 9, pal('w', 0xF4F2EA, 'd', 0xD8D2C4), "w.", "wd", "w."),
            alt("creeper", "iglú")
                .colour(ramp(Zone.ALL, 0x8AA4BC, 0xC0D4E4, 0xDCE8F2, 0xF2F8FC, 0xFFFFFF))
                .detail(bricks(3, 4, 0x7AA0C4, 0.7f, whole), keepDark(0.3f, 0x1A2430, face))
                .extra("head", 0, -2, SNOW, "..wwWw..", ".wWwwwW."),
            alt("creeper", "polární záře")
                .colour(ramp(Zone.ALL, 0x02040C, 0x0A1228, 0x121E3C, 0x1C2C52, 0x2A3E6A))
                .detail(paint(chest, 0, 0, AURORA, "g.......", "gg.....t", ".gt...tt", "..tt..t.", "..tv.tt.", "...vvt..", "...vv...", "..vv...g", ".gv...gg", ".g...gt.", "gg..tt..", "g..tt..."),
                    paint(spine, 0, 0, AURORA, ".......g", "t.....gg", "tt...tg.", ".t..tt..", ".tt.vt..", "..tvv...", "...vv...", "g...vv..", "gg...vg.", ".tg...g.", "..tt..gg", "...tt..g"),
                    paint(HEAD.left(), 0, 1, AURORA, "g.......", ".gt.....", "..tv....", "...vv...", ".....vg.", "......gg"),
                    paint(HEAD.right(), 0, 1, AURORA, ".......g", ".....tg.", "....vt..", "...vv...", ".gv.....", "gg......"),
                    specks(0xFFFFFF, 0.04f, 0.95f, 203, whole), keepDark(0.3f, 0x7FE8C8, face))));
        var spots = pal('d', 0x2A1606, 'o', 0xB06A14);
        var fly = pal('y', 0xD8FF5A, 'Y', 0xFFFFB0);
        more.put("creeper/jungle", List.of(
            alt("creeper", "jaguáří")
                .colour(ramp(Zone.ALL, 0x4A2A08, 0x9A5E14, 0xD08E24, 0xEEB84A, 0xFADC8A))
                .detail(paint(chest, 0, 0, spots, ".dd...d.", "d.od.d.d", ".dd..dod", "......d.", "..dd....", ".d.od.dd", "..dd.d.o", ".....dd.", "dd......", "o.d..dd.", "dd..d.od", ".....dd."),
                    paint(spine, 0, 0, spots, "d...dd..", ".d.d.od.", "d...dd..", "..d.....", ".dod..dd", "..d..d.o", "......dd", ".dd.....", "d.od.d..", ".dd.d.od", ".....dd.", "d......."),
                    paint(HEAD.left(), 0, 0, spots, "..dd....", ".d.od..d", "..dd..d.", ".....d.o", "d.....dd", ".dd.....", "d.od..d.", ".dd....."),
                    paint(HEAD.right(), 0, 0, spots, "....dd..", "d..do.d.", ".d..dd..", "o.d.....", "dd.....d", ".....dd.", ".d..do.d", ".....dd."),
                    paint(foot, 0, 0, spots, "d..d", "....", ".dd.", "....", "d..."), keepDark(0.3f, 0x2A1606, face))
                .extra("head", 0, -2, pal('o', 0xD08E24, 'd', 0x2A1606, 'p', 0xF0B0A0), "od....do", "op....po")
                .extra("body", 8, 5, pal('o', 0xD08E24, 'd', 0x2A1606), "...d", "..od", "..o.", ".od.", "oo..", "d..."),
            alt("creeper", "chrámový")
                .colour(ramp(Zone.ALL, 0x1E2420, 0x4A524C, 0x6E7870, 0x929C94, 0xBCC4BC))
                .detail(bricks(4, 4, 0x2A302C, 0.75f, whole), patches(0x4F8A3A, 0.3f, 2.4f, 0.8f, 211, whole), vines(0x8CD83E, 0x3F8F2A, 0.25f, 212, body),
                    paint(chest, 2, 4, pal('g', 0xE8B82A, 'c', 0x2A302C), "cccc", "cggc", "cggc", "cccc"), keepDark(0.3f, 0x101412, face))
                .extra("head", 0, -1, LEAF, "lL..l.Ll"),
            alt("creeper", "světluškový")
                .colour(ramp(Zone.ALL, 0x020804, 0x0A2010, 0x123418, 0x1E4C22, 0x2E6A30))
                .detail(specks(0xD8FF5A, 0.06f, 1f, 213, whole), keepDark(0.3f, 0xD8FF5A, face))
                .extra("head", -3, 1, fly, "Y").extra("head", 10, -2, fly, "y").extra("head", 9, 5, fly, "y").extra("head", 2, -3, fly, "Y")
                .extra("body", -3, 4, fly, "y").extra("body", 10, 7, fly, "Y").extra("body", -2, 10, fly, "y")));
        var frog = pal('g', 0x62AA34, 'w', 0xF4F0D0, 'k', 0x101010);
        var wisp = pal('c', 0x7FF0E0, 'C', 0xD8FFF8, 't', 0x2AA8A0);
        more.put("creeper/swamp", List.of(
            alt("creeper", "žabí")
                .colour(ramp(Zone.ALL, 0x143010, 0x3A7A22, 0x62AA34, 0x8ED050, 0xC4F08A))
                .detail(paint(chest, 1, 3, pal('b', 0xE8E4B0, 'B', 0xD0CC96), "bbbbbb", "bBbbBb", "bbbbbb", "bbBbbb", "bbbbbb", "bBbbbB", "bbbbbb", ".bbbb."),
                    specks(0x2A5A1A, 0.08f, 0.8f, 221, join(head, legs)), paint(foot, 0, 5, pal('o', 0xE89A1E), "o.oo"), keepDark(0.3f, 0x0C2408, face))
                .extra("head", 0, -2, frog, "ggg..ggg", "gkw..wkg"),
            alt("creeper", "z bahenních cihel")
                .colour(ramp(Zone.ALL, 0x1E1610, 0x4A3A2C, 0x6E5A46, 0x8E7860, 0xB09A80))
                .detail(bricks(3, 4, 0x2A1E16, 0.75f, whole), rise(0x3F5A2A, 3, 222, legs), patches(0x4F8A3A, 0.12f, 2.2f, 0.7f, 223, body), keepDark(0.3f, 0x140E0A, face))
                .extra("head", 5, -3, pal('g', 0x4F8A3A, 'G', 0x2F6B2A), "g", "G", "g"),
            alt("creeper", "bludička")
                .colour(ramp(Zone.ALL, 0x040A0C, 0x0E2226, 0x18363A, 0x244C50, 0x386A6A))
                .detail(specks(0x7FF0E0, 0.04f, 1f, 224, whole), rise(0x7FF0E0, 2, 225, legs), keepDark(0.3f, 0x9FFFF0, face))
                .extra("head", 2, -5, wisp, "..c.", ".cC.", "cCCc", "cCCc", ".tt.")
                .extra("body", -3, 2, wisp, ".c", "cC", ".c")
                .extra("body", 9, 6, wisp, "c.", "Cc", "c.")));
        var bat = pal('b', 0x4A3226, 'B', 0x2E1E16, 'm', 0x6A4A38, 'p', 0xC88A8A);
        more.put("creeper/cave", List.of(
            alt("creeper", "netopýří")
                .colour(ramp(Zone.ALL, 0x0E0806, 0x2E1E16, 0x4A3226, 0x6A4A38, 0x8E6A52))
                .detail(specks(0x1A100A, 0.08f, 0.6f, 231, whole), keepDark(0.3f, 0x0A0604, face))
                .extra("head", -1, -4, bat, "b........b", "bB......Bb", "bpB....Bpb", "bpB....Bpb")
                .extra("body", -5, 0, bat, "..bBb", ".bmmB", "bmmmB", "bmBmB", "bB.bB", "b...b")
                .extra("body", 8, 0, bat, "bBb..", "Bmmb.", "Bmmmb", "BmBmb", "Bb.Bb", "b...b"),
            alt("creeper", "břidlicový")
                .colour(ramp(Zone.ALL, 0x08080C, 0x1E1E26, 0x34343E, 0x4E4E5A, 0x70707E))
                .detail(bricks(3, 4, 0x0C0C10, 0.8f, whole), paint(chest, 0, 3, pal('c', 0xF28A2A, 'C', 0xFFD27A), "...c....", "..cC....", "..c.c...", "....Cc..", ".....c.."),
                    keepDark(0.3f, 0xF28A2A, face)),
            alt("creeper", "sculkový")
                .colour(ramp(Zone.ALL, 0x020608, 0x061418, 0x0A2028, 0x103038, 0x1A4650))
                .detail(specks(0x29DFEB, 0.05f, 1f, 232, whole),
                    paint(chest, 0, 2, SCULK, "..d.....", ".dcd....", "..d...d.", ".....dCd", "......d.", "...d....", "..dcd...", "...d...."), keepDark(0.3f, 0x29DFEB, face))
                .extra("head", 0, -4, pal('t', 0x0E6A78, 'c', 0x29DFEB, 'k', 0x061418), "c......c", "t......t", "kt....tk", ".k....k.")));
    }

    private static void zombieMore(Map<String, List<Design>> more) {
        Rect[] head = HEAD.sides(), hat = HAT.sides(), arms = ZOMBIE_ARM.sides(), legs = ZOMBIE_LEG.sides(), body = BODY.sides();
        Rect face = HEAD.front(), chest = BODY.front();
        var chitin = pal('t', 0xB08C56, 'T', 0x7A5A36, 's', 0x2A1206);
        more.put("zombie/desert", List.of(
            alt("zombie", "štíří")
                .colour(ramp(ZOMBIE_SKIN, 0x4A3A22, 0x8A6E44, 0xB89A66, 0xD8C08E), ramp(ZOMBIE_SHIRT, 0x3A2412, 0x6A4420, 0x9A6A32, 0xC08E4A),
                    ramp(ZOMBIE_TROUSERS, 0x2A1A0E, 0x4A3018, 0x6A4826, 0x8A6236))
                .detail(band(3, 1, 0x3A2412, 0x2A1A0E, 301, body), band(6, 1, 0x3A2412, 0x2A1A0E, 302, body), band(9, 1, 0x3A2412, 0x2A1A0E, 303, body),
                    band(4, 1, 0x7A5A36, 0x5A3E22, 304, arms), band(8, 1, 0x7A5A36, 0x5A3E22, 305, arms))
                .extra("arm", -1, 11, chitin, "tTtTt.", "tT..tT", "t....t")
                .extra("body", 7, 11, chitin, ".tTtTt", "Tt..Tt", "t....t")
                .extra("head", 8, -5, chitin, "sTt..", "s.tT.", "...tT", "...tT", "..tT.", "..tT.", ".tT.."),
            alt("zombie", "terakotový")
                .colour(ramp(ZOMBIE_SKIN, 0x5A2E1A, 0x9A5632, 0xC47A4A, 0xE0A070), ramp(ZOMBIE_SHIRT, 0x8A3A1A, 0xB85A2A, 0xD8823E, 0xF0B060),
                    ramp(ZOMBIE_TROUSERS, 0x0E4A4A, 0x1A7A78, 0x2AA8A0, 0x5AD0C4))
                .detail(paint(chest, 0, 1, pal('w', 0xF4ECD8, 't', 0x1FA8A0, 'y', 0xF2C21E), "w..tt..w", ".w.yy.w.", "..wttw..", "t.twwt.t", "tytwwtyt", "t.twwt.t", "..wttw..", ".w.yy.w.", "w..tt..w"),
                    band(10, 1, 0xF4ECD8, 0xE0D4B8, 311, body), band(0, 1, 0xF4ECD8, 0xE0D4B8, 312, arms), band(3, 1, 0x1FA8A0, 0x178A84, 313, arms),
                    band(5, 1, 0xF4ECD8, 0xE0D4B8, 314, legs), band(6, 1, 0xF2C21E, 0xC89C1E, 315, legs)),
            alt("zombie", "přelud")
                .colour(ramp(ZOMBIE_SKIN, 0x6A8A9A, 0x9ABACA, 0xC4DCE8, 0xE8F6FC), ramp(ZOMBIE_SHIRT, 0x8A7A5A, 0xC0B088, 0xE4D8B0, 0xFAF2D8),
                    ramp(ZOMBIE_TROUSERS, 0x9A8A62, 0xC8B88A, 0xE8DCB4, 0xFAF4DC))
                .detail(band(3, 1, 0xFFFFFF, 0xE8F6FC, 323, body), band(7, 1, 0xFFFFFF, 0xE8F6FC, 324, body),
                    paint(face, 0, 4, pal('e', 0xFFFFFF), ".ee..ee."), dissolve(1, 321, legs), dissolve(6, 322, arms))));
        more.put("zombie/snowy", List.of(
            alt("zombie", "yetti")
                .colour(ramp(ZOMBIE_SKIN, 0x2A4A6A, 0x4A7AA0, 0x7AAACC, 0xB0D4EC), ramp(ZOMBIE_SHIRT, 0x8A9098, 0xC0C6CC, 0xE4E8EC, 0xFFFFFF),
                    ramp(ZOMBIE_TROUSERS, 0x7A8088, 0xB0B6BC, 0xD8DCE0, 0xF4F6F8))
                .detail(band(0, 9, 0xECEEF0, 0xD4D8DC, 331, arms), drip(0xFFFFFF, 3, 332, head), fill(0xECEEF0, 0xD4D8DC, 333, HEAD.top()),
                    specks(0xC0C6CC, 0.1f, 0.6f, 334, join(body, legs)), paint(face, 0, 6, pal('w', 0xFFFFFF), "..w..w.."))
                .extra("head", -1, -2, pal('h', 0xD8CDB0, 'H', 0xA89A78), "h........h", "hH......Hh"),
            alt("zombie", "sněhulák")
                .colour(ramp(ZOMBIE_BODY, 0x8AA4BC, 0xC8D8E6, 0xE8F0F6, 0xFFFFFF))
                .detail(fill(0xE08A1E, 0xC8741A, 341, join(head, new Rect[] {HEAD.top()})), ribs(2, 0xA85A12, 0.5f, head),
                    paint(face, 0, 2, pal('k', 0x2A1606, 'y', 0xFFD24A), ".kk..kk.", ".ky..yk.", "........", ".k.kk.k.", ".kykkyk.", "..k..k.."),
                    paint(chest, 3, 2, pal('k', 0x1A1A1E), "kk", "..", "..", "kk", "..", "..", "kk"), band(0, 12, 0x6B4A2A, 0x503620, 342, arms))
                .extra("head", 3, -2, pal('g', 0x4F8A3A, 'G', 0x2F6B2A), "gG", "G."),
            alt("zombie", "vánice")
                .colour(ramp(ZOMBIE_SKIN, 0x1A2A4A, 0x34507A, 0x5A80AA, 0x8AB4D8), ramp(ZOMBIE_SHIRT, 0x0A1020, 0x141E38, 0x1E2E52, 0x2C4270),
                    ramp(ZOMBIE_TROUSERS, 0x080C1A, 0x10182E, 0x182444, 0x24345E))
                .detail(paint(chest, 0, 1, pal('w', 0xFFFFFF, 'W', 0xBFE0F6), "..wwW...", ".w...W..", "w..ww.W.", "w.w..w.w", "W.w.ww.w", ".W.w...w", "..W.www.", "...W....", "....WWw."),
                    paint(face, 0, 4, pal('e', 0xBFF0FF), ".ee..ee."), specks(0xFFFFFF, 0.08f, 0.95f, 351, join(arms, legs)), dissolve(5, 352, legs))));
        var mask = pal('m', 0x8A5A2E, 'M', 0x5E3A1A, 'r', 0xD0342A, 'w', 0xF4ECD8, 'k', 0x140A04);
        more.put("zombie/jungle", List.of(
            alt("zombie", "pandí")
                .colour(ramp(ZOMBIE_SKIN, 0x8A8E88, 0xC4C8C0, 0xE6E8E2, 0xFFFFFF), ramp(ZOMBIE_SHIRT, 0x8A8E88, 0xC4C8C0, 0xE6E8E2, 0xFFFFFF),
                    ramp(ZOMBIE_TROUSERS, 0x0A0A0C, 0x1A1A1E, 0x2A2A30, 0x3E3E46))
                .detail(band(0, 12, 0x1E1E22, 0x2A2A30, 361, arms), band(0, 3, 0x1E1E22, 0x2A2A30, 362, body),
                    paint(face, 0, 3, pal('k', 0x1E1E22, 'w', 0xFFFFFF), ".kk..kk.", "kwk..kwk", ".k....k.", "...kk..."))
                .extra("head", -1, -2, pal('k', 0x1E1E22), "kk......kk", "kk......kk")
                .extra("arm", -2, 5, pal('g', 0x6AA82C, 'G', 0x3A7A1E, 'l', 0x9CCB44), ".g", "lG", ".g", ".g", ".G", ".g", ".g", ".G", ".g"),
            alt("zombie", "kamenný idol")
                .colour(ramp(ZOMBIE_BODY, 0x1E2420, 0x4A524C, 0x788278, 0xA8B0A8))
                .detail(bricks(4, 4, 0x2A302C, 0.6f, join(body, legs)),
                    paint(face, 0, 2, pal('c', 0x1A1E1A, 'g', 0x5AD0C4), "cc....cc", ".cc..cc.", ".gc..cg.", "...cc...", ".cccccc.", ".c.cc.c."),
                    paint(chest, 1, 2, pal('c', 0x1A1E1A), "c.cc.c", "cc..cc", ".c..c.", "cc..cc", "c.cc.c"),
                    patches(0x4F8A3A, 0.25f, 2.4f, 0.8f, 371, join(body, arms, legs)), vines(0x8CD83E, 0x3F8F2A, 0.2f, 372, arms)),
            alt("zombie", "šaman")
                .colour(ramp(ZOMBIE_SKIN, 0x10301A, 0x245A28, 0x3C8434, 0x62AA44), ramp(ZOMBIE_SHIRT, 0x10301A, 0x245A28, 0x3C8434, 0x62AA44),
                    ramp(ZOMBIE_TROUSERS, 0x2A5A14, 0x4A8A22, 0x6AB234, 0x9CD85A))
                .detail(paint(HAT.front(), 0, 0, mask, "MmmmmmmM", "mrrmmrrm", "mkkmmkkm", "mwwmmwwm", "mmmrrmmm", "mwkkkkwm", "mmwkkwmm", "MmmmmmmM"),
                    paint(chest, 0, 1, pal('w', 0xF4ECD8, 'r', 0xD0342A), "w......w", ".w....w.", "..wrrw..", "...rr..."),
                    band(0, 1, 0x6B4A2A, 0x503620, 381, legs), vines(0x9CD85A, 0x2A5A14, 0.7f, 382, legs), band(3, 1, 0xD0342A, 0x9A1E1A, 383, arms))
                .extra("head", 0, -3, FEATHER, "r.y.b.r.", "R.y.b.R.", "RrYyBbRr")));
        var cloth = pal('w', 0xE0D6B4, 'W', 0xBCAE8A);
        more.put("zombie/swamp", List.of(
            alt("zombie", "vodník")
                .colour(ramp(ZOMBIE_SKIN, 0x1A3A2A, 0x2E6A4A, 0x4A9A6E, 0x7ACA9A), ramp(ZOMBIE_SHIRT, 0x0E2A12, 0x1A4A1E, 0x2A6A2C, 0x3E8A3E),
                    ramp(ZOMBIE_TROUSERS, 0x3A1A12, 0x6A2A1E, 0x9A3E2A, 0xC0563A))
                .detail(fill(0x1A4A1E, 0x143A18, 391, HAT.top()), band(0, 3, 0x1A4A1E, 0x143A18, 392, hat), band(3, 1, 0xC0342A, 0x9A2A22, 393, hat),
                    paint(HAT.front(), 0, 0, pal(), "x......x"), band(0, 10, 0x2A6A2C, 0x1A4A1E, 394, arms),
                    paint(chest, 3, 0, pal('y', 0xE8B82A, 'k', 0x143A18), "kk", "yk", "kk", "yk", "kk", "yk", "kk"),
                    specks(0x9FE0F0, 0.05f, 0.9f, 396, join(body, arms, legs)))
                .extra("head", -1, 3, pal('h', 0x143A18, 'H', 0x1A4A1E), "hHHHHHHHHh")
                .extra("head", 9, 4, pal('r', 0xC0342A, 'y', 0xF2C21E), "r", "y", "r", "y"),
            alt("zombie", "kořenový")
                .colour(ramp(ZOMBIE_BODY, 0x140C08, 0x3E2A1C, 0x6A4A30, 0x9A7450))
                .detail(ribs(2, 0x2A1A10, 0.45f, join(head, body, arms, legs)), paint(face, 0, 3, pal('d', 0x0E0806, 'g', 0x8CD83E), ".dd..dd.", ".dg..gd."),
                    patches(0x4F8A3A, 0.15f, 2.4f, 0.7f, 401))
                .extra("leg", -3, 9, LEAF, "..b........b..", ".bB..b..b..Bb.", "bB..bB..Bb..Bb")
                .extra("arm", -2, -3, LEAF, ".lLl.", "lLLlL", ".lb..")
                .extra("body", 7, -3, LEAF, ".lLl.", "LlLLl", "..bl.")
                .extra("head", 3, -3, pal('g', 0x4F8A3A, 'G', 0x2F6B2A), "g.", "Gg", "G."),
            alt("zombie", "slizový")
                .colour(ramp(ZOMBIE_SKIN, 0x1E5A1E, 0x3A8A34, 0x5CBA4E, 0x8CE07A), ramp(ZOMBIE_SHIRT, 0x2E7A26, 0x4EA83E, 0x74CE5C, 0xA8F090),
                    ramp(ZOMBIE_TROUSERS, 0x256A20, 0x44983A, 0x68C056, 0x9AE888))
                .detail(paint(chest, 1, 2, pal('d', 0x2E6A22, 'D', 0x1E4E18), "dddddd", "dDDDDd", "dDDDDd", "dDDDDd", "dDDDDd", "dddddd"),
                    paint(face, 0, 3, pal('k', 0x143A12), ".kk..kk.", ".kk..kk.", "........", "..kkkk.."), paint(chest, 0, 0, pal('w', 0xDCFFD0), "ww......", "w......."))
                .extra("arm", 0, 12, pal('g', 0x74CE5C, 'G', 0x4EA83E), "gG.g", "g..G", "...g")
                .extra("body", 8, 12, pal('g', 0x74CE5C, 'G', 0x4EA83E), "g.Gg", "G..g", "g...")));
        var berries = pal('v', 0x3F9A2A, 'o', 0xF2A81E, 'O', 0xFFE27A);
        more.put("zombie/cave", List.of(
            alt("zombie", "pavučinový")
                .colour(ramp(ZOMBIE_SKIN, 0x2E362E, 0x5C6A5C, 0x8A9A8A, 0xB6C4B4), ramp(ZOMBIE_SHIRT, 0x2A2E32, 0x464C52, 0x646C74, 0x868E96),
                    ramp(ZOMBIE_TROUSERS, 0x1E2026, 0x33363E, 0x4A4E58, 0x646874))
                .detail(wraps(0xE8E8EC, 0.8f, join(body, arms)), paint(face, 0, 0, pal('w', 0xF0F0F4), "w...w..w", ".w.w..w.", "..w..w..", ".w.ww..."))
                .extra("arm", 1, 12, pal('w', 0xF0F0F4, 'k', 0x2A1E1A, 'r', 0xC0241A), ".w.", ".w.", "kkk", "krk", "k.k")
                .extra("head", 8, -2, pal('w', 0xF0F0F4), "w..", ".w.", "..w"),
            alt("zombie", "měděný")
                .colour(ramp(ZOMBIE_SKIN, 0x1A4A40, 0x2E7A68, 0x4AA88E, 0x7AD0B4), ramp(ZOMBIE_SHIRT, 0x7A3A1E, 0xB05A2E, 0xD88048, 0xF0AE7A),
                    ramp(ZOMBIE_TROUSERS, 0x5A2A16, 0x8A4424, 0xB26238, 0xD48A58))
                .detail(bricks(4, 4, 0x5A2A16, 0.55f, join(body, legs)), paint(chest, 0, 0, pal('r', 0x3A1A0E), "r......r", "........", "........", "r......r"),
                    patches(0x4AA88E, 0.2f, 2.4f, 0.85f, 411, join(body, arms, legs)), paint(face, 0, 4, pal('e', 0xFFE27A), ".ee..ee."))
                .extra("head", 3, -3, pal('c', 0xD88048, 'C', 0xB05A2E), "cC", "cC", "CC"),
            alt("zombie", "s révou")
                .colour(ramp(ZOMBIE_SKIN, 0x2E4A2E, 0x4E7A4A, 0x76A86A, 0xA4D094), ramp(ZOMBIE_SHIRT, 0x2A3A1E, 0x46602E, 0x648442, 0x86A85E),
                    ramp(ZOMBIE_TROUSERS, 0x3A2A1A, 0x5A4228, 0x7A5C3A, 0x9A7850))
                .detail(patches(0x6A9A2A, 0.3f, 2.4f, 0.75f, 421, join(body, arms)), fill(0x6A9A2A, 0x4E7A1E, 422, HEAD.top()), drip(0x6A9A2A, 2, 423, head),
                    paint(chest, 0, 1, pal('p', 0xF07AC8, 'P', 0xC8509A), "p.......", "Pp......", "......p.", ".....pP."))
                .extra("arm", 0, 12, berries, "v...", "vo..", ".v..", ".vO.", "v...")
                .extra("body", 9, 12, berries, ".v.", "ov.", ".v.", "Ov.")
                .extra("head", 0, -2, pal('p', 0xF07AC8, 'P', 0xC8509A, 'l', 0x6A9A2A), ".pP...p.", "lPlllpPl")));
        // The pyramid is a structure: one look, the mummy, and only small variations of it.
        Op bandages = ramp(ZOMBIE_BODY, 0x5A4E36, 0x8E8060, 0xBCAE8A, 0xE0D6B4), wrapped = wraps(0x6E6044, 0.75f, join(head, body, arms, legs));
        Op eyes = paint(face, 0, 3, pal('g', 0x4E7B36, 'G', 0x3E692D, 'd', 0x141414), ".gGgggG.", ".ddgGdd.");
        Rect[] nemes = {HAT.left(), HAT.right(), HAT.back()};
        more.put("zombie/mummy", List.of(
            alt("zombie", "faraon")
                .colour(bandages)
                .detail(wrapped, eyes, fill(0xE8B82A, 0xC8961A, 461, join(nemes, new Rect[] {HAT.top()})),
                    band(1, 1, 0x2A4E9A, 0x223E7A, 462, nemes), band(3, 1, 0x2A4E9A, 0x223E7A, 463, nemes),
                    band(5, 1, 0x2A4E9A, 0x223E7A, 464, nemes), band(7, 1, 0x2A4E9A, 0x223E7A, 465, nemes),
                    paint(HAT.front(), 0, 0, pal('y', 0xE8B82A, 'b', 0x2A4E9A), "ybyyyyby", "yb....by", "y......y", "b......b", "y......y", "b......b", "y......y", "b......b"),
                    band(0, 1, 0xE8B82A, 0xC8961A, 466, body), paint(chest, 0, 1, pal('t', 0x1FA8A0, 'g', 0xE8B82A), "gtgttgtg", ".gtggtg."))
                .extra("head", 3, -2, pal('g', 0xE8B82A, 'r', 0xC0342A), "gg", "rg"),
            alt("zombie", "rozmotaná")
                .colour(bandages)
                .detail(wrapped, eyes, patches(0x4E7B36, 0.28f, 2.6f, 0.95f, 471, join(arms, legs, body)))
                .extra("arm", -1, 12, cloth, "wW..", ".w..", ".W..", "w...")
                .extra("body", 9, 12, cloth, ".w", ".W", "w.", "w.")
                .extra("head", 8, 5, cloth, "w", "W", "w", "w"),
            alt("zombie", "prokletá")
                .colour(ramp(ZOMBIE_BODY, 0x2A2418, 0x524832, 0x7A6E50, 0xA0947A))
                .detail(wraps(0x2A2418, 0.75f, join(head, body, arms, legs)), paint(face, 0, 3, pal('c', 0x45E6CC, 'd', 0x0A1A18), ".dddddd.", ".cc..cc."),
                    paint(chest, 2, 2, pal('t', 0x1FA8A0), "t.tt", "tt.t", "....", ".tt.", "t..t"), specks(0x1FA8A0, 0.03f, 0.9f, 481))));
    }

    private static void skeletonMore(Map<String, List<Design>> more) {
        Rect[] arms = BONE_ARM.sides(), legs = BONE_LEG.sides();
        Rect face = HEAD.front(), chest = BODY.front(), arm = BONE_ARM.front(), leg = BONE_LEG.front();
        var snake = pal('s', 0x7A9A3A, 'S', 0x4E6E22, 'y', 0xD8C86A, 'k', 0x101010, 'r', 0xD0342A);
        var sun = pal('y', 0xFFD24A, 'o', 0xF28A1E);
        more.put("skeleton/desert", List.of(
            alt("skeleton", "se zmijí")
                .colour(ramp(Zone.ALL, 0x3A2C1A, 0x9A8456, 0xD2BE8E, 0xEEE2BC, 0xFBF6E0))
                .detail(paint(chest, 0, 1, snake, "......sS", "....sSy.", "..sSy...", "sSy.....", "Ss......", ".sSy....", "...sSy..", ".....sSs"),
                    paint(arm, 0, 2, snake, "s.", "S.", ".s", ".S", "s.", "S."), specks(0x9A7E4A, 0.05f, 0.5f, 501))
                .extra("head", 8, 3, snake, ".sSs", ".Sks", "sS.r", "S...", "s...")
                .extra("arm", -2, 9, snake, ".s", "sS", "S."),
            alt("skeleton", "zlacený")
                .colour(ramp(Zone.ALL, 0x3A2A08, 0x8A6A14, 0xC8A01E, 0xECCB3E, 0xFFF0A0))
                .detail(paint(face, 3, 0, pal('t', 0x1FA8A0, 'T', 0x45E6CC), "tT", "Tt"), paint(chest, 0, 0, pal('t', 0x1FA8A0, 'b', 0x2A4E9A), "tbtbtbtb", ".tbtbtb."),
                    band(5, 1, 0x1FA8A0, 0x178A84, 511, arms), band(8, 1, 0x2A4E9A, 0x223E7A, 512, legs), keepDark(0.33f, 0x1A1204, face))
                .extra("head", 1, -2, pal('g', 0xF2D21E, 'G', 0xC8A410, 't', 0x45E6CC), "g.t..g", "gGgGgG"),
            alt("skeleton", "sluneční")
                .colour(ramp(Zone.ALL, 0x0A0604, 0x241812, 0x3E2A20, 0x5A4032, 0x7A5A48))
                .detail(paint(face, 0, 0, sun, "...yy...", "..yooy..", "...yy..."), paint(face, 0, 4, pal('o', 0xFFB02E, 'O', 0xFFE27A), ".oO..Oo."),
                    paint(chest, 2, 2, sun, ".yy.", "yooy", "yooy", ".yy."), specks(0xF28A1E, 0.04f, 0.9f, 521))
                .extra("head", -2, -3, sun, "y....oo....y", ".y...yy...y.", "..y......y..")));
        var parrot = pal('r', 0xD0342A, 'R', 0x9A1E1A, 'y', 0xF2C21E, 'b', 0x2A7AD0, 'k', 0x101010);
        var paintPot = pal('r', 0xD0342A, 't', 0x1FA8A0, 'y', 0xF2C21E);
        more.put("skeleton/jungle", List.of(
            alt("skeleton", "s papouškem")
                .colour(ramp(Zone.ALL, 0x141A10, 0x5E6A4A, 0x9CA884, 0xC8D0B0, 0xE8ECD8))
                .detail(paint(chest, 0, 0, FEATHER, "rbyrbyrb", ".r.y.b.r"), band(3, 1, 0xF2C21E, 0xC89C1E, 531, arms), band(8, 1, 0x2A7AD0, 0x1A4E9A, 532, legs))
                .extra("head", -1, -4, FEATHER, "..r..y..b.", ".rR.yY.bB.", ".rR.yY.bB.", "rRryYybBb.")
                .extra("arm", -2, -5, parrot, ".rr.", "ykrR", ".rRb", ".rbb", "..b."),
            alt("skeleton", "bambusový")
                .colour(ramp(Zone.ALL, 0x10300E, 0x3A7A1E, 0x6AA82C, 0x9CCB44, 0xD2E88A))
                .detail(band(3, 1, 0x2E5E18, 0x244C12, 541, join(arms, legs)), band(4, 1, 0xC8E67A, 0xB4D666, 543, join(arms, legs)),
                    band(7, 1, 0x2E5E18, 0x244C12, 542, join(arms, legs)), band(8, 1, 0xC8E67A, 0xB4D666, 544, join(arms, legs)),
                    paint(chest, 6, 0, LEAF, "lL", "L."), keepDark(0.33f, 0x0A1E08, face))
                .extra("head", 2, -3, LEAF, "l..L", "Ll.l", ".Ll.")
                .extra("arm", -2, 3, LEAF, "lL", ".l"),
            alt("skeleton", "malovaný")
                .colour(ramp(Zone.ALL, 0x1A1410, 0x6A5A4A, 0xB0A090, 0xDCD0C0, 0xF8F0E4))
                .detail(paint(face, 0, 0, paintPot, "r.tyyt.r", ".r.tt.r.", "..r..r.."), paint(chest, 0, 0, paintPot, "r......r", ".t.yy.t.", "..r..r.."),
                    band(2, 1, 0xD0342A, 0x9A1E1A, 551, arms), band(4, 1, 0x1FA8A0, 0x178A84, 552, arms), band(6, 1, 0xF2C21E, 0xC89C1E, 553, arms),
                    band(3, 1, 0x1FA8A0, 0x178A84, 554, legs), band(9, 1, 0xD0342A, 0x9A1E1A, 555, legs), keepDark(0.33f, 0x1A1410, face))));
        var fossil = pal('b', 0xA89470, 'B', 0x7A6648);
        more.put("skeleton/cave", List.of(
            alt("skeleton", "fosilní")
                .colour(ramp(Zone.ALL, 0x1A120A, 0x4A3A28, 0x7A6648, 0xA89470, 0xD0C09A))
                .detail(paint(chest, 2, 2, pal('s', 0x3A2C1C), ".ss.", "s..s", "s.ss", "s...", ".sss"), specks(0x4A3A28, 0.06f, 0.6f, 561), keepDark(0.33f, 0x140C06, face))
                .extra("head", 0, -3, fossil, "...b....", "..bB.b..", ".bBBbBb.")
                .extra("arm", -1, -2, fossil, ".b", "bB")
                .extra("body", 8, -2, fossil, "b.", "Bb"),
            alt("skeleton", "zlatonosný")
                .colour(ramp(Zone.ALL, 0x08080C, 0x1E1E26, 0x34343E, 0x4E4E5A, 0x70707E))
                .detail(paint(chest, 0, 1, GOLD, "g.......", "Gg....g.", ".G...gG.", ".....G..", "..g.....", ".gG....g", ".G....gG"), paint(face, 0, 0, GOLD, "......gG", ".......g"),
                    paint(arm, 0, 4, GOLD, "g.", "G.", "..", ".g"), paint(leg, 0, 3, GOLD, ".g", ".G", "..", "..", "g."), paint(face, 0, 4, GOLD, ".gG..Gg.")),
            alt("skeleton", "s modrým plamenem")
                .colour(ramp(Zone.ALL, 0x04080C, 0x14242E, 0x2A4450, 0x4A6A78, 0x7A9AA8))
                .detail(paint(face, 0, 4, SOUL, ".cC..Cc."), paint(chest, 2, 3, SOUL, ".cc.", "cCCc", "cCCc", ".tt."))
                .extra("head", 1, -5, SOUL, "..c...", ".cC.c.", ".cCcC.", "cCCCCc", "tCCCCt")));
    }

    private static void spiderMore(Map<String, List<Design>> more) {
        Rect[] legs = {SPIDER_LEG.front(), SPIDER_LEG.back(), SPIDER_LEG.top(), new Rect(36, 0, 16, 2)};
        Rect back = SPIDER_ABDOMEN.top(), head = SPIDER_HEAD.top();
        more.put("spider/desert", List.of(
            alt("spider", "skarab")
                .colour(ramp(SPIDER_BODY, 0x04141E, 0x0E3A4A, 0x1A6A78, 0x2E9AA0, 0x6AD0C8))
                .detail(paint(back, 0, 0, pal('g', 0xE8B82A, 'G', 0xC8961A, 'd', 0x0A2A36), "gggggggggg", "....gG....", "....gG....", "d...gG...d", "....gG....", "....gG....", "d...gG...d",
                        "....gG....", "....gG....", "d...gG...d", ".d..gG..d.", "..ddGGdd.."),
                    paint(head, 0, 0, pal('g', 0xE8B82A), "..g..g..", "...gg..."), rings(5, 1, 0xE8B82A, 0.8f, legs)),
            alt("spider", "ornamentový")
                .colour(ramp(SPIDER_BODY, 0x4A1E0E, 0x9A4A22, 0xC87A3A, 0xE8A860, 0xF8D8A0))
                .detail(paint(back, 0, 0, pal('w', 0xF4ECD8, 't', 0x1FA8A0, 'b', 0x2A4E9A), "w...tt...w", ".w.t..t.w.", "..wt..tw..", ".ttwbbwtt.", "t..bwwb..t", "t..bwwb..t", "t..bwwb..t",
                        "t..bwwb..t", ".ttwbbwtt.", "..wt..tw..", ".w.t..t.w.", "w...tt...w"),
                    paint(head, 2, 2, pal('w', 0xF4ECD8, 't', 0x1FA8A0), "t..t", ".ww.", ".ww.", "t..t"), rings(8, 2, 0x1FA8A0, 0.85f, legs)),
            alt("spider", "kaktusový")
                .colour(ramp(SPIDER_BODY, 0x0B2A14, 0x1F5A2A, 0x3E7F34, 0x5E9E3E, 0x86BE5A))
                .detail(ribs(3, 0x143F1E, 0.6f, back, head), specks(0xECE8B8, 0.1f, 0.95f, 601, back, head), rings(4, 1, 0xECE8B8, 0.8f, legs))
                .extra("abdomen", 3, 4, BLOOM, ".pP.", "pyyP", "PyyP", ".Pp.")
                .extra("head", 3, 1, BLOOM, "pP", "Pp")));
        more.put("spider/snowy", List.of(
            alt("spider", "polární liška")
                .colour(ramp(SPIDER_BODY, 0x5A5E66, 0xA8AEB6, 0xD8DCE0, 0xF2F4F6, 0xFFFFFF))
                .detail(specks(0xC0C6CC, 0.15f, 0.6f, 611), paint(head, 0, 0, pal('k', 0x1A1A1E), "..k..k..", "........", "...kk..."))
                .extra("head", 0, -2, pal('w', 0xF2F4F6, 'p', 0xE8B0B0), "w......w", "wp....pw")
                .extra("abdomen", 2, 12, pal('w', 0xFFFFFF, 'W', 0xD8DCE0), "wWwwWw", ".wwWw.", ".wWww.", "..ww..", "..wW.."),
            alt("spider", "zasněžený")
                .detail(paint(back, 1, 1, SNOW, ".wwwwww.", "wwWwwwww", "wwwwwWww", "wWwwwwww", "wwwwWwww", "wwwwwwWw", "wWwwwwww", ".wwwWww."),
                    paint(head, 2, 1, SNOW, ".ww.", "wwWw", "wWww", ".ww."), specks(0xFFFFFF, 0.12f, 0.95f, 621, legs)),
            alt("spider", "polární záře")
                .colour(ramp(SPIDER_BODY, 0x02040C, 0x0A1228, 0x121E3C, 0x1C2C52, 0x2A3E6A))
                .detail(paint(back, 0, 0, AURORA, "g........t", "gg......tt", ".gt....tv.", "..tt..tv..", "..tv.vv...", "...vvv....", "...vv.....", "..vvg.....", ".gvg..gt..", ".g...gtt..", "gg..tt....", "g..tt....."),
                    specks(0xFFFFFF, 0.05f, 0.95f, 631), rings(6, 1, 0x3AE08A, 0.9f, legs))));
        var wing = new String[] {"..kkkk...", ".kbbcbkk.", "kbcbbbbbk", "kbbbwbbck", "kbcbbbbbk", ".kbbbbcbk", "..kkbbbbk", "...kkkkkk", "..kBBBBBk", ".kBcBBBk.", ".kBBBwBk.", "..kBBBk..", "...kkk..."};
        var morpho = pal('b', 0x2A8AF0, 'B', 0x1A5AC0, 'k', 0x0A0A14, 'w', 0xE8F4FF, 'c', 0x7AD0FF);
        more.put("spider/jungle", List.of(
            alt("spider", "šípová žába")
                .colour(ramp(SPIDER_BODY, 0x061A4A, 0x0E3A9A, 0x1A62D8, 0x3E92F4, 0x8AC4FF))
                .detail(paint(back, 0, 0, pal('k', 0x0A0A14), ".kk....k..", "k..k..kk..", ".kk.....k.", "....kk....", "k..k..k.kk", ".k..kk..k.", "....k.....", ".kk....kk.", "k..k..k..k", ".kk...kk..", "....kk....", "..k....k.."),
                    paint(head, 0, 0, pal('k', 0x0A0A14), ".k....k.", "...kk...", ".k....k."), rings(4, 2, 0x0A0A14, 0.9f, legs)),
            alt("spider", "kůra")
                .colour(ramp(SPIDER_BODY, 0x140C06, 0x3E2A1A, 0x6A4A2E, 0x8E6A46, 0xB89468))
                .detail(ribs(2, 0x2A1A10, 0.5f, back, head), patches(0x4F8A3A, 0.3f, 2.4f, 0.85f, 641, back, head),
                    paint(back, 3, 4, pal('r', 0x2A1A10, 'R', 0x4A3220), ".rr.", "rRRr", "rRRr", ".rr."))
                .extra("abdomen", 7, 1, SHROOM, "mMm", ".M.")
                .extra("abdomen", 1, 9, LEAF, "lL", ".l"),
            alt("spider", "motýlí")
                .colour(ramp(SPIDER_BODY, 0x04060E, 0x0E1428, 0x1A2444, 0x2A3A66, 0x44588E))
                .extra("abdomen", -9, -2, morpho, wing)
                .extra("abdomen", 10, -2, morpho, flip(wing))));
        var frog = pal('g', 0x62AA34, 'w', 0xF4F0D0, 'k', 0x101010);
        more.put("spider/swamp", List.of(
            alt("spider", "žabí")
                .colour(ramp(SPIDER_BODY, 0x143010, 0x3A7A22, 0x62AA34, 0x8ED050, 0xC4F08A))
                .detail(paint(back, 0, 0, pal('b', 0xE8E4B0, 'd', 0x2A5A1A), "...b..b...", "...b..b...", "..b....b..", "..b.dd.b..", "..b....b..", "..b.dd.b..", "..b....b..", "..b.dd.b..", "...b..b...",
                        "...b..b...", "....bb....", "....bb...."),
                    rings(6, 2, 0x2A5A1A, 0.8f, legs))
                .extra("head", -1, 1, frog, "gg......gg", "kw......wk"),
            alt("spider", "leknínový")
                .colour(ramp(SPIDER_BODY, 0x0E120A, 0x2E3620, 0x4C5632, 0x747C4C, 0xA6AA7A))
                .extra("abdomen", -1, 0, pal('P', 0x3A9A3C, 'p', 0x226E2A, 'l', 0x5ABE5A), "...pPPPPp...", ".pPPPPPPPPp.", "pPPlPPPPPPPp", "pPPPPPPPPlPp", "pPPPPPPPPPPp", "pPlPPPPPPPPp",
                    "pPPPPPPPPPPp", "pPPPPP.PPPPp", ".pPPP..PPPp.", "..pPp..pPp..")
                .extra("abdomen", 3, 2, pal('w', 0xF6ECF2, 'W', 0xE8A8C8, 'y', 0xF6DA4A), ".wW.", "wyyW", "WyyW", ".Ww."),
            alt("spider", "muchomůrka")
                .colour(ramp(SPIDER_BODY, 0x2A1E12, 0x6A5236, 0xA08660, 0xCDB894, 0xECE0C4))
                .detail(paint(back, 0, 0, SHROOM, "..rrRrrr..", ".rrwwrrrr.", "rrrwwrrRrr", "rRrrrrrrrr", "rrrrrrwwrr", "rrwrrrwwrr", "rrrrrRrrrr", "rRrrrrrrwr", "rrrwwrrrrr", ".rrwwrrRr.", "..rrrrrr..", "...rRrr..."))
                .extra("abdomen", -1, 2, SHROOM, "r", "R", "r", "r", "r", "R", "r")
                .extra("abdomen", 10, 2, SHROOM, "r", "r", "R", "r", "r", "r", "R")));
        var stone = pal('d', 0xA88668, 'D', 0x7A5C48);
        more.put("spider/cave", List.of(
            alt("spider", "svítící")
                .colour(ramp(SPIDER_BODY, 0x021418, 0x06343A, 0x0E5A60, 0x1A8A8A, 0x3EC8BE))
                .detail(specks(0xB8FFF0, 0.08f, 1f, 651), paint(back, 2, 2, pal('c', 0xB8FFF0, 'C', 0x6AF0DC), "c....C", "......", "..cC..", "..Cc..", "......", "C....c", "......", "..c..."),
                    rings(5, 1, 0x6AF0DC, 0.9f, legs)),
            alt("spider", "krápníkový")
                .colour(ramp(SPIDER_BODY, 0x1A120E, 0x4A382C, 0x7A5E4A, 0xA88668, 0xD2B494))
                .detail(specks(0x4A382C, 0.08f, 0.6f, 661))
                .extra("abdomen", 1, 1, stone, "..d.....", ".dDd..d.", ".dDd.dDd", "..d..dDd", "......d.", ".d......", "dDd..d..", "dDd.dDd.", ".d..dDd.", ".....d.."),
            alt("spider", "sculkový")
                .colour(ramp(SPIDER_BODY, 0x020608, 0x061418, 0x0A2028, 0x103038, 0x1A4650))
                .detail(paint(back, 0, 0, SCULK, "..d.......", ".dcd...d..", "..d...dCd.", ".......d..", "...d......", "..dcd.....", "...d...d..", "......dcd.", ".d.....d..", "dCd.......", ".d...d....", "....dcd..."),
                    specks(0x29DFEB, 0.05f, 1f, 671, head), rings(7, 1, 0x29DFEB, 0.9f, legs))));
    }

    private static void endermanMore(Map<String, List<Design>> more) {
        Rect[] limbs = ENDER_LIMB.sides(), body = ENDER_BODY.sides(), head = HEAD.sides();
        Rect chest = ENDER_BODY.front(), limb = ENDER_LIMB.front();
        var twist = pal('t', 0x14B49C, 'T', 0x0E8474, 'l', 0x45E6CC);
        more.put("enderman/warped", List.of(
            alt("enderman", "s výhonky")
                .colour(ramp(ENDERMAN_BODY, 0x000404, 0x0E2E2C))
                .detail(specks(0x45E6CC, 0.03f, 0.85f, 701), paint(limb, 0, 0, twist, "t.", ".t", ".t", "t.", "t.", ".T", ".t", "t.", "T.", ".t", ".t", "t."))
                .extra("arm", -2, -12, twist, ".t..", ".T..", "t...", "t.l.", ".t..", ".T..", "..t.", "..T.", ".t..", "lt..", ".T..", ".t..")
                .extra("body", 8, -10, twist, "..t.", "..T.", ".t..", ".t.l", "..t.", "..T.", ".t..", ".T..", "..tl", "..t."),
            alt("enderman", "z warped kmene")
                .colour(ramp(ENDERMAN_BODY, 0x0E3A38, 0x1A5A56))
                .detail(ribs(2, 0x0A2A2A, 0.6f, join(body, head, limbs)), paint(chest, 2, 3, pal('o', 0xF28A2A, 'O', 0xFFD27A), ".oo.", "oOOo", "oOOo", ".oo."),
                    paint(limb, 0, 10, pal('o', 0xF28A2A, 'O', 0xFFD27A), "oO", "Oo"), band(15, 1, 0x4A1E5A, 0x3A164A, 702, limbs), band(11, 1, 0x4A1E5A, 0x3A164A, 703, body)),
            alt("enderman", "spórový")
                .colour(ramp(ENDERMAN_BODY, 0x000404, 0x0A2422))
                .detail(specks(0x45E6CC, 0.08f, 0.95f, 711), rise(0x1FA898, 5, 712, limbs))
                .extra("head", -2, -2, twist, "l").extra("head", 9, 1, twist, "t").extra("head", 3, -3, twist, "t").extra("body", -4, 3, twist, "t")
                .extra("body", 11, 8, twist, "l").extra("arm", -2, 20, twist, "l").extra("body", 10, 22, twist, "t").extra("arm", -1, 33, twist, "t")));
        var crimson = pal('r', 0xB0202A, 'R', 0xE84A4A);
        more.put("enderman/nether", List.of(
            alt("enderman", "karmínový")
                .colour(ramp(ENDERMAN_BODY, 0x0A0002, 0x2E0A10))
                .detail(paint(chest, 0, 0, crimson, ".r......", ".r...r..", ".Rr..r..", "..r.rR..", "..r.r...", "..rRr...", "...r....", "...r..r.", "...rr.R.", "....rrr.", ".....r.."),
                    paint(limb, 0, 4, crimson, "r.", "r.", "R.", ".r", ".r", ".r", "..", "..", "r.", "rR", ".r", ".r"), specks(0xE84A4A, 0.03f, 0.9f, 721))
                .extra("arm", -1, 30, crimson, "r.", "rR", ".r", ".R", "r.", "r.")
                .extra("body", 8, 30, crimson, ".r", "Rr", "r.", "R.", ".r")
                .extra("head", 1, -3, pal('r', 0xB0202A, 'R', 0x8A1820, 'y', 0xF2A84A, 's', 0xE8D8C8), ".ryrr.", "rRrrRr", "..ss.."),
            alt("enderman", "zlacený")
                .colour(ramp(ENDERMAN_BODY, 0x0A080C, 0x2A2630))
                .detail(bricks(3, 4, 0x3E3A46, 0.6f, join(body, head)), band(0, 1, 0xE8B82A, 0xC8961A, 731, body), band(11, 1, 0xE8B82A, 0xC8961A, 732, body),
                    band(14, 1, 0xE8B82A, 0xC8961A, 733, limbs), band(28, 1, 0xE8B82A, 0xC8961A, 734, limbs), paint(chest, 3, 4, GOLD, "gG", "Gg"),
                    specks(0xE8B82A, 0.03f, 1f, 735, join(limbs, head)))
                .extra("head", 0, -2, GOLD, "g.g..g.g", "gGgGGgGg"),
            alt("enderman", "s modrým ohněm")
                .colour(ramp(ENDERMAN_BODY, 0x1A120C, 0x4A3A2C))
                .detail(paint(chest, 1, 2, pal('k', 0x1A120C), "kk..kk", "kk..kk", "......", ".kkkk.", ".k..k."), specks(0x2A1E14, 0.08f, 0.7f, 741), rise(0x45E6FF, 4, 742, limbs))
                .extra("head", -1, -5, SOUL, "...c...C..", ".c.C..cC..", ".Cc.C.CCC.", "cCCCcCCCCc", "tCCtCtCCCt")));
        var antler = pal('a', 0xD8CDB0, 'A', 0xA89A78);
        var knit = pal('r', 0xC8281E, 'R', 0xA01E18, 'w', 0xF4ECD8);
        var moon = pal('y', 0xFFF0A0, 'Y', 0xFFD24A);
        more.put("enderman/snowy", List.of(
            alt("enderman", "sobí")
                .colour(ramp(ENDERMAN_BODY, 0x1E120A, 0x4A3220))
                .detail(paint(chest, 2, 0, pal('w', 0xF4ECD8, 'W', 0xD8CDB0), "wwww", "wWww", ".ww.", ".Ww."), band(28, 2, 0x0A0604, 0x140C08, 752, limbs), specks(0xFFFFFF, 0.03f, 0.9f, 753))
                .extra("head", -4, -6, antler, "a.a..........a.a", "a.a..a....a..a.a", ".aA..a....a..Aa.", "..aAa......aAa..", "...aA......Aa...", "....aA....Aa....")
                .extra("head", 3, 6, pal('r', 0xE0241A, 'R', 0xFF6A5A), "rR", "rr"),
            alt("enderman", "v šále")
                .detail(band(0, 2, 0xC8281E, 0xA01E18, 761, body), paint(chest, 5, 2, knit, "rR", "rR", "Rr", "rR", "ww"), band(27, 3, 0xC8281E, 0xA01E18, 762, limbs),
                    band(0, 2, 0xC8281E, 0xA01E18, 763, head), fill(0xC8281E, 0xA01E18, 765, HEAD.top()), band(2, 1, 0xF4ECD8, 0xD8CDB0, 764, head))
                .extra("head", 0, -3, knit, "...ww...", ".rRrrRr.", "rRrrRrrR"),
            alt("enderman", "hvězdný")
                .colour(ramp(ENDERMAN_BODY, 0x04061A, 0x121A44))
                .detail(specks(0xFFFFFF, 0.06f, 1f, 771), specks(0xFFE27A, 0.02f, 1f, 772),
                    paint(chest, 0, 1, pal('s', 0xFFFFFF, 'l', 0x6A7AC8), "s.......", ".l......", "..l..s..", "...ll...", "...s.l..", "......l.", ".......s", "......l.", ".s...l..", "..lll..."))
                .extra("head", 9, -3, moon, ".yy", "yY.", "yY.", ".yy")));
        var robe = pal('C', 0xE8DEC0, 'c', 0xCDC2A0);
        more.put("enderman/desert", List.of(
            alt("enderman", "kaktusový")
                .colour(ramp(ENDERMAN_BODY, 0x1F5A2A, 0x3E7F34))
                .detail(ribs(2, 0x143F1E, 0.7f, join(body, head, limbs)), specks(0xECE8B8, 0.06f, 1f, 781))
                .extra("head", 2, -3, BLOOM, ".pP.", "pyyP", ".Pp.")
                .extra("body", 9, 3, pal('p', 0xE0443C, 'P', 0xB42A2A), "pP", "Pp"),
            alt("enderman", "obelisk")
                .colour(ramp(ENDERMAN_BODY, 0xB4964E, 0xDCCB96))
                .detail(bricks(4, 8, 0x8A6E3A, 0.6f, join(body, head)),
                    paint(chest, 1, 1, pal('h', 0x6E5A30, 't', 0x1FA8A0), "h.hh.h", "hh..h.", "..tt..", ".h.hh.", "h..h.h", "hh.h..", "..tt..", "h.hh.h", ".h..h.", "hh.hh."),
                    paint(limb, 0, 3, pal('h', 0x6E5A30), "h.", ".h", "hh", "..", "h.", "h.", "..", ".h", "hh", "h.", "..", "hh", ".h"))
                .extra("head", 0, -4, pal('g', 0xF2D21E, 'G', 0xC8A410, 'y', 0xFFF0A0), "...gG...", "..gyGG..", ".gyGGGG.", "gyGGGGGG"),
            alt("enderman", "nomád")
                .detail(band(0, 12, 0x2E4A8A, 0x223868, 791, body), band(0, 16, 0x2E4A8A, 0x223868, 792, limbs), band(16, 1, 0xE8B82A, 0xC8961A, 793, limbs),
                    band(9, 1, 0xE8B82A, 0xC8961A, 794, body), band(0, 3, 0xE8DEC0, 0xCDC2A0, 795, head), fill(0xE8DEC0, 0xCDC2A0, 796, HEAD.top()),
                    band(6, 2, 0x2E4A8A, 0x223868, 797, head))
                .extra("head", 0, -2, robe, ".CCcCCC.", "CCCCcCCC")
                .extra("head", 8, 2, robe, "C", "c", "C", "c")));
    }

    static String[] flip(String... rows) {
        var flipped = new String[rows.length];
        for (int i = 0; i < rows.length; i++) flipped[i] = new StringBuilder(rows[i]).reverse().toString();
        return flipped;
    }

    /**
     * The first letter still on offer in a place next to the newest round. A place answered with X loses
     * everything shown there so far; one left undecided keeps the earlier looks from D on.
     */
    private static final Map<String, Character> ON_OFFER_FROM = Map.of();

    /** Earlier looks the user turned down after all; never offered again. */
    private static final Map<String, String> REJECTED = Map.of("creeper/snowy", "E");

    /** Letters by position in a place's rounds, skipping X, which on the page means "none of these". */
    private static final String LETTERS = "ABCDEFGHIJKLMNOPQRSTUVWYZ";

    static char letter(int index) {
        return LETTERS.charAt(index);
    }

    static int index(char letter) {
        return LETTERS.indexOf(letter);
    }

    /** Places the user wants no variant for at all. */
    private static final java.util.Set<String> SKIPPED = java.util.Set.of("zombie/desert");

    /**
     * Third round, after "less childish and colourful, more real and natural for the area": G, H and I.
     * No costumes and no bright colours. The surfaces come from the vanilla blocks of the place (sand, moss,
     * mud, stone...), laid over the mob so it looks weathered by, grown over with or made of where it lives.
     */
    private static Map<String, List<Design>> thirdRound() {
        var natural = new LinkedHashMap<String, List<Design>>();
        creeperNatural(natural);
        zombieNatural(natural);
        skeletonNatural(natural);
        spiderNatural(natural);
        endermanNatural(natural);
        return natural;
    }

    private static final Zone SPIDER_EYES = (h, s, v) -> !SPIDER_BODY.has(h, s, v);
    private static final Map<Character, Integer> DRIPSTONE = pal('d', 0x8A6E58, 'D', 0x6A5242);
    private static final Map<Character, Integer> TWIG = pal('t', 0x7A5A32, 'T', 0x5A3E20);
    private static final Map<Character, Integer> FUNGUS = pal('m', 0x9A7452, 'M', 0x6E5038, 's', 0xD8CDB4);

    private static void creeperNatural(Map<String, List<Design>> natural) {
        Rect[] head = HEAD.sides(), body = CREEPER_BODY.sides(), legs = CREEPER_LEG.sides();
        Rect[] whole = join(head, body, legs, new Rect[] {HEAD.top()});
        Rect face = HEAD.front();
        natural.put("creeper/swamp", List.of(
            alt("creeper", "kůra mangrovu")
                .colour(ramp(Zone.ALL, 0x1A120C, 0x3A2A20, 0x5A4434, 0x76604A, 0x94806A))
                .detail(material("mangrove_log", 0.85f, Cover.ALL, whole), material("mud", 0.9f, Cover.climbing(4, 801), legs),
                    material("moss_block", 0.85f, Cover.blobs(0.2f, 2.4f, 802), join(head, body)), keepDark(0.3f, 0x120C08, face)),
            alt("creeper", "rákosový")
                .colour(ramp(Zone.ALL, 0x1E2412, 0x4A5230, 0x6E7448, 0x8E9060, 0xB4B284))
                .detail(ribs(2, 0x3A4024, 0.4f, whole), material("mud", 0.9f, Cover.climbing(3, 811), legs), keepDark(0.3f, 0x141808, face))
                .extra("head", 1, -5, pal('c', 0x5A3A22, 'C', 0x3E2614, 'g', 0x6E7448), "c....", "C...c", "C...C", "g...C", "g...g"),
            alt("creeper", "řasový")
                .colour(ramp(Zone.ALL, 0x0A120A, 0x24341E, 0x3E5230, 0x5E7046, 0x869466))
                .detail(material("moss_block", 0.6f, Cover.blobs(0.4f, 3f, 821), whole), specks(0x9AB45A, 0.07f, 0.8f, 822, whole),
                    material("mud", 0.85f, Cover.climbing(2, 823), legs), keepDark(0.3f, 0x0A100A, face))));
        natural.put("creeper/cave", List.of(
            alt("creeper", "kamenný")
                .colour(ramp(Zone.ALL, 0x1A1A1C, 0x4A4A4E, 0x6E6E72, 0x8E8E92, 0xB0B0B4))
                .detail(material("stone", 0.85f, Cover.ALL, whole), material("moss_block", 0.85f, Cover.blobs(0.18f, 2.4f, 831), whole), keepDark(0.3f, 0x101012, face)),
            alt("creeper", "hlubinný")
                .colour(ramp(Zone.ALL, 0x08080A, 0x202024, 0x38383E, 0x525258, 0x707078))
                .detail(material("deepslate", 0.9f, Cover.ALL, whole), material("calcite", 0.85f, Cover.blobs(0.1f, 1.6f, 832), whole), keepDark(0.3f, 0x050506, face)),
            alt("creeper", "krápníkový")
                .colour(ramp(Zone.ALL, 0x1A120E, 0x4A382C, 0x6E5646, 0x8A6E58, 0xAA8C74))
                .detail(material("dripstone_block", 0.9f, Cover.ALL, whole), keepDark(0.3f, 0x140E0A, face))
                .extra("head", 1, -3, DRIPSTONE, "..d...", ".dD.d.", "dDDdDd")
                .extra("body", 8, 1, DRIPSTONE, "d.", "Dd")
                .extra("body", -2, 4, DRIPSTONE, ".d", "dD")));
    }

    private static void zombieNatural(Map<String, List<Design>> natural) {
        Rect[] head = HEAD.sides(), arms = ZOMBIE_ARM.sides(), legs = ZOMBIE_LEG.sides(), body = BODY.sides();
        Rect face = HEAD.front(), top = HEAD.top();
        natural.put("zombie/desert", List.of(
            alt("zombie", "zavátý pískem")
                .colour(ramp(ZOMBIE_SKIN, 0x3A4428, 0x5E6E40, 0x849460, 0xA8B684), ramp(ZOMBIE_SHIRT, 0x5A5648, 0x86806C, 0xAAA48E, 0xC8C2AE),
                    ramp(ZOMBIE_TROUSERS, 0x4A4438, 0x6E6654, 0x8E8670, 0xAAA28C))
                .detail(material("sand", 0.9f, Cover.climbing(7, 841), legs), material("sand", 0.85f, Cover.climbing(3, 842), arms),
                    material("sand", 0.9f, Cover.settled(2, 843), join(head, body, arms)), material("sand", 0.9f, Cover.ALL, top), specks(0xD8C690, 0.05f, 0.6f, 844)),
            alt("zombie", "vyschlý")
                .colour(ramp(ZOMBIE_SKIN, 0x2A1E12, 0x4E3A24, 0x705638, 0x8E7250), ramp(ZOMBIE_SHIRT, 0x6A6250, 0x9A9078, 0xBEB49A, 0xDAD2BA),
                    ramp(ZOMBIE_TROUSERS, 0x5A4E3A, 0x7E7054, 0x9E8E6E, 0xBAAA88))
                .detail(paint(face, 0, 1, pal('c', 0x2A1E12), "..c.....", ".cc.....", ".....c..", "......c."), paint(ZOMBIE_ARM.front(), 0, 6, pal('c', 0x2A1E12), ".c..", ".cc.", "..c."),
                    material("sand", 0.5f, Cover.blobs(0.25f, 2.6f, 845), join(body, legs)), specks(0xD8C690, 0.04f, 0.6f, 846)),
            alt("zombie", "se suchým keřem")
                .colour(ramp(ZOMBIE_SKIN, 0x3A3A22, 0x5E5E38, 0x848452, 0xA8A674), ramp(ZOMBIE_SHIRT, 0x5A2E1E, 0x824630, 0xA66246, 0xC48262),
                    ramp(ZOMBIE_TROUSERS, 0x3E2E22, 0x5E4634, 0x7E6048, 0x9A7A5E))
                .detail(material("red_sand", 0.6f, Cover.climbing(5, 851), legs), specks(0xC48262, 0.05f, 0.6f, 852))
                .extra("head", 0, -5, TWIG, "t...t..t", ".t.t..t.", ".tT..Tt.", "..TtT...", "...T....")
                .extra("arm", -2, -3, TWIG, "t.t.", ".tT.", "..T.")));
        natural.put("zombie/snowy", List.of(
            alt("zombie", "zasněžený")
                .colour(ramp(ZOMBIE_SKIN, 0x34443E, 0x56706A, 0x7C9A94, 0xA4BEB8), ramp(ZOMBIE_SHIRT, 0x24424A, 0x3A626C, 0x56828C, 0x78A2AA),
                    ramp(ZOMBIE_TROUSERS, 0x2A2C48, 0x40446A, 0x5A5E88, 0x767AA4))
                .detail(material("snow", 0.95f, Cover.settled(2, 861), join(head, body, arms)), material("snow", 0.95f, Cover.ALL, top),
                    material("snow", 0.9f, Cover.climbing(4, 862), legs), specks(0xF4FAFF, 0.04f, 0.8f, 863)),
            alt("zombie", "omrzlý")
                .colour(ramp(ZOMBIE_SKIN, 0x3A4654, 0x60748A, 0x8AA0B4, 0xB4C8D8), ramp(ZOMBIE_SHIRT, 0x2E3A40, 0x4A5C64, 0x6A8088, 0x8CA2AA),
                    ramp(ZOMBIE_TROUSERS, 0x26283A, 0x3C4058, 0x565A76, 0x727694))
                .detail(rise(0x1E1A24, 3, 871, arms), paint(face, 3, 5, pal('n', 0x2A2430), "nn"),
                    material("powder_snow", 0.45f, Cover.blobs(0.45f, 2.6f, 872), join(body, legs, arms)), paint(face, 0, 7, pal('i', 0xD8ECF6, 'I', 0xB0D0E4), ".iI..i..")),
            alt("zombie", "ojíněný")
                .colour(ramp(ZOMBIE_SKIN, 0x2A3A2A, 0x486048, 0x6A866A, 0x90AA90), ramp(ZOMBIE_SHIRT, 0x1E3A44, 0x2E5662, 0x44747E, 0x62929C),
                    ramp(ZOMBIE_TROUSERS, 0x22224A, 0x36366A, 0x4E4E88, 0x6A6AA4))
                .detail(specks(0xF4FAFF, 0.16f, 0.85f, 881), material("snow", 0.8f, Cover.settled(1, 882), join(head, body, arms, legs)),
                    material("packed_ice", 0.6f, Cover.climbing(3, 883), join(arms, legs)))));
        natural.put("zombie/jungle", List.of(
            alt("zombie", "mechem porostlý")
                .colour(ramp(ZOMBIE_SKIN, 0x22301E, 0x3E5434, 0x5E7A4C, 0x829E6A), ramp(ZOMBIE_SHIRT, 0x2A3024, 0x444C38, 0x626A50, 0x82886C),
                    ramp(ZOMBIE_TROUSERS, 0x2A241A, 0x443A2A, 0x5E523C, 0x7A6C52))
                .detail(material("moss_block", 0.92f, Cover.blobs(0.38f, 2.8f, 891), join(body, arms, legs)), material("moss_block", 0.92f, Cover.settled(2, 892), head),
                    material("moss_block", 0.92f, Cover.ALL, top)),
            alt("zombie", "z podrostu")
                .colour(ramp(ZOMBIE_SKIN, 0x1E2A1A, 0x38502E, 0x567444, 0x789A62), ramp(ZOMBIE_SHIRT, 0x1E2A22, 0x324438, 0x4A6050, 0x687E6C),
                    ramp(ZOMBIE_TROUSERS, 0x241E16, 0x3A3024, 0x524636, 0x6E604C))
                .detail(material("podzol_top", 0.9f, Cover.climbing(8, 901), legs), material("rooted_dirt", 0.85f, Cover.climbing(4, 902), join(body, arms)),
                    vines(0x4A6E2E, 0x2E4A1E, 0.2f, 903, body)),
            alt("zombie", "tlející")
                .colour(ramp(ZOMBIE_SKIN, 0x2A2A1A, 0x4A4A2E, 0x6E6E46, 0x929064), ramp(ZOMBIE_SHIRT, 0x2E2218, 0x4A3828, 0x66503A, 0x846A50),
                    ramp(ZOMBIE_TROUSERS, 0x1E1A14, 0x322C22, 0x484032, 0x625846))
                .detail(material("podzol_top", 0.6f, Cover.blobs(0.3f, 2.4f, 911), join(body, legs)), specks(0xC8BEA0, 0.04f, 0.8f, 912, join(body, arms)))
                .extra("arm", -2, 0, FUNGUS, "mMm.", ".s..")
                .extra("head", 5, -2, FUNGUS, "mMm", ".s.")
                .extra("body", 8, 4, FUNGUS, "mM", "s.")));
        natural.put("zombie/swamp", List.of(
            alt("zombie", "mangrovový")
                .colour(ramp(ZOMBIE_SKIN, 0x1E2E22, 0x385040, 0x56765E, 0x78987E), ramp(ZOMBIE_SHIRT, 0x2A2618, 0x443E2A, 0x605840, 0x7E7458),
                    ramp(ZOMBIE_TROUSERS, 0x221C14, 0x383022, 0x504634, 0x6A5E48))
                .detail(material("muddy_mangrove_roots_side", 0.9f, Cover.climbing(9, 921), legs), material("muddy_mangrove_roots_side", 0.85f, Cover.climbing(5, 922), arms),
                    material("moss_block", 0.85f, Cover.blobs(0.15f, 2.2f, 923), body)),
            alt("zombie", "řasový")
                .colour(ramp(ZOMBIE_SKIN, 0x3A4A44, 0x5E766C, 0x86A094, 0xAEC4B8), ramp(ZOMBIE_SHIRT, 0x162420, 0x263A34, 0x3A544C, 0x527068),
                    ramp(ZOMBIE_TROUSERS, 0x141A16, 0x222C26, 0x343E36, 0x48544A))
                .detail(material("moss_block", 0.55f, Cover.blobs(0.35f, 3f, 931), join(body, arms, legs)), drip(0x3E5230, 2, 932, head),
                    specks(0x9AB45A, 0.06f, 0.8f, 933, join(body, legs))),
            alt("zombie", "z rašeliny")
                .colour(ramp(ZOMBIE_SKIN, 0x1E140C, 0x3E2C1C, 0x5E4630, 0x7C6046), ramp(ZOMBIE_SHIRT, 0x16120C, 0x2A241A, 0x403828, 0x584E3A),
                    ramp(ZOMBIE_TROUSERS, 0x120E0A, 0x221C14, 0x342C20, 0x48402E))
                .detail(material("mud", 0.7f, Cover.blobs(0.4f, 3f, 941), join(body, arms, legs)), material("mud", 0.9f, Cover.climbing(4, 942), legs),
                    paint(face, 0, 4, pal('d', 0x0E0A06), ".dd..dd."))));
        natural.put("zombie/cave", List.of(
            alt("zombie", "zaprášený")
                .colour(ramp(ZOMBIE_SKIN, 0x3A3E3A, 0x5E645E, 0x868C84, 0xAEB2AA), ramp(ZOMBIE_SHIRT, 0x34383C, 0x52585E, 0x70787E, 0x90989E),
                    ramp(ZOMBIE_TROUSERS, 0x2A2A30, 0x42424A, 0x5C5C66, 0x787882))
                .detail(material("stone", 0.6f, Cover.blobs(0.4f, 3f, 951), join(body, arms, legs)), material("gravel", 0.85f, Cover.climbing(3, 952), legs),
                    material("stone", 0.8f, Cover.settled(1, 953), join(head, body, arms))),
            alt("zombie", "lišejníkový")
                .colour(ramp(ZOMBIE_SKIN, 0x2E362E, 0x4E5C4E, 0x728272, 0x98A898), ramp(ZOMBIE_SHIRT, 0x1A1A20, 0x2E2E36, 0x44444E, 0x5E5E6A),
                    ramp(ZOMBIE_TROUSERS, 0x141418, 0x242428, 0x36363C, 0x4C4C54))
                .detail(material("deepslate", 0.6f, Cover.ALL, join(body, legs)), patches(0x8AA88E, 0.16f, 2.2f, 0.8f, 961, join(body, arms, legs)),
                    material("moss_block", 0.85f, Cover.blobs(0.12f, 2f, 962), join(head, arms))),
            alt("zombie", "krápníkový")
                .colour(ramp(ZOMBIE_SKIN, 0x3A3A30, 0x5E5E4E, 0x848470, 0xA8A892), ramp(ZOMBIE_SHIRT, 0x3E2E24, 0x5E4838, 0x7E6450, 0x9C826A),
                    ramp(ZOMBIE_TROUSERS, 0x2E2620, 0x483C32, 0x625246, 0x7E6C5E))
                .detail(material("dripstone_block", 0.9f, Cover.settled(3, 971), join(body, arms)), material("dripstone_block", 0.9f, Cover.settled(2, 972), head),
                    material("dripstone_block", 0.9f, Cover.ALL, top))
                .extra("arm", 0, -3, DRIPSTONE, ".d..", ".Dd.", "dDDd")
                .extra("body", 8, -2, DRIPSTONE, "..d.", ".dDd")
                .extra("head", 2, -2, DRIPSTONE, "d..d", "Dd.D")));
    }

    private static void skeletonNatural(Map<String, List<Design>> natural) {
        Rect[] head = HEAD.sides(), arms = BONE_ARM.sides(), legs = BONE_LEG.sides(), body = BODY.sides();
        Rect[] whole = join(head, body, arms, legs, new Rect[] {HEAD.top()});
        Rect face = HEAD.front(), chest = BODY.front();
        var sand = pal('s', 0xDBCFA3, 'S', 0xC9BA8A);
        natural.put("skeleton/desert", List.of(
            alt("skeleton", "pískovcový")
                .colour(ramp(Zone.ALL, 0x2E1E0A, 0x7A5E2E, 0xA8884E, 0xC8AA70, 0xE0C890))
                .detail(material("sandstone", 0.85f, Cover.ALL, whole), rings(4, 1, 0x7A5E2E, 0.45f, whole), keepDark(0.33f, 0x2A1E0C, face)),
            alt("skeleton", "zavátý")
                .colour(ramp(Zone.ALL, 0x2A2A26, 0x74746A, 0x9E9E92, 0xBEBEB0, 0xD8D8CA))
                .detail(material("sand", 0.92f, Cover.climbing(8, 982), legs), material("sand", 0.9f, Cover.climbing(4, 983), arms),
                    material("sand", 0.9f, Cover.settled(1, 984), join(head, body)), material("sand", 0.9f, Cover.ALL, HEAD.top()))
                .extra("leg", -2, 10, sand, "..sSs.sS..", ".sSsSsSsS."),
            alt("skeleton", "zvětralý")
                .colour(ramp(Zone.ALL, 0x1E140C, 0x5A442E, 0x8A7050, 0xB09672, 0xCDB894))
                .detail(paint(face, 0, 0, pal('c', 0x3A2A1A), "...c....", "..cc....", "..c....."), paint(face, 6, 0, pal(), "xx", ".x"), paint(chest, 5, 5, pal(), "xx.", "xxx"),
                    specks(0x5A442E, 0.08f, 0.6f, 991))));
        natural.put("skeleton/jungle", List.of(
            alt("skeleton", "omšelý")
                .colour(ramp(Zone.ALL, 0x1E2416, 0x5A6648, 0x8E9A76, 0xB8C09C, 0xD8DCC0))
                .detail(material("moss_block", 0.92f, Cover.blobs(0.4f, 2.6f, 1001), whole), material("moss_block", 0.92f, Cover.ALL, HEAD.top()), keepDark(0.33f, 0x10160C, face)),
            alt("skeleton", "obalený hlínou")
                .colour(ramp(Zone.ALL, 0x241A10, 0x6A5840, 0x9A886A, 0xBEAE90, 0xDCD0B4))
                .detail(material("rooted_dirt", 0.9f, Cover.climbing(9, 1011), legs), material("rooted_dirt", 0.88f, Cover.climbing(6, 1012), arms),
                    material("podzol_top", 0.8f, Cover.blobs(0.25f, 2.4f, 1013), join(head, body)))
                .extra("arm", 0, 12, pal('r', 0x6A5038), "r.", "r.", ".r"),
            alt("skeleton", "s choroši")
                .colour(ramp(Zone.ALL, 0x2A2012, 0x7A6844, 0xA8966C, 0xC8B88E, 0xE0D4AE))
                .detail(specks(0x5A6A3A, 0.06f, 0.7f, 1021))
                .extra("head", 8, 2, FUNGUS, "mM", "ss")
                .extra("arm", -2, 2, FUNGUS, "mM", "ss")
                .extra("body", 8, 6, FUNGUS, "Mm", "ss")
                .extra("leg", -2, 4, FUNGUS, "mM", "ss")));
        natural.put("skeleton/cave", List.of(
            alt("skeleton", "kamenný")
                .colour(ramp(Zone.ALL, 0x1A1A1C, 0x4A4A4E, 0x6E6E72, 0x8E8E92, 0xB0B0B4))
                .detail(material("stone", 0.85f, Cover.ALL, whole), keepDark(0.33f, 0x101012, face)),
            alt("skeleton", "krápníkový")
                .colour(ramp(Zone.ALL, 0x1A120E, 0x4A382C, 0x6E5646, 0x8A6E58, 0xAA8C74))
                .detail(material("dripstone_block", 0.88f, Cover.ALL, whole), material("calcite", 0.85f, Cover.settled(2, 1031), head), keepDark(0.33f, 0x140E0A, face))
                .extra("arm", -1, -2, DRIPSTONE, ".d", "dD")
                .extra("body", 8, -2, DRIPSTONE, "d.", "Dd"),
            alt("skeleton", "břidlicový")
                .colour(ramp(Zone.ALL, 0x08080A, 0x202024, 0x38383E, 0x525258, 0x707078))
                .detail(material("deepslate", 0.9f, Cover.ALL, whole), patches(0x8AA88E, 0.14f, 2.2f, 0.8f, 1041), keepDark(0.33f, 0x050506, face))));
    }

    private static void spiderNatural(Map<String, List<Design>> natural) {
        Rect[] legs = {SPIDER_LEG.front(), SPIDER_LEG.back(), SPIDER_LEG.top(), new Rect(36, 0, 16, 2)};
        Rect back = SPIDER_ABDOMEN.top();
        natural.put("spider/desert", List.of(
            alt("spider", "pískový")
                .colour(ramp(SPIDER_BODY, 0x4A3A1E, 0xA89060, 0xD2BE8A, 0xEADCB0, 0xF8F0D4))
                .detail(material("sand", 0.8f, Cover.ALL), rings(5, 1, 0xA8946A, 0.5f, legs), keep(SPIDER_EYES)),
            alt("spider", "pouštní sklípkan")
                .colour(ramp(SPIDER_BODY, 0x2A1A0E, 0x6A4A2A, 0x94703E, 0xB89460, 0xD8BC8A))
                .detail(patches(0x8A3E1E, 0.4f, 2.4f, 0.6f, 1051, back), specks(0xE6D2A0, 0.1f, 0.6f, 1052, back, SPIDER_HEAD.top()),
                    rings(4, 2, 0x2A1A0E, 0.75f, legs), keep(SPIDER_EYES)),
            alt("spider", "oblázkový")
                .colour(ramp(SPIDER_BODY, 0x2E2A22, 0x6E6654, 0x9A907A, 0xBEB49C, 0xDCD4BE))
                .detail(material("gravel", 0.85f, Cover.ALL), material("sand", 0.9f, Cover.blobs(0.3f, 2.6f, 1053)), keep(SPIDER_EYES))));
    }

    private static void endermanNatural(Map<String, List<Design>> natural) {
        Rect[] limbs = ENDER_LIMB.sides(), body = ENDER_BODY.sides(), head = HEAD.sides();
        Rect[] whole = join(body, head, limbs, new Rect[] {HEAD.top()});
        Rect chest = ENDER_BODY.front();
        natural.put("enderman/nether", List.of(
            alt("enderman", "z netherracku")
                .detail(material("netherrack", 0.88f, Cover.ALL, whole)),
            alt("enderman", "ze soul sandu")
                .detail(material("soul_sand", 0.9f, Cover.ALL, whole), material("soul_soil", 0.9f, Cover.climbing(8, 1061), limbs)),
            alt("enderman", "čedičový")
                .detail(material("basalt_side", 0.9f, Cover.ALL, whole), material("blackstone", 0.85f, Cover.blobs(0.3f, 3f, 1071), whole))));
        natural.put("enderman/snowy", List.of(
            alt("enderman", "sněžný")
                .colour(ramp(ENDERMAN_BODY, 0xA8B4C0, 0xE8F0F6))
                .detail(material("powder_snow", 0.7f, Cover.ALL, whole)),
            alt("enderman", "ledový")
                .detail(material("packed_ice", 0.85f, Cover.ALL, whole), material("snow", 0.95f, Cover.settled(2, 1081), join(head, body)), material("snow", 0.95f, Cover.ALL, HEAD.top())),
            alt("enderman", "smrkový")
                .detail(material("spruce_log", 0.9f, Cover.ALL, whole), material("snow", 0.95f, Cover.settled(2, 1091), join(head, body)), material("snow", 0.95f, Cover.ALL, HEAD.top()))
                .extra("head", 0, -1, SNOW, ".wwWwww.")));
        natural.put("enderman/desert", List.of(
            alt("enderman", "pískový")
                .detail(material("sand", 0.9f, Cover.ALL, whole)),
            alt("enderman", "jílový")
                .detail(material("terracotta", 0.88f, Cover.ALL, whole), paint(chest, 0, 1, pal('c', 0x5A2E1E), "..c.....", "..cc....", "...c..c.", "...cc.c.", "....c.cc", "....cc..", ".c...c..", ".cc.....", "..c....."),
                    material("sand", 0.9f, Cover.climbing(7, 1101), limbs)),
            alt("enderman", "suchý keř")
                .colour(ramp(ENDERMAN_BODY, 0x3A2A18, 0x6A4E2E))
                .detail(ribs(2, 0x2A1C0E, 0.5f, whole))
                .extra("head", -2, -6, TWIG, "t..t....t..t", ".t.t..t.t.t.", ".tT..tT..Tt.", "..TtT..TtT..", "...T....T...", "...T....T...")
                .extra("arm", -3, -3, TWIG, "t.t.", ".tT.", "..Tt")
                .extra("body", 8, -3, TWIG, ".t.t", ".Tt.", "tT..")));
    }

    /**
     * Fourth round: J, K and L, for the places where three rounds of surfaces and costumes were turned down.
     * Each look changes the mob's shape instead: something of the place grows out of it, its body changed
     * (bones, holes, missing parts), or it carries the pattern or the remains of a real animal of the place.
     */
    private static Map<String, List<Design>> fourthRound() {
        var bold = new LinkedHashMap<String, List<Design>>();
        zombieBold(bold);
        skeletonBold(bold);
        endermanBold(bold);
        return bold;
    }

    private static final Map<Character, Integer> BONE = pal('b', 0xDCD2B8, 'B', 0xB4A88C, 'k', 0x1E1612);
    private static final Map<Character, Integer> CACTUS = pal('c', 0x4E7A3A, 'C', 0x38602C, 's', 0xD8D2A8, 'f', 0xC8788A);
    private static final Map<Character, Integer> GREEN = pal('l', 0x5E8A3A, 'L', 0x3E6A2A, 'v', 0x2E4A1E);
    private static final Map<Character, Integer> REED = pal('r', 0x6E7A40, 'R', 0x4E5A2C, 'c', 0x5A3A22, 'C', 0x3E2614);
    private static final Map<Character, Integer> BRANCH = pal('t', 0x6A5030, 'T', 0x4A3620, 'l', 0x5E8A3A, 'L', 0x3E6A2A);
    private static final Map<Character, Integer> FROST = pal('i', 0xD8ECF6, 'I', 0xA8CCE2);

    private static void zombieBold(Map<String, List<Design>> bold) {
        Rect[] head = HEAD.sides(), arms = ZOMBIE_ARM.sides(), legs = ZOMBIE_LEG.sides(), body = BODY.sides();
        Rect face = HEAD.front(), top = HEAD.top(), chest = BODY.front(), arm = ZOMBIE_ARM.front();
        String[] skull = {"....bbbb", "....bBbb", "....bbbb", "....bbBb", "....bkkb", "....Bbbb", "....kbkb", "....BbBb"};
        String[] ribcage = {"kkkkkk", "bbkkbb", "kkkkkk", "bbkkbb", "kkkkkk", "bbkkbb"};
        String[] forearm = {"kbbk", "kbBk", "kbbk", "kBbk", "kbbk", "bbBb", "bkbk"};
        bold.put("zombie/desert", List.of(
            alt("zombie", "kaktusem prorostlý")
                .colour(ramp(ZOMBIE_SKIN, 0x3A3A22, 0x5E5E38, 0x848452, 0xA8A674), ramp(ZOMBIE_SHIRT, 0x6A6250, 0x9A9078, 0xBEB49A, 0xDAD2BA),
                    ramp(ZOMBIE_TROUSERS, 0x4A4032, 0x6E6048, 0x8E7E62, 0xAA9A7C))
                .detail(material("sand", 0.9f, Cover.climbing(4, 1201), legs), paint(chest, 5, 3, CACTUS, "cC", "cs", "Cc", "cC", "sc", "cC"),
                    paint(face, 5, 0, CACTUS, "cC", "Cc"), specks(0xD8C690, 0.04f, 0.6f, 1202))
                .extra("arm", 0, -6, CACTUS, ".cC.", "scC.", ".cCs", ".cC.", "scC.", ".cC.")
                .extra("head", 4, -4, CACTUS, ".f..", "cCs.", "cC..", "cCc.")
                .extra("body", 12, 2, CACTUS, "..cs", "..Cc", "cCcC"),
            alt("zombie", "vybělený sluncem")
                .colour(ramp(ZOMBIE_SKIN, 0x2A1E12, 0x4E3A24, 0x705638, 0x8E7250), ramp(ZOMBIE_SHIRT, 0x5A5242, 0x847A64, 0xA89E86, 0xC6BEA6),
                    ramp(ZOMBIE_TROUSERS, 0x4A3E2E, 0x6A5C44, 0x887860, 0xA4947A))
                .detail(paint(face, 0, 0, BONE, skull), paint(chest, 1, 2, BONE, ribcage), paint(arm, 0, 5, BONE, forearm),
                    material("sand", 0.85f, Cover.climbing(3, 1211), legs), specks(0xD8C690, 0.04f, 0.6f, 1212)),
            alt("zombie", "s lebkou")
                .colour(ramp(ZOMBIE_SKIN, 0x3A2E1A, 0x5E4C2C, 0x846C44, 0xA68C62), ramp(ZOMBIE_SHIRT, 0x1E1810, 0x342A1C, 0x4A3E2A, 0x62543A),
                    ramp(ZOMBIE_TROUSERS, 0x3A3226, 0x564A38, 0x72644C, 0x8E8064))
                .detail(paint(face, 0, 0, BONE, "bbbbbbbb", "bBbbbbBb", "bbbbbbbb", "bkkbbkkb", "bkkbbkkb", "BbbbbbbB", ".bbkkbb.", "..bBBb.."),
                    fill(0xDCD2B8, 0xB4A88C, 1221, top), paint(chest, 1, 1, BONE, "b.b.b.", ".B.B.."), rise(0x1E1810, 4, 1222, arms),
                    specks(0xD8C690, 0.04f, 0.6f, 1223, legs))
                .extra("head", -2, -1, BONE, "B..........B", "bB........Bb", ".bb......bb.")));
        var fur = pal('f', 0x9A9A96, 'F', 0x6E6E6A);
        bold.put("zombie/snowy", List.of(
            alt("zombie", "závěj")
                .colour(ramp(ZOMBIE_SKIN, 0x34443E, 0x56706A, 0x7C9A94, 0xA4BEB8), ramp(ZOMBIE_SHIRT, 0x24343A, 0x3A525A, 0x567078, 0x789098),
                    ramp(ZOMBIE_TROUSERS, 0x2A2C3A, 0x404456, 0x5A5E72, 0x767A8E))
                .detail(material("snow", 0.95f, Cover.settled(3, 1231), join(head, body, arms)), material("snow", 0.95f, Cover.ALL, top),
                    material("snow", 0.92f, Cover.climbing(7, 1232), legs))
                .extra("head", 0, -2, SNOW, ".wwWww..", "wwwwWwww")
                .extra("arm", 0, -2, SNOW, ".ww.", "wWww")
                .extra("body", 8, -2, SNOW, ".ww.", "wwWw")
                .extra("leg", -3, 9, SNOW, "..wwWwwwww....", ".wwwwwWwwwww..", "wwWwwwwwwWwwww"),
            alt("zombie", "umrzlý")
                .colour(ramp(ZOMBIE_SKIN, 0x1E2430, 0x3A4658, 0x5E6E84, 0x8A9CB0), ramp(ZOMBIE_SHIRT, 0x2E3A40, 0x4A5C64, 0x6A8088, 0x8CA2AA),
                    ramp(ZOMBIE_TROUSERS, 0x26283A, 0x3C4058, 0x565A76, 0x727694))
                .detail(rise(0x14121C, 4, 1241, arms), paint(arm, 0, 10, BONE, "bkbk", "bkbk"), paint(face, 0, 4, pal('e', 0xE6F4FA), ".ee..ee."),
                    paint(face, 3, 5, pal('n', 0x14121C), "nn"), specks(0xF4FAFF, 0.08f, 0.8f, 1242))
                .extra("head", 1, 8, FROST, "iIiiIi", "I.iI.i", "..i...")
                .extra("arm", 0, 12, FROST, "i..I", "I..."),
            alt("zombie", "s vlčí kůží")
                .colour(ramp(ZOMBIE_SKIN, 0x34443E, 0x56706A, 0x7C9A94, 0xA4BEB8), ramp(ZOMBIE_SHIRT, 0x2E2218, 0x4A3828, 0x66503A, 0x846A50),
                    ramp(ZOMBIE_TROUSERS, 0x2A2620, 0x423C32, 0x5C5446, 0x786E5E))
                .detail(fill(0x8A8A86, 0x6E6E6A, 1251, top, HEAD.back(), HEAD.left(), HEAD.right()), band(0, 2, 0x8A8A86, 0x6E6E6A, 1252, face),
                    paint(face, 2, 1, pal('n', 0x1E1E1E, 'f', 0x9A9A96), "f..f", ".nn."), band(0, 4, 0x8A8A86, 0x6E6E6A, 1253, body), band(0, 5, 0x8A8A86, 0x6E6E6A, 1254, arms),
                    paint(chest, 1, 4, fur, "f....f", "F....F", "f....f"), specks(0xF4FAFF, 0.04f, 0.8f, 1255, legs))
                .extra("head", 0, -2, fur, "f......f", "fF....Ff")
                .extra("body", 8, 5, fur, "..f", ".fF", "fF.", "F..")));
        bold.put("zombie/jungle", List.of(
            alt("zombie", "prorostlý")
                .colour(ramp(ZOMBIE_SKIN, 0x22301E, 0x3E5434, 0x5E7A4C, 0x829E6A), ramp(ZOMBIE_SHIRT, 0x2A3024, 0x444C38, 0x626A50, 0x82886C),
                    ramp(ZOMBIE_TROUSERS, 0x2A241A, 0x443A2A, 0x5E523C, 0x7A6C52))
                .detail(vines(0x4A6E2E, 0x2E4A1E, 0.35f, 1261, join(body, arms, legs)), material("moss_block", 0.92f, Cover.settled(2, 1262), head),
                    material("moss_block", 0.92f, Cover.ALL, top))
                .extra("head", 0, -4, GREEN, "..l..l..", "l.lL.Ll.", ".lLlLLl.", "..LvLv..")
                .extra("arm", -2, -3, GREEN, "lL..", ".lLl", "..vL")
                .extra("body", 8, -3, GREEN, "..Ll", "lLl.", "Lv..")
                .extra("arm", 1, 12, GREEN, "v", "l", "v", "L"),
            alt("zombie", "kostra v liánách")
                .colour(ramp(ZOMBIE_SKIN, 0x1E2A1A, 0x38502E, 0x567444, 0x789A62), ramp(ZOMBIE_SHIRT, 0x241E16, 0x3A3024, 0x524636, 0x6E604C),
                    ramp(ZOMBIE_TROUSERS, 0x1E1A14, 0x322C22, 0x484032, 0x625846))
                .detail(paint(face, 0, 0, BONE, skull), paint(chest, 1, 2, pal('b', 0xDCD2B8, 'B', 0xB4A88C, 'k', 0x24381A), ribcage), paint(arm, 0, 5, BONE, forearm),
                    vines(0x4A6E2E, 0x2E4A1E, 0.22f, 1271, join(arms, legs)), paint(chest, 0, 0, GREEN, "v.......", ".l......", "..v....."))
                .extra("body", 2, 12, GREEN, "v...", "l..v", "...l")
                .extra("head", 6, -1, GREEN, "lL"),
            alt("zombie", "kmen")
                .detail(material("jungle_log", 0.92f, Cover.ALL, join(head, body, arms, legs, new Rect[] {top})),
                    material("moss_block", 0.9f, Cover.blobs(0.2f, 2.4f, 1281), join(head, body, arms, legs)), keepDark(0.2f, 0x1A120A, face))
                .extra("head", 1, -4, BRANCH, "lLl...", "LlL.l.", ".t.lL.", ".T.t..")
                .extra("arm", -3, 1, BRANCH, "lL..", "Llt.", "..tT")
                .extra("body", 8, 3, BRANCH, ".tlL", "Tt.l")
                .extra("leg", -2, 3, FUNGUS, "mM", "ss")));
        var weed = pal('v', 0x3E5230, 'l', 0x5E7046);
        var straw = pal('s', 0xC8AA66, 'S', 0x9A7E44);
        bold.put("zombie/swamp", List.of(
            alt("zombie", "rákosím zarostlý")
                .colour(ramp(ZOMBIE_SKIN, 0x1E2E22, 0x385040, 0x56765E, 0x78987E), ramp(ZOMBIE_SHIRT, 0x2A2618, 0x443E2A, 0x605840, 0x7E7458),
                    ramp(ZOMBIE_TROUSERS, 0x221C14, 0x383022, 0x504634, 0x6A5E48))
                .detail(material("mud", 0.9f, Cover.climbing(6, 1291), legs), specks(0x7A9A4A, 0.1f, 0.8f, 1292, join(body, arms)))
                .extra("arm", 0, -9, REED, ".c..", ".C..", ".C.c", ".r.C", ".r.r", "rR.r", "r.rR", "R.r.", "r.R.")
                .extra("body", 8, -7, REED, "..c.", "..C.", "..r.", "r.r.", "R.rr", "r.R.", "rR.r")
                .extra("head", 2, -3, REED, "r..r", "R.rR", "rRr."),
            alt("zombie", "utopenec")
                .colour(ramp(ZOMBIE_SKIN, 0x4A5A54, 0x74887E, 0x9CB0A4, 0xC2D2C6), ramp(ZOMBIE_SHIRT, 0x1A2420, 0x2A3A34, 0x3E524A, 0x567068),
                    ramp(ZOMBIE_TROUSERS, 0x141A16, 0x222C26, 0x343E36, 0x48544A))
                .detail(paint(chest, 1, 2, pal('b', 0xC8CCB8, 'B', 0xA0A690, 'k', 0x141C16), ribcage), drip(0x3E5230, 3, 1301, head),
                    paint(face, 0, 4, pal('e', 0xDCE8E0), ".ee..ee."), specks(0x1A1410, 0.04f, 0.9f, 1302, arms))
                .extra("arm", 0, 12, weed, "v.l.", "v.v.", "..l.", "..v.")
                .extra("body", 8, 12, weed, ".l.v", ".v.l", "...v")
                .extra("head", -1, 2, weed, "v", "l", "v"),
            alt("zombie", "rybář")
                .colour(ramp(ZOMBIE_SKIN, 0x1E2E22, 0x385040, 0x56765E, 0x78987E), ramp(ZOMBIE_SHIRT, 0x2E2A1C, 0x4A442E, 0x666044, 0x847C5E),
                    ramp(ZOMBIE_TROUSERS, 0x221C14, 0x383022, 0x504634, 0x6A5E48))
                .detail(fill(0xC8AA66, 0x9A7E44, 1311, top), band(0, 2, 0xC8AA66, 0x9A7E44, 1312, head), band(2, 1, 0x6E5430, 0x5A4426, 1313, head),
                    paint(chest, 0, 0, pal('n', 0x9A8E6A), "n.n.....", ".n.n....", "n.n.n...", ".n.n.n..", "..n.n.n.", "...n.n.n", "....n.n.", ".....n.n"),
                    band(7, 5, 0x2A3A2A, 0x1E2A1E, 1314, legs))
                .extra("head", -2, 2, straw, "sSssSsssSssS")
                .extra("head", 1, -1, straw, "sSsssS")));
    }

    private static void skeletonBold(Map<String, List<Design>> bold) {
        Rect[] head = HEAD.sides(), arms = BONE_ARM.sides(), legs = BONE_LEG.sides(), body = BODY.sides();
        Rect face = HEAD.front(), chest = BODY.front();
        var cloth = pal('c', 0x9A8258, 'C', 0x6E5C3E);
        bold.put("skeleton/desert", List.of(
            alt("skeleton", "se suchým keřem")
                .colour(ramp(Zone.ALL, 0x2A2012, 0x7A6844, 0xA8966C, 0xC8B88E, 0xE0D4AE))
                .detail(paint(chest, 2, 3, TWIG, "t..t", "Tt.T", ".tT.", ".T.."))
                .extra("head", 1, -4, TWIG, "t..t.t", ".tT.t.", "..Tt..", "..T...")
                .extra("body", 8, 2, TWIG, ".t.t", "tT..", "T...")
                .extra("arm", -3, 3, TWIG, "t.t", ".Tt", "..T"),
            alt("skeleton", "v cárech")
                .colour(ramp(Zone.ALL, 0x2A2012, 0x7A6844, 0xA8966C, 0xC8B88E, 0xE0D4AE))
                .detail(fill(0x9A8258, 0x6E5C3E, 1321, HEAD.top(), HEAD.back()), band(0, 2, 0x9A8258, 0x6E5C3E, 1322, head),
                    band(0, 5, 0x8A7450, 0x6E5C3E, 1323, body), band(0, 4, 0x8A7450, 0x6E5C3E, 1324, arms), paint(chest, 0, 5, cloth, "c.Cc..c.", "..c....C"))
                .extra("arm", -1, 4, cloth, "c..", "Cc.", ".c.", ".C.")
                .extra("body", 8, 5, cloth, "..c", "c.C", "C.c")
                .extra("head", 8, 2, cloth, "c", "C", "c", "c", "C"),
            alt("skeleton", "s kaktusem")
                .colour(ramp(Zone.ALL, 0x3A3020, 0x8A7A5A, 0xC0B08A, 0xE0D4B0, 0xF4ECD0))
                .detail(paint(chest, 3, 6, CACTUS, "cC", "Cs", "cC", "cC"), material("sand", 0.9f, Cover.climbing(4, 1331), legs))
                .extra("head", 5, -4, CACTUS, ".f.", "cCs", "cC.", "cC.")
                .extra("body", 8, 0, CACTUS, ".cs", ".C.", "cC.")));
        var lichen = pal('g', 0x7AB8A0, 'G', 0xB0E0C8);
        var root = pal('r', 0x8A6A48, 'R', 0x6A5038);
        var web = pal('w', 0xE8E8E8, 'W', 0xC0C0C4);
        bold.put("skeleton/cave", List.of(
            alt("skeleton", "se svítícím lišejníkem")
                .colour(ramp(Zone.ALL, 0x1A1C1A, 0x4A504A, 0x70786E, 0x949C90, 0xB6BEB2))
                .detail(patches(0x7AB8A0, 0.22f, 2.2f, 0.85f, 1341), specks(0xC0F0DC, 0.05f, 1f, 1342), keepDark(0.33f, 0x0E100E, face))
                .extra("arm", 0, 12, lichen, "g.", "gG", ".g")
                .extra("head", -1, 2, lichen, "g", "G")
                .extra("body", 8, 12, lichen, ".g", "Gg", "g."),
            alt("skeleton", "s kořeny")
                .colour(ramp(Zone.ALL, 0x241A10, 0x6A5840, 0x9A886A, 0xBEAE90, 0xDCD0B4))
                .detail(material("rooted_dirt", 0.92f, Cover.settled(3, 1351), head), material("rooted_dirt", 0.92f, Cover.ALL, HEAD.top()))
                .extra("head", 1, -2, root, "r..r.R", "RrrRrr")
                .extra("head", -1, 3, root, "r", "r", "R", "r")
                .extra("head", 8, 2, root, "r", "R", "r", "r", "R", "r")
                .extra("arm", 0, 12, root, "r.", "R.", "r."),
            alt("skeleton", "pavučinový")
                .colour(ramp(Zone.ALL, 0x1E1E20, 0x5A5A5E, 0x84848A, 0xA8A8AE, 0xC8C8CE))
                .detail(specks(0xE8E8E8, 0.06f, 0.7f, 1361), paint(chest, 1, 3, web, "w....w", ".w..w.", "..wW..", ".w..w."))
                .extra("head", -3, 4, web, "..w", ".wW", "wWw", "W.w")
                .extra("head", 8, 4, web, "w..", "Ww.", "wWw", "w.W")
                .extra("leg", 2, 0, web, "wW", "Ww", ".w", "w.", ".W")
                .extra("arm", 0, 12, web, "w", "w", "W")));
    }

    private static void endermanBold(Map<String, List<Design>> bold) {
        Rect[] limbs = ENDER_LIMB.sides(), body = ENDER_BODY.sides(), head = HEAD.sides();
        Rect[] whole = join(body, head, limbs, new Rect[] {HEAD.top()});
        Rect chest = ENDER_BODY.front(), limb = ENDER_LIMB.front(), face = HEAD.front();
        String[] spine = {"bbbbbbbb", "xxxbbxxx", "bbbbbbbb", "xxxbbxxx", "bbbbbbbb", "xxxbbxxx", "bbbbbbbb", "xxxbbxxx", "xbbbbbbx", "xxbbbbxx", "xxxbbxxx"};
        var lava = pal('o', 0xE8501A, 'O', 0xFFB02E);
        var ash = pal('a', 0xB0B0B4, 'A', 0x7A7A80);
        bold.put("enderman/nether", List.of(
            alt("enderman", "witherová kostra")
                .colour(ramp(ENDERMAN_BODY, 0x101012, 0x3A3A40))
                .detail(paint(chest, 0, 1, pal('b', 0x4A4A52), spine), paint(ENDER_BODY.back(), 0, 1, pal('b', 0x4A4A52), spine),
                    paint(face, 1, 6, pal('t', 0x8A8A92, 'k', 0x060608), "tktktk", "ktktkt"), band(14, 2, 0x4A4A52, 0x3A3A40, 1401, limbs),
                    specks(0x8A8A92, 0.05f, 0.7f, 1402)),
            alt("enderman", "magmový")
                .colour(ramp(ENDERMAN_BODY, 0x0C0604, 0x2E1A14))
                .detail(bricks(4, 4, 0xF06A1A, 0.95f, join(body, head)), rings(5, 1, 0xF06A1A, 0.95f, limbs), rise(0xFFB02E, 3, 1411, limbs),
                    specks(0xFFC04A, 0.03f, 1f, 1412))
                .extra("arm", 0, 30, lava, "oO", "O.", "o.")
                .extra("body", 8, 30, lava, "Oo", ".O", ".o"),
            alt("enderman", "popelový")
                .colour(ramp(ENDERMAN_BODY, 0x4A4A4E, 0x9A9AA0))
                .detail(specks(0x2A2A2E, 0.1f, 0.8f, 1421), specks(0xD8D8DC, 0.06f, 0.9f, 1422), dissolve(16, 1423, limbs), dissolve(8, 1424, body))
                .extra("arm", -2, 24, ash, "a").extra("arm", -1, 31, ash, "A").extra("body", 11, 20, ash, "a").extra("body", 12, 28, ash, "A")
                .extra("leg", 2, 31, ash, "a.A").extra("leg", -1, 27, ash, "a")));
        var owl = pal('d', 0x4A4238, 'D', 0x2E2822, 'w', 0xF4F6F8);
        var mane = pal('w', 0xD0D4D8, 'W', 0xA0A6AE);
        var block = pal('i', 0xB8D8EC, 'I', 0x8AB8D8, 'd', 0x3A5A7A, 'w', 0xE8F4FA);
        bold.put("enderman/snowy", List.of(
            alt("enderman", "sovice")
                .colour(ramp(ENDERMAN_BODY, 0xC8CCD0, 0xF4F6F8))
                .detail(paint(chest, 0, 1, owl, "d..d..d.", "........", ".d..d..d", "........", "d..d..d.", "........", ".d..d..d", "........", "d..d..d.", "........", ".d..d..d"),
                    paint(limb, 0, 2, owl, "d.", "..", "..", ".d", "..", "..", "d.", "..", "..", ".d", "..", "..", "d.", "..", "..", ".d", "..", "..", "d.", "..", "..", ".d"),
                    paint(face, 0, 0, owl, "d.d..d.d", ".d....d."), paint(face, 3, 5, owl, "DD", ".D"), band(28, 2, 0x2E2822, 0x1E1A16, 1431, limbs))
                .extra("arm", -1, 10, owl, "w", "d", "w", ".", "w", "d")
                .extra("body", 10, 10, owl, "w", "d", "w", ".", "w", "d"),
            alt("enderman", "huňatý")
                .colour(ramp(ENDERMAN_BODY, 0x0A0C12, 0x2A3040))
                .detail(drip(0xD0D4D8, 6, 1441, body), drip(0xD0D4D8, 8, 1442, limbs), drip(0xD0D4D8, 2, 1443, head), fill(0xD0D4D8, 0xA0A6AE, 1444, HEAD.top()))
                .extra("head", 0, -1, mane, "wWwwWwww")
                .extra("head", -1, 1, mane, "w", "W").extra("head", 8, 1, mane, "W", "w")
                .extra("arm", -1, 2, mane, "w", "W", "w", ".", "w")
                .extra("body", 10, 2, mane, "w", "w", "W", ".", "w"),
            alt("enderman", "zamrzlý v ledu")
                .colour(ramp(ENDERMAN_BODY, 0x000306, 0x1A2636))
                .detail(material("snow", 0.95f, Cover.settled(2, 1451), join(head, body)), material("snow", 0.95f, Cover.ALL, HEAD.top()), specks(0xDCEFFA, 0.06f, 0.85f, 1452))
                .extra("head", 0, -1, SNOW, "wwWwwwWw")
                .extra("leg", -2, 16, block, "..iIwiIi..", ".iwiiIiiI.", "iIddiIddiI", "iiddiiddIi", "Iiddwiddii", "iIddiIddiI", "iiddIiddii", "widdiiddIi", "iIddiiddiI", "Iiddiwddii",
                    "iiddIiddiI", "iIddiiddIi", "IiddiIddii", "iiIiiiIiiI")));
        var linen = pal('l', 0xD8CCA8, 'L', 0xB0A480);
        var jackal = pal('k', 0x141210, 's', 0xC8AA72);
        var viper = pal('b', 0x7A5A32, 'B', 0x5A3E20);
        bold.put("enderman/desert", List.of(
            alt("enderman", "mumifikovaný")
                .colour(ramp(ENDERMAN_BODY, 0x8E8060, 0xD8CCA8))
                .detail(wraps(0x5A4E36, 0.8f, whole), paint(chest, 0, 4, pal('k', 0x0A0A0C), "..kkk...", ".kk....."), paint(limb, 0, 9, pal('k', 0x0A0A0C), "kk", ".k"),
                    paint(limb, 0, 20, pal('k', 0x0A0A0C), "k.", "kk"), paint(face, 0, 3, pal('k', 0x0A0A0C), "kkkkkkkk"), paint(face, 0, 5, pal('k', 0x0A0A0C), "kkkkkkkk"))
                .extra("arm", -1, 14, linen, "l", "L", "l", "l")
                .extra("body", 10, 22, linen, "l", "l", "L")
                .extra("arm", 0, 30, linen, "l.", "L.", "l."),
            alt("enderman", "šakal")
                .colour(ramp(ENDERMAN_BODY, 0x060606, 0x1E1C1A))
                .detail(rise(0xB89A64, 9, 1461, limbs), paint(chest, 2, 0, pal('s', 0xC8AA72, 'S', 0xA08450), ".ss.", "sSss", "ssSs", ".ss.", ".sS."),
                    paint(face, 2, 5, pal('s', 0xB89A64, 'n', 0x000000), "ssss", ".nn."))
                .extra("head", 0, -4, jackal, "k......k", "kk....kk", "ks....sk", "kk....kk")
                .extra("body", 10, 11, jackal, ".k", "kk", "ks", ".s"),
            alt("enderman", "zmijí")
                .colour(ramp(ENDERMAN_BODY, 0xA88A56, 0xDCC690))
                .detail(paint(chest, 0, 0, viper, "..bBb...", ".bB.Bb..", "..bBb...", "........", "....bBb.", "...bB.Bb", "....bBb.", "........", "..bBb...", ".bB.Bb..", "..bBb..."),
                    paint(limb, 0, 1, viper, "bB", "Bb", "..", "..", "bB", "Bb", "..", "..", "bB", "Bb", "..", "..", "bB", "Bb", "..", "..", "bB", "Bb", "..", "..", "bB", "Bb", "..", "..", "bB", "Bb"),
                    paint(HEAD.top(), 2, 2, viper, "bBb.", "B.Bb", "bBb."), specks(0x8A6E3E, 0.08f, 0.6f, 1471))
                .extra("head", 1, -2, viper, "b....b", "B....B")));
    }

    /**
     * Fifth round: M, N and O, for the last places. It follows what was chosen so far: the enderman stays dark
     * and eerie (the wither skeleton and the mummy were taken, the pretty ones were not), the zombie gets growths
     * or a figure, and in the jungle a bold pattern, as on the chosen skeleton and spiders there.
     */
    private static Map<String, List<Design>> fifthRound() {
        var last = new LinkedHashMap<String, List<Design>>();
        zombieLast(last);
        endermanLast(last);
        return last;
    }

    private static final Map<Character, Integer> SPRUCE = pal('n', 0x2E4A3A, 'N', 0x1E3428, 't', 0x4A3620, 'w', 0xF4FAFF);

    private static void zombieLast(Map<String, List<Design>> last) {
        Rect[] head = HEAD.sides(), arms = ZOMBIE_ARM.sides(), legs = ZOMBIE_LEG.sides(), body = BODY.sides();
        Rect face = HEAD.front(), top = HEAD.top(), chest = BODY.front();
        var rim = pal('f', 0xC8BEA8, 'F', 0x9A8E78);
        var berry = pal('l', 0x3E6A3A, 'L', 0x2A4A2A, 'r', 0xB8242A, 't', 0x4A3620, 'w', 0xF4FAFF);
        last.put("zombie/snowy", List.of(
            alt("zombie", "smrkem prorostlý")
                .colour(ramp(ZOMBIE_SKIN, 0x2A3A34, 0x48605A, 0x6A867E, 0x90AAA2), ramp(ZOMBIE_SHIRT, 0x2A2E26, 0x44483C, 0x606454, 0x7E8270),
                    ramp(ZOMBIE_TROUSERS, 0x26241E, 0x3E3A30, 0x565244, 0x726C5C))
                .detail(material("spruce_log", 0.85f, Cover.blobs(0.3f, 2.6f, 1501), join(body, arms, legs)), material("snow", 0.95f, Cover.settled(1, 1502), join(head, body, arms)),
                    material("snow", 0.95f, Cover.ALL, top), material("snow", 0.9f, Cover.climbing(3, 1503), legs))
                .extra("arm", 0, -8, SPRUCE, "..w.", "..n.", ".wN.", ".nNn", "w.t.", "nNtn", ".Ntw", "..t.")
                .extra("body", 8, -6, SPRUCE, ".w..", ".n..", "nNw.", ".tNn", ".t..", ".t..")
                .extra("head", 2, -4, SPRUCE, ".w..", ".n..", "nNn.", ".t.."),
            alt("zombie", "polárník")
                .colour(ramp(ZOMBIE_SKIN, 0x34443E, 0x56706A, 0x7C9A94, 0xA4BEB8), ramp(ZOMBIE_SHIRT, 0x1E2A3A, 0x2E4058, 0x445A76, 0x5E7692),
                    ramp(ZOMBIE_TROUSERS, 0x1E1E22, 0x323238, 0x4A4A52, 0x64646E))
                .detail(fill(0x2E4058, 0x1E2A3A, 1511, top, HEAD.back(), HEAD.left(), HEAD.right()),
                    paint(face, 0, 0, rim, "fFffFffF", "f......f", "F......F", "f......f", "f......F", "F......f", "f......f", "fFffFffF"),
                    paint(face, 1, 3, pal('g', 0x1A1A1A, 'o', 0xB8862A, 'O', 0xD8A63A), "gggggg", "oOggOo", "gggggg"),
                    paint(chest, 0, 0, pal('r', 0xB89A64, 'R', 0x8A7244), "r.......", ".R......", "..r.....", "...R....", "....r...", ".....R..", "......r.", ".......R"),
                    band(8, 2, 0xC8BEA8, 0x9A8E78, 1512, arms), band(9, 3, 0x3A2E22, 0x2A2018, 1513, legs), specks(0xF4FAFF, 0.05f, 0.8f, 1514, join(body, arms, legs)))
                .extra("head", -1, -1, rim, ".fFffFffF.")
                .extra("head", -1, 1, rim, "f", "F", "f", "f", "F", "f")
                .extra("head", 8, 1, rim, "F", "f", "f", "F", "f", "f"),
            alt("zombie", "s keřem bobulí")
                .colour(ramp(ZOMBIE_SKIN, 0x2A3A34, 0x48605A, 0x6A867E, 0x90AAA2), ramp(ZOMBIE_SHIRT, 0x3A3226, 0x564A38, 0x72644C, 0x8E8064),
                    ramp(ZOMBIE_TROUSERS, 0x26241E, 0x3E3A30, 0x565244, 0x726C5C))
                .detail(vines(0x3E6A3A, 0x2A4A2A, 0.2f, 1521, join(body, arms)), specks(0xB8242A, 0.03f, 1f, 1522, join(body, arms)),
                    material("snow", 0.95f, Cover.settled(1, 1523), join(head, body, arms)), material("snow", 0.95f, Cover.ALL, top),
                    material("podzol_top", 0.85f, Cover.climbing(4, 1524), legs))
                .extra("arm", -2, -5, berry, ".lL.w", "lrLl.", "LlLrl", ".ltL.", "..t..")
                .extra("body", 8, -4, berry, "wLl.", "lLrL", "rLl.", ".t..")
                .extra("head", 1, -3, berry, ".lLr.l", "lLlLlL", ".rL.l.")
                .extra("leg", -2, 2, berry, "lL", "rl")));
        var paints = pal('w', 0xE8E0C8, 'r', 0xA83A2A, 't', 0x2A8A82);
        var trap = pal('g', 0x4A7A32, 'G', 0x2E5A22, 'r', 0x8A2A3A, 'R', 0x5E1A28, 't', 0xE8E0C8);
        last.put("zombie/jungle", List.of(
            alt("zombie", "malovaný")
                .colour(ramp(ZOMBIE_SKIN, 0x1E3A1E, 0x3A6230, 0x5A8A44, 0x80AE62), ramp(ZOMBIE_SHIRT, 0x1E3A1E, 0x3A6230, 0x5A8A44, 0x80AE62),
                    ramp(ZOMBIE_TROUSERS, 0x1E3A1E, 0x3A6230, 0x5A8A44, 0x80AE62))
                .detail(paint(face, 0, 0, paints, ".r.rr.r.", "..tttt.."), paint(face, 0, 5, paints, "ww....ww", ".r....r."),
                    paint(chest, 0, 2, paints, "w......w", ".w....w.", "..wrrw..", "...tt...", "..wrrw..", ".w....w.", "w......w"), paint(chest, 1, 0, BONE, "b.bb.b"),
                    band(3, 1, 0xE8E0C8, 0xC8C0A8, 1531, arms), band(5, 1, 0xA83A2A, 0x8A2E22, 1532, arms), band(9, 1, 0x2A8A82, 0x1E6A64, 1533, arms),
                    band(10, 2, 0x7A5C3A, 0x5A4228, 1534, body), band(0, 4, 0x7A5C3A, 0x5A4228, 1535, legs), band(8, 1, 0xE8E0C8, 0xC8C0A8, 1536, legs),
                    band(10, 1, 0xA83A2A, 0x8A2E22, 1537, legs)),
            alt("zombie", "šípová žába")
                .colour(ramp(ZOMBIE_BODY, 0x08241A, 0x175A3E, 0x2C8A5E, 0x52B482))
                .detail(patches(0x0A0A0C, 0.32f, 1.8f, 0.95f, 1541, join(head, body, arms, legs)), band(10, 2, 0x0A0A0C, 0x141418, 1542, arms),
                    band(10, 2, 0x0A0A0C, 0x141418, 1543, legs), fill(0x2C8A5E, 0x175A3E, 1544, top))
                .extra("head", 0, -2, pal('g', 0x2C8A5E, 'k', 0x0A0A0C), "gg....gg", "gk....kg"),
            alt("zombie", "masožravka")
                .colour(ramp(ZOMBIE_SKIN, 0x22301E, 0x3E5434, 0x5E7A4C, 0x829E6A), ramp(ZOMBIE_SHIRT, 0x2A3024, 0x444C38, 0x626A50, 0x82886C),
                    ramp(ZOMBIE_TROUSERS, 0x2A241A, 0x443A2A, 0x5E523C, 0x7A6C52))
                .detail(fill(0x4A7A32, 0x2E5A22, 1551, top), band(0, 3, 0x4A7A32, 0x2E5A22, 1552, head), vines(0x4A7A32, 0x2E5A22, 0.25f, 1553, join(body, arms)))
                .extra("head", -1, -6, trap, "t.t....t.t", "gtgt..tgtg", "gGrg..grGg", "gGrRggRrGg", ".gGrRRrGg.", "..gGggGg..")
                .extra("arm", 0, 12, GREEN, "v...", "l...", ".v..", ".l..")));
    }

    private static void endermanLast(Map<String, List<Design>> last) {
        Rect[] limbs = ENDER_LIMB.sides(), body = ENDER_BODY.sides(), head = HEAD.sides();
        Rect chest = ENDER_BODY.front(), back = ENDER_BODY.back(), face = HEAD.front();
        String[] spine = {"bbbbbbbb", "xxxbbxxx", "bbbbbbbb", "xxxbbxxx", "bbbbbbbb", "xxxbbxxx", "bbbbbbbb", "xxxbbxxx", "xbbbbbbx", "xxbbbbxx", "xxxbbxxx"};
        String[] core = {"bbbbbbbb", "oOobboOo", "bbbbbbbb", "OoObbOoO", "bbbbbbbb", "oOobboOo", "bbbbbbbb", "xoObbOox", "xbbbbbbx", "xxbbbbxx", "xxxbbxxx"};
        var wart = pal('r', 0x8A1A1E, 'R', 0x5E0E14, 'p', 0xB8303A);
        var glow = pal('b', 0x3A3A40, 'o', 0xE8501A, 'O', 0xFFB02E);
        var horn = pal('h', 0x3A2E2A, 'H', 0x5E4E44, 'k', 0x1A1210);
        last.put("enderman/nether", List.of(
            alt("enderman", "obrostlý wartem")
                .colour(ramp(ENDERMAN_BODY, 0x0A0204, 0x241014))
                .detail(patches(0x8A1A1E, 0.22f, 2.2f, 0.9f, 1601, join(body, head)), patches(0x8A1A1E, 0.15f, 2f, 0.9f, 1602, limbs), specks(0xB8303A, 0.04f, 1f, 1603))
                .extra("head", 0, -3, wart, ".rR..pr.", "rRprRrRr", "RrRrrRpR")
                .extra("arm", -2, -2, wart, ".rR.", "rpRr", ".Rr.")
                .extra("body", 8, -2, wart, ".Rr.", "rRpr", ".rR.")
                .extra("arm", -1, 14, wart, "r", "R").extra("body", 10, 20, wart, "R", "r"),
            alt("enderman", "žhavá kostra")
                .colour(ramp(ENDERMAN_BODY, 0x101012, 0x3A3A40))
                .detail(paint(chest, 0, 1, glow, core), paint(back, 0, 1, glow, core), paint(face, 1, 6, pal('t', 0x8A8A92, 'k', 0x060608), "tktktk", "ktktkt"),
                    band(14, 1, 0xE8501A, 0xC8401A, 1611, limbs), specks(0xE8501A, 0.03f, 1f, 1612, limbs)),
            alt("enderman", "rohatý")
                .colour(ramp(ENDERMAN_BODY, 0x140406, 0x3E1418))
                .detail(rise(0x0A0204, 6, 1621, limbs), paint(face, 1, 6, pal('t', 0xC8C0B0), "t.tt.t"), specks(0x6E2A2A, 0.05f, 0.8f, 1622))
                .extra("head", -3, -5, horn, "h............H", "hH..........Hh", ".hH........Hh.", ".kHh......hHk.", "..kHh....hHk..")
                .extra("arm", -1, -2, horn, ".h", "hH")
                .extra("body", 8, -2, horn, "h.", "Hh")));
        var rag = pal('r', 0x5A6E78, 'R', 0x3E4E58);
        last.put("enderman/snowy", List.of(
            alt("enderman", "zmrzlá kostra")
                .colour(ramp(ENDERMAN_BODY, 0x1A2630, 0x4A6272))
                .detail(paint(chest, 0, 1, pal('b', 0x8AB0C4), spine), paint(back, 0, 1, pal('b', 0x8AB0C4), spine),
                    paint(face, 1, 6, pal('t', 0xB8D4E2, 'k', 0x0A1016), "tktktk", "ktktkt"), band(14, 2, 0x8AB0C4, 0x6A90A4, 1631, limbs),
                    drip(0xE8F4FA, 1, 1632, head), fill(0xE8F4FA, 0xD0E2EC, 1633, HEAD.top()), specks(0xE8F4FA, 0.06f, 0.9f, 1634))
                .extra("body", 0, 12, rag, "rR.rr.Rr", "r..R..r.", "...r....")
                .extra("arm", -1, 8, rag, "r", "R", "r")
                .extra("body", 10, 6, rag, "R", "r")
                .extra("arm", 0, 30, FROST, "iI", "i."),
            alt("enderman", "wendigo")
                .colour(ramp(ENDERMAN_BODY, 0x0A0806, 0x2A241E))
                .detail(paint(face, 0, 0, BONE, "bbbbbbbb", "bBbbbbBb", "bbbbbbbb", "bbbbbbbb", "...bb...", ".bbbbbb.", "..bkkb..", "..bBBb.."),
                    fill(0xDCD2B8, 0xB4A88C, 1641, HEAD.top()), band(0, 4, 0xDCD2B8, 0xB4A88C, 1642, HEAD.left(), HEAD.right(), HEAD.back()),
                    paint(chest, 0, 2, BONE, ".bb..bb.", "........", ".bb..bb.", "........", ".bb..bb."), specks(0x4A3E32, 0.08f, 0.8f, 1643), specks(0xF4FAFF, 0.03f, 0.9f, 1644))
                .extra("head", -4, -6, BONE, "b.b..........b.b", "b.b..b....b..b.b", ".bB..b....b..Bb.", "..bBb......bBb..", "...bB......Bb...", "....bB....Bb....")
                .extra("arm", 0, 30, BONE, "b.", "B.")
                .extra("body", 8, 30, BONE, ".b", ".B"),
            alt("enderman", "smrkové větve")
                .colour(ramp(ENDERMAN_BODY, 0x04060A, 0x161E22))
                .detail(material("snow", 0.95f, Cover.settled(1, 1651), join(head, body)), fill(0xFFFFFF, 0xE4EEF4, 1652, HEAD.top()), specks(0x2E4A3A, 0.05f, 0.8f, 1653))
                .extra("arm", -3, -10, SPRUCE, "..w.", "..n.", ".wN.", ".nNn", "w.t.", "nNt.", ".Nt.", "..tw", "..tn", ".nt.", "..t.")
                .extra("body", 8, -9, SPRUCE, ".w..", ".n..", ".Nw.", "nNn.", ".t.w", ".tNn", ".tN.", "wt..", "nt..", ".t..")
                .extra("head", 2, -3, SPRUCE, ".w..", "nNn.", ".t.n")));
        var nemes = pal('g', 0xB8963A, 'G', 0x8A6E24, 'n', 0x1E2A4A);
        var dark = pal('k', 0x2A2012);
        last.put("enderman/desert", List.of(
            alt("enderman", "vybělená kostra")
                .colour(ramp(ENDERMAN_BODY, 0x8A7A5A, 0xE0D4B0))
                .detail(paint(chest, 0, 1, pal('b', 0xE8DEC0), spine), paint(back, 0, 1, pal('b', 0xE8DEC0), spine),
                    paint(face, 1, 6, pal('t', 0xF4ECD0, 'k', 0x2A2012), "tktktk", "ktktkt"), paint(face, 0, 3, dark, "kkk..kkk"), paint(face, 0, 5, dark, "kkk..kkk"),
                    band(14, 2, 0xE8DEC0, 0xC8BC98, 1661, limbs), material("sand", 0.9f, Cover.climbing(6, 1662), limbs), specks(0x6E5C3E, 0.06f, 0.6f, 1663)),
            alt("enderman", "strážce hrobky")
                .colour(ramp(ENDERMAN_BODY, 0x060606, 0x1E1C1A))
                .detail(fill(0xB8963A, 0x8A6E24, 1671, HEAD.top()), paint(face, 0, 0, nemes, "gngngngn", "GgGgGgGg", "gngngngn"),
                    band(0, 3, 0xB8963A, 0x8A6E24, 1672, HEAD.left(), HEAD.right(), HEAD.back()),
                    paint(chest, 0, 0, nemes, "gGgggGgg", "nGnggnGn", ".gGggGg.", "...gg..."), band(11, 1, 0xB8963A, 0x8A6E24, 1673, body),
                    band(8, 1, 0xB8963A, 0x8A6E24, 1674, limbs), band(27, 1, 0xB8963A, 0x8A6E24, 1675, limbs))
                .extra("head", -1, 0, nemes, "g", "n", "g", "n", "g", "n", "g", "G", "g")
                .extra("head", 8, 0, nemes, "g", "n", "g", "n", "g", "n", "g", "G", "g")
                .extra("head", 3, -2, nemes, "gG", "Gg"),
            alt("enderman", "s kaktusem")
                .colour(ramp(ENDERMAN_BODY, 0x040200, 0x221A10))
                .detail(material("sand", 0.9f, Cover.climbing(8, 1681), limbs), paint(chest, 5, 4, CACTUS, "cC", "Cs", "cC", "sc", "cC", "Cc"), specks(0xD8BE84, 0.04f, 0.8f, 1682))
                .extra("arm", -1, -7, CACTUS, ".cC.", "scC.", ".cCs", ".cC.", "scC.", ".cC.", ".cC.")
                .extra("head", 4, -4, CACTUS, ".f..", "cCs.", "cC..", "cCc.")
                .extra("body", 10, 4, CACTUS, "..cs", "..Cc", "cCcC")));
    }

    /**
     * Sixth round: P, Q and R, for the three places still open. The zombie looks that were taken all turn the
     * whole mob into one thing (ice, mud, dripstone, a miner) and none of them keeps the green skin, so these do
     * the same. The enderman stays dark and eerie.
     */
    private static Map<String, List<Design>> sixthRound() {
        var whole = new LinkedHashMap<String, List<Design>>();
        Rect[] head = HEAD.sides(), arms = ZOMBIE_ARM.sides(), legs = ZOMBIE_LEG.sides(), body = BODY.sides();
        Rect face = HEAD.front(), top = HEAD.top(), chest = BODY.front();
        var horns = pal('h', 0xE0D8C0, 'H', 0xB8AE94);
        var beard = pal('b', 0xB8742E, 'B', 0x8E561E);
        var rag = pal('r', 0x5A6A6E, 'R', 0x3E4A4E);
        var steel = pal('s', 0x8E9AA6, 'S', 0x66727E);
        whole.put("zombie/snowy", List.of(
            alt("zombie", "viking")
                .colour(ramp(ZOMBIE_SKIN, 0x34443E, 0x56706A, 0x7C9A94, 0xA4BEB8), ramp(ZOMBIE_SHIRT, 0x3A3E44, 0x565C64, 0x747C86, 0x949CA6),
                    ramp(ZOMBIE_TROUSERS, 0x2E2218, 0x4A3828, 0x66503A, 0x846A50))
                .detail(fill(0x9AA2A8, 0x6E767C, 1701, top), band(0, 3, 0x9AA2A8, 0x6E767C, 1702, head), band(3, 1, 0x6E767C, 0x565C64, 1703, head),
                    paint(face, 3, 4, pal('i', 0x6E767C), "ii", "ii"), paint(face, 1, 6, beard, "bBbbBb", ".bBBb."), bricks(2, 2, 0x2A2E34, 0.5f, body),
                    band(0, 2, 0x6E5A44, 0x54442F, 1704, body), band(0, 3, 0x6E5A44, 0x54442F, 1705, arms), band(9, 1, 0x3A2A1A, 0x2A1E12, 1706, body),
                    band(8, 4, 0x6E5A44, 0x54442F, 1707, legs), specks(0xF4FAFF, 0.05f, 0.8f, 1708, join(body, arms, legs)))
                .extra("head", -2, -3, horns, "h..........h", "hH........Hh", ".H........H.")
                .extra("head", 2, 8, beard, "bBbb", ".bB."),
            alt("zombie", "tulák")
                .colour(ramp(ZOMBIE_SKIN, 0x2E3A44, 0x4E6070, 0x74889A, 0x9CB0C0), ramp(ZOMBIE_SHIRT, 0x3E4A4E, 0x5A6A6E, 0x7A8A8E, 0x9AAAAC),
                    ramp(ZOMBIE_TROUSERS, 0x2E363A, 0x465256, 0x606E72, 0x7C8A8E))
                .detail(fill(0x5A6A6E, 0x3E4A4E, 1711, top, HEAD.back()), band(0, 2, 0x5A6A6E, 0x3E4A4E, 1712, head),
                    paint(face, 0, 2, rag, "r......R", "R......r", "r......r"), paint(face, 0, 4, pal('e', 0xDCEEF6), ".ee..ee."),
                    paint(chest, 0, 9, pal('k', 0x2A3238), "k.kk.k.k", "..k..k.."), specks(0xE8F4FA, 0.08f, 0.85f, 1713))
                .extra("body", 0, 12, rag, "rR.rr.Rr", "r..R..r.")
                .extra("arm", 0, 12, rag, "r.Rr", "R..r", "...R")
                .extra("body", 8, 12, rag, "rR.r", ".r.R")
                .extra("head", -1, 2, rag, "r", "R", "r"),
            alt("zombie", "zamrzlý rytíř")
                .colour(ramp(ZOMBIE_SKIN, 0x34443E, 0x56706A, 0x7C9A94, 0xA4BEB8), ramp(ZOMBIE_SHIRT, 0x3A444E, 0x5A6672, 0x7E8A96, 0xA2AEBA),
                    ramp(ZOMBIE_TROUSERS, 0x2E363E, 0x48525C, 0x66727E, 0x8692A0))
                .detail(fill(0x8E9AA6, 0x66727E, 1721, top, HEAD.back(), HEAD.left(), HEAD.right()),
                    paint(face, 0, 0, steel, "sSssssSs", "ssssssss", "sSsssSss", "SSSSSSSS", "s......s", "s......s", "S......S", "s......s"),
                    paint(chest, 3, 1, steel, "SS", "SS", "SS", "SS", "SS", "SS"), band(8, 1, 0x66727E, 0x4E5862, 1722, body),
                    material("snow", 0.9f, Cover.settled(1, 1723), join(body, arms)), material("packed_ice", 0.5f, Cover.climbing(4, 1724), legs),
                    specks(0xE8F4FA, 0.06f, 0.85f, 1725))
                .extra("arm", -1, -1, steel, "sSsss", "Sssss")
                .extra("body", 8, -1, steel, "sssSs", "ssssS")
                .extra("arm", -1, 1, FROST, "i", "I")
                .extra("body", 12, 1, FROST, "I", "i")));
        var leaves = pal('l', 0x7A9A3A, 'L', 0x5A7A2A, 'b', 0xB8A85E);
        var macaw = pal('r', 0xC8281E, 'b', 0x2A5AB8, 'B', 0x1E4290, 'w', 0xF0ECE0, 'k', 0x1A1A1A, 'g', 0x3A3A3A);
        var jade = pal('j', 0x3E9A7A, 'J', 0x2A7A5E, 't', 0x4AB8B0, 'g', 0xB8963A, 'k', 0x141414, 'w', 0xE8E0C8);
        whole.put("zombie/jungle", List.of(
            alt("zombie", "bambusový")
                .colour(ramp(ZOMBIE_BODY, 0x4A3E1E, 0x8A7A3E, 0xB8A85E, 0xDCCE86))
                .detail(ribs(2, 0x6E5E2E, 0.5f, join(head, body, arms, legs)), rings(4, 1, 0x4A3E1E, 0.7f, join(head, body, arms, legs)), keepDark(0.2f, 0x1A1408, face))
                .extra("head", 0, -4, leaves, "l..L...l", ".l.l..L.", ".Ll.lLl.", "..b..b..")
                .extra("arm", -2, 2, leaves, "lL", ".l")
                .extra("body", 12, 3, leaves, "Ll", "l."),
            alt("zombie", "ara")
                .colour(ramp(ZOMBIE_BODY, 0x5A100C, 0x9A1E18, 0xC8281E, 0xE4483A))
                .detail(band(4, 3, 0xE8C02A, 0xC49E1E, 1731, arms), band(7, 5, 0x2A5AB8, 0x1E4290, 1732, arms),
                    paint(face, 0, 3, macaw, "........", "wk.gg.kw", "w..gg..w", "...kk..."), band(10, 2, 0x3A3A3A, 0x2A2A2A, 1733, legs))
                .extra("leg", 8, 4, macaw, "r.", "rb", ".b", ".B", ".B"),
            alt("zombie", "s nefritovou maskou")
                .colour(ramp(ZOMBIE_SKIN, 0x2E2A22, 0x4E4838, 0x726A54, 0x968E74), ramp(ZOMBIE_SHIRT, 0x2E2A22, 0x4E4838, 0x726A54, 0x968E74),
                    ramp(ZOMBIE_TROUSERS, 0x2E2A22, 0x4E4838, 0x726A54, 0x968E74))
                .detail(paint(face, 0, 0, jade, "jJjtjjJj", "JjjjjtjJ", "jtjJjjjj", "jjjjjJjt", "jkkjjkkj", "Jjjwwjjj", "jtwkkwJj", "jjwwwwjj"),
                    paint(chest, 0, 0, jade, "gjgjgjgj", ".gjgjgj.", "..gjgj.."), band(9, 3, 0x824A36, 0x5E3224, 1741, body), band(0, 4, 0x824A36, 0x5E3224, 1742, legs),
                    band(3, 1, 0xB8963A, 0x8A6E24, 1743, arms), band(9, 1, 0x3E9A7A, 0x2A7A5E, 1744, arms))
                .extra("head", -1, 2, jade, "g", "j", "g")
                .extra("head", 8, 2, jade, "g", "j", "g")));

        Rect[] limbs = ENDER_LIMB.sides(), torso = ENDER_BODY.sides();
        Rect front = ENDER_BODY.front(), limb = ENDER_LIMB.front();
        var rime = pal('f', 0xB8DCEC, 'F', 0xE8F6FC);
        var raven = pal('k', 0x1A1A26, 'K', 0x34344A, 'g', 0x9A9A80, 'e', 0xE8E8E8);
        var cloak = pal('c', 0x3A4248, 'C', 0x2A3036);
        whole.put("enderman/snowy", List.of(
            alt("enderman", "jinovatka")
                .colour(ramp(ENDERMAN_BODY, 0x000408, 0x101C2A))
                .detail(paint(front, 0, 0, rime, "........", ".f......", ".f...f..", ".Ff..f..", "..f.fF..", "..f.f...", "..fFf...", "...f....", "...f..f.", "...ff.F.", "....fff.", ".....f.."),
                    paint(ENDER_BODY.back(), 0, 1, rime, "....f...", "....fF..", ".f...f..", ".ff..f..", "..Ffff..", "...f....", "...f...."),
                    paint(limb, 0, 4, rime, "f.", "f.", "F.", ".f", ".f", ".f", "..", "..", "f.", "fF", ".f", ".f", "..", "..", ".F", ".f", "f.", "f."),
                    specks(0xE8F6FC, 0.03f, 0.9f, 1751, join(limbs, head)))
                .extra("head", 1, -4, rime, "..F...", ".fFf.f", "fFfFfF", ".fFfF.")
                .extra("arm", -1, -2, rime, ".f", "fF"),
            alt("enderman", "havraní")
                .colour(ramp(ENDERMAN_BODY, 0x04040A, 0x1A1A2A))
                .detail(drip(0xFFFFFF, 1, 1761, head), fill(0xFFFFFF, 0xE4EEF4, 1762, HEAD.top()), specks(0x2A2A44, 0.08f, 0.8f, 1763))
                .extra("arm", -1, 4, raven, "K", "k", ".", "K", "k", ".", "K", "k", ".", "K", "k")
                .extra("body", 10, 4, raven, "K", "k", ".", "K", "k", ".", "K", "k", ".", "K", "k")
                .extra("arm", -3, -4, raven, ".KK..", "gKeK.", ".KKKk", "..K..")
                .extra("body", 8, -4, raven, "..KK.", ".KeKg", "kKKK.", "..K.."),
            alt("enderman", "přízrak v plášti")
                .colour(ramp(ENDERMAN_BODY, 0x020406, 0x12181E))
                .detail(fill(0x3A4248, 0x2A3036, 1771, HEAD.top(), HEAD.back(), HEAD.left(), HEAD.right()), paint(HEAD.front(), 0, 0, cloak, "cCccccCc", "cccCcccc", "c......C", "c......c"),
                    paint(HEAD.front(), 0, 5, cloak, "C......c", "c......c", "cC....cc"), fill(0x3A4248, 0x2A3036, 1772, torso), band(0, 12, 0x3A4248, 0x2A3036, 1773, limbs),
                    material("snow", 0.95f, Cover.settled(1, 1774), join(head, torso)), material("snow", 0.95f, Cover.ALL, HEAD.top()))
                .extra("body", 0, 12, cloak, "cC.cc.Cc", "c..C..c.", "c.....C.", "......c.")
                .extra("arm", -1, 12, cloak, "c", "C", "c")
                .extra("body", 10, 12, cloak, "C", "c")));
        return whole;
    }

    /**
     * Seventh round: S, T and U, for the zombie in snow and in the jungle, turned down six times each.
     * Each look copies what made a chosen one work: the igloo and the jaguar of the creeper, the growths
     * of the dripstone zombie, the wraps of the mummy.
     */
    private static Map<String, List<Design>> seventhRound() {
        var copies = new LinkedHashMap<String, List<Design>>();
        Rect[] head = HEAD.sides(), arms = ZOMBIE_ARM.sides(), legs = ZOMBIE_LEG.sides(), body = BODY.sides();
        Rect[] whole = join(head, body, arms, legs, new Rect[] {HEAD.top()});
        Rect face = HEAD.front(), top = HEAD.top(), chest = BODY.front();
        var blue = pal('b', 0x6A9AE0, 'B', 0x4670BC, 'l', 0xA8C8F4);
        var tundra = pal('g', 0x8A9A6A, 'G', 0x6A7A4E, 'r', 0xA8402E, 's', 0x8A8A86, 'S', 0x6A6A68, 'y', 0xB8A86A);
        copies.put("zombie/snowy", List.of(
            alt("zombie", "z modrého ledu")
                .detail(material("blue_ice", 0.92f, Cover.ALL, whole), bricks(4, 4, 0x2A4A8A, 0.5f, join(body, arms, legs)), keepDark(0.2f, 0x0E1A3A, face),
                    specks(0xD8ECFF, 0.04f, 0.9f, 1801))
                .extra("arm", -1, -3, blue, "bBl.", "BbbB", "bBbb")
                .extra("body", 9, -2, blue, "lbB", "bBb")
                .extra("head", 1, -3, blue, ".bB...", "bBlb.b", "BbbBbB")
                .extra("leg", -2, 9, blue, "bB", "Bb", "bB")
                .extra("leg", 8, 10, blue, "lb", "bB"),
            alt("zombie", "tundrový")
                .colour(ramp(ZOMBIE_SKIN, 0x3A4038, 0x5E6658, 0x868E7C, 0xAEB4A2), ramp(ZOMBIE_SHIRT, 0x3A3A30, 0x5A5A48, 0x7A7A62, 0x9A9A80),
                    ramp(ZOMBIE_TROUSERS, 0x2E2E2A, 0x484842, 0x62625A, 0x7E7E74))
                .detail(patches(0xB8B46A, 0.2f, 2.2f, 0.8f, 1811, join(body, arms, legs)), patches(0x8AA88E, 0.15f, 2f, 0.8f, 1812, join(head, body, arms)),
                    material("stone", 0.8f, Cover.climbing(4, 1813), legs), material("snow", 0.95f, Cover.settled(1, 1814), join(head, body, arms)),
                    material("snow", 0.95f, Cover.ALL, top), specks(0xA8402E, 0.02f, 1f, 1815, join(body, arms)))
                .extra("head", 1, -3, tundra, "y.y..y", "gyGygy", "GgGgGg")
                .extra("arm", -1, -2, tundra, ".sS.", "sSss")
                .extra("arm", 0, -3, tundra, ".r..")
                .extra("body", 8, -2, tundra, "y.y.", "gGyg")
                .extra("leg", -2, 10, tundra, "sS", "Ss")
                .extra("leg", 8, 10, tundra, "yg", "Gg"),
            alt("zombie", "iglú")
                .colour(ramp(ZOMBIE_BODY, 0x8AA4BC, 0xC0D4E4, 0xDCE8F2, 0xF6FAFC))
                .detail(fill(0xE4EEF6, 0xC8D8E6, 1821, whole), bricks(3, 4, 0x7AA0C4, 0.7f, whole), paint(face, 0, 4, pal('k', 0x1A2430), ".kk..kk.", "........", "..kkkk.."))
                .extra("head", 0, -2, SNOW, "..wwWw..", ".wWwwwW.")
                .extra("arm", 0, -1, SNOW, ".wWw")
                .extra("body", 8, -1, SNOW, "wWw.")));
        var ocelot = pal('o', 0xAE8A50, 'O', 0x7E6238, 'k', 0x2A1E12, 'w', 0xD8CCAE, 'p', 0x6A4A3A);
        var cocoa = pal('c', 0xC8782A, 'C', 0x9A561E, 'y', 0xD8A83A, 's', 0x4A3620, 'l', 0x5E8A3A, 'L', 0x3E6A2A);
        copies.put("zombie/jungle", List.of(
            alt("zombie", "ocelotí")
                .colour(ramp(ZOMBIE_BODY, 0x4A3A22, 0x7E6238, 0xAE8A50, 0xCDB07A))
                .detail(specks(0x2A1E12, 0.12f, 0.95f, 1831, join(head, arms, legs)), paint(chest, 0, 1, ocelot, "k..kk..k", "........", ".kk...k.", "........", "k...kk..", "........", "..kk...k"),
                    paint(chest, 2, 7, ocelot, ".ww.", "wwww", "wwww", ".ww."), paint(face, 0, 0, ocelot, ".k.kk.k.", ".k....k."), paint(face, 2, 5, ocelot, ".ww.", "wkkw", "...."), keepDark(0.2f, 0x1A120A, face))
                .extra("head", 0, -2, ocelot, "o......o", "Op....pO")
                .extra("leg", 8, 2, ocelot, "o.", "ok", ".o", ".k", ".o", ".k"),
            alt("zombie", "kakaový")
                .colour(ramp(ZOMBIE_BODY, 0x2A1A10, 0x4E3220, 0x744E32, 0x9A6E48))
                .detail(ribs(3, 0x2A1A10, 0.35f, join(body, arms, legs)), paint(chest, 1, 3, cocoa, "cC....", "Cc..yc", "....cy"), keepDark(0.2f, 0x140C06, face))
                .extra("arm", -2, 2, cocoa, "s.", "cC", "cC", "Cc")
                .extra("body", 12, 4, cocoa, ".s", "yc", "yC", "cy")
                .extra("head", -2, 3, cocoa, "s.", "yc", "cy")
                .extra("head", 8, 4, cocoa, "s", "c", "C")
                .extra("head", 2, -2, cocoa, "l..l", "Ll.l")
                .extra("leg", -2, 3, cocoa, "s.", "cC", "Cc"),
            alt("zombie", "omotaný liánami")
                .colour(ramp(ZOMBIE_BODY, 0x2A2616, 0x4E4628, 0x746A3E, 0x9A8E5A))
                .detail(wraps(0x3E5A26, 0.85f, join(head, body, arms, legs)), paint(face, 0, 3, pal('g', 0x4E7B36, 'G', 0x3E692D, 'd', 0x141414), ".gGgggG.", ".ddgGdd."),
                    specks(0x7AA83A, 0.05f, 0.9f, 1841))
                .extra("arm", 0, 12, GREEN, "v...", "l..v", "v..l", "...v")
                .extra("body", 8, 12, GREEN, ".l.v", ".v..", ".l..")
                .extra("head", 8, 2, GREEN, "l", "v", "L")
                .extra("head", 2, -2, GREEN, "l..L", "Ll.l")));
        return copies;
    }

    /**
     * Eighth round: V, W and Y (X stays "none of these"). The seventh round came back as too colourful, too
     * childish and not fitting the place, wanting something more natural. So: a grey dead body, faded clothes,
     * and only what really lies in that place on top of it (snow, ice, a pelt; roots, moss and fungi, leaf litter).
     */
    private static Map<String, List<Design>> eighthRound() {
        var plain = new LinkedHashMap<String, List<Design>>();
        Rect[] head = HEAD.sides(), arms = ZOMBIE_ARM.sides(), legs = ZOMBIE_LEG.sides(), body = BODY.sides();
        Rect face = HEAD.front(), top = HEAD.top();
        Op deadSkin = ramp(ZOMBIE_SKIN, 0x2A3032, 0x4A5254, 0x6A7474, 0x8C9694);
        Op fadedShirt = ramp(ZOMBIE_SHIRT, 0x2A2826, 0x46423C, 0x645E54, 0x827A6E);
        Op fadedTrousers = ramp(ZOMBIE_TROUSERS, 0x201E1C, 0x36322C, 0x4C463E, 0x645C52);
        var icicle = pal('i', 0xC4D2D8, 'I', 0x92A4AC);
        var fur = pal('f', 0x6E665A, 'F', 0x4E483E, 'l', 0x8E867A);
        plain.put("zombie/snowy", List.of(
            alt("zombie", "zavátý")
                .colour(deadSkin, fadedShirt, fadedTrousers)
                .detail(material("snow", 0.95f, Cover.ALL, top), material("snow", 0.92f, Cover.settled(2, 1901), join(head, body, arms)),
                    material("powder_snow", 0.65f, Cover.climbing(5, 1902), legs), material("powder_snow", 0.6f, Cover.climbing(2, 1903), arms),
                    specks(0xE4ECF0, 0.04f, 0.8f, 1904, join(body, arms)), keepDark(0.2f, 0x101414, face))
                .extra("head", 0, -1, SNOW, ".wWwwWw.")
                .extra("arm", 0, -1, SNOW, "wWww")
                .extra("body", 8, -1, SNOW, "wwWw")
                .extra("arm", 1, 12, icicle, "i.I.", "i...")
                .extra("head", 2, 8, icicle, "i..I", "...i"),
            alt("zombie", "v ledové krustě")
                .colour(ramp(ZOMBIE_SKIN, 0x262E32, 0x445056, 0x627076, 0x849296), fadedShirt, fadedTrousers)
                .detail(material("packed_ice", 0.42f, Cover.blobs(0.5f, 2.5f, 1911), join(body, arms, legs)), material("ice", 0.45f, Cover.blobs(0.35f, 2f, 1912), head),
                    material("ice", 0.55f, Cover.ALL, top), specks(0xDCE6EA, 0.06f, 0.8f, 1913), keepDark(0.2f, 0x0E1416, face))
                .extra("arm", -1, -1, FROST, "iI..")
                .extra("body", 9, -1, FROST, ".Ii")
                .extra("leg", 0, 11, icicle, "IiiI.iIi"),
            alt("zombie", "v kožešině")
                .colour(deadSkin, fadedShirt, fadedTrousers)
                .detail(fill(0x6E665A, 0x4E483E, 1921, top, HEAD.back(), HEAD.left(), HEAD.right()), band(0, 2, 0x6E665A, 0x4E483E, 1922, face),
                    paint(face, 0, 2, fur, "f......F", "F......f"), band(0, 4, 0x6E665A, 0x4E483E, 1923, join(body, arms)),
                    patches(0x8E867A, 0.3f, 1.4f, 0.6f, 1924, join(head, body, arms)), paint(BODY.front(), 0, 4, fur, "fF.ff.Ff", ".f..F..f"),
                    material("snow", 0.9f, Cover.ALL, top), material("snow", 0.85f, Cover.settled(1, 1925), join(body, arms)), keepDark(0.2f, 0x101414, face))
                .extra("head", -1, 0, fur, "f", "F", "f", "F", "f")
                .extra("head", 8, 0, fur, "F", "f", "F", "f", "F")
                .extra("arm", -1, -1, fur, "fFlf", "Ffff")
                .extra("body", 8, -1, fur, "flFf", "ffFf")));

        Op rotten = ramp(ZOMBIE_SKIN, 0x1E2018, 0x363A2C, 0x505642, 0x6A705A);
        Op darkShirt = ramp(ZOMBIE_SHIRT, 0x221E16, 0x3A3426, 0x544C38, 0x6E644C);
        Op darkTrousers = ramp(ZOMBIE_TROUSERS, 0x1A1610, 0x2E281E, 0x443C2E, 0x5A5040);
        var root = pal('r', 0x5A4630, 'R', 0x3E3022);
        var bracket = pal('b', 0x8A6A44, 'B', 0x6A4E30, 'c', 0xB8A07A);
        var litter = pal('l', 0x8A5A2A, 'L', 0x6A4220, 'y', 0x9A7A3A);
        plain.put("zombie/jungle", List.of(
            alt("zombie", "prorostlý kořeny")
                .colour(ramp(ZOMBIE_SKIN, 0x1E1A14, 0x3A3226, 0x564A38, 0x72644C), darkShirt, darkTrousers)
                .detail(material("jungle_log", 0.85f, Cover.climbing(9, 1931), legs), material("jungle_log", 0.6f, Cover.blobs(0.3f, 2f, 1932), join(body, arms)),
                    material("rooted_dirt", 0.5f, Cover.climbing(3, 1933), body), keepDark(0.2f, 0x100C08, face))
                .extra("leg", -2, 11, root, "r.R..R.r.R", ".r.R.r..r.")
                .extra("arm", 0, 12, root, "r..R", "R...", "r...")
                .extra("body", 8, 12, root, ".R.r", "..r.")
                .extra("head", 8, 3, root, "r", "R"),
            alt("zombie", "s choroši")
                .colour(rotten, darkShirt, darkTrousers)
                .detail(material("moss_block", 0.75f, Cover.blobs(0.35f, 2.2f, 1941), join(head, body, arms, legs)), specks(0x8A7A5A, 0.04f, 0.8f, 1942),
                    keepDark(0.2f, 0x0E100A, face))
                .extra("body", 8, 3, bracket, "cbb", "BB.")
                .extra("head", 8, 3, bracket, "cb", "B.")
                .extra("arm", -3, 5, bracket, "bbc", ".BB")
                .extra("leg", -2, 4, bracket, "bc", "B."),
            alt("zombie", "pod spadaným listím")
                .colour(ramp(ZOMBIE_SKIN, 0x221C14, 0x3C3224, 0x584A36, 0x74644C), darkShirt, darkTrousers)
                .detail(material("coarse_dirt", 0.8f, Cover.climbing(8, 1951), legs), patches(0x8A5A2A, 0.3f, 1.2f, 0.8f, 1952, join(head, body, arms)),
                    patches(0x6A4220, 0.2f, 1.2f, 0.8f, 1953, join(body, arms, legs)), fill(0x7A5428, 0x5E3E1C, 1954, top), keepDark(0.2f, 0x100C08, face))
                .extra("head", 1, -1, litter, "l.Ly.l")
                .extra("arm", -1, -1, litter, "Ll..")
                .extra("body", 9, -1, litter, ".yL")));
        return plain;
    }

    /**
     * Ninth round: the creeper in snow and in the jungle again. The user does not remember choosing the igloo
     * in snow or anything in the jungle, so those choices were taken back. Natural and muted, like the creeper
     * looks that were chosen elsewhere (sandstone, layered rock, mud, mangrove bark, dripstone): the mob made
     * of what lies around it.
     */
    private static Map<String, List<Design>> ninthRound() {
        var again = new LinkedHashMap<String, List<Design>>();
        Rect[] head = HEAD.sides(), body = CREEPER_BODY.sides(), legs = CREEPER_LEG.sides();
        Rect[] whole = join(head, body, legs);
        Rect face = HEAD.front(), top = HEAD.top(), chest = CREEPER_BODY.front();
        var rime = pal('f', 0xB8CCD4, 'F', 0xDCE8EC);
        again.put("creeper/snowy", List.of(
            alt("creeper", "balvan pod sněhem")
                .colour(ramp(Zone.ALL, 0x16181A, 0x3E4246, 0x62666A, 0x84888C, 0xA6AAAE))
                .detail(material("cobblestone", 0.85f, Cover.ALL, whole), material("snow", 0.95f, Cover.ALL, top),
                    material("snow", 0.92f, Cover.settled(2, 2001), join(head, body)), material("snow", 0.8f, Cover.settled(1, 2002), legs),
                    keepDark(0.3f, 0x0E1012, face))
                .extra("head", 0, -1, SNOW, ".wWwwWw."),
            alt("creeper", "ledová kra")
                .colour(ramp(Zone.ALL, 0x141C22, 0x34444E, 0x56686E, 0x7C8C92, 0xA4B2B6))
                .detail(material("packed_ice", 0.4f, Cover.ALL, whole), material("snow", 0.92f, Cover.ALL, top), material("snow", 0.9f, Cover.settled(1, 2011), join(head, body)),
                    paint(chest, 0, 1, pal('c', 0x2A3840), "..c.....", "..cc....", "...c..c.", "...cc.c.", "....cc..", "....c...", "...cc..."),
                    keepDark(0.3f, 0x0C1216, face))
                .extra("body", 8, 2, FROST, "i", "I"),
            alt("creeper", "omrzlý")
                .colour(ramp(Zone.ALL, 0x0C140E, 0x243426, 0x3E5240, 0x5E705E, 0x86968A))
                .detail(paint(chest, 0, 0, rime, "f.......", ".f....f.", ".Ff..f..", "..f.fF..", "..fFf...", "...f....", "...f..f.", "...ff.F.", "....fff.", ".....f..", ".....f.."),
                    paint(CREEPER_BODY.back(), 0, 1, rime, "....f...", "....fF..", ".f...f..", ".ff..f..", "..Ffff..", "...f...."),
                    specks(0xDCE8EC, 0.05f, 0.85f, 2021, whole), material("snow", 0.92f, Cover.ALL, top), material("snow", 0.85f, Cover.settled(1, 2022), head),
                    keepDark(0.3f, 0x080C08, face))
                .extra("head", 1, -2, rime, ".f..F.", "fFffFf")));
        var moss = pal('l', 0x4E6A2E, 'L', 0x3A5224, 'v', 0x5E7A36);
        again.put("creeper/jungle", List.of(
            alt("creeper", "z mechového kamene")
                .colour(ramp(Zone.ALL, 0x141612, 0x3A3E36, 0x5A5E52, 0x7A7E70, 0x9A9E8E))
                .detail(material("mossy_cobblestone", 0.9f, Cover.ALL, whole), keepDark(0.3f, 0x0C0E0A, face)),
            alt("creeper", "z kmene")
                .colour(ramp(Zone.ALL, 0x1A120A, 0x3E2E1C, 0x5E4A30, 0x7E6646, 0x9C845E))
                .detail(material("jungle_log", 0.9f, Cover.ALL, whole), material("moss_block", 0.8f, Cover.blobs(0.22f, 2.2f, 2031), whole),
                    keepDark(0.3f, 0x0E0A06, face))
                .extra("head", 1, -1, moss, "l.Lv.l")
                .extra("body", 8, 4, moss, "l", "L"),
            alt("creeper", "zarostlý mechem")
                .colour(ramp(Zone.ALL, 0x0E140A, 0x26321C, 0x3E4C2C, 0x5A6A40, 0x7A8A58))
                .detail(material("moss_block", 0.85f, Cover.blobs(0.45f, 2.4f, 2041), whole), material("rooted_dirt", 0.6f, Cover.climbing(2, 2042), legs),
                    keepDark(0.3f, 0x080A06, face))
                .extra("head", 8, 2, moss, "l", "v", "L", "l")
                .extra("head", -1, 3, moss, "v", "l", "L")
                .extra("body", 8, 6, moss, "L", "l", "v")));
        return again;
    }

    /**
     * Tenth round: the creeper in the jungle, next to the one made of a jungle log. Still the mob made of what
     * grows or lies on the jungle floor, muted: bamboo, a termite mound, podzol with ferns.
     */
    private static Map<String, List<Design>> tenthRound() {
        var floor = new LinkedHashMap<String, List<Design>>();
        Rect[] head = HEAD.sides(), body = CREEPER_BODY.sides(), legs = CREEPER_LEG.sides();
        Rect[] whole = join(head, body, legs);
        Rect face = HEAD.front();
        var shoot = pal('l', 0x5E7A36, 'L', 0x4A6228, 'b', 0x8A8A4A);
        var fern = pal('f', 0x3E5A26, 'F', 0x2E4A1C, 'v', 0x4E6A2E);
        floor.put("creeper/jungle", List.of(
            alt("creeper", "z bambusu")
                .colour(ramp(Zone.ALL, 0x1A1C0C, 0x3E4420, 0x606A32, 0x828C48, 0xA2AA66))
                .detail(material("bamboo_block", 0.85f, Cover.ALL, whole), rings(5, 1, 0x2A2E14, 0.5f, body), keepDark(0.3f, 0x0E100A, face))
                .extra("head", 2, -3, shoot, ".l..", "lL.l", ".Ll.")
                .extra("body", 8, 3, shoot, "b", "l"),
            alt("creeper", "termitiště")
                .colour(ramp(Zone.ALL, 0x1E140C, 0x463222, 0x684C34, 0x8A6A4C, 0xA8886A))
                .detail(material("coarse_dirt", 0.85f, Cover.ALL, whole), material("rooted_dirt", 0.7f, Cover.blobs(0.3f, 2f, 2101), whole),
                    specks(0x140E08, 0.06f, 0.95f, 2102, join(body, legs)), keepDark(0.3f, 0x0E0A06, face))
                .extra("head", 1, -2, pal('d', 0x6E5236, 'D', 0x54402A), ".dD...", "dDdDd."),
            alt("creeper", "s kapradím")
                .colour(ramp(Zone.ALL, 0x1A120A, 0x3A2A1A, 0x5A4430, 0x7A6046, 0x987C5E))
                .detail(material("podzol_top", 0.85f, Cover.ALL, whole), material("moss_block", 0.75f, Cover.climbing(3, 2111), legs), keepDark(0.3f, 0x0E0A06, face))
                .extra("head", -1, -3, fern, "f.....F.", ".fv..vf.", "..fFFf..")
                .extra("body", -2, 6, fern, "fv", ".F")
                .extra("body", 8, 8, fern, "vf", "F.")));
        return floor;
    }

    // ---- Mobs ------------------------------------------------------------------------------------------------

    /** A face of the texture drawn flat on the preview doll. Flip mirrors it, for the limb on the other side. */
    record Part(String name, Rect face, int x, int y, boolean flip) {
    }

    record Mob(String base, String baby, String glow, int scale, List<Part> doll) {
    }

    private static final Map<String, Mob> MOBS = mobs();

    private static Map<String, Mob> mobs() {
        var mobs = new LinkedHashMap<String, Mob>();
        mobs.put("creeper", new Mob("creeper/creeper", null, null, 8, List.of(
            new Part("leg", CREEPER_LEG.front(), 0, 20, false), new Part("leg", CREEPER_LEG.front(), 4, 20, true),
            new Part("body", CREEPER_BODY.front(), 0, 8, false), new Part("head", HEAD.front(), 0, 0, false))));
        mobs.put("zombie", new Mob("zombie/zombie", "zombie/zombie_baby", null, 8, List.of(
            new Part("leg", ZOMBIE_LEG.front(), 4, 20, false), new Part("leg", ZOMBIE_LEG.front(), 8, 20, true),
            new Part("body", BODY.front(), 4, 8, false), new Part("arm", ZOMBIE_ARM.front(), 0, 8, false),
            new Part("arm", ZOMBIE_ARM.front(), 12, 8, true), new Part("head", HEAD.front(), 4, 0, false),
            new Part("hat", HAT.front(), 4, 0, false))));
        mobs.put("skeleton", new Mob("skeleton/skeleton", null, null, 8, List.of(
            new Part("leg", BONE_LEG.front(), 5, 20, false), new Part("leg", BONE_LEG.front(), 9, 20, true),
            new Part("body", BODY.front(), 4, 8, false), new Part("arm", BONE_ARM.front(), 2, 8, false),
            new Part("arm", BONE_ARM.front(), 12, 8, true), new Part("head", HEAD.front(), 4, 0, false),
            new Part("hat", HAT.front(), 4, 0, false))));
        // Seen from above, head up.
        var spider = new ArrayList<Part>();
        for (int leg = 0; leg < 4; leg++) {
            spider.add(new Part("leg", SPIDER_LEG.top(), 0, 9 + leg * 3, false));
            spider.add(new Part("leg", SPIDER_LEG.top(), 22, 9 + leg * 3, true));
        }
        spider.add(new Part("head", SPIDER_HEAD.top(), 15, 0, false));
        spider.add(new Part("neck", SPIDER_NECK.top(), 16, 8, false));
        spider.add(new Part("abdomen", SPIDER_ABDOMEN.top(), 14, 14, false));
        mobs.put("spider", new Mob("spider/spider", null, null, 6, spider));
        mobs.put("enderman", new Mob("enderman/enderman", null, "enderman/enderman_eyes", 7, List.of(
            new Part("leg", ENDER_LIMB.front(), 3, 20, false), new Part("leg", ENDER_LIMB.front(), 7, 20, true),
            new Part("body", ENDER_BODY.front(), 2, 8, false), new Part("arm", ENDER_LIMB.front(), 0, 8, false),
            new Part("arm", ENDER_LIMB.front(), 10, 8, true), new Part("head", HEAD.front(), 2, 0, false))));
        return mobs;
    }

    // ---- Entry point -----------------------------------------------------------------------------------------

    /** One drawn look under its letter on the chooser page. */
    record Look(String key, String title, BufferedImage texture, List<Extra> extras, boolean old) {
    }

    /** One mob in one place: the looks already chosen for it and the new ones offered. */
    record Choice(String mob, String name, String place, List<Look> kept, List<Look> offered) {
        List<Look> looks() {
            var all = new ArrayList<>(kept);
            all.addAll(offered);
            return all;
        }

        /** How many more looks are wanted here: two per place, counting the ones already chosen. */
        int need() {
            return offered.isEmpty() ? 0 : Math.max(1, 2 - kept.size());
        }
    }

    public static void main(String[] args) throws IOException {
        try (var jar = new ZipFile(args[0])) {
            if (args[1].equals("palette")) {
                palette(vanilla(jar, args[2]));
                return;
            }
            var output = new File(args[1]);
            var overrides = new File(args[2]);
            boolean choosing = args.length > 3;
            var others = approaches();
            game = jar;
            var more = secondRound();
            var natural = thirdRound();
            var bold = fourthRound();
            var last = fifthRound();
            var sixth = sixthRound();
            var seventh = seventhRound();
            var eighth = eighthRound();
            var ninth = ninthRound();
            var newest = tenthRound();
            var choices = new ArrayList<Choice>();
            for (var design : designs()) {
                var mob = MOBS.get(design.mob);
                var path = TEXTURES + design.mob + "/" + design.name;
                var handDrawn = new File(overrides, path + ".png");
                var image = handDrawn.isFile() ? copy(ImageIO.read(handDrawn)) : write(render(jar, mob.base(), design, true), new File(output, path + ".png"));
                if (mob.baby() != null && !new File(overrides, path + "_baby.png").isFile())
                    write(render(jar, mob.baby(), design, false), new File(output, path + "_baby.png"));
                if (!choosing) continue;
                var key = design.mob + "/" + design.name;
                // By letter: A, then B C, then D E F, then G H I, then J K L, then M N O, then P Q R, then S T U, then V W Y, then the ninth and the tenth round.
                var rounds = new ArrayList<>(List.of(design));
                rounds.addAll(others.getOrDefault(key, List.of()));
                rounds.addAll(more.getOrDefault(key, List.of()));
                rounds.addAll(natural.getOrDefault(key, List.of()));
                rounds.addAll(bold.getOrDefault(key, List.of()));
                rounds.addAll(last.getOrDefault(key, List.of()));
                rounds.addAll(sixth.getOrDefault(key, List.of()));
                rounds.addAll(seventh.getOrDefault(key, List.of()));
                rounds.addAll(eighth.getOrDefault(key, List.of()));
                rounds.addAll(ninth.getOrDefault(key, List.of()));
                rounds.addAll(newest.getOrDefault(key, List.of()));
                var chosen = KEPT.getOrDefault(key, "");
                var kept = new ArrayList<Look>();
                var offered = new ArrayList<Look>();
                for (char letter : chosen.toCharArray()) {
                    var look = rounds.get(index(letter));
                    kept.add(new Look(String.valueOf(letter), look.title, look == design ? image : render(jar, mob.base(), look, true), look.extras, false));
                }
                // Still short of two looks: the newest round first, then the earlier one where it was left undecided.
                if (kept.size() < 2 && newest.containsKey(key) && !SKIPPED.contains(key)) {
                    int fresh = rounds.size() - newest.get(key).size();
                    for (int i = fresh; i < rounds.size(); i++)
                        offered.add(new Look(String.valueOf(letter(i)), rounds.get(i).title, render(jar, mob.base(), rounds.get(i), true), rounds.get(i).extras, false));
                    for (int i = index(ON_OFFER_FROM.getOrDefault(key, 'D')); i < fresh; i++)
                        if (chosen.indexOf(letter(i)) < 0 && REJECTED.getOrDefault(key, "").indexOf(letter(i)) < 0)
                            offered.add(new Look(String.valueOf(letter(i)), rounds.get(i).title, render(jar, mob.base(), rounds.get(i), true), rounds.get(i).extras, true));
                }
                choices.add(new Choice(design.mob, design.name, design.place, kept, offered));
            }
            if (args.length > 3) sheet(jar, choices, new File(args[3]), args.length > 6);
            if (args.length > 5) chooser(jar, choices, new File(args[4]), new File(args[5]));
        }
    }

    private static BufferedImage render(ZipFile jar, String base, Design design, boolean details) throws IOException {
        var original = vanilla(jar, base);
        var image = copy(original);
        for (var op : design.colours) op.apply(original, image);
        if (details) for (var op : design.details) op.apply(original, image);
        return image;
    }

    private static BufferedImage write(BufferedImage image, File target) throws IOException {
        target.getParentFile().mkdirs();
        ImageIO.write(image, "png", target);
        return image;
    }

    private static BufferedImage vanilla(ZipFile jar, String texture) throws IOException {
        var entry = jar.getEntry("assets/minecraft/textures/entity/" + texture + ".png");
        if (entry == null) throw new IOException("No vanilla texture " + texture + " in " + jar.getName());
        try (var in = jar.getInputStream(entry)) {
            return copy(ImageIO.read(in));
        }
    }

    private static void palette(BufferedImage image) {
        var counts = new TreeMap<Integer, Integer>();
        for (int y = 0; y < image.getHeight(); y++)
            for (int x = 0; x < image.getWidth(); x++)
                if (image.getRGB(x, y) >>> 24 != 0) counts.merge(image.getRGB(x, y) & 0xFFFFFF, 1, Integer::sum);
        counts.forEach((rgb, count) -> {
            float[] hsv = hsv(rgb);
            System.out.printf("#%06X  hue %3.0f  sat %.2f  val %.2f  x%d%n", rgb, hsv[0], hsv[1], hsv[2], count);
        });
    }

    // ---- Paper dolls -----------------------------------------------------------------------------------------

    /** Room in texels for a mob's doll plus whatever any of its looks adds around it: left, top, right, bottom. */
    private static int[] room(String name, List<Choice> choices, int pad) {
        var mob = MOBS.get(name);
        int left = 0, top = 0, right = 0, bottom = 0;
        for (var part : mob.doll()) {
            right = Math.max(right, part.x() + part.face().w());
            bottom = Math.max(bottom, part.y() + part.face().h());
        }
        for (var choice : choices) {
            if (!choice.mob().equals(name)) continue;
            for (var look : choice.looks()) {
                for (var extra : look.extras()) {
                    var anchor = anchor(mob, extra.part());
                    left = Math.min(left, anchor.x() + extra.x());
                    top = Math.min(top, anchor.y() + extra.y());
                    for (var row : extra.rows()) right = Math.max(right, anchor.x() + extra.x() + row.length());
                    bottom = Math.max(bottom, anchor.y() + extra.y() + extra.rows().length);
                }
            }
        }
        return new int[] {left - pad, top - pad, right + pad, bottom + pad};
    }

    /** The mob laid out flat like a paper doll, on a transparent background. */
    private static BufferedImage doll(ZipFile jar, Mob mob, Look look, int[] room, int scale) throws IOException {
        var image = new BufferedImage((room[2] - room[0]) * scale, (room[3] - room[1]) * scale, BufferedImage.TYPE_INT_ARGB);
        var glow = mob.glow() == null ? null : vanilla(jar, mob.glow());
        var g = image.createGraphics();
        int left = -room[0] * scale, top = -room[1] * scale;
        for (var part : mob.doll()) {
            face(g, look.texture(), part, left, top, scale);
            if (glow != null) face(g, glow, part, left, top, scale);
        }
        for (var extra : look.extras()) {
            var anchor = anchor(mob, extra.part());
            for (int y = 0; y < extra.rows().length; y++) {
                for (int x = 0; x < extra.rows()[y].length(); x++) {
                    char key = extra.rows()[y].charAt(x);
                    if (key == '.') continue;
                    g.setColor(new Color(extra.palette().get(key)));
                    g.fillRect(left + (anchor.x() + extra.x() + x) * scale, top + (anchor.y() + extra.y() + y) * scale, scale, scale);
                }
            }
        }
        g.dispose();
        return image;
    }

    private static Part anchor(Mob mob, String name) {
        for (var part : mob.doll()) if (part.name().equals(name)) return part;
        throw new IllegalArgumentException("No part " + name);
    }

    private static void face(Graphics2D g, BufferedImage texture, Part part, int left, int top, int scale) {
        var face = part.face();
        for (int y = 0; y < face.h(); y++) {
            for (int x = 0; x < face.w(); x++) {
                int argb = texture.getRGB(face.u() + (part.flip() ? face.w() - 1 - x : x), face.v() + y);
                if (argb >>> 24 == 0) continue;
                g.setColor(new Color(argb, true));
                g.fillRect(left + (part.x() + x) * scale, top + (part.y() + y) * scale, scale, scale);
            }
        }
    }

    // ---- Sheet and chooser page ------------------------------------------------------------------------------

    /** One strip per place: the vanilla mob, its chosen looks and the offered ones. Optionally also one image per mob. */
    private static void sheet(ZipFile jar, List<Choice> choices, File file, boolean perMob) throws IOException {
        int margin = 16, labelHeight = 44, gap = 8;
        var background = new Color(0x7C8A72);
        var strips = new LinkedHashMap<String, List<BufferedImage>>();
        for (var choice : choices) {
            var mob = MOBS.get(choice.mob());
            int[] room = room(choice.mob(), choices, 3);
            int scale = mob.scale(), cellWidth = Math.max(110, (room[2] - room[0]) * scale);
            int cellHeight = (room[3] - room[1]) * scale + labelHeight;
            var cells = new ArrayList<>(List.of(new Look("", choice.place(), vanilla(jar, mob.base()), List.of(), false)));
            cells.addAll(choice.looks());
            var strip = new BufferedImage(margin * 2 + cells.size() * (cellWidth + gap), cellHeight + gap, BufferedImage.TYPE_INT_ARGB);
            var g = strip.createGraphics();
            g.setColor(background);
            g.fillRect(0, 0, strip.getWidth(), strip.getHeight());
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            for (int column = 0; column < cells.size(); column++) {
                var look = cells.get(column);
                int cellLeft = margin + column * (cellWidth + gap);
                g.setColor(new Color(column == 0 ? 0x566350 : column <= choice.kept().size() ? 0x5E7A52 : 0x6C7A62));
                g.fillRect(cellLeft, 0, cellWidth, cellHeight);
                var doll = doll(jar, mob, look, room, scale);
                g.drawImage(doll, cellLeft + (cellWidth - doll.getWidth()) / 2, 0, null);
                g.setColor(Color.WHITE);
                g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 16));
                g.drawString(look.title(), cellLeft + (cellWidth - g.getFontMetrics().stringWidth(look.title())) / 2, cellHeight - 24);
                g.setColor(new Color(0xD4DCCC));
                g.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 13));
                var note = column == 0 ? "vanilla" : look.key() + (column <= choice.kept().size() ? " · vybráno" : look.old() ? " · z minula" : " · nový");
                g.drawString(note, cellLeft + (cellWidth - g.getFontMetrics().stringWidth(note)) / 2, cellHeight - 8);
            }
            g.dispose();
            strips.computeIfAbsent(choice.mob(), key -> new ArrayList<>()).add(strip);
        }
        file.getParentFile().mkdirs();
        var all = new ArrayList<BufferedImage>();
        for (var mob : strips.entrySet()) {
            all.addAll(mob.getValue());
            if (perMob) ImageIO.write(stack(mob.getValue(), margin, background), "png", new File(file.getParentFile(), file.getName().replace(".png", "-" + mob.getKey() + ".png")));
        }
        ImageIO.write(stack(all, margin, background), "png", file);
    }

    private static BufferedImage stack(List<BufferedImage> strips, int margin, Color background) {
        int width = strips.stream().mapToInt(BufferedImage::getWidth).max().orElse(1);
        int height = strips.stream().mapToInt(BufferedImage::getHeight).sum() + margin;
        var sheet = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        var g = sheet.createGraphics();
        g.setColor(background);
        g.fillRect(0, 0, width, height);
        int y = margin;
        for (var strip : strips) {
            g.drawImage(strip, 0, y, null);
            y += strip.getHeight();
        }
        g.dispose();
        return sheet;
    }

    /** Fills the page template with every look, so the choice can be clicked together and sent back as a code. */
    private static void chooser(ZipFile jar, List<Choice> choices, File template, File file) throws IOException {
        var names = Map.of("creeper", "Creeper", "zombie", "Zombie", "skeleton", "Kostlivec", "spider", "Pavouk", "enderman", "Enderman");
        var json = new StringBuilder("[");
        String current = null;
        for (var choice : choices) {
            var mob = MOBS.get(choice.mob());
            int[] room = room(choice.mob(), choices, 1);
            if (!choice.mob().equals(current)) {
                if (current != null) json.append("]},");
                current = choice.mob();
                int width = room[2] - room[0], height = room[3] - room[1];
                json.append("{\"id\":").append(quote(current)).append(",\"name\":").append(quote(names.get(current)))
                    .append(",\"w\":").append(width).append(",\"h\":").append(height)
                    .append(",\"zoom\":").append(Math.clamp(Math.round(190f / height), 3, 6))
                    .append(",\"vanilla\":").append(quote(dataUri(doll(jar, mob, new Look("", "", vanilla(jar, mob.base()), List.of(), false), room, 1))))
                    .append(",\"places\":[");
            } else {
                json.append(',');
            }
            json.append("{\"id\":").append(quote(choice.name())).append(",\"place\":").append(quote(choice.place()))
                .append(",\"need\":").append(choice.need()).append(",\"looks\":[");
            for (int i = 0; i < choice.looks().size(); i++) {
                var look = choice.looks().get(i);
                json.append(i == 0 ? "" : ",").append("{\"key\":").append(quote(look.key())).append(",\"kept\":").append(i < choice.kept().size()).append(",\"old\":").append(look.old())
                    .append(",\"title\":").append(quote(look.title())).append(",\"img\":").append(quote(dataUri(doll(jar, mob, look, room, 1)))).append('}');
            }
            json.append("]}");
        }
        json.append("]}]");
        file.getParentFile().mkdirs();
        Files.writeString(file.toPath(), Files.readString(template.toPath()).replace("/*DATA*/[]", json));
    }

    private static String dataUri(BufferedImage image) throws IOException {
        var bytes = new ByteArrayOutputStream();
        ImageIO.write(image, "png", bytes);
        return "data:image/png;base64," + Base64.getEncoder().encodeToString(bytes.toByteArray());
    }

    private static String quote(String text) {
        return '"' + text.replace("\\", "\\\\").replace("\"", "\\\"") + '"';
    }

    // ---- Pixel helpers ---------------------------------------------------------------------------------------

    private static boolean in(Zone zone, int argb) {
        if (argb >>> 24 == 0) return false;
        float[] hsv = hsv(argb);
        return zone.has(hsv[0], hsv[1], hsv[2]);
    }

    private static float[] hsv(int rgb) {
        float[] hsb = Color.RGBtoHSB(rgb >> 16 & 255, rgb >> 8 & 255, rgb & 255, null);
        hsb[0] *= 360;
        return hsb;
    }

    /** The game's files, for block textures. */
    private static ZipFile game;
    private static final Map<String, BufferedImage> BLOCKS = new HashMap<>();

    private static BufferedImage block(String name) {
        return BLOCKS.computeIfAbsent(name, key -> {
            var entry = game.getEntry("assets/minecraft/textures/block/" + key + ".png");
            if (entry == null) throw new IllegalArgumentException("No vanilla block texture " + key);
            try (var in = game.getInputStream(entry)) {
                return copy(ImageIO.read(in));
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        });
    }

    /** Darkest and lightest shade of a texture, leaving out a few stray pixels at both ends. */
    private static float[] lumaRange(BufferedImage image) {
        var shades = new ArrayList<Float>();
        for (int y = 0; y < image.getHeight(); y++)
            for (int x = 0; x < image.getWidth(); x++)
                if (image.getRGB(x, y) >>> 24 != 0) shades.add(luma(image.getRGB(x, y)));
        shades.sort(null);
        return new float[] {shades.get(shades.size() / 20), shades.get(shades.size() - 1 - shades.size() / 20)};
    }

    private static int scale(int rgb, float factor) {
        int r = Math.min(255, Math.round((rgb >> 16 & 255) * factor)), g = Math.min(255, Math.round((rgb >> 8 & 255) * factor));
        return r << 16 | g << 8 | Math.min(255, Math.round((rgb & 255) * factor));
    }

    private static float luma(int rgb) {
        return (0.299f * (rgb >> 16 & 255) + 0.587f * (rgb >> 8 & 255) + 0.114f * (rgb & 255)) / 255f;
    }

    private static int along(int[] stops, float t) {
        float scaled = Math.clamp(t, 0, 1) * (stops.length - 1);
        int index = Math.min((int) scaled, stops.length - 2);
        return mix(stops[index], stops[index + 1], scaled - index);
    }

    /** Pulls a pixel towards a colour that is itself shaded by how bright the original pixel was. */
    private static int tint(int argb, int colour, float strength, float originalLuma) {
        int shaded = mix(mix(0x000000, colour, 0.7f), mix(colour, 0xFFFFFF, 0.15f), originalLuma);
        return argb & 0xFF000000 | mix(argb & 0xFFFFFF, shaded, strength);
    }

    private static int mix(int from, int to, float t) {
        int r = Math.round((from >> 16 & 255) + ((to >> 16 & 255) - (from >> 16 & 255)) * t);
        int g = Math.round((from >> 8 & 255) + ((to >> 8 & 255) - (from >> 8 & 255)) * t);
        int b = Math.round((from & 255) + ((to & 255) - (from & 255)) * t);
        return r << 16 | g << 8 | b;
    }

    private static float hash(int x, int y, int seed) {
        int h = x * 374761393 + y * 668265263 + seed * 1442695041;
        h = (h ^ h >>> 13) * 1274126177;
        return ((h ^ h >>> 16) & 0xFFFFFF) / (float) 0x1000000;
    }

    /** Smooth value noise in 0..1, so patches come out as small blobs instead of single pixels. */
    private static float noise(float x, float y, int seed) {
        int x0 = (int) Math.floor(x), y0 = (int) Math.floor(y);
        float fx = x - x0, fy = y - y0;
        fx = fx * fx * (3 - 2 * fx);
        fy = fy * fy * (3 - 2 * fy);
        float top = hash(x0, y0, seed) + (hash(x0 + 1, y0, seed) - hash(x0, y0, seed)) * fx;
        float bottom = hash(x0, y0 + 1, seed) + (hash(x0 + 1, y0 + 1, seed) - hash(x0, y0 + 1, seed)) * fx;
        return top + (bottom - top) * fy;
    }

    private static BufferedImage copy(BufferedImage source) {
        var image = new BufferedImage(source.getWidth(), source.getHeight(), BufferedImage.TYPE_INT_ARGB);
        var g = image.createGraphics();
        g.drawImage(source, 0, 0, null);
        g.dispose();
        return image;
    }
}
