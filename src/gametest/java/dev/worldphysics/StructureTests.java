package dev.worldphysics;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RotatedPillarBlock;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.joml.Quaterniond;
import org.joml.Vector3d;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Saving, standing on, mining and swimming of structures. */
@GameTestHolder(WorldPhysics.MOD_ID)
@PrefixGameTestTemplate(false)
public final class StructureTests {
    private static void floor(final GameTestHelper h) {
        fill(h, 0, 0, 0, 12, 0, 12, Blocks.BEDROCK);
    }

    private static void fill(final GameTestHelper h, final int x1, final int y1, final int z1, final int x2, final int y2, final int z2, final Block block) {
        for (final BlockPos p : BlockPos.betweenClosed(x1, y1, z1, x2, y2, z2)) {
            h.setBlock(p.immutable(), block);
        }
    }

    private static List<FallingStructure> structures(final GameTestHelper h) {
        final AABB box = h.getBounds().inflate(2);
        final List<FallingStructure> found = new ArrayList<>();
        for (final FallingStructure s : Structures.in(h.getLevel())) {
            if (!s.isRemoved() && box.contains(s.position())) {
                found.add(s);
            }
        }
        return found;
    }

    private static int items(final GameTestHelper h, final Item item) {
        return h.getLevel().getEntitiesOfClass(ItemEntity.class, h.getBounds().inflate(6)).stream()
                .map(ItemEntity::getItem).filter(s -> s.is(item)).mapToInt(ItemStack::getCount).sum();
    }

    private static int cell(final FallingStructure s, final Block block) {
        for (int i = 0; i < s.states.length; i++) {
            if (s.states[i].is(block)) {
                return i;
            }
        }
        throw new IllegalStateException("no " + block);
    }

    /** A structure in the middle of its fall survives being written and read, with everything in it. */
    @GameTest(template = "empty", timeoutTicks = 100, batch = "structures", skyAccess = true)
    public static void savedAndLoaded(final GameTestHelper h) {
        floor(h);
        h.setBlock(6, 5, 6, Blocks.STONE);
        h.setBlock(6, 6, 6, Blocks.OAK_PLANKS);
        h.setBlock(7, 6, 6, Blocks.CHEST);
        h.setBlock(5, 6, 6, SlantedBlocks.BLOCK.get().defaultBlockState());
        ((SlantedBlockEntity) h.getBlockEntity(new BlockPos(5, 6, 6))).set(Blocks.COBBLESTONE.defaultBlockState(), 1);
        ((ChestBlockEntity) h.getBlockEntity(new BlockPos(7, 6, 6))).setItem(3, new ItemStack(Items.DIAMOND, 7));
        fill(h, 6, 1, 6, 6, 4, 6, Blocks.STONE);
        h.runAtTickTime(5, () -> fill(h, 6, 1, 6, 6, 5, 6, Blocks.AIR));
        final Vector3d[] was = new Vector3d[3];
        final Quaterniond[] turn = new Quaterniond[1];
        h.runAtTickTime(14, () -> {
            h.assertTrue(structures(h).size() == 1 && items(h, Items.DIAMOND) == 0, "before saving: " + structures(h).size());
            final FallingStructure s = structures(h).getFirst();
            was[0] = new Vector3d(s.body.position);
            was[1] = new Vector3d(s.body.velocity);
            was[2] = new Vector3d(s.body.spin);
            turn[0] = new Quaterniond(s.body.rotation);
            final CompoundTag tag = new CompoundTag();
            h.assertTrue(s.save(tag), "not saved");
            s.discard();
            h.assertTrue(structures(h).isEmpty(), "still there");
            h.getLevel().addFreshEntity(EntityType.loadEntityRecursive(tag, h.getLevel(), e -> e));
            final FallingStructure n = structures(h).getFirst();
            h.assertTrue(n.body.position.distance(was[0]) < 1e-9 && n.body.velocity.distance(was[1]) < 1e-9 && n.body.spin.distance(was[2]) < 1e-9
                    && n.body.rotation.equals(turn[0], 1e-9), "moved while loading");
            h.assertTrue(n.states.length == 3 && n.sources[cell(n, SlantedBlocks.BLOCK.get())].is(Blocks.COBBLESTONE), "blocks");
        });
        final FakePlayer player = new FakePlayer(h.getLevel(), new com.mojang.authlib.GameProfile(UUID.randomUUID(), "miner"));
        player.gameMode.changeGameModeForPlayer(GameType.SURVIVAL);
        player.setShiftKeyDown(true);
        h.runAtTickTime(60, () -> {
            final FallingStructure s = structures(h).getFirst();
            h.assertTrue(s.body.velocity.length() < 1, "does not come to rest");
            Hitting.breakBlock(h.getLevel(), player, s, cell(s, Blocks.CHEST), Direction.UP);
        });
        h.runAtTickTime(65, () -> {
            h.assertTrue(items(h, Items.DIAMOND) == 7 && items(h, Items.CHEST) == 1, "chest gave " + items(h, Items.DIAMOND) + " diamonds and " + items(h, Items.CHEST) + " chests");
            h.assertTrue(structures(h).size() == 1 && structures(h).getFirst().states.length == 2, "rest");
            h.succeed();
        });
    }

    /** Mining the middle of a fallen trunk leaves two that move on their own. */
    @GameTest(template = "empty", timeoutTicks = 100, batch = "structures", skyAccess = true)
    public static void splits(final GameTestHelper h) {
        floor(h);
        h.setBlock(6, 1, 6, Blocks.STONE);
        for (int x = 4; x <= 8; x++) {
            h.setBlock(x, 2, 6, Blocks.OAK_LOG.defaultBlockState().setValue(RotatedPillarBlock.AXIS, Direction.Axis.X));
        }
        h.runAtTickTime(5, () -> h.setBlock(6, 1, 6, Blocks.AIR));
        final FakePlayer player = new FakePlayer(h.getLevel(), new com.mojang.authlib.GameProfile(UUID.randomUUID(), "miner"));
        player.gameMode.changeGameModeForPlayer(GameType.SURVIVAL);
        player.setShiftKeyDown(true);
        h.runAtTickTime(50, () -> {
            final FallingStructure s = structures(h).getFirst();
            h.assertTrue(s.body.asleep(), "still moving " + s.body.velocity);
            final BlockPos middle = h.absolutePos(new BlockPos(6, 2, 6));
            Hitting.breakBlock(h.getLevel(), player, s, s.cell(middle.getX(), middle.getY(), middle.getZ()), Direction.UP);
        });
        h.runAtTickTime(80, () -> {
            h.assertTrue(structures(h).size() == 2 && structures(h).stream().allMatch(s -> s.states.length == 2 && s.body.asleep()), "parts " + structures(h).size());
            h.assertTrue(items(h, Items.OAK_LOG) == 1, "logs " + items(h, Items.OAK_LOG));
            h.succeed();
        });
    }

    /** Animals stand on a fallen structure, bump into its side and ride along when it falls. */
    @GameTest(template = "empty", timeoutTicks = 160, batch = "structures", skyAccess = true)
    public static void standing(final GameTestHelper h) {
        floor(h);
        fill(h, 4, 3, 4, 8, 3, 8, Blocks.OAK_PLANKS);
        fill(h, 4, 1, 4, 4, 2, 4, Blocks.STONE);
        final Villager rider = h.spawn(EntityType.VILLAGER, new Vec3(6.5, 4, 6.5));
        final Villager runner = h.spawn(EntityType.VILLAGER, new Vec3(1.5, 1, 6.5));
        rider.setNoAi(true);
        runner.setNoAi(true);
        final double[] worst = {0, 0};
        h.runAtTickTime(10, () -> fill(h, 4, 1, 4, 4, 2, 4, Blocks.AIR));
        final double ground = h.absolutePos(BlockPos.ZERO).getY() + 1;
        for (int t = 2; t < 100; t++) {
            final boolean counts = t > 14;
            h.runAtTickTime(t, () -> {
                rider.move(net.minecraft.world.entity.MoverType.SELF, new Vec3(0, -0.5, 0));
                if (!counts) {
                    return;
                }
                final FallingStructure s = structures(h).getFirst();
                final double above = s.toLocal(rider.position()).y - h.absolutePos(new BlockPos(0, 4, 0)).getY();
                // on a slope only one edge of the feet touches
                final Vector3d up = s.body.rotation.transform(new Vector3d(0, 1, 0));
                worst[0] = Math.max(worst[0], Math.abs(above - 0.3 * (Math.abs(up.x) + Math.abs(up.z))));
            });
        }
        for (int t = 100; t < 140; t++) {
            h.runAtTickTime(t, () -> runner.move(net.minecraft.world.entity.MoverType.SELF, new Vec3(0.2, -0.1, 0)));
        }
        h.runAtTickTime(141, () -> {
            WorldPhysics.LOGGER.info("TEST standing: worst gap {}, rider {} above the ground, health {}, runner x {} y {}", worst[0], rider.getY() - ground, rider.getHealth(),
                    runner.getX() - h.absolutePos(BlockPos.ZERO).getX(), runner.getY() - ground);
            h.assertTrue(rider.getY() - ground > 0.9 && rider.getY() - ground < 1.1 && rider.onGround(), "rider at " + (rider.getY() - ground));
            h.assertTrue(worst[0] < 0.1, "gap " + worst[0]);
            h.assertTrue(runner.getX() - h.absolutePos(BlockPos.ZERO).getX() < 4, "walked through");
            h.succeed();
        });
    }

    /** One can walk up a leaning plank but not a wall. */
    @GameTest(template = "empty", timeoutTicks = 200, batch = "structures", skyAccess = true)
    public static void slopes(final GameTestHelper h) {
        floor(h);
        fill(h, 8, 1, 6, 8, 2, 6, Blocks.BEDROCK);
        // a ramp: put down turned, without the physics moving it
        final int[] cells = new int[3 * 7 * 3];
        final var states = new net.minecraft.world.level.block.state.BlockState[21];
        for (int i = 0; i < 21; i++) {
            cells[3 * i] = i % 7;
            cells[3 * i + 2] = i / 7;
            states[i] = Blocks.OAK_PLANKS.defaultBlockState();
        }
        final FallingStructure ramp = FallingStructure.create(h.getLevel(), cells, states, new CompoundTag[21]);
        final Vec3 at = h.absoluteVec(new Vec3(5.5, 1.9, 6.5));
        ramp.body.place(new Vector3d(at.x, at.y, at.z), new Quaterniond().rotationZ(Math.toRadians(25)), new Vector3d(), new Vector3d());
        ramp.body.sleep();
        ramp.follow();
        h.getLevel().addFreshEntity(ramp);
        final Villager walker = h.spawn(EntityType.VILLAGER, new Vec3(1.2, 1, 6.5));
        walker.setNoAi(true);
        final double[] best = {0};
        final double ground = h.absolutePos(BlockPos.ZERO).getY() + 1;
        for (int t = 10; t < 90; t++) {
            h.runAtTickTime(t, () -> {
                ramp.body.sleep();
                walker.move(net.minecraft.world.entity.MoverType.SELF, new Vec3(0.1, -0.08, 0));
                best[0] = Math.max(best[0], walker.getY() - ground);
            });
        }
        h.runAtTickTime(91, () -> {
            WorldPhysics.LOGGER.info("TEST slope: got up to {}", best[0]);
            h.assertTrue(best[0] > 2.5, "only " + best[0]);
            h.succeed();
        });
    }

    private static void tree(final GameTestHelper h, final int x, final int z) {
        fill(h, x, 1, z, x, 6, z, Blocks.OAK_LOG);
        for (final BlockPos p : BlockPos.betweenClosed(x - 2, 4, z - 2, x + 2, 7, z + 2)) {
            final int side = Math.abs(p.getX() - x) + Math.abs(p.getZ() - z);
            if ((side > 0 || p.getY() == 7) && side < (p.getY() < 6 ? 4 : 2)) {
                h.setBlock(p.immutable(), Blocks.OAK_LEAVES.defaultBlockState().setValue(net.minecraft.world.level.block.LeavesBlock.DISTANCE, Math.max(1, side)));
            }
        }
    }

    /** @return how many leaves are left; nothing may be stuck in the ground or in another block */
    private static long crown(final GameTestHelper h, final String name, final int before) {
        final FallingStructure s = structures(h).stream().max(java.util.Comparator.comparingInt(x -> x.states.length)).orElseThrow();
        double deepest = 0;
        for (int i = 0; i < s.states.length; i++) {
            for (int k = 0; k < 8; k++) {
                final Vec3 p = s.toWorld(new Vec3(s.cells[3 * i] + (k & 1), s.cells[3 * i + 1] + (k >> 1 & 1), s.cells[3 * i + 2] + (k >> 2 & 1)));
                deepest = Math.max(deepest, h.absolutePos(BlockPos.ZERO).getY() + 1 - p.y);
            }
        }
        final long left = java.util.Arrays.stream(s.states).filter(b -> b.is(Blocks.OAK_LEAVES)).count();
        WorldPhysics.LOGGER.info("TEST crown {}: {} of {} leaves left, tilt {}, deepest corner {}, rests {}, height {}, structures {}", name, left, before, s.body.turnedOver(), deepest, s.body.asleep(),
                s.getY() - h.absolutePos(BlockPos.ZERO).getY() - 1, structures(h).size());
        h.assertTrue(s.body.turnedOver() > 60, "did not fall over: " + s.body.turnedOver());
        h.assertTrue(deepest < 0.1, "stuck in the ground by " + deepest);
        h.assertTrue(left <= before && left > before / 2, "leaves left " + left);
        return left;
    }

    /** A crown breaks where it hits the ground, and what is left lies on it. */
    @GameTest(template = "empty", timeoutTicks = 260, batch = "structures", skyAccess = true)
    public static void leavesBreak(final GameTestHelper h) {
        floor(h);
        tree(h, 3, 6);
        final long before = 2 * 20 + 4 + 5;
        h.runAtTickTime(5, () -> {
            Chopping.manager.pushNext(h.getLevel(), h.absolutePos(new BlockPos(3, 1, 6)), new Vector3d(1, 0, 0));
            h.setBlock(3, 1, 6, Blocks.AIR);
        });
        h.runAtTickTime(240, () -> {
            crown(h, "ground", (int) before);
            h.succeed();
        });
    }

    /** Trees do not get stuck in the crown of their neighbour. */
    @GameTest(template = "empty", timeoutTicks = 260, batch = "structures", skyAccess = true)
    public static void leavesBreakOnNeighbour(final GameTestHelper h) {
        floor(h);
        tree(h, 3, 4);
        tree(h, 7, 8);
        h.runAtTickTime(5, () -> {
            Chopping.manager.pushNext(h.getLevel(), h.absolutePos(new BlockPos(3, 1, 4)), new Vector3d(1, 0, 0));
            h.setBlock(3, 1, 4, Blocks.AIR);
        });
        h.runAtTickTime(240, () -> {
            crown(h, "neighbour", 49);
            h.assertBlockPresent(Blocks.OAK_LOG, new BlockPos(7, 3, 8));
            h.succeed();
        });
    }

    /** TNT tears a hole into a structure, throws the rest around, spares obsidian and sets off other TNT. */
    @GameTest(template = "empty", timeoutTicks = 100, batch = "blast", skyAccess = true)
    public static void tnt(final GameTestHelper h) {
        floor(h);
        h.setBlock(6, 1, 6, Blocks.SCAFFOLDING);
        fill(h, 3, 2, 5, 9, 2, 7, Blocks.OAK_PLANKS);
        h.setBlock(9, 3, 6, Blocks.TNT);
        h.setBlock(3, 3, 6, Blocks.OBSIDIAN);
        h.runAtTickTime(5, () -> h.setBlock(6, 1, 6, Blocks.AIR));
        h.runAtTickTime(40, () -> {
            final int before = structures(h).stream().mapToInt(s -> s.states.length).sum();
            h.assertTrue(before == 23, "blocks before " + before);
            final Vec3 at = h.absoluteVec(new Vec3(8, 2.6, 6.5));
            h.getLevel().explode(null, at.x, at.y, at.z, 4, net.minecraft.world.level.Level.ExplosionInteraction.TNT);
            final int after = structures(h).stream().mapToInt(s -> s.states.length).sum();
            final double fastest = structures(h).stream().mapToDouble(s -> s.body.velocity.length()).max().orElse(0);
            WorldPhysics.LOGGER.info("TEST tnt: {} of {} blocks left in {} parts, fastest {}, primed {}", after, before, structures(h).size(), fastest, h.getEntities(EntityType.TNT).size());
            h.assertTrue(after < before - 5 && after >= 1, "blocks after " + after);
            h.assertTrue(structures(h).stream().anyMatch(s -> java.util.Arrays.stream(s.states).anyMatch(b -> b.is(Blocks.OBSIDIAN))), "obsidian gone");
            h.assertTrue(fastest > 1 && fastest < 30, "speed " + fastest);
            h.assertTrue(h.getEntities(EntityType.TNT).size() == 1, "second TNT");
            h.succeed();
        });
    }

    /** Wood swims, stone sinks. */
    @GameTest(template = "empty", timeoutTicks = 260, batch = "structures", skyAccess = true)
    public static void water(final GameTestHelper h) {
        floor(h);
        fill(h, 1, 1, 1, 11, 4, 11, Blocks.BEDROCK);
        fill(h, 2, 1, 2, 10, 4, 10, Blocks.WATER);
        fill(h, 4, 6, 4, 4, 6, 6, Blocks.OAK_PLANKS);
        fill(h, 8, 6, 4, 8, 6, 6, Blocks.STONE);
        final double ground = h.absolutePos(BlockPos.ZERO).getY() + 1;
        h.runAtTickTime(5, () -> {
            h.getLevel().updateNeighborsAt(h.absolutePos(new BlockPos(4, 6, 5)), Blocks.AIR);
            h.getLevel().updateNeighborsAt(h.absolutePos(new BlockPos(8, 6, 5)), Blocks.AIR);
        });
        h.runAtTickTime(240, () -> {
            for (final FallingStructure s : structures(h)) {
                final double y = s.body.position.y - ground;
                WorldPhysics.LOGGER.info("TEST water: {} at {} speed {} rests {}", s.states[0], y, s.body.velocity.length(), s.body.asleep());
                h.assertTrue(s.states[0].is(Blocks.STONE) ? y < 0.7 : y > 3 && y < 4.5, s.states[0] + " at " + y);
            }
            h.assertTrue(structures(h).size() == 2, "structures " + structures(h).size());
            h.succeed();
        });
    }

    /** A structure at rest falls on when the block below it goes away. */
    @GameTest(template = "empty", timeoutTicks = 100, batch = "structures", skyAccess = true)
    public static void wakesUp(final GameTestHelper h) {
        floor(h);
        h.setBlock(6, 3, 6, Blocks.BEDROCK);
        h.setBlock(6, 4, 6, Blocks.SCAFFOLDING);
        h.setBlock(6, 5, 6, Blocks.STONE);
        h.runAtTickTime(5, () -> h.setBlock(6, 4, 6, Blocks.AIR));
        h.runAtTickTime(50, () -> {
            h.assertTrue(structures(h).size() == 1 && structures(h).getFirst().body.asleep(), "not at rest");
            h.setBlock(6, 3, 6, Blocks.AIR);
        });
        h.runAtTickTime(80, () -> {
            final double y = structures(h).getFirst().getY() - h.absolutePos(BlockPos.ZERO).getY();
            h.assertTrue(y < 1.6, "hangs at " + y);
            h.succeed();
        });
    }

    private StructureTests() {
    }
}
