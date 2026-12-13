package dev.meow.variants.client.compat;

import dev.meow.variants.LookCatalog;
import dev.meow.variants.VariantConfig;
import java.util.TreeSet;
import me.shedaniel.clothconfig2.api.ConfigBuilder;
import me.shedaniel.clothconfig2.api.ConfigCategory;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;

/** Cloth Config screen, opened from Mod Menu. */
public final class VariantConfigScreen {
    private VariantConfigScreen() {
    }

    private static Component text(String key) {
        return Component.translatable("meow_variants.config." + key);
    }

    public static Screen create(Screen parent) {
        var config = VariantConfig.get();
        var defaults = new VariantConfig();
        var builder = ConfigBuilder.create().setParentScreen(parent).setTitle(text("title")).setSavingRunnable(VariantConfig::save);
        var entries = builder.entryBuilder();

        var world = config.world;
        ConfigCategory play = builder.getOrCreateCategory(text("world"));
        play.addEntry(entries.startTextDescription(text("world.note")).build());
        play.addEntry(entries.startIntSlider(text("look_chance"), world.lookChance, 0, 300)
            .setDefaultValue(defaults.world.lookChance).setTextGetter(v -> Component.literal(v + " %"))
            .setTooltip(text("look_chance.tip")).setSaveConsumer(v -> world.lookChance = v).build());
        play.addEntry(entries.startBooleanToggle(text("abilities"), world.abilities).setDefaultValue(true)
            .setTooltip(text("abilities.tip")).setSaveConsumer(v -> world.abilities = v).build());
        play.addEntry(entries.startBooleanToggle(text("sounds"), world.sounds).setDefaultValue(true)
            .setSaveConsumer(v -> world.sounds = v).build());
        play.addEntry(entries.startBooleanToggle(text("drops"), world.drops).setDefaultValue(true)
            .setTooltip(text("drops.tip")).setSaveConsumer(v -> world.drops = v).build());

        ConfigCategory mobs = builder.getOrCreateCategory(text("mobs"));
        mobs.addEntry(entries.startTextDescription(text("mobs.note")).build());
        var types = new TreeSet<>(LookCatalog.looks().stream().map(look -> look.entity().toString()).toList());
        for (var id : types) {
            var type = BuiltInRegistries.ENTITY_TYPE.getValue(net.minecraft.resources.Identifier.parse(id));
            mobs.addEntry(entries.startBooleanToggle(type.getDescription(), world.mobs.getOrDefault(id, true))
                .setDefaultValue(true).setSaveConsumer(v -> world.mobs.put(id, v)).build());
        }

        var looks = config.looks;
        ConfigCategory own = builder.getOrCreateCategory(text("looks"));
        own.addEntry(entries.startTextDescription(text("looks.note")).build());
        own.addEntry(entries.startBooleanToggle(text("textures"), looks.textures).setDefaultValue(true)
            .setTooltip(text("textures.tip")).setSaveConsumer(v -> looks.textures = v).build());
        own.addEntry(entries.startBooleanToggle(text("pieces"), looks.pieces).setDefaultValue(true)
            .setTooltip(text("pieces.tip")).setSaveConsumer(v -> looks.pieces = v).build());
        own.addEntry(entries.startBooleanToggle(text("glow"), looks.glow).setDefaultValue(true)
            .setSaveConsumer(v -> looks.glow = v).build());
        own.addEntry(entries.startBooleanToggle(text("dynamic_light"), looks.dynamicLight).setDefaultValue(true)
            .setTooltip(text("dynamic_light.tip")).setSaveConsumer(v -> looks.dynamicLight = v).build());
        own.addEntry(entries.startEnumSelector(text("custom_models"), VariantConfig.CustomModels.class, looks.customModels)
            .setDefaultValue(defaults.looks.customModels)
            .setEnumNameProvider(v -> text("custom_models." + v.name().toLowerCase(java.util.Locale.ROOT)))
            .setTooltip(text("custom_models.tip")).setSaveConsumer(v -> looks.customModels = v).build());
        return builder.build();
    }
}
