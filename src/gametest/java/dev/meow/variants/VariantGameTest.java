package dev.meow.variants;

import dev.meow.variants.condition.PlaceConditions;
import java.util.Optional;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.commands.FillBiomeCommand;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.animal.cow.Cow;
import net.minecraft.world.entity.monster.Creeper;
import net.minecraft.world.entity.monster.zombie.Zombie;
import net.minecraft.world.entity.variant.SpawnContext;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

public final class VariantGameTest {
    @GameTest
    public void shippedVariantsLoad(GameTestHelper test) {
        var registry = test.getLevel().registryAccess().lookupOrThrow(MeowVariants.VARIANTS);
        test.assertValueEqual(registry.size(), 24, "shipped variants");
        registry.listElements().forEach(variant -> test.assertTrue(variant.value().entities().size() > 0,
            variant.key().identifier() + " names no mob"));
        test.succeed();
    }

    @GameTest
    public void biomeDecidesTheLook(GameTestHelper test) {
        var pos = test.absolutePos(new BlockPos(1, 40, 1));
        var level = test.getLevel();
        var original = level.getBiome(pos);
        try {
            biome(test, pos, Biomes.DESERT);
            expect(test, new Creeper(EntityTypes.CREEPER, level), pos, "creeper/desert");
            biome(test, pos, Biomes.SNOWY_PLAINS);
            expect(test, new Zombie(EntityTypes.ZOMBIE, level), pos, "zombie/snowy");
            expect(test, new Creeper(EntityTypes.CREEPER, level), pos, "creeper/snowy");
            biome(test, pos, Biomes.PLAINS);
            expect(test, new Creeper(EntityTypes.CREEPER, level), pos, "none");
        } finally {
            FillBiomeCommand.fill(level, pos.offset(-7, -7, -7), pos.offset(7, 7, 7), original);
        }
        test.succeed();
    }

    @GameTest
    public void deepUnderRoofBeatsBiome(GameTestHelper test) {
        var level = test.getLevel();
        // The cave look needs depth, so the mob is placed in a sealed stone pocket far below the test.
        var pos = new BlockPos(test.absolutePos(BlockPos.ZERO).getX(), level.getMinY() + 6, test.absolutePos(BlockPos.ZERO).getZ());
        test.assertTrue(pos.getY() <= 8, "the test world has no room below y 8");
        var original = level.getBiome(pos);
        var above = level.getBlockState(pos.above(2));
        try {
            FillBiomeCommand.fill(level, pos.offset(-7, -4, -7), pos.offset(7, 7, 7),
                level.registryAccess().lookupOrThrow(Registries.BIOME).getOrThrow(Biomes.DESERT));
            level.setBlockAndUpdate(pos.above(2), Blocks.STONE.defaultBlockState());
            expect(test, new Creeper(EntityTypes.CREEPER, level), pos, "creeper/cave");
            level.setBlockAndUpdate(pos.above(2), Blocks.AIR.defaultBlockState());
            boolean open = level.canSeeSky(pos);
            expect(test, new Creeper(EntityTypes.CREEPER, level), pos, open ? "creeper/desert" : "creeper/cave");
        } finally {
            level.setBlockAndUpdate(pos.above(2), above);
            FillBiomeCommand.fill(level, pos.offset(-7, -4, -7), pos.offset(7, 7, 7), original);
        }
        test.succeed();
    }

    @GameTest
    public void heightAndSkyConditions(GameTestHelper test) {
        var level = test.getLevel();
        var pos = test.absolutePos(new BlockPos(1, 40, 1));
        var here = SpawnContext.create(level, pos);
        test.assertTrue(new PlaceConditions.Height(Optional.of(pos.getY()), Optional.of(pos.getY())).test(here), "height at the mob");
        test.assertFalse(new PlaceConditions.Height(Optional.of(pos.getY() + 1), Optional.empty()).test(here), "height above the mob");
        test.assertFalse(new PlaceConditions.Height(Optional.empty(), Optional.of(pos.getY() - 1)).test(here), "height below the mob");
        var sky = new PlaceConditions.Sky(level.canSeeSky(pos));
        test.assertTrue(sky.test(here), "sky as the level reports it");
        test.assertFalse(new PlaceConditions.Not(sky).test(here), "not");
        test.succeed();
    }

    @GameTest
    public void mobsWithoutVariantsStayUntouched(GameTestHelper test) {
        var cow = new Cow(EntityTypes.COW, test.getLevel());
        place(test, cow, test.absolutePos(new BlockPos(1, 40, 1)));
        test.assertFalse(cow.hasAttached(MeowVariants.VARIANT), "a cow has no variants and must carry no data");
        cow.discard();
        test.succeed();
    }

    private static void biome(GameTestHelper test, BlockPos pos, ResourceKey<Biome> biome) {
        var level = test.getLevel();
        FillBiomeCommand.fill(level, pos.offset(-7, -7, -7), pos.offset(7, 7, 7),
            level.registryAccess().lookupOrThrow(Registries.BIOME).getOrThrow(biome));
    }

    private static void expect(GameTestHelper test, Mob mob, BlockPos pos, String look) {
        place(test, mob, pos);
        Identifier worn = mob.getAttached(MeowVariants.VARIANT);
        mob.discard();
        test.assertValueEqual(worn, MeowVariants.id(look), mob.getType().toShortString() + " at " + pos);
    }

    private static void place(GameTestHelper test, Mob mob, BlockPos pos) {
        mob.setPos(Vec3.atBottomCenterOf(pos));
        mob.setNoAi(true);
        test.getLevel().addFreshEntity(mob);
    }
}
