package dev.meow.variants;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.Optional;
import java.util.OptionalInt;
import net.minecraft.core.HolderSet;
import net.minecraft.core.registries.Registries;
import net.minecraft.core.registries.codec.RegistryCodecs;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.variant.SpawnContext;
import net.minecraft.world.entity.variant.SpawnPrioritySelectors;

/**
 * One look of a mob, loaded from {@code data/<namespace>/meow_variants/mob_variant/<name>.json}.
 * Spawn conditions use the same format as vanilla wolf, cow or pig variants.
 */
public record MobVariant(HolderSet<EntityType<?>> entities, Identifier assetId, Optional<Identifier> babyAssetId,
                         float chance, SpawnPrioritySelectors spawnConditions) {
    public static final Codec<MobVariant> CODEC = RecordCodecBuilder.create(instance -> instance.group(
        RegistryCodecs.holderSet(Registries.ENTITY_TYPE).fieldOf("entity").forGetter(MobVariant::entities),
        Identifier.CODEC.fieldOf("asset_id").forGetter(MobVariant::assetId),
        Identifier.CODEC.optionalFieldOf("baby_asset_id").forGetter(MobVariant::babyAssetId),
        Codec.floatRange(0, 1).optionalFieldOf("chance", 1f).forGetter(MobVariant::chance),
        SpawnPrioritySelectors.CODEC.fieldOf("spawn_conditions").forGetter(MobVariant::spawnConditions)
    ).apply(instance, MobVariant::new));

    /** Clients only draw the variant, so they get the textures and nothing else. */
    public static final Codec<MobVariant> NETWORK_CODEC = RecordCodecBuilder.create(instance -> instance.group(
        Identifier.CODEC.fieldOf("asset_id").forGetter(MobVariant::assetId),
        Identifier.CODEC.optionalFieldOf("baby_asset_id").forGetter(MobVariant::babyAssetId)
    ).apply(instance, (asset, baby) -> new MobVariant(HolderSet.empty(), asset, baby, 1f, SpawnPrioritySelectors.EMPTY)));

    /** Highest priority among the selectors that accept this place, or empty when none does. */
    public OptionalInt priorityAt(SpawnContext context) {
        var best = OptionalInt.empty();
        for (var selector : spawnConditions.selectors()) {
            if (best.isPresent() && best.getAsInt() >= selector.priority()) continue;
            if (selector.condition().map(condition -> condition.test(context)).orElse(true))
                best = OptionalInt.of(selector.priority());
        }
        return best;
    }
}
