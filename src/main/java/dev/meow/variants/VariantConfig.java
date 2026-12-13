package dev.meow.variants;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.LinkedHashMap;
import java.util.Map;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.EntityType;

/**
 * Settings in {@code config/meow-mob-variants.json}. The world part is read by whoever runs the world (the
 * server, or this game in singleplayer); the look part only changes what this game draws.
 */
public final class VariantConfig {
    private static final Path FILE = FabricLoader.getInstance().getConfigDir().resolve("meow-mob-variants.json");
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    /** What mobs get and do. Applies to mobs that enter the world from now on; mobs that have a look keep it. */
    public static final class World {
        /** How often a look is chosen, as a share of each look's own chance: 100 = as designed, 200 = twice as often. */
        public int lookChance = 100;
        public boolean abilities = true;
        public boolean sounds = true;
        public boolean drops = true;
        /** Entity id to whether it gets looks; a mob missing here gets them. */
        public Map<String, Boolean> mobs = new LinkedHashMap<>();

        void clamp() {
            lookChance = Math.clamp(lookChance, 0, 300);
            if (mobs == null) mobs = new LinkedHashMap<>();
        }

        public boolean looksFor(EntityType<?> type) {
            return mobs.getOrDefault(BuiltInRegistries.ENTITY_TYPE.getKey(type).toString(), true);
        }
    }

    /** What happens when another mod gives a mob a model of its own (Entity Model Features, Fresh Animations). */
    public enum CustomModels {
        /** Our texture and pieces on their model: it keeps its shape and animation. */
        ALL,
        /** A mob with a look is drawn with the vanilla model, so the look sits exactly as designed. */
        VANILLA,
        /** Their look only: the mob looks the way the other mod made it. */
        THEIRS
    }

    /** What this game draws. */
    public static final class Looks {
        public boolean textures = true;
        public boolean pieces = true;
        public boolean glow = true;
        public boolean dynamicLight = true;
        public CustomModels customModels = CustomModels.ALL;

        void clamp() {
            if (customModels == null) customModels = CustomModels.ALL;
        }
    }

    public World world = new World();
    public Looks looks = new Looks();

    private static VariantConfig current = new VariantConfig();

    public static VariantConfig get() {
        return current;
    }

    public static World world() {
        return current.world;
    }

    public static Looks looks() {
        return current.looks;
    }

    public static void load() {
        if (Files.isRegularFile(FILE)) {
            try (var reader = Files.newBufferedReader(FILE)) {
                var read = GSON.fromJson(reader, VariantConfig.class);
                if (read != null) current = read;
            } catch (IOException | JsonParseException e) {
                MeowVariants.LOGGER.warn("Could not read Mob Variants settings, using defaults", e);
            }
        }
        if (current.world == null) current.world = new World();
        if (current.looks == null) current.looks = new Looks();
        current.world.clamp();
        current.looks.clamp();
        save();
    }

    public static void save() {
        current.world.clamp();
        current.looks.clamp();
        try {
            Files.createDirectories(FILE.getParent());
            var temp = FILE.resolveSibling(FILE.getFileName() + ".tmp");
            Files.writeString(temp, GSON.toJson(current));
            Files.move(temp, FILE, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException e) {
            MeowVariants.LOGGER.warn("Could not save Mob Variants settings", e);
        }
    }
}
