package dev.worldphysics;

import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.sublevel.SubLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RotatedPillarBlock;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.ArrayList;
import java.util.List;

@GameTestHolder(WorldPhysics.MOD_ID)
@PrefixGameTestTemplate(false)
public final class LoadTests {
    private static int structures(final GameTestHelper h) {
        final AABB box = h.getBounds().inflate(2);
        int found = 0;
        for (final SubLevel s : SubLevelContainer.getContainer(h.getLevel()).getAllSubLevels()) {
            final var p = s.logicalPose().position();
            found += !s.isRemoved() && box.contains(p.x(), p.y(), p.z()) ? 1 : 0;
        }
        return found;
    }

    private static void fill(final GameTestHelper h, final int x1, final int y1, final int z1, final int x2, final int y2, final int z2, final Block block) {
        for (final BlockPos p : BlockPos.betweenClosed(x1, y1, z1, x2, y2, z2)) {
            h.setBlock(p.immutable(), block);
        }
    }

    /** The player's screenshot: a plate of lapis stuck to the side of an uncut trunk. */
    @GameTest(template = "empty", timeoutTicks = 100, batch = "load", skyAccess = true)
    public static void lapisOnTrunk(final GameTestHelper h) {
        fill(h, 0, 0, 0, 12, 0, 12, Blocks.BEDROCK);
        fill(h, 9, 1, 6, 9, 7, 6, Blocks.OAK_LOG);
        h.setBlock(8, 6, 6, Blocks.LAPIS_BLOCK);
        h.setBlock(7, 6, 6, Blocks.LAPIS_BLOCK);
        h.runAtTickTime(40, () -> {
            h.assertTrue(structures(h) == 0, "two blocks have to hold");
            fill(h, 6, 6, 5, 8, 6, 7, Blocks.LAPIS_BLOCK);
        });
        h.runAtTickTime(80, () -> {
            h.assertTrue(structures(h) >= 1, "nine blocks hold");
            h.assertBlockPresent(Blocks.AIR, new BlockPos(7, 6, 6));
            h.assertBlockPresent(Blocks.OAK_LOG, new BlockPos(9, 6, 6));
            h.succeed();
        });
    }

    /** Wood reaches further than stone, stone further than dirt. */
    @GameTest(template = "empty", timeoutTicks = 100, batch = "load", skyAccess = true)
    public static void materials(final GameTestHelper h) {
        final Block[] blocks = {Blocks.DIRT, Blocks.STONE, Blocks.OAK_PLANKS, Blocks.OAK_LOG, Blocks.IRON_BLOCK, Blocks.GLASS};
        final int[] holds = {2, 5, 10, 11, 8, 4};
        for (int i = 0; i < blocks.length; i++) {
            final int z = 1 + 2 * i;
            fill(h, 0, 0, z, 0, 5, z, Blocks.BEDROCK);
            for (int x = 1; x <= holds[i]; x++) {
                h.setBlock(x, 5, z, blocks[i] == Blocks.OAK_LOG ? Blocks.OAK_LOG.defaultBlockState().setValue(RotatedPillarBlock.AXIS, Direction.Axis.X) : blocks[i].defaultBlockState());
            }
        }
        h.runAtTickTime(40, () -> {
            for (int i = 0; i < blocks.length; i++) {
                h.assertBlockPresent(blocks[i], new BlockPos(holds[i], 5, 1 + 2 * i));
            }
            h.setBlock(3, 5, 1, Blocks.DIRT);
            h.setBlock(6, 5, 3, Blocks.STONE);
            h.setBlock(11, 5, 5, Blocks.OAK_PLANKS); // 12 would touch the barriers around the test
            h.setBlock(5, 5, 11, Blocks.GLASS);
        });
        h.runAtTickTime(80, () -> {
            for (final int i : new int[]{0, 1, 2, 5}) {
                h.assertBlockPresent(Blocks.AIR, new BlockPos(1, 5, 1 + 2 * i));
            }
            h.assertBlockPresent(Blocks.OAK_LOG, new BlockPos(1, 5, 7));
            h.assertBlockPresent(Blocks.IRON_BLOCK, new BlockPos(1, 5, 9));
            h.succeed();
        });
    }

    /** Held at both ends a stone bridge spans twice as far; without one end it comes down. */
    @GameTest(template = "empty", timeoutTicks = 100, batch = "load", skyAccess = true)
    public static void bridge(final GameTestHelper h) {
        fill(h, 1, 0, 6, 1, 4, 6, Blocks.BEDROCK);
        fill(h, 11, 0, 6, 11, 4, 6, Blocks.BEDROCK);
        fill(h, 2, 4, 6, 10, 4, 6, Blocks.STONE);
        h.runAtTickTime(40, () -> {
            h.assertTrue(structures(h) == 0, "bridge fell");
            h.setBlock(10, 4, 6, Blocks.AIR);
        });
        h.runAtTickTime(80, () -> {
            h.assertTrue(structures(h) == 1, "bridge holds on one end: " + structures(h));
            h.succeed();
        });
    }

    /** A strong and thick arm tears down the trunk that holds it. */
    @GameTest(template = "empty", timeoutTicks = 100, batch = "load", skyAccess = true)
    public static void trunkSnaps(final GameTestHelper h) {
        fill(h, 0, 0, 0, 12, 0, 12, Blocks.BEDROCK);
        fill(h, 9, 1, 6, 9, 7, 6, Blocks.OAK_LOG);
        fill(h, 5, 5, 6, 8, 7, 6, Blocks.IRON_BLOCK);
        h.runAtTickTime(50, () -> {
            h.assertTrue(structures(h) == 1, "structures " + structures(h));
            h.assertBlockPresent(Blocks.AIR, new BlockPos(9, 5, 6));
            h.assertBlockPresent(Blocks.OAK_LOG, new BlockPos(9, 4, 6));
            h.succeed();
        });
    }

    /** An ordinary house with a wooden roof, windows and a door stays up while it gets changed. */
    @GameTest(template = "empty", timeoutTicks = 100, batch = "load", skyAccess = true)
    public static void houseStands(final GameTestHelper h) {
        fill(h, 0, 0, 0, 12, 0, 12, Blocks.BEDROCK);
        fill(h, 1, 1, 1, 11, 4, 11, Blocks.COBBLESTONE);
        fill(h, 2, 1, 2, 10, 4, 10, Blocks.AIR);
        fill(h, 0, 5, 0, 12, 5, 12, Blocks.OAK_PLANKS);
        fill(h, 4, 2, 1, 8, 3, 1, Blocks.GLASS);
        fill(h, 6, 1, 11, 6, 2, 11, Blocks.AIR);
        h.setBlock(6, 4, 6, Blocks.LANTERN.defaultBlockState().setValue(net.minecraft.world.level.block.LanternBlock.HANGING, true));
        h.runAtTickTime(40, () -> {
            h.assertTrue(structures(h) == 0, "house fell apart");
            fill(h, 5, 1, 11, 7, 3, 11, Blocks.AIR);
            h.setBlock(6, 5, 6, Blocks.AIR);
            h.setBlock(1, 2, 6, Blocks.AIR);
        });
        h.runAtTickTime(80, () -> {
            h.assertTrue(structures(h) == 0, "house fell when it got changed: " + structures(h));
            h.assertBlockPresent(Blocks.OAK_PLANKS, new BlockPos(5, 5, 6));
            h.succeed();
        });
    }

    /** A thin ceiling of dirt comes down, a thick one of stone stays when somebody digs at it. */
    @GameTest(template = "empty", timeoutTicks = 100, batch = "load", skyAccess = true)
    public static void ceilings(final GameTestHelper h) {
        for (final int z : new int[]{0, 7}) {
            fill(h, 0, 0, z, 0, 8, z + 5, Blocks.BEDROCK);
            fill(h, 12, 0, z, 12, 8, z + 5, Blocks.BEDROCK);
        }
        fill(h, 1, 4, 0, 11, 8, 5, Blocks.STONE);
        h.runAtTickTime(5, () -> {
            for (final BlockPos p : BlockPos.betweenClosed(1, 6, 7, 11, 6, 12)) {
                h.getLevel().setBlock(h.absolutePos(p), Blocks.DIRT.defaultBlockState(), 2);
            }
        });
        h.runAtTickTime(40, () -> {
            h.assertTrue(structures(h) == 0, "fell without a change");
            h.setBlock(6, 4, 3, Blocks.AIR);
            h.setBlock(6, 6, 10, Blocks.AIR);
        });
        h.runAtTickTime(80, () -> {
            h.assertBlockPresent(Blocks.STONE, new BlockPos(6, 5, 3));
            h.assertBlockPresent(Blocks.AIR, new BlockPos(5, 6, 9));
            h.succeed();
        });
    }

    /** Looking through a huge platform must not stop the game. */
    @GameTest(template = "empty", timeoutTicks = 100, batch = "loadspeed")
    public static void speed(final GameTestHelper h) {
        final BlockPos corner = h.absolutePos(new BlockPos(-20, 60, -20));
        final var level = h.getLevel();
        for (final BlockPos p : BlockPos.betweenClosed(corner, corner.offset(49, 0, 49))) {
            level.setBlock(p, Blocks.OAK_PLANKS.defaultBlockState(), 2);
        }
        for (int x = 0; x < 50; x += 7) {
            for (int z = 0; z < 50; z += 7) {
                level.setBlock(corner.offset(x, 0, z), Blocks.BEDROCK.defaultBlockState(), 2);
            }
        }
        final List<Integer> fallen = new ArrayList<>();
        long best = Long.MAX_VALUE;
        for (int i = 0; i < 8; i++) {
            final long from = System.nanoTime();
            new Stress(level, (blocks, start, cause, lean) -> fallen.add(blocks.size())).check(corner.offset(24, 0, 24));
            best = Math.min(best, System.nanoTime() - from);
        }
        WorldPhysics.LOGGER.info("TEST speed: 2500 blocks in {} ms, fallen {}", best / 1.0E6, fallen);
        for (final BlockPos p : BlockPos.betweenClosed(corner, corner.offset(49, 0, 49))) {
            level.setBlock(p, Blocks.AIR.defaultBlockState(), 2);
        }
        h.assertTrue(fallen.isEmpty(), "platform on pillars fell");
        h.assertTrue(best < 60_000_000, "too slow: " + best / 1.0E6);
        h.succeed();
    }

    private LoadTests() {
    }
}