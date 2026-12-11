package dev.meow.variants;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import net.minecraft.core.HolderSet;
import net.minecraft.core.registries.Registries;
import net.minecraft.core.registries.codec.RegistryCodecs;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.variant.SpawnContext;
import net.minecraft.world.entity.variant.SpawnPrioritySelectors;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.storage.loot.LootTable;

/**
 * One look of a mob, loaded from {@code data/<namespace>/meow_variants/mob_variant/<name>.json}.
 * Spawn conditions use the same format as vanilla wolf, cow or pig variants. Optional, server side only:
 * {@code abilities} (ids from {@link VariantAbilities}), {@code loot_table} (dropped on death on top of the
 * mob's own loot) and {@code sounds} ({@link VariantSounds}).
 */
public record MobVariant(HolderSet<EntityType<?>> entities, Identifier assetId, Optional<Identifier> babyAssetId,
                         float chance, SpawnPrioritySelectors spawnConditions, List<Identifier> abilities,
                         Optional<ResourceKey<LootTable>> lootTable, Optional<VariantSounds> sounds) {
    public static final Codec<MobVariant> CODEC = RecordCodecBuilder.create(instance -> instance.group(
        RegistryCodecs.holderSet(Registries.ENTITY_TYPE).fieldOf("entity").forGetter(MobVariant::entities),
        Identifier.CODEC.fieldOf("asset_id").forGetter(MobVariant::assetId),
        Identifier.CODEC.optionalFieldOf("baby_asset_id").forGetter(MobVariant::babyAssetId),
        Codec.floatRange(0, 1).optionalFieldOf("chance", 1f).forGetter(MobVariant::chance),
        SpawnPrioritySelectors.CODEC.fieldOf("spawn_conditions").forGetter(MobVariant::spawnConditions),
        Identifier.CODEC.listOf().optionalFieldOf("abilities", List.of()).forGetter(MobVariant::abilities),
        LootTable.KEY_CODEC.optionalFieldOf("loot_table").forGetter(MobVariant::lootTable),
        VariantSounds.CODEC.optionalFieldOf("sounds").forGetter(MobVariant::sounds)
    ).apply(instance, MobVariant::new));

    /** Clients only draw the variant, so they get the textures and nothing else. */
    public static final Codec<MobVariant> NETWORK_CODEC = RecordCodecBuilder.create(instance -> instance.group(
        Identifier.CODEC.fieldOf("asset_id").forGetter(MobVariant::assetId),
        Identifier.CODEC.optionalFieldOf("baby_asset_id").forGetter(MobVariant::babyAssetId)
    ).apply(instance, (asset, baby) -> new MobVariant(HolderSet.empty(), asset, baby, 1f, SpawnPrioritySelectors.EMPTY,
        List.of(), Optional.empty(), Optional.empty())));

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
