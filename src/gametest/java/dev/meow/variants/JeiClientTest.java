package dev.meow.variants;

import dev.meow.variants.client.jei.LookCategory;
import mezz.jei.api.IModPlugin;
import mezz.jei.api.constants.VanillaTypes;
import mezz.jei.api.recipe.RecipeIngredientRole;
import mezz.jei.api.runtime.IJeiRuntime;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.component.DataComponents;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.lwjgl.sdl.SDLVideo;

/**
 * Starts the game with the real JEI (hidden window, no sound, Czech) and checks the "Mob looks" category: every
 * bundled look is a recipe, every look's egg is its own JEI ingredient and the uses of amethyst list the looks
 * that drop it. Screenshots go to build/run/clientGameTest/screenshots.
 */
public final class JeiClientTest implements FabricClientGameTest {
    /** The bundled looks: 51, and 6 more for Friends and Foes mobs when it is installed (-PwithMods). */
    private static final int LOOKS = net.fabricmc.loader.api.FabricLoader.getInstance().isModLoaded("friendsandfoes") ? 57 : 51;

    static volatile IJeiRuntime runtime;

    @Override
    public void runTest(ClientGameTestContext context) {
        context.runOnClient(client -> {
            if ((SDLVideo.SDL_GetWindowFlags(client.getWindow().handle()) & SDLVideo.SDL_WINDOW_HIDDEN) == 0)
                throw new AssertionError("Test window must be hidden");
            if (!"null".equals(System.getenv("ALSOFT_DRIVERS"))) throw new AssertionError("Expected silent audio");
            client.options.languageCode = "cs_cz";
            client.getLanguageManager().setSelected("cs_cz");
            client.getLanguageManager().onResourceManagerReload(client.getResourceManager());
        });
        try (TestSingleplayerContext world = context.worldBuilder().setUseConsistentSettings(false).create()) {
            context.waitFor(client -> client.player != null && client.level != null);
            context.waitFor(client -> runtime != null, 20 * 60);
            context.runOnClient(client -> {
                var jei = runtime;
                long looks = jei.getRecipeManager().createRecipeLookup(LookCategory.TYPE).get().count();
                if (looks != LOOKS) throw new AssertionError("JEI shows " + looks + " looks, expected " + LOOKS);

                long eggs = jei.getIngredientManager().getAllItemStacks().stream()
                    .filter(stack -> stack.has(DataComponents.ENTITY_DATA)
                        && stack.get(DataComponents.ENTITY_DATA).getUnsafe().getCompoundOrEmpty("fabric:attachments").contains(MeowVariants.VARIANT.identifier().toString()))
                    .count();
                if (eggs < LOOKS) throw new AssertionError("JEI lists " + eggs + " look eggs, expected " + LOOKS);

                var focus = jei.getJeiHelpers().getFocusFactory().createFocus(RecipeIngredientRole.OUTPUT, VanillaTypes.ITEM_STACK, new ItemStack(Items.AMETHYST_SHARD));
                var droppers = jei.getRecipeManager().createRecipeLookup(LookCategory.TYPE).limitFocus(java.util.List.of(focus)).get()
                    .map(look -> look.id().getPath()).toList();
                for (var expected : java.util.List.of("creeper/cave/ametystovy", "skeleton/cave/krystalovy", "spider/cave/ametystovy"))
                    if (!droppers.contains(expected)) throw new AssertionError(expected + " is missing from the amethyst uses: " + droppers);

                var egg = VariantCreativeTab.egg(net.minecraft.world.entity.EntityTypes.SKELETON, Identifier.fromNamespaceAndPath(MeowVariants.MOD_ID, "skeleton/cave/krystalovy")).orElseThrow();
                jei.getGuiRuntime().getRecipesGui().show(jei.getJeiHelpers().getFocusFactory().createFocus(RecipeIngredientRole.INPUT, VanillaTypes.ITEM_STACK, egg));
            });
            context.waitTicks(20);
            context.takeScreenshot("jei-krystalovy-kostlivec");
            context.runOnClient(client -> runtime.getGuiRuntime().getRecipesGui().show(
                runtime.getJeiHelpers().getFocusFactory().createFocus(RecipeIngredientRole.OUTPUT, VanillaTypes.ITEM_STACK, new ItemStack(Items.AMETHYST_SHARD))));
            context.waitTicks(20);
            context.runOnClient(client -> runtime.getGuiRuntime().getRecipesGui().setRecipeCategory(LookCategory.TYPE));
            context.waitTicks(10);
            context.takeScreenshot("jei-kdo-pada-ametyst");
        }
    }

    /** A test-only JEI plugin that hands the runtime to the test. */
    public static final class RuntimeCatcher implements IModPlugin {
        @Override
        public Identifier getPluginUid() {
            return Identifier.fromNamespaceAndPath("meow_variants_test", "runtime");
        }

        @Override
        public void onRuntimeAvailable(IJeiRuntime jeiRuntime) {
            runtime = jeiRuntime;
        }
    }
}
