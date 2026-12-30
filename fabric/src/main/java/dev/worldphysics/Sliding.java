package dev.worldphysics;

import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.piston.PistonHeadBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.Map;

/** Client: a piston moved some blocks of a structure by one. They are there already, but it shall look as if they slide. */
final class Sliding {
    /** Ticks it takes, as in the world. */
    private static final int TICKS = 2;
    private static final StreamCodec<ByteBuf, BlockState> STATE = ByteBufCodecs.VAR_INT.map(Block::stateById, Block::getId);

    /**
     * @param meanwhile how the piston looks while it moves, or air if that is how it is
     * @param blocks    where they are now
     */
    record Slide(int structure, BlockPos piston, BlockState meanwhile, Direction to, Map<BlockPos, BlockState> blocks) implements CustomPacketPayload {
        static final Type<Slide> TYPE = new Type<>(WorldPhysics.id("slide"));
        static final StreamCodec<ByteBuf, Slide> CODEC = StreamCodec.composite(ByteBufCodecs.VAR_INT, Slide::structure, BlockPos.STREAM_CODEC, Slide::piston, STATE, Slide::meanwhile,
                Direction.STREAM_CODEC, Slide::to, ByteBufCodecs.map(HashMap::new, BlockPos.STREAM_CODEC, STATE), Slide::blocks, Slide::new);

        @Override
        public Type<Slide> type() {
            return TYPE;
        }
    }

    /** A piston of a structure pushes a block of the world. */
    record Moved(BlockPos from, BlockState state, Direction to) implements CustomPacketPayload {
        static final Type<Moved> TYPE = new Type<>(WorldPhysics.id("moved"));
        static final StreamCodec<ByteBuf, Moved> CODEC = StreamCodec.composite(BlockPos.STREAM_CODEC, Moved::from, STATE, Moved::state, Direction.STREAM_CODEC, Moved::to, Moved::new);

        @Override
        public Type<Moved> type() {
            return TYPE;
        }
    }

    final BlockPos piston;
    BlockState meanwhile;
    final Direction to;
    final Map<BlockPos, BlockState> blocks;
    /** Age of the structure when it began. */
    private final int start;
    /** The surfaces, see StructureMesh, and whether the arm is drawn short in them. */
    @Nullable Object drawn;
    boolean brief;

    private Sliding(final Slide slide, final int start) {
        this.piston = slide.piston;
        this.meanwhile = slide.meanwhile;
        this.to = slide.to;
        this.blocks = new HashMap<>(slide.blocks);
        this.start = start;
    }

    static void take(final @Nullable Level level, final Slide slide) {
        if (level != null && !slide.blocks.isEmpty() && level.getEntity(slide.structure) instanceof final FallingStructure structure) {
            structure.slides.forEach(old -> {
                old.blocks.keySet().removeAll(slide.blocks.keySet());
                old.drawn = null;
                if (old.piston.equals(slide.piston)) {
                    old.meanwhile = Blocks.AIR.defaultBlockState();
                }
            });
            structure.slides.add(new Sliding(slide, structure.tickCount));
            structure.drawn = null;
        }
    }

    static void take(final @Nullable Level level, final Moved moved) {
        final BlockPos next = moved.from.relative(moved.to);
        if (level != null && level.isLoaded(moved.from) && level.isLoaded(next)) {
            level.setBlock(moved.from, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
            Pushing.slide(level, next, moved.state, moved.to);
        }
    }

    /** How much of the way is left, from 1 to 0. */
    float left(final FallingStructure structure, final float partial) {
        return 1 - Math.clamp((structure.tickCount - this.start + partial) / TICKS, 0F, 1F);
    }

    /** How the blocks look at the moment. The whole arm would stick out behind the piston. */
    Map<BlockPos, BlockState> looks(final float left) {
        this.brief = this.meanwhile.isAir() ? left > 0.75F : left < 0.25F;
        if (!this.brief) {
            return this.blocks;
        }
        final Map<BlockPos, BlockState> all = new HashMap<>(this.blocks);
        all.replaceAll((pos, state) -> state.is(Blocks.PISTON_HEAD) ? state.setValue(PistonHeadBlock.SHORT, true) : state);
        return all;
    }

    /** What the rest of the structure looks like meanwhile. */
    static Map<BlockPos, BlockState> rest(final FallingStructure structure) {
        final Map<BlockPos, BlockState> rest = new HashMap<>();
        for (final Sliding slide : structure.slides) {
            slide.blocks.keySet().forEach(pos -> rest.put(pos, Blocks.AIR.defaultBlockState()));
        }
        for (final Sliding slide : structure.slides) {
            if (!slide.meanwhile.isAir()) {
                rest.put(slide.piston, slide.meanwhile);
            }
        }
        return rest;
    }
}