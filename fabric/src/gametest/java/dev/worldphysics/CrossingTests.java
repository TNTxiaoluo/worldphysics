package dev.worldphysics;

import net.fabricmc.fabric.api.entity.FakePlayer;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.Container;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.LeverBlock;
import net.minecraft.world.level.block.RedstoneLampBlock;
import net.minecraft.world.level.block.piston.PistonBaseBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.AttachFace;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.ChestType;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

import static dev.worldphysics.WorkingTests.click;
import static dev.worldphysics.WorkingTests.floor;
import static dev.worldphysics.WorkingTests.holding;
import static dev.worldphysics.WorkingTests.planks;
import static dev.worldphysics.WorkingTests.player;
import static dev.worldphysics.WorkingTests.same;
import static dev.worldphysics.WorkingTests.state;
import static dev.worldphysics.WorkingTests.turn;

/** What reaches across the gap between structures and the world: pistons, wire and hoppers. And water in structures. */
public final class CrossingTests {
    private static final BlockState LEVER = Blocks.LEVER.defaultBlockState().setValue(LeverBlock.FACE, AttachFace.FLOOR);

    private static void fill(final GameTestHelper h, final int x, final int y, final int z, final int x2, final int y2, final int z2, final BlockState state) {
        for (final BlockPos p : BlockPos.betweenClosed(x, y, z, x2, y2, z2)) {
            h.setBlock(p.immutable(), state);
        }
    }

    private static void fill(final GameTestHelper h, final int x, final int y, final int z, final int x2, final int y2, final int z2, final Block block) {
        fill(h, x, y, z, x2, y2, z2, block.defaultBlockState());
    }

    /** Only the blocks in this box become a structure. It lies still, as nothing needs to fall. */
    private static FallingStructure part(final GameTestHelper h, final int x, final int y, final int z, final int x2, final int y2, final int z2) {
        final List<BlockPos> blocks = new ArrayList<>();
        for (final BlockPos p : BlockPos.betweenClosed(x, y, z, x2, y2, z2)) {
            if (!h.getBlockState(p).isAir()) {
                blocks.add(h.absolutePos(p));
            }
        }
        return Structures.start(h.getLevel(), blocks);
    }

    private static List<FallingStructure> all(final GameTestHelper h) {
        final var box = h.getBounds().inflate(3);
        return Structures.in(h.getLevel()).stream().filter(s -> !s.isRemoved() && box.contains(s.position())).toList();
    }

    private static void is(final GameTestHelper h, final Block block, final int x, final int y, final int z) {
        same(h, "block at " + x + " " + y + " " + z, h.getBlockState(new BlockPos(x, y, z)).getBlock(), block);
    }

    private static Vec3 went(final GameTestHelper h, final FallingStructure s) {
        final Vec3 from = Vec3.atLowerCornerOf(h.absolutePos(new BlockPos(3, 1, 5)));
        return s.toWorld(from).subtract(from);
    }

    // ---- Pistons

    /** A sticky piston at the end of some planks, with a stone in front and rails of bedrock below what it pushes. */
    private static FallingStructure pusher(final GameTestHelper h) {
        floor(h);
        planks(h, 1);
        h.setBlock(8, 2, 6, Blocks.STICKY_PISTON.defaultBlockState().setValue(PistonBaseBlock.FACING, Direction.EAST));
        h.setBlock(9, 2, 6, Blocks.STONE);
        h.setBlock(8, 2, 5, LEVER);
        fill(h, 10, 1, 5, 12, 1, 7, Blocks.BEDROCK);
        return part(h, 3, 1, 5, 9, 2, 7);
    }

    private static void pull(final GameTestHelper h, final FallingStructure s) {
        click(h, player(h, s, new BlockPos(6, 1, 6), Direction.UP), s, 8, 2, 5, Direction.UP);
    }

    @GameTest(structure = "worldphysics:empty", maxTicks = 60, environment = "worldphysics:break", skyAccess = true)
    public void pistonPushesTerrain(final GameTestHelper h) {
        final FallingStructure s = pusher(h);
        fill(h, 10, 2, 6, 11, 2, 6, Blocks.BRICKS);
        h.runAtTickTime(10, () -> pull(h, s));
        for (int tick = 11; tick <= 15; tick++) {
            // What slides in the world must not take the large box of the structure along.
            h.runAtTickTime(tick, () -> h.assertTrue(s.position().distanceTo(new Vec3(s.body.position.x, s.body.position.y, s.body.position.z)) < 0.1, "it is shown at " + s.position() + " but is at " + s.body.position));
        }
        h.runAtTickTime(20, () -> {
            same(h, "pushed stone", state(h, s, 10, 2, 6).getBlock(), Blocks.STONE);
            is(h, Blocks.AIR, 10, 2, 6);
            is(h, Blocks.BRICKS, 11, 2, 6);
            is(h, Blocks.BRICKS, 12, 2, 6);
            h.assertTrue(Math.abs(went(h, s).x) < 0.3, "it moved itself by " + went(h, s));
            pull(h, s);
        });
        h.runAtTickTime(30, () -> {
            same(h, "pulled stone", state(h, s, 9, 2, 6).getBlock(), Blocks.STONE);
            is(h, Blocks.BRICKS, 11, 2, 6);
            h.succeed();
        });
    }

    @GameTest(structure = "worldphysics:empty", maxTicks = 60, environment = "worldphysics:break", skyAccess = true)
    public void pistonPushesOther(final GameTestHelper h) {
        final FallingStructure s = pusher(h);
        fill(h, 10, 2, 5, 11, 2, 7, Blocks.OAK_PLANKS);
        final FallingStructure other = part(h, 10, 2, 5, 11, 2, 7);
        final double before = other.getX();
        h.runAtTickTime(10, () -> pull(h, s));
        h.runAtTickTime(20, () -> {
            same(h, "pushed stone", state(h, s, 10, 2, 6).getBlock(), Blocks.STONE);
            h.assertTrue(other.getX() - before > 0.8 && other.getX() - before < 1.3, "the other one went " + (other.getX() - before));
            h.succeed();
        });
    }

    @GameTest(structure = "worldphysics:empty", maxTicks = 60, environment = "worldphysics:break", skyAccess = true)
    public void pistonPushesItself(final GameTestHelper h) {
        final FallingStructure s = pusher(h);
        h.setBlock(10, 2, 6, Blocks.BEDROCK);
        h.runAtTickTime(10, () -> pull(h, s));
        h.runAtTickTime(20, () -> {
            same(h, "pushed stone", state(h, s, 10, 2, 6).getBlock(), Blocks.STONE);
            is(h, Blocks.BEDROCK, 10, 2, 6);
            h.assertTrue(went(h, s).x < -0.8, "it only went " + went(h, s));
            h.succeed();
        });
    }

    @GameTest(structure = "worldphysics:empty", maxTicks = 60, environment = "worldphysics:break", skyAccess = true)
    public void pistonIsStuck(final GameTestHelper h) {
        final FallingStructure s = pusher(h);
        h.setBlock(10, 2, 6, Blocks.BEDROCK);
        fill(h, 1, 1, 5, 2, 1, 7, Blocks.BEDROCK);
        h.runAtTickTime(10, () -> pull(h, s));
        h.runAtTickTime(20, () -> {
            same(h, "piston", state(h, s, 8, 2, 6).getValue(PistonBaseBlock.EXTENDED), false);
            same(h, "stone", state(h, s, 9, 2, 6).getBlock(), Blocks.STONE);
            h.succeed();
        });
    }

    // ---- Wire

    private static FallingStructure wires(final GameTestHelper h, final BlockState end) {
        floor(h);
        planks(h, 1);
        fill(h, 4, 2, 6, 9, 2, 6, Blocks.REDSTONE_WIRE);
        h.setBlock(3, 2, 6, end);
        return part(h, 3, 1, 5, 9, 2, 7);
    }

    private static int power(final GameTestHelper h, final int x, final int y, final int z) {
        return h.getBlockState(new BlockPos(x, y, z)).getValue(BlockStateProperties.POWER);
    }

    private static void lever(final GameTestHelper h, final FallingStructure s) {
        click(h, player(h, s, new BlockPos(6, 1, 6), Direction.UP), s, 3, 2, 6, Direction.UP);
    }

    @GameTest(structure = "worldphysics:empty", maxTicks = 100, environment = "worldphysics:break", skyAccess = true)
    public void wireToWorld(final GameTestHelper h) {
        final FallingStructure s = wires(h, LEVER);
        fill(h, 10, 1, 6, 11, 1, 6, Blocks.REDSTONE_WIRE);
        h.setBlock(12, 1, 6, Blocks.REDSTONE_LAMP);
        h.runAtTickTime(20, () -> lever(h, s));
        h.runAtTickTime(30, () -> {
            same(h, "last wire of the structure", state(h, s, 9, 2, 6).getValue(BlockStateProperties.POWER), 10);
            same(h, "first wire", power(h, 10, 1, 6), 9);
            same(h, "second wire", power(h, 11, 1, 6), 8);
            same(h, "lamp", h.getBlockState(new BlockPos(12, 1, 6)).getValue(RedstoneLampBlock.LIT), true);
            lever(h, s);
        });
        h.runAtTickTime(75, () -> {
            same(h, "last wire of the structure afterwards", state(h, s, 9, 2, 6).getValue(BlockStateProperties.POWER), 0);
            same(h, "first wire afterwards", power(h, 10, 1, 6), 0);
            same(h, "lamp afterwards", h.getBlockState(new BlockPos(12, 1, 6)).getValue(RedstoneLampBlock.LIT), false);
            h.succeed();
        });
    }

    @GameTest(structure = "worldphysics:empty", maxTicks = 100, environment = "worldphysics:break", skyAccess = true)
    public void wireFromWorld(final GameTestHelper h) {
        final FallingStructure s = wires(h, Blocks.REDSTONE_LAMP.defaultBlockState());
        fill(h, 10, 1, 6, 11, 1, 6, Blocks.BEDROCK);
        h.setBlock(10, 2, 6, Blocks.REDSTONE_WIRE);
        h.runAtTickTime(20, () -> h.setBlock(11, 2, 6, Blocks.REDSTONE_BLOCK));
        h.runAtTickTime(35, () -> {
            same(h, "wire of the world", power(h, 10, 2, 6), 15);
            same(h, "last wire of the structure", state(h, s, 9, 2, 6).getValue(BlockStateProperties.POWER), 14);
            same(h, "lamp", state(h, s, 3, 2, 6).getValue(RedstoneLampBlock.LIT), true);
            h.setBlock(11, 2, 6, Blocks.AIR);
        });
        h.runAtTickTime(80, () -> {
            same(h, "wire of the world afterwards", power(h, 10, 2, 6), 0);
            same(h, "lamp afterwards", state(h, s, 3, 2, 6).getValue(RedstoneLampBlock.LIT), false);
            h.succeed();
        });
    }

    @GameTest(structure = "worldphysics:empty", maxTicks = 60, environment = "worldphysics:break", skyAccess = true)
    public void wireUpAStep(final GameTestHelper h) {
        final FallingStructure s = wires(h, LEVER);
        fill(h, 10, 1, 6, 10, 2, 6, Blocks.STONE); // the wire also powers this, which does not count for other wire
        h.setBlock(10, 3, 6, Blocks.REDSTONE_WIRE);
        h.runAtTickTime(20, () -> lever(h, s));
        h.runAtTickTime(30, () -> {
            same(h, "wire on the step", power(h, 10, 3, 6), 9);
            h.succeed();
        });
    }

    // ---- Hoppers

    private static Container container(final GameTestHelper h, final int x, final int y, final int z) {
        return (Container) h.getLevel().getBlockEntity(h.absolutePos(new BlockPos(x, y, z)));
    }

    private static Container inside(final GameTestHelper h, final FallingStructure s, final int x, final int y, final int z) {
        final BlockPos pos = h.absolutePos(new BlockPos(x, y, z));
        return Opening.inside(s, s.cell(pos.getX(), pos.getY(), pos.getZ()));
    }

    /** A double chest and a furnace lie on hoppers of the world. */
    @GameTest(structure = "worldphysics:empty", maxTicks = 110, environment = "worldphysics:break", skyAccess = true)
    public void hopperTakesFromStructure(final GameTestHelper h) {
        floor(h);
        planks(h, 2);
        final BlockState chest = Blocks.CHEST.defaultBlockState().setValue(ChestBlock.FACING, Direction.NORTH);
        h.setBlock(4, 2, 6, chest.setValue(ChestBlock.TYPE, ChestType.LEFT));
        h.setBlock(5, 2, 6, chest.setValue(ChestBlock.TYPE, ChestType.RIGHT));
        h.setBlock(8, 2, 6, Blocks.FURNACE);
        container(h, 4, 2, 6).setItem(3, new ItemStack(Items.DIAMOND, 3));
        container(h, 5, 2, 6).setItem(20, new ItemStack(Items.EMERALD, 2));
        container(h, 8, 2, 6).setItem(0, new ItemStack(Items.RAW_IRON, 4));
        container(h, 8, 2, 6).setItem(2, new ItemStack(Items.GOLD_INGOT, 2));
        h.setBlock(4, 1, 6, Blocks.HOPPER);
        h.setBlock(8, 1, 6, Blocks.HOPPER);
        final FallingStructure s = part(h, 3, 2, 5, 9, 2, 7);
        h.runAtTickTime(85, () -> {
            same(h, "diamonds", container(h, 4, 1, 6).countItem(Items.DIAMOND), 3);
            same(h, "emeralds", container(h, 4, 1, 6).countItem(Items.EMERALD), 2);
            same(h, "gold", container(h, 8, 1, 6).countItem(Items.GOLD_INGOT), 2);
            same(h, "iron", container(h, 8, 1, 6).countItem(Items.RAW_IRON), 0);
            same(h, "left in the chest", inside(h, s, 4, 2, 6).countItem(Items.DIAMOND), 0);
            h.succeed();
        });
    }

    /** One hopper of the world fills a chest of a structure from above, one of the structure fills one of the world below. */
    @GameTest(structure = "worldphysics:empty", maxTicks = 110, environment = "worldphysics:break", skyAccess = true)
    public void hopperGivesToStructure(final GameTestHelper h) {
        floor(h);
        planks(h, 3);
        h.setBlock(4, 3, 6, Blocks.CHEST);
        h.setBlock(8, 3, 6, Blocks.HOPPER);
        container(h, 8, 3, 6).setItem(0, new ItemStack(Items.EMERALD, 3));
        fill(h, 6, 1, 5, 6, 2, 7, Blocks.BEDROCK);
        fill(h, 3, 1, 5, 3, 2, 7, Blocks.BEDROCK);
        final FallingStructure s = part(h, 3, 3, 5, 9, 3, 7);
        h.setBlock(8, 1, 6, Blocks.BEDROCK);
        h.setBlock(4, 4, 5, Blocks.BEDROCK);
        h.setBlock(4, 4, 6, Blocks.HOPPER);
        container(h, 4, 4, 6).setItem(0, new ItemStack(Items.DIAMOND, 3));
        h.setBlock(8, 2, 6, Blocks.CHEST);
        h.runAtTickTime(85, () -> {
            same(h, "diamonds", inside(h, s, 4, 3, 6).countItem(Items.DIAMOND), 3);
            same(h, "emeralds", container(h, 8, 2, 6).countItem(Items.EMERALD), 3);
            h.succeed();
        });
    }

    // ---- Water

    /** A tub of planks, 7 long. */
    private static FallingStructure tub(final GameTestHelper h) {
        floor(h);
        fill(h, 2, 1, 4, 10, 3, 8, Blocks.OAK_PLANKS);
        fill(h, 3, 2, 5, 9, 3, 7, Blocks.AIR);
        return part(h, 2, 1, 4, 10, 3, 8);
    }

    private static int level(final GameTestHelper h, final FallingStructure s, final int x, final int y, final int z) {
        return Flowing.level(state(h, s, x, y, z));
    }

    private static boolean holds(final FakePlayer player, final Item item) {
        return player.getMainHandItem().is(item);
    }

    @GameTest(structure = "worldphysics:empty", maxTicks = 230, environment = "worldphysics:break", skyAccess = true)
    public void waterStays(final GameTestHelper h) {
        final FallingStructure s = tub(h);
        final FakePlayer player = player(h, s, new BlockPos(3, 1, 6), Direction.UP);
        h.runAtTickTime(20, () -> {
            holding(player, Items.WATER_BUCKET, 1);
            click(h, player, s, 3, 1, 6, Direction.UP);
            h.assertTrue(holds(player, Items.BUCKET), "still holding " + player.getMainHandItem());
        });
        h.runAtTickTime(90, () -> {
            same(h, "source", level(h, s, 3, 2, 6), 0);
            same(h, "near", level(h, s, 4, 2, 6), 1);
            same(h, "far", level(h, s, 9, 2, 6), 6);
            same(h, "corner", level(h, s, 9, 2, 5), 7);
            same(h, "above", level(h, s, 4, 3, 6), -1);
            is(h, Blocks.AIR, 1, 1, 6);
            same(h, "structures", all(h).size(), 1);
            h.assertTrue(s.body.asleep(), "it does not rest");
            click(h, player, s, 3, 2, 6, Direction.UP);
            h.assertTrue(holds(player, Items.WATER_BUCKET), "still holding " + player.getMainHandItem());
        });
        h.runAtTickTime(200, () -> {
            for (int x = 3; x <= 9; x++) {
                same(h, "water at " + x, level(h, s, x, 2, 6), -1);
            }
            h.succeed();
        });
    }

    /** Two sources make more, torches are washed away, and a hole in the floor lets it fall onto the ground below. */
    @GameTest(structure = "worldphysics:empty", maxTicks = 150, environment = "worldphysics:break", skyAccess = true)
    public void waterFlows(final GameTestHelper h) {
        final FallingStructure s = tub(h);
        final FakePlayer player = player(h, s, new BlockPos(3, 1, 6), Direction.UP);
        Within.run(s, within -> {
            h.setBlock(5, 2, 6, Blocks.TORCH);
            h.setBlock(6, 2, 6, Blocks.FIRE);
            return true;
        });
        h.runAtTickTime(20, () -> {
            holding(player, Items.WATER_BUCKET, 1);
            click(h, player, s, 3, 1, 5, Direction.UP);
            holding(player, Items.WATER_BUCKET, 1);
            click(h, player, s, 3, 1, 7, Direction.UP);
        });
        h.runAtTickTime(80, () -> {
            same(h, "between two", level(h, s, 3, 2, 6), 0);
            h.assertTrue(level(h, s, 5, 2, 6) > 0 && level(h, s, 6, 2, 6) > 0, "torch or fire is still there");
            same(h, "torches", h.getLevel().getEntitiesOfClass(ItemEntity.class, h.getBounds().inflate(2)).stream().filter(i -> i.getItem().is(Items.TORCH)).mapToInt(i -> i.getItem().getCount()).sum(), 1);
            Within.run(s, within -> h.getLevel().setBlockAndUpdate(h.absolutePos(new BlockPos(4, 1, 6)), Blocks.AIR.defaultBlockState()));
        });
        h.runAtTickTime(120, () -> {
            same(h, "in the hole", level(h, s, 4, 1, 6), -1);
            same(h, "structures", all(h).size(), 1);
            h.succeed();
        });
    }

    @GameTest(structure = "worldphysics:empty", maxTicks = 80, environment = "worldphysics:break", skyAccess = true)
    public void waterSpills(final GameTestHelper h) {
        final FallingStructure s = tub(h);
        final FakePlayer player = player(h, s, new BlockPos(3, 1, 6), Direction.UP);
        h.runAtTickTime(10, () -> {
            holding(player, Items.WATER_BUCKET, 1);
            click(h, player, s, 3, 1, 6, Direction.UP);
        });
        h.runAtTickTime(40, () -> {
            h.assertTrue(s.wet, "no water");
            turn(s, 80, 6);
        });
        h.runAtTickTime(50, () -> {
            h.assertTrue(!s.wet && level(h, s, 3, 2, 6) < 0, "it is still full");
            h.succeed();
        });
    }
}