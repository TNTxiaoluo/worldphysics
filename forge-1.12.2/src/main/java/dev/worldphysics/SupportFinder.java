package dev.worldphysics;

import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.AbstractLongComparator;
import it.unimi.dsi.fastutil.longs.LongHeapPriorityQueue;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.block.state.IBlockState;
import net.minecraft.init.Blocks;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.WorldServer;
import net.minecraft.world.chunk.Chunk;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Decides whether a block is still connected to the ground.
 * <p>
 * The search always expands the lowest block first, so in normal terrain it runs almost straight down to
 * bedrock. Only structures that really are cut off get explored completely.
 * <p>
 * One instance is used for one batch of changes.
 */
final class SupportFinder {
    private static final EnumFacing[] DIRECTIONS = EnumFacing.values();
    /** Leaves farther than this from any log belong to nobody. */
    private static final int CROWN = 6;
    private static final int NOWHERE = Integer.MIN_VALUE;
    /** What stands on that many blocks needs no closer look. */
    private static final int WIDE = 400;

    private final WorldServer world;
    private final int maxBlocks;
    private final LongOpenHashSet grounded = new LongOpenHashSet();
    private final BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
    private Chunk chunk;
    /** Treat this notch, and others at the same height of a thick trunk, as broken. */
    private final BlockPos loosened;
    private final List<Stress.Fracture> fractures;
    /** Everything is cut through between this layer and the next one, see Necks. */
    private int cut = NOWHERE;
    /** Where the last thing that was found stood on the layer below the cut. */
    private final List<BlockPos> feet = new ArrayList<>();
    /** Something was larger than allowed. */
    private boolean tooLarge;
    private int inspected;
    /** Notches that something leans on, collected on the way to the ground. */
    private final Set<BlockPos> notches = new LinkedHashSet<>();

    SupportFinder(final WorldServer world, final int maxBlocks) {
        this(world, maxBlocks, null);
    }

    SupportFinder(final WorldServer world, final int maxBlocks, final BlockPos loosened) {
        this(world, maxBlocks, loosened, Collections.emptyList());
    }

    SupportFinder(final WorldServer world, final int maxBlocks, final BlockPos loosened, final List<Stress.Fracture> fractures) {
        this.fractures = fractures;
        this.loosened = loosened;
        this.world = world;
        this.maxBlocks = maxBlocks;
    }

    static SupportFinder above(final WorldServer world, final int maxBlocks, final int cut) {
        final SupportFinder finder = new SupportFinder(world, maxBlocks);
        finder.cut = cut;
        return finder;
    }

    List<BlockPos> feet() {
        return this.feet;
    }

    /** These blocks stay where they are. */
    void holds(final List<BlockPos> blocks) {
        blocks.forEach(pos -> this.grounded.add(pos.toLong()));
    }

    boolean tooLarge() {
        return this.tooLarge;
    }

    static int x(final long packed) {
        return (int) (packed >> 38);
    }

    static int y(final long packed) {
        return (int) (packed << 26 >> 52);
    }

    static int z(final long packed) {
        return (int) (packed << 38 >> 38);
    }

    Set<BlockPos> notches() {
        return this.notches;
    }

    int inspected() {
        return this.inspected;
    }

    /** @return the state, or null if the chunk is not loaded */
    IBlockState state(final int x, final int y, final int z) {
        if (y < 0 || y > 255) {
            return Blocks.AIR.getDefaultState();
        }
        final int cx = x >> 4, cz = z >> 4;
        if (this.chunk == null || this.chunk.x != cx || this.chunk.z != cz) {
            final Chunk loaded = this.world.getChunkProvider().getLoadedChunk(cx, cz);
            if (loaded == null) {
                return null;
            }
            this.chunk = loaded;
        }
        return this.chunk.getBlockState(x, y, z);
    }

    private IBlockState state(final long packed) {
        return this.state(x(packed), y(packed), z(packed));
    }

    /** Blocks that carry load: anything solid except natural leaves. */
    boolean carries(final IBlockState state, final BlockPos pos) {
        return Kind.of(state).carries(this.world, pos, state);
    }

    /** A half chopped log no longer holds on to anything beyond its cut end. */
    private boolean cutThrough(final IBlockState state, final int x, final int y, final int z, final int dx, final int dy, final int dz) {
        if (!(state.getBlock() instanceof SlantedBlock)) {
            return false;
        }
        final EnumFacing up = SlantedBlock.up(state);
        if (!SlantedBlock.severed(state)) {
            if (this.loosened == null) {
                return false;
            }
            final EnumFacing.Axis axis = up.getAxis();
            if ((axis == EnumFacing.Axis.X ? x : axis == EnumFacing.Axis.Y ? y : z) != Balance.along(this.loosened, axis)) {
                return false;
            }
        }
        return dx * up.getXOffset() + dy * up.getYOffset() + dz * up.getZOffset() > 0;
    }

    private boolean isFractured(final int x, final int y, final int z, final int dx, final int dy, final int dz) {
        if (this.cut != NOWHERE && (dy == -1 && y == this.cut + 1 || dy == 1 && y == this.cut)) {
            return true;
        }
        for (final Stress.Fracture fracture : this.fractures) {
            if (fracture.separates(x, y, z, dx, dy, dz)) {
                return true;
            }
        }
        return false;
    }

    boolean isAnchor(final IBlockState state, final BlockPos pos) {
        final Kind kind = Kind.of(state);
        if (kind.anchor) {
            return true;
        }
        // Everything floats on lava, ice and lily pads also on water.
        final IBlockState below = this.state(pos.getX(), pos.getY() - 1, pos.getZ());
        return below != null && (Kind.of(below).lava || kind.floats && Kind.of(below).liquid);
    }

    /**
     * @return all blocks of the unsupported structure containing {@code start}, or null if it is supported,
     * too large, or not something that should move
     */
    List<BlockPos> findFloating(final BlockPos start) {
        final IBlockState startState = this.state(start.getX(), start.getY(), start.getZ());
        if (startState == null || !this.carries(startState, start) || this.grounded.contains(start.toLong())) {
            return null;
        }

        this.feet.clear();
        final LongOpenHashSet seen = new LongOpenHashSet();
        // Sorted by height only; the queue holds packed positions.
        final LongHeapPriorityQueue open = new LongHeapPriorityQueue(new AbstractLongComparator() {
            @Override
            public int compare(final long a, final long b) {
                return Integer.compare(y(a), y(b));
            }
        });
        final BlockPos.MutableBlockPos next = new BlockPos.MutableBlockPos();
        boolean onlyFallingBlocks = true;
        seen.add(start.toLong());
        open.enqueue(start.toLong());

        while (!open.isEmpty()) {
            final long packed = open.dequeueLong();
            final int x = x(packed), y = y(packed), z = z(packed);
            final IBlockState state = this.state(x, y, z);
            this.inspected++;

            if (this.cut != NOWHERE && y == this.cut + 1) {
                final IBlockState below = this.state(x, y - 1, z);
                if (below != null && this.carries(below, next.setPos(x, y - 1, z))) {
                    this.feet.add(new BlockPos(x, y - 1, z));
                }
            }
            this.tooLarge |= seen.size() > this.maxBlocks;
            if (state == null || y <= 0 || this.isAnchor(state, next.setPos(x, y, z)) || seen.size() > this.maxBlocks || this.feet.size() > WIDE) {
                this.grounded.addAll(seen);
                return null;
            }
            if (state.getBlock() instanceof SlantedBlock) {
                this.notches.add(new BlockPos(x, y, z));
            }
            final Kind kind = Kind.of(state);
            onlyFallingBlocks &= kind.falling;

            // Branches of acacias and large oaks are only joined at edges and corners.
            for (int dx = -1; dx <= 1; dx++) {
                for (int dy = -1; dy <= 1; dy++) {
                    for (int dz = -1; dz <= 1; dz++) {
                        final int steps = Math.abs(dx) + Math.abs(dy) + Math.abs(dz);
                        if (steps == 0 || (steps > 1 && !kind.log)) {
                            continue;
                        }
                        next.setPos(x + dx, y + dy, z + dz);
                        final long key = next.toLong();
                        if (seen.contains(key)) {
                            continue;
                        }
                        final IBlockState other = this.state(next.getX(), next.getY(), next.getZ());
                        if (other == null) {
                            // Unknown territory counts as support.
                            this.grounded.addAll(seen);
                            return null;
                        }
                        if (this.cutThrough(state, x, y, z, dx, dy, dz) || this.cutThrough(other, x + dx, y + dy, z + dz, -dx, -dy, -dz) || this.isFractured(x, y, z, dx, dy, dz)) {
                            continue;
                        }
                        if (!this.carries(other, next) || (steps > 1 && !Kind.of(other).log)) {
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
        all.addAll(this.crown(structure));
        final LongArrayList queue = new LongArrayList(all);
        final BlockPos.MutableBlockPos next = new BlockPos.MutableBlockPos();

        for (int i = 0; i < queue.size() && all.size() < this.maxBlocks * 2; i++) {
            final long from = queue.getLong(i);
            for (final EnumFacing direction : DIRECTIONS) {
                next.setPos(x(from) + direction.getXOffset(), y(from) + direction.getYOffset(), z(from) + direction.getZOffset());
                final long key = next.toLong();
                final IBlockState other = this.state(next.getX(), next.getY(), next.getZ());
                if (other == null || Kind.of(other).air || all.contains(key)) {
                    continue;
                }
                this.inspected++;
                final Kind kind = Kind.of(other);
                if (!kind.natural && !kind.liquid && !this.carries(other, next) && !this.isAnchor(other, next) && !this.heldByOthers(next.toImmutable(), structure)) {
                    all.add(key);
                    queue.add(key);
                }
            }
        }

        final List<BlockPos> result = new ArrayList<>(all.size());
        for (final long key : all.toLongArray()) {
            result.add(BlockPos.fromLong(key));
        }
        return result;
    }

    /**
     * The leaves that are closer to the logs of this structure than to those of any other tree. The game does not remember
     * distances in this version, so they are worked out here.
     */
    private LongOpenHashSet crown(final LongOpenHashSet structure) {
        final LongOpenHashSet logs = new LongOpenHashSet(), result = new LongOpenHashSet();
        for (final long key : structure.toLongArray()) {
            if (Kind.of(this.state(key)).log) {
                logs.add(key);
            }
        }
        final Long2IntOpenHashMap own = this.spread(logs, CROWN, null);
        if (own.isEmpty()) {
            return result;
        }
        // Another trunk that is as close as this one is at most so far away from these leaves.
        final LongOpenHashSet others = new LongOpenHashSet();
        final Long2IntOpenHashMap around = this.spread(new LongOpenHashSet(own.keySet()), CROWN - 1, null);
        around.putAll(own);
        for (final long leaf : around.keySet().toLongArray()) {
            for (final EnumFacing direction : DIRECTIONS) {
                final int x = x(leaf) + direction.getXOffset(), y = y(leaf) + direction.getYOffset(), z = z(leaf) + direction.getZOffset();
                final IBlockState state = this.state(x, y, z);
                final long key = new BlockPos(x, y, z).toLong();
                if (state != null && Kind.of(state).log && !logs.contains(key)) {
                    others.add(key);
                }
            }
        }
        final Long2IntOpenHashMap theirs = this.spread(others, CROWN, around);
        for (final long leaf : own.keySet().toLongArray()) {
            if (result.size() < this.maxBlocks && (!theirs.containsKey(leaf) || theirs.get(leaf) >= own.get(leaf))) {
                result.add(leaf);
            }
        }
        return result;
    }

    /** @return the natural leaves around these blocks, with the number of steps to them */
    private Long2IntOpenHashMap spread(final LongOpenHashSet from, final int steps, final Long2IntOpenHashMap only) {
        final Long2IntOpenHashMap found = new Long2IntOpenHashMap();
        LongArrayList edge = new LongArrayList(from);
        for (int step = 1; step <= steps && !edge.isEmpty(); step++) {
            final LongArrayList next = new LongArrayList();
            for (int i = 0; i < edge.size(); i++) {
                final long at = edge.getLong(i);
                for (final EnumFacing direction : DIRECTIONS) {
                    final int x = x(at) + direction.getXOffset(), y = y(at) + direction.getYOffset(), z = z(at) + direction.getZOffset();
                    final long key = this.cursor.setPos(x, y, z).toLong();
                    if (found.containsKey(key) || from.contains(key) || only != null && !only.containsKey(key)) {
                        continue;
                    }
                    final IBlockState state = this.state(x, y, z);
                    this.inspected++;
                    if (state != null && Kind.of(state).natural) {
                        found.put(key, step);
                        next.add(key);
                    }
                }
            }
            edge = next;
        }
        return found;
    }

    private boolean heldByOthers(final BlockPos pos, final LongOpenHashSet structure) {
        final BlockPos.MutableBlockPos next = new BlockPos.MutableBlockPos();
        for (final EnumFacing direction : DIRECTIONS) {
            next.setPos(pos.getX() + direction.getXOffset(), pos.getY() + direction.getYOffset(), pos.getZ() + direction.getZOffset());
            final IBlockState other = this.state(next.getX(), next.getY(), next.getZ());
            if (other == null || (this.carries(other, next) && !structure.contains(next.toLong()))) {
                return true;
            }
        }
        return false;
    }
}
