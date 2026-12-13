package dev.meow.variants;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.io.Reader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.resources.Identifier;

/**
 * The looks this mod ships, read straight from its own {@code data/} folder: which mob, which place,
 * which abilities and what it drops. Recipe viewers and tooltips run on the client, which never receives
 * abilities or loot tables from the server, so they read the bundled files instead. Looks added by a
 * data pack are not listed here.
 */
public final class LookCatalog {
    /** One look with everything a recipe viewer shows about it. */
    public record Look(Identifier id, Identifier entity, String place, List<Identifier> abilities, List<Drop> drops) {
    }

    /** Items from one loot pool: usually a single item, several when the pool picks one of them at random. */
    public record Drop(List<Identifier> items, int min, int max, float chance) {
    }

    private static final String VARIANTS = "data/" + MeowVariants.MOD_ID + "/" + MeowVariants.MOD_ID + "/mob_variant";
    private static List<Look> looks;

    private LookCatalog() {
    }

    /** The bundled look with this id, or null (a look from a datapack, or none). */
    public static Look find(Identifier id) {
        for (var look : looks()) if (look.id().equals(id)) return look;
        return null;
    }

    public static synchronized List<Look> looks() {
        if (looks == null) looks = load();
        return looks;
    }

    private static List<Look> load() {
        var mod = FabricLoader.getInstance().getModContainer(MeowVariants.MOD_ID).orElseThrow();
        var result = new ArrayList<Look>();
        for (var root : mod.getRootPaths()) {
            var folder = root.resolve(VARIANTS);
            if (!Files.isDirectory(folder)) continue;
            try (Stream<Path> files = Files.walk(folder)) {
                for (var file : files.filter(path -> path.toString().endsWith(".json")).sorted().toList()) {
                    var relative = folder.relativize(file).toString().replace('\\', '/');
                    var id = MeowVariants.id(relative.substring(0, relative.length() - ".json".length()));
                    read(file).map(json -> look(id, json.getAsJsonObject(), mod.getRootPaths())).filter(LookCatalog::present).ifPresent(result::add);
                }
            } catch (IOException | RuntimeException exception) {
                MeowVariants.LOGGER.warn("Could not read the bundled looks for recipe viewers", exception);
            }
        }
        result.sort(Comparator.comparing(look -> look.id().toString()));
        return List.copyOf(result);
    }

    /** Looks for mobs of another mod (Friends and Foes) count only when that mod is installed, as the game loads them. */
    private static boolean present(Look look) {
        var namespace = look.entity().getNamespace();
        return namespace.equals("minecraft") || FabricLoader.getInstance().isModLoaded(namespace);
    }

    private static Look look(Identifier id, JsonObject json, List<Path> roots) {
        var entity = json.get("entity").isJsonPrimitive() ? Identifier.parse(json.get("entity").getAsString())
            : Identifier.parse(json.getAsJsonArray("entity").get(0).getAsString());
        var parts = id.getPath().split("/");
        var abilities = new ArrayList<Identifier>();
        if (json.has("abilities")) for (var ability : json.getAsJsonArray("abilities")) abilities.add(Identifier.parse(ability.getAsString()));
        var drops = new ArrayList<Drop>();
        if (json.has("loot_table")) {
            var table = Identifier.parse(json.get("loot_table").getAsString());
            for (var root : roots) {
                var file = root.resolve("data/" + table.getNamespace() + "/loot_table/" + table.getPath() + ".json");
                if (Files.isRegularFile(file)) read(file).ifPresent(loot -> drops.addAll(drops(loot.getAsJsonObject())));
            }
        }
        return new Look(id, entity, parts.length == 3 ? parts[1] : "", List.copyOf(abilities), List.copyOf(drops));
    }

    /** Every pool becomes one drop; set_count gives the range, a random_chance condition the chance. */
    static List<Drop> drops(JsonObject table) {
        var result = new ArrayList<Drop>();
        if (!table.has("pools")) return result;
        for (var element : table.getAsJsonArray("pools")) {
            var pool = element.getAsJsonObject();
            var items = new ArrayList<Identifier>();
            int min = 1, max = 1;
            for (var entryElement : pool.getAsJsonArray("entries")) {
                var entry = entryElement.getAsJsonObject();
                if (!entry.has("name")) continue;
                var name = entry.get("name").getAsString();
                // enchant_randomly turns a book into an enchanted book
                boolean enchanted = false;
                if (entry.has("functions")) for (var function : entry.getAsJsonArray("functions")) {
                    var object = function.getAsJsonObject();
                    var type = object.get("function").getAsString();
                    if (type.endsWith("set_count") && object.get("count").isJsonObject()) {
                        min = object.getAsJsonObject("count").get("min").getAsInt();
                        max = object.getAsJsonObject("count").get("max").getAsInt();
                    } else if (type.endsWith("set_count")) {
                        min = max = object.get("count").getAsInt();
                    }
                    if (type.endsWith("enchant_randomly") && name.endsWith(":book")) enchanted = true;
                }
                items.add(Identifier.parse(enchanted ? "minecraft:enchanted_book" : name));
            }
            float chance = 1;
            if (pool.has("conditions")) for (var condition : pool.getAsJsonArray("conditions")) {
                var object = condition.getAsJsonObject();
                if (object.get("condition").getAsString().endsWith("random_chance") && object.get("chance").isJsonPrimitive())
                    chance *= object.get("chance").getAsFloat();
            }
            if (!items.isEmpty()) result.add(new Drop(List.copyOf(items), min, max, chance));
        }
        return result;
    }

    private static Optional<JsonElement> read(Path file) {
        try (Reader reader = Files.newBufferedReader(file)) {
            return Optional.of(JsonParser.parseReader(reader));
        } catch (IOException | RuntimeException exception) {
            MeowVariants.LOGGER.warn("Could not read {}", file, exception);
            return Optional.empty();
        }
    }
}
