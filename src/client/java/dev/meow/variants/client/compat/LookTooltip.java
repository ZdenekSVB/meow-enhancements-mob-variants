package dev.meow.variants.client.compat;

import dev.meow.variants.LookCatalog;
import dev.meow.variants.MeowVariants;
import dev.meow.variants.VariantCreativeTab;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;

/** The lines Jade and WTHIT show under a mob that wears a look: its name, where it comes from, what it can do. */
public final class LookTooltip {
    private LookTooltip() {
    }

    public static List<Component> lines(Entity entity) {
        var worn = entity.getAttached(MeowVariants.VARIANT);
        if (worn == null || worn.equals(MeowVariants.NONE)) return List.of();
        var lines = new ArrayList<Component>();
        lines.add(Component.translatable("meow_variants.tooltip.look", VariantCreativeTab.lookName(worn)).withStyle(ChatFormatting.GRAY));
        // Places and abilities are known for the looks this mod ships; a datapack look shows its name only.
        var look = LookCatalog.find(worn);
        if (look == null) return lines;
        lines.add(Component.translatable("meow_variants.egg.place",
            Component.translatableWithFallback("meow_variants.place." + look.place(), look.place())).withStyle(ChatFormatting.DARK_GRAY));
        for (var ability : look.abilities())
            lines.add(Component.literal("✦ ").append(Component.translatableWithFallback(ability.getNamespace() + ".ability." + ability.getPath(),
                ability.getPath().replace('_', ' '))).withStyle(ChatFormatting.DARK_AQUA));
        return lines;
    }
}
