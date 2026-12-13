import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.zip.ZipFile;
import javax.imageio.ImageIO;

/**
 * Design round "more shape, every one different" (zombie miner): writes the 3D pieces of five miners for each way
 * of building them, as extras the mod reads ({@code extras/entity/navrh/<way>/<n>.json} and a painted sheet next to
 * it). The pieces are painted with the game's own block textures, taken from the client JAR at build time, so the
 * repository holds no Mojang pixels. The client test {@code NavrhyClientTest} lines the miners up and photographs them.
 *
 * <p>Usage: java art/StrukturaNavrhy.java <minecraft client jar> <miner texture png> <output resources folder>
 */
public final class StrukturaNavrhy {
    static ZipFile jar;
    static BufferedImage skin;

    record Src(BufferedImage img, int sx, int sy, int tx, int ty, boolean vary) {
        Src(BufferedImage img, int sx, int sy, int tx, int ty) {
            this(img, sx, sy, tx, ty, false);
        }
    }

    record Box(int x, int y, int z, int w, int h, int d, Src src, boolean glow, float off) {
    }

    record Item(String id, String hand, float x, float y, float z, float rx, float ry, float rz, float scale) {
    }

    static final class Piece {
        final String bone;
        float px, py, pz, rx, ry, rz;
        String motion = "none";
        final List<Box> boxes = new ArrayList<>();
        final List<Item> items = new ArrayList<>();

        Piece(String bone) {
            this.bone = bone;
        }

        Piece box(int x, int y, int z, int w, int h, int d, Src src) {
            boxes.add(new Box(x, y, z, w, h, d, src, false, 0));
            return this;
        }

        Piece glow(int x, int y, int z, int w, int h, int d, Src src) {
            boxes.add(new Box(x, y, z, w, h, d, src, true, 0));
            return this;
        }

        /** A flat plate (lichen) lying a hair off a surface, so it does not flicker against it. */
        Piece plate(int x, int y, int z, int w, int h, int d, Src src, float off, boolean glow) {
            boxes.add(new Box(x, y, z, w, h, d, src, glow, off));
            return this;
        }

        Piece pivot(float x, float y, float z) {
            px = x;
            py = y;
            pz = z;
            return this;
        }

        Piece turn(float x, float y, float z) {
            rx = x;
            ry = y;
            rz = z;
            return this;
        }

        Piece sway() {
            motion = "sway";
            return this;
        }

        Piece item(String id, float x, float y, float z, float rx, float ry, float rz, float scale) {
            items.add(new Item(id, null, x, y, z, rx, ry, rz, scale));
            return this;
        }

        Piece hand(String id, String hand) {
            items.add(new Item(id, hand, 0, 0, 0, 0, 0, 0, 1));
            return this;
        }
    }

    static BufferedImage tex(String path) throws Exception {
        var entry = jar.getEntry("assets/minecraft/textures/" + path + ".png");
        if (entry == null) throw new IllegalArgumentException("No texture " + path);
        try (var in = jar.getInputStream(entry)) {
            return ImageIO.read(new ByteArrayInputStream(in.readAllBytes()));
        }
    }

    static Src block(String path, int sx, int sy) throws Exception {
        return new Src(tex("block/" + path), sx, sy, sx + 3, sy + 5, true);
    }

    // ---- What the pieces are made of ----
    static Src STONE, COBBLE, DEEP, COBBLED_DEEP, COAL_ORE, IRON_ORE, COPPER_ORE, DEEP_IRON, DEEP_COAL, LICHEN,
        BAG, BAG_DARK, SACK, SPRUCE, OAK_LOG, CHAIN, LANTERN, LANTERN_CAP, TORCH, FLAME, HELMET, RAIL, RAW_IRON, RAW_COPPER, COAL_BLOCK, TUFF;

    static void materials() throws Exception {
        STONE = block("stone", 2, 3);
        COBBLE = block("cobblestone", 1, 1);
        DEEP = block("deepslate", 4, 2);
        COBBLED_DEEP = block("cobbled_deepslate", 3, 4);
        COAL_ORE = block("coal_ore", 3, 3);
        IRON_ORE = block("iron_ore", 3, 3);
        COPPER_ORE = block("copper_ore", 4, 2);
        DEEP_IRON = block("deepslate_iron_ore", 3, 3);
        DEEP_COAL = block("deepslate_coal_ore", 3, 3);
        LICHEN = block("glow_lichen", 0, 0);
        BAG = block("brown_wool", 0, 0);
        BAG_DARK = block("gray_wool", 0, 0);
        SACK = block("black_wool", 0, 0);
        SPRUCE = block("spruce_planks", 0, 0);
        OAK_LOG = block("oak_log", 0, 0);
        var chain = tex("block/iron_chain");
        CHAIN = new Src(chain, 6, 0, 6, 0);
        var lantern = tex("block/lantern");
        LANTERN = new Src(lantern, 1, 3, 1, 10);
        LANTERN_CAP = new Src(lantern, 2, 0, 2, 11);
        var torch = tex("block/torch");
        TORCH = new Src(torch, 7, 8, 7, 8);
        FLAME = new Src(torch, 7, 6, 7, 6);
        // The yellow hard hat already painted on the miner's hat layer.
        HELMET = new Src(skin, 41, 8, 41, 1);
        RAIL = block("rail", 0, 0);
        RAW_IRON = block("raw_iron_block", 5, 5);
        RAW_COPPER = block("raw_copper_block", 5, 5);
        COAL_BLOCK = block("coal_block", 5, 5);
        TUFF = block("tuff", 2, 2);
    }

    // ---- Kit pieces (each fits the vanilla zombie without passing through it) ----
    static Piece brim() {
        return new Piece("head").box(-5, -5, -5, 10, 1, 1, HELMET).box(-5, -5, 4, 10, 1, 1, HELMET)
            .box(-5, -5, -4, 1, 1, 8, HELMET).box(4, -5, -4, 1, 1, 8, HELMET);
    }

    static Piece backpack(boolean torch) {
        var p = new Piece("body").box(-3, 1, 2, 6, 7, 3, BAG).box(-3, 0, 2, 6, 1, 3, SPRUCE).box(-4, 8, 2, 8, 2, 2, BAG_DARK);
        if (torch) p.box(2, -2, 5, 2, 6, 2, TORCH).glow(2, -4, 5, 2, 2, 2, FLAME);
        return p;
    }

    static Piece lantern(boolean right) {
        int s = right ? -1 : 1, x = right ? -8 : 4;
        return new Piece("body").box(x + (right ? 2 : 1), 5, 0, 1, 2, 1, CHAIN).box(x + 1, 7, -1, 2, 1, 2, LANTERN_CAP)
            .glow(x, 8, -2, 4, 5, 4, LANTERN).pivot(x + 2, 5, 0).sway();
    }

    static Piece coalSack(boolean right) {
        int x = right ? -6 : 4;
        return new Piece("body").box(x, 7, -1, 2, 4, 3, SACK).box(x, 6, -1, 2, 1, 2, COAL_ORE);
    }

    static Piece pickOnBack(boolean overPack) {
        return new Piece("body").item("minecraft:iron_pickaxe", 0, 5, overPack ? 5.6f : 2.6f, 0, 0, 45, 0.8f);
    }

    static Piece holds(String item) {
        return new Piece("body").hand(item, "right");
    }

    static Piece kneePad(String leg) {
        return new Piece(leg).box(-2, 4, -3, 4, 3, 1, SPRUCE);
    }

    // ---- Rock and ore growing out of the miner ----
    static Piece rock(String bone, int x, int y, int z, int w, int h, int d, Src src) {
        return new Piece(bone).box(x, y, z, w, h, d, src);
    }

    static List<Piece> kit(int n) {
        return switch (n) {
            case 0 -> List.of(brim(), holds("minecraft:iron_pickaxe"), lantern(false));
            case 1 -> List.of(backpack(true), pickOnBack(true), coalSack(false));
            case 2 -> List.of(brim(), holds("minecraft:iron_shovel"), backpack(false), kneePad("right_leg"));
            case 3 -> List.of(lantern(true), coalSack(false), pickOnBack(false));
            default -> List.of(brim(), holds("minecraft:stone_pickaxe"), backpack(true), lantern(false), kneePad("left_leg"));
        };
    }

    // Raised zombie arms: local +y runs to the hand, local -z is the top of the arm, x the outer side.
    static Piece shoulderRock(boolean right, int w, int h, Src src) {
        int x = right ? -3 : 3 - w;
        return new Piece(right ? "right_arm" : "left_arm").box(x, -2, -2 - h, w, 4, h, src);
    }

    static Piece oreBits(String bone, Src ore, int... xyz) {
        var p = new Piece(bone);
        for (int i = 0; i + 2 < xyz.length; i += 3) p.box(xyz[i], xyz[i + 1], xyz[i + 2], 1, 1, 1, ore);
        return p;
    }

    static List<Piece> overgrown(int n) {
        var out = new ArrayList<Piece>();
        // Stone grows on a miner the longer he stays down: 0 a crust on one shoulder ... 4 half the body in rock.
        // Stepped blocks that change his outline; on raised arms local -z is up.
        out.add(new Piece("right_arm").box(-3, -2, -5, 3, 4, 3, COBBLED_DEEP).box(-2, -1, -7, 2, 2, 2, n % 2 == 0 ? DEEP_COAL : DEEP_IRON));
        if (n >= 1) out.add(new Piece("head").box(4, -4, -3, 3, 4, 5, COBBLED_DEEP).box(7, -3, -2, 1, 2, 3, TUFF));
        if (n >= 2) out.add(new Piece("left_arm").box(0, -2, -6, 3, 4, 4, TUFF).box(1, -1, -8, 2, 2, 2, DEEP_IRON));
        if (n == 2) out.add(new Piece("body").box(-3, 1, 2, 5, 5, 3, COBBLED_DEEP).box(-2, 2, 5, 3, 3, 1, DEEP_COAL));
        if (n >= 3) out.add(new Piece("body").box(-4, 3, 2, 8, 5, 3, DEEP).box(-2, 0, 2, 5, 4, 5, COBBLED_DEEP)
            .box(0, 1, 7, 2, 2, 1, DEEP_IRON).plate(-4, 5, 5, 2, 3, 0, LICHEN, 0.05f, true));
        if (n >= 3) out.add(new Piece("head").plate(7, -4, -3, 0, 4, 5, LICHEN, 0.05f, true));
        if (n >= 4) out.add(new Piece("right_arm").box(-3, 3, 2, 4, 5, 2, COBBLED_DEEP));
        if (n >= 4) out.add(new Piece("left_leg").box(2, 3, -2, 2, 8, 4, DEEP).box(-2, 6, -4, 4, 4, 2, COBBLED_DEEP)
            .box(-1, 7, -5, 2, 2, 1, DEEP_IRON));
        return out;
    }

    static List<Piece> stages(int n) {
        int stage = new int[] {1, 2, 1, 3, 2}[n];
        var out = new ArrayList<Piece>();
        out.add(brim());
        if (stage >= 2) {
            out.add(backpack(n == 1));
            out.add(holds(n == 1 ? "minecraft:iron_pickaxe" : "minecraft:stone_pickaxe"));
            out.add(lantern(false));
        }
        if (stage == 3) {
            // Long lost: the rock has started to take him (B's growth, all but the back, where the bag is).
            for (var piece : overgrown(4))
                if (!piece.bone.equals("body")) out.add(piece);
        }
        return out;
    }

    public static void main(String[] args) throws Exception {
        jar = new ZipFile(args[0]);
        skin = ImageIO.read(new File(args[1]));
        var out = new File(args[2]);
        materials();
        String[] ways = {"a", "b", "c"};
        int written = 0;
        for (var way : ways)
            for (int n = 0; n < 5; n++) {
                var pieces = switch (way) {
                    case "a" -> kit(n);
                    case "b" -> overgrown(n);
                    default -> stages(n);
                };
                write(out, "navrh/" + way + "/" + n, pieces);
                written++;
            }
        write(out, "navrh/ted/0", List.of(new Piece("head").box(-5, -5, -1, 1, 1, 1, HELMET).box(4, -5, -1, 1, 1, 1, HELMET)));
        System.out.println(written + " miners written to " + out);
    }

    /** Lays every box out on a sheet the way a vanilla model's texture is laid out, painted from its material. */
    static void write(File out, String path, List<Piece> pieces) throws Exception {
        int size = 128;
        var sheet = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
        int cx = 0, cy = 0, row = 0;
        var json = new StringBuilder("{\"texture\":[" + size + "," + size + "],\"bones\":{");
        var bones = new java.util.LinkedHashMap<String, List<String>>();
        for (var piece : pieces) {
            var boxes = new ArrayList<String>();
            for (var box : piece.boxes) {
                int w = box.w, h = box.h, d = box.d, uw = 2 * d + 2 * w, uh = d + h;
                if (cx + uw > size) {
                    cx = 0;
                    cy += row;
                    row = 0;
                }
                if (cy + uh > size) throw new IllegalStateException("Sheet too small for " + path);
                paint(sheet, cx, cy, w, h, d, box.src);
                float o = box.off;
                boxes.add(String.format(Locale.ROOT, "{\"box\":[%s,%s,%s,%d,%d,%d],\"uv\":[%d,%d]%s}",
                    num(box.x - (box.w == 0 ? -o : 0)), num(box.y), num(box.z + (box.d == 0 ? o : 0)), w, h, d, cx, cy,
                    box.glow ? ",\"glow\":1" : ""));
                cx += uw;
                row = Math.max(row, uh);
            }
            var items = new ArrayList<String>();
            for (var item : piece.items)
                items.add(item.hand != null
                    ? String.format(Locale.ROOT, "{\"item\":\"%s\",\"hand\":\"%s\"}", item.id, item.hand)
                    : String.format(Locale.ROOT, "{\"item\":\"%s\",\"at\":[%s,%s,%s],\"rotation\":[%s,%s,%s],\"scale\":%s}", item.id,
                        num(item.x), num(item.y), num(item.z), num(item.rx), num(item.ry), num(item.rz), num(item.scale)));
            bones.computeIfAbsent(piece.bone, ignored -> new ArrayList<>()).add(String.format(Locale.ROOT,
                "{\"motion\":\"%s\",\"pivot\":[%s,%s,%s],\"rotation\":[%s,%s,%s],\"boxes\":[%s],\"items\":[%s]}", piece.motion,
                num(piece.px), num(piece.py), num(piece.pz), num(piece.rx), num(piece.ry), num(piece.rz),
                String.join(",", boxes), String.join(",", items)));
        }
        json.append(String.join(",", bones.entrySet().stream().map(e -> "\"" + e.getKey() + "\":[" + String.join(",", e.getValue()) + "]").toList()));
        json.append("}}");
        var jsonFile = new File(out, "assets/meow_variants_test/extras/entity/" + path + ".json");
        var pngFile = new File(out, "assets/meow_variants_test/textures/entity/" + path + "_extras.png");
        jsonFile.getParentFile().mkdirs();
        pngFile.getParentFile().mkdirs();
        Files.writeString(jsonFile.toPath(), json);
        ImageIO.write(sheet, "png", pngFile);
    }

    static String num(float v) {
        return v == Math.round(v) ? Integer.toString(Math.round(v)) : Float.toString(v);
    }

    /** Box UV layout: top and bottom (d tall) above, the four sides (h tall) below, as in vanilla models. */
    static void paint(BufferedImage sheet, int u, int v, int w, int h, int d, Src src) {
        for (int x = 0; x < 2 * w; x++)
            for (int y = 0; y < d; y++)
                sheet.setRGB(u + d + x, v + y, sample(src.img, src.tx + x % Math.max(w, 1), src.ty + y));
        int[] widths = {d, w, d, w};
        int at = u;
        for (int face = 0; face < 4; face++) {
            for (int x = 0; x < widths[face]; x++)
                for (int y = 0; y < h; y++)
                    sheet.setRGB(at + x, v + d + y, sample(src.img, src.sx + x + (src.vary ? face * 5 : 0), src.sy + y));
            at += widths[face];
        }
    }

    static int sample(BufferedImage img, int x, int y) {
        int w = img.getWidth(), h = Math.min(img.getHeight(), w);
        return img.getRGB(Math.floorMod(x, w), Math.floorMod(y, h));
    }
}
