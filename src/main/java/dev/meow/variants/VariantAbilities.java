package dev.meow.variants;

import java.util.HashMap;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.AreaEffectCloud;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.item.FallingBlockEntity;
import net.minecraft.world.entity.monster.Creeper;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.throwableitemprojectile.Snowball;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.PointedDripstoneBlock;
import net.minecraft.world.level.block.SnowLayerBlock;
import net.minecraft.world.level.block.state.properties.SpeleothemThickness;
import net.minecraft.world.level.gamerules.GameRules;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.EntityHitResult;

/**
 * What a look can do besides looking different, named in the variant's {@code abilities}. Each ability reacts to
 * one or more moments: the mob coming into the world, every tick, its melee hit, being hurt, or (creepers) its
 * explosion. Strength: noticeable, effects of level II for 5–8 seconds.
 */
public final class VariantAbilities {
    /** One ability; it only overrides the moments it cares about. */
    public interface Ability {
        /** Each time the mob is loaded: attribute changes are transient and put back here. */
        default void load(Mob mob) {
        }

        /** Every server tick while the mob is loaded. */
        default void tick(Mob mob, ServerLevel level) {
        }

        /** The mob hit {@code target}, in melee or with something it shot. */
        default void hit(Mob mob, LivingEntity target, ServerLevel level) {
        }

        /** The mob was hurt. */
        default void hurt(Mob mob, DamageSource source, ServerLevel level) {
        }

        /** The creeper has just exploded (it is already gone). */
        default void explode(Creeper creeper, ServerLevel level) {
        }

        /** Whether {@link #tick} does anything, so only those mobs are ticked. */
        default boolean ticks() {
            return false;
        }
    }

    private static final Map<Identifier, Ability> ABILITIES = new HashMap<>();
    private static final net.minecraft.tags.TagKey<net.minecraft.world.level.biome.Biome> JUNGLE =
        net.minecraft.tags.TagKey.create(net.minecraft.core.registries.Registries.BIOME, MeowVariants.id("jungle"));
    private static final net.minecraft.tags.TagKey<net.minecraft.world.level.biome.Biome> WARPED =
        net.minecraft.tags.TagKey.create(net.minecraft.core.registries.Registries.BIOME, MeowVariants.id("warped"));
    /** Where each ticking mob stood a tick ago, to notice a teleport. */
    private static final Map<Mob, net.minecraft.world.phys.Vec3> LAST = new java.util.WeakHashMap<>();

    private VariantAbilities() {
    }

    public static Ability get(Identifier id) {
        return ABILITIES.get(id);
    }

    public static boolean exists(Identifier id) {
        return ABILITIES.containsKey(id);
    }

    private static void register(String name, Ability ability) {
        ABILITIES.put(MeowVariants.id(name), ability);
    }

    static {
        // ---- Creepers: what their explosion leaves behind ----
        register("cactus_bloom", new Ability() {
            @Override
            public void explode(Creeper creeper, ServerLevel level) {
                var random = creeper.getRandom();
                var centre = creeper.blockPosition();
                for (int tries = 0, grown = 0; tries < 40 && grown < 4; tries++) {
                    var ground = level.getHeightmapPos(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING,
                        centre.offset(random.nextInt(9) - 4, 0, random.nextInt(9) - 4));
                    if (Math.abs(ground.getY() - centre.getY()) > 4 || !level.getBlockState(ground.below()).is(BlockTags.SAND)) continue;
                    int height = 1 + random.nextInt(3);
                    for (int i = 0; i < height; i++) {
                        var pos = ground.above(i);
                        if (!level.getBlockState(pos).isAir() || !Blocks.CACTUS.defaultBlockState().canSurvive(level, pos)) break;
                        level.setBlockAndUpdate(pos, Blocks.CACTUS.defaultBlockState());
                    }
                    grown++;
                }
            }
        });
        register("sand_slide", new Ability() {
            @Override
            public void explode(Creeper creeper, ServerLevel level) {
                var centre = creeper.blockPosition();
                if (level.getGameRules().get(GameRules.MOB_GRIEFING))
                    for (var pos : BlockPos.betweenClosed(centre.offset(-2, -2, -2), centre.offset(2, 0, 2)))
                        if (level.getBlockState(pos).isAir() && pos.distSqr(centre) <= 6 && creeper.getRandom().nextFloat() < 0.6F)
                            level.setBlockAndUpdate(pos, Blocks.SAND.defaultBlockState());
                around(creeper, level, 4, target -> effect(target, MobEffects.SLOWNESS, 6, 1));
            }
        });
        register("dust_cloud", new Ability() {
            @Override
            public void explode(Creeper creeper, ServerLevel level) {
                cloud(creeper, level, MobEffects.BLINDNESS, 5, 0);
            }
        });
        register("avalanche", new Ability() {
            @Override
            public void explode(Creeper creeper, ServerLevel level) {
                var centre = creeper.blockPosition();
                for (var pos : BlockPos.betweenClosed(centre.offset(-3, -2, -3), centre.offset(3, 2, 3))) {
                    if (pos.distSqr(centre) > 10 || !level.getBlockState(pos).isAir()) continue;
                    var snow = Blocks.SNOW.defaultBlockState().setValue(SnowLayerBlock.LAYERS, 1 + creeper.getRandom().nextInt(2));
                    if (snow.canSurvive(level, pos)) level.setBlockAndUpdate(pos.immutable(), snow);
                }
                around(creeper, level, 4, target -> effect(target, MobEffects.SLOWNESS, 6, 1));
            }
        });
        register("icicle_burst", new Ability() {
            @Override
            public void explode(Creeper creeper, ServerLevel level) {
                around(creeper, level, 5, target -> {
                    target.hurtServer(level, level.damageSources().mobAttack(creeper), 4);
                    effect(target, MobEffects.SLOWNESS, 5, 1);
                });
            }
        });
        register("shard_burst", new Ability() {
            @Override
            public void explode(Creeper creeper, ServerLevel level) {
                around(creeper, level, 5, target -> target.hurtServer(level, level.damageSources().mobAttack(creeper), 4));
            }
        });
        register("root_snare", new Ability() {
            @Override
            public void explode(Creeper creeper, ServerLevel level) {
                around(creeper, level, 5, target -> effect(target, MobEffects.SLOWNESS, 6, 1));
            }
        });
        register("falling_stalactites", new Ability() {
            @Override
            public void explode(Creeper creeper, ServerLevel level) {
                var tip = Blocks.POINTED_DRIPSTONE.defaultBlockState()
                    .setValue(PointedDripstoneBlock.TIP_DIRECTION, Direction.DOWN).setValue(PointedDripstoneBlock.THICKNESS, SpeleothemThickness.TIP);
                for (var player : level.getEntitiesOfClass(Player.class, new AABB(creeper.blockPosition()).inflate(8))) {
                    if (player.isSpectator() || player.isCreative()) continue;
                    var pos = player.blockPosition().above(2);
                    int up = 0;
                    while (up < 12 && level.getBlockState(pos.above()).isAir()) {
                        pos = pos.above();
                        up++;
                    }
                    if (!level.getBlockState(pos).isAir()) continue;
                    var falling = FallingBlockEntity.fall(level, pos, tip);
                    falling.setHurtsEntities(2, 8);
                    falling.disableDrop();
                }
            }
        });

        // ---- How they move ----
        register("climber", new Ability() {
            @Override
            public void tick(Mob mob, ServerLevel level) {
                if (mob.horizontalCollision && mob.getTarget() != null && !mob.isInWater()) {
                    var motion = mob.getDeltaMovement();
                    mob.setDeltaMovement(motion.x, 0.2, motion.z);
                    mob.resetFallDistance();
                }
            }

            @Override
            public boolean ticks() {
                return true;
            }
        });
        register("springy", new Ability() {
            @Override
            public void load(Mob mob) {
                modify(mob, Attributes.STEP_HEIGHT, "springy_step", 1.4);
                modify(mob, Attributes.SAFE_FALL_DISTANCE, "springy_fall", 3);
            }
        });
        register("swimmer", new Ability() {
            @Override
            public void load(Mob mob) {
                modify(mob, Attributes.WATER_MOVEMENT_EFFICIENCY, "swimmer", 1);
                modify(mob, Attributes.OXYGEN_BONUS, "swimmer_breath", 1000);
            }
        });

        // ---- Zombies: their hits and their tricks ----
        register("freezing_hit", new Ability() {
            @Override
            public void hit(Mob mob, LivingEntity target, ServerLevel level) {
                if (target.canFreeze()) target.setTicksFrozen(Math.max(target.getTicksFrozen(), target.getTicksRequiredToFreeze() + 280));
            }
        });
        register("slowing_hit", onHit(MobEffects.SLOWNESS, 6, 1));
        register("hunger_hit", onHit(MobEffects.HUNGER, 8, 1));
        register("uppercut", new Ability() {
            @Override
            public void hit(Mob mob, LivingEntity target, ServerLevel level) {
                target.push(0, 0.7, 0);
                target.needsSync = true;
            }
        });
        register("snowballs", new Ability() {
            @Override
            public void tick(Mob mob, ServerLevel level) {
                var target = mob.getTarget();
                if (target == null || mob.tickCount % 50 != 0 || mob.getRandom().nextFloat() > 0.6F) return;
                double distance = mob.distanceToSqr(target);
                if (distance < 9 || distance > 196 || !mob.hasLineOfSight(target)) return;
                var ball = new Snowball(level, mob, new ItemStack(Items.SNOWBALL)) {
                    @Override
                    protected void onHitEntity(EntityHitResult hit) {
                        super.onHitEntity(hit);
                        if (hit.getEntity() instanceof LivingEntity living) effect(living, MobEffects.SLOWNESS, 5, 1);
                    }
                };
                double dx = target.getX() - mob.getX(), dz = target.getZ() - mob.getZ();
                double dy = target.getY(0.33) - ball.getY() + Math.sqrt(dx * dx + dz * dz) * 0.2;
                ball.shoot(dx, dy, dz, 1.4F, 4);
                level.addFreshEntity(ball);
                mob.playSound(net.minecraft.sounds.SoundEvents.SNOWBALL_THROW, 0.8F, 0.6F);
            }

            @Override
            public boolean ticks() {
                return true;
            }
        });
        register("shade_healing", new Ability() {
            @Override
            public void tick(Mob mob, ServerLevel level) {
                if (mob.tickCount % 50 != 0 || mob.getHealth() >= mob.getMaxHealth()) return;
                boolean sun = level.isBrightOutside() && level.canSeeSky(mob.blockPosition());
                if (!sun) mob.heal(1);
            }

            @Override
            public boolean ticks() {
                return true;
            }
        });
        register("reed_hiding", hiding(6, (mob, level) -> {
            var feet = level.getBlockState(mob.blockPosition());
            return mob.isInWater() || feet.is(Blocks.SUGAR_CANE) || feet.is(Blocks.TALL_GRASS) || feet.is(Blocks.SHORT_GRASS)
                || feet.is(Blocks.SEAGRASS) || feet.is(Blocks.TALL_SEAGRASS);
        }));
        register("tunneller", new Ability() {
            @Override
            public void tick(Mob mob, ServerLevel level) {
                var target = mob.getTarget();
                if (target == null || mob.tickCount % 20 != 0 || !mob.horizontalCollision || !level.getGameRules().get(GameRules.MOB_GRIEFING)) return;
                var facing = Direction.getApproximateNearest(target.getX() - mob.getX(), 0, target.getZ() - mob.getZ());
                var front = mob.blockPosition().relative(facing);
                for (var pos : new BlockPos[] {front, front.above()}) {
                    var state = level.getBlockState(pos);
                    float hardness = state.getDestroySpeed(level, pos);
                    if (!state.isAir() && hardness >= 0 && hardness <= 3 && state.getFluidState().isEmpty())
                        level.destroyBlock(pos, true, mob);
                }
            }

            @Override
            public boolean ticks() {
                return true;
            }
        });
        register("call_guards", new Ability() {
            private static final String CALLED = "meow_variants.guards_called";

            @Override
            public void hurt(Mob mob, DamageSource source, ServerLevel level) {
                if (mob.isDeadOrDying() || mob.entityTags().contains(CALLED)) return;
                mob.addTag(CALLED);
                for (int i = 0; i < 2; i++) {
                    var guard = net.minecraft.world.entity.EntityTypes.ZOMBIE.create(level, EntitySpawnReason.MOB_SUMMONED);
                    if (guard == null) continue;
                    guard.setAttached(MeowVariants.VARIANT, MeowVariants.id("zombie/mummy/mumie"));
                    guard.snapTo(mob.getX() + (i == 0 ? 1.5 : -1.5), mob.getY(), mob.getZ(), mob.getYRot(), 0);
                    if (source.getEntity() instanceof LivingEntity attacker) guard.setTarget(attacker);
                    level.addFreshEntity(guard);
                }
            }
        });
    }

    /** Invisible while {@code cover} holds and no player is within {@code near} blocks. */
    static {
        // ---- Skeletons ----
        register("thorns", new Ability() {
            @Override
            public void hurt(Mob mob, DamageSource source, ServerLevel level) {
                if (source.getDirectEntity() instanceof LivingEntity attacker && attacker == source.getEntity() && attacker != mob)
                    attacker.hurtServer(level, level.damageSources().thorns(mob), 4);
            }
        });
        register("sun_proof", new Ability() {
            @Override
            public void tick(Mob mob, ServerLevel level) {
                if (mob.isOnFire() && !mob.isInLava() && level.isBrightOutside() && level.canSeeSky(mob.blockPosition())
                    && !level.getBlockState(mob.blockPosition()).is(BlockTags.FIRE))
                    mob.clearFire();
            }

            @Override
            public boolean ticks() {
                return true;
            }
        });
        register("blinding_hit", onHit(MobEffects.BLINDNESS, 5, 0));
        register("marking_hit", onHit(MobEffects.GLOWING, 8, 0));
        register("quick_draw", new Ability() {
            @Override
            public void tick(Mob mob, ServerLevel level) {
                var target = mob.getTarget();
                if (target == null || mob.tickCount % 60 != 30 || !(mob instanceof net.minecraft.world.entity.monster.RangedAttackMob archer)) return;
                if (mob.distanceToSqr(target) < 225 && mob.hasLineOfSight(target) && mob.isHolding(Items.BOW))
                    archer.performRangedAttack(target, 1);
            }

            @Override
            public boolean ticks() {
                return true;
            }
        });
        register("war_cry", new Ability() {
            private static final String CRIED = "meow_variants.war_cry";

            @Override
            public void hit(Mob mob, LivingEntity target, ServerLevel level) {
                if (mob.entityTags().contains(CRIED)) return;
                mob.addTag(CRIED);
                for (var ally : level.getEntitiesOfClass(net.minecraft.world.entity.monster.Monster.class, mob.getBoundingBox().inflate(10), LivingEntity::isAlive))
                    ally.addEffect(new MobEffectInstance(MobEffects.STRENGTH, 160, 0));
                mob.playSound(net.minecraft.sounds.SoundEvents.RAVAGER_ROAR, 0.6F, 1.6F);
            }
        });
        register("jungle_camouflage", hiding(8, (mob, level) -> level.getBiome(mob.blockPosition()).is(JUNGLE)));
    }

    static {
        // ---- Spiders ----
        register("knockback_proof", new Ability() {
            @Override
            public void load(Mob mob) {
                modify(mob, Attributes.KNOCKBACK_RESISTANCE, "heavy", 1);
            }
        });
        register("strong_bite", new Ability() {
            @Override
            public void load(Mob mob) {
                modify(mob, Attributes.ATTACK_DAMAGE, "strong_bite", 4);
            }
        });
        register("strong_poison", onHit(MobEffects.POISON, 5, 1));
        register("sand_hiding", hiding(6, (mob, level) -> level.getBlockState(mob.blockPosition().below()).is(BlockTags.SAND)));
        register("mud_hiding", hiding(6, (mob, level) -> mob.isInWater() || level.getBlockState(mob.blockPosition().below()).is(Blocks.MUD)
            || level.getBlockState(mob.blockPosition()).is(Blocks.MUD)));
        register("ice_skater", new Ability() {
            @Override
            public void tick(Mob mob, ServerLevel level) {
                if (mob.tickCount % 10 != 0) return;
                var ground = level.getBlockState(mob.blockPosition().below());
                var feet = level.getBlockState(mob.blockPosition());
                boolean slippery = ground.is(BlockTags.ICE) || ground.is(BlockTags.SNOW) || feet.is(Blocks.SNOW);
                var speed = mob.getAttribute(Attributes.MOVEMENT_SPEED);
                if (speed == null) return;
                if (slippery) speed.addOrUpdateTransientModifier(new AttributeModifier(MeowVariants.id("ice_skater"), 0.4, AttributeModifier.Operation.ADD_MULTIPLIED_BASE));
                else speed.removeModifier(MeowVariants.id("ice_skater"));
            }

            @Override
            public boolean ticks() {
                return true;
            }
        });
        register("frog_leap", new Ability() {
            @Override
            public void tick(Mob mob, ServerLevel level) {
                var target = mob.getTarget();
                if (target == null || !mob.onGround() || mob.tickCount % 40 != 0) return;
                double dx = target.getX() - mob.getX(), dz = target.getZ() - mob.getZ(), distance = Math.sqrt(dx * dx + dz * dz);
                if (distance < 3 || distance > 9 || !mob.hasLineOfSight(target)) return;
                mob.setDeltaMovement(dx / distance * 0.9, 0.55, dz / distance * 0.9);
                mob.needsSync = true;
                mob.playSound(net.minecraft.sounds.SoundEvents.FROG_LONG_JUMP, 0.8F, 1);
            }

            @Override
            public boolean ticks() {
                return true;
            }
        });
        register("water_walker", new Ability() {
            @Override
            public void load(Mob mob) {
                modify(mob, Attributes.WATER_MOVEMENT_EFFICIENCY, "water_walker", 1);
            }

            @Override
            public void tick(Mob mob, ServerLevel level) {
                if (!mob.isInWater()) return;
                var motion = mob.getDeltaMovement();
                // Stays on the surface: pushed up while in the water, as a strider is on lava.
                mob.setDeltaMovement(motion.x, Math.max(motion.y, 0.12), motion.z);
                mob.resetFallDistance();
            }

            @Override
            public boolean ticks() {
                return true;
            }
        });
    }

    static {
        // ---- Endermen ----
        register("nausea_hit", onHit(MobEffects.NAUSEA, 7, 0));
        register("wither_hit", onHit(MobEffects.WITHER, 6, 0));
        register("guardian_stare", new Ability() {
            @Override
            public void tick(Mob mob, ServerLevel level) {
                if (mob.tickCount % 10 != 0) return;
                for (var player : level.getEntitiesOfClass(Player.class, mob.getBoundingBox().inflate(16), Player::isAlive)) {
                    if (player.isCreative() || player.isSpectator() || player.getItemBySlot(net.minecraft.world.entity.EquipmentSlot.HEAD).is(Items.CARVED_PUMPKIN)) continue;
                    var look = player.getViewVector(1).normalize();
                    var toEyes = new net.minecraft.world.phys.Vec3(mob.getX() - player.getX(), mob.getEyeY() - player.getEyeY(), mob.getZ() - player.getZ());
                    double distance = toEyes.length();
                    if (look.dot(toEyes.normalize()) > 1 - 0.025 / distance && player.hasLineOfSight(mob))
                        player.addEffect(new MobEffectInstance(MobEffects.BLINDNESS, 80, 0));
                }
            }

            @Override
            public boolean ticks() {
                return true;
            }
        });
        register("frost_trail", new Ability() {
            @Override
            public void tick(Mob mob, ServerLevel level) {
                var now = mob.position();
                var before = LAST.put(mob, now);
                if (before == null || before.distanceToSqr(now) < 16) return;
                // Just teleported: the water round where it landed freezes and the cold slows whoever stands there.
                for (var pos : BlockPos.betweenClosed(mob.blockPosition().offset(-2, -1, -2), mob.blockPosition().offset(2, 0, 2)))
                    if (level.getBlockState(pos).is(Blocks.WATER) && level.getFluidState(pos).isSource() && level.getBlockState(pos.above()).isAir())
                        level.setBlockAndUpdate(pos.immutable(), Blocks.FROSTED_ICE.defaultBlockState());
                for (var target : level.getEntitiesOfClass(LivingEntity.class, mob.getBoundingBox().inflate(3), entity -> entity != mob && entity.isAlive()))
                    effect(target, MobEffects.SLOWNESS, 5, 0);
            }

            @Override
            public boolean ticks() {
                return true;
            }
        });
        register("warped_healing", new Ability() {
            @Override
            public void tick(Mob mob, ServerLevel level) {
                if (mob.tickCount % 50 == 0 && mob.getHealth() < mob.getMaxHealth() && level.getBiome(mob.blockPosition()).is(WARPED)) mob.heal(1);
            }

            @Override
            public boolean ticks() {
                return true;
            }
        });
        register("vine_pull", new Ability() {
            @Override
            public void tick(Mob mob, ServerLevel level) {
                var target = mob.getTarget();
                if (target == null || mob.tickCount % 60 != 0) return;
                var pull = mob.position().subtract(target.position());
                double distance = pull.horizontalDistance();
                if (distance < 3 || distance > 6 || !mob.hasLineOfSight(target)) return;
                target.push(pull.x / distance * 0.8, 0.3, pull.z / distance * 0.8);
                target.needsSync = true;
                net.minecraft.sounds.SoundEvents.WEEPING_VINES.breakSound().ifPresent(sound -> mob.playSound(sound.value(), 1, 0.7F));
            }

            @Override
            public boolean ticks() {
                return true;
            }
        });
    }

    private static Ability hiding(double near, java.util.function.BiPredicate<Mob, ServerLevel> cover) {
        return new Ability() {
            @Override
            public void tick(Mob mob, ServerLevel level) {
                if (mob.tickCount % 10 == 0 && cover.test(mob, level) && level.getNearestPlayer(mob, near) == null)
                    mob.addEffect(new MobEffectInstance(MobEffects.INVISIBILITY, 15, 0, false, false));
            }

            @Override
            public boolean ticks() {
                return true;
            }
        };
    }

    private static Ability onHit(Holder<MobEffect> effect, int seconds, int amplifier) {
        return new Ability() {
            @Override
            public void hit(Mob mob, LivingEntity target, ServerLevel level) {
                effect(target, effect, seconds, amplifier);
            }
        };
    }

    private static void effect(LivingEntity target, Holder<MobEffect> effect, int seconds, int amplifier) {
        target.addEffect(new MobEffectInstance(effect, seconds * 20, amplifier));
    }

    /** Every living thing near the creeper but itself. */
    private static void around(Creeper creeper, ServerLevel level, double radius, java.util.function.Consumer<LivingEntity> action) {
        for (var target : level.getEntitiesOfClass(LivingEntity.class, creeper.getBoundingBox().inflate(radius),
            entity -> entity != creeper && entity.isAlive() && entity.distanceToSqr(creeper) <= radius * radius && !(entity instanceof Player player && (player.isCreative() || player.isSpectator()))))
            action.accept(target);
    }

    /** A lingering cloud like the one a creeper with potion effects leaves. */
    private static void cloud(Creeper creeper, ServerLevel level, Holder<MobEffect> effect, int seconds, int amplifier) {
        var cloud = new AreaEffectCloud(level, creeper.getX(), creeper.getY(), creeper.getZ());
        cloud.setRadius(3.5F);
        cloud.setRadiusOnUse(-0.3F);
        cloud.setWaitTime(5);
        cloud.setDuration(120);
        cloud.setRadiusPerTick(-cloud.getRadius() / cloud.getDuration());
        cloud.addEffect(new MobEffectInstance(effect, seconds * 20, amplifier));
        level.addFreshEntity(cloud);
    }

    private static void modify(Mob mob, Holder<net.minecraft.world.entity.ai.attributes.Attribute> attribute, String name, double amount) {
        var instance = mob.getAttribute(attribute);
        if (instance != null)
            instance.addOrUpdateTransientModifier(new AttributeModifier(MeowVariants.id(name), amount, AttributeModifier.Operation.ADD_VALUE));
    }
}
