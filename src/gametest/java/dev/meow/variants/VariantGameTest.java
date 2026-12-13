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
import net.minecraft.world.entity.variant.StructureCheck;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.structure.BuiltinStructures;
import net.minecraft.world.phys.Vec3;

public final class VariantGameTest {
    @GameTest
    public void shippedVariantsLoad(GameTestHelper test) {
        var registry = test.getLevel().registryAccess().lookupOrThrow(MeowVariants.VARIANTS);
        test.assertValueEqual(registry.size(), 51, "shipped variants");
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
            // The zombie of the desert keeps its vanilla look (the husk is the desert's own), the mummy is only for the pyramid.
            expect(test, new Zombie(EntityTypes.ZOMBIE, level), pos, "none");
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
    public void creativeEggsHatchTheirLook(GameTestHelper test) {
        var level = test.getLevel();
        var look = MeowVariants.id("skeleton/badlands/psanec");
        var egg = VariantCreativeTab.egg(EntityTypes.SKELETON, look).orElseThrow();
        // Plains have no skeleton look of their own, so the look can only come from the egg.
        var pos = test.absolutePos(new BlockPos(1, 40, 1));
        var original = level.getBiome(pos);
        try {
            biome(test, pos, Biomes.PLAINS);
            var mob = EntityTypes.SKELETON.spawn(level, egg, null, pos, net.minecraft.world.entity.EntitySpawnReason.SPAWN_ITEM_USE, false, false);
            test.assertTrue(mob != null, "the egg spawned nothing");
            Identifier worn = mob.getAttached(MeowVariants.VARIANT);
            mob.discard();
            test.assertValueEqual(worn, look, "look from the egg");
        } finally {
            FillBiomeCommand.fill(level, pos.offset(-7, -7, -7), pos.offset(7, 7, 7), original);
        }
        test.succeed();
    }

    @GameTest
    public void aPlaceMixesItsLooks(GameTestHelper test) {
        var pos = test.absolutePos(new BlockPos(1, 40, 1));
        var level = test.getLevel();
        var original = level.getBiome(pos);
        var seen = new java.util.HashSet<Identifier>();
        try {
            biome(test, pos, Biomes.SNOWY_PLAINS);
            for (int i = 0; i < 40; i++) seen.add(expect(test, new Zombie(EntityTypes.ZOMBIE, level), pos, "zombie/snowy"));
        } finally {
            FillBiomeCommand.fill(level, pos.offset(-7, -7, -7), pos.offset(7, 7, 7), original);
        }
        // Three looks of equal priority: forty zombies all in one of them would be a broken pick, not bad luck.
        test.assertTrue(seen.size() > 1, "snowy zombies all wear " + seen);
        test.succeed();
    }

    @GameTest
    public void mummiesOnlyInThePyramid(GameTestHelper test) {
        var registry = test.getLevel().registryAccess().lookupOrThrow(MeowVariants.VARIANTS);
        var mummies = registry.listElements().filter(variant -> variant.key().identifier().getPath().startsWith("zombie/mummy/")).toList();
        test.assertValueEqual(mummies.size(), 3, "mummy looks");
        for (var mummy : mummies)
            for (var selector : mummy.value().spawnConditions().selectors())
                test.assertTrue(selector.condition().orElse(null) instanceof StructureCheck check
                        && check.requiredStructures().size() == 1
                        && check.requiredStructures().get(0).is(BuiltinStructures.DESERT_PYRAMID),
                    mummy.key().identifier() + " may show up outside the desert pyramid");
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

    /** Without Serene Seasons it is never winter, so snowy looks stay in snowy places (the server tests run without it). */
    @GameTest
    public void winterNeedsSereneSeasons(GameTestHelper test) {
        var here = SpawnContext.create(test.getLevel(), test.absolutePos(new BlockPos(1, 2, 1)));
        test.assertFalse(new PlaceConditions.Winter().test(here), "winter without Serene Seasons");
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

    @GameTest
    public void settingsDecideWhoGetsALook(GameTestHelper test) {
        var pos = test.absolutePos(new BlockPos(1, 40, 1));
        var level = test.getLevel();
        var original = level.getBiome(pos);
        var world = VariantConfig.world();
        int chance = world.lookChance;
        // Set and restored within this one call on the server thread, so other tests never see it.
        try {
            biome(test, pos, Biomes.SNOWY_PLAINS);
            world.lookChance = 0;
            expect(test, new Zombie(EntityTypes.ZOMBIE, level), pos, "none");
            world.lookChance = chance;
            world.mobs.put("minecraft:zombie", false);
            var zombie = new Zombie(EntityTypes.ZOMBIE, level);
            place(test, zombie, pos);
            test.assertFalse(zombie.hasAttached(MeowVariants.VARIANT), "a switched-off mob is left without a look, so it can get one later");
            zombie.discard();
            expect(test, new Creeper(EntityTypes.CREEPER, level), pos, "creeper/snowy");
        } finally {
            world.lookChance = chance;
            world.mobs.remove("minecraft:zombie");
            FillBiomeCommand.fill(level, pos.offset(-7, -7, -7), pos.offset(7, 7, 7), original);
        }
        test.succeed();
    }

    @GameTest
    public void glowingLooksLightUp(GameTestHelper test) {
        var registry = test.getLevel().registryAccess().lookupOrThrow(MeowVariants.VARIANTS);
        test.assertValueEqual(registry.getValue(MeowVariants.id("zombie/cave/hornik")).light(), 12, "the miner's lamp");
        long lit = registry.stream().filter(variant -> variant.light() > 0).count();
        test.assertValueEqual(lit, 6L, "looks that light up their surroundings");
        test.assertValueEqual(registry.getValue(MeowVariants.id("zombie/snowy/ledovec")).light(), 0, "a look without light");
        test.succeed();
    }

    private static void biome(GameTestHelper test, BlockPos pos, ResourceKey<Biome> biome) {
        var level = test.getLevel();
        FillBiomeCommand.fill(level, pos.offset(-7, -7, -7), pos.offset(7, 7, 7),
            level.registryAccess().lookupOrThrow(Registries.BIOME).getOrThrow(biome));
    }

    /** Places the mob and checks it wears one of the looks of the place ("creeper/desert"), or none. */
    private static Identifier expect(GameTestHelper test, Mob mob, BlockPos pos, String place) {
        place(test, mob, pos);
        Identifier worn = mob.getAttached(MeowVariants.VARIANT);
        mob.discard();
        String where = mob.getType().toShortString() + " at " + pos + " wears " + worn;
        if (place.equals("none")) test.assertValueEqual(worn, MeowVariants.NONE, where);
        else test.assertTrue(worn != null && worn.getNamespace().equals(MeowVariants.MOD_ID) && worn.getPath().startsWith(place + "/"), where + ", not one of " + place);
        return worn;
    }

    private static void place(GameTestHelper test, Mob mob, BlockPos pos) {
        mob.setPos(Vec3.atBottomCenterOf(pos));
        mob.setNoAi(true);
        test.getLevel().addFreshEntity(mob);
    }
}
