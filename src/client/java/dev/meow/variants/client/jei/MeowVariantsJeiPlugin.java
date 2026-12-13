package dev.meow.variants.client.jei;

import dev.meow.variants.LookCatalog;
import dev.meow.variants.MeowVariants;
import java.util.HashSet;
import mezz.jei.api.IModPlugin;
import mezz.jei.api.ingredients.subtypes.ISubtypeInterpreter;
import mezz.jei.api.ingredients.subtypes.UidContext;
import mezz.jei.api.registration.IRecipeCategoryRegistration;
import mezz.jei.api.registration.IRecipeRegistration;
import mezz.jei.api.registration.ISubtypeRegistration;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.SpawnEggItem;

/**
 * JEI, when it is installed (Fabric entrypoint {@code jei_mod_plugin}): the spawn eggs from the creative tab count
 * as separate items, one per look, and the "Mob looks" category shows each look with its place, ability and
 * extra drops. Looking up the uses of an item (U) lists the looks that drop it.
 */
public final class MeowVariantsJeiPlugin implements IModPlugin {
    @Override
    public Identifier getPluginUid() {
        return MeowVariants.id("jei");
    }

    @Override
    public void registerItemSubtypes(ISubtypeRegistration registration) {
        var eggs = new HashSet<net.minecraft.world.item.Item>();
        for (var look : LookCatalog.looks())
            BuiltInRegistries.ENTITY_TYPE.getOptional(look.entity()).flatMap(SpawnEggItem::byId).ifPresent(egg -> eggs.add(egg.value()));
        for (var egg : eggs) registration.registerSubtypeInterpreter(egg, LookSubtype.INSTANCE);
    }

    @Override
    public void registerCategories(IRecipeCategoryRegistration registration) {
        registration.addRecipeCategories(new LookCategory(registration.getJeiHelpers().getGuiHelper()));
    }

    @Override
    public void registerRecipes(IRecipeRegistration registration) {
        registration.addRecipes(LookCategory.TYPE, LookCatalog.looks());
    }

    /** The look stored on a spawn egg, so eggs of different looks are different ingredients; plain eggs stay plain. */
    enum LookSubtype implements ISubtypeInterpreter<ItemStack> {
        INSTANCE;

        @Override
        public Object getSubtypeData(ItemStack stack, UidContext context) {
            var data = stack.get(DataComponents.ENTITY_DATA);
            if (data == null) return null;
            var attachments = data.getUnsafe().getCompoundOrEmpty("fabric:attachments");
            return attachments.getString(MeowVariants.VARIANT.identifier().toString()).orElse(null);
        }
    }
}
