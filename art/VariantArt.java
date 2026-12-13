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
    private static final String EXTRAS = "assets/meow_variants/extras/entity/";
    /** Faces for map mods that draw mobs as icons (JourneyMap). */
    private static final String ICONS = "assets/meow_variants/textures/entity_icon/";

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
    record Extra(String part, int x, int y, Map<Character, Integer> palette, String[] rows, String motion, boolean flat) {
    }

    static final class Design {
        final String mob, name, title, place;
        final List<Op> colours = new ArrayList<>(), details = new ArrayList<>();
        final List<Extra> extras = new ArrayList<>();
        /** Colours of the texture and the extras that glow in the dark. */
        final java.util.Set<Integer> glow = new java.util.HashSet<>();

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
            extras.add(new Extra(part, x, y, palette, rows, "none", false));
            return this;
        }

        /** These colours glow in the dark, on the texture and on the extras. */
        Design glowing(int... colours) {
            for (int colour : colours) glow.add(colour & 0xFFFFFF);
            return this;
        }

        /** The last extra sways a little (plants, cloth, branches). */
        Design sway() {
            return motion("sway");
        }

        /** The last extra pulses (crystals, glowing growths). */
        Design pulse() {
            return motion("pulse");
        }

        /** The last extra lies flat on its part, one pixel thick (a lily pad). */
        Design flat() {
            var last = extras.removeLast();
            extras.add(new Extra(last.part(), last.x(), last.y(), last.palette(), last.rows(), last.motion(), true));
            return this;
        }

        private Design motion(String kind) {
            var last = extras.removeLast();
            extras.add(new Extra(last.part(), last.x(), last.y(), last.palette(), last.rows(), kind, last.flat()));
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

    private static final int[] MESA = {0xB55A2B, 0x8E3B2A, 0xD9C2A0, 0xC88A32, 0xA04F2E, 0x6E4A36, 0xB55A2B, 0xE0A860};
    private static final Map<Character, Integer> ICE = pal('i', 0xBFE6FA, 'I', 0x7FC4EC, 'w', 0xF4FBFF);
    private static final Map<Character, Integer> AMETHYST = pal('a', 0xC89CF4, 'A', 0x8A5CD0, 'd', 0x5E3A9A);
    private static final Map<Character, Integer> VINE = pal('v', 0x3F9A2A, 'l', 0x8CD83E);
    private static final Map<Character, Integer> LEAF = pal('l', 0x5FBE30, 'L', 0x2F7F22, 'b', 0x7A5636, 'B', 0x4A3220);
    private static final Map<Character, Integer> ROCK = pal('k', 0x7A7A86, 'K', 0x4A4A52);
    private static final Map<Character, Integer> SHROOM = pal('m', 0xC89A6E, 'M', 0x8E6040, 'r', 0xC0392B, 'R', 0x962D22, 'w', 0xF4ECE4);

    private static final Map<Character, Integer> GOLD = pal('g', 0xF2D21E, 'G', 0xC8A410);
    private static final Map<Character, Integer> SNOW = pal('w', 0xFFFFFF, 'W', 0xDCE8F0);
    private static final Map<Character, Integer> AURORA = pal('g', 0x3AE08A, 't', 0x2AC8C8, 'v', 0x8A6AE8);
    private static final Map<Character, Integer> SOUL = pal('c', 0x45E6FF, 'C', 0xC8FAFF, 't', 0x1A8AB0);
    private static final Map<Character, Integer> SCULK = pal('c', 0x29DFEB, 'C', 0x9FF8FF, 'd', 0x0E6A78);
    private static final Map<Character, Integer> BLOOM = pal('p', 0xF06FA8, 'P', 0xD9488A, 'y', 0xF6DA4A);
    private static final Map<Character, Integer> FEATHER = pal('r', 0xD0342A, 'R', 0x9A1E1A, 'b', 0x2A7AD0, 'B', 0x1A4E9A, 'y', 0xF2C21E, 'Y', 0xC89C1E);

    static String[] flip(String... rows) {
        var flipped = new String[rows.length];
        for (int i = 0; i < rows.length; i++) flipped[i] = new StringBuilder(rows[i]).reverse().toString();
        return flipped;
    }

    private static final Zone SPIDER_EYES = (h, s, v) -> !SPIDER_BODY.has(h, s, v);
    private static final Map<Character, Integer> DRIPSTONE = pal('d', 0x8A6E58, 'D', 0x6A5242);
    private static final Map<Character, Integer> TWIG = pal('t', 0x7A5A32, 'T', 0x5A3E20);
    private static final Map<Character, Integer> FUNGUS = pal('m', 0x9A7452, 'M', 0x6E5038, 's', 0xD8CDB4);

    private static final Map<Character, Integer> BONE = pal('b', 0xDCD2B8, 'B', 0xB4A88C, 'k', 0x1E1612);
    private static final Map<Character, Integer> CACTUS = pal('c', 0x4E7A3A, 'C', 0x38602C, 's', 0xD8D2A8, 'f', 0xC8788A);
    private static final Map<Character, Integer> GREEN = pal('l', 0x5E8A3A, 'L', 0x3E6A2A, 'v', 0x2E4A1E);
    private static final Map<Character, Integer> REED = pal('r', 0x6E7A40, 'R', 0x4E5A2C, 'c', 0x5A3A22, 'C', 0x3E2614);
    private static final Map<Character, Integer> BRANCH = pal('t', 0x6A5030, 'T', 0x4A3620, 'l', 0x5E8A3A, 'L', 0x3E6A2A);
    private static final Map<Character, Integer> FROST = pal('i', 0xD8ECF6, 'I', 0xA8CCE2);

    private static final Map<Character, Integer> SPRUCE = pal('n', 0x2E4A3A, 'N', 0x1E3428, 't', 0x4A3620, 'w', 0xF4FAFF);

    // ---- The chosen looks ---------------------------------------------------------------------------------

    /** Every look the mod ships, picked on the chooser page by the user: two or three per place. */
    private static List<Design> designs() {
        return List.of(
            creeperDesertPiskovcovy(),
            creeperDesertObriKaktus(),
            creeperBadlandsVrstveny(),
            creeperBadlandsSkalniVez(),
            creeperSnowyRampouchovy(),
            creeperSnowyBalvanPodSnehem(),
            creeperJungleZKmene(),
            creeperJungleZBambusu(),
            creeperSwampBahenni(),
            creeperSwampKuraMangrovu(),
            creeperCaveAmetystovy(),
            creeperCaveKrapnikovy(),
            zombieSnowyLedovec(),
            zombieSnowyZavaty(),
            zombieSnowyVLedoveKruste(),
            zombieJungleOmotanyLianami(),
            zombieJungleSChorosi(),
            zombieSwampBahenni(),
            zombieSwampRakosimZarostly(),
            zombieCaveHornik(),
            zombieCaveKrapnikovy(),
            zombieMummyMumie(),
            zombieMummyFaraon(),
            zombieMummyRozmotana(),
            skeletonDesertZvetraly(),
            skeletonDesertSKaktusem(),
            skeletonBadlandsPsanec(),
            skeletonBadlandsJilovy(),
            skeletonJungleMalovany(),
            skeletonJungleOmsely(),
            skeletonCaveKrystalovy(),
            skeletonCaveSeSviticimLisejnikem(),
            spiderDesertPiskovy(),
            spiderDesertPoustniSklipkan(),
            spiderDesertOblazkovy(),
            spiderSnowyLedovy(),
            spiderSnowyZasnezeny(),
            spiderJungleJedovaty(),
            spiderJungleSipovaZaba(),
            spiderSwampBahenni(),
            spiderSwampLekninovy(),
            spiderCaveAmetystovy(),
            spiderCaveSvitici(),
            endermanWarpedHoubovy(),
            endermanWarpedSVyhonky(),
            endermanNetherWitherovaKostra(),
            endermanNetherObrostlyWartem(),
            endermanSnowySmrkoveVetve(),
            endermanSnowyJinovatka(),
            endermanDesertMumifikovany(),
            endermanDesertStrazceHrobky());
    }

    private static Design creeperDesertPiskovcovy() {
        Rect[] head = HEAD.sides(), body = CREEPER_BODY.sides(), legs = CREEPER_LEG.sides();
        Rect[] whole = join(head, body, legs);
        Rect face = HEAD.front(), chest = CREEPER_BODY.front(), spine = CREEPER_BODY.back();
        int[] sandstone = {0xD8C48C, 0xC2A86A, 0xE8DCAC, 0xB4964E, 0xDCCB96, 0xCDB67E};
        return look("creeper", "desert", "pískovcový")
            .colour(ramp(Zone.ALL, 0x3A2C14, 0x9A8250, 0xCDB67E, 0xE6D8A6, 0xF6EEC8))
            .detail(strata(0, 31, sandstone, head), strata(8, 31, sandstone, body), strata(20, 31, sandstone, legs),
                paint(chest, 0, 2, pal('c', 0x6E5A30), ".....c..", "....cc..", "....c...", "...cc...", "...c....", "...c...."),
                paint(face, 0, 0, pal('c', 0x6E5A30), "c.......", "cc......"),
                rise(0xF0E4B8, 3, 32, legs), specks(0x8A6E3A, 0.05f, 0.6f, 33, whole), keepDark(0.3f, 0x2A1E0C, face));
    }

    private static Design creeperDesertObriKaktus() {
        Rect[] head = HEAD.sides(), body = CREEPER_BODY.sides(), legs = CREEPER_LEG.sides();
        Rect[] whole = join(head, body, legs);
        Rect face = HEAD.front(), chest = CREEPER_BODY.front(), spine = CREEPER_BODY.back();
        var cactus = pal('g', 0x5E9E3E, 'G', 0x2F6B2A, 's', 0xECE8B8);
        return look("creeper", "desert", "obří kaktus")
            .colour(ramp(Zone.ALL, 0x0B2A14, 0x1F5A2A, 0x3E7F34, 0x5E9E3E, 0x86BE5A))
            .detail(ribs(3, 0x143F1E, 0.6f, whole), specks(0xECE8B8, 0.07f, 0.95f, 11, whole), keepDark(0.3f, 0x0A160C, face))
            .extra("body", 8, -3, cactus, ".gGg.", ".gGg.", "sgGg.", ".gGg.", ".gGgs", ".gGg.", "gGGg.", "gGgg.")
            .extra("body", -4, 1, cactus, "gGg.", "gGg.", "gGgs", "gGg.", "gGGg", "ggGg")
            .extra("head", 1, -2, cactus, ".gGGg.", "gGgGGg")
            .extra("head", -1, 1, cactus, "s", ".", ".", ".", "s")
            .extra("head", 8, 3, cactus, "s", ".", ".", "s")
            .extra("head", 2, -4, pal('p', 0xF06FA8, 'P', 0xD9488A, 'y', 0xF6DA4A), ".pP.", "pPyP").sway()
            .extra("body", 9, -5, pal('p', 0xF2D21E, 'P', 0xE89A1E), "pP", "Pp").sway()
            .extra("body", -4, -1, pal('p', 0xE0443C, 'P', 0xB42A2A, 'y', 0xF6DA4A), "pyP", ".P.").sway();
    }

    private static Design creeperBadlandsVrstveny() {
        Rect[] head = HEAD.sides(), body = CREEPER_BODY.sides(), legs = CREEPER_LEG.sides();
        Rect face = HEAD.front();
        int[] mesa = {0xB55A2B, 0x8E3B2A, 0xD9C2A0, 0xC88A32, 0xA04F2E, 0x6E4A36, 0xB55A2B, 0xE0A860};
        return look("creeper", "badlands", "vrstvený")
            .colour(ramp(Zone.ALL, 0x1A0E0A, 0x6E2F1C, 0xB0552C, 0xD58A4A, 0xF0C690))
            .detail(strata(0, 12, mesa, head), strata(8, 12, mesa, body), strata(20, 12, mesa, legs),
                keepDark(0.3f, 0x1A0E0A, face))
            .extra("head", 2, -4, pal('b', 0x7A5A32, 'B', 0x5A3E20), "b.b..", ".bB.b", "..bB.", "..B..");
    }

    private static Design creeperBadlandsSkalniVez() {
        Rect[] head = HEAD.sides(), body = CREEPER_BODY.sides(), legs = CREEPER_LEG.sides();
        Rect face = HEAD.front(), chest = CREEPER_BODY.front(), spine = CREEPER_BODY.back();
        return look("creeper", "badlands", "skalní věž")
            .colour(ramp(Zone.ALL, 0x1A0E0A, 0x6E2F1C, 0xB0552C, 0xD58A4A, 0xF0C690))
            .detail(strata(0, 12, MESA, head), strata(8, 12, MESA, body), strata(20, 12, MESA, legs), keepDark(0.3f, 0x1A0E0A, face))
            .extra("head", 0, -7, pal('o', 0xB55A2B, 'r', 0x8E3B2A, 'w', 0xD9C2A0, 'y', 0xC88A32), "..oooo..", ".rrrrrr.", "..wwww..", "...yy...", "...oo...", "..rrrr..", ".oooooo.")
            .extra("body", 8, 3, pal('g', 0xF2D21E, 'G', 0xC8A410), "g", "G")
            .extra("body", -1, 7, pal('g', 0xF2D21E, 'G', 0xC8A410), "G", "g")
            .extra("body", 8, 9, pal('g', 0xF2D21E), "g");
    }

    private static Design creeperSnowyRampouchovy() {
        Rect[] head = HEAD.sides(), body = CREEPER_BODY.sides(), legs = CREEPER_LEG.sides();
        Rect face = HEAD.front(), chest = CREEPER_BODY.front(), spine = CREEPER_BODY.back();
        return look("creeper", "snowy", "rampouchový")
            .colour(ramp(Zone.ALL, 0x10202C, 0x4F7896, 0x8FB8D2, 0xCFE4F0, 0xF6FBFF))
            .detail(drip(0xFFFFFF, 2, 13, head), specks(0xFFFFFF, 0.05f, 0.8f, 15, body), keepDark(0.3f, 0x0C1620, face))
            .extra("head", -1, -4, ICE, "..i....I..", ".iI.i..Ii.", ".IIiIi.IIw", "iIIiIIiIIi")
            .extra("body", 8, -1, ICE, "i..", "Ii.", "IIi", "Iw.", "i..")
            .extra("body", -3, 3, ICE, "..i", ".iI", "iII", ".wI", "..i");
    }

    private static Design creeperSnowyBalvanPodSnehem() {
        Rect[] head = HEAD.sides(), body = CREEPER_BODY.sides(), legs = CREEPER_LEG.sides();
        Rect[] whole = join(head, body, legs);
        Rect face = HEAD.front(), top = HEAD.top(), chest = CREEPER_BODY.front();
        return look("creeper", "snowy", "balvan pod sněhem")
            .colour(ramp(Zone.ALL, 0x16181A, 0x3E4246, 0x62666A, 0x84888C, 0xA6AAAE))
            .detail(material("cobblestone", 0.85f, Cover.ALL, whole), material("snow", 0.95f, Cover.ALL, top),
                material("snow", 0.92f, Cover.settled(2, 2001), join(head, body)), material("snow", 0.8f, Cover.settled(1, 2002), legs),
                keepDark(0.3f, 0x0E1012, face))
            .extra("head", 0, -1, SNOW, ".wWwwWw.");
    }

    private static Design creeperJungleZKmene() {
        Rect[] head = HEAD.sides(), body = CREEPER_BODY.sides(), legs = CREEPER_LEG.sides();
        Rect[] whole = join(head, body, legs);
        Rect face = HEAD.front(), top = HEAD.top(), chest = CREEPER_BODY.front();
        var moss = pal('l', 0x4E6A2E, 'L', 0x3A5224, 'v', 0x5E7A36);
        return look("creeper", "jungle", "z kmene")
            .colour(ramp(Zone.ALL, 0x1A120A, 0x3E2E1C, 0x5E4A30, 0x7E6646, 0x9C845E))
            .detail(material("jungle_log", 0.9f, Cover.ALL, whole), material("moss_block", 0.8f, Cover.blobs(0.22f, 2.2f, 2031), whole),
                keepDark(0.3f, 0x0E0A06, face))
            .extra("head", 1, -1, moss, "l.Lv.l").sway()
            .extra("body", 8, 4, moss, "l", "L").sway();
    }

    private static Design creeperJungleZBambusu() {
        Rect[] head = HEAD.sides(), body = CREEPER_BODY.sides(), legs = CREEPER_LEG.sides();
        Rect[] whole = join(head, body, legs);
        Rect face = HEAD.front();
        var shoot = pal('l', 0x5E7A36, 'L', 0x4A6228, 'b', 0x8A8A4A);
        return look("creeper", "jungle", "z bambusu")
            .colour(ramp(Zone.ALL, 0x1A1C0C, 0x3E4420, 0x606A32, 0x828C48, 0xA2AA66))
            .detail(material("bamboo_block", 0.85f, Cover.ALL, whole), rings(5, 1, 0x2A2E14, 0.5f, body), keepDark(0.3f, 0x0E100A, face))
            .extra("head", 2, -3, shoot, ".l..", "lL.l", ".Ll.").sway()
            .extra("body", 8, 3, shoot, "b", "l").sway();
    }

    private static Design creeperSwampBahenni() {
        Rect[] head = HEAD.sides(), body = CREEPER_BODY.sides(), legs = CREEPER_LEG.sides();
        Rect face = HEAD.front();
        return look("creeper", "swamp", "bahenní")
            .colour(ramp(Zone.ALL, 0x0C120A, 0x2F3E26, 0x4E6036, 0x7C8A50, 0xB4BA84))
            .detail(rise(0x3A2A1A, 5, 16, body), rise(0x3A2A1A, 7, 17, legs), drip(0x4F8A3A, 1, 18, head),
                patches(0x4F8A3A, 0.14f, 2.4f, 0.6f, 19, body), keepDark(0.3f, 0x0C120A, face))
            .extra("head", 0, -1, pal('P', 0x3A9A3C, 'p', 0x226E2A), ".pPPPPPp")
            .extra("head", 3, -3, pal('w', 0xF6ECF2, 'W', 0xE8A8C8, 'y', 0xF6DA4A), ".w.", "WyW").sway();
    }

    private static Design creeperSwampKuraMangrovu() {
        Rect[] head = HEAD.sides(), body = CREEPER_BODY.sides(), legs = CREEPER_LEG.sides();
        Rect[] whole = join(head, body, legs, new Rect[] {HEAD.top()});
        Rect face = HEAD.front();
        return look("creeper", "swamp", "kůra mangrovu")
            .colour(ramp(Zone.ALL, 0x1A120C, 0x3A2A20, 0x5A4434, 0x76604A, 0x94806A))
            .detail(material("mangrove_log", 0.85f, Cover.ALL, whole), material("mud", 0.9f, Cover.climbing(4, 801), legs),
                material("moss_block", 0.85f, Cover.blobs(0.2f, 2.4f, 802), join(head, body)), keepDark(0.3f, 0x120C08, face));
    }

    private static Design creeperCaveAmetystovy() {
        Rect[] head = HEAD.sides(), body = CREEPER_BODY.sides(), legs = CREEPER_LEG.sides();
        Rect face = HEAD.front(), chest = CREEPER_BODY.front(), spine = CREEPER_BODY.back();
        return look("creeper", "cave", "ametystový")
            .glowing(0xC89CF4, 0x8A5CD0)
            .colour(ramp(Zone.ALL, 0x0C0816, 0x2E2440, 0x4E4068, 0x76659A, 0xA898CC))
            .detail(paint(chest, 0, 2, AMETHYST, "...a....", "...aA...", "..aA....", "..A.....", "..Aa..a.", ".....aA.", ".....A.."), keepDark(0.3f, 0x0C0816, face))
            .extra("head", 0, -4, AMETHYST, "..a..A..", ".aA.aAd.", "aAdaAAda", "AAdAAdAA").pulse()
            .extra("body", 8, 0, AMETHYST, "a..", "Aa.", "AdA", "Ad.").pulse()
            .extra("body", -2, 5, AMETHYST, ".a", "aA", "dA").pulse();
    }

    private static Design creeperCaveKrapnikovy() {
        Rect[] head = HEAD.sides(), body = CREEPER_BODY.sides(), legs = CREEPER_LEG.sides();
        Rect[] whole = join(head, body, legs, new Rect[] {HEAD.top()});
        Rect face = HEAD.front();
        return look("creeper", "cave", "krápníkový")
            .colour(ramp(Zone.ALL, 0x1A120E, 0x4A382C, 0x6E5646, 0x8A6E58, 0xAA8C74))
            .detail(material("dripstone_block", 0.9f, Cover.ALL, whole), keepDark(0.3f, 0x140E0A, face))
            .extra("head", 1, -3, DRIPSTONE, "..d...", ".dD.d.", "dDDdDd")
            .extra("body", 8, 1, DRIPSTONE, "d.", "Dd")
            .extra("body", -2, 4, DRIPSTONE, ".d", "dD");
    }

    private static Design zombieSnowyLedovec() {
        Rect[] head = HEAD.sides(), arms = ZOMBIE_ARM.sides(), legs = ZOMBIE_LEG.sides(), body = BODY.sides();
        Rect face = HEAD.front(), chest = BODY.front(), arm = ZOMBIE_ARM.front();
        return look("zombie", "snowy", "ledovec")
            .colour(ramp(ZOMBIE_SKIN, 0x2A3E4C, 0x5E8296, 0x8FB4C6, 0xC2E0EC), ramp(ZOMBIE_SHIRT, 0x1E3A44, 0x356270, 0x528A98, 0x7AB2C0),
                ramp(ZOMBIE_TROUSERS, 0x22264A, 0x363C6E, 0x4E5690, 0x6C76B0))
            .detail(patches(0xBFE6FA, 0.35f, 2.6f, 0.75f, 51, join(body, arms, legs)), drip(0xFFFFFF, 1, 52, head))
            .extra("head", 0, -3, ICE, ".i...I..", "iI.i.Iw.", "IiIwiIIi")
            .extra("arm", -1, -3, ICE, ".iw.", "iIIi", "IiiI")
            .extra("body", 7, -4, ICE, "...i.", "..iIw", ".iIIi", "iIiiI")
            .extra("arm", -1, 11, ICE, "iIiIi", "i.I.i", "..i..");
    }

    private static Design zombieSnowyZavaty() {
        Rect[] head = HEAD.sides(), arms = ZOMBIE_ARM.sides(), legs = ZOMBIE_LEG.sides(), body = BODY.sides();
        Rect face = HEAD.front(), top = HEAD.top();
        Op deadSkin = ramp(ZOMBIE_SKIN, 0x2A3032, 0x4A5254, 0x6A7474, 0x8C9694);
        Op fadedShirt = ramp(ZOMBIE_SHIRT, 0x2A2826, 0x46423C, 0x645E54, 0x827A6E);
        Op fadedTrousers = ramp(ZOMBIE_TROUSERS, 0x201E1C, 0x36322C, 0x4C463E, 0x645C52);
        var icicle = pal('i', 0xC4D2D8, 'I', 0x92A4AC);
        return look("zombie", "snowy", "zavátý")
            .colour(deadSkin, fadedShirt, fadedTrousers)
            .detail(material("snow", 0.95f, Cover.ALL, top), material("snow", 0.92f, Cover.settled(2, 1901), join(head, body, arms)),
                material("powder_snow", 0.65f, Cover.climbing(5, 1902), legs), material("powder_snow", 0.6f, Cover.climbing(2, 1903), arms),
                specks(0xE4ECF0, 0.04f, 0.8f, 1904, join(body, arms)), keepDark(0.2f, 0x101414, face))
            .extra("head", 0, -1, SNOW, ".wWwwWw.")
            .extra("arm", 0, -1, SNOW, "wWww")
            .extra("body", 8, -1, SNOW, "wwWw")
            .extra("arm", 1, 12, icicle, "i.I.", "i...")
            .extra("head", 2, 8, icicle, "i..I", "...i");
    }

    private static Design zombieSnowyVLedoveKruste() {
        Rect[] head = HEAD.sides(), arms = ZOMBIE_ARM.sides(), legs = ZOMBIE_LEG.sides(), body = BODY.sides();
        Rect face = HEAD.front(), top = HEAD.top();
        Op fadedShirt = ramp(ZOMBIE_SHIRT, 0x2A2826, 0x46423C, 0x645E54, 0x827A6E);
        Op fadedTrousers = ramp(ZOMBIE_TROUSERS, 0x201E1C, 0x36322C, 0x4C463E, 0x645C52);
        var icicle = pal('i', 0xC4D2D8, 'I', 0x92A4AC);
        return look("zombie", "snowy", "v ledové krustě")
            .colour(ramp(ZOMBIE_SKIN, 0x262E32, 0x445056, 0x627076, 0x849296), fadedShirt, fadedTrousers)
            .detail(material("packed_ice", 0.42f, Cover.blobs(0.5f, 2.5f, 1911), join(body, arms, legs)), material("ice", 0.45f, Cover.blobs(0.35f, 2f, 1912), head),
                material("ice", 0.55f, Cover.ALL, top), specks(0xDCE6EA, 0.06f, 0.8f, 1913), keepDark(0.2f, 0x0E1416, face))
            .extra("arm", -1, -1, FROST, "iI..")
            .extra("body", 9, -1, FROST, ".Ii")
            .extra("leg", 0, 11, icicle, "IiiI.iIi");
    }

    private static Design zombieJungleOmotanyLianami() {
        Rect[] head = HEAD.sides(), arms = ZOMBIE_ARM.sides(), legs = ZOMBIE_LEG.sides(), body = BODY.sides();
        Rect face = HEAD.front(), top = HEAD.top(), chest = BODY.front();
        return look("zombie", "jungle", "omotaný liánami")
            .colour(ramp(ZOMBIE_BODY, 0x2A2616, 0x4E4628, 0x746A3E, 0x9A8E5A))
            .detail(wraps(0x3E5A26, 0.85f, join(head, body, arms, legs)), paint(face, 0, 3, pal('g', 0x4E7B36, 'G', 0x3E692D, 'd', 0x141414), ".gGgggG.", ".ddgGdd."),
                specks(0x7AA83A, 0.05f, 0.9f, 1841))
            .extra("arm", 0, 12, GREEN, "v...", "l..v", "v..l", "...v").sway()
            .extra("body", 8, 12, GREEN, ".l.v", ".v..", ".l..").sway()
            .extra("head", 8, 2, GREEN, "l", "v", "L").sway()
            .extra("head", 2, -2, GREEN, "l..L", "Ll.l").sway();
    }

    private static Design zombieJungleSChorosi() {
        Rect[] head = HEAD.sides(), arms = ZOMBIE_ARM.sides(), legs = ZOMBIE_LEG.sides(), body = BODY.sides();
        Rect face = HEAD.front(), top = HEAD.top();
        Op rotten = ramp(ZOMBIE_SKIN, 0x1E2018, 0x363A2C, 0x505642, 0x6A705A);
        Op darkShirt = ramp(ZOMBIE_SHIRT, 0x221E16, 0x3A3426, 0x544C38, 0x6E644C);
        Op darkTrousers = ramp(ZOMBIE_TROUSERS, 0x1A1610, 0x2E281E, 0x443C2E, 0x5A5040);
        var bracket = pal('b', 0x8A6A44, 'B', 0x6A4E30, 'c', 0xB8A07A);
        return look("zombie", "jungle", "s choroši")
            .colour(rotten, darkShirt, darkTrousers)
            .detail(material("moss_block", 0.75f, Cover.blobs(0.35f, 2.2f, 1941), join(head, body, arms, legs)), specks(0x8A7A5A, 0.04f, 0.8f, 1942),
                keepDark(0.2f, 0x0E100A, face))
            .extra("body", 8, 3, bracket, "cbb", "BB.")
            .extra("head", 8, 3, bracket, "cb", "B.")
            .extra("arm", -3, 5, bracket, "bbc", ".BB")
            .extra("leg", -2, 4, bracket, "bc", "B.");
    }

    private static Design zombieSwampBahenni() {
        Rect[] hat = HAT.sides(), arms = ZOMBIE_ARM.sides(), legs = ZOMBIE_LEG.sides(), body = BODY.sides();
        Rect face = HEAD.front(), chest = BODY.front(), arm = ZOMBIE_ARM.front();
        return look("zombie", "swamp", "bahenní")
            .colour(ramp(ZOMBIE_SKIN, 0x1A2A22, 0x345246, 0x52786A, 0x7AA090),
                ramp(ZOMBIE_SHIRT, 0x2A2216, 0x4A3C28, 0x6A5840, 0x8A765A),
                ramp(ZOMBIE_TROUSERS, 0x1A1C10, 0x2E321E, 0x464C2E, 0x5E6640))
            .detail(rise(0x3A2A1A, 9, 51, legs), rise(0x3A2A1A, 3, 52, body), rise(0x3A2A1A, 3, 53, arms),
                drip(0x4F8A3A, 2, 54, HEAD.sides()), fill(0x4F8A3A, 0x3A6E2C, 55, HEAD.top()),
                paint(face, 4, 3, pal('g', 0x4F8A3A, 'G', 0x3A6E2C), ".gG.", "GggG", ".Gg."),
                patches(0x4F8A3A, 0.14f, 2.2f, 0.7f, 56, body))
            .extra("head", 1, -1, pal('P', 0x3A9A3C, 'p', 0x226E2A), "pPPPPp")
            .extra("arm", 0, -3, pal('m', 0xB8865E, 'M', 0x8E6040, 's', 0xE4DAC4), "mMm.", "MmmM", ".ss.");
    }

    private static Design zombieSwampRakosimZarostly() {
        Rect[] head = HEAD.sides(), arms = ZOMBIE_ARM.sides(), legs = ZOMBIE_LEG.sides(), body = BODY.sides();
        Rect face = HEAD.front(), top = HEAD.top(), chest = BODY.front(), arm = ZOMBIE_ARM.front();
        return look("zombie", "swamp", "rákosím zarostlý")
            .colour(ramp(ZOMBIE_SKIN, 0x1E2E22, 0x385040, 0x56765E, 0x78987E), ramp(ZOMBIE_SHIRT, 0x2A2618, 0x443E2A, 0x605840, 0x7E7458),
                ramp(ZOMBIE_TROUSERS, 0x221C14, 0x383022, 0x504634, 0x6A5E48))
            .detail(material("mud", 0.9f, Cover.climbing(6, 1291), legs), specks(0x7A9A4A, 0.1f, 0.8f, 1292, join(body, arms)))
            .extra("arm", 0, -9, REED, ".c..", ".C..", ".C.c", ".r.C", ".r.r", "rR.r", "r.rR", "R.r.", "r.R.").sway()
            .extra("body", 8, -7, REED, "..c.", "..C.", "..r.", "r.r.", "R.rr", "r.R.", "rR.r").sway()
            .extra("head", 2, -3, REED, "r..r", "R.rR", "rRr.").sway();
    }

    private static Design zombieCaveHornik() {
        Rect[] hat = HAT.sides(), arms = ZOMBIE_ARM.sides(), legs = ZOMBIE_LEG.sides(), body = BODY.sides();
        Rect face = HEAD.front(), chest = BODY.front(), arm = ZOMBIE_ARM.front();
        return look("zombie", "cave", "horník")
            .glowing(0xFFF6C0, 0xFFE27A)
            .colour(ramp(ZOMBIE_SKIN, 0x2E362E, 0x5C6A5C, 0x8A9A8A, 0xB6C4B4),
                ramp(ZOMBIE_SHIRT, 0x2A3038, 0x475260, 0x667486, 0x8896A8),
                ramp(ZOMBIE_TROUSERS, 0x1E2026, 0x33363E, 0x4A4E58, 0x646874))
            .detail(patches(0x16161A, 0.16f, 2.2f, 0.6f, 64, join(body, arms, HEAD.sides())),
                fill(0xE2B62A, 0xC89C1E, 61, HAT.top()), band(0, 3, 0xE2B62A, 0xC89C1E, 62, hat),
                band(3, 1, 0xA87E14, 0x8E6A10, 63, hat),
                paint(HAT.front(), 0, 0, pal('L', 0xFFF6C0, 'l', 0xFFE27A, 'k', 0x4A4A4A), "x......x", "..kLLk..", "..klLk.."),
                paint(chest, 0, 0, pal('s', 0x4A3A22, 'b', 0x8E6A10), ".s....s.", ".s....s.", ".s....s.", ".s....s.", ".s....s.", ".s....s.", ".s....s.", ".s....s.", ".s....s.", "ssbssbss"))
            .extra("head", -1, 3, pal('y', 0xA87E14), "y........y");
    }

    private static Design zombieCaveKrapnikovy() {
        Rect[] head = HEAD.sides(), arms = ZOMBIE_ARM.sides(), legs = ZOMBIE_LEG.sides(), body = BODY.sides();
        Rect face = HEAD.front(), top = HEAD.top();
        return look("zombie", "cave", "krápníkový")
            .colour(ramp(ZOMBIE_SKIN, 0x3A3A30, 0x5E5E4E, 0x848470, 0xA8A892), ramp(ZOMBIE_SHIRT, 0x3E2E24, 0x5E4838, 0x7E6450, 0x9C826A),
                ramp(ZOMBIE_TROUSERS, 0x2E2620, 0x483C32, 0x625246, 0x7E6C5E))
            .detail(material("dripstone_block", 0.9f, Cover.settled(3, 971), join(body, arms)), material("dripstone_block", 0.9f, Cover.settled(2, 972), head),
                material("dripstone_block", 0.9f, Cover.ALL, top))
            .extra("arm", 0, -3, DRIPSTONE, ".d..", ".Dd.", "dDDd")
            .extra("body", 8, -2, DRIPSTONE, "..d.", ".dDd")
            .extra("head", 2, -2, DRIPSTONE, "d..d", "Dd.D");
    }

    private static Design zombieMummyMumie() {
        Rect[] hat = HAT.sides(), arms = ZOMBIE_ARM.sides(), legs = ZOMBIE_LEG.sides(), body = BODY.sides();
        Rect face = HEAD.front(), chest = BODY.front(), arm = ZOMBIE_ARM.front();
        return look("zombie", "mummy", "mumie")
            .colour(ramp(ZOMBIE_BODY, 0x5A4E36, 0x8E8060, 0xBCAE8A, 0xE0D6B4))
            .detail(wraps(0x6E6044, 0.75f, join(HEAD.sides(), body, arms, legs)),
                paint(face, 0, 3, pal('g', 0x4E7B36, 'G', 0x3E692D, 'd', 0x141414), ".gGgggG.", ".ddgGdd."),
                specks(0xC8B078, 0.04f, 0.6f, 71, legs))
            .extra("arm", 0, 12, pal('w', 0xE0D6B4, 'W', 0xBCAE8A), "w", "W", "w").sway();
    }

    private static Design zombieMummyFaraon() {
        Rect[] head = HEAD.sides(), hat = HAT.sides(), arms = ZOMBIE_ARM.sides(), legs = ZOMBIE_LEG.sides(), body = BODY.sides();
        Rect face = HEAD.front(), chest = BODY.front();
        Op bandages = ramp(ZOMBIE_BODY, 0x5A4E36, 0x8E8060, 0xBCAE8A, 0xE0D6B4), wrapped = wraps(0x6E6044, 0.75f, join(head, body, arms, legs));
        Op eyes = paint(face, 0, 3, pal('g', 0x4E7B36, 'G', 0x3E692D, 'd', 0x141414), ".gGgggG.", ".ddgGdd.");
        Rect[] nemes = {HAT.left(), HAT.right(), HAT.back()};
        return look("zombie", "mummy", "faraon")
            .colour(bandages)
            .detail(wrapped, eyes, fill(0xE8B82A, 0xC8961A, 461, join(nemes, new Rect[] {HAT.top()})),
                band(1, 1, 0x2A4E9A, 0x223E7A, 462, nemes), band(3, 1, 0x2A4E9A, 0x223E7A, 463, nemes),
                band(5, 1, 0x2A4E9A, 0x223E7A, 464, nemes), band(7, 1, 0x2A4E9A, 0x223E7A, 465, nemes),
                paint(HAT.front(), 0, 0, pal('y', 0xE8B82A, 'b', 0x2A4E9A), "ybyyyyby", "yb....by", "y......y", "b......b", "y......y", "b......b", "y......y", "b......b"),
                band(0, 1, 0xE8B82A, 0xC8961A, 466, body), paint(chest, 0, 1, pal('t', 0x1FA8A0, 'g', 0xE8B82A), "gtgttgtg", ".gtggtg."))
            .extra("head", 3, -2, pal('g', 0xE8B82A, 'r', 0xC0342A), "gg", "rg");
    }

    private static Design zombieMummyRozmotana() {
        Rect[] head = HEAD.sides(), hat = HAT.sides(), arms = ZOMBIE_ARM.sides(), legs = ZOMBIE_LEG.sides(), body = BODY.sides();
        Rect face = HEAD.front(), chest = BODY.front();
        var cloth = pal('w', 0xE0D6B4, 'W', 0xBCAE8A);
        Op bandages = ramp(ZOMBIE_BODY, 0x5A4E36, 0x8E8060, 0xBCAE8A, 0xE0D6B4), wrapped = wraps(0x6E6044, 0.75f, join(head, body, arms, legs));
        Op eyes = paint(face, 0, 3, pal('g', 0x4E7B36, 'G', 0x3E692D, 'd', 0x141414), ".gGgggG.", ".ddgGdd.");
        return look("zombie", "mummy", "rozmotaná")
            .colour(bandages)
            .detail(wrapped, eyes, patches(0x4E7B36, 0.28f, 2.6f, 0.95f, 471, join(arms, legs, body)))
            .extra("arm", -1, 12, cloth, "wW..", ".w..", ".W..", "w...").sway()
            .extra("body", 9, 12, cloth, ".w", ".W", "w.", "w.").sway()
            .extra("head", 8, 5, cloth, "w", "W", "w", "w").sway();
    }

    private static Design skeletonDesertZvetraly() {
        Rect face = HEAD.front(), chest = BODY.front();
        return look("skeleton", "desert", "zvětralý")
            .colour(ramp(Zone.ALL, 0x1E140C, 0x5A442E, 0x8A7050, 0xB09672, 0xCDB894))
            .detail(paint(face, 0, 0, pal('c', 0x3A2A1A), "...c....", "..cc....", "..c....."), paint(face, 6, 0, pal(), "xx", ".x"), paint(chest, 5, 5, pal(), "xx.", "xxx"),
                specks(0x5A442E, 0.08f, 0.6f, 991));
    }

    private static Design skeletonDesertSKaktusem() {
        Rect[] head = HEAD.sides(), arms = BONE_ARM.sides(), legs = BONE_LEG.sides(), body = BODY.sides();
        Rect face = HEAD.front(), chest = BODY.front();
        return look("skeleton", "desert", "s kaktusem")
            .colour(ramp(Zone.ALL, 0x3A3020, 0x8A7A5A, 0xC0B08A, 0xE0D4B0, 0xF4ECD0))
            .detail(paint(chest, 3, 6, CACTUS, "cC", "Cs", "cC", "cC"), material("sand", 0.9f, Cover.climbing(4, 1331), legs))
            .extra("head", 5, -4, CACTUS, ".f.", "cCs", "cC.", "cC.")
            .extra("body", 8, 0, CACTUS, ".cs", ".C.", "cC.");
    }

    private static Design skeletonBadlandsPsanec() {
        Rect[] hat = HAT.sides();
        Rect face = HEAD.front(), ribs = BODY.front();
        return look("skeleton", "badlands", "psanec")
            .colour(ramp(Zone.ALL, 0x2A1810, 0x8A5A40, 0xC49A78, 0xE6CCAE, 0xF8ECDA))
            .detail(fill(0x6B4526, 0x553418, 91, HAT.top()), band(0, 2, 0x6B4526, 0x553418, 92, hat),
                band(2, 1, 0x2A1A10, 0x1E120A, 93, hat), paint(HAT.front(), 0, 0, pal(), "x......x"),
                paint(ribs, 0, 0, pal('R', 0xB8322A, 'r', 0x8A2420), "RRrRRRRR", ".RRRrRR.", "..RrRR..", "...RR..."))
            .extra("head", -2, 3, pal('H', 0x6B4526, 'h', 0x553418), "hHHHHHHHHHHh")
            .extra("head", -2, 2, pal('h', 0x553418), "h..........h");
    }

    private static Design skeletonBadlandsJilovy() {
        Rect[] head = HEAD.sides(), arms = BONE_ARM.sides(), legs = BONE_LEG.sides(), body = BODY.sides();
        Rect face = HEAD.front(), chest = BODY.front();
        return look("skeleton", "badlands", "jílový")
            .colour(ramp(Zone.ALL, 0x2A1810, 0x8A5A40, 0xC49A78, 0xE6CCAE, 0xF8ECDA))
            .detail(strata(0, 121, MESA, head), strata(8, 121, MESA, join(body, arms)), strata(20, 121, MESA, legs), keepDark(0.33f, 0x2A1810, face));
    }

    private static Design skeletonJungleMalovany() {
        Rect[] arms = BONE_ARM.sides(), legs = BONE_LEG.sides();
        Rect face = HEAD.front(), chest = BODY.front(), arm = BONE_ARM.front(), leg = BONE_LEG.front();
        var paintPot = pal('r', 0xD0342A, 't', 0x1FA8A0, 'y', 0xF2C21E);
        return look("skeleton", "jungle", "malovaný")
            .colour(ramp(Zone.ALL, 0x1A1410, 0x6A5A4A, 0xB0A090, 0xDCD0C0, 0xF8F0E4))
            .detail(paint(face, 0, 0, paintPot, "r.tyyt.r", ".r.tt.r.", "..r..r.."), paint(chest, 0, 0, paintPot, "r......r", ".t.yy.t.", "..r..r.."),
                band(2, 1, 0xD0342A, 0x9A1E1A, 551, arms), band(4, 1, 0x1FA8A0, 0x178A84, 552, arms), band(6, 1, 0xF2C21E, 0xC89C1E, 553, arms),
                band(3, 1, 0x1FA8A0, 0x178A84, 554, legs), band(9, 1, 0xD0342A, 0x9A1E1A, 555, legs), keepDark(0.33f, 0x1A1410, face));
    }

    private static Design skeletonJungleOmsely() {
        Rect[] head = HEAD.sides(), arms = BONE_ARM.sides(), legs = BONE_LEG.sides(), body = BODY.sides();
        Rect[] whole = join(head, body, arms, legs, new Rect[] {HEAD.top()});
        Rect face = HEAD.front(), chest = BODY.front();
        return look("skeleton", "jungle", "omšelý")
            .colour(ramp(Zone.ALL, 0x1E2416, 0x5A6648, 0x8E9A76, 0xB8C09C, 0xD8DCC0))
            .detail(material("moss_block", 0.92f, Cover.blobs(0.4f, 2.6f, 1001), whole), material("moss_block", 0.92f, Cover.ALL, HEAD.top()), keepDark(0.33f, 0x10160C, face));
    }

    private static Design skeletonCaveKrystalovy() {
        Rect face = HEAD.front(), ribs = BODY.front();
        var amethyst = pal('a', 0xC89CF4, 'A', 0x8A5CD0, 'd', 0x5E3A9A);
        return look("skeleton", "cave", "krystalový")
            .glowing(0x8A4CE0, 0xC89CF4, 0x8A5CD0)
            .colour(ramp(Zone.ALL, 0x0C0C10, 0x34343C, 0x5A5A66, 0x868694, 0xB6B6C4))
            .detail(specks(0xE8E8F4, 0.04f, 0.8f, 111),
                paint(face, 0, 4, pal('e', 0x8A4CE0, 'E', 0xC89CF4), ".eE..Ee."),
                paint(face, 0, 0, amethyst, "aA......", "A......."),
                paint(ribs, 5, 2, amethyst, ".a", "aA", ".A"))
            .extra("head", 0, -3, amethyst, ".a..", "aA.a", "AdaA").pulse()
            .extra("body", 6, -1, amethyst, ".a.", "aAd").pulse();
    }

    private static Design skeletonCaveSeSviticimLisejnikem() {
        Rect[] head = HEAD.sides(), arms = BONE_ARM.sides(), legs = BONE_LEG.sides(), body = BODY.sides();
        Rect face = HEAD.front(), chest = BODY.front();
        var lichen = pal('g', 0x7AB8A0, 'G', 0xB0E0C8);
        return look("skeleton", "cave", "se svítícím lišejníkem")
            .glowing(0x7AB8A0, 0xB0E0C8, 0xC0F0DC)
            .colour(ramp(Zone.ALL, 0x1A1C1A, 0x4A504A, 0x70786E, 0x949C90, 0xB6BEB2))
            .detail(patches(0x7AB8A0, 0.22f, 2.2f, 0.85f, 1341), specks(0xC0F0DC, 0.05f, 1f, 1342), keepDark(0.33f, 0x0E100E, face))
            .extra("arm", 0, 12, lichen, "g.", "gG", ".g").pulse()
            .extra("head", -1, 2, lichen, "g", "G").pulse()
            .extra("body", 8, 12, lichen, ".g", "Gg", "g.").pulse();
    }

    private static Design spiderDesertPiskovy() {
        Rect[] legs = {SPIDER_LEG.front(), SPIDER_LEG.back(), SPIDER_LEG.top(), new Rect(36, 0, 16, 2)};
        return look("spider", "desert", "pískový")
            .colour(ramp(SPIDER_BODY, 0x4A3A1E, 0xA89060, 0xD2BE8A, 0xEADCB0, 0xF8F0D4))
            .detail(material("sand", 0.8f, Cover.ALL), rings(5, 1, 0xA8946A, 0.5f, legs), keep(SPIDER_EYES));
    }

    private static Design spiderDesertPoustniSklipkan() {
        Rect[] legs = {SPIDER_LEG.front(), SPIDER_LEG.back(), SPIDER_LEG.top(), new Rect(36, 0, 16, 2)};
        Rect back = SPIDER_ABDOMEN.top();
        return look("spider", "desert", "pouštní sklípkan")
            .colour(ramp(SPIDER_BODY, 0x2A1A0E, 0x6A4A2A, 0x94703E, 0xB89460, 0xD8BC8A))
            .detail(patches(0x8A3E1E, 0.4f, 2.4f, 0.6f, 1051, back), specks(0xE6D2A0, 0.1f, 0.6f, 1052, back, SPIDER_HEAD.top()),
                rings(4, 2, 0x2A1A0E, 0.75f, legs), keep(SPIDER_EYES));
    }

    private static Design spiderDesertOblazkovy() {
        return look("spider", "desert", "oblázkový")
            .colour(ramp(SPIDER_BODY, 0x2E2A22, 0x6E6654, 0x9A907A, 0xBEB49C, 0xDCD4BE))
            .detail(material("gravel", 0.85f, Cover.ALL), material("sand", 0.9f, Cover.blobs(0.3f, 2.6f, 1053)), keep(SPIDER_EYES));
    }

    private static Design spiderSnowyLedovy() {
        return look("spider", "snowy", "ledový")
            .colour(ramp(SPIDER_BODY, 0x16222E, 0x5C7890, 0xA2BED0, 0xDCEAF2, 0xFFFFFF))
            .detail(specks(0xFFFFFF, 0.06f, 0.8f, 142))
            .extra("abdomen", -3, -2, ICE, "......i..I......", ".i....iI.Ii...i.", ".Ii..........iI.", "..I..........I..", "................", "iI............Ii", ".i............i.",
                "................", "................", "iIi..........iIi", ".I............I.", "................", "..i..........i..", ".iI..........Ii.", ".I....i..i....I.", "......Ii.iI.....");
    }

    private static Design spiderSnowyZasnezeny() {
        Rect[] legs = {SPIDER_LEG.front(), SPIDER_LEG.back(), SPIDER_LEG.top(), new Rect(36, 0, 16, 2)};
        Rect back = SPIDER_ABDOMEN.top(), head = SPIDER_HEAD.top();
        return look("spider", "snowy", "zasněžený")
            .detail(paint(back, 1, 1, SNOW, ".wwwwww.", "wwWwwwww", "wwwwwWww", "wWwwwwww", "wwwwWwww", "wwwwwwWw", "wWwwwwww", ".wwwWww."),
                paint(head, 2, 1, SNOW, ".ww.", "wwWw", "wWww", ".ww."), specks(0xFFFFFF, 0.12f, 0.95f, 621, legs));
    }

    private static Design spiderJungleJedovaty() {
        Rect[] legs = {SPIDER_LEG.front(), SPIDER_LEG.back(), SPIDER_LEG.top(), new Rect(36, 0, 16, 2)};
        Rect back = SPIDER_ABDOMEN.top(), head = SPIDER_HEAD.top();
        return look("spider", "jungle", "jedovatý")
            .colour(ramp(SPIDER_BODY, 0x050806, 0x121E14, 0x1E3020, 0x304A30, 0x4E6E48))
            .detail(rings(5, 2, 0xF2D21E, 0.95f, legs),
                paint(back, 0, 1, pal('y', 0xF2D21E, 'Y', 0xC8A410, 'r', 0xE0362A), "..yyYyyy..", "...yyYy...", "....yy....", "....rr....", "....rr....", "....yy....", "...yYyy...", "..yyyYyy..", "..........", ".y......y."),
                paint(head, 0, 1, pal('y', 0xF2D21E), "..y..y.."));
    }

    private static Design spiderJungleSipovaZaba() {
        Rect[] legs = {SPIDER_LEG.front(), SPIDER_LEG.back(), SPIDER_LEG.top(), new Rect(36, 0, 16, 2)};
        Rect back = SPIDER_ABDOMEN.top(), head = SPIDER_HEAD.top();
        return look("spider", "jungle", "šípová žába")
            .colour(ramp(SPIDER_BODY, 0x061A4A, 0x0E3A9A, 0x1A62D8, 0x3E92F4, 0x8AC4FF))
            .detail(paint(back, 0, 0, pal('k', 0x0A0A14), ".kk....k..", "k..k..kk..", ".kk.....k.", "....kk....", "k..k..k.kk", ".k..kk..k.", "....k.....", ".kk....kk.", "k..k..k..k", ".kk...kk..", "....kk....", "..k....k.."),
                paint(head, 0, 0, pal('k', 0x0A0A14), ".k....k.", "...kk...", ".k....k."), rings(4, 2, 0x0A0A14, 0.9f, legs));
    }

    private static Design spiderSwampBahenni() {
        Rect back = SPIDER_ABDOMEN.top(), head = SPIDER_HEAD.top();
        return look("spider", "swamp", "bahenní")
            .colour(ramp(SPIDER_BODY, 0x120C08, 0x3A2A1C, 0x5E4630, 0x86684A, 0xB4946E))
            .detail(patches(0x2A1E12, 0.25f, 2.6f, 0.7f, 152), specks(0x7CCB3A, 0.08f, 0.9f, 151, back, head),
                paint(back, 0, 2, pal('w', 0xD8C8A8), ".w........", "ww........", "..........", "......w...", ".......w.."));
    }

    private static Design spiderSwampLekninovy() {
        return look("spider", "swamp", "leknínový")
            .colour(ramp(SPIDER_BODY, 0x0E120A, 0x2E3620, 0x4C5632, 0x747C4C, 0xA6AA7A))
            .extra("abdomen", -1, 0, pal('P', 0x3A9A3C, 'p', 0x226E2A, 'l', 0x5ABE5A), "...pPPPPp...", ".pPPPPPPPPp.", "pPPlPPPPPPPp", "pPPPPPPPPlPp", "pPPPPPPPPPPp", "pPlPPPPPPPPp",
                "pPPPPPPPPPPp", "pPPPPP.PPPPp", ".pPPP..PPPp.", "..pPp..pPp..").flat()
            .extra("abdomen", 3, 2, pal('w', 0xF6ECF2, 'W', 0xE8A8C8, 'y', 0xF6DA4A), ".wW.", "wyyW", "WyyW", ".Ww.").sway();
    }

    private static Design spiderCaveAmetystovy() {
        Rect[] legs = {SPIDER_LEG.front(), SPIDER_LEG.back(), SPIDER_LEG.top(), new Rect(36, 0, 16, 2)};
        return look("spider", "cave", "ametystový")
            .glowing(0xC89CF4, 0x8A5CD0)
            .colour(ramp(SPIDER_BODY, 0x0C0816, 0x2E2440, 0x4E4068, 0x76659A, 0xA898CC))
            .detail(rings(5, 1, 0xC89CF4, 0.9f, legs))
            .extra("abdomen", 1, 1, AMETHYST, "..a...A.", ".aA..aAd", "aAd..AdA", ".A.a..A.", "..aAa...", ".aAdAa..", "..AdA.a.", "...A.aAd", ".....AdA").pulse();
    }

    private static Design spiderCaveSvitici() {
        Rect[] legs = {SPIDER_LEG.front(), SPIDER_LEG.back(), SPIDER_LEG.top(), new Rect(36, 0, 16, 2)};
        Rect back = SPIDER_ABDOMEN.top(), head = SPIDER_HEAD.top();
        return look("spider", "cave", "svítící")
            .glowing(0xB8FFF0, 0x6AF0DC)
            .colour(ramp(SPIDER_BODY, 0x021418, 0x06343A, 0x0E5A60, 0x1A8A8A, 0x3EC8BE))
            .detail(specks(0xB8FFF0, 0.08f, 1f, 651), paint(back, 2, 2, pal('c', 0xB8FFF0, 'C', 0x6AF0DC), "c....C", "......", "..cC..", "..Cc..", "......", "C....c", "......", "..c..."),
                rings(5, 1, 0x6AF0DC, 0.9f, legs));
    }

    private static Design endermanWarpedHoubovy() {
        Rect[] limbs = ENDER_LIMB.sides(), body = ENDER_BODY.sides(), head = HEAD.sides();
        Rect chest = ENDER_BODY.front(), limb = ENDER_LIMB.front();
        var teal = pal('t', 0x1FA898, 'T', 0x45E6CC);
        return look("enderman", "warped", "houbový")
            .glowing(0x45E6CC, 0x1FA898, 0x14B49C)
            .colour(ramp(ENDERMAN_BODY, 0x000404, 0x0E2E2C))
            .detail(paint(chest, 0, 0, teal, "........", ".t......", ".t...t..", ".Tt..t..", "..t.tT..", "..t.t...", "..tTt...", "...t....", "...t..t.", "...tt.T.", "....ttt.", ".....t.."),
                paint(ENDER_BODY.back(), 0, 1, teal, "....t...", "....tT..", ".t...t..", ".tt..t..", "..Tttt..", "...t....", "...t...."),
                paint(limb, 0, 4, teal, "t.", "t.", "T.", ".t", ".t", ".t", "..", "..", "t.", "tT", ".t", ".t", "..", "..", ".T", ".t", "t.", "t."),
                specks(0x45E6CC, 0.03f, 0.85f, 141, join(limbs, head)))
            .extra("head", 4, -3, pal('t', 0x14B49C, 'T', 0x0E8474, 'o', 0xF28A2A, 's', 0xD8E4D8), "tot.", "TtTt", ".s..").pulse()
            .extra("head", 0, -2, pal('t', 0x14B49C, 'T', 0x0E8474), "t.T", "T.t").pulse();
    }

    private static Design endermanWarpedSVyhonky() {
        Rect[] limbs = ENDER_LIMB.sides(), body = ENDER_BODY.sides(), head = HEAD.sides();
        Rect chest = ENDER_BODY.front(), limb = ENDER_LIMB.front();
        var twist = pal('t', 0x14B49C, 'T', 0x0E8474, 'l', 0x45E6CC);
        return look("enderman", "warped", "s výhonky")
            .colour(ramp(ENDERMAN_BODY, 0x000404, 0x0E2E2C))
            .detail(specks(0x45E6CC, 0.03f, 0.85f, 701), paint(limb, 0, 0, twist, "t.", ".t", ".t", "t.", "t.", ".T", ".t", "t.", "T.", ".t", ".t", "t."))
            .extra("arm", -2, -12, twist, ".t..", ".T..", "t...", "t.l.", ".t..", ".T..", "..t.", "..T.", ".t..", "lt..", ".T..", ".t..").sway()
            .extra("body", 8, -10, twist, "..t.", "..T.", ".t..", ".t.l", "..t.", "..T.", ".t..", ".T..", "..tl", "..t.").sway();
    }

    private static Design endermanNetherWitherovaKostra() {
        Rect[] limbs = ENDER_LIMB.sides(), body = ENDER_BODY.sides(), head = HEAD.sides();
        Rect chest = ENDER_BODY.front(), limb = ENDER_LIMB.front(), face = HEAD.front();
        String[] spine = {"bbbbbbbb", "xxxbbxxx", "bbbbbbbb", "xxxbbxxx", "bbbbbbbb", "xxxbbxxx", "bbbbbbbb", "xxxbbxxx", "xbbbbbbx", "xxbbbbxx", "xxxbbxxx"};
        return look("enderman", "nether", "witherová kostra")
            .colour(ramp(ENDERMAN_BODY, 0x101012, 0x3A3A40))
            .detail(paint(chest, 0, 1, pal('b', 0x4A4A52), spine), paint(ENDER_BODY.back(), 0, 1, pal('b', 0x4A4A52), spine),
                paint(face, 1, 6, pal('t', 0x8A8A92, 'k', 0x060608), "tktktk", "ktktkt"), band(14, 2, 0x4A4A52, 0x3A3A40, 1401, limbs),
                specks(0x8A8A92, 0.05f, 0.7f, 1402));
    }

    private static Design endermanNetherObrostlyWartem() {
        Rect[] limbs = ENDER_LIMB.sides(), body = ENDER_BODY.sides(), head = HEAD.sides();
        var wart = pal('r', 0x8A1A1E, 'R', 0x5E0E14, 'p', 0xB8303A);
        return look("enderman", "nether", "obrostlý wartem")
            .colour(ramp(ENDERMAN_BODY, 0x0A0204, 0x241014))
            .detail(patches(0x8A1A1E, 0.22f, 2.2f, 0.9f, 1601, join(body, head)), patches(0x8A1A1E, 0.15f, 2f, 0.9f, 1602, limbs), specks(0xB8303A, 0.04f, 1f, 1603))
            .extra("head", 0, -3, wart, ".rR..pr.", "rRprRrRr", "RrRrrRpR")
            .extra("arm", -2, -2, wart, ".rR.", "rpRr", ".Rr.")
            .extra("body", 8, -2, wart, ".Rr.", "rRpr", ".rR.")
            .extra("arm", -1, 14, wart, "r", "R").extra("body", 10, 20, wart, "R", "r");
    }

    private static Design endermanSnowySmrkoveVetve() {
        Rect[] limbs = ENDER_LIMB.sides(), body = ENDER_BODY.sides(), head = HEAD.sides();
        return look("enderman", "snowy", "smrkové větve")
            .colour(ramp(ENDERMAN_BODY, 0x04060A, 0x161E22))
            .detail(material("snow", 0.95f, Cover.settled(1, 1651), join(head, body)), fill(0xFFFFFF, 0xE4EEF4, 1652, HEAD.top()), specks(0x2E4A3A, 0.05f, 0.8f, 1653))
            .extra("arm", -3, -10, SPRUCE, "..w.", "..n.", ".wN.", ".nNn", "w.t.", "nNt.", ".Nt.", "..tw", "..tn", ".nt.", "..t.").sway()
            .extra("body", 8, -9, SPRUCE, ".w..", ".n..", ".Nw.", "nNn.", ".t.w", ".tNn", ".tN.", "wt..", "nt..", ".t..").sway()
            .extra("head", 2, -3, SPRUCE, ".w..", "nNn.", ".t.n").sway();
    }

    private static Design endermanSnowyJinovatka() {
        Rect[] head = HEAD.sides(), arms = ZOMBIE_ARM.sides(), legs = ZOMBIE_LEG.sides(), body = BODY.sides();
        Rect[] limbs = ENDER_LIMB.sides(), torso = ENDER_BODY.sides();
        Rect front = ENDER_BODY.front(), limb = ENDER_LIMB.front();
        var rime = pal('f', 0xB8DCEC, 'F', 0xE8F6FC);
        return look("enderman", "snowy", "jinovatka")
            .colour(ramp(ENDERMAN_BODY, 0x000408, 0x101C2A))
            .detail(paint(front, 0, 0, rime, "........", ".f......", ".f...f..", ".Ff..f..", "..f.fF..", "..f.f...", "..fFf...", "...f....", "...f..f.", "...ff.F.", "....fff.", ".....f.."),
                paint(ENDER_BODY.back(), 0, 1, rime, "....f...", "....fF..", ".f...f..", ".ff..f..", "..Ffff..", "...f....", "...f...."),
                paint(limb, 0, 4, rime, "f.", "f.", "F.", ".f", ".f", ".f", "..", "..", "f.", "fF", ".f", ".f", "..", "..", ".F", ".f", "f.", "f."),
                specks(0xE8F6FC, 0.03f, 0.9f, 1751, join(limbs, head)))
            .extra("head", 1, -4, rime, "..F...", ".fFf.f", "fFfFfF", ".fFfF.")
            .extra("arm", -1, -2, rime, ".f", "fF");
    }

    private static Design endermanDesertMumifikovany() {
        Rect[] limbs = ENDER_LIMB.sides(), body = ENDER_BODY.sides(), head = HEAD.sides();
        Rect[] whole = join(body, head, limbs, new Rect[] {HEAD.top()});
        Rect chest = ENDER_BODY.front(), limb = ENDER_LIMB.front(), face = HEAD.front();
        var linen = pal('l', 0xD8CCA8, 'L', 0xB0A480);
        return look("enderman", "desert", "mumifikovaný")
            .colour(ramp(ENDERMAN_BODY, 0x8E8060, 0xD8CCA8))
            .detail(wraps(0x5A4E36, 0.8f, whole), paint(chest, 0, 4, pal('k', 0x0A0A0C), "..kkk...", ".kk....."), paint(limb, 0, 9, pal('k', 0x0A0A0C), "kk", ".k"),
                paint(limb, 0, 20, pal('k', 0x0A0A0C), "k.", "kk"), paint(face, 0, 3, pal('k', 0x0A0A0C), "kkkkkkkk"), paint(face, 0, 5, pal('k', 0x0A0A0C), "kkkkkkkk"))
            .extra("arm", -1, 14, linen, "l", "L", "l", "l").sway()
            .extra("body", 10, 22, linen, "l", "l", "L").sway()
            .extra("arm", 0, 30, linen, "l.", "L.", "l.").sway();
    }

    private static Design endermanDesertStrazceHrobky() {
        Rect[] limbs = ENDER_LIMB.sides(), body = ENDER_BODY.sides(), head = HEAD.sides();
        Rect chest = ENDER_BODY.front(), back = ENDER_BODY.back(), face = HEAD.front();
        var nemes = pal('g', 0xB8963A, 'G', 0x8A6E24, 'n', 0x1E2A4A);
        return look("enderman", "desert", "strážce hrobky")
            .colour(ramp(ENDERMAN_BODY, 0x060606, 0x1E1C1A))
            .detail(fill(0xB8963A, 0x8A6E24, 1671, HEAD.top()), paint(face, 0, 0, nemes, "gngngngn", "GgGgGgGg", "gngngngn"),
                band(0, 3, 0xB8963A, 0x8A6E24, 1672, HEAD.left(), HEAD.right(), HEAD.back()),
                paint(chest, 0, 0, nemes, "gGgggGgg", "nGnggnGn", ".gGggGg.", "...gg..."), band(11, 1, 0xB8963A, 0x8A6E24, 1673, body),
                band(8, 1, 0xB8963A, 0x8A6E24, 1674, limbs), band(27, 1, 0xB8963A, 0x8A6E24, 1675, limbs))
            .extra("head", -1, 0, nemes, "g", "n", "g", "n", "g", "n", "g", "G", "g").sway()
            .extra("head", 8, 0, nemes, "g", "n", "g", "n", "g", "n", "g", "G", "g").sway()
            .extra("head", 3, -2, nemes, "gG", "Gg").sway();
    }

    /** The place names shown on the overview page, by mob and place. */
    private static final Map<String, String> PLACES = Map.ofEntries(
        Map.entry("creeper/desert", "poušť"),
        Map.entry("creeper/badlands", "badlands"),
        Map.entry("creeper/snowy", "sníh"),
        Map.entry("creeper/jungle", "džungle"),
        Map.entry("creeper/swamp", "bažina"),
        Map.entry("creeper/cave", "jeskyně"),
        Map.entry("zombie/snowy", "sníh"),
        Map.entry("zombie/jungle", "džungle"),
        Map.entry("zombie/swamp", "bažina"),
        Map.entry("zombie/cave", "jeskyně"),
        Map.entry("zombie/mummy", "pyramida"),
        Map.entry("skeleton/desert", "poušť"),
        Map.entry("skeleton/badlands", "badlands"),
        Map.entry("skeleton/jungle", "džungle"),
        Map.entry("skeleton/cave", "jeskyně"),
        Map.entry("spider/desert", "poušť"),
        Map.entry("spider/snowy", "sníh"),
        Map.entry("spider/jungle", "džungle"),
        Map.entry("spider/swamp", "bažina"),
        Map.entry("spider/cave", "jeskyně"),
        Map.entry("enderman/warped", "warped les"),
        Map.entry("enderman/nether", "nether"),
        Map.entry("enderman/snowy", "sníh"),
        Map.entry("enderman/desert", "poušť"));

    private static Design look(String mob, String place, String title) {
        return new Design(mob, place + "/" + slug(title), title, PLACES.get(mob + "/" + place));
    }

    /** A file name from a look's title: no accents, words joined by underscores. */
    static String slug(String title) {
        var plain = java.text.Normalizer.normalize(title, java.text.Normalizer.Form.NFD).replaceAll("\\p{M}", "");
        return plain.toLowerCase(java.util.Locale.ROOT).replaceAll("[^a-z0-9]+", "_").replaceAll("^_|_$", "");
    }

    // ---- Mobs ------------------------------------------------------------------------------------------------

    /** A face of the texture drawn flat on the preview doll. Flip mirrors it, for the limb on the other side. */
    record Part(String name, Rect face, int x, int y, boolean flip) {
    }

    /**
     * A vanilla model part as the doll shows it, so extras drawn on the doll can be pinned to the part in the
     * game. x y w h is where the part's face lies on the doll; bx by bz is the corner of its box in the part's
     * own space, depth how thick it is. Top means the doll shows the part from above (the spider), so doll rows
     * run from the back of the part to its front.
     */
    record Bone(String model, String part, int x, int y, int w, int h, float bx, float by, float bz, int depth, boolean top) {
        boolean contains(int px, int py) {
            return px >= x && px < x + w && py >= y && py < y + h;
        }

        double distance(int px, int py) {
            int dx = Math.max(Math.max(x - px, px - (x + w - 1)), 0), dy = Math.max(Math.max(y - py, py - (y + h - 1)), 0);
            return Math.hypot(dx, dy);
        }
    }

    record Mob(String base, String baby, String glow, int scale, List<Part> doll, List<Bone> bones) {
    }

    private static final Map<String, Mob> MOBS = mobs();

    private static Map<String, Mob> mobs() {
        var mobs = new LinkedHashMap<String, Mob>();
        mobs.put("creeper", new Mob("creeper/creeper", null, null, 8, List.of(
            new Part("leg", CREEPER_LEG.front(), 0, 20, false), new Part("leg", CREEPER_LEG.front(), 4, 20, true),
            new Part("body", CREEPER_BODY.front(), 0, 8, false), new Part("head", HEAD.front(), 0, 0, false)), List.of(
            new Bone("head", "head", 0, 0, 8, 8, -4, -8, -4, 8, false), new Bone("body", "body", 0, 8, 8, 12, -4, 0, -2, 4, false),
            new Bone("right_front_leg", "leg", 0, 20, 4, 6, -2, 0, -2, 4, false), new Bone("left_front_leg", "leg", 4, 20, 4, 6, -2, 0, -2, 4, false))));
        var humanoid = List.of(
            new Bone("head", "head", 4, 0, 8, 8, -4, -8, -4, 8, false), new Bone("body", "body", 4, 8, 8, 12, -4, 0, -2, 4, false),
            new Bone("right_arm", "arm", 0, 8, 4, 12, -3, -2, -2, 4, false), new Bone("left_arm", "arm", 12, 8, 4, 12, -1, -2, -2, 4, false),
            new Bone("right_leg", "leg", 4, 20, 4, 12, -2, 0, -2, 4, false), new Bone("left_leg", "leg", 8, 20, 4, 12, -2, 0, -2, 4, false));
        mobs.put("zombie", new Mob("zombie/zombie", "zombie/zombie_baby", null, 8, List.of(
            new Part("leg", ZOMBIE_LEG.front(), 4, 20, false), new Part("leg", ZOMBIE_LEG.front(), 8, 20, true),
            new Part("body", BODY.front(), 4, 8, false), new Part("arm", ZOMBIE_ARM.front(), 0, 8, false),
            new Part("arm", ZOMBIE_ARM.front(), 12, 8, true), new Part("head", HEAD.front(), 4, 0, false),
            new Part("hat", HAT.front(), 4, 0, false)), humanoid));
        mobs.put("skeleton", new Mob("skeleton/skeleton", null, null, 8, List.of(
            new Part("leg", BONE_LEG.front(), 5, 20, false), new Part("leg", BONE_LEG.front(), 9, 20, true),
            new Part("body", BODY.front(), 4, 8, false), new Part("arm", BONE_ARM.front(), 2, 8, false),
            new Part("arm", BONE_ARM.front(), 12, 8, true), new Part("head", HEAD.front(), 4, 0, false),
            new Part("hat", HAT.front(), 4, 0, false)), List.of(
            new Bone("head", "head", 4, 0, 8, 8, -4, -8, -4, 8, false), new Bone("body", "body", 4, 8, 8, 12, -4, 0, -2, 4, false),
            new Bone("right_arm", "arm", 2, 8, 2, 12, -1, -2, -1, 2, false), new Bone("left_arm", "arm", 12, 8, 2, 12, -1, -2, -1, 2, false),
            new Bone("right_leg", "leg", 5, 20, 2, 12, -1, 0, -1, 2, false), new Bone("left_leg", "leg", 9, 20, 2, 12, -1, 0, -1, 2, false))));
        // Seen from above, head up.
        var spider = new ArrayList<Part>();
        for (int leg = 0; leg < 4; leg++) {
            spider.add(new Part("leg", SPIDER_LEG.top(), 0, 9 + leg * 3, false));
            spider.add(new Part("leg", SPIDER_LEG.top(), 22, 9 + leg * 3, true));
        }
        spider.add(new Part("head", SPIDER_HEAD.top(), 15, 0, false));
        spider.add(new Part("neck", SPIDER_NECK.top(), 16, 8, false));
        spider.add(new Part("abdomen", SPIDER_ABDOMEN.top(), 14, 14, false));
        mobs.put("spider", new Mob("spider/spider", null, null, 6, spider, List.of(
            new Bone("head", "head", 15, 0, 8, 8, -4, -4, -8, 8, true), new Bone("body0", "neck", 16, 8, 6, 6, -3, -3, -3, 6, true),
            new Bone("body1", "abdomen", 14, 14, 10, 12, -5, -4, -6, 8, true))));
        mobs.put("enderman", new Mob("enderman/enderman", null, "enderman/enderman_eyes", 7, List.of(
            new Part("leg", ENDER_LIMB.front(), 3, 20, false), new Part("leg", ENDER_LIMB.front(), 7, 20, true),
            new Part("body", ENDER_BODY.front(), 2, 8, false), new Part("arm", ENDER_LIMB.front(), 0, 8, false),
            new Part("arm", ENDER_LIMB.front(), 10, 8, true), new Part("head", HEAD.front(), 2, 0, false)), List.of(
            new Bone("head", "head", 2, 0, 8, 8, -4, -8, -4, 8, false), new Bone("body", "body", 2, 8, 8, 12, -4, 0, -2, 4, false),
            new Bone("right_arm", "arm", 0, 8, 2, 30, -1, -2, -1, 2, false), new Bone("left_arm", "arm", 10, 8, 2, 30, -1, -2, -1, 2, false),
            new Bone("right_leg", "leg", 3, 20, 2, 30, -1, 0, -1, 2, false), new Bone("left_leg", "leg", 7, 20, 2, 30, -1, 0, -1, 2, false))));
        return mobs;
    }

    // ---- Extras in the game ----------------------------------------------------------------------------------

    /**
     * The extras of a look as small boxes pinned to vanilla model parts, written next to its texture for the
     * game to draw, in the part's own space and in pixels:
     * {"bones": {"head": [{"motion": "sway", "pivot": [x, y, z], "boxes": [[x, y, z, w, h, d, rgb, glow], ...]}]}}.
     * Each extra is one piece. A pixel lying over a part sits on its face, one pixel deep. A pixel outside every
     * part sticks out of the nearest one as a rounded solid: across its narrow side the piece gets a round
     * cross-section (a three pixel wide cactus arm is about three deep in the middle and two at the edges), and
     * its colours wrap round it, so its sides show the same ribs and stripes as its front instead of one colour
     * stretched backwards. A flat thing lying on top of a part (a lily pad, a cap) becomes a disc. A solid row
     * across a part and past both of its sides (a hat brim) goes all the way round it.
     */
    static String extrasJson(Mob mob, Design design) {
        var pieces = new ArrayList<Object[]>();
        var tops = new java.util.HashMap<String, Float>();
        for (var extra : design.extras) {
            var anchor = anchor(mob, extra.part());
            int left = anchor.x() + extra.x(), top = anchor.y() + extra.y();
            var rows = extra.rows();
            int height = 0;
            for (var row : rows) if (solid(row, true) >= 0) height++;
            var byBone = new LinkedHashMap<Bone, List<float[]>>();
            for (int j = 0; j < rows.length; j++) {
                var row = rows[j];
                int py = top + j;
                Bone plate = null;
                int over = 0, first = solid(row, true), last = solid(row, false);
                if (first >= 0 && row.substring(first, last + 1).chars().noneMatch(c -> c == '.' || c == 'x'))
                    for (var bone : mob.bones())
                        if (!bone.top() && bone.contains(bone.x(), py) && left + first < bone.x() && left + last >= bone.x() + bone.w()) {
                            plate = bone;
                            over = Math.min(bone.x() - left - first, left + last - bone.x() - bone.w() + 1);
                        }
                for (int i = 0; i < row.length(); i++) {
                    char key = row.charAt(i);
                    if (empty(key)) continue;
                    int px = left + i, rgb = extra.palette().get(key);
                    var bone = plate != null ? plate : owner(mob, px, py, extra.part());
                    var list = byBone.computeIfAbsent(bone, ignored -> new ArrayList<>());
                    float x = bone.bx() + px - bone.x();
                    if (plate != null) {
                        list.add(new float[] {x, bone.by() + py - bone.y(), bone.bz() - over, 1, 1, bone.depth() + 2 * over, rgb});
                        continue;
                    }
                    if (bone.top()) {
                        // Seen from above: grows up from the top, as high as it is round, over what lies there already.
                        int[] across = run(rows, i, j, true), along = run(rows, i, j, false), cut = across[0] <= along[0] ? across : along;
                        double r = cut[0] / 2.0, off = (cut == across ? i : j) - cut[1] + 0.5 - r;
                        int layers = extra.flat() ? 1 : (int) Math.max(1, Math.min(4, Math.round(2 * Math.sqrt(Math.max(0, r * r - off * off)))));
                        float z = bone.bz() + bone.h() - 1 - (py - bone.y());
                        var spot = bone.model() + x + "," + z;
                        float base = tops.getOrDefault(spot, bone.by());
                        for (int k = 0; k < layers; k++)
                            list.add(new float[] {x, base - 1 - k, z, 1, 1, 1, k == layers - 1 ? rgb : darker(rgb)});
                        tops.put(spot, base - layers);
                        continue;
                    }
                    if (bone.contains(px, py)) {
                        list.add(new float[] {x, bone.by() + py - bone.y(), bone.bz() - 1, 1, 1, 1, rgb});
                        continue;
                    }
                    // Sticking out: a round cross-section across the narrow side of the piece.
                    int[] across = run(rows, i, j, true), along = run(rows, i, j, false);
                    boolean disc = px >= bone.x() && px < bone.x() + bone.w() && height <= 2 && across[0] >= 3;
                    int[] cut = disc || across[0] <= along[0] ? across : along;
                    int[] colours = new int[cut[0]];
                    for (int k = 0; k < cut[0]; k++) {
                        int ci = cut == across ? cut[1] + k : i, cj = cut == across ? j : cut[1] + k;
                        colours[k] = extra.palette().get(rows[cj].charAt(ci));
                    }
                    double r = cut[0] / 2.0, off = (cut == across ? i : j) - cut[1] + 0.5 - r;
                    float max = disc ? bone.depth() + 2 : Math.min(6, Math.max(2, bone.depth()));
                    float depth = (float) Math.min(max, Math.max(1, 2 * Math.sqrt(Math.max(0, r * r - off * off))));
                    if (cut[0] == 1) depth = 1;
                    int layers = Math.max(1, Math.round(depth));
                    float step = depth / layers, centre = bone.bz() + bone.depth() / 2f;
                    for (int k = 0; k < layers; k++) {
                        float z = centre - depth / 2 + k * step, mid = z + step / 2 - centre;
                        int colour = layers == 1 ? rgb : wrap(colours, off, mid);
                        list.add(new float[] {x, bone.by() + py - bone.y(), z, 1, 1, step, colour});
                    }
                }
            }
            for (var entry : byBone.entrySet())
                pieces.add(new Object[] {entry.getKey(), extra.motion(), merge(entry.getValue())});
        }
        var json = new StringBuilder("{\"bones\":{");
        var byModel = new LinkedHashMap<String, List<Object[]>>();
        for (var piece : pieces) byModel.computeIfAbsent(((Bone) piece[0]).model(), ignored -> new ArrayList<>()).add(piece);
        boolean firstBone = true;
        for (var entry : byModel.entrySet()) {
            json.append(firstBone ? "" : ",").append(quote(entry.getKey())).append(":[");
            firstBone = false;
            boolean firstPiece = true;
            for (var piece : entry.getValue()) {
                var bone = (Bone) piece[0];
                @SuppressWarnings("unchecked") var boxes = (List<float[]>) piece[2];
                var pivot = pivot(bone, boxes);
                json.append(firstPiece ? "" : ",").append("{\"motion\":").append(quote((String) piece[1]))
                    .append(",\"pivot\":[").append(number(pivot[0])).append(',').append(number(pivot[1])).append(',').append(number(pivot[2]))
                    .append("],\"boxes\":[");
                firstPiece = false;
                boolean firstBox = true;
                for (var box : boxes) {
                    json.append(firstBox ? "" : ",").append('[');
                    firstBox = false;
                    for (int k = 0; k < 6; k++) json.append(k == 0 ? "" : ",").append(number(box[k]));
                    int colour = (int) box[6];
                    json.append(',').append(colour).append(',').append(design.glow.contains(colour) ? 1 : 0).append(']');
                }
                json.append("]}");
            }
            json.append(']');
        }
        return json.append("}}").toString();
    }

    private static int darker(int rgb) {
        return (int) ((rgb >> 16 & 255) * 0.8f) << 16 | (int) ((rgb >> 8 & 255) * 0.8f) << 8 | (int) ((rgb & 255) * 0.8f);
    }

    private static boolean empty(char key) {
        return key == '.' || key == 'x';
    }

    /** The solid run through a pixel of the extra, across (along its row) or along (down its column): {length, first index}. */
    private static int[] run(String[] rows, int i, int j, boolean across) {
        int from = across ? i : j, to = from;
        while (from > 0 && !empty(across ? rows[j].charAt(from - 1) : at(rows, i, from - 1))) from--;
        while (!empty(across ? at(rows[j], to + 1) : at(rows, i, to + 1))) to++;
        return new int[] {to - from + 1, from};
    }

    private static char at(String row, int i) {
        return i >= 0 && i < row.length() ? row.charAt(i) : '.';
    }

    private static char at(String[] rows, int i, int j) {
        return j >= 0 && j < rows.length ? at(rows[j], i) : '.';
    }

    /**
     * The colour of one slice of a round piece: the pattern across it wraps round it four times, once on
     * each side, so a stripe in the middle of the front shows in the middle of each side too.
     */
    private static int wrap(int[] colours, double off, double depth) {
        double angle = Math.atan2(off, -depth) + Math.PI / 4;
        double turn = angle / (Math.PI / 2);
        double frac = turn - Math.floor(turn);
        return colours[Math.min(colours.length - 1, (int) (frac * colours.length))];
    }

    /** The point a moving piece turns round: where it is nearest its part. */
    private static float[] pivot(Bone bone, List<float[]> boxes) {
        float x0 = bone.bx(), x1 = bone.bx() + bone.w(), y0 = bone.top() ? bone.by() : bone.by(), y1 = bone.top() ? bone.by() + 8 : bone.by() + bone.h();
        float z0 = bone.bz(), z1 = bone.bz() + (bone.top() ? bone.h() : bone.depth());
        float[] best = null;
        double distance = Double.MAX_VALUE;
        for (var box : boxes) {
            float cx = box[0] + box[3] / 2, cy = box[1] + box[4] / 2, cz = box[2] + box[5] / 2;
            float nx = Math.clamp(cx, x0, x1), ny = Math.clamp(cy, y0, y1), nz = Math.clamp(cz, z0, z1);
            double d = Math.hypot(Math.hypot(cx - nx, cy - ny), cz - nz);
            if (d < distance) {
                distance = d;
                best = new float[] {nx, ny, nz};
            }
        }
        return best == null ? new float[] {0, 0, 0} : best;
    }

    /** Joins neighbouring boxes of one colour along a row into one longer box. */
    private static List<float[]> merge(List<float[]> boxes) {
        var sorted = new ArrayList<>(boxes);
        sorted.sort(java.util.Comparator.<float[]>comparingDouble(b -> b[1]).thenComparingDouble(b -> b[2]).thenComparingDouble(b -> b[4])
            .thenComparingDouble(b -> b[5]).thenComparingDouble(b -> b[6]).thenComparingDouble(b -> b[0]));
        var merged = new ArrayList<float[]>();
        for (var box : sorted) {
            var last = merged.isEmpty() ? null : merged.getLast();
            if (last != null && last[1] == box[1] && last[2] == box[2] && last[4] == box[4] && last[5] == box[5] && last[6] == box[6] && last[0] + last[3] == box[0])
                last[3] += box[3];
            else if (last == null || !java.util.Arrays.equals(last, box))
                merged.add(box.clone());
        }
        return merged;
    }

    private static String number(float value) {
        if (value == Math.rint(value)) return String.valueOf((int) value);
        return String.valueOf(Math.round(value * 1000) / 1000f);
    }

    /**
     * Light from above baked into the adult texture: the top of every part a little lighter, each side
     * fading from light at its top to shade at its bottom, the underside darker.
     */
    private static void lightAndShade(BufferedImage image, List<Box> boxes) {
        for (var box : boxes) {
            shadeRect(image, box.top(), 1.12f, 1.12f);
            shadeRect(image, new Rect(box.u() + box.d() + box.w(), box.v(), box.w(), box.d()), 0.8f, 0.8f);
            for (var side : box.sides()) shadeRect(image, side, 1.1f, 0.84f);
        }
    }

    private static void shadeRect(BufferedImage image, Rect rect, float top, float bottom) {
        for (int y = 0; y < rect.h(); y++) {
            float f = rect.h() <= 1 ? top : top + (bottom - top) * y / (rect.h() - 1);
            for (int x = 0; x < rect.w(); x++) {
                int px = rect.u() + x, py = rect.v() + y;
                if (px >= image.getWidth() || py >= image.getHeight()) continue;
                int argb = image.getRGB(px, py);
                if (argb >>> 24 == 0) continue;
                int r = Math.min(255, Math.round((argb >> 16 & 255) * f)), g = Math.min(255, Math.round((argb >> 8 & 255) * f)), b = Math.min(255, Math.round((argb & 255) * f));
                image.setRGB(px, py, argb & 0xFF000000 | r << 16 | g << 8 | b);
            }
        }
    }

    /** The parts of each mob's texture, for {@link #lightAndShade}. */
    private static final Map<String, List<Box>> SHADED = Map.of(
        "creeper", List.of(HEAD, CREEPER_BODY, CREEPER_LEG),
        "zombie", List.of(HEAD, HAT, BODY, ZOMBIE_ARM, ZOMBIE_LEG),
        "skeleton", List.of(HEAD, HAT, BODY, BONE_ARM, BONE_LEG),
        "spider", List.of(SPIDER_HEAD, SPIDER_NECK, SPIDER_ABDOMEN, SPIDER_LEG),
        "enderman", List.of(HEAD, ENDER_BODY, ENDER_LIMB));

    /** Near one of the glowing colours: details are often laid on half see-through, so they are not exact. */
    private static boolean glows(int argb, java.util.Set<Integer> glow) {
        for (int colour : glow) {
            int dr = (argb >> 16 & 255) - (colour >> 16 & 255), dg = (argb >> 8 & 255) - (colour >> 8 & 255), db = (argb & 255) - (colour & 255);
            if (dr * dr + dg * dg + db * db < 40 * 40) return true;
        }
        return false;
    }

    /** Only the pixels of the texture that glow in the dark, or null when none do. */
    private static BufferedImage glowMask(BufferedImage plain, BufferedImage shaded, java.util.Set<Integer> glow) {
        if (glow.isEmpty()) return null;
        var mask = new BufferedImage(plain.getWidth(), plain.getHeight(), BufferedImage.TYPE_INT_ARGB);
        boolean any = false;
        for (int y = 0; y < plain.getHeight(); y++)
            for (int x = 0; x < plain.getWidth(); x++)
                if (plain.getRGB(x, y) >>> 24 != 0 && glows(plain.getRGB(x, y), glow)) {
                    mask.setRGB(x, y, shaded.getRGB(x, y));
                    any = true;
                }
        return any ? mask : null;
    }

    private static int solid(String row, boolean fromStart) {
        for (int i = 0; i < row.length(); i++) {
            int k = fromStart ? i : row.length() - 1 - i;
            if (row.charAt(k) != '.' && row.charAt(k) != 'x') return k;
        }
        return -1;
    }

    /** The part a doll pixel belongs to: the one under it, else the nearest, preferring the part the extra names. */
    private static Bone owner(Mob mob, int px, int py, String named) {
        Bone best = null;
        double distance = Double.MAX_VALUE;
        for (var bone : mob.bones()) {
            double d = bone.distance(px, py);
            if (d < distance || d == distance && bone.part().equals(named) && !best.part().equals(named)) {
                best = bone;
                distance = d;
            }
        }
        return best;
    }

    /** Plain white, for the extras: the game tints it with each box's colour. */
    private static BufferedImage white() {
        var image = new BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < 16; y++) for (int x = 0; x < 16; x++) image.setRGB(x, y, 0xFFFFFFFF);
        return image;
    }

    // ---- Entry point -----------------------------------------------------------------------------------------

    /** One drawn look on the overview page. */
    record Look(String key, String title, BufferedImage texture, List<Extra> extras, boolean old) {
    }

    /** One mob in one place and its looks. */
    record Choice(String mob, String name, String place, List<Look> kept, List<Look> offered) {
        List<Look> looks() {
            var all = new ArrayList<>(kept);
            all.addAll(offered);
            return all;
        }

        /** How many more looks are wanted here: none while nothing new is offered. */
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
            game = jar;
            write(white(), new File(output, TEXTURES + "extras_white.png"));
            var places = new LinkedHashMap<String, Choice>();
            for (var design : designs()) {
                var mob = MOBS.get(design.mob);
                var path = TEXTURES + design.mob + "/" + design.name;
                var handDrawn = new File(overrides, path + ".png");
                BufferedImage image;
                if (handDrawn.isFile()) image = copy(ImageIO.read(handDrawn));
                else {
                    var plain = render(jar, mob.base(), design, true);
                    image = copy(plain);
                    lightAndShade(image, SHADED.get(design.mob));
                    write(image, new File(output, path + ".png"));
                    var glow = glowMask(plain, image, design.glow);
                    if (glow != null) write(glow, new File(output, path + "_glow.png"));
                }
                write(face(image, design.mob), new File(output, ICONS + design.mob + "/" + design.name + ".png"));
                if (mob.baby() != null && !new File(overrides, path + "_baby.png").isFile())
                    write(render(jar, mob.baby(), design, false), new File(output, path + "_baby.png"));
                if (!design.extras.isEmpty()) {
                    var file = new File(output, EXTRAS + design.mob + "/" + design.name + ".json");
                    file.getParentFile().mkdirs();
                    Files.writeString(file.toPath(), extrasJson(mob, design));
                }
                var place = design.name.substring(0, design.name.indexOf('/'));
                var choice = places.computeIfAbsent(design.mob + "/" + place, ignored -> new Choice(design.mob, place, design.place, new ArrayList<>(), List.of()));
                choice.kept().add(new Look(String.valueOf(choice.kept().size() + 1), design.title, image, design.extras, false));
            }
            var choices = new ArrayList<>(places.values());
            if (args.length > 3) sheet(jar, choices, new File(args[3]), args.length > 6);
            if (args.length > 5) chooser(jar, choices, new File(args[4]), new File(args[5]));
        }
    }

    /** Map icon (JourneyMap): the front of the head, twice as large, like the map's own mob icons. */
    private static BufferedImage face(BufferedImage texture, String mob) {
        int u = mob.equals("spider") ? 40 : 8, v = mob.equals("spider") ? 12 : 8;
        var icon = new BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB);
        for (int x = 0; x < 16; x++)
            for (int y = 0; y < 16; y++) icon.setRGB(x, y, texture.getRGB(u + x / 2, v + y / 2));
        return icon;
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
                var note = column == 0 ? "vanilla" : look.old() ? "z minula" : column > choice.kept().size() ? "nový" : "";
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
