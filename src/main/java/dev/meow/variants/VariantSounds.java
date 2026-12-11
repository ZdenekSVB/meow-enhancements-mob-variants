package dev.meow.variants;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.Optional;
import net.minecraft.core.Holder;
import net.minecraft.sounds.SoundEvent;

/**
 * What a look sounds like, on top of the mob's own voice: when it is hurt, when it dies, its steps (quiet) and
 * now and then on its own. Any vanilla or modded sound event, e.g. {@code "minecraft:block.amethyst_block.chime"}.
 */
public record VariantSounds(Optional<Holder<SoundEvent>> hurt, Optional<Holder<SoundEvent>> death,
                            Optional<Holder<SoundEvent>> step, Optional<Holder<SoundEvent>> ambient) {
    public static final Codec<VariantSounds> CODEC = RecordCodecBuilder.create(instance -> instance.group(
        SoundEvent.CODEC.optionalFieldOf("hurt").forGetter(VariantSounds::hurt),
        SoundEvent.CODEC.optionalFieldOf("death").forGetter(VariantSounds::death),
        SoundEvent.CODEC.optionalFieldOf("step").forGetter(VariantSounds::step),
        SoundEvent.CODEC.optionalFieldOf("ambient").forGetter(VariantSounds::ambient)
    ).apply(instance, VariantSounds::new));
}
