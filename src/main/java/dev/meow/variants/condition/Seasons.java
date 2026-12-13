package dev.meow.variants.condition;

import dev.meow.variants.MeowVariants;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.core.Holder;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;

/**
 * Serene Seasons (optional, P5-A): is it winter at this place? Read through its API by reflection, so this mod needs
 * nothing of it to build or run. Without Serene Seasons, in a world without seasons and in biomes with tropical
 * seasons (deserts, jungles, badlands) it is never winter.
 */
final class Seasons {
    private static final MethodHandle STATE, SEASON, TROPICAL;

    static {
        MethodHandle state = null, season = null, tropical = null;
        if (FabricLoader.getInstance().isModLoaded("sereneseasons")) {
            try {
                var lookup = MethodHandles.publicLookup();
                var helper = Class.forName("sereneseasons.api.season.SeasonHelper");
                var stateType = Class.forName("sereneseasons.api.season.ISeasonState");
                var seasonType = Class.forName("sereneseasons.api.season.Season");
                state = lookup.findStatic(helper, "getSeasonState", MethodType.methodType(stateType, Level.class));
                season = lookup.findVirtual(stateType, "getSeason", MethodType.methodType(seasonType));
                tropical = lookup.findStatic(helper, "usesTropicalSeasons", MethodType.methodType(boolean.class, Holder.class));
            } catch (ReflectiveOperationException | LinkageError e) {
                MeowVariants.LOGGER.warn("Serene Seasons is here, but its seasons cannot be read: {}", e.toString());
                state = null;
            }
        }
        STATE = state;
        SEASON = season;
        TROPICAL = tropical;
    }

    private Seasons() {
    }

    static boolean winter(Level level, Holder<Biome> biome) {
        if (STATE == null) return false;
        try {
            if ((boolean) TROPICAL.invoke(biome)) return false;
            var season = (Enum<?>) SEASON.invoke(STATE.invoke(level));
            return season != null && season.name().equals("WINTER");
        } catch (Throwable e) {
            return false;
        }
    }
}
