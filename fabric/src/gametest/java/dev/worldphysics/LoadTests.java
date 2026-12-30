package dev.worldphysics;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RotatedPillarBlock;
import net.minecraft.world.phys.AABB;

import java.util.ArrayList;
import java.util.List;

public final class LoadTests {
    private static int structures(final GameTestHelper h) {
        final AABB box = h.getBounds().inflate(2);
        int found = 0;
        for (final FallingStructure s : Structures.in(h.getLevel())) {
            final var p = s.body.position;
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
    @GameTest(structure = "worldphysics:empty", maxTicks = 100, environment = "worldphysics:load", skyAccess = true)
    public void lapisOnTrunk(final GameTestHelper h) {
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
    @GameTest(structure = "worldphysics:empty", maxTicks = 100, environment = "worldphysics:load", skyAccess = true)
    public void materials(final GameTestHelper h) {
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

    /** Held at both ends a stone bridge spans twice as far; without one end it comes down, and may break on the ground. */
    @GameTest(structure = "worldphysics:empty", maxTicks = 100, environment = "worldphysics:load", skyAccess = true)
    public void bridge(final GameTestHelper h) {
        fill(h, 1, 0, 6, 1, 4, 6, Blocks.BEDROCK);
        fill(h, 11, 0, 6, 11, 4, 6, Blocks.BEDROCK);
        fill(h, 2, 4, 6, 10, 4, 6, Blocks.STONE);
        h.runAtTickTime(40, () -> {
            h.assertTrue(structures(h) == 0, "bridge fell");
            h.setBlock(10, 4, 6, Blocks.AIR);
        });
        h.runAtTickTime(80, () -> {
            h.assertTrue(structures(h) >= 1, "bridge holds on one end");
            for (int x = 2; x <= 10; x++) {
                h.assertBlockPresent(Blocks.AIR, new BlockPos(x, 4, 6));
            }
            h.succeed();
        });
    }

    /** A strong and thick arm tears down the trunk that holds it. */
    @GameTest(structure = "worldphysics:empty", maxTicks = 100, environment = "worldphysics:load", skyAccess = true)
    public void trunkSnaps(final GameTestHelper h) {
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
    @GameTest(structure = "worldphysics:empty", maxTicks = 100, environment = "worldphysics:load", skyAccess = true)
    public void houseStands(final GameTestHelper h) {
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

    /** The player's screenshot: a building on two blocks. Its walls hold it, two blocks do not, and neither do many on one side only. */
    @GameTest(structure = "worldphysics:empty", maxTicks = 100, environment = "worldphysics:load", skyAccess = true)
    public void twoBlocks(final GameTestHelper h) {
        fill(h, 0, 0, 0, 12, 0, 12, Blocks.BEDROCK);
        fill(h, 2, 1, 2, 10, 14, 10, Blocks.STONE_BRICKS);
        for (int y = 1; y < 14; y += 4) {
            fill(h, 3, y, 3, 9, y + 2, 9, Blocks.AIR);
        }
        h.runAtTickTime(30, () -> {
            h.assertTrue(structures(h) == 0, "the whole building fell");
            fill(h, 4, 2, 2, 8, 2, 2, Blocks.AIR); // a wide gate
        });
        h.runAtTickTime(50, () -> {
            h.assertTrue(structures(h) == 0, "it fell because of a gate");
            for (final BlockPos p : BlockPos.betweenClosed(2, 2, 2, 10, 2, 10)) {
                if (!(p.getZ() == 6 && (p.getX() == 2 || p.getX() == 10))) {
                    h.setBlock(p.immutable(), Blocks.AIR);
                }
            }
        });
        h.runAtTickTime(80, () -> {
            h.assertTrue(structures(h) >= 1, "two blocks hold a building");
            h.succeed();
        });
    }

    /** Where only one wall is left, the building tips over to the other side. */
    @GameTest(structure = "worldphysics:empty", maxTicks = 100, environment = "worldphysics:load", skyAccess = true)
    public void oneWall(final GameTestHelper h) {
        fill(h, 0, 0, 0, 12, 0, 12, Blocks.BEDROCK);
        fill(h, 2, 1, 2, 10, 10, 10, Blocks.STONE_BRICKS);
        for (int y = 1; y < 10; y += 4) {
            fill(h, 3, y, 3, 9, Math.min(9, y + 2), 9, Blocks.AIR);
        }
        h.runAtTickTime(30, () -> {
            h.assertTrue(structures(h) == 0, "the whole building fell");
            fill(h, 3, 2, 2, 10, 2, 10, Blocks.AIR);
        });
        h.runAtTickTime(70, () -> {
            h.assertTrue(structures(h) >= 1, "one wall holds a building");
            h.succeed();
        });
    }

    /** A narrow tower of stone, and something that flies at its upper part. */
    private static void fling(final GameTestHelper h, final int size, final net.minecraft.world.level.block.Block block) {
        fill(h, 0, 0, 0, 12, 0, 12, Blocks.BEDROCK);
        fill(h, 8, 1, 4, 11, 14, 7, Blocks.STONE_BRICKS);
        fill(h, 9, 1, 5, 10, 13, 6, Blocks.AIR);
        h.runAtTickTime(20, () -> {
            h.assertTrue(structures(h) == 0, "the tower fell by itself");
            fill(h, 1, 9, 3, size, 8 + size, 2 + size, block);
        });
        h.runAtTickTime(23, () -> Structures.in(h.getLevel()).stream().filter(s -> h.getBounds().inflate(1).contains(s.position())).forEach(s -> s.body.velocity.set(14, 2, 0)));
    }

    /** A building that is run into by a large piece of another one comes down as well. */
    @GameTest(structure = "worldphysics:empty", maxTicks = 120, environment = "worldphysics:load", skyAccess = true)
    public void neighbourFalls(final GameTestHelper h) {
        fling(h, 6, Blocks.STONE_BRICKS);
        h.runAtTickTime(80, () -> {
            h.assertBlockPresent(Blocks.AIR, 8, 14, 4);
            h.assertBlockPresent(Blocks.AIR, 11, 14, 7);
            h.succeed();
        });
    }

    /** Something small only bounces off. */
    @GameTest(structure = "worldphysics:empty", maxTicks = 120, environment = "worldphysics:load", skyAccess = true)
    public void neighbourStands(final GameTestHelper h) {
        fling(h, 3, Blocks.OAK_LOG);
        h.runAtTickTime(80, () -> {
            for (int y = 1; y <= 14; y++) {
                h.assertBlockPresent(Blocks.STONE_BRICKS, 8, y, 4);
                h.assertBlockPresent(Blocks.STONE_BRICKS, 8, y, 6);
            }
            h.succeed();
        });
    }

    /** The setting for it is switched off: no harm is done to the other building. */
    @GameTest(structure = "worldphysics:empty", maxTicks = 120, environment = "worldphysics:chainoff", skyAccess = true)
    public void neighbourSwitchedOff(final GameTestHelper h) {
        Config.CHAIN.set(false);
        fling(h, 6, Blocks.STONE_BRICKS);
        h.runAtTickTime(80, () -> {
            Config.CHAIN.set(true);
            for (int y = 1; y <= 14; y++) {
                h.assertBlockPresent(Blocks.STONE_BRICKS, new BlockPos(8, y, 4));
                h.assertBlockPresent(Blocks.STONE_BRICKS, new BlockPos(8, y, 6));
                h.assertBlockPresent(Blocks.STONE_BRICKS, new BlockPos(11, y, 7));
            }
            h.succeed();
        });
    }
    /** A pole and a tree house are light enough. */
    @GameTest(structure = "worldphysics:empty", maxTicks = 100, environment = "worldphysics:load", skyAccess = true)
    public void onOneFoot(final GameTestHelper h) {
        fill(h, 0, 0, 0, 12, 0, 12, Blocks.BEDROCK);
        fill(h, 2, 1, 2, 2, 28, 2, Blocks.DIRT);
        fill(h, 7, 1, 7, 7, 7, 7, Blocks.OAK_LOG);
        fill(h, 5, 8, 5, 9, 11, 9, Blocks.OAK_PLANKS);
        fill(h, 6, 9, 6, 8, 10, 8, Blocks.AIR);
        h.runAtTickTime(30, () -> {
            h.setBlock(2, 5, 3, Blocks.STONE);
            h.setBlock(7, 3, 8, Blocks.STONE);
        });
        h.runAtTickTime(70, () -> {
            h.assertTrue(structures(h) == 0, "something light fell");
            h.succeed();
        });
    }
    /** Makers of maps hide command blocks in walls. Nothing hangs on them. */
    @GameTest(structure = "worldphysics:empty", maxTicks = 60, environment = "worldphysics:load", skyAccess = true)
    public void hiddenMachine(final GameTestHelper h) {
        fill(h, 0, 0, 0, 12, 0, 12, Blocks.BEDROCK);
        fill(h, 6, 1, 6, 6, 4, 6, Blocks.STONE);
        fill(h, 4, 5, 4, 8, 7, 8, Blocks.STONE_BRICKS);
        h.setBlock(5, 6, 5, Blocks.COMMAND_BLOCK);
        h.runAtTickTime(20, () -> {
            h.assertTrue(structures(h) == 0, "it fell by itself");
            h.setBlock(6, 3, 6, Blocks.AIR);
        });
        h.runAtTickTime(40, () -> {
            h.assertTrue(structures(h) >= 1, "it hangs on a command block");
            h.succeed();
        });
    }
    /** A thin ceiling of dirt comes down, a thick one of stone stays when somebody digs at it. */
    @GameTest(structure = "worldphysics:empty", maxTicks = 140, environment = "worldphysics:load", skyAccess = true)
    public void ceilings(final GameTestHelper h) {
        for (final int z : new int[]{0, 7}) {
            fill(h, 0, 0, z, 0, 8, z + 5, Blocks.BEDROCK);
            fill(h, 12, 0, z, 12, 8, z + 5, Blocks.BEDROCK);
        }
        fill(h, 1, 4, 0, 11, 8, 5, Blocks.STONE);
        // The dirt comes once everything around it has been looked at, or it falls because of the walls.
        h.runAtTickTime(60, () -> {
            for (final BlockPos p : BlockPos.betweenClosed(1, 6, 7, 11, 6, 12)) {
                h.getLevel().setBlock(h.absolutePos(p), Blocks.DIRT.defaultBlockState(), 2);
            }
        });
        h.runAtTickTime(80, () -> {
            h.assertTrue(structures(h) == 0, "fell without a change: " + Structures.in(h.getLevel()).stream().filter(s -> h.getBounds().inflate(2).contains(s.position())).map(s -> s.states.length + " of " + s.states[0].getBlock() + " at " + h.relativeVec(s.position()) + " age " + s.tickCount + " speed " + s.body.velocity).toList());
            h.setBlock(6, 4, 3, Blocks.AIR);
            h.setBlock(6, 6, 10, Blocks.AIR);
        });
        h.runAtTickTime(120, () -> {
            h.assertBlockPresent(Blocks.STONE, new BlockPos(6, 5, 3));
            h.assertBlockPresent(Blocks.AIR, new BlockPos(5, 6, 9));
            h.succeed();
        });
    }

    /** Looking through a huge platform must not stop the game. */
    @GameTest(structure = "worldphysics:empty", maxTicks = 100, environment = "worldphysics:loadspeed")
    public void speed(final GameTestHelper h) {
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
}