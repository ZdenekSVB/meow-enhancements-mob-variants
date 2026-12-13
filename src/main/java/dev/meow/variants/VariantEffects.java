package dev.meow.variants;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.Holder;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.monster.Creeper;
import net.minecraft.world.entity.player.Player;

/**
 * Brings a look's abilities, extra loot and sounds to life on the server, through Fabric events only (no mixin):
 * loaded mobs with a look that ticks or makes steps are kept in a list per level and ticked from there.
 */
public final class VariantEffects {
    private static final Map<ServerLevel, Set<Mob>> ACTIVE = new WeakHashMap<>();

    private VariantEffects() {
    }

    static void register() {
        ServerEntityEvents.ENTITY_LOAD.register((entity, level) -> {
            if (!(entity instanceof Mob mob)) return;
            var variant = variant(mob);
            if (variant == null) return;
            boolean ticks = sounds(variant).isPresent();
            for (var ability : abilities(variant)) {
                ability.load(mob);
                ticks |= ability.ticks();
            }
            if (ticks) ACTIVE.computeIfAbsent(level, ignored -> Collections.newSetFromMap(new WeakHashMap<>())).add(mob);
        });
        ServerEntityEvents.ENTITY_UNLOAD.register(VariantEffects::unload);
        ServerTickEvents.END_LEVEL_TICK.register(VariantEffects::tick);
        ServerLivingEntityEvents.AFTER_DAMAGE.register((entity, source, base, taken, blocked) -> {
            if (!(entity.level() instanceof ServerLevel level)) return;
            if (taken > 0 && source.getEntity() instanceof Mob attacker && attacker != entity) {
                var variant = variant(attacker);
                if (variant != null) for (var ability : abilities(variant)) ability.hit(attacker, entity, level);
            }
            if (entity instanceof Mob mob && taken > 0) {
                var variant = variant(mob);
                if (variant == null) return;
                for (var ability : abilities(variant)) ability.hurt(mob, source, level);
                sounds(variant).flatMap(VariantSounds::hurt).ifPresent(sound -> play(level, mob, sound, 0.8F));
            }
        });
        ServerLivingEntityEvents.AFTER_DEATH.register((entity, source) -> {
            if (!(entity instanceof Mob mob) || !(mob.level() instanceof ServerLevel level)) return;
            var variant = variant(mob);
            if (variant == null) return;
            sounds(variant).flatMap(VariantSounds::death).ifPresent(sound -> play(level, mob, sound, 1));
            if (VariantConfig.world().drops) variant.lootTable().ifPresent(table -> mob.dropFromLootTable(level, source, source.getEntity() instanceof Player, table));
        });
    }

    private static void unload(Entity entity, ServerLevel level) {
        if (!(entity instanceof Mob mob)) return;
        var active = ACTIVE.get(level);
        if (active != null) active.remove(mob);
        // A creeper leaves the world by discarding itself right after its explosion; despawning ones never swelled.
        if (mob instanceof Creeper creeper && entity.getRemovalReason() == Entity.RemovalReason.DISCARDED && creeper.getSwelling(1) >= 1) {
            var variant = variant(creeper);
            if (variant != null) for (var ability : abilities(variant)) ability.explode(creeper, level);
        }
    }

    private static void tick(ServerLevel level) {
        var active = ACTIVE.get(level);
        if (active == null || active.isEmpty()) return;
        for (var mob : List.copyOf(active)) {
            if (mob.isRemoved() || !mob.isAlive()) continue;
            var variant = variant(mob);
            if (variant == null) continue;
            for (var ability : abilities(variant)) ability.tick(mob, level);
            sounds(variant).ifPresent(sounds -> sounds(level, mob, sounds));
        }
    }

    /** Quiet steps while it walks, and now and then (about every 25 s) a sound of its own. */
    private static void sounds(ServerLevel level, Mob mob, VariantSounds sounds) {
        var motion = mob.getDeltaMovement();
        if (mob.onGround() && mob.tickCount % 9 == 0 && motion.x * motion.x + motion.z * motion.z > 0.0004)
            sounds.step().ifPresent(sound -> play(level, mob, sound, 0.25F));
        if (mob.getRandom().nextInt(500) == 0)
            sounds.ambient().ifPresent(sound -> play(level, mob, sound, 0.6F));
    }

    private static void play(ServerLevel level, Mob mob, Holder<SoundEvent> sound, float volume) {
        level.playSound(null, mob.getX(), mob.getY(), mob.getZ(), sound, SoundSource.HOSTILE, volume, 0.9F + mob.getRandom().nextFloat() * 0.2F);
    }

    /** The look the mob wears, or null when it wears none. */
    static MobVariant variant(LivingEntity mob) {
        var worn = mob.getAttached(MeowVariants.VARIANT);
        if (worn == null || worn.equals(MeowVariants.NONE)) return null;
        return mob.registryAccess().lookup(MeowVariants.VARIANTS).map(registry -> registry.getValue(worn)).orElse(null);
    }

    private static java.util.Optional<VariantSounds> sounds(MobVariant variant) {
        return VariantConfig.world().sounds ? variant.sounds() : java.util.Optional.empty();
    }

    private static List<VariantAbilities.Ability> abilities(MobVariant variant) {
        if (!VariantConfig.world().abilities) return List.of();
        return variant.abilities().stream().map(VariantAbilities::get).filter(java.util.Objects::nonNull).toList();
    }
}
