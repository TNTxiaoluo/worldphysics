package dev.worldphysics;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RotatedPillarBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.CommonHooks;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.UUID;

@GameTestHolder(WorldPhysics.MOD_ID)
@PrefixGameTestTemplate(false)
public final class PlacingTests {
    private static FakePlayer player(final GameTestHelper h, final GameType mode) {
        final FakePlayer player = new FakePlayer(h.getLevel(), new com.mojang.authlib.GameProfile(UUID.randomUUID(), "placer"));
        player.gameMode.changeGameModeForPlayer(mode);
        player.setPos(Vec3.atBottomCenterOf(h.absolutePos(new BlockPos(6, 1, 1))));
        return player;
    }

    private static void hit(final GameTestHelper h, final FakePlayer player, final BlockPos pos, final Direction face) {
        CommonHooks.onLeftClickBlock(player, h.absolutePos(pos), face, ServerboundPlayerActionPacket.Action.START_DESTROY_BLOCK);
        player.gameMode.destroyBlock(h.absolutePos(pos));
    }

    private static void use(final GameTestHelper h, final FakePlayer player, final ItemStack stack, final BlockPos pos, final Direction face) {
        player.setItemInHand(InteractionHand.MAIN_HAND, stack);
        final Vec3 where = Vec3.atCenterOf(h.absolutePos(pos)).relative(face, 0.5);
        player.gameMode.useItemOn(player, h.getLevel(), stack, InteractionHand.MAIN_HAND, new BlockHitResult(where, face, h.absolutePos(pos), false));
    }

    /** Whatever was cut off can be put back, until the original block is there again. */
    @GameTest(template = "empty", timeoutTicks = 40)
    public static void refill(final GameTestHelper h) {
        final BlockState[] blocks = {Blocks.GRASS_BLOCK.defaultBlockState(), Blocks.STONE.defaultBlockState(), Blocks.OAK_PLANKS.defaultBlockState(),
                Blocks.BIRCH_LOG.defaultBlockState(), Blocks.OAK_LOG.defaultBlockState().setValue(RotatedPillarBlock.AXIS, Direction.Axis.X)};
        final ItemStack[] pieces = {SlantedBlocks.piece(Items.DIRT), SlantedBlocks.piece(Items.COBBLESTONE), SlantedBlocks.piece(Items.OAK_PLANKS),
                new ItemStack(Chopping.PIECES.get("birch_log").get()), new ItemStack(Chopping.PIECES.get("oak_log").get())};
        final FakePlayer player = player(h, GameType.SURVIVAL);
        for (int i = 0; i < blocks.length; i++) {
            final BlockPos pos = new BlockPos(2 + 2 * i, 1, 6);
            h.setBlock(pos.below(), Blocks.BEDROCK);
            h.setBlock(pos, blocks[i]);
            player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.DIAMOND_PICKAXE));
            hit(h, player, pos, Direction.NORTH);
            hit(h, player, pos, Direction.SOUTH);
            hit(h, player, pos, Direction.NORTH);
            final ItemStack stack = pieces[i].copyWithCount(8);
            for (int left = 2; left >= 0; left--) {
                use(h, player, stack, pos, Direction.NORTH);
                final BlockState now = h.getBlockState(pos);
                h.assertTrue(left == 0 ? now == blocks[i] : now.getBlock() instanceof NotchedLogBlock && NotchedLogBlock.total(now) == left, blocks[i] + " is now " + now);
            }
            h.assertTrue(stack.getCount() == 5, "used " + (8 - stack.getCount()) + " quarters");
        }
        h.succeed();
    }

    /** On its own a quarter becomes a small slope, takes three more, and gives itself back when broken. */
    @GameTest(template = "empty", timeoutTicks = 40)
    public static void quarterAlone(final GameTestHelper h) {
        for (final BlockPos p : BlockPos.betweenClosed(0, 0, 0, 12, 0, 12)) {
            h.setBlock(p.immutable(), Blocks.BEDROCK);
        }
        h.setBlock(6, 1, 6, Blocks.BEDROCK);
        final FakePlayer player = player(h, GameType.SURVIVAL);
        final ItemStack dirt = SlantedBlocks.piece(Items.DIRT).copyWithCount(9);
        final BlockPos alone = new BlockPos(3, 1, 6);
        use(h, player, dirt, alone.below(), Direction.UP);
        h.assertTrue(h.getBlockState(alone).getBlock() instanceof SlantedBlock && NotchedLogBlock.total(h.getBlockState(alone)) == 3, "no slope: " + h.getBlockState(alone));
        h.assertTrue(SlantedBlock.source(h.getLevel(), h.absolutePos(alone)).is(Blocks.DIRT), "not dirt");
        // against a wall the thick end touches the wall
        final BlockPos beside = new BlockPos(7, 1, 6);
        use(h, player, dirt, new BlockPos(6, 1, 6), Direction.EAST);
        h.assertBlockProperty(beside, NotchedLogBlock.FRONT, Direction.EAST);
        // another material does not go into it
        use(h, player, SlantedBlocks.piece(Items.OAK_PLANKS), beside, Direction.UP);
        h.assertTrue(NotchedLogBlock.total(h.getBlockState(beside)) == 3 && SlantedBlock.source(h.getLevel(), h.absolutePos(beside)).is(Blocks.DIRT), "mixed materials");
        for (int i = 0; i < 3; i++) {
            use(h, player, dirt, beside, Direction.UP);
        }
        h.assertBlockPresent(Blocks.DIRT, beside);
        h.assertTrue(dirt.getCount() == 4, "left " + dirt.getCount());
        // creative players keep theirs, and nobody can be walled in
        final FakePlayer creative = player(h, GameType.CREATIVE);
        final ItemStack log = new ItemStack(Chopping.PIECES.get("oak_log").get());
        use(h, creative, log, new BlockPos(9, 0, 9), Direction.UP);
        h.assertTrue(h.getBlockState(new BlockPos(9, 1, 9)).is(Chopping.NOTCHED.get("oak_log").get()) && log.getCount() == 1, "creative");
        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.DIAMOND_SHOVEL));
        hit(h, player, alone, Direction.NORTH);
        h.assertBlockPresent(Blocks.AIR, alone);
        final int found = h.getLevel().getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class, h.getBounds()).stream().map(e -> e.getItem())
                .filter(s -> s.is(SlantedBlocks.PIECE.get()) && SlantedBlocks.whole(s) == Items.DIRT).mapToInt(ItemStack::getCount).sum();
        h.assertTrue(found == 1, "gave back " + found);
        h.succeed();
    }

    /** For every possible cut and every side: exactly one quarter comes back and the block does not turn over. */
    @GameTest(template = "empty", timeoutTicks = 40)
    public static void everyCutCanBeRefilled(final GameTestHelper h) {
        for (final BlockState state : SlantedBlocks.BLOCK.get().getStateDefinition().getPossibleStates()) {
            if (state.getValue(NotchedLogBlock.FRONT).getAxis() == state.getValue(NotchedLogBlock.AXIS) || NotchedLogBlock.total(state) == 1) {
                continue;
            }
            for (final Direction side : Direction.values()) {
                final BlockState next = NotchedLogBlock.uncut(state, side);
                h.assertTrue(next != null && NotchedLogBlock.up(next) == NotchedLogBlock.up(state), state + " from " + side + " becomes " + next);
                int changed = 0;
                for (final Direction d : Direction.values()) {
                    changed += Math.abs(level(state, d) - level(next, d));
                }
                h.assertTrue(changed == 1 && NotchedLogBlock.total(next) == NotchedLogBlock.total(state) - 1, state + " from " + side + " becomes " + next);
            }
        }
        h.succeed();
    }

    private static int level(final BlockState state, final Direction direction) {
        for (int i = 0; i < 4; i++) {
            if (NotchedLogBlock.side(state, i) == direction) {
                return NotchedLogBlock.level(state, i);
            }
        }
        return 0;
    }

    private PlacingTests() {
    }
}
