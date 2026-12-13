package dev.meow.variants.condition;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.meow.variants.MeowVariants;
import java.util.List;
import java.util.Optional;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.variant.SpawnCondition;
import net.minecraft.world.entity.variant.SpawnContext;

/**
 * Extra spawn conditions about the place itself, next to vanilla's biome, structure and moon checks.
 * They live under this mod's namespace, so vanilla variants keep working without them.
 */
public final class PlaceConditions {
    private PlaceConditions() {
    }

    public static void register() {
        register("height", Height.MAP_CODEC);
        register("sky", Sky.MAP_CODEC);
        register("all_of", AllOf.MAP_CODEC);
        register("not", Not.MAP_CODEC);
        register("winter", Winter.MAP_CODEC);
    }

    private static void register(String name, MapCodec<? extends SpawnCondition> codec) {
        Registry.register(BuiltInRegistries.SPAWN_CONDITION_TYPE, MeowVariants.id(name), codec);
    }

    /** Block height of the mob, both ends inclusive. */
    public record Height(Optional<Integer> minY, Optional<Integer> maxY) implements SpawnCondition {
        public static final MapCodec<Height> MAP_CODEC = RecordCodecBuilder.mapCodec(instance -> instance.group(
            Codec.INT.optionalFieldOf("min_y").forGetter(Height::minY),
            Codec.INT.optionalFieldOf("max_y").forGetter(Height::maxY)
        ).apply(instance, Height::new));

        @Override
        public boolean test(SpawnContext context) {
            int y = context.pos().getY();
            return (minY.isEmpty() || y >= minY.get()) && (maxY.isEmpty() || y <= maxY.get());
        }

        @Override
        public MapCodec<Height> codec() {
            return MAP_CODEC;
        }
    }

    /** Open sky above ({@code visible: true}) or a roof, cave or building ({@code visible: false}). */
    public record Sky(boolean visible) implements SpawnCondition {
        public static final MapCodec<Sky> MAP_CODEC = RecordCodecBuilder.mapCodec(instance -> instance.group(
            Codec.BOOL.fieldOf("visible").forGetter(Sky::visible)
        ).apply(instance, Sky::new));

        @Override
        public boolean test(SpawnContext context) {
            return context.level().canSeeSky(context.pos()) == visible;
        }

        @Override
        public MapCodec<Sky> codec() {
            return MAP_CODEC;
        }
    }

    /**
     * Winter by Serene Seasons at this place (never without it, see {@link Seasons}). Snowy looks use it to come out
     * in winter outside snowy biomes too.
     */
    public record Winter() implements SpawnCondition {
        public static final MapCodec<Winter> MAP_CODEC = MapCodec.unit(Winter::new);

        @Override
        public boolean test(SpawnContext context) {
            return Seasons.winter(context.level().getLevel(), context.biome());
        }

        @Override
        public MapCodec<Winter> codec() {
            return MAP_CODEC;
        }
    }

    public record AllOf(List<SpawnCondition> conditions) implements SpawnCondition {
        public static final MapCodec<AllOf> MAP_CODEC = RecordCodecBuilder.mapCodec(instance -> instance.group(
            SpawnCondition.CODEC.listOf().fieldOf("conditions").forGetter(AllOf::conditions)
        ).apply(instance, AllOf::new));

        @Override
        public boolean test(SpawnContext context) {
            for (var condition : conditions) if (!condition.test(context)) return false;
            return true;
        }

        @Override
        public MapCodec<AllOf> codec() {
            return MAP_CODEC;
        }
    }

    public record Not(SpawnCondition condition) implements SpawnCondition {
        public static final MapCodec<Not> MAP_CODEC = RecordCodecBuilder.mapCodec(instance -> instance.group(
            SpawnCondition.CODEC.fieldOf("condition").forGetter(Not::condition)
        ).apply(instance, Not::new));

        @Override
        public boolean test(SpawnContext context) {
            return !condition.test(context);
        }

        @Override
        public MapCodec<Not> codec() {
            return MAP_CODEC;
        }
    }
}
