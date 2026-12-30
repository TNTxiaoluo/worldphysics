package dev.worldphysics;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.WallTorchBlock;
import net.minecraft.world.phys.AABB;
import org.joml.Vector3d;

import java.util.ArrayList;
import java.util.List;

public final class PhysicsTests {
    private static void floor(final GameTestHelper h) {
        Check.tidy(h);
        for (int x = 0; x < 13; x++) {
            for (int z = 0; z < 13; z++) {
                h.setBlock(x, 0, z, Blocks.BEDROCK);
            }
        }
    }

    private static List<FallingStructure> structures(final GameTestHelper h) {
        final AABB box = h.getBounds().inflate(2);
        final List<FallingStructure> found = new ArrayList<>();
        for (final FallingStructure s : Structures.in(h.getLevel())) {
            final var p = s.body.position;
            if (!s.isRemoved() && box.contains(p.x(), p.y(), p.z())) {
                found.add(s);
            }
        }
        return found;
    }

    private static void expect(final GameTestHelper h, final int count) {
        final int actual = structures(h).size();
        h.assertTrue(actual == count, "expected " + count + " physics structures, found " + actual);
    }

    /** The user's seesaw: a plank beam with a diamond block on one end, dropped onto a log post. */
    @GameTest(structure = "worldphysics:empty", maxTicks = 200)
    public void seesawTilts(final GameTestHelper h) {
        floor(h);
        for (int y = 1; y <= 3; y++) {
            h.setBlock(6, y, 6, Blocks.OAK_LOG);
        }
        h.setBlock(6, 4, 6, Blocks.OAK_LOG);
        for (int x = 3; x <= 9; x++) {
            h.setBlock(x, 5, 6, Blocks.OAK_PLANKS);
        }
        h.setBlock(3, 6, 6, Blocks.DIAMOND_BLOCK);
        h.runAtTickTime(10, () -> {
            expect(h, 0);
            h.setBlock(6, 4, 6, Blocks.AIR);
        });
        h.runAtTickTime(14, () -> {
            expect(h, 1);
            h.assertBlockPresent(Blocks.AIR, new BlockPos(3, 6, 6));
            h.assertBlockPresent(Blocks.OAK_LOG, new BlockPos(6, 3, 6));
        });
        final double[] maxTilt = {0};
        for (int t = 14; t < 100; t++) {
            h.runAtTickTime(t, () -> structures(h).forEach(s -> {
                final double up = s.body.rotation.transform(new Vector3d(0, 1, 0)).y;
                maxTilt[0] = Math.max(maxTilt[0], Math.toDegrees(Math.acos(Math.clamp(up, -1, 1))));
            }));
        }
        h.runAtTickTime(101, () -> {
            WorldPhysics.LOGGER.info("TEST seesaw max tilt {} degrees", maxTilt[0]);
            h.assertTrue(maxTilt[0] > 10, "beam tilted only " + maxTilt[0] + " degrees");
            h.succeed();
        });
    }

    @GameTest(structure = "worldphysics:empty", maxTicks = 60)
    public void supportedStays(final GameTestHelper h) {
        floor(h);
        for (int y = 1; y <= 5; y++) {
            h.setBlock(2, y, 2, Blocks.STONE_BRICKS);
            h.setBlock(5, y, 2, Blocks.STONE_BRICKS);
        }
        for (int x = 3; x <= 4; x++) {
            h.setBlock(x, 5, 2, Blocks.OAK_PLANKS);
        }
        h.runAtTickTime(5, () -> h.setBlock(5, 1, 2, Blocks.AIR));
        h.runAtTickTime(20, () -> {
            expect(h, 0);
            h.setBlock(2, 1, 2, Blocks.AIR);
        });
        h.runAtTickTime(25, () -> {
            expect(h, 1);
            h.succeed();
        });
    }

    private static void tree(final GameTestHelper h, final int x, final int z) {
        for (int y = 1; y <= 5; y++) {
            h.setBlock(x, y, z, Blocks.OAK_LOG);
        }
        for (int dx = -2; dx <= 2; dx++) {
            for (int dz = -2; dz <= 2; dz++) {
                for (int y = 4; y <= 5; y++) {
                    final int distance = Math.abs(dx) + Math.abs(dz);
                    if (distance > 0) {
                        h.setBlock(x + dx, y, z + dz, Blocks.OAK_LEAVES.defaultBlockState().setValue(LeavesBlock.DISTANCE, distance));
                    }
                }
            }
        }
    }

    /** Crowns touch, but only the tree that was cut may fall, and it takes its own leaves along. */
    @GameTest(structure = "worldphysics:empty", maxTicks = 60)
    public void cutTreeFallsAlone(final GameTestHelper h) {
        floor(h);
        tree(h, 3, 6);
        tree(h, 8, 6);
        h.runAtTickTime(10, () -> {
            expect(h, 0);
            h.setBlock(3, 1, 6, Blocks.AIR);
        });
        h.runAtTickTime(13, () -> {
            expect(h, 1);
            h.assertBlockPresent(Blocks.AIR, new BlockPos(3, 5, 6));
            h.assertBlockPresent(Blocks.AIR, new BlockPos(2, 5, 6));
            h.assertBlockPresent(Blocks.AIR, new BlockPos(1, 4, 4));
            h.assertBlockPresent(Blocks.OAK_LOG, new BlockPos(8, 5, 6));
            h.assertBlockPresent(Blocks.OAK_LEAVES, new BlockPos(6, 5, 6));
            h.succeed();
        });
    }

    /** Acacia style branches are joined diagonally and must neither drop off nor stay behind. */
    @GameTest(structure = "worldphysics:empty", maxTicks = 60)
    public void diagonalBranch(final GameTestHelper h) {
        floor(h);
        h.setBlock(5, 1, 5, Blocks.ACACIA_LOG);
        h.setBlock(5, 2, 5, Blocks.ACACIA_LOG);
        h.setBlock(6, 3, 5, Blocks.ACACIA_LOG);
        h.setBlock(7, 4, 5, Blocks.ACACIA_LOG);
        h.setBlock(8, 4, 5, Blocks.STONE);
        h.runAtTickTime(5, () -> h.setBlock(8, 4, 5, Blocks.AIR));
        h.runAtTickTime(10, () -> {
            expect(h, 0);
            h.setBlock(5, 1, 5, Blocks.AIR);
        });
        h.runAtTickTime(13, () -> {
            expect(h, 1);
            h.assertBlockPresent(Blocks.AIR, new BlockPos(7, 4, 5));
            h.succeed();
        });
    }

    @GameTest(structure = "worldphysics:empty", maxTicks = 60)
    public void torchAndChestComeAlong(final GameTestHelper h) {
        floor(h);
        h.setBlock(5, 1, 5, Blocks.STONE);
        h.setBlock(5, 2, 5, Blocks.STONE);
        h.setBlock(5, 3, 5, Blocks.CHEST);
        h.getBlockEntity(new BlockPos(5, 3, 5), net.minecraft.world.level.block.entity.ChestBlockEntity.class)
                .setItem(0, new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.DIAMOND, 7));
        h.setBlock(6, 2, 5, Blocks.WALL_TORCH.defaultBlockState().setValue(WallTorchBlock.FACING, Direction.EAST));
        h.runAtTickTime(5, () -> h.setBlock(5, 1, 5, Blocks.AIR));
        h.runAtTickTime(12, () -> {
            expect(h, 1);
            h.assertBlockPresent(Blocks.AIR, new BlockPos(6, 2, 5));
            h.assertTrue(h.getEntities(net.minecraft.world.entity.EntityTypes.ITEM).isEmpty(), "something dropped as an item");
            int torches = 0;
            int diamonds = 0;
            final FallingStructure fallen = structures(h).getFirst();
            for (int i = 0; i < fallen.states.length; i++) {
                torches += fallen.states[i].is(Blocks.WALL_TORCH) ? 1 : 0;
                if (fallen.blockEntity(i, BlockPos.ZERO) instanceof final net.minecraft.world.level.block.entity.ChestBlockEntity chest) {
                    diamonds += chest.getItem(0).getCount();
                }
            }
            h.assertTrue(torches == 1 && diamonds == 7, "torches " + torches + ", diamonds " + diamonds);
            h.succeed();
        });
    }

    @GameTest(structure = "worldphysics:empty", maxTicks = 60)
    public void sandIsLeftToVanilla(final GameTestHelper h) {
        floor(h);
        h.setBlock(5, 1, 5, Blocks.STONE);
        h.setBlock(5, 2, 5, Blocks.SAND);
        h.setBlock(5, 3, 5, Blocks.SAND);
        h.runAtTickTime(5, () -> h.setBlock(5, 1, 5, Blocks.AIR));
        h.runAtTickTime(40, () -> {
            expect(h, 0);
            h.assertBlockPresent(Blocks.SAND, new BlockPos(5, 1, 5));
            h.succeed();
        });
    }

    /** Solid ground: many changes at once must be cheap and must not move anything. */
    @GameTest(structure = "worldphysics:empty", maxTicks = 60)
    public void diggingSolidGroundIsCheap(final GameTestHelper h) {
        floor(h);
        for (final BlockPos p : BlockPos.betweenClosed(0, 1, 0, 12, 10, 12)) {
            h.setBlock(p, Blocks.STONE);
        }
        h.runAtTickTime(10, () -> {
            for (final BlockPos p : BlockPos.betweenClosed(3, 5, 3, 9, 10, 9)) {
                h.setBlock(p, Blocks.AIR);
            }
            final long start = System.nanoTime();
            final SupportFinder finder = new SupportFinder(h.getLevel(), 8192);
            for (final BlockPos p : BlockPos.betweenClosed(2, 4, 2, 10, 10, 10)) {
                h.assertTrue(finder.findFloating(h.absolutePos(p)) == null, "solid ground reported as floating");
            }
            WorldPhysics.LOGGER.info("TEST digging: {} blocks inspected in {} us", finder.inspected(), (System.nanoTime() - start) / 1000);
        });
        h.runAtTickTime(20, () -> {
            expect(h, 0);
            h.succeed();
        });
    }

    /** Real generated trees: they stand while untouched and leave no floating logs once the trunk is cut. */
    private static void generatedTree(final GameTestHelper h, final net.minecraft.resources.ResourceKey<net.minecraft.world.level.levelgen.feature.Feature> key) {
        floor(h);
        for (int x = 4; x <= 8; x++) {
            for (int z = 4; z <= 8; z++) {
                h.setBlock(x, 1, z, Blocks.DIRT);
            }
        }
        final var level = h.getLevel();
        final BlockPos base = new BlockPos(6, 2, 6);
        final var feature = level.registryAccess().lookupOrThrow(net.minecraft.core.registries.Registries.FEATURE).getOrThrow(key).value();
        boolean placed = false;
        for (int i = 0; i < 50 && !placed; i++) {
            placed = feature.place(level, level.getChunkSource().getGenerator(), net.minecraft.util.RandomSource.create(i), h.absolutePos(base));
        }
        h.assertTrue(placed, "tree did not generate");
        h.runAtTickTime(10, () -> {
            expect(h, 0);
            h.assertTrue(logs(h) > 3, "no trunk");
            h.setBlock(base, Blocks.AIR);
        });
        h.runAtTickTime(20, () -> {
            h.assertTrue(!structures(h).isEmpty(), "tree did not fall");
            h.assertTrue(logs(h) == 0, logs(h) + " logs left floating");
            WorldPhysics.LOGGER.info("TEST tree {}: {} structures", key.identifier(), structures(h).size());
            h.succeed();
        });
    }

    private static int logs(final GameTestHelper h) {
        int count = 0;
        for (final BlockPos p : BlockPos.betweenClosed(-2, 2, -2, 14, 26, 14)) {
            count += h.getBlockState(p).is(net.minecraft.tags.BlockTags.LOGS) ? 1 : 0;
        }
        return count;
    }

    @GameTest(structure = "worldphysics:empty", maxTicks = 60, environment = "worldphysics:trees1")
    public void realAcacia(final GameTestHelper h) {
        generatedTree(h, net.minecraft.data.worldgen.features.TreeFeatures.ACACIA);
    }

    @GameTest(structure = "worldphysics:empty", maxTicks = 60, environment = "worldphysics:trees2")
    public void realFancyOak(final GameTestHelper h) {
        generatedTree(h, net.minecraft.data.worldgen.features.TreeFeatures.FANCY_OAK);
    }

    @GameTest(structure = "worldphysics:empty", maxTicks = 60, environment = "worldphysics:trees3")
    public void realJungleTree(final GameTestHelper h) {
        generatedTree(h, net.minecraft.data.worldgen.features.TreeFeatures.JUNGLE_TREE);
    }

    /** A hut on four posts whose posts get blown away by TNT. */
    @GameTest(structure = "worldphysics:empty", maxTicks = 100, environment = "worldphysics:tnt")
    public void tntBringsHutDown(final GameTestHelper h) {
        floor(h);
        for (final int x : new int[]{4, 8}) {
            for (final int z : new int[]{4, 8}) {
                for (int y = 1; y <= 3; y++) {
                    h.setBlock(x, y, z, Blocks.OAK_FENCE);
                }
            }
        }
        for (final BlockPos p : BlockPos.betweenClosed(3, 4, 3, 9, 4, 9)) {
            h.setBlock(p, Blocks.OBSIDIAN);
        }
        h.runAtTickTime(5, () -> {
            expect(h, 0);
            final var c = h.absolutePos(new BlockPos(6, 1, 6));
            h.getLevel().explode(null, c.getX() + 0.5, c.getY() + 0.5, c.getZ() + 0.5, 6, net.minecraft.world.level.Level.ExplosionInteraction.TNT);
        });
        h.runAtTickTime(12, () -> {
            h.assertTrue(!structures(h).isEmpty(), "hut kept floating");
            h.assertBlockPresent(Blocks.AIR, new BlockPos(6, 4, 6));
            h.succeed();
        });
    }

    /** About 2700 blocks in one piece, kept clear of the barriers the test framework puts around the area. */
    @GameTest(structure = "worldphysics:empty", maxTicks = 100, environment = "worldphysics:large", skyAccess = true)
    public void largeStructure(final GameTestHelper h) {
        floor(h);
        for (final BlockPos p : BlockPos.betweenClosed(1, 1, 1, 11, 1, 11)) {
            h.setBlock(p, Blocks.STONE);
        }
        for (final BlockPos p : BlockPos.betweenClosed(1, 2, 1, 11, 23, 11)) {
            h.setBlock(p, Blocks.STONE_BRICKS);
        }
        final long[] start = {0};
        h.runAtTickTime(5, () -> {
            expect(h, 0);
            start[0] = System.nanoTime();
            for (final BlockPos p : BlockPos.betweenClosed(1, 1, 1, 11, 1, 11)) {
                h.setBlock(p, Blocks.AIR);
            }
        });
        h.runAtTickTime(8, () -> {
            expect(h, 1);
            WorldPhysics.LOGGER.info("TEST large structure: 3 ticks took {} ms", (System.nanoTime() - start[0]) / 1_000_000);
            h.succeed();
        });
    }

    @GameTest(structure = "worldphysics:empty", maxTicks = 60, environment = "worldphysics:switch")
    public void switchedOff(final GameTestHelper h) {
        floor(h);
        h.setBlock(5, 1, 5, Blocks.STONE);
        h.setBlock(5, 2, 5, Blocks.STONE);
        Config.ENABLED.set(false);
        h.setBlock(5, 1, 5, Blocks.AIR);
        h.runAtTickTime(5, () -> {
            final int count = structures(h).size();
            Config.ENABLED.set(true);
            h.assertTrue(count == 0, "moved while switched off");
            h.assertBlockPresent(Blocks.STONE, new BlockPos(5, 2, 5));
            h.succeed();
        });
    }

    /** Water over a lava pool makes obsidian surrounded by lava. It must not turn into an endless generator. */
    @GameTest(structure = "worldphysics:empty", maxTicks = 200, environment = "worldphysics:lava")
    public void lavaAndWaterMakeNothingFall(final GameTestHelper h) {
        floor(h);
        for (final BlockPos p : BlockPos.betweenClosed(2, 1, 2, 10, 4, 10)) {
            final boolean wall = p.getX() == 2 || p.getX() == 10 || p.getZ() == 2 || p.getZ() == 10;
            h.setBlock(p, wall ? Blocks.BEDROCK : p.getY() <= 2 ? Blocks.LAVA : Blocks.AIR);
        }
        h.setBlock(6, 3, 6, Blocks.WATER);
        h.runAtTickTime(150, () -> {
            final int found = structures(h).size();
            WorldPhysics.LOGGER.info("TEST lava pool: {} structures", found);
            expect(h, 0);
            h.succeed();
        });
    }

    /**
     * Freshly generated normal terrain, with all its caves, lava, trees and lakes, must stay at rest by itself. The game itself lets
     * some sand and gravel fall into caves, though, and what loses its hold there comes down as well.
     */
    @GameTest(structure = "worldphysics:empty", maxTicks = 700, environment = "worldphysics:terrain")
    public void untouchedTerrainStaysAtRest(final GameTestHelper h) {
        final var level = h.getLevel().getServer().getLevel(net.minecraft.world.level.Level.END); // normal terrain, see flat_all_dimensions.json
        org.apache.logging.log4j.core.config.Configurator.setLevel(WorldPhysics.LOGGER.getName(), org.apache.logging.log4j.Level.DEBUG); // tells what fell and why
        final List<BlockPos> sand = new java.util.ArrayList<>();
        net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents.ENTITY_LOAD.register((entity, where) -> {
            if (where == level && entity instanceof net.minecraft.world.entity.item.FallingBlockEntity) {
                sand.add(entity.blockPosition());
            }
        });
        final int radius = 12;
        for (int x = -radius; x <= radius; x++) {
            for (int z = -radius; z <= radius; z++) {
                level.setChunkForced(x, z, true);
                level.getChunk(x, z);
            }
        }
        h.runAtTickTime(600, () -> {
            final var all = Structures.in(level);
            WorldPhysics.LOGGER.info("TEST untouched terrain: {} structures, surface block {}", all.size(), level.getBlockState(level.getHeightmapPos(net.minecraft.world.level.levelgen.Heightmap.Types.OCEAN_FLOOR, BlockPos.ZERO).below()));
            all.forEach(s -> WorldPhysics.LOGGER.info("TEST loose: {} at {}", s.states[0], s.body.position));
            h.assertTrue(level.getBlockState(level.getHeightmapPos(net.minecraft.world.level.levelgen.Heightmap.Types.OCEAN_FLOOR, BlockPos.ZERO).below()).getBlock() != Blocks.END_STONE, "this is not normal terrain");
            WorldPhysics.LOGGER.info("TEST sand and gravel fell at {} places", sand.size());
            final long unexplained = all.stream().filter(s -> sand.stream().noneMatch(at -> Math.hypot(at.getX() - s.getX(), at.getZ() - s.getZ()) < 12)).count();
            h.assertTrue(unexplained == 0 && all.size() < 5, all.size() + " structures came loose, " + unexplained + " of them without anybody touching the world");
            h.succeed();
        });
    }

    /** The exact build from the bug report: a T of diamond blocks with a one block gap above a log post. */
    @GameTest(structure = "worldphysics:empty", maxTicks = 200, environment = "worldphysics:report")
    public void diamondTFalls(final GameTestHelper h) {
        floor(h);
        for (int y = 1; y <= 4; y++) {
            h.setBlock(6, y, 6, Blocks.JUNGLE_LOG);
        }
        h.setBlock(6, 5, 6, Blocks.DIAMOND_BLOCK);
        h.setBlock(6, 6, 6, Blocks.DIAMOND_BLOCK);
        for (int x = 4; x <= 9; x++) {
            h.setBlock(x, 7, 6, Blocks.DIAMOND_BLOCK);
        }
        h.runAtTickTime(5, () -> h.getLevel().destroyBlock(h.absolutePos(new BlockPos(6, 5, 6)), false));
        h.runAtTickTime(9, () -> {
            expect(h, 1);
            h.assertBlockPresent(Blocks.AIR, new BlockPos(4, 7, 6));
            h.succeed();
        });
    }

    @GameTest(structure = "worldphysics:empty", maxTicks = 60, environment = "worldphysics:clear")
    public void clearRemovesAll(final GameTestHelper h) {
        floor(h);
        h.setBlock(5, 1, 5, Blocks.STONE);
        h.setBlock(5, 2, 5, Blocks.STONE);
        h.runAtTickTime(5, () -> h.setBlock(5, 1, 5, Blocks.AIR));
        h.runAtTickTime(10, () -> {
            expect(h, 1);
            h.assertTrue(CollapseManager.clear(h.getLevel()) >= 1, "count");
        });
        h.runAtTickTime(15, () -> {
            expect(h, 0);
            h.assertTrue(Structures.in(h.getLevel()).isEmpty(), "left over");
            h.succeed();
        });
    }
}
