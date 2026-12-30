package dev.worldphysics;

import net.fabricmc.fabric.api.entity.FakePlayer;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.item.PrimedTnt;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.alchemy.PotionContents;
import net.minecraft.world.item.alchemy.Potions;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.HopperBlock;
import net.minecraft.world.level.block.LayeredCauldronBlock;
import net.minecraft.world.level.block.LeverBlock;
import net.minecraft.world.level.block.RedstoneLampBlock;
import net.minecraft.world.level.block.RepeaterBlock;
import net.minecraft.world.level.block.entity.BrewingStandBlockEntity;
import net.minecraft.world.level.block.entity.HopperBlockEntity;
import net.minecraft.world.level.block.piston.PistonBaseBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.AttachFace;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaterniond;
import org.joml.Vector3d;

import java.util.Arrays;
import java.util.List;

import static dev.worldphysics.WorkingTests.click;
import static dev.worldphysics.WorkingTests.floor;
import static dev.worldphysics.WorkingTests.holding;
import static dev.worldphysics.WorkingTests.items;
import static dev.worldphysics.WorkingTests.loose;
import static dev.worldphysics.WorkingTests.planks;
import static dev.worldphysics.WorkingTests.player;
import static dev.worldphysics.WorkingTests.same;
import static dev.worldphysics.WorkingTests.state;
import static dev.worldphysics.WorkingTests.turn;

/** Pistons, hoppers, fire, buckets and bone meal in structures, and redstone between them and the world. */
public final class LinkingTests {
    private static final BlockState LEVER = Blocks.LEVER.defaultBlockState().setValue(LeverBlock.FACE, AttachFace.FLOOR);

    private static int count(final FallingStructure s, final Block block) {
        return (int) Arrays.stream(s.states).filter(b -> b.is(block)).count();
    }

    private static BlockPos world(final GameTestHelper h, final FallingStructure s, final int x, final int y, final int z) {
        return BlockPos.containing(s.toWorld(Vec3.atCenterOf(h.absolutePos(new BlockPos(x, y, z)))));
    }

    private static List<FallingStructure> all(final GameTestHelper h) {
        final AABB box = h.getBounds().inflate(3);
        return Structures.in(h.getLevel()).stream().filter(s -> !s.isRemoved() && box.contains(s.position())).toList();
    }

    /** Pistons push and pull blocks of their structure, but not if neither the terrain nor the structure can go anywhere. */
    @GameTest(structure = "worldphysics:empty", maxTicks = 60, environment = "worldphysics:break", skyAccess = true)
    public void pistons(final GameTestHelper h) {
        floor(h);
        planks(h, 1);
        h.setBlock(4, 2, 6, Blocks.STICKY_PISTON.defaultBlockState().setValue(PistonBaseBlock.FACING, Direction.EAST));
        h.setBlock(5, 2, 6, Blocks.STONE);
        h.setBlock(7, 2, 6, Blocks.TORCH);
        h.setBlock(4, 2, 5, LEVER);
        h.setBlock(9, 2, 6, Blocks.PISTON.defaultBlockState().setValue(PistonBaseBlock.FACING, Direction.UP));
        h.setBlock(9, 3, 6, Blocks.GOLD_BLOCK);
        h.setBlock(9, 2, 5, LEVER);
        final FallingStructure s = loose(h);
        turn(s, 90, 6);
        final int count = s.states.length;
        final FakePlayer player = player(h, s, new BlockPos(6, 2, 6), Direction.UP);

        click(h, player, s, 4, 2, 5, Direction.UP);
        same(h, "piston", state(h, s, 4, 2, 6).getValue(PistonBaseBlock.EXTENDED), true);
        same(h, "arm", state(h, s, 5, 2, 6).getBlock(), Blocks.PISTON_HEAD);
        same(h, "pushed block", state(h, s, 6, 2, 6).getBlock(), Blocks.STONE);
        same(h, "blocks with the arm", s.states.length, count + 1);
        click(h, player, s, 4, 2, 5, Direction.UP);
        same(h, "piston again", state(h, s, 4, 2, 6).getValue(PistonBaseBlock.EXTENDED), false);
        same(h, "pulled block", state(h, s, 5, 2, 6).getBlock(), Blocks.STONE);
        h.assertTrue(state(h, s, 6, 2, 6).isAir(), "left behind: " + state(h, s, 6, 2, 6));

        final BlockPos wall = world(h, s, 6, 2, 6), behind = world(h, s, 2, 1, 6); // otherwise it would push itself away
        h.getLevel().setBlockAndUpdate(wall, Blocks.BEDROCK.defaultBlockState());
        h.getLevel().setBlockAndUpdate(behind, Blocks.BEDROCK.defaultBlockState());
        click(h, player, s, 4, 2, 5, Direction.UP);
        same(h, "piston in front of bedrock", state(h, s, 4, 2, 6).getValue(PistonBaseBlock.EXTENDED), false);
        same(h, "block in front of bedrock", state(h, s, 5, 2, 6).getBlock(), Blocks.STONE);
        h.getLevel().setBlockAndUpdate(wall, Blocks.AIR.defaultBlockState());
        h.getLevel().setBlockAndUpdate(behind, Blocks.AIR.defaultBlockState());

        click(h, player, s, 9, 2, 5, Direction.UP);
        same(h, "gold", state(h, s, 9, 4, 6).getBlock(), Blocks.GOLD_BLOCK);
        click(h, player, s, 9, 2, 5, Direction.UP);
        same(h, "gold in the structure", count(s, Blocks.GOLD_BLOCK), 0); // nothing holds it any more
        same(h, "structures", all(h).size(), 2);
        h.succeed();
    }

    /** Hoppers pass on what is in them and take what lies on them, but not when they are upside down. */
    @GameTest(structure = "worldphysics:empty", maxTicks = 140, environment = "worldphysics:break", skyAccess = true)
    public void hoppers(final GameTestHelper h) {
        floor(h);
        planks(h, 1);
        final BlockState down = Blocks.HOPPER.defaultBlockState().setValue(HopperBlock.FACING, Direction.DOWN);
        h.setBlock(5, 2, 6, Blocks.CHEST);
        h.setBlock(5, 3, 6, down);
        h.getBlockEntity(new BlockPos(5, 3, 6), HopperBlockEntity.class).setItem(0, new ItemStack(Items.DIAMOND, 3));
        h.setBlock(8, 2, 6, Blocks.CHEST);
        h.setBlock(8, 3, 6, down.setValue(HopperBlock.ENABLED, false));
        h.setBlock(8, 3, 5, Blocks.REDSTONE_BLOCK);
        h.getBlockEntity(new BlockPos(8, 3, 6), HopperBlockEntity.class).setItem(0, new ItemStack(Items.DIAMOND, 3));
        final FallingStructure s = loose(h);
        turn(s, 0, 0.02);
        final Vec3 above = s.toWorld(Vec3.atCenterOf(h.absolutePos(new BlockPos(5, 3, 6)))).add(0, 0.7, 0);
        final ItemEntity item = new ItemEntity(h.getLevel(), above.x, above.y, above.z, new ItemStack(Items.EMERALD, 2), 0, 0, 0);
        h.getLevel().addFreshEntity(item);
        final BlockPos chest = h.absolutePos(new BlockPos(5, 2, 6)), locked = h.absolutePos(new BlockPos(8, 2, 6));
        h.runAtTickTime(110, () -> {
            final Opening.Inside a = Opening.inside(s, s.cell(chest.getX(), chest.getY(), chest.getZ())), b = Opening.inside(s, s.cell(locked.getX(), locked.getY(), locked.getZ()));
            same(h, "diamonds", a.countItem(Items.DIAMOND), 3);
            same(h, "emeralds", a.countItem(Items.EMERALD), 2);
            h.assertTrue(item.isRemoved(), "the item is still there");
            same(h, "diamonds behind a locked hopper", b.countItem(Items.DIAMOND), 0);
            h.succeed();
        });
    }

    /** Fire on wood burns the structure, TNT is lit, buckets pour into the world, cauldrons fill, trees grow. */
    @GameTest(structure = "worldphysics:empty", maxTicks = 40, environment = "worldphysics:break", skyAccess = true)
    public void tools(final GameTestHelper h) {
        floor(h);
        planks(h, 1);
        h.setBlock(4, 2, 6, Blocks.TNT);
        h.setBlock(6, 2, 6, Blocks.CAULDRON);
        h.setBlock(8, 1, 6, Blocks.DIRT);
        h.setBlock(8, 2, 6, Blocks.OAK_SAPLING);
        h.setBlock(3, 1, 5, Blocks.OAK_LOG);
        final FallingStructure s = loose(h);
        turn(s, 20, 3);
        final FakePlayer player = player(h, s, new BlockPos(6, 2, 6), Direction.UP);

        holding(player, Items.FLINT_AND_STEEL, 1);
        final Vec3 tnt = s.toWorld(Vec3.atCenterOf(h.absolutePos(new BlockPos(4, 2, 6))));
        click(h, player, s, 4, 2, 6, Direction.UP);
        final List<PrimedTnt> lit = h.getLevel().getEntitiesOfClass(PrimedTnt.class, AABB.ofSize(tnt, 2, 2, 2));
        h.assertTrue(lit.size() == 1 && state(h, s, 4, 2, 6).isAir(), lit.size() + " TNT, " + state(h, s, 4, 2, 6));
        lit.getFirst().discard();
        click(h, player, s, 4, 1, 6, Direction.UP);
        same(h, "fire", state(h, s, 4, 2, 6).getBlock(), Blocks.FIRE);
        same(h, "damage", player.getMainHandItem().getDamageValue(), 2);
        h.assertTrue(s.burning, "it does not burn");

        holding(player, Items.WATER_BUCKET, 1);
        click(h, player, s, 6, 2, 6, Direction.UP);
        same(h, "cauldron", state(h, s, 6, 2, 6), Blocks.WATER_CAULDRON.defaultBlockState().setValue(LayeredCauldronBlock.LEVEL, 3));
        h.assertTrue(player.getMainHandItem().is(Items.BUCKET), "still holding " + player.getMainHandItem());
        holding(player, Items.WATER_BUCKET, 1);
        click(h, player, s, 9, 1, 6, Direction.EAST);
        final BlockPos beside = BlockPos.containing(s.toWorld(Vec3.atCenterOf(h.absolutePos(new BlockPos(9, 1, 6))).add(1, 0, 0)));
        h.assertTrue(h.getLevel().getBlockState(beside).is(Blocks.WATER) && player.getMainHandItem().is(Items.BUCKET), "no water at " + beside + " but " + h.getLevel().getBlockState(beside));
        h.getLevel().setBlockAndUpdate(beside, Blocks.AIR.defaultBlockState());

        holding(player, Items.IRON_AXE, 1);
        click(h, player, s, 3, 1, 5, Direction.UP);
        same(h, "log", state(h, s, 3, 1, 5).getBlock(), Blocks.STRIPPED_OAK_LOG);

        holding(player, Items.BONE_MEAL, 64);
        for (int i = 0; i < 60 && state(h, s, 8, 2, 6).is(Blocks.OAK_SAPLING); i++) {
            click(h, player, s, 8, 2, 6, Direction.UP);
        }
        WorldPhysics.LOGGER.info("TEST tools: tree of {} logs and {} leaves with {} bone meal", count(s, Blocks.OAK_LOG), count(s, Blocks.OAK_LEAVES), 64 - player.getMainHandItem().getCount());
        same(h, "sapling", state(h, s, 8, 2, 6).getBlock(), Blocks.OAK_LOG);
        h.assertTrue(count(s, Blocks.OAK_LEAVES) > 20, "only " + count(s, Blocks.OAK_LEAVES) + " leaves");
        all(h).forEach(FallingStructure::discard);
        h.succeed();
    }

    /** A burning structure gets smaller, whoever stands in it burns, and no fire is left over in the end. */
    @GameTest(structure = "worldphysics:empty", maxTicks = 700, environment = "worldphysics:kindle", skyAccess = true)
    public void fire(final GameTestHelper h) {
        Check.fireAnywhere(h.getLevel(), true);
        floor(h);
        for (final BlockPos p : BlockPos.betweenClosed(3, 1, 4, 9, 2, 8)) {
            h.setBlock(p.immutable(), Blocks.WOOL.white());
        }
        final FallingStructure s = loose(h);
        final int count = s.states.length;
        final FakePlayer player = holding(player(h, s, new BlockPos(6, 2, 6), Direction.UP), Items.FLINT_AND_STEEL, 1);
        for (int x = 4; x <= 8; x += 2) {
            click(h, player, s, x, 2, 6, Direction.UP);
        }
        final var cow = h.spawn(net.minecraft.world.entity.EntityTypes.COW, new BlockPos(6, 3, 6));
        h.runAtTickTime(6, () -> h.assertTrue(cow.isOnFire() && cow.getHealth() < cow.getMaxHealth(), "the cow does not burn, health " + cow.getHealth()));
        // Fire goes out by chance, as it does in the world. Then somebody lights it again.
        for (int tick = 100; tick <= 500; tick += 100) {
            h.runAtTickTime(tick, () -> {
                if (all(h).stream().mapToInt(b -> count(b, Blocks.FIRE)).sum() < 8) {
                    all(h).stream().filter(b -> count(b, Blocks.WOOL.white()) > 0).findFirst().ifPresent(b -> Within.run(b, within -> {
                        for (int i = 0; i < b.states.length; i += 7) {
                            if (b.states[i].is(Blocks.WOOL.white())) {
                                Kindling.light(b, h.getLevel(), b.block(i));
                            }
                        }
                        return true;
                    }));
                }
            });
        }
        h.runAtTickTime(690, () -> {
            Check.fireAnywhere(h.getLevel(), false);
            final int left = all(h).stream().mapToInt(b -> count(b, Blocks.WOOL.white())).sum(), flames = all(h).stream().mapToInt(b -> count(b, Blocks.FIRE)).sum();
            WorldPhysics.LOGGER.info("TEST fire: {} of {} left in {} structures, {} flames", left, count, all(h).size(), flames);
            h.assertTrue(left < count / 2, left + " of " + count + " left");
            h.assertTrue(all(h).stream().noneMatch(b -> count(b, Blocks.FIRE) == b.states.length), "flames without anything that burns");
            all(h).forEach(FallingStructure::discard);
            h.succeed();
        });
    }

    /** Wood floats on lava, catches fire and burns away, stone sinks and stays. A fire of the world lights what stands around it. */
    @GameTest(structure = "worldphysics:empty", maxTicks = 1300, environment = "worldphysics:kindle", skyAccess = true)
    public void lava(final GameTestHelper h) {
        Check.fireAnywhere(h.getLevel(), true);
        floor(h);
        for (final BlockPos p : BlockPos.betweenClosed(1, 1, 1, 9, 2, 7)) {
            final boolean rim = p.getX() == 1 || p.getX() == 9 || p.getZ() == 1 || p.getZ() == 7;
            h.setBlock(p.immutable(), rim ? Blocks.STONE : Blocks.LAVA);
        }
        for (final BlockPos p : BlockPos.betweenClosed(10, 1, 10, 12, 2, 12)) {
            h.setBlock(p.immutable(), Blocks.OAK_PLANKS);
        }
        h.setBlock(11, 1, 11, Blocks.NETHERRACK);
        h.setBlock(11, 2, 11, Blocks.FIRE);
        final List<BlockPos> wood = new java.util.ArrayList<>(), stone = new java.util.ArrayList<>(), ring = new java.util.ArrayList<>();
        for (int x = 3; x <= 7; x++) {
            h.setBlock(x, 4, 3, Blocks.OAK_LOG);
            wood.add(h.absolutePos(new BlockPos(x, 4, 3)));
            h.setBlock(x, 4, 5, Blocks.STONE);
            stone.add(h.absolutePos(new BlockPos(x, 4, 5)));
        }
        BlockPos.betweenClosed(10, 1, 10, 12, 2, 12).forEach(p -> {
            if (h.getBlockState(p).is(Blocks.OAK_PLANKS)) {
                ring.add(h.absolutePos(p.immutable()));
            }
        });
        final FallingStructure logs = Structures.start(h.getLevel(), wood), rocks = Structures.start(h.getLevel(), stone), planks = Structures.start(h.getLevel(), ring);
        final double ground = h.absolutePos(BlockPos.ZERO).getY();
        final boolean[] seen = new boolean[4];
        for (int t = 1; t < 1260; t += 3) {
            h.runAtTickTime(t, () -> {
                seen[0] |= logs.burning || all(h).stream().anyMatch(s -> s.burning && count(s, Blocks.OAK_LOG) > 0); // it may have broken in the fall
                seen[1] |= planks.burning || all(h).stream().anyMatch(s -> s.burning && count(s, Blocks.OAK_PLANKS) > 0);
                if (!seen[2] && !seen[3] && count(rocks, Blocks.STONE) < 5) {
                    seen[2] = true;
                    WorldPhysics.LOGGER.info("TEST lava: the stone broke before tick {}: {}", h.getTick(), all(h).stream().map(s -> s.states[0].getBlock().getDescriptionId() + " " + s.states.length + " at " + s.position().subtract(Vec3.atLowerCornerOf(h.absolutePos(BlockPos.ZERO)))).toList());
                }
            });
        }
        h.runAtTickTime(30, () -> {
            WorldPhysics.LOGGER.info("TEST lava: wood at {}, stone at {}", logs.getY() - ground, rocks.getY() - ground);
            h.assertTrue(logs.isRemoved() || logs.states.length < 5 || logs.getY() - ground > 2.2, "wood sinks to " + (logs.getY() - ground));
            h.assertTrue(rocks.getY() - ground < 2, "stone floats at " + (rocks.getY() - ground));
        });
        for (int t = 660; t <= 1260; t += 30) { // how long it burns is a matter of chance
            final boolean last = t == 1260;
            h.runAtTickTime(t, () -> {
                final int left = all(h).stream().mapToInt(s -> count(s, Blocks.OAK_LOG)).sum();
                if (seen[3] || left > 0 && !last) {
                    return;
                }
                seen[3] = true;
                Check.fireAnywhere(h.getLevel(), false);
                WorldPhysics.LOGGER.info("TEST lava: {} logs left, flames on them {}, flames on the planks {}, {} of 17 planks left", left, seen[0], seen[1], all(h).stream().mapToInt(s -> count(s, Blocks.OAK_PLANKS)).sum());
                h.assertTrue(left == 0 && seen[0], left + " logs left, flames " + seen[0]);
                h.assertTrue(seen[1], "the planks around the fire did not burn");
                same(h, "stone", all(h).stream().mapToInt(s -> count(s, Blocks.STONE)).sum(), 5); // in one piece or, where it is weak, in two
                all(h).forEach(FallingStructure::discard);
                h.succeed();
            });
        }
    }

    /** Power goes from the world into a structure and back, and stops when the structure is moved away. */
    @GameTest(structure = "worldphysics:empty", maxTicks = 200, environment = "worldphysics:break", skyAccess = true)
    public void linked(final GameTestHelper h) {
        floor(h);
        for (int x = 4; x <= 7; x++) {
            h.setBlock(x, 1, 6, Blocks.OAK_PLANKS);
        }
        h.setBlock(8, 1, 6, Blocks.REDSTONE_LAMP);
        h.setBlock(4, 2, 6, LEVER);
        h.setBlock(6, 2, 6, Blocks.IRON_DOOR.defaultBlockState());
        h.setBlock(6, 3, 6, Blocks.IRON_DOOR.defaultBlockState().setValue(DoorBlock.HALF, net.minecraft.world.level.block.state.properties.DoubleBlockHalf.UPPER));
        final FallingStructure s = loose(h);
        final FakePlayer player = player(h, s, new BlockPos(5, 2, 6), Direction.UP);
        // World: a lever next to the lamp of the structure, a lamp and a repeater next to its lever, wire that leads to the block under the door.
        h.setBlock(9, 1, 6, LEVER);
        h.setBlock(3, 1, 6, Blocks.REDSTONE_LAMP);
        h.setBlock(4, 1, 7, Blocks.REPEATER.defaultBlockState().setValue(RepeaterBlock.FACING, Direction.NORTH));
        h.setBlock(4, 1, 8, Blocks.REDSTONE_LAMP);
        h.setBlock(6, 1, 9, LEVER);
        h.setBlock(6, 1, 8, Blocks.REDSTONE_WIRE);
        h.setBlock(6, 1, 7, Blocks.REDSTONE_WIRE);
        final BlockPos right = new BlockPos(9, 1, 6), front = new BlockPos(6, 1, 9);
        h.runAtTickTime(40, () -> {
            h.assertTrue(s.link != null, "not linked, asleep " + s.body.asleep());
            same(h, "lamp at first", state(h, s, 8, 1, 6).getValue(RedstoneLampBlock.LIT), false);
            h.pullLever(right);
            h.pullLever(front);
        });
        h.runAtTickTime(46, () -> {
            same(h, "lamp by the lever of the world", state(h, s, 8, 1, 6).getValue(RedstoneLampBlock.LIT), true);
            same(h, "door by the wire of the world", state(h, s, 6, 2, 6).getValue(DoorBlock.OPEN), true);
            same(h, "lamp of the world", h.getBlockState(new BlockPos(3, 1, 6)).getValue(RedstoneLampBlock.LIT), false);
            click(h, player, s, 4, 2, 6, Direction.UP);
        });
        for (int t = 54; t < 90; t += 3) {
            h.runAtTickTime(t, () -> { // it must not flicker
                same(h, "lamp of the world by the lever of the structure", h.getBlockState(new BlockPos(3, 1, 6)).getValue(RedstoneLampBlock.LIT), true);
                same(h, "lamp behind the repeater", h.getBlockState(new BlockPos(4, 1, 8)).getValue(RedstoneLampBlock.LIT), true);
                same(h, "lamp of the structure", state(h, s, 8, 1, 6).getValue(RedstoneLampBlock.LIT), true);
            });
        }
        h.runAtTickTime(90, () -> {
            h.pullLever(front);
            h.pullLever(right);
        });
        h.runAtTickTime(100, () -> {
            same(h, "lamp after the lever of the world", state(h, s, 8, 1, 6).getValue(RedstoneLampBlock.LIT), false);
            same(h, "wire after its lever", h.getBlockState(new BlockPos(6, 1, 7)).getValue(BlockStateProperties.POWER), 0);
            same(h, "door after the lever of the world", state(h, s, 6, 2, 6).getValue(DoorBlock.OPEN), false);
            h.pullLever(right);
        });
        h.runAtTickTime(110, () -> {
            same(h, "lamp once more", state(h, s, 8, 1, 6).getValue(RedstoneLampBlock.LIT), true);
            s.body.place(new Vector3d(s.body.position).add(0, 6, 0), new Quaterniond(), new Vector3d(0, 4, 0), new Vector3d());
        });
        h.runAtTickTime(122, () -> {
            same(h, "lamp far from its lever", state(h, s, 8, 1, 6).getValue(RedstoneLampBlock.LIT), false);
            same(h, "lamp of the world without the structure", h.getBlockState(new BlockPos(3, 1, 6)).getValue(RedstoneLampBlock.LIT), false);
            s.discard();
            h.succeed();
        });
    }

    /** A lamp that was lit by the world goes off when it falls, and a removed structure takes its power along. */
    @GameTest(structure = "worldphysics:empty", maxTicks = 100, environment = "worldphysics:break", skyAccess = true)
    public void torn(final GameTestHelper h) {
        floor(h);
        h.setBlock(6, 5, 6, Blocks.REDSTONE_LAMP);
        h.setBlock(7, 5, 6, Blocks.REDSTONE_BLOCK);
        h.assertTrue(h.getBlockState(new BlockPos(6, 5, 6)).getValue(RedstoneLampBlock.LIT), "the lamp is off from the beginning");
        final FallingStructure lamp = Structures.start(h.getLevel(), List.of(h.absolutePos(new BlockPos(6, 5, 6))));
        h.setBlock(3, 1, 3, Blocks.REDSTONE_BLOCK);
        final FallingStructure power = Structures.start(h.getLevel(), List.of(h.absolutePos(new BlockPos(3, 1, 3))));
        h.setBlock(4, 1, 3, Blocks.REDSTONE_LAMP);
        h.runAtTickTime(8, () -> same(h, "falling lamp", lamp.states[0].getValue(RedstoneLampBlock.LIT), false));
        h.runAtTickTime(50, () -> {
            same(h, "lamp next to the block", h.getBlockState(new BlockPos(4, 1, 3)).getValue(RedstoneLampBlock.LIT), true);
            power.discard();
        });
        h.runAtTickTime(60, () -> {
            same(h, "lamp without the block", h.getBlockState(new BlockPos(4, 1, 3)).getValue(RedstoneLampBlock.LIT), false);
            h.succeed();
        });
    }

    @GameTest(structure = "worldphysics:empty", maxTicks = 460, environment = "worldphysics:break", skyAccess = true)
    public void brewing(final GameTestHelper h) {
        floor(h);
        planks(h, 1);
        h.setBlock(6, 2, 6, Blocks.BREWING_STAND);
        final BrewingStandBlockEntity stand = h.getBlockEntity(new BlockPos(6, 2, 6), BrewingStandBlockEntity.class);
        stand.setItem(0, PotionContents.createItemStack(Items.POTION, Potions.WATER));
        stand.setItem(3, new ItemStack(Items.NETHER_WART));
        stand.setItem(4, new ItemStack(Items.BLAZE_POWDER));
        final FallingStructure s = loose(h);
        final BlockPos pos = h.absolutePos(new BlockPos(6, 2, 6));
        h.runAtTickTime(440, () -> {
            final Opening.Inside inside = Opening.inside(s, s.cell(pos.getX(), pos.getY(), pos.getZ()));
            h.assertTrue(inside.getItem(0).getOrDefault(DataComponents.POTION_CONTENTS, PotionContents.EMPTY).is(Potions.AWKWARD) && inside.getItem(3).isEmpty(), "brewed " + inside.getItem(0));
            same(h, "bottle that one sees", state(h, s, 6, 2, 6).getValue(BlockStateProperties.HAS_BOTTLE_0), true);
            h.succeed();
        });
    }

    /** Not a rule, only a number for the log: what redstone next to a very large structure costs. */
    @GameTest(structure = "worldphysics:empty", maxTicks = 40, environment = "worldphysics:break", skyAccess = true)
    public void large(final GameTestHelper h) {
        final int[] cells = new int[3 * 8000];
        final BlockState[] states = new BlockState[8000];
        final BlockPos from = h.absolutePos(new BlockPos(0, 60, 0));
        for (int i = 0; i < 8000; i++) {
            cells[3 * i] = from.getX() + i % 20;
            cells[3 * i + 1] = from.getY() + i / 20 % 20;
            cells[3 * i + 2] = from.getZ() + i / 400;
            states[i] = i == 7999 ? Blocks.REDSTONE_BLOCK.defaultBlockState() : Blocks.STONE.defaultBlockState();
        }
        final FallingStructure s = FallingStructure.create(h.getLevel(), cells, states, new net.minecraft.nbt.CompoundTag[8000]);
        s.body.sleep();
        Linking.tick(s);
        long best = Long.MAX_VALUE;
        for (int i = 0; i < 30; i++) {
            s.link.touched = true;
            final long start = System.nanoTime();
            Linking.tick(s);
            best = Math.min(best, System.nanoTime() - start);
        }
        final BlockPos last = s.block(0);
        final long start = System.nanoTime();
        for (int i = 0; i < 5; i++) {
            final BlockState next = i % 2 == 0 ? Blocks.OAK_PLANKS.defaultBlockState() : Blocks.STONE.defaultBlockState();
            Within.run(s, within -> h.getLevel().setBlock(last, next, 3));
        }
        WorldPhysics.LOGGER.info("TEST large: looking at 8000 blocks {} us, changing one of them {} us", best / 1000, (System.nanoTime() - start) / 5000);
        Linking.forget(s);
        Structures.leave(s);
        h.succeed();
    }

    /** Two players do the same thing in the same tick. */
    @GameTest(structure = "worldphysics:empty", maxTicks = 40, environment = "worldphysics:break", skyAccess = true)
    public void together(final GameTestHelper h) {
        floor(h);
        planks(h, 1);
        h.setBlock(4, 2, 6, Blocks.CHEST);
        h.setBlock(8, 2, 6, Blocks.DIAMOND_BLOCK);
        h.setBlock(6, 2, 6, LEVER);
        final FallingStructure s = loose(h);
        turn(s, 30, 4);
        final FakePlayer a = player(h, s, new BlockPos(6, 2, 6), Direction.UP), b = player(h, s, new BlockPos(6, 2, 6), Direction.UP);
        final BlockPos chest = h.absolutePos(new BlockPos(4, 2, 6)), gem = h.absolutePos(new BlockPos(8, 2, 6));
        final Vec3 at = s.toWorld(Vec3.atCenterOf(gem)), where = s.toWorld(Vec3.atCenterOf(chest));

        click(h, a, s, 6, 2, 6, Direction.UP);
        click(h, b, s, 6, 2, 6, Direction.UP);
        same(h, "lever pulled twice", state(h, s, 6, 2, 6).getValue(LeverBlock.POWERED), false);
        holding(a, Items.STONE, 1);
        holding(b, Items.GOLD_BLOCK, 1);
        click(h, a, s, 5, 1, 6, Direction.UP);
        click(h, b, s, 5, 1, 6, Direction.UP);
        same(h, "block of the first", state(h, s, 5, 2, 6).getBlock(), Blocks.STONE);
        h.assertTrue(a.getMainHandItem().isEmpty() && b.getMainHandItem().getCount() == 1, "hands: " + a.getMainHandItem() + ", " + b.getMainHandItem());

        final Opening.Inside open = Opening.inside(s, s.cell(chest.getX(), chest.getY(), chest.getZ()));
        open.setItem(0, new ItemStack(Items.EMERALD, 5));
        a.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.IRON_PICKAXE));
        b.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.IRON_PICKAXE));
        a.setShiftKeyDown(true);
        b.setShiftKeyDown(true);
        for (final FakePlayer player : List.of(a, b)) {
            Hitting.receive(player, new Hitting.Hit(s.getId(), chest, 1, true));
            Hitting.receive(player, new Hitting.Hit(s.getId(), gem, 1, true));
        }
        final int gone = s.cell(chest.getX(), chest.getY(), chest.getZ());
        if (gone >= 0) { // the message alone is not enough when the block takes longer
            Hitting.breakBlock(h.getLevel(), a, s, gone, Direction.UP);
            Hitting.breakBlock(h.getLevel(), a, s, s.cell(gem.getX(), gem.getY(), gem.getZ()), Direction.UP);
        }
        h.assertTrue(open.getItem(0).isEmpty() && open.removeItem(0, 5).isEmpty(), "the chest still gives " + open.getItem(0));
        h.runAtTickTime(2, () -> {
            final int emeralds = h.getLevel().getEntitiesOfClass(ItemEntity.class, AABB.ofSize(where, 6, 8, 6), e -> e.getItem().is(Items.EMERALD)).stream().mapToInt(e -> e.getItem().getCount()).sum();
            same(h, "emeralds", emeralds, 5);
            same(h, "diamond blocks", items(h, at, Items.DIAMOND_BLOCK), 1);
            s.discard();
            h.succeed();
        });
    }
}