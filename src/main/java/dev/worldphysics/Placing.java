package dev.worldphysics;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.RotatedPillarBlock;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.gameevent.GameEvent;
import net.minecraft.world.phys.shapes.CollisionContext;
import org.jetbrains.annotations.Nullable;

/** Puts quarters back: into a cut of the same block, or on their own as a small slope. */
final class Placing {
    private Placing() {
    }

    static InteractionResult use(final UseOnContext context, final Item whole) {
        final Level level = context.getLevel();
        final Direction face = context.getClickedFace();
        final BlockPos clicked = context.getClickedPos();
        if (fits(level, clicked, whole)) {
            return refill(context, clicked, face);
        }
        final BlockPos beside = clicked.relative(face);
        if (fits(level, beside, whole)) {
            return refill(context, beside, face.getOpposite());
        }
        final BlockPlaceContext place = new BlockPlaceContext(context);
        if (!place.canPlace() || !(whole instanceof final BlockItem item)) {
            return InteractionResult.FAIL;
        }
        final BlockPos pos = place.getClickedPos();
        final BlockState source = item.getBlock().defaultBlockState();
        final NotchedLogBlock log = Chopping.notched(item.getBlock());
        if (log == null && !SlantedBlock.canBe(source, level, pos)) {
            return InteractionResult.FAIL;
        }
        // The thick end leans against the block that was clicked, otherwise the slope faces the player.
        final Direction front = face.getAxis().isHorizontal() ? face : context.getHorizontalDirection().getOpposite();
        final BlockState quarter = (log == null ? SlantedBlocks.BLOCK.get() : log).defaultBlockState()
                .setValue(NotchedLogBlock.FRONT, front).setValue(NotchedLogBlock.CUTS, 3);
        return set(context, pos, quarter, source, 3);
    }

    /** Whether there is a cut that this quarter belongs into. */
    private static boolean fits(final Level level, final BlockPos pos, final Item whole) {
        final BlockState state = level.getBlockState(pos);
        if (!(state.getBlock() instanceof final NotchedLogBlock block)) {
            return false;
        }
        if (!(block instanceof SlantedBlock)) {
            return block.log().asItem() == whole;
        }
        final BlockState source = SlantedBlock.source(level, pos);
        if (source.getBlock().asItem() == whole) {
            return true;
        }
        // Grass gives quarters of dirt and stone gives quarters of cobblestone, so those fit as well. Only the server knows.
        if (level instanceof final ServerLevel server) {
            final ItemStack piece = SlantedBlocks.pieceOf(Block.getDrops(source, server, pos, null));
            return !piece.isEmpty() && SlantedBlocks.whole(piece) == whole;
        }
        return true;
    }

    private static InteractionResult refill(final UseOnContext context, final BlockPos pos, final Direction side) {
        final Level level = context.getLevel();
        final BlockState state = level.getBlockState(pos);
        final BlockState source = state.getBlock() instanceof SlantedBlock ? SlantedBlock.source(level, pos)
                : ((NotchedLogBlock) state.getBlock()).log().defaultBlockState().setValue(RotatedPillarBlock.AXIS, state.getValue(NotchedLogBlock.AXIS));
        final BlockState next = NotchedLogBlock.total(state) == 1 ? source : NotchedLogBlock.uncut(state, side);
        final int given = level.getBlockEntity(pos) instanceof final SlantedBlockEntity entity ? Math.max(0, entity.given() - 1) : 0;
        return next == null ? InteractionResult.FAIL : set(context, pos, next, source, given);
    }

    private static InteractionResult set(final UseOnContext context, final BlockPos pos, final BlockState state, final BlockState source, final int given) {
        final Level level = context.getLevel();
        final @Nullable Player player = context.getPlayer();
        if ((player != null && !player.mayUseItemAt(pos, context.getClickedFace(), context.getItemInHand()))
                || !level.isUnobstructed(state, pos, player == null ? CollisionContext.empty() : CollisionContext.of(player))) {
            return InteractionResult.FAIL;
        }
        if (level.isClientSide) {
            return InteractionResult.SUCCESS;
        }
        level.setBlock(pos, state, Block.UPDATE_ALL_IMMEDIATE);
        if (level.getBlockEntity(pos) instanceof final SlantedBlockEntity entity) {
            entity.set(source, given);
        }
        final SoundType sound = source.getSoundType(level, pos, player);
        level.playSound(null, pos, sound.getPlaceSound(), SoundSource.BLOCKS, (sound.getVolume() + 1) / 2, sound.getPitch() * 0.8F);
        level.gameEvent(GameEvent.BLOCK_PLACE, pos, GameEvent.Context.of(player, state));
        context.getItemInHand().consume(1, player);
        return InteractionResult.CONSUME;
    }
}
