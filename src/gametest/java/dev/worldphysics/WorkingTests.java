package dev.worldphysics;

import com.mojang.authlib.GameProfile;
import io.netty.buffer.Unpooled;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.item.PrimedTnt;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ButtonBlock;
import net.minecraft.world.level.block.DispenserBlock;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.block.FurnaceBlock;
import net.minecraft.world.level.block.LeverBlock;
import net.minecraft.world.level.block.RedstoneLampBlock;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.TrapDoorBlock;
import net.minecraft.world.level.block.WallTorchBlock;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.entity.DispenserBlockEntity;
import net.minecraft.world.level.block.entity.FurnaceBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.AttachFace;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.block.state.properties.SlabType;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.joml.Quaterniond;
import org.joml.Vector3d;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Doors, switches, furnaces and placing blocks in structures. */
@GameTestHolder(WorldPhysics.MOD_ID)
@PrefixGameTestTemplate(false)
public final class WorkingTests {
    static void floor(final GameTestHelper h) {
        for (final BlockPos p : BlockPos.betweenClosed(0, 0, 0, 12, 0, 12)) {
            h.setBlock(p.immutable(), Blocks.BEDROCK);
        }
    }

    /** All blocks above the floor, as one structure. */
    static FallingStructure loose(final GameTestHelper h) {
        final List<BlockPos> blocks = new ArrayList<>();
        for (final BlockPos p : BlockPos.betweenClosed(0, 1, 0, 12, 10, 12)) {
            if (!h.getBlockState(p).isAir()) {
                blocks.add(h.absolutePos(p));
            }
        }
        return Structures.start(h.getLevel(), blocks);
    }

    static void planks(final GameTestHelper h, final int y) {
        for (final BlockPos p : BlockPos.betweenClosed(3, y, 5, 9, y, 7)) {
            h.setBlock(p.immutable(), Blocks.OAK_PLANKS);
        }
    }

    /** Lays the structure somewhere else, so that its own coordinates are not those of the world, and keeps it there. */
    static void turn(final FallingStructure s, final double angle, final double up) {
        s.body.place(new Vector3d(s.body.position).add(0, up, 0), new Quaterniond().rotationZ(Math.toRadians(angle)), new Vector3d(), new Vector3d());
        s.body.sleep();
        s.follow();
    }

    static FakePlayer player(final GameTestHelper h, final FallingStructure s, final BlockPos near, final Direction side) {
        final FakePlayer player = new FakePlayer(h.getLevel(), new GameProfile(UUID.randomUUID(), "worker"));
        player.gameMode.changeGameModeForPlayer(GameType.SURVIVAL);
        final Vec3 at = s.toWorld(Vec3.atCenterOf(h.absolutePos(near)).add(side.getStepX() * 2.5, side.getStepY() * 2.5, side.getStepZ() * 2.5));
        player.setPos(at.x, at.y - player.getEyeHeight(), at.z);
        return player;
    }

    static BlockState state(final GameTestHelper h, final FallingStructure s, final int x, final int y, final int z) {
        final BlockPos pos = h.absolutePos(new BlockPos(x, y, z));
        final int cell = s.cell(pos.getX(), pos.getY(), pos.getZ());
        return cell < 0 ? Blocks.AIR.defaultBlockState() : s.states[cell];
    }

    /** What the client sends for a right click. */
    static void click(final GameTestHelper h, final FakePlayer player, final FallingStructure s, final int x, final int y, final int z, final Direction side) {
        final BlockPos pos = h.absolutePos(new BlockPos(x, y, z));
        final Vec3 look = s.toWorld(Vec3.atCenterOf(pos)).subtract(player.getEyePosition());
        player.setYRot((float) Math.toDegrees(Math.atan2(-look.x, look.z)));
        player.setXRot((float) -Math.toDegrees(Math.atan2(look.y, look.horizontalDistance())));
        Opening.receive(player, new Opening.Use(s.getId(), pos, side, Vec3.atCenterOf(pos).add(side.getStepX() * 0.5, side.getStepY() * 0.5, side.getStepZ() * 0.5), false));
    }

    private static void door(final GameTestHelper h, final Block door, final int x, final int y, final int z) {
        h.setBlock(x, y, z, door.defaultBlockState().setValue(DoorBlock.FACING, Direction.SOUTH));
        h.setBlock(x, y + 1, z, door.defaultBlockState().setValue(DoorBlock.FACING, Direction.SOUTH).setValue(DoorBlock.HALF, DoubleBlockHalf.UPPER));
    }

    static <T> void same(final GameTestHelper h, final String what, final T is, final T wanted) {
        h.assertTrue(is.equals(wanted), what + " is " + is + " instead of " + wanted);
    }

    /** Doors open, levers and buttons switch what is next to them, also when everything lies on its side. */
    @GameTest(template = "empty", timeoutTicks = 120, batch = "break", skyAccess = true)
    public static void switches(final GameTestHelper h) {
        floor(h);
        planks(h, 1);
        door(h, Blocks.OAK_DOOR, 3, 2, 6);
        door(h, Blocks.IRON_DOOR, 6, 2, 6);
        final BlockState lever = Blocks.LEVER.defaultBlockState().setValue(LeverBlock.FACE, AttachFace.FLOOR);
        h.setBlock(5, 2, 6, lever);
        h.setBlock(5, 2, 7, Blocks.REDSTONE_WIRE);
        h.setBlock(6, 2, 7, Blocks.REDSTONE_WIRE);
        h.setBlock(7, 2, 7, Blocks.REDSTONE_LAMP);
        h.setBlock(9, 2, 6, Blocks.STONE_BUTTON.defaultBlockState().setValue(ButtonBlock.FACE, AttachFace.FLOOR));
        h.setBlock(9, 2, 5, Blocks.OAK_TRAPDOOR);
        h.setBlock(8, 2, 5, Blocks.OAK_FENCE_GATE);
        final FallingStructure s = loose(h);
        turn(s, 90, 6);
        final int count = s.states.length;
        final FakePlayer player = player(h, s, new BlockPos(6, 2, 6), Direction.UP);

        click(h, player, s, 3, 3, 6, Direction.NORTH);
        same(h, "lower half", state(h, s, 3, 2, 6).getValue(DoorBlock.OPEN), true);
        same(h, "upper half", state(h, s, 3, 3, 6).getValue(DoorBlock.OPEN), true);
        click(h, player, s, 3, 2, 6, Direction.NORTH);
        same(h, "door clicked twice", state(h, s, 3, 3, 6).getValue(DoorBlock.OPEN), false);

        click(h, player, s, 6, 2, 6, Direction.NORTH);
        same(h, "iron door by hand", state(h, s, 6, 2, 6).getValue(DoorBlock.OPEN), false);
        click(h, player, s, 5, 2, 6, Direction.UP);
        same(h, "lever", state(h, s, 5, 2, 6).getValue(LeverBlock.POWERED), true);
        same(h, "iron door by lever", state(h, s, 6, 2, 6).getValue(DoorBlock.OPEN), true);
        same(h, "upper half of the iron door", state(h, s, 6, 3, 6).getValue(DoorBlock.OPEN), true);
        same(h, "wire", state(h, s, 5, 2, 7).getValue(BlockStateProperties.POWER), 15);
        same(h, "lamp", state(h, s, 7, 2, 7).getValue(RedstoneLampBlock.LIT), true);
        click(h, player, s, 5, 2, 6, Direction.UP);
        same(h, "iron door after the lever", state(h, s, 6, 2, 6).getValue(DoorBlock.OPEN), false);

        click(h, player, s, 8, 2, 5, Direction.UP);
        same(h, "gate", state(h, s, 8, 2, 5).getValue(FenceGateBlock.OPEN), true);
        click(h, player, s, 9, 2, 5, Direction.UP);
        same(h, "trapdoor", state(h, s, 9, 2, 5).getValue(TrapDoorBlock.OPEN), true);
        click(h, player, s, 9, 2, 5, Direction.UP);
        click(h, player, s, 9, 2, 6, Direction.UP);
        same(h, "button", state(h, s, 9, 2, 6).getValue(ButtonBlock.POWERED), true);
        same(h, "trapdoor by button", state(h, s, 9, 2, 5).getValue(TrapDoorBlock.OPEN), true);
        same(h, "blocks", s.states.length, count);
        h.runAtTickTime(12, () -> same(h, "lamp a little later", state(h, s, 7, 2, 7).getValue(RedstoneLampBlock.LIT), false));
        h.runAtTickTime(15, () -> same(h, "button too early", state(h, s, 9, 2, 6).getValue(ButtonBlock.POWERED), true));
        h.runAtTickTime(30, () -> {
            same(h, "button after a while", state(h, s, 9, 2, 6).getValue(ButtonBlock.POWERED), false);
            same(h, "trapdoor after a while", state(h, s, 9, 2, 5).getValue(TrapDoorBlock.OPEN), false);
            h.assertTrue(h.getLevel().getBlockState(h.absolutePos(new BlockPos(3, 2, 6))).isAir(), "something appeared where the structure once stood");
            h.succeed();
        });
    }

    /** A furnace goes on burning, keeps its state when saved, and gives experience. */
    @GameTest(template = "empty", timeoutTicks = 320, batch = "break", skyAccess = true)
    public static void furnace(final GameTestHelper h) {
        floor(h);
        planks(h, 2);
        h.setBlock(6, 3, 6, Blocks.FURNACE);
        final FurnaceBlockEntity before = ((FurnaceBlockEntity) h.getBlockEntity(new BlockPos(6, 3, 6)));
        before.setItem(0, new ItemStack(Items.RAW_IRON, 2));
        before.setItem(1, new ItemStack(Items.COAL, 1));
        final FallingStructure s = loose(h);
        final BlockPos pos = h.absolutePos(new BlockPos(6, 3, 6));
        h.runAtTickTime(60, () -> {
            same(h, "flame", state(h, s, 6, 3, 6).getValue(FurnaceBlock.LIT), true);
            final int spent = s.contentsNow()[s.cell(pos.getX(), pos.getY(), pos.getZ())].getInt("CookTime");
            h.assertTrue(spent > 40 && spent < 70, "after 60 ticks it says " + spent);
            Placing.put(holding(player(h, s, new BlockPos(6, 3, 6), Direction.UP), Items.STONE, 1), s, hit(pos, Direction.WEST), InteractionHand.MAIN_HAND);
            same(h, "block next to the furnace", state(h, s, 5, 3, 6).getBlock(), Blocks.STONE);
        });
        h.runAtTickTime(290, () -> {
            final Opening.Inside inside = Opening.inside(s, s.cell(pos.getX(), pos.getY(), pos.getZ()));
            h.assertTrue(inside.getItem(2).is(Items.IRON_INGOT) && inside.getItem(2).getCount() == 1, "made " + inside.getItem(2) + " from " + inside.getItem(0));
            final FakePlayer player = player(h, s, new BlockPos(6, 3, 6), Direction.UP);
            Opening.award(inside, player);
            Opening.award(inside, player); // not twice
            final int orbs = h.getLevel().getEntitiesOfClass(ExperienceOrb.class, new AABB(player.blockPosition()).inflate(4)).size();
            WorldPhysics.LOGGER.info("TEST furnace: {} left, {} orbs", inside.getItem(0), orbs);
            h.assertTrue(orbs <= 1, orbs + " orbs for one ingot");
            h.succeed();
        });
    }

    static FakePlayer holding(final FakePlayer player, final Item item, final int count) {
        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(item, count));
        return player;
    }

    private static net.minecraft.world.phys.BlockHitResult hit(final BlockPos pos, final Direction side) {
        return new net.minecraft.world.phys.BlockHitResult(Vec3.atCenterOf(pos).add(side.getStepX() * 0.5, side.getStepY() * 0.5, side.getStepZ() * 0.5), side, pos, false);
    }

    /** Blocks can be put onto structures and belong to them from then on. */
    @GameTest(template = "empty", timeoutTicks = 100, batch = "break", skyAccess = true)
    public static void placing(final GameTestHelper h) {
        floor(h);
        planks(h, 2);
        h.setBlock(9, 3, 6, Blocks.STONE_SLAB);
        final FallingStructure s = loose(h);
        turn(s, 90, 5); // what was up is west now
        final int count = s.states.length;
        final FakePlayer player = player(h, s, new BlockPos(6, 2, 6), Direction.UP);
        final double mass = s.body.mass;

        holding(player, Items.OAK_PLANKS, 5);
        click(h, player, s, 5, 2, 6, Direction.UP);
        same(h, "new block", state(h, s, 5, 3, 6).getBlock(), Blocks.OAK_PLANKS);
        same(h, "left in the hand", player.getMainHandItem().getCount(), 4);
        same(h, "blocks", s.states.length, count + 1);
        h.assertTrue(s.body.mass > mass, "it weighs as much as before");

        holding(player, Items.TORCH, 5);
        click(h, player, s, 5, 3, 6, Direction.NORTH);
        same(h, "torch", state(h, s, 5, 3, 5), Blocks.WALL_TORCH.defaultBlockState().setValue(WallTorchBlock.FACING, Direction.NORTH));

        holding(player, Items.OAK_DOOR, 1);
        click(h, player, s, 7, 2, 6, Direction.UP);
        same(h, "door", state(h, s, 7, 3, 6).getBlock(), Blocks.OAK_DOOR);
        same(h, "upper half of the door", state(h, s, 7, 4, 6).getValue(DoorBlock.HALF), DoubleBlockHalf.UPPER);
        h.assertTrue(player.getMainHandItem().isEmpty(), "the door is still in the hand");

        holding(player, Items.STONE_SLAB, 2);
        click(h, player, s, 9, 3, 6, Direction.UP);
        same(h, "slabs", state(h, s, 9, 3, 6).getValue(SlabBlock.TYPE), SlabType.DOUBLE);

        holding(player, Items.CHEST, 1);
        click(h, player, s, 3, 2, 6, Direction.UP);
        final BlockPos chest = h.absolutePos(new BlockPos(3, 3, 6));
        final Opening.Inside inside = Opening.inside(s, s.cell(chest.getX(), chest.getY(), chest.getZ()));
        h.assertTrue(inside != null, "a new chest has no inside");
        inside.setItem(0, new ItemStack(Items.DIAMOND, 3));

        // Looking at it from above in its own coordinates and along its own z axis.
        final BlockPos under = h.absolutePos(new BlockPos(6, 2, 7));
        holding(player, Items.OAK_STAIRS, 1);
        final Vec3 way = s.toWorld(Vec3.atCenterOf(under)).subtract(s.toWorld(Vec3.atCenterOf(under).add(0, 0.5, 1)));
        player.setYRot((float) Math.toDegrees(Math.atan2(-way.x, way.z)));
        player.setXRot((float) -Math.toDegrees(Math.atan2(way.y, way.horizontalDistance())));
        h.assertTrue(Placing.put(player, s, hit(under, Direction.UP), InteractionHand.MAIN_HAND), "stairs did not go there");
        same(h, "stairs", state(h, s, 6, 3, 7).getValue(StairBlock.FACING), Direction.NORTH);

        // Not where somebody stands, not into the terrain, not into another block.
        holding(player, Items.STONE, 3);
        final Vec3 inTheWay = s.toWorld(Vec3.atCenterOf(h.absolutePos(new BlockPos(8, 3, 5))));
        h.assertTrue(player.level() == h.getLevel(), "elsewhere");
        final var cow = h.spawn(net.minecraft.world.entity.EntityType.COW, new BlockPos(1, 1, 1));
        cow.setNoGravity(true);
        cow.setPos(inTheWay.x, inTheWay.y - 0.7, inTheWay.z);
        click(h, player, s, 8, 2, 5, Direction.UP);
        h.assertTrue(state(h, s, 8, 3, 5).isAir() && player.getMainHandItem().getCount() == 3, "a block in a cow");
        cow.discard();
        final BlockPos wall = BlockPos.containing(inTheWay);
        h.getLevel().setBlockAndUpdate(wall, Blocks.BEDROCK.defaultBlockState());
        click(h, player, s, 8, 2, 5, Direction.UP);
        h.assertTrue(state(h, s, 8, 3, 5).isAir() && player.getMainHandItem().getCount() == 3, "a block in bedrock");
        h.getLevel().setBlockAndUpdate(wall, Blocks.AIR.defaultBlockState());
        click(h, player, s, 8, 2, 5, Direction.UP);
        same(h, "without obstacles", state(h, s, 8, 3, 5).getBlock(), Blocks.STONE);
        h.runAtTickTime(80, () -> {
            // It has fallen onto its side by now, and may have come apart.
            int diamonds = 0, chests = 0;
            for (final FallingStructure part : Structures.in(h.getLevel())) {
                final int cell = part.cell(chest.getX(), chest.getY(), chest.getZ());
                if (cell >= 0 && part.states[cell].is(Blocks.CHEST)) {
                    chests++;
                    diamonds += ((ChestBlockEntity) part.blockEntity(cell, chest)).countItem(Items.DIAMOND);
                }
            }
            WorldPhysics.LOGGER.info("TEST placing: {} of {} blocks left in one piece, {} chests with {} diamonds, still in it {}, {} lie around", s.states.length, count + 7, chests, diamonds,
                    s.cell(chest.getX(), chest.getY(), chest.getZ()) >= 0, items(h, s.position(), Items.DIAMOND));
            h.assertTrue(chests == 1 && diamonds == 3, chests + " chests with " + diamonds + " diamonds");
            h.succeed();
        });
    }

    /** Quarters fit back into fallen logs. */
    @GameTest(template = "empty", timeoutTicks = 40, batch = "break", skyAccess = true)
    public static void quarters(final GameTestHelper h) {
        floor(h);
        for (int y = 1; y <= 5; y++) {
            h.setBlock(6, y, 6, Blocks.OAK_LOG);
        }
        final FallingStructure s = loose(h);
        turn(s, 90, 1);
        final FakePlayer player = player(h, s, new BlockPos(6, 3, 6), Direction.EAST);
        final BlockPos middle = h.absolutePos(new BlockPos(6, 3, 6));
        Hitting.breakBlock(h.getLevel(), player, s, s.cell(middle.getX(), middle.getY(), middle.getZ()), Direction.EAST);
        h.assertTrue(state(h, s, 6, 3, 6).getBlock() instanceof NotchedLogBlock, "not cut: " + state(h, s, 6, 3, 6));
        holding(player, Chopping.PIECES.get("oak_log").get(), 2);
        click(h, player, s, 6, 3, 6, Direction.EAST);
        same(h, "log", state(h, s, 6, 3, 6).getBlock(), Blocks.OAK_LOG);
        same(h, "quarters left", player.getMainHandItem().getCount(), 1);
        click(h, player, s, 6, 4, 6, Direction.EAST);
        h.assertTrue(state(h, s, 7, 4, 6).getBlock() instanceof NotchedLogBlock, "no quarter on the bark: " + state(h, s, 7, 4, 6));
        s.discard();
        h.succeed();
    }

    /** What falls off or comes out appears where the structure is now. */
    @GameTest(template = "empty", timeoutTicks = 60, batch = "break", skyAccess = true)
    public static void comesOut(final GameTestHelper h) {
        floor(h);
        planks(h, 1);
        h.setBlock(3, 2, 6, Blocks.OAK_PLANKS);
        h.setBlock(3, 2, 5, Blocks.WALL_TORCH.defaultBlockState().setValue(WallTorchBlock.FACING, Direction.NORTH));
        h.setBlock(6, 2, 6, Blocks.TNT);
        h.setBlock(6, 2, 7, Blocks.LEVER.defaultBlockState().setValue(LeverBlock.FACE, AttachFace.FLOOR));
        h.setBlock(8, 2, 6, Blocks.DISPENSER.defaultBlockState().setValue(DispenserBlock.FACING, Direction.UP));
        ((DispenserBlockEntity) h.getBlockEntity(new BlockPos(8, 2, 6))).setItem(0, new ItemStack(Items.DIAMOND, 1));
        h.setBlock(8, 2, 7, Blocks.STONE_BUTTON.defaultBlockState().setValue(ButtonBlock.FACE, AttachFace.FLOOR));
        door(h, Blocks.OAK_DOOR, 9, 2, 5);
        final FallingStructure s = loose(h);
        turn(s, 90, 7);
        final FakePlayer player = player(h, s, new BlockPos(6, 2, 6), Direction.UP);
        player.setShiftKeyDown(true); // whole blocks
        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.IRON_AXE));
        final Vec3 torch = s.toWorld(Vec3.atCenterOf(h.absolutePos(new BlockPos(3, 2, 5)))), tnt = s.toWorld(Vec3.atCenterOf(h.absolutePos(new BlockPos(6, 2, 6)))),
                gem = s.toWorld(Vec3.atCenterOf(h.absolutePos(new BlockPos(8, 3, 6))));

        final BlockPos holder = h.absolutePos(new BlockPos(3, 2, 6)), upper = h.absolutePos(new BlockPos(9, 3, 5));
        Hitting.breakBlock(h.getLevel(), player, s, s.cell(holder.getX(), holder.getY(), holder.getZ()), Direction.UP);
        h.assertTrue(state(h, s, 3, 2, 6).isAir() && state(h, s, 3, 2, 5).isAir(), "the torch hangs in the air");
        h.assertTrue(items(h, torch, Items.TORCH) == 1, "no torch at " + torch);
        Hitting.breakBlock(h.getLevel(), player, s, s.cell(upper.getX(), upper.getY(), upper.getZ()), Direction.UP);
        h.assertTrue(state(h, s, 9, 2, 5).isAir(), "half a door is left");
        same(h, "doors on the ground", items(h, s.toWorld(Vec3.atCenterOf(upper)), Items.OAK_DOOR), 1);
        player.setShiftKeyDown(false);
        player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
        click(h, player, s, 6, 2, 7, Direction.UP);
        final List<PrimedTnt> lit = h.getLevel().getEntitiesOfClass(PrimedTnt.class, AABB.ofSize(tnt, 2, 2, 2));
        h.assertTrue(lit.size() == 1 && state(h, s, 6, 2, 6).isAir(), lit.size() + " TNT at " + tnt);
        lit.getFirst().discard();
        click(h, player, s, 8, 2, 7, Direction.UP);
        h.runAtTickTime(12, () -> {
            h.assertTrue(items(h, gem, Items.DIAMOND) == 1, "the dispenser gave nothing at " + gem);
            h.succeed();
        });
    }

    static int items(final GameTestHelper h, final Vec3 at, final Item item) {
        return h.getLevel().getEntitiesOfClass(ItemEntity.class, AABB.ofSize(at, 5, 5, 5), e -> e.getItem().is(item)).size();
    }

    /** An error in a block of another mod must not end the game, and must not leave the world replaced. */
    @GameTest(template = "empty", timeoutTicks = 40, batch = "break", skyAccess = true)
    public static void errors(final GameTestHelper h) {
        floor(h);
        planks(h, 1);
        final FallingStructure s = loose(h);
        final BlockPos pos = h.absolutePos(new BlockPos(6, 1, 6));
        final boolean kept = Within.run(s, within -> {
            h.getLevel().setBlock(pos, Blocks.STONE.defaultBlockState(), 3);
            h.getLevel().captureBlockSnapshots = true; // as while an item is used
            throw new IllegalStateException("on purpose");
        });
        h.assertTrue(!kept && Within.of(h.getLevel()) == null, "the level still stands for the structure");
        h.assertTrue(!h.getLevel().captureBlockSnapshots, "blocks of the world would be held back from now on");
        same(h, "block", state(h, s, 6, 1, 6).getBlock(), Blocks.OAK_PLANKS);
        h.assertTrue(h.getLevel().getBlockState(pos).isAir(), "it got into the world");
        s.discard();
        h.succeed();
    }

    /** The messages arrive as they were sent, and a pressed button is not forgotten when the world is saved. */
    @GameTest(template = "empty", timeoutTicks = 40, batch = "break", skyAccess = true)
    public static void messages(final GameTestHelper h) {
        final var raw = Unpooled.buffer();
        final Opening.Use use = new Opening.Use(7, new BlockPos(-3, 70, 12), Direction.WEST, new Vec3(-3, 70.5, 12.25), true);
        Opening.Use.CODEC.encode(raw, use);
        same(h, "click", Opening.Use.CODEC.decode(raw), use);
        final Hitting.Changed changed = new Hitting.Changed(9, Map.of(new BlockPos(1, 2, 3), Blocks.LEVER.defaultBlockState().setValue(LeverBlock.POWERED, true)));
        Hitting.Changed.CODEC.encode(raw, changed);
        same(h, "change", Hitting.Changed.CODEC.decode(raw), changed);
        h.assertTrue(!raw.isReadable(), "something is left over");

        floor(h);
        planks(h, 1);
        h.setBlock(6, 2, 6, Blocks.OAK_BUTTON.defaultBlockState().setValue(ButtonBlock.FACE, AttachFace.FLOOR));
        final FallingStructure s = loose(h);
        click(h, player(h, s, new BlockPos(6, 2, 6), Direction.UP), s, 6, 2, 6, Direction.UP);
        final var out = new net.minecraft.nbt.CompoundTag();
        s.addAdditionalSaveData(out);
        final FallingStructure copy = new FallingStructure(FallingStructure.TYPE.get(), h.getLevel());
        copy.readAdditionalSaveData(out);
        same(h, "waiting ticks", copy.ticks.size(), 1);
        same(h, "where", copy.ticks.getFirst().pos(), h.absolutePos(new BlockPos(6, 2, 6)));
        s.discard();
        h.succeed();
    }
}
