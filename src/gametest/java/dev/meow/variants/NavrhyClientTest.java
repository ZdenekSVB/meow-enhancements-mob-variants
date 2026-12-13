package dev.meow.variants;

import dev.meow.variants.client.VariantExtras;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.gametest.v1.screenshot.TestScreenshotOptions;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.monster.zombie.Zombie;

/**
 * Design shots only (./gradlew runClientGameTest -Pnavrhy): five zombie miners in a row on a stone stage, wearing
 * the pieces art/StrukturaNavrhy.java wrote for each way of building them, photographed from the front, from behind
 * and at night. Without the flag it does nothing.
 */
public final class NavrhyClientTest implements FabricClientGameTest {
    private static final List<String> WAYS = List.of("ted", "a", "b", "c");

    @Override
    public void runTest(ClientGameTestContext context) {
        if (!Boolean.getBoolean("meow.navrhy")) return;
        context.runOnClient(client -> { if (!client.gui.hud.isHidden()) client.gui.hud.toggle(); });
        try (TestSingleplayerContext world = context.worldBuilder().create()) {
            context.waitFor(client -> client.player != null && client.level != null);
            var server = world.getServer();
            server.runCommand("gamerule advance_time false");
            server.runCommand("gamerule spawn_mobs false");
            server.runCommand("time set midnight");
            server.runCommand("weather clear");
            server.runCommand("execute as @a at @s run fill ~-9 ~-1 ~-2 ~9 ~-1 ~10 minecraft:stone");
            server.runCommand("execute as @a at @s run fill ~-9 ~ ~8 ~9 ~5 ~8 minecraft:deepslate_tiles");
            server.runCommand("execute as @a at @s run fill ~-9 ~ ~9 ~9 ~5 ~9 minecraft:deepslate");
            // A roof keeps the sun off (zombies burn), hidden light blocks light the stage like day.
            server.runCommand("execute as @a at @s run fill ~-9 ~6 ~-3 ~9 ~6 ~10 minecraft:stone");
            server.runCommand("execute as @a at @s run fill ~-9 ~ ~-3 ~9 ~5 ~-3 minecraft:stone");
            server.runCommand("execute as @a at @s run fill ~-9 ~ ~-2 ~-9 ~5 ~7 minecraft:deepslate_tiles");
            server.runCommand("execute as @a at @s run fill ~9 ~ ~-2 ~9 ~5 ~7 minecraft:deepslate_tiles");
            server.runCommand("execute as @a at @s run fill ~-8 ~4 ~-2 ~8 ~5 ~7 minecraft:light[level=15]");
            server.runCommand("execute as @a at @s align xz run tp @s ~0.5 ~ ~0.5 0 14");
            var miners = new java.util.ArrayList<UUID>();
            server.runOnServer(minecraft -> {
                var player = minecraft.getPlayerList().getPlayers().getFirst();
                var level = (ServerLevel) player.level();
                var at = player.blockPosition();
                for (int i = 0; i < 5; i++) {
                    var zombie = EntityTypes.ZOMBIE.create(level, EntitySpawnReason.COMMAND);
                    zombie.snapTo(at.getX() + 0.5 + (i - 2) * 1.25, at.getY(), at.getZ() + 3.8, 160, 0);
                    zombie.setNoAi(true);
                    zombie.setPersistenceRequired();
                    zombie.setAttached(MeowVariants.VARIANT, MeowVariants.id("zombie/cave/hornik"));
                    level.addFreshEntity(zombie);
                    miners.add(zombie.getUUID());
                }
            });
            context.waitFor(client -> client.level.getEntitiesOfClass(Zombie.class, client.player.getBoundingBox().inflate(10)).size() == 5, 20 * 30);
            context.waitTicks(40);

            for (var way : WAYS) {
                Map<UUID, Identifier> wear = new HashMap<>();
                if (!way.equals("ted"))
                    for (int i = 0; i < 5; i++)
                        wear.put(miners.get(i), Identifier.fromNamespaceAndPath("meow_variants_test", "entity/navrh/" + way + "/" + i));
                VariantExtras.override = entity -> wear.get(entity.getUUID());
                face(world, miners, 160);
                lights(world, true);
                context.waitTicks(30);
                context.takeScreenshot(TestScreenshotOptions.of("navrh-" + way + "-zepredu").withSize(1600, 900));
                face(world, miners, -25);
                context.waitTicks(10);
                face(world, miners, -25);
                context.waitTicks(20);
                context.takeScreenshot(TestScreenshotOptions.of("navrh-" + way + "-zezadu").withSize(1600, 900));
                face(world, miners, 160);
                context.waitTicks(10);
                face(world, miners, 160);
                lights(world, false);
                context.waitTicks(30);
                context.takeScreenshot(TestScreenshotOptions.of("navrh-" + way + "-noc").withSize(1600, 900));
            }
            VariantExtras.override = null;
        }
        context.runOnClient(client -> { if (client.gui.hud.isHidden()) client.gui.hud.toggle(); });
    }

    /** Day on the stage (hidden light blocks under the roof) or the dark of a cave. */
    private static void lights(TestSingleplayerContext world, boolean on) {
        world.getServer().runCommand("execute as @a at @s run fill ~-8 ~4 ~-2 ~8 ~5 ~7 "
            + (on ? "minecraft:light[level=15] replace minecraft:air" : "minecraft:air replace minecraft:light"));
    }

    /** Turns every miner (no AI) to the same direction, body and head. */
    private static void face(TestSingleplayerContext world, List<UUID> miners, float yaw) {
        world.getServer().runOnServer(minecraft -> {
            var level = minecraft.overworld();
            for (var id : miners) {
                var zombie = level.getEntity(id);
                if (zombie == null) continue;
                zombie.snapTo(zombie.getX(), zombie.getY(), zombie.getZ(), yaw, 0);
                zombie.setYHeadRot(yaw);
                ((Zombie) zombie).setYBodyRot(yaw);
            }
        });
    }
}
