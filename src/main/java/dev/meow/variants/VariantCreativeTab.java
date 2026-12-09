package dev.meow.variants;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import net.fabricmc.fabric.api.creativetab.v1.FabricCreativeModeTab;
import net.minecraft.ChatFormatting;
import net.minecraft.core.Registry;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.SpawnEggItem;
import net.minecraft.world.item.component.ItemLore;
import net.minecraft.world.item.component.TypedEntityData;

/**
 * „Meow – Vzhledy mobů“ in the creative inventory: a spawn egg for every look, so each one can be tried
 * without travelling to its place. The egg stores the look in the mob's attachment, as if it had been chosen.
 * Looks added by a data pack show up too.
 */
public final class VariantCreativeTab {
    public static final ResourceKey<CreativeModeTab> TAB = ResourceKey.create(Registries.CREATIVE_MODE_TAB, MeowVariants.id("looks"));

    private VariantCreativeTab() {
    }

    static void init() {
        Registry.register(BuiltInRegistries.CREATIVE_MODE_TAB, TAB, FabricCreativeModeTab.builder()
            .title(Component.translatable("itemGroup.meow_variants.looks"))
            .icon(() -> new ItemStack(Items.CREEPER_SPAWN_EGG))
            .displayItems((parameters, entries) -> parameters.holders().lookup(MeowVariants.VARIANTS).ifPresent(variants -> {
                var all = new ArrayList<>(variants.listElements().toList());
                all.sort(Comparator.comparing(variant -> variant.key().identifier().toString()));
                for (var variant : all)
                    for (var type : variant.value().entities())
                        egg(type.value(), variant.key().identifier()).ifPresent(entries::accept);
            }))
            .build());
    }

    /** A spawn egg of the mob wearing the look, or empty when the mob has no spawn egg. */
    public static Optional<ItemStack> egg(EntityType<?> type, Identifier look) {
        return SpawnEggItem.byId(type).map(item -> {
            var attachments = new CompoundTag();
            attachments.putString(MeowVariants.VARIANT.identifier().toString(), look.toString());
            var data = new CompoundTag();
            data.put("fabric:attachments", attachments);
            var egg = new ItemStack(item);
            egg.set(DataComponents.ENTITY_DATA, TypedEntityData.<EntityType<?>>of(type, data));
            egg.set(DataComponents.ITEM_NAME, Component.translatable("meow_variants.egg", type.getDescription(), lookName(look)));
            egg.set(DataComponents.LORE, new ItemLore(lore(look)));
            return egg;
        });
    }

    /** "creeper/desert/piskovcovy" → its translated name, or the file name for a look without one. */
    private static Component lookName(Identifier look) {
        var path = look.getPath();
        return Component.translatableWithFallback(look.getNamespace() + ".look." + path.replace('/', '.'),
            path.substring(path.lastIndexOf('/') + 1).replace('_', ' '));
    }

    private static List<Component> lore(Identifier look) {
        var lines = new ArrayList<Component>();
        var parts = look.getPath().split("/");
        if (parts.length == 3)
            lines.add(Component.translatable("meow_variants.egg.place",
                Component.translatableWithFallback("meow_variants.place." + parts[1], parts[1])).withStyle(ChatFormatting.GRAY));
        lines.add(Component.translatable("meow_variants.egg.hint").withStyle(ChatFormatting.DARK_GRAY));
        return lines;
    }
}
