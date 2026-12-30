package dev.worldphysics;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.fabricmc.fabric.api.entity.FakePlayer;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.projectile.arrow.Arrow;
import net.minecraft.world.entity.projectile.throwableitemprojectile.Snowball;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.RotatedPillarBlock;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.ChestType;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Shapes, materials, breaking, arrows and chests of structures. */
public final class BreakTests {
    static {
        Structures.busy = Double.MAX_VALUE; // the results shall not depend on how fast the computer is
    }

    private static void fill(final GameTestHelper h, final int x1, final int y1, final int z1, final int x2, final int y2, final int z2, final Block block) {
        for (final BlockPos p : BlockPos.betweenClosed(x1, y1, z1, x2, y2, z2)) {
            h.setBlock(p.immutable(), block);
        }
    }

    private static void floor(final GameTestHelper h) {
        Check.tidy(h);
        fill(h, 0, 0, 0, 12, 0, 12, Blocks.BEDROCK);
    }

    private static List<FallingStructure> structures(final GameTestHelper h) {
        final AABB box = h.getBounds().inflate(3);
        return Structures.in(h.getLevel()).stream().filter(s -> !s.isRemoved() && box.contains(s.position())).toList();
    }

    private static int count(final GameTestHelper h, final Block block) {
        return structures(h).stream().mapToInt(s -> (int) java.util.Arrays.stream(s.states).filter(b -> b.is(block)).count()).sum();
    }

    /** Turns everything in this box into one structure. */
    private static FallingStructure loose(final GameTestHelper h, final int x1, final int y1, final int z1, final int x2, final int y2, final int z2) {
        final List<BlockPos> blocks = new ArrayList<>();
        for (final BlockPos p : BlockPos.betweenClosed(x1, y1, z1, x2, y2, z2)) {
            if (!h.getBlockState(p).isAir()) {
                blocks.add(h.absolutePos(p));
            }
        }
        return Structures.start(h.getLevel(), blocks);
    }

    private static double height(final GameTestHelper h, final FallingStructure s) {
        return s.getY() - h.absolutePos(BlockPos.ZERO).getY() - 1;
    }

    /** Slabs lie on the ground, not half a block above it. Posts lie on their side. */
    @GameTest(structure = "worldphysics:empty", maxTicks = 120, environment = "worldphysics:break", skyAccess = true)
    public void shapes(final GameTestHelper h) {
        floor(h);
        fill(h, 2, 4, 2, 4, 4, 4, Blocks.STONE_SLAB);
        fill(h, 8, 4, 3, 8, 6, 3, Blocks.OAK_FENCE);
        fill(h, 3, 4, 9, 3, 4, 9, Blocks.ANVIL);
        fill(h, 8, 4, 9, 9, 4, 9, Blocks.STONE_STAIRS);
        final FallingStructure slab = loose(h, 2, 4, 2, 4, 4, 4), post = loose(h, 8, 4, 3, 8, 6, 3), anvil = loose(h, 3, 4, 9, 3, 4, 9), stairs = loose(h, 8, 4, 9, 9, 4, 9);
        post.body.spin.set(0.8, 0, 0.3);
        h.runAtTickTime(100, () -> {
            WorldPhysics.LOGGER.info("TEST shapes: slab {} post {} tilt {} anvil {} stairs {}", height(h, slab), height(h, post), post.body.turnedOver(), height(h, anvil), height(h, stairs));
            h.assertTrue(Math.abs(height(h, slab) - 0.25) < 0.02 && slab.body.asleep(), "slab at " + height(h, slab));
            h.assertTrue(Math.abs(height(h, post) - 0.125) < 0.02 && post.body.turnedOver() > 80, "post at " + height(h, post));
            h.assertTrue(height(h, stairs) > 0.35 && height(h, stairs) < 0.5, "stairs at " + height(h, stairs));
            h.succeed();
        });
    }

    /** A little house: the windows shatter when it falls, the wood holds. Put down gently nothing breaks. */
    @GameTest(structure = "worldphysics:empty", maxTicks = 120, environment = "worldphysics:break", skyAccess = true)
    public void windows(final GameTestHelper h) {
        floor(h);
        for (final int[] at : new int[][]{{2, 1}, {8, 8}}) {
            fill(h, at[0], at[1], 4, at[0] + 2, at[1] + 2, 6, Blocks.OAK_PLANKS);
            h.setBlock(at[0] + 1, at[1] + 1, 5, Blocks.AIR);
            h.setBlock(at[0] + 1, at[1] + 1, 4, Blocks.GLASS);
            h.setBlock(at[0] + 1, at[1] + 1, 6, Blocks.GLASS_PANE);
        }
        final FallingStructure low = loose(h, 2, 1, 4, 4, 3, 6), high = loose(h, 8, 8, 4, 10, 10, 6);
        final int[] before = {26};
        for (int t = 1; t < 80; t++) {
            h.runAtTickTime(t, () -> {
                if (high.states.length != before[0]) {
                    WorldPhysics.LOGGER.info("TEST windows: {} instead of {} blocks at tick {}, {} high, speed {}, spin {}", high.states.length, before[0], h.getTick(), high.getY() - h.absolutePos(BlockPos.ZERO).getY(), high.body.velocity, high.body.spin);
                    before[0] = high.states.length;
                }
            });
        }
        h.runAtTickTime(80, () -> {
            WorldPhysics.LOGGER.info("TEST windows: low {} high {} of 26 blocks, {} parts", low.states.length, high.states.length, structures(h).size());
            // How strong glass is differs from place to place, so one of the two windows may hold.
            h.assertTrue(low.states.length == 26 && (high.states.length == 24 || high.states.length == 25) && count(h, Blocks.OAK_PLANKS) == 48 && structures(h).size() == 2, "low " + low.states.length + " high " + high.states.length + " parts " + structures(h).size());
            h.succeed();
        });
    }

    /** Beams fall across an edge: stone breaks (see often()), wood and iron do not. */
    @GameTest(structure = "worldphysics:empty", maxTicks = 120, environment = "worldphysics:break", skyAccess = true)
    public void beams(final GameTestHelper h) {
        floor(h);
        fill(h, 6, 1, 1, 6, 1, 11, Blocks.BEDROCK);
        fill(h, 2, 6, 3, 10, 6, 3, Blocks.STONE_BRICKS);
        fill(h, 2, 6, 9, 10, 6, 9, Blocks.IRON_BLOCK);
        for (int x = 2; x <= 10; x++) {
            h.setBlock(x, 6, 6, Blocks.OAK_LOG.defaultBlockState().setValue(RotatedPillarBlock.AXIS, Direction.Axis.X));
        }
        loose(h, 2, 6, 3, 10, 6, 3);
        final FallingStructure log = loose(h, 2, 6, 6, 10, 6, 6), iron = loose(h, 2, 6, 9, 10, 6, 9);
        h.runAtTickTime(90, () -> {
            final long stones = structures(h).stream().filter(s -> s.states[0].is(Blocks.STONE_BRICKS)).count();
            WorldPhysics.LOGGER.info("TEST beams: stone in {} parts, {} blocks", stones, count(h, Blocks.STONE_BRICKS));
            h.assertTrue(count(h, Blocks.STONE_BRICKS) == 9, "stone in " + stones);
            h.assertTrue(log.states.length == 9 && iron.states.length == 9, "log has " + log.states.length + ", iron " + iron.states.length);
            h.succeed();
        });
    }

    /** Glass falls on rock and on hay, and a stone falls through a glass roof. */
    @GameTest(structure = "worldphysics:empty", maxTicks = 120, environment = "worldphysics:break", skyAccess = true)
    public void fragile(final GameTestHelper h) {
        floor(h);
        h.setBlock(3, 1, 3, Blocks.HAY_BLOCK);
        h.setBlock(3, 7, 3, Blocks.GLASS);
        h.setBlock(9, 6, 3, Blocks.GLASS);
        final FallingStructure soft = loose(h, 3, 7, 3, 3, 7, 3), hard = loose(h, 9, 6, 3, 9, 6, 3);
        fill(h, 5, 1, 8, 5, 3, 10, Blocks.BEDROCK);
        fill(h, 7, 1, 8, 7, 3, 10, Blocks.BEDROCK);
        fill(h, 6, 3, 8, 6, 3, 10, Blocks.GLASS);
        h.setBlock(6, 9, 9, Blocks.STONE);
        final FallingStructure stone = loose(h, 6, 9, 9, 6, 9, 9);
        h.runAtTickTime(80, () -> {
            h.assertTrue(!soft.isRemoved() && hard.isRemoved(), "on hay " + !soft.isRemoved() + ", on rock " + !hard.isRemoved());
            h.assertTrue(h.getBlockState(new BlockPos(6, 3, 9)).isAir() && height(h, stone) < 0.6, "stone at " + height(h, stone));
            h.succeed();
        });
    }

    /** Ice is slippery and slime throws things back. */
    @GameTest(structure = "worldphysics:empty", maxTicks = 120, environment = "worldphysics:break", skyAccess = true)
    public void grip(final GameTestHelper h) {
        floor(h);
        fill(h, 0, 0, 1, 12, 0, 4, Blocks.PACKED_ICE);
        h.setBlock(1, 1, 2, Blocks.STONE);
        h.setBlock(1, 1, 7, Blocks.STONE);
        final FallingStructure ice = loose(h, 1, 1, 2, 1, 1, 2), rock = loose(h, 1, 1, 7, 1, 1, 7);
        ice.body.velocity.set(4, 0, 0);
        rock.body.velocity.set(4, 0, 0);
        final double from = ice.getX();
        fill(h, 8, 1, 9, 10, 1, 11, Blocks.SLIME_BLOCK);
        h.setBlock(9, 8, 10, Blocks.STONE);
        final FallingStructure ball = loose(h, 9, 8, 10, 9, 8, 10);
        final double[] top = {0};
        final boolean[] low = {false};
        for (int t = 5; t < 80; t++) {
            h.runAtTickTime(t, () -> {
                low[0] |= height(h, ball) < 2.2;
                top[0] = low[0] ? Math.max(top[0], height(h, ball) - 1.5) : 0;
            });
        }
        h.runAtTickTime(40, () -> {
            WorldPhysics.LOGGER.info("TEST grip: {} blocks on ice, {} on rock", ice.getX() - from, rock.getX() - from);
            h.assertTrue(ice.getX() - from > 5 && rock.getX() - from < 2, "ice " + (ice.getX() - from) + " rock " + (rock.getX() - from));
        });
        h.runAtTickTime(81, () -> {
            WorldPhysics.LOGGER.info("TEST slime: fell 6, back up to {}", top[0]);
            h.assertTrue(top[0] > 2 && top[0] < 5, "bounced to " + top[0]);
            h.succeed();
        });
    }

    /** Arrows stick in structures, move along with them and fall when they are gone. */
    @GameTest(structure = "worldphysics:empty", maxTicks = 120, environment = "worldphysics:break", skyAccess = true)
    public void arrows(final GameTestHelper h) {
        floor(h);
        fill(h, 6, 1, 4, 6, 3, 8, Blocks.OAK_PLANKS);
        final FallingStructure wall = loose(h, 6, 1, 4, 6, 3, 8);
        final Vec3 at = h.absoluteVec(new Vec3(2, 2.5, 6.5));
        final Arrow arrow = new Arrow(h.getLevel(), at.x, at.y, at.z, new ItemStack(Items.ARROW), null);
        final Snowball ball = new Snowball(h.getLevel(), at.x, at.y - 1, at.z, new ItemStack(Items.SNOWBALL));
        h.runAtTickTime(30, () -> {
            arrow.setDeltaMovement(2, 0, 0);
            ball.setDeltaMovement(1, 0.05, 0);
            h.getLevel().addFreshEntity(arrow);
            h.getLevel().addFreshEntity(ball);
        });
        final Vec3[] local = new Vec3[1];
        h.runAtTickTime(40, () -> {
            final double x = arrow.getX() - h.absolutePos(BlockPos.ZERO).getX();
            h.assertTrue(x > 5.5 && x < 6.1, "arrow at " + x);
            h.assertTrue(ball.isRemoved(), "snowball flew through");
            local[0] = wall.toLocal(arrow.position());
            wall.body.wake();
            wall.body.velocity.set(0, 6, 1);
            wall.body.spin.set(0, 1.5, 0);
        });
        h.runAtTickTime(46, () -> {
            final double off = wall.toLocal(arrow.position()).distanceTo(local[0]);
            WorldPhysics.LOGGER.info("TEST arrow: {} off after the wall moved {}", off, wall.getY() - h.absolutePos(BlockPos.ZERO).getY() - 2.5);
            h.assertTrue(off < 0.5 && height(h, wall) > 2, "arrow " + off + " off, wall at " + height(h, wall));
            wall.discard();
        });
        h.runAtTickTime(90, () -> {
            h.assertTrue(arrow.getY() - h.absolutePos(BlockPos.ZERO).getY() < 1.2, "arrow hangs in the air");
            h.succeed();
        });
    }

    /** Chests keep what is put in, also double ones, and nothing can be taken twice. */
    @GameTest(structure = "worldphysics:empty", maxTicks = 120, environment = "worldphysics:break", skyAccess = true)
    public void chests(final GameTestHelper h) {
        floor(h);
        fill(h, 4, 2, 6, 8, 2, 6, Blocks.OAK_PLANKS);
        final BlockState chest = Blocks.CHEST.defaultBlockState().setValue(ChestBlock.FACING, Direction.NORTH);
        h.setBlock(5, 3, 6, chest.setValue(ChestBlock.TYPE, ChestType.LEFT));
        h.setBlock(6, 3, 6, chest.setValue(ChestBlock.TYPE, ChestType.RIGHT));
        h.getBlockEntity(new BlockPos(5, 3, 6), ChestBlockEntity.class).setItem(3, new ItemStack(Items.DIAMOND, 7));
        final FallingStructure s = loose(h, 4, 2, 6, 8, 3, 6);
        final FakePlayer player = FakePlayer.get(h.getLevel(), new com.mojang.authlib.GameProfile(UUID.randomUUID(), "looter"));
        final BlockPos left = h.absolutePos(new BlockPos(5, 3, 6)), right = h.absolutePos(new BlockPos(6, 3, 6));
        h.runAtTickTime(40, () -> {
            player.setPos(h.absoluteVec(new Vec3(6, 1, 3)));
            final Opening.Inside a = Opening.inside(s, s.cell(left.getX(), left.getY(), left.getZ())), b = Opening.inside(s, s.cell(right.getX(), right.getY(), right.getZ()));
            h.assertTrue(a.getItem(3).getCount() == 7 && a.stillValid(player), "chest holds " + a.getItem(3));
            h.assertTrue(a == Opening.inside(s, s.cell(left.getX(), left.getY(), left.getZ())), "two players would see two chests");
            a.removeItem(3, 5);
            b.setItem(0, new ItemStack(Items.EMERALD, 4));
            final CompoundCheck now = new CompoundCheck(s, left, right);
            h.assertTrue(now.diamonds == 2 && now.emeralds == 4, "saved " + now.diamonds + " and " + now.emeralds);
            Hitting.breakBlock(h.getLevel(), player, s, s.cell(left.getX(), left.getY(), left.getZ()), Direction.UP);
            h.assertTrue(!a.stillValid(player) && a.removeItem(3, 1).isEmpty(), "a broken chest still gives things");
            h.assertTrue(b.stillValid(player) && b.getItem(0).getCount() == 4, "the other half closed");
            h.succeed();
        });
    }

    /** What is really written down in the structure. */
    private static final class CompoundCheck {
        final int diamonds, emeralds;

        CompoundCheck(final FallingStructure s, final BlockPos left, final BlockPos right) {
            this.diamonds = ((ChestBlockEntity) s.blockEntity(s.cell(left.getX(), left.getY(), left.getZ()), BlockPos.ZERO)).countItem(Items.DIAMOND);
            this.emeralds = ((ChestBlockEntity) s.blockEntity(s.cell(right.getX(), right.getY(), right.getZ()), BlockPos.ZERO)).countItem(Items.EMERALD);
        }
    }

    /** The setting turns breaking off, also for glass. */
    @GameTest(structure = "worldphysics:empty", maxTicks = 100, environment = "worldphysics:whole", skyAccess = true)
    public void switchedOff(final GameTestHelper h) {
        floor(h);
        Config.FRACTURES.set(false);
        fill(h, 3, 7, 3, 9, 9, 9, Blocks.STONE);
        final FallingStructure s = loose(h, 3, 7, 3, 9, 9, 9);
        s.body.spin.set(0.3, 0, 0.2);
        h.runAtTickTime(70, () -> {
            final int parts = structures(h).size();
            Config.FRACTURES.set(true);
            h.assertTrue(parts == 1 && s.states.length == 147, "parts " + parts);
            h.succeed();
        });
    }

    /** A big lump of stone bursts, and the heap comes to rest soon: a heap that trembles for ever would slow the game down. */
    @GameTest(structure = "worldphysics:empty", maxTicks = 200, environment = "worldphysics:rubble", skyAccess = true)
    public void rubble(final GameTestHelper h) {
        floor(h);
        fill(h, 3, 7, 3, 9, 12, 9, Blocks.STONE);
        final FallingStructure s = loose(h, 3, 7, 3, 9, 12, 9);
        s.body.spin.set(0.15, 0, 0.1);
        final double[] slow = {0};
        for (int t = 20; t < 180; t++) {
            h.runAtTickTime(t, () -> slow[0] = Math.max(slow[0], Structures.lastMillis));
        }
        h.runAtTickTime(180, () -> {
            final long asleep = structures(h).stream().filter(x -> x.body.asleep()).count();
            WorldPhysics.LOGGER.info("TEST rubble: {} blocks in {} parts, {} at rest, slowest tick {} ms", count(h, Blocks.STONE), structures(h).size(), asleep, slow[0]);
            h.assertTrue(count(h, Blocks.STONE) == 294, "blocks " + count(h, Blocks.STONE));
            h.assertTrue(structures(h).size() >= 5 && asleep == structures(h).size(), "at rest " + asleep + " of " + structures(h).size());
            h.succeed();
        });
    }

    /** How often things break: the strength differs from place to place, so the same fall has to be tried at many places. */
    @GameTest(structure = "worldphysics:empty", maxTicks = 300, environment = "worldphysics:survey", skyAccess = true)
    public void often(final GameTestHelper h) {
        final var level = h.getLevel();
        final int ground = -60, many = 24;
        final List<BlockPos> beams = new ArrayList<>(), towers = new ArrayList<>();
        for (int x = 1200 >> 4; x <= 1200 + many * 24 >> 4; x++) {
            for (int z = 1200 >> 4; z <= 1290 >> 4; z++) {
                level.setChunkForced(x, z, true);
                level.getChunk(x, z);
            }
        }
        for (int i = 0; i < many; i++) {
            final BlockPos beam = new BlockPos(1204 + 24 * i, ground, 1204), tower = new BlockPos(1204 + 24 * i, ground, 1240);
            for (final BlockPos p : BlockPos.betweenClosed(beam.offset(4, 0, -4), beam.offset(4, 0, 4))) {
                level.setBlockAndUpdate(p, Blocks.BEDROCK.defaultBlockState());
            }
            beams.add(beam);
            towers.add(tower);
        }
        final List<FallingStructure> first = new ArrayList<>();
        h.runAtTickTime(5, () -> {
            for (int i = 0; i < many; i++) {
                first.add(put(level, beams.get(i).above(5), 9, 1, 1));
                final FallingStructure s = put(level, towers.get(i), 3, 11, 3);
                s.body.spin.set(0, 0, -0.7);
                s.body.velocity.set(3.85, 0, 0);
            }
        });
        h.runAtTickTime(200, () -> {
            final int[] broken = new int[2], parts = new int[2];
            for (int k = 0; k < 2; k++) {
                for (final BlockPos at : k == 0 ? beams : towers) {
                    final AABB box = new AABB(at).inflate(11.9, 12, 11.9);
                    final int found = (int) Structures.in(level).stream().filter(s -> !s.isRemoved() && box.contains(s.position())).count();
                    broken[k] += found > 1 ? 1 : 0;
                    parts[k] += found;
                }
            }
            WorldPhysics.LOGGER.info("TEST often: beams {} of {} broken into {} parts, towers {} into {}", broken[0], many, parts[0], broken[1], parts[1]);
            h.assertTrue(broken[0] > 21, "beams " + broken[0]);
            h.assertTrue(broken[1] > 4 && parts[1] < 4 * many, "towers " + broken[1] + ", parts " + parts[1]);
            h.succeed();
        });
    }

    private static FallingStructure put(final net.minecraft.server.level.ServerLevel level, final BlockPos at, final int wide, final int high, final int deep) {
        final int n = wide * high * deep;
        final int[] cells = new int[3 * n];
        final var states = new net.minecraft.world.level.block.state.BlockState[n];
        for (int i = 0; i < n; i++) {
            cells[3 * i] = at.getX() + i % wide;
            cells[3 * i + 1] = at.getY() + i / wide % high;
            cells[3 * i + 2] = at.getZ() + i / wide / high;
            states[i] = Blocks.STONE_BRICKS.defaultBlockState();
        }
        final FallingStructure s = FallingStructure.create(level, cells, states, new net.minecraft.nbt.CompoundTag[n]);
        level.addFreshEntity(s);
        return s;
    }

    /** A tower topples over: all parts come to rest and none gets lost. How often it breaks is counted in often(). */
    @GameTest(structure = "worldphysics:empty", maxTicks = 200, environment = "worldphysics:break", skyAccess = true)
    public void tower(final GameTestHelper h) {
        floor(h);
        fill(h, 0, 1, 5, 1, 11, 7, Blocks.STONE_BRICKS);
        final FallingStructure s = loose(h, 0, 1, 5, 1, 11, 7);
        s.body.spin.set(0, 0, -0.5);
        s.body.velocity.set(2.75, 0, 0);
        final double[] worst = {0};
        for (int t = 1; t < 160; t++) {
            h.runAtTickTime(t, () -> worst[0] = Math.max(worst[0], structures(h).stream().mapToDouble(x -> x.body.velocity.y).max().orElse(0)));
        }
        h.runAtTickTime(160, () -> {
            final long asleep = structures(h).stream().filter(x -> x.body.asleep()).count();
            WorldPhysics.LOGGER.info("TEST tower: {} blocks in {} parts, {} at rest, fastest up {}, tilt {}, sizes {}", count(h, Blocks.STONE_BRICKS), structures(h).size(), asleep, worst[0], structures(h).stream().mapToDouble(x -> x.body.turnedOver()).max().orElse(0), structures(h).stream().map(x -> x.states.length).sorted(java.util.Comparator.reverseOrder()).toList());
            h.assertTrue(count(h, Blocks.STONE_BRICKS) == 66, "blocks " + count(h, Blocks.STONE_BRICKS));
            h.assertTrue(structures(h).size() <= 40, "parts " + structures(h).size());
            h.assertTrue(asleep == structures(h).size(), "at rest " + asleep + " of " + structures(h).size());
            h.assertTrue(worst[0] < 6, "thrown up with " + worst[0]);
            h.succeed();
        });
    }
}