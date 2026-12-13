package dev.meow.variants;

import dev.meow.variants.client.VariantExtras;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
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
 * Kits (art/VariantKits.java): five zombie miners, one in each of the five kits, on a lit stone stage. Each must get
 * its own kit, the one with a pickaxe must hold it, and the row is photographed ({@code kity-hornika}).
 */
public final class KitClientTest implements FabricClientGameTest {
    private static final Identifier MINER = MeowVariants.id("entity/zombie/cave/hornik");

    @Override
    public void runTest(ClientGameTestContext context) {
        // One UUID per kit, so every kit is in the shot.
        List<UUID> miners = context.computeOnClient(client -> {
            var ids = new ArrayList<UUID>();
            for (int kit = 0; kit < 5; kit++) {
                var want = MINER.withSuffix("/kit_" + kit);
                UUID id;
                int tries = 0;
                do {
                    id = UUID.randomUUID();
                    if (++tries > 10_000) throw new AssertionError("The miner has no kit " + kit);
                } while (!want.equals(VariantExtras.kit(MINER, id)));
                ids.add(id);
            }
            return ids;
        });
        context.runOnClient(client -> { if (!client.gui.hud.isHidden()) client.gui.hud.toggle(); });
        try (TestSingleplayerContext world = context.worldBuilder().create()) {
            context.waitFor(client -> client.player != null && client.level != null);
            var server = world.getServer();
            server.runCommand("gamerule advance_time false");
            server.runCommand("gamerule spawn_mobs false");
            server.runCommand("time set midnight");
            server.runCommand("execute as @a at @s run fill ~-9 ~-1 ~-2 ~9 ~-1 ~10 minecraft:stone");
            server.runCommand("execute as @a at @s run fill ~-9 ~ ~8 ~9 ~5 ~8 minecraft:deepslate_tiles");
            // A roof keeps the sun off (zombies burn), hidden light blocks light the stage.
            server.runCommand("execute as @a at @s run fill ~-9 ~6 ~-3 ~9 ~6 ~10 minecraft:stone");
            server.runCommand("execute as @a at @s run fill ~-8 ~4 ~-2 ~8 ~5 ~7 minecraft:light[level=15]");
            server.runCommand("execute as @a at @s align xz run tp @s ~0.5 ~ ~0.5 0 14");
            server.runOnServer(minecraft -> {
                var player = minecraft.getPlayerList().getPlayers().getFirst();
                var level = (ServerLevel) player.level();
                var at = player.blockPosition();
                for (int i = 0; i < 5; i++) {
                    var zombie = EntityTypes.ZOMBIE.create(level, EntitySpawnReason.COMMAND);
                    zombie.setUUID(miners.get(i));
                    zombie.snapTo(at.getX() + 0.5 + (i - 2) * 1.25, at.getY(), at.getZ() + 3.8, 160, 0);
                    zombie.setYHeadRot(160);
                    zombie.setYBodyRot(160);
                    zombie.setNoAi(true);
                    zombie.setPersistenceRequired();
                    zombie.setAttached(MeowVariants.VARIANT, MeowVariants.id("zombie/cave/hornik"));
                    level.addFreshEntity(zombie);
                }
            });
            context.waitFor(client -> client.level.getEntitiesOfClass(Zombie.class, client.player.getBoundingBox().inflate(10)).size() == 5, 20 * 30);
            context.waitTicks(40);
            context.runOnClient(client -> {
                var seen = new HashSet<Object>();
                boolean holds = false;
                for (var zombie : client.level.getEntitiesOfClass(Zombie.class, client.player.getBoundingBox().inflate(10))) {
                    var pieces = VariantExtras.of(zombie);
                    if (pieces == null) throw new AssertionError("A miner has no kit");
                    seen.add(pieces);
                    holds |= VariantExtras.items(zombie, pieces) != null;
                }
                if (seen.size() != 5) throw new AssertionError("The five miners share kits: " + seen.size() + " different");
                if (!holds) throw new AssertionError("No miner carries a tool");
            });
            context.takeScreenshot(TestScreenshotOptions.of("kity-hornika").withSize(1600, 900));
        }
        context.runOnClient(client -> { if (client.gui.hud.isHidden()) client.gui.hud.toggle(); });
    }
}
