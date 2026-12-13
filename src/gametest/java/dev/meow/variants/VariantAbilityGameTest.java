package dev.meow.variants;

import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.AreaEffectCloud;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.monster.Creeper;
import net.minecraft.world.entity.monster.zombie.Zombie;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** What looks do besides looking different: abilities, extra loot and sounds. */
public final class VariantAbilityGameTest {
    @GameTest
    public void everyAbilityAndSoundIsKnown(GameTestHelper test) {
        var registry = test.getLevel().registryAccess().lookupOrThrow(MeowVariants.VARIANTS);
        int withAbilities = 0;
        for (var variant : registry.listElements().toList()) {
            var id = variant.key().identifier();
            for (var ability : variant.value().abilities())
                test.assertTrue(VariantAbilities.exists(ability), id + " names an unknown ability " + ability);
            if (!variant.value().abilities().isEmpty()) withAbilities++;
            test.assertTrue(variant.value().sounds().flatMap(VariantSounds::hurt).isPresent(), id + " has no hurt sound");
        }
        test.assertValueEqual(withAbilities, 48, "looks with an ability");
        test.succeed();
    }

    @GameTest
    public void creeperDropsWhatItIsMadeOf(GameTestHelper test) {
        var creeper = wearing(test, EntityTypes.CREEPER, "creeper/desert/obri_kaktus", new BlockPos(2, 2, 2));
        creeper.kill(test.getLevel());
        test.assertTrue(items(test, creeper.position(), Items.CACTUS), "the cactus creeper dropped no cactus");
        var tower = wearing(test, EntityTypes.CREEPER, "creeper/badlands/skalni_vez", new BlockPos(5, 2, 5));
        tower.kill(test.getLevel());
        test.assertTrue(items(test, tower.position(), Items.GOLD_NUGGET), "the rock tower dropped no gold");
        test.succeed();
    }

    @GameTest
    public void everyLookDropsSomethingOfItsOwn(GameTestHelper test) {
        var loot = test.getLevel().getServer().reloadableRegistries();
        for (var variant : test.getLevel().registryAccess().lookupOrThrow(MeowVariants.VARIANTS).listElements().toList()) {
            var table = variant.value().lootTable();
            test.assertTrue(table.isPresent(), variant.key().identifier() + " has no loot of its own");
            test.assertTrue(loot.getLootTable(table.get()) != net.minecraft.world.level.storage.loot.LootTable.EMPTY, table.get().identifier() + " is missing");
        }
        var zombie = wearing(test, EntityTypes.ZOMBIE, "zombie/snowy/zavaty", new BlockPos(2, 2, 2));
        zombie.kill(test.getLevel());
        test.assertTrue(items(test, zombie.position(), Items.SNOWBALL), "the snowed-in zombie dropped no snowballs");
        var skeleton = wearing(test, EntityTypes.SKELETON, "skeleton/cave/krystalovy", new BlockPos(5, 2, 2));
        skeleton.kill(test.getLevel());
        test.assertTrue(items(test, skeleton.position(), Items.AMETHYST_SHARD), "the crystal skeleton dropped no amethyst");
        var enderman = wearing(test, EntityTypes.ENDERMAN, "enderman/warped/s_vyhonky", new BlockPos(2, 2, 5));
        enderman.kill(test.getLevel());
        test.assertTrue(items(test, enderman.position(), Items.TWISTING_VINES), "the sprouting enderman dropped no vines");
        test.succeed();
    }

    @GameTest
    public void recipeViewersSeeEveryBundledLook(GameTestHelper test) {
        var looks = LookCatalog.looks();
        test.assertValueEqual(looks.size(), 51, "bundled looks");
        var names = new java.util.HashMap<String, com.google.gson.JsonObject>();
        for (var language : java.util.List.of("en_us", "cs_cz")) {
            var file = net.fabricmc.loader.api.FabricLoader.getInstance().getModContainer(MeowVariants.MOD_ID).orElseThrow()
                .findPath("assets/meow_variants/lang/" + language + ".json").orElseThrow();
            try (var reader = java.nio.file.Files.newBufferedReader(file)) {
                names.put(language, com.google.gson.JsonParser.parseReader(reader).getAsJsonObject());
            } catch (java.io.IOException exception) {
                throw new IllegalStateException(exception);
            }
        }
        for (var look : looks) {
            test.assertTrue(!look.drops().isEmpty(), look.id() + " shows no drops");
            for (var drop : look.drops())
                for (var item : drop.items())
                    test.assertTrue(net.minecraft.core.registries.BuiltInRegistries.ITEM.containsKey(item), look.id() + " drops an unknown item " + item);
            for (var ability : look.abilities())
                for (var language : names.entrySet())
                    test.assertTrue(language.getValue().has("meow_variants.ability." + ability.getPath()), look.id() + ": " + ability + " has no name in " + language.getKey());
        }
        var guardian = looks.stream().filter(look -> look.id().getPath().equals("enderman/desert/strazce_hrobky")).findFirst().orElseThrow();
        test.assertValueEqual(guardian.drops().getFirst().items().getFirst().getPath(), "enchanted_book", "the tomb guardian's book");
        test.assertValueEqual(guardian.drops().getFirst().chance(), 0.03F, "the tomb guardian's book chance");
        test.succeed();
    }

    @GameTest(maxTicks = 120)
    public void explodingCreeperLeavesItsDust(GameTestHelper test) {
        var creeper = wearing(test, EntityTypes.CREEPER, "creeper/badlands/vrstveny", new BlockPos(4, 2, 4));
        var where = creeper.position();
        creeper.ignite();
        test.succeedWhen(() -> {
            test.assertTrue(creeper.isRemoved(), "not exploded yet");
            test.assertTrue(!test.getLevel().getEntitiesOfClass(AreaEffectCloud.class, new AABB(where, where).inflate(3)).isEmpty(), "no dust cloud");
        });
    }

    @GameTest
    public void frostZombieFreezesWhatItHits(GameTestHelper test) {
        var level = test.getLevel();
        var zombie = wearing(test, EntityTypes.ZOMBIE, "zombie/snowy/ledovec", new BlockPos(2, 2, 2));
        var pig = test.spawn(EntityTypes.PIG, new BlockPos(3, 2, 2));
        pig.hurtServer(level, level.damageSources().mobAttack(zombie), 1);
        test.assertTrue(pig.getTicksFrozen() > pig.getTicksRequiredToFreeze(), "the pig did not freeze");
        test.succeed();
    }

    @GameTest
    public void pharaohCallsItsGuardsOnce(GameTestHelper test) {
        var level = test.getLevel();
        var pharaoh = wearing(test, EntityTypes.ZOMBIE, "zombie/mummy/faraon", new BlockPos(4, 2, 4));
        var area = new AABB(pharaoh.blockPosition()).inflate(6);
        pharaoh.hurtServer(level, level.damageSources().generic(), 1);
        pharaoh.hurtServer(level, level.damageSources().generic(), 1);
        var guards = level.getEntitiesOfClass(Zombie.class, area, zombie -> zombie != pharaoh);
        test.assertValueEqual(guards.size(), 2, "guards");
        for (var guard : guards)
            test.assertValueEqual(guard.getAttached(MeowVariants.VARIANT), MeowVariants.id("zombie/mummy/mumie"), "guard look");
        test.succeed();
    }

    @GameTest
    public void swimmersAndHeavyOnesGetTheirBodies(GameTestHelper test) {
        var creeper = wearing(test, EntityTypes.CREEPER, "creeper/swamp/bahenni", new BlockPos(2, 2, 2));
        test.assertValueEqual(creeper.getAttributeValue(Attributes.WATER_MOVEMENT_EFFICIENCY), 1.0, "swimming");
        var spider = wearing(test, EntityTypes.SPIDER, "spider/desert/oblazkovy", new BlockPos(5, 2, 5));
        test.assertValueEqual(spider.getAttributeValue(Attributes.KNOCKBACK_RESISTANCE), 1.0, "knockback resistance");
        var plain = wearing(test, EntityTypes.CREEPER, "creeper/swamp/kura_mangrovu", new BlockPos(2, 2, 5));
        test.assertValueEqual(plain.getAttributeValue(Attributes.WATER_MOVEMENT_EFFICIENCY), 0.0, "an ordinary creeper swimming");
        test.succeed();
    }

    /** A mob wearing the look from the start, so the picker leaves it alone. */
    private static <T extends Mob> T wearing(GameTestHelper test, EntityType<T> type, String look, BlockPos relative) {
        var mob = type.create(test.getLevel(), EntitySpawnReason.MOB_SUMMONED);
        mob.setAttached(MeowVariants.VARIANT, MeowVariants.id(look));
        mob.setPos(Vec3.atBottomCenterOf(test.absolutePos(relative)));
        test.getLevel().addFreshEntity(mob);
        return mob;
    }

    private static boolean items(GameTestHelper test, Vec3 where, net.minecraft.world.item.Item item) {
        return !test.getLevel().getEntitiesOfClass(ItemEntity.class, new AABB(where, where).inflate(3), entity -> entity.getItem().is(item)).isEmpty();
    }
}
