package dev.worldphysics;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.projectile.Arrow;
import net.minecraft.world.entity.projectile.Snowball;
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
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Shapes, materials, breaking, arrows and chests of structures. */
@GameTestHolder(WorldPhysics.MOD_ID)
@PrefixGameTestTemplate(false)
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
    @GameTest(template = "empty", timeoutTicks = 120, batch = "break", skyAccess = true)
    public static void shapes(final GameTestHelper h) {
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
    @GameTest(template = "empty", timeoutTicks = 120, batch = "break", skyAccess = true)
    public static void windows(final GameTestHelper h) {
        floor(h);
        for (final int[] at : new int[][]{{2, 1}, {8, 8}}) {
            fill(h, at[0], at[1], 4, at[0] + 2, at[1] + 2, 6, Blocks.OAK_PLANKS);
            h.setBlock(at[0] + 1, at[1] + 1, 5, Blocks.AIR);
            h.setBlock(at[0] + 1, at[1] + 1, 4, Blocks.GLASS);
            h.setBlock(at[0] + 1, at[1] + 1, 6, Blocks.GLASS_PANE);
        }
        final FallingStructure low = loose(h, 2, 1, 4, 4, 3, 6), high = loose(h, 8, 8, 4, 10, 10, 6);
        h.runAtTickTime(80, () -> {
            WorldPhysics.LOGGER.info("TEST windows: low {} high {} of 26 blocks, {} parts", low.states.length, high.states.length, structures(h).size());
            h.assertTrue(low.states.length == 26 && high.states.length == 24 && structures(h).size() == 2, "low " + low.states.length + " high " + high.states.length + " parts " + structures(h).size());
            h.succeed();
        });
    }

    /** Beams fall across an edge: stone breaks, wood does not. */
    @GameTest(template = "empty", timeoutTicks = 120, batch = "break", skyAccess = true)
    public static void beams(final GameTestHelper h) {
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
            h.assertTrue(stones >= 2 && count(h, Blocks.STONE_BRICKS) == 9, "stone in " + stones);
            h.assertTrue(log.states.length == 9 && iron.states.length == 9, "log has " + log.states.length + ", iron " + iron.states.length);
            h.succeed();
        });
    }

    /** Glass falls on rock and on hay, and a stone falls through a glass roof. */
    @GameTest(template = "empty", timeoutTicks = 120, batch = "break", skyAccess = true)
    public static void fragile(final GameTestHelper h) {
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
    @GameTest(template = "empty", timeoutTicks = 120, batch = "break", skyAccess = true)
    public static void grip(final GameTestHelper h) {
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
    @GameTest(template = "empty", timeoutTicks = 120, batch = "break", skyAccess = true)
    public static void arrows(final GameTestHelper h) {
        floor(h);
        fill(h, 6, 1, 4, 6, 3, 8, Blocks.OAK_PLANKS);
        final FallingStructure wall = loose(h, 6, 1, 4, 6, 3, 8);
        final Vec3 at = h.absoluteVec(new Vec3(2, 2.5, 6.5));
        final Arrow arrow = new Arrow(h.getLevel(), at.x, at.y, at.z, new ItemStack(Items.ARROW), null);
        final Snowball ball = new Snowball(h.getLevel(), at.x, at.y - 1, at.z);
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
    @GameTest(template = "empty", timeoutTicks = 120, batch = "break", skyAccess = true)
    public static void chests(final GameTestHelper h) {
        floor(h);
        fill(h, 4, 2, 6, 8, 2, 6, Blocks.OAK_PLANKS);
        final BlockState chest = Blocks.CHEST.defaultBlockState().setValue(ChestBlock.FACING, Direction.NORTH);
        h.setBlock(5, 3, 6, chest.setValue(ChestBlock.TYPE, ChestType.LEFT));
        h.setBlock(6, 3, 6, chest.setValue(ChestBlock.TYPE, ChestType.RIGHT));
        ((ChestBlockEntity) h.getBlockEntity(new BlockPos(5, 3, 6))).setItem(3, new ItemStack(Items.DIAMOND, 7));
        final FallingStructure s = loose(h, 4, 2, 6, 8, 3, 6);
        final FakePlayer player = new FakePlayer(h.getLevel(), new com.mojang.authlib.GameProfile(UUID.randomUUID(), "looter"));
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
    @GameTest(template = "empty", timeoutTicks = 100, batch = "whole", skyAccess = true)
    public static void switchedOff(final GameTestHelper h) {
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
    @GameTest(template = "empty", timeoutTicks = 200, batch = "rubble", skyAccess = true)
    public static void rubble(final GameTestHelper h) {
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

    /** A tower topples over: it breaks into several parts, all of them come to rest and none gets lost. */
    @GameTest(template = "empty", timeoutTicks = 200, batch = "break", skyAccess = true)
    public static void tower(final GameTestHelper h) {
        floor(h);
        fill(h, 1, 1, 5, 3, 11, 7, Blocks.STONE_BRICKS);
        final FallingStructure s = loose(h, 1, 1, 5, 3, 11, 7);
        s.body.spin.set(0, 0, -0.7);
        s.body.velocity.set(3.85, 0, 0);
        final double[] worst = {0};
        for (int t = 1; t < 160; t++) {
            h.runAtTickTime(t, () -> worst[0] = Math.max(worst[0], structures(h).stream().mapToDouble(x -> x.body.velocity.y).max().orElse(0)));
        }
        h.runAtTickTime(160, () -> {
            final long asleep = structures(h).stream().filter(x -> x.body.asleep()).count();
            WorldPhysics.LOGGER.info("TEST tower: {} blocks in {} parts, {} at rest, fastest up {}, tilt {}, sizes {}", count(h, Blocks.STONE_BRICKS), structures(h).size(), asleep, worst[0], structures(h).stream().mapToDouble(x -> x.body.turnedOver()).max().orElse(0), structures(h).stream().map(x -> x.states.length).sorted(java.util.Comparator.reverseOrder()).toList());
            h.assertTrue(count(h, Blocks.STONE_BRICKS) == 99, "blocks " + count(h, Blocks.STONE_BRICKS));
            h.assertTrue(structures(h).size() >= 2 && structures(h).size() <= 40, "parts " + structures(h).size());
            h.assertTrue(asleep == structures(h).size(), "at rest " + asleep + " of " + structures(h).size());
            h.assertTrue(worst[0] < 6, "thrown up with " + worst[0]);
            h.succeed();
        });
    }
}