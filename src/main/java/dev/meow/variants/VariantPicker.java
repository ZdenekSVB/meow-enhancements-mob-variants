package dev.meow.variants;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.core.Holder;
import net.minecraft.core.Registry;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.animal.equine.AbstractHorse;
import net.minecraft.world.entity.variant.SpawnContext;

/** Chooses the variant a mob gets, from where it stands when it first enters the world. */
public final class VariantPicker {
    /** Animal Genetics owns how horses look; see AGENTS.md. */
    private static final boolean GENETICS = FabricLoader.getInstance().isModLoaded("meow_genetics");
    private static final Map<Registry<MobVariant>, Map<EntityType<?>, List<Holder.Reference<MobVariant>>>> BY_TYPE =
        new WeakHashMap<>();

    private VariantPicker() {
    }

    /** Server thread only. */
    public static void assign(Mob mob, ServerLevel level) {
        if (mob.hasAttached(MeowVariants.VARIANT) || GENETICS && mob instanceof AbstractHorse) return;
        // Left without an attachment, so it can still get a look once the setting is switched back on.
        if (!VariantConfig.world().looksFor(mob.getType())) return;
        var candidates = candidates(level, mob.getType());
        if (!candidates.isEmpty()) mob.setAttached(MeowVariants.VARIANT, pick(mob, level, candidates));
    }

    /** Forgets the current look and chooses again for the place the mob stands at now. */
    public static Identifier reroll(Mob mob, ServerLevel level) {
        mob.removeAttached(MeowVariants.VARIANT);
        assign(mob, level);
        return mob.getAttached(MeowVariants.VARIANT);
    }

    private static Identifier pick(Mob mob, ServerLevel level, List<Holder.Reference<MobVariant>> candidates) {
        var context = SpawnContext.create(level, mob.blockPosition());
        var top = new ArrayList<Holder.Reference<MobVariant>>();
        int best = Integer.MIN_VALUE;
        for (var candidate : candidates) {
            var priority = candidate.value().priorityAt(context);
            if (priority.isEmpty() || priority.getAsInt() < best) continue;
            if (priority.getAsInt() > best) {
                best = priority.getAsInt();
                top.clear();
            }
            top.add(candidate);
        }
        if (top.isEmpty()) return MeowVariants.NONE;
        var chosen = top.get(mob.getRandom().nextInt(top.size()));
        float chance = chosen.value().chance() * VariantConfig.world().lookChance / 100f;
        return mob.getRandom().nextFloat() < chance ? chosen.key().identifier() : MeowVariants.NONE;
    }

    private static List<Holder.Reference<MobVariant>> candidates(ServerLevel level, EntityType<?> type) {
        var registry = level.registryAccess().lookupOrThrow(MeowVariants.VARIANTS);
        return BY_TYPE.computeIfAbsent(registry, VariantPicker::index).getOrDefault(type, List.of());
    }

    private static Map<EntityType<?>, List<Holder.Reference<MobVariant>>> index(Registry<MobVariant> registry) {
        var index = new IdentityHashMap<EntityType<?>, List<Holder.Reference<MobVariant>>>();
        registry.listElements().forEach(variant -> {
            for (var type : variant.value().entities())
                index.computeIfAbsent(type.value(), ignored -> new ArrayList<>()).add(variant);
        });
        return index;
    }
}
