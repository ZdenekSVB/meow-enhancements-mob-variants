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
 * Kits: looks whose mobs are not all alike. Each mob of the look wears one of several kits (picked by its UUID, the
 * same on every client), a set of 3D pieces and real items on the vanilla body (choice STAVBA A, 2026-12-13). Written
 * as {@code extras/entity/<look>/kit_<n>.json} with a sheet {@code textures/entity/<look>/kit_<n>_extras.png} painted
 * with the game's own block textures taken from the client JAR at build time, so the repository holds no Mojang
 * pixels. A kit replaces the look's own extras. The same tool writes the pieces of the looks for other mods' mobs
 * (Friends and Foes), which keep their own skin.
 *
 * <p>Usage: java art/VariantKits.java <minecraft client jar> <generated variant art folder> <output resources folder>
 */
public final class VariantKits {
    static ZipFile jar;
    static BufferedImage skin;

    record Src(BufferedImage img, int sx, int sy, int tx, int ty, boolean vary) {
        Src(BufferedImage img, int sx, int sy, int tx, int ty) {
            this(img, sx, sy, tx, ty, false);
        }
    }

    record Box(float x, float y, float z, int w, int h, int d, Src src, boolean glow, float off) {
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

        Piece box(float x, float y, float z, int w, int h, int d, Src src) {
            boxes.add(new Box(x, y, z, w, h, d, src, false, 0));
            return this;
        }

        Piece glow(float x, float y, float z, int w, int h, int d, Src src) {
            boxes.add(new Box(x, y, z, w, h, d, src, true, 0));
            return this;
        }

        /** A flat plate (lichen) lying a hair off a surface, so it does not flicker against it. */
        Piece plate(float x, float y, float z, int w, int h, int d, Src src, float off, boolean glow) {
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
    static Src COAL_ORE, BAG, BAG_DARK, SACK, SPRUCE, CHAIN, LANTERN, LANTERN_CAP, TORCH, FLAME, HELMET, SAND, MUD, MOSS, SNOW, COBBLE, KELP, RAW_GOLD;

    static void materials() throws Exception {
        COAL_ORE = block("coal_ore", 3, 3);
        BAG = block("brown_wool", 0, 0);
        BAG_DARK = block("gray_wool", 0, 0);
        SACK = block("black_wool", 0, 0);
        SPRUCE = block("spruce_planks", 0, 0);
        var chain = tex("block/iron_chain");
        CHAIN = new Src(chain, 6, 0, 6, 0);
        var lantern = tex("block/lantern");
        LANTERN = new Src(lantern, 1, 3, 1, 10);
        LANTERN_CAP = new Src(lantern, 2, 0, 2, 11);
        var torch = tex("block/torch");
        TORCH = new Src(torch, 7, 8, 7, 8);
        FLAME = new Src(torch, 7, 6, 7, 6);
        SAND = block("sand", 0, 0);
        MUD = block("mud", 0, 0);
        MOSS = block("moss_block", 0, 0);
        SNOW = block("snow", 0, 0);
        COBBLE = block("cobblestone", 0, 0);
        KELP = new Src(tex("block/kelp_plant"), 6, 0, 6, 0);
        RAW_GOLD = block("raw_gold_block", 0, 0);
        // The yellow hard hat already painted on the miner's hat layer.
        HELMET = new Src(skin, 41, 8, 41, 1);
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

    static List<Piece> kit(int n) {
        return switch (n) {
            case 0 -> List.of(brim(), holds("minecraft:iron_pickaxe"), lantern(false));
            case 1 -> List.of(backpack(true), pickOnBack(true), coalSack(false));
            case 2 -> List.of(brim(), holds("minecraft:iron_shovel"), backpack(false), kneePad("right_leg"));
            case 3 -> List.of(lantern(true), coalSack(false), pickOnBack(false));
            default -> List.of(brim(), holds("minecraft:stone_pickaxe"), backpack(true), lantern(false), kneePad("left_leg"));
        };
    }

    // ---- Looks for mobs of other mods (choice FAF A, 2026-12-13): their skin stays, these pieces are the look ----
    static final String CRAB = "main/body", PENGUIN = "main/body", PENGUIN_HEAD = "main/body/head";

    /** Friends and Foes: crab, penguin and rascal, one look for each of their two places. Bones are theirs. */
    static void friendsAndFoes(File out) throws Exception {
        // Sand heaped on the shell, a sea pickle riding on it.
        write(out, "crab/beach/pisecny", List.of(new Piece(CRAB).box(-5, -7, -3, 8, 1, 6, SAND).box(-3, -8, -2, 5, 1, 4, SAND)
            .box(-1, -9, -1, 2, 1, 2, SAND).item("minecraft:sea_pickle", 3, -8.5f, 1, 0, 0, 0, 0.55f)));
        // Mud on the shell with a mangrove propagule stuck in it, moss on the big claw.
        write(out, "crab/mangrove/bahenni", List.of(new Piece(CRAB).box(-6, -7, -4, 10, 1, 7, MUD).box(-4, -8, -3, 6, 1, 4, MUD)
                .item("minecraft:mangrove_propagule", 0, -11, 0, 0, 0.6f, 0, 0.6f),
            new Piece("main/body/rightClaw").box(-2, -2.5f, -4, 6, 1, 4, MOSS)));
        // Snow on the back and the wings, a cod in the bill.
        write(out, "penguin/snowy_beach/zasnezeny", List.of(new Piece(PENGUIN_HEAD).item("minecraft:cod", 0, -1.5f, -5.6f, 0, 0, 0, 0.32f),
            new Piece(PENGUIN).box(-5, -13, 0, 3, 1, 4, SNOW).box(2, -13, 1, 3, 1, 3, SNOW).box(-3, -11, 4, 6, 2, 1, SNOW),
            new Piece("main/body/leftWing").box(0, -2, -2, 1, 1, 6, SNOW), new Piece("main/body/rightWing").box(-1, -2, -2, 1, 1, 6, SNOW)));
        // A pebble in the bill (penguins bring them as gifts), a strand of kelp round the neck.
        write(out, "penguin/stony_shore/s_oblazkem", List.of(new Piece(PENGUIN_HEAD).box(-1, -2, -7, 2, 2, 2, COBBLE),
            new Piece(PENGUIN).box(-5.5f, -11, -4.5f, 11, 1, 9, KELP).box(3, -10, -4.5f, 1, 3, 0, KELP)));
        // A lantern hanging from the bag, a pickaxe in it.
        write(out, "rascal/mineshaft/havir", List.of(new Piece("bag").box(5.5f, 0.5f, 2.5f, 1, 2, 1, CHAIN).box(5, 2.5f, 2, 2, 1, 2, LANTERN_CAP)
                .glow(4, 3.5f, 1, 4, 5, 4, LANTERN).pivot(6, 0.5f, 3).sway(),
            new Piece("bag").item("minecraft:iron_pickaxe", -1, -2.5f, 2.5f, 0, 0, 0.785f, 0.75f)));
        // Gold: a raw gold lump and nuggets peeking out of the bag.
        write(out, "rascal/badlands/zlatokop", List.of(new Piece("bag").box(-3, -2.5f, 1, 3, 2, 3, RAW_GOLD)
            .item("minecraft:gold_nugget", 2, -1.5f, 2.5f, 0, 0.4f, 0, 0.5f).item("minecraft:gold_nugget", 0.5f, -2, 4, 0, -0.5f, 0.3f, 0.45f)));
    }

    public static void main(String[] args) throws Exception {
        jar = new ZipFile(args[0]);
        var art = new File(args[1]);
        var out = new File(args[2]);
        // The miner: his hard hat comes from his own (generated) texture.
        skin = ImageIO.read(new File(art, "assets/meow_variants/textures/entity/zombie/cave/hornik.png"));
        materials();
        int written = 0;
        for (int n = 0; n < 5; n++, written++) write(out, "zombie/cave/hornik/kit_" + n, kit(n));
        friendsAndFoes(out);
        System.out.println(written + " kits and the pieces of 6 looks for other mods' mobs written to " + out);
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
                    num(box.x + (box.w == 0 ? o : 0)), num(box.y), num(box.z + (box.d == 0 ? o : 0)), w, h, d, cx, cy,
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
        var jsonFile = new File(out, "assets/meow_variants/extras/entity/" + path + ".json");
        var pngFile = new File(out, "assets/meow_variants/textures/entity/" + path + "_extras.png");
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
