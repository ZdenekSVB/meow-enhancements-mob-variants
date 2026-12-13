package dev.meow.variants;

import dev.lambdaurora.lambdynlights.api.DynamicLightsContext;
import dev.lambdaurora.lambdynlights.api.DynamicLightsInitializer;
import dev.meow.variants.client.VariantTextures;
import dev.meow.variants.client.compat.LookTooltip;
import dev.meow.variants.client.compat.XaeroIcons;
import java.util.ArrayList;
import java.util.List;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.loader.api.FabricLoader;
import net.irisshaders.iris.api.v0.IrisApi;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.monster.zombie.Zombie;
import traben.entity_model_features.EMFAnimationApi;

/**
 * The game with the mods players often add next to this one: Sodium and Iris (with a shader pack), Entity Model
 * Features and Entity Texture Features with the Fresh Animations pack, LambDynamicLights, Jade, WTHIT, Xaero's
 * Minimap and JourneyMap. Glowing looks stand in a row at night in front of the player; the test checks each mod
 * sees them and takes a screenshot for every way of drawing looks on Fresh Animations' models, then one with shaders.
 */
public final class CompatClientTest implements FabricClientGameTest {
    static volatile DynamicLightsContext lights;

    private static final List<String> MODS = List.of("sodium", "iris", "entity_model_features", "entity_texture_features",
        "lambdynlights", "jade", "wthit", "xaerominimap", "journeymap", "modmenu");

    @Override
    public void runTest(ClientGameTestContext context) {
        for (var mod : MODS)
            if (!FabricLoader.getInstance().isModLoaded(mod)) throw new AssertionError(mod + " is not loaded");
        var reload = context.computeOnClient(client -> {
            var packs = client.getResourcePackRepository();
            packs.reload();
            var selected = new ArrayList<>(packs.getSelectedIds());
            if (!packs.getAvailableIds().contains("file/FreshAnimations.zip"))
                throw new AssertionError("Fresh Animations is missing: " + packs.getAvailableIds());
            selected.add("file/FreshAnimations.zip");
            packs.setSelected(selected);
            return client.reloadResourcePacks();
        });
        context.waitFor(client -> reload.isDone(), 20 * 120);
        context.waitTicks(20);

        try (TestSingleplayerContext world = context.worldBuilder().create()) {
            context.waitFor(client -> client.player != null && client.level != null);
            var server = world.getServer();
            server.runCommand("difficulty easy");
            server.runCommand("time set midnight");
            server.runCommand("gamerule advance_time false");
            server.runCommand("weather clear");
            server.runCommand("execute as @a at @s run tp @s ~ ~ ~ 0 12");
            server.runOnServer(minecraft -> {
                var player = minecraft.getPlayerList().getPlayers().getFirst();
                var level = (ServerLevel) player.level();
                var at = player.blockPosition();
                spawn(level, EntityTypes.ZOMBIE, at.offset(0, 0, 3), "zombie/cave/hornik");
                spawn(level, EntityTypes.SKELETON, at.offset(-2, 0, 4), "skeleton/cave/krystalovy");
                spawn(level, EntityTypes.CREEPER, at.offset(2, 0, 4), "creeper/cave/ametystovy");
                spawn(level, EntityTypes.SPIDER, at.offset(-4, 0, 6), "spider/cave/svitici");
                spawn(level, EntityTypes.ENDERMAN, at.offset(4, 0, 6), "enderman/warped/houbovy");
                spawn(level, EntityTypes.CREEPER, at.offset(0, 0, 7), "creeper/desert/obri_kaktus");
            });
            context.waitFor(client -> miner(client) != null, 20 * 30);
            context.waitTicks(60);

            context.runOnClient(client -> {
                var miner = miner(client);
                var lines = LookTooltip.lines(miner);
                if (lines.size() < 3 || lines.size() > 4) throw new AssertionError("Jade/WTHIT lines for the miner: " + lines);
                // Series style (Standard 3.7): name GRAY, place DARK_GRAY, ability "✦ " DARK_AQUA.
                var colours = lines.stream().map(line -> line.getStyle().getColor()).toList();
                if (!colours.get(0).equals(net.minecraft.network.chat.TextColor.fromLegacyFormat(net.minecraft.ChatFormatting.GRAY))
                    || !colours.get(1).equals(net.minecraft.network.chat.TextColor.fromLegacyFormat(net.minecraft.ChatFormatting.DARK_GRAY))
                    || !colours.get(2).equals(net.minecraft.network.chat.TextColor.fromLegacyFormat(net.minecraft.ChatFormatting.DARK_AQUA))
                    || !lines.get(2).getString().startsWith("✦ "))
                    throw new AssertionError("Jade/WTHIT lines are not in the series style: " + colours + " " + lines);
                if (VariantTextures.icon(miner) == null) throw new AssertionError("JourneyMap has no icon for the miner");
                var renderer = client.getEntityRenderDispatcher().getRenderer(miner);
                var texture = net.minecraft.resources.Identifier.withDefaultNamespace("textures/entity/zombie/zombie.png");
                if (!(XaeroIcons.variant(texture, renderer, miner) instanceof Record))
                    throw new AssertionError("Xaero's Minimap would give the miner the plain zombie icon");
                if (!EMFAnimationApi.isModelCustomizedByEMF(((LivingEntityRenderer<?, ?, ?>) renderer).getModel()))
                    throw new AssertionError("Fresh Animations did not give the zombie its model");
                if (lights == null) throw new AssertionError("LambDynamicLights never called our initializer");
                int light = lights.entityLightSourceManager().getLuminance(miner);
                if (light != 12) throw new AssertionError("The miner lights up " + light + ", expected 12");
                VariantConfig.looks().dynamicLight = false;
                int off = lights.entityLightSourceManager().getLuminance(miner);
                VariantConfig.looks().dynamicLight = true;
                if (off != 0) throw new AssertionError("Dynamic light switched off still gives " + off);
            });

            for (var mode : VariantConfig.CustomModels.values()) {
                context.runOnClient(client -> VariantConfig.looks().customModels = mode);
                context.waitTicks(20);
                context.takeScreenshot("compat-fresh-animations-" + mode.name().toLowerCase(java.util.Locale.ROOT));
            }
            context.runOnClient(client -> VariantConfig.looks().customModels = VariantConfig.CustomModels.ALL);

            // With the whole test instance (-PwithMods), Complementary crashes in Sodium's shadow pass ("Missing
            // uniform SkySampler", 2026-12-13, not in this mod's code), so shaders are checked in the plain run only.
            if (!Boolean.getBoolean("meow.test.withMods")) {
                context.runOnClient(client -> IrisApi.getInstance().getConfig().setShadersEnabledAndApply(true));
                context.waitFor(client -> IrisApi.getInstance().isShaderPackInUse(), 20 * 120);
                context.waitTicks(80);
                context.takeScreenshot("compat-shadery");
                context.runOnClient(client -> IrisApi.getInstance().getConfig().setShadersEnabledAndApply(false));
                context.waitTicks(20);
            }
        }
    }

    private static void spawn(ServerLevel level, EntityType<? extends Mob> type, BlockPos pos, String look) {
        var mob = type.create(level, EntitySpawnReason.COMMAND);
        if (mob == null) throw new AssertionError("Could not create " + type);
        mob.snapTo(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5, 180, 0);
        mob.setYHeadRot(180);
        mob.setYBodyRot(180);
        mob.setNoAi(true);
        mob.setPersistenceRequired();
        mob.setAttached(MeowVariants.VARIANT, MeowVariants.id(look));
        level.addFreshEntity(mob);
    }

    private static Zombie miner(Minecraft client) {
        if (client.level == null || client.player == null) return null;
        return client.level.getEntitiesOfClass(Zombie.class, client.player.getBoundingBox().inflate(8),
            zombie -> MeowVariants.id("zombie/cave/hornik").equals(zombie.getAttached(MeowVariants.VARIANT))).stream().findFirst().orElse(null);
    }

    /** A test-only LambDynamicLights initializer that hands its context to the test. */
    public static final class LightCatcher implements DynamicLightsInitializer {
        @Override
        public void onInitializeDynamicLights(DynamicLightsContext context) {
            lights = context;
        }
    }
}
