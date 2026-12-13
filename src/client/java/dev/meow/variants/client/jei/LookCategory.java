package dev.meow.variants.client.jei;

import dev.meow.variants.LookCatalog;
import dev.meow.variants.MeowVariants;
import dev.meow.variants.VariantCreativeTab;
import java.util.ArrayList;
import java.util.List;
import mezz.jei.api.gui.builder.IRecipeLayoutBuilder;
import mezz.jei.api.gui.drawable.IDrawable;
import mezz.jei.api.gui.widgets.IRecipeExtrasBuilder;
import mezz.jei.api.helpers.IGuiHelper;
import mezz.jei.api.recipe.IFocusGroup;
import mezz.jei.api.recipe.category.IRecipeCategory;
import mezz.jei.api.recipe.types.IRecipeType;
import net.minecraft.ChatFormatting;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/** One look per page: its spawn egg, the place it comes from, what it can do and what it drops on top of the usual loot. */
public final class LookCategory implements IRecipeCategory<LookCatalog.Look> {
    public static final IRecipeType<LookCatalog.Look> TYPE = IRecipeType.create(MeowVariants.id("look"), LookCatalog.Look.class);
    private static final int WIDTH = 162;
    private static final int HEIGHT = 74;
    private static final int TEXT = 0xFF404040;

    private final IDrawable icon;

    LookCategory(IGuiHelper gui) {
        icon = gui.createDrawableItemLike(Items.CREEPER_SPAWN_EGG);
    }

    @Override
    public IRecipeType<LookCatalog.Look> getRecipeType() {
        return TYPE;
    }

    @Override
    public Component getTitle() {
        return Component.translatable("meow_variants.jei.looks");
    }

    @Override
    public int getWidth() {
        return WIDTH;
    }

    @Override
    public int getHeight() {
        return HEIGHT;
    }

    @Override
    public IDrawable getIcon() {
        return icon;
    }

    @Override
    public Identifier getIdentifier(LookCatalog.Look look) {
        return look.id();
    }

    @Override
    public void setRecipe(IRecipeLayoutBuilder builder, LookCatalog.Look look, IFocusGroup focuses) {
        var type = BuiltInRegistries.ENTITY_TYPE.getValue(look.entity());
        VariantCreativeTab.egg(type, look.id()).ifPresent(egg -> builder.addInputSlot(1, 1).setStandardSlotBackground().add(egg));
        int x = 1;
        for (var drop : look.drops()) {
            var stacks = new ArrayList<ItemStack>();
            for (var item : drop.items())
                BuiltInRegistries.ITEM.getOptional(item).ifPresent(found -> stacks.add(new ItemStack(found, Math.max(1, drop.max()))));
            if (stacks.isEmpty()) continue;
            builder.addOutputSlot(x, HEIGHT - 17).setOutputSlotBackground().addItemStacks(stacks)
                .addRichTooltipCallback((view, tooltip) -> tooltip.addAll(dropLines(drop)));
            x += 20;
        }
    }

    @Override
    public void createRecipeExtras(IRecipeExtrasBuilder builder, LookCatalog.Look look, IFocusGroup focuses) {
        builder.addText(name(look), WIDTH - 22, 10).setPosition(22, 1).setColor(TEXT);
        var place = Component.translatable("meow_variants.egg.place", Component.translatableWithFallback("meow_variants.place." + look.place(), look.place()));
        builder.addText(place, WIDTH - 22, 10).setPosition(22, 11).setColor(0xFF707070).setTooltip(place);
        var abilities = new ArrayList<FormattedText>();
        if (look.abilities().isEmpty()) abilities.add(Component.translatable("meow_variants.jei.no_ability").withStyle(ChatFormatting.ITALIC));
        for (var ability : look.abilities())
            abilities.add(Component.translatableWithFallback(ability.getNamespace() + ".ability." + ability.getPath(), ability.getPath().replace('_', ' ')));
        builder.addText(abilities, WIDTH, 30).setPosition(0, 22).setColor(TEXT);
        if (look.drops().isEmpty())
            builder.addText(Component.translatable("meow_variants.jei.no_drops").withStyle(ChatFormatting.ITALIC), WIDTH, 10).setPosition(0, HEIGHT - 12).setColor(0xFF707070);
    }

    private static Component name(LookCatalog.Look look) {
        var path = look.id().getPath();
        return Component.translatableWithFallback(look.id().getNamespace() + ".look." + path.replace('/', '.'),
            path.substring(path.lastIndexOf('/') + 1).replace('_', ' '));
    }

    /** "1–3", "15 % chance", "one of these" and that it comes on top of the mob's own loot. */
    static List<Component> dropLines(LookCatalog.Drop drop) {
        var lines = new ArrayList<Component>();
        lines.add(drop.min() == drop.max() ? Component.translatable("meow_variants.jei.count_one", drop.max())
            : Component.translatable("meow_variants.jei.count", drop.min(), drop.max()));
        if (drop.chance() < 1) lines.add(Component.translatable("meow_variants.jei.chance", percent(drop.chance())));
        if (drop.items().size() > 1) lines.add(Component.translatable("meow_variants.jei.one_of"));
        lines.add(Component.translatable("meow_variants.jei.extra").withStyle(ChatFormatting.GRAY));
        return lines;
    }

    private static String percent(float chance) {
        float value = chance * 100;
        return value == Math.round(value) ? Integer.toString(Math.round(value)) : String.format(java.util.Locale.ROOT, "%.1f", value);
    }
}
