package dev.worldphysics;

import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongHeapPriorityQueue;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.SectionPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.FallingBlock;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Decides whether a block is still connected to the ground.
 * <p>
 * The search always expands the lowest block first, so in normal terrain it runs almost straight down to
 * bedrock. Only structures that really are cut off get explored completely.
 * <p>
 * One instance is used for one batch of changes: the world must not change between calls to {@link #findFloating}
 * other than through {@link #forgetFloating}.
 */
final class SupportFinder {
    static final TagKey<Block> ANCHORS = TagKey.create(Registries.BLOCK, ResourceLocation.fromNamespaceAndPath("worldphysics", "anchors"));
    static final TagKey<Block> FLOATS = TagKey.create(Registries.BLOCK, ResourceLocation.fromNamespaceAndPath("worldphysics", "floats"));
    private static final Direction[] DIRECTIONS = Direction.values();

    private final ServerLevel level;
    private final int maxBlocks;
    private final LongOpenHashSet grounded = new LongOpenHashSet();
    private final BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
    private LevelChunk chunk;
    /** Treat this notch, and others at the same height of a thick trunk, as broken. */
    private final @Nullable BlockPos loosened;
    private final List<Stress.Fracture> fractures;
    private int inspected;
    /** Notches that something leans on, collected on the way to the ground. */
    private final Set<BlockPos> notches = new LinkedHashSet<>();

    SupportFinder(final ServerLevel level, final int maxBlocks) {
        this(level, maxBlocks, null);
    }

    SupportFinder(final ServerLevel level, final int maxBlocks, final @Nullable BlockPos loosened) {
        this(level, maxBlocks, loosened, List.of());
    }

    SupportFinder(final ServerLevel level, final int maxBlocks, final @Nullable BlockPos loosened, final List<Stress.Fracture> fractures) {
        this.fractures = fractures;
        this.loosened = loosened;
        this.level = level;
        this.maxBlocks = maxBlocks;
    }

    Set<BlockPos> notches() {
        return this.notches;
    }

    int inspected() {
        return this.inspected;
    }

    /** @return the state, or null if the chunk is not loaded */
    @Nullable BlockState state(final int x, final int y, final int z) {
        if (this.level.isOutsideBuildHeight(y)) {
            return Blocks.AIR.defaultBlockState();
        }
        final int cx = SectionPos.blockToSectionCoord(x);
        final int cz = SectionPos.blockToSectionCoord(z);
        if (this.chunk == null || this.chunk.getPos().x != cx || this.chunk.getPos().z != cz) {
            final LevelChunk loaded = this.level.getChunkSource().getChunkNow(cx, cz);
            if (loaded == null) {
                return null;
            }
            this.chunk = loaded;
        }
        return this.chunk.getBlockState(this.cursor.set(x, y, z));
    }

    /** Natural leaves hang on a tree and never hold anything up, otherwise neighbouring crowns would keep cut trees standing. */
    static boolean isNaturalLeaf(final BlockState state) {
        return state.getBlock() instanceof LeavesBlock && !state.getValue(LeavesBlock.PERSISTENT);
    }

    /** Blocks that carry load: anything solid except natural leaves. */
    boolean carries(final BlockState state, final BlockPos pos) {
        return !state.isAir() && !isNaturalLeaf(state) && !state.getCollisionShape(this.level, pos).isEmpty();
    }

    /** A half chopped log no longer holds on to anything beyond its cut end. */
    private boolean cutThrough(final BlockState state, final int x, final int y, final int z, final int dx, final int dy, final int dz) {
        if (!(state.getBlock() instanceof NotchedLogBlock)) {
            return false;
        }
        final Direction up = NotchedLogBlock.up(state);
        if (!NotchedLogBlock.severed(state)
                && (this.loosened == null || up.getAxis().choose(x, y, z) != this.loosened.get(up.getAxis()))) {
            return false;
        }
        return dx * up.getStepX() + dy * up.getStepY() + dz * up.getStepZ() > 0;
    }

    private boolean isFractured(final int x, final int y, final int z, final int dx, final int dy, final int dz) {
        for (final Stress.Fracture fracture : this.fractures) {
            if (fracture.separates(x, y, z, dx, dy, dz)) {
                return true;
            }
        }
        return false;
    }

    boolean isAnchor(final BlockState state, final BlockPos pos) {
        if (state.getDestroySpeed(this.level, pos) < 0 || state.is(ANCHORS)) {
            return true;
        }
        // Everything floats on lava, ice and lily pads also on water.
        final BlockState below = this.state(pos.getX(), pos.getY() - 1, pos.getZ());
        return below != null && (below.getFluidState().is(FluidTags.LAVA) || (state.is(FLOATS) && !below.getFluidState().isEmpty()));
    }

    /**
     * @return all blocks of the unsupported structure containing {@code start}, or null if it is supported,
     * too large, or not something that should move
     */
    @Nullable List<BlockPos> findFloating(final BlockPos start) {
        final BlockState startState = this.state(start.getX(), start.getY(), start.getZ());
        if (startState == null || !this.carries(startState, start) || this.grounded.contains(start.asLong())) {
            return null;
        }

        final LongOpenHashSet seen = new LongOpenHashSet();
        // Sorted by height only; the queue holds packed positions.
        final LongHeapPriorityQueue open = new LongHeapPriorityQueue((a, b) -> Integer.compare(BlockPos.getY(a), BlockPos.getY(b)));
        final BlockPos.MutableBlockPos next = new BlockPos.MutableBlockPos();
        boolean onlyFallingBlocks = true;
        seen.add(start.asLong());
        open.enqueue(start.asLong());

        while (!open.isEmpty()) {
            final long packed = open.dequeueLong();
            final int x = BlockPos.getX(packed);
            final int y = BlockPos.getY(packed);
            final int z = BlockPos.getZ(packed);
            final BlockState state = this.state(x, y, z);
            this.inspected++;

            if (state == null || y <= this.level.getMinBuildHeight() || this.isAnchor(state, next.set(x, y, z)) || seen.size() > this.maxBlocks) {
                this.grounded.addAll(seen);
                return null;
            }
            if (state.getBlock() instanceof NotchedLogBlock) {
                this.notches.add(new BlockPos(x, y, z));
            }
            onlyFallingBlocks &= state.getBlock() instanceof FallingBlock;

            // Branches of acacias and large oaks are only joined at edges and corners.
            final boolean log = state.is(BlockTags.LOGS);
            for (int dx = -1; dx <= 1; dx++) {
                for (int dy = -1; dy <= 1; dy++) {
                    for (int dz = -1; dz <= 1; dz++) {
                        final int steps = Math.abs(dx) + Math.abs(dy) + Math.abs(dz);
                        if (steps == 0 || (steps > 1 && !log)) {
                            continue;
                        }
                        next.set(x + dx, y + dy, z + dz);
                        final long key = next.asLong();
                        if (seen.contains(key)) {
                            continue;
                        }
                        final BlockState other = this.state(next.getX(), next.getY(), next.getZ());
                        if (other == null) {
                            // Unknown territory counts as support.
                            this.grounded.addAll(seen);
                            return null;
                        }
                        if (this.cutThrough(state, x, y, z, dx, dy, dz) || this.cutThrough(other, x + dx, y + dy, z + dz, -dx, -dy, -dz) || this.isFractured(x, y, z, dx, dy, dz)) {
                            continue;
                        }
                        if (!this.carries(other, next) || (steps > 1 && !other.is(BlockTags.LOGS))) {
                            continue;
                        }
                        if (this.grounded.contains(key)) {
                            this.grounded.addAll(seen);
                            return null;
                        }
                        seen.add(key);
                        open.enqueue(key);
                    }
                }
            }
        }

        // Loose sand and gravel already fall in vanilla.
        return onlyFallingBlocks ? null : this.withAttachments(seen);
    }

    /** Adds the tree crown, torches, plants and other things that hang on the structure. */
    private List<BlockPos> withAttachments(final LongOpenHashSet structure) {
        final LongOpenHashSet all = new LongOpenHashSet(structure);
        final LongArrayList queue = new LongArrayList(structure);
        final BlockPos.MutableBlockPos next = new BlockPos.MutableBlockPos();

        for (int i = 0; i < queue.size() && all.size() < this.maxBlocks * 2; i++) {
            final BlockPos from = BlockPos.of(queue.getLong(i));
            final BlockState state = this.state(from.getX(), from.getY(), from.getZ());
            for (final Direction direction : DIRECTIONS) {
                next.setWithOffset(from, direction);
                final long key = next.asLong();
                final BlockState other = this.state(next.getX(), next.getY(), next.getZ());
                if (state == null || other == null || other.isAir() || all.contains(key)) {
                    continue;
                }
                this.inspected++;
                final boolean attached;
                if (isNaturalLeaf(other)) {
                    attached = leafBelongsTo(state, other);
                } else {
                    attached = !this.carries(other, next) && other.getFluidState().isEmpty() && !this.isAnchor(other, next)
                            && !this.heldByOthers(next.immutable(), structure);
                }
                if (attached) {
                    all.add(key);
                    queue.add(key);
                }
            }
        }

        final List<BlockPos> result = new ArrayList<>(all.size());
        all.forEach(key -> result.add(BlockPos.of(key)));
        return result;
    }

    /** Leaves know their distance to the closest log, so following increasing distances yields exactly this tree's crown. */
    private static boolean leafBelongsTo(final BlockState from, final BlockState leaf) {
        final int distance = leaf.getValue(LeavesBlock.DISTANCE);
        if (from.is(BlockTags.LOGS)) {
            return distance == 1;
        }
        return isNaturalLeaf(from) && distance == from.getValue(LeavesBlock.DISTANCE) + 1;
    }

    private boolean heldByOthers(final BlockPos pos, final LongOpenHashSet structure) {
        final BlockPos.MutableBlockPos next = new BlockPos.MutableBlockPos();
        for (final Direction direction : DIRECTIONS) {
            next.setWithOffset(pos, direction);
            final BlockState other = this.state(next.getX(), next.getY(), next.getZ());
            if (other == null || (this.carries(other, next) && !structure.contains(next.asLong()))) {
                return true;
            }
        }
        return false;
    }
}