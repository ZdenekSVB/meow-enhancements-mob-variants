package dev.meow.variants;

import dev.meow.variants.client.VariantExtras;
import dev.meow.variants.condition.PlaceConditions;
import dev.meow.variants.client.compat.VariantConfigScreen;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.variant.SpawnContext;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.monster.zombie.Zombie;

/**
 * The whole test instance (./gradlew runClientGameTest -PwithMods): every mod of meow-kompatibilita, among them the
 * optimisation mods (P10), Biomes O' Plenty (P12), Serene Seasons (P5), Spawn Animations (P13) and Controlify (P8).
 * Without -PwithMods it does nothing.
 */
public final class ModpackClientTest implements FabricClientGameTest {
    @Override
    public void runTest(ClientGameTestContext context) {
        if (!Boolean.getBoolean("meow.test.withMods")) return;
        var loader = FabricLoader.getInstance();
        for (var mod : List.of("biomesoplenty", "sereneseasons", "controlify", "entityculling", "immediatelyfast", "ferritecore",
            "lithium", "modernfix", "moreculling", "c2me", "sodium-extra", "particle_core"))
            if (!loader.isModLoaded(mod)) throw new AssertionError("The test instance lacks " + mod);

        try (TestSingleplayerContext world = context.worldBuilder().create()) {
            context.waitFor(client -> client.player != null && client.level != null);
            var server = world.getServer();
            server.runCommand("difficulty easy");
            server.runCommand("time set midnight");
            server.runCommand("gamerule advance_time false");
            server.runCommand("gamerule spawn_mobs false");
            server.runCommand("weather clear");

            // P12: Biomes O' Plenty biomes fall into the looks' places.
            server.runOnServer(minecraft -> {
                var biomes = minecraft.registryAccess().lookupOrThrow(Registries.BIOME);
                var expected = Map.of("bayou", "swamp", "marsh", "swamp", "dryland", "desert", "lush_desert", "desert",
                    "cold_desert", "snowy", "snowy_coniferous_forest", "snowy", "wasteland", "badlands",
                    "rainforest", "jungle", "fungal_jungle", "jungle");
                expected.forEach((biome, place) -> {
                    var holder = biomes.getOrThrow(ResourceKey.create(Registries.BIOME, Identifier.fromNamespaceAndPath("biomesoplenty", biome)));
                    if (!holder.is(TagKey.create(Registries.BIOME, MeowVariants.id(place))))
                        throw new AssertionError("biomesoplenty:" + biome + " is not in #meow_variants:" + place);
                });
            });

            // P5: with Serene Seasons, snowy looks come out in winter in a plain field, and only then.
            server.runCommand("execute as @a at @s run fillbiome ~-16 ~-16 ~-16 ~16 ~16 ~16 minecraft:plains");
            server.runCommand("season set mid_summer");
            var summer = looks(server);
            if (summer.stream().anyMatch(look -> look.getPath().startsWith("zombie/snowy/")))
                throw new AssertionError("Snowy looks in summer: " + summer);
            server.runCommand("season set mid_winter");
            var winter = looks(server);
            if (winter.stream().noneMatch(look -> look.getPath().startsWith("zombie/snowy/"))
                || winter.stream().anyMatch(look -> !look.equals(MeowVariants.NONE) && !look.getPath().startsWith("zombie/snowy/")))
                throw new AssertionError("In winter a field zombie should get a snowy look: " + winter + ", winter here: " + server.computeOnServer(
                    minecraft -> {
                        var player = minecraft.getPlayerList().getPlayers().getFirst();
                        var here = SpawnContext.create((ServerLevel) player.level(), player.blockPosition());
                        return new PlaceConditions.Winter().test(here) + ", sky: " + new PlaceConditions.Sky(true).test(here) + ", biome: " + here.biome();
                    }));

            // P13: a miner climbing out of the ground (Spawn Animations) shows his look and kit while he climbs.
            server.runCommand("execute as @a at @s run tp @s ~ ~ ~ 0 15");
            server.runOnServer(minecraft -> {
                var player = minecraft.getPlayerList().getPlayers().getFirst();
                var level = (ServerLevel) player.level();
                var zombie = EntityTypes.ZOMBIE.create(level, EntitySpawnReason.NATURAL);
                zombie.snapTo(player.getX(), player.getY(), player.getZ() + 4, 180, 0);
                zombie.setPersistenceRequired();
                zombie.setAttached(MeowVariants.VARIANT, MeowVariants.id("zombie/cave/hornik"));
                level.addFreshEntity(zombie);
            });
            context.waitFor(client -> !client.level.getEntitiesOfClass(Zombie.class, client.player.getBoundingBox().inflate(8)).isEmpty(), 20 * 10);
            context.waitTicks(8);
            context.runOnClient(client -> {
                for (var zombie : client.level.getEntitiesOfClass(Zombie.class, client.player.getBoundingBox().inflate(8))) {
                    if (VariantExtras.of(zombie) == null) throw new AssertionError("The climbing miner has no kit");
                }
            });
            context.takeScreenshot("modpack-vylezani-ze-zeme");
            context.waitTicks(60);
            context.takeScreenshot("modpack-po-vylezeni");

            // P8: the settings screen opens beside Controlify.
            context.setScreen(() -> VariantConfigScreen.create(null));
            context.waitTicks(10);
            context.takeScreenshot("modpack-nastaveni-controlify");
            context.setScreen(() -> null);
        }
    }

    /** Twenty zombies standing on the spot, each choosing a look there. */
    private static List<Identifier> looks(TestServerContext server) {
        return server.computeOnServer(minecraft -> {
            var player = minecraft.getPlayerList().getPlayers().getFirst();
            var level = (ServerLevel) player.level();
            var zombie = EntityTypes.ZOMBIE.create(level, EntitySpawnReason.COMMAND);
            zombie.snapTo(player.getX(), player.getY(), player.getZ(), 0, 0);
            var found = new ArrayList<Identifier>();
            for (int i = 0; i < 20; i++) found.add(VariantPicker.reroll(zombie, level));
            zombie.discard();
            return found;
        });
    }
}
