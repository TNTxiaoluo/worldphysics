package dev.worldphysics;

import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.SignalGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RedstoneLampBlock;
import net.minecraft.world.level.block.TntBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.IntSupplier;

/**
 * Redstone between the world and structures that lie still. A block of a structure and a block of the world touch if the middle of the
 * place next to the one lies in the other. Power goes across this gap as usual, one tick later.
 */
public final class Linking {
    /** Farther than this and it is not the same place any more. */
    private static final double MOVED = 0.1, TURNED = 0.998;
    /** Wire only climbs a step if the structure stands about upright. */
    private static final double UPRIGHT = 0.9;
    private static final Direction[] WAYS = Direction.values();
    /** The structures that give or take power, all on the server thread. */
    private static final Map<Level, List<FallingStructure>> LINKED = new HashMap<>();
    private static boolean alone;

    private Linking() {
    }

    /** What a structure gives and takes while it lies in one place. */
    static final class Link {
        private final Vec3 local, world;
        private final Quaternionf turn;
        /** For blocks of the world: the power from each side, first the usual one, then the one that goes through full blocks, then that again without what came out of wire. */
        private Long2ObjectOpenHashMap<byte[]> given = new Long2ObjectOpenHashMap<>();
        /** For blocks of the structure: the power from the world, the usual one and 16 times the other. */
        private Long2IntOpenHashMap taken = new Long2IntOpenHashMap();
        /** Something changed here or there. */
        boolean touched = true;

        private Link(final FallingStructure structure) {
            this.local = Vec3.atCenterOf(structure.block(0));
            this.world = structure.toWorld(this.local);
            this.turn = new Quaternionf(structure.now);
        }

        private boolean moved(final FallingStructure structure) {
            return structure.toWorld(this.local).distanceToSqr(this.world) > MOVED * MOVED || Math.abs(this.turn.dot(structure.now)) < TURNED;
        }
    }

    /** Whether redstone does something to this block, or the other way round. */
    static boolean reacts(final BlockState state) {
        return state.isSignalSource() || state.hasProperty(BlockStateProperties.POWERED) || state.hasProperty(BlockStateProperties.POWER)
                || state.hasProperty(BlockStateProperties.EXTENDED) || state.hasProperty(BlockStateProperties.TRIGGERED) || state.hasProperty(BlockStateProperties.ENABLED)
                || state.getBlock() instanceof RedstoneLampBlock || state.getBlock() instanceof TntBlock;
    }

    /** @param way from the block that asks to the one at this position */
    public static int signal(final SignalGetter where, final int signal, final BlockPos pos, final Direction way, final boolean direct) {
        if (signal >= 15 || LINKED.isEmpty() || !(where instanceof final ServerLevel level)) {
            return signal;
        }
        final Within within = Within.of(level);
        if (within != null) {
            return Math.max(signal, within.received(pos, way, direct));
        }
        final List<FallingStructure> linked = alone ? null : LINKED.get(level);
        if (linked == null) {
            return signal;
        }
        int best = signal;
        final long asks = pos.relative(way.getOpposite()).asLong();
        // Wire that asks gives nothing itself in the meantime.
        final int kind = !direct ? 0 : Blocks.REDSTONE_WIRE.defaultBlockState().isSignalSource() ? 6 : 12;
        for (final FallingStructure structure : linked) {
            final byte[] given = structure.link == null ? null : structure.link.given.get(asks);
            if (given != null) {
                best = Math.max(best, given[way.get3DDataValue() + kind]);
            }
        }
        return best;
    }

    /** What the world alone gives, or a structure would keep itself going. */
    static int withoutStructures(final IntSupplier look) {
        final boolean before = alone;
        alone = true;
        try {
            return look.getAsInt();
        } finally {
            alone = before;
        }
    }

    /** A block of the world told its neighbours that something changed. */
    public static void changed(final ServerLevel level, final BlockPos pos) {
        final List<FallingStructure> linked = LINKED.isEmpty() ? null : LINKED.get(level);
        if (linked != null) {
            for (final FallingStructure structure : linked) {
                final double reach = structure.reach() + 2;
                if (structure.link != null && structure.distanceToSqr(Vec3.atCenterOf(pos)) < reach * reach) {
                    structure.link.touched = true;
                }
            }
        }
    }

    static void forget(final Level level) {
        LINKED.remove(level);
    }

    /** The structure is gone, or only sleeps with its part of the world. */
    static void forget(final FallingStructure structure) {
        final Link link = structure.link;
        if (link != null && structure.level() instanceof final ServerLevel level) {
            drop(structure);
            if (structure.getRemovalReason() != null && structure.getRemovalReason().shouldDestroy()) {
                tell(level, link.given.keySet());
            }
        }
    }

    private static void drop(final FallingStructure structure) {
        structure.link = null;
        final List<FallingStructure> linked = LINKED.get(structure.level());
        if (linked != null && linked.remove(structure) && linked.isEmpty()) {
            LINKED.remove(structure.level());
        }
    }

    /** Server, once per tick. */
    static void tick(final FallingStructure structure) {
        final ServerLevel level = (ServerLevel) structure.level();
        if (structure.torn) {
            // The power that came from what it was part of is gone.
            structure.torn = false;
            if (structure.wired) {
                Within.run(structure, within -> {
                    for (int i = 0; i < structure.states.length; i++) {
                        if (reacts(structure.states[i])) {
                            level.neighborChanged(structure.block(i), Blocks.REDSTONE_WIRE, structure.block(i));
                        }
                    }
                    return true;
                });
            }
        }
        if (structure.isRemoved()) {
            return;
        }
        final Link link = structure.link;
        if (link == null) {
            if (structure.wired && structure.body.asleep()) {
                structure.link = new Link(structure);
                LINKED.computeIfAbsent(level, l -> new ArrayList<>()).add(structure);
                look(structure, level, structure.link);
            }
        } else if (!structure.wired || link.moved(structure)) {
            drop(structure);
            final LongSet cells = link.taken.keySet();
            if (!cells.isEmpty()) {
                Within.run(structure, within -> {
                    cells.forEach(cell -> hear(level, BlockPos.of(cell)));
                    return true;
                });
            }
            tell(level, link.given.keySet());
        } else if (link.touched) {
            look(structure, level, link);
        }
    }

    /** Works out what goes both ways, and tells those for whom it is not what it was. */
    private static void look(final FallingStructure structure, final ServerLevel level, final Link link) {
        link.touched = false;
        final Long2ObjectOpenHashMap<byte[]> given = new Long2ObjectOpenHashMap<>();
        final Long2IntOpenHashMap taken = new Long2IntOpenHashMap();
        Within.run(structure, within -> {
            for (int i = 0; i < structure.states.length; i++) {
                final BlockState state = structure.states[i];
                final BlockPos cell = structure.block(i);
                final boolean reacts = reacts(state), solid = state.isRedstoneConductor(level, cell);
                if (reacts || solid) {
                    look(structure, level, cell, state, reacts, solid, given, taken);
                }
            }
            final LongOpenHashSet other = new LongOpenHashSet();
            taken.long2IntEntrySet().forEach(e -> {
                if (link.taken.get(e.getLongKey()) != e.getIntValue()) {
                    other.add(e.getLongKey());
                }
            });
            link.taken.keySet().forEach(cell -> {
                if (!taken.containsKey(cell)) {
                    other.add(cell);
                }
            });
            link.taken = taken;
            other.forEach(cell -> hear(level, BlockPos.of(cell)));
            return !other.isEmpty();
        });
        if (structure.isRemoved() || structure.link != link) {
            return;
        }
        final LongOpenHashSet other = new LongOpenHashSet();
        given.long2ObjectEntrySet().forEach(e -> {
            if (!Arrays.equals(link.given.get(e.getLongKey()), e.getValue())) {
                other.add(e.getLongKey());
            }
        });
        link.given.keySet().forEach(pos -> {
            if (!given.containsKey(pos)) {
                other.add(pos);
            }
        });
        link.given = given;
        tell(level, other);
    }

    private static void look(final FallingStructure structure, final ServerLevel level, final BlockPos cell, final BlockState state, final boolean reacts, final boolean solid,
                             final Long2ObjectOpenHashMap<byte[]> given, final Long2IntOpenHashMap taken) {
        boolean open = false;
        int usual = 0, through = 0, all = 0, wireless = 0;
        for (final Direction way : WAYS) {
            final BlockPos next = cell.relative(way);
            final boolean free = structure.cell(next.getX(), next.getY(), next.getZ()) < 0;
            open |= free;
            if (free && reacts) {
                usual = Math.max(usual, level.getSignal(next, way));
            }
            if (solid) {
                final int direct = level.getDirectSignal(next, way);
                all = Math.max(all, direct);
                if (direct > wireless && !(free ? Within.real(level, place(structure, next)) : level.getBlockState(next)).is(Blocks.REDSTONE_WIRE)) {
                    wireless = direct;
                }
                through = Math.max(through, free ? direct : 0);
            }
        }
        if (usual > 0 || through > 0) {
            taken.put(cell.asLong(), usual | through << 4);
        }
        if (!open || !state.isSignalSource() && all == 0) {
            return;
        }
        for (final Direction way : WAYS) {
            final BlockPos next = cell.relative(way);
            if (structure.cell(next.getX(), next.getY(), next.getZ()) >= 0) {
                continue;
            }
            final Direction back = way.getOpposite();
            final BlockPos at = place(structure, next);
            // As in the world, wire gets nothing that came out of wire, or it would keep itself going for ever.
            final boolean wire = Within.real(level, at).is(Blocks.REDSTONE_WIRE);
            if (state.is(Blocks.REDSTONE_WIRE)) {
                // One less with every step, so it dies down by itself when the source is gone.
                final BlockPos other = wire(level, structure, cell, way, at);
                if (other != null) {
                    give(given, other, structure.toWorld(back), state.getValue(BlockStateProperties.POWER) - 1, 0, 0);
                }
                if (wire) {
                    continue;
                }
            }
            final int weak = Math.max(wire ? wireless : all, state.getSignal(level, cell, back)), strong = state.getDirectSignal(level, cell, back);
            give(given, at, structure.toWorld(back), weak, strong, state.is(Blocks.REDSTONE_WIRE) ? 0 : strong);
        }
    }

    private static void give(final Long2ObjectOpenHashMap<byte[]> given, final BlockPos at, final Direction from, final int weak, final int strong, final int wireless) {
        if (weak > 0 || strong > 0) {
            final byte[] power = given.computeIfAbsent(at.asLong(), p -> new byte[18]);
            final int side = from.get3DDataValue();
            power[side] = (byte) Math.max(power[side], weak);
            power[side + 6] = (byte) Math.max(power[side + 6], strong);
            power[side + 12] = (byte) Math.max(power[side + 12], wireless);
        }
    }

    /**
     * The wire of the world that the wire of a structure leads to, up or down a step as well, or null.
     *
     * @param at the place in the world next to the wire of the structure
     */
    static @Nullable BlockPos wire(final Level level, final FallingStructure structure, final BlockPos cell, final Direction way, final BlockPos at) {
        final BlockState there = Within.real(level, at);
        if (there.is(Blocks.REDSTONE_WIRE)) {
            return at;
        }
        if (way.getAxis().isVertical() || structure.turn(new Vec3(0, 1, 0)).y < UPRIGHT) {
            return null;
        }
        final int above = structure.cell(cell.getX(), cell.getY() + 1, cell.getZ());
        final boolean solid = there.isRedstoneConductor(level, at);
        if (solid && above >= 0 && structure.states[above].isRedstoneConductor(level, cell.above())) {
            return null;
        }
        final BlockPos step = solid ? at.above() : at.below();
        return Within.real(level, step).is(Blocks.REDSTONE_WIRE) ? step : null;
    }

    /** The block of the world where this one of the structure lies. */
    private static BlockPos place(final FallingStructure structure, final BlockPos local) {
        return BlockPos.containing(structure.toWorld(Vec3.atCenterOf(local)));
    }

    /** A block of the structure learns that its surroundings changed, and passes it on if power goes through it. */
    private static void hear(final ServerLevel level, final BlockPos cell) {
        final BlockState state = level.getBlockState(cell);
        level.neighborChanged(cell, Blocks.REDSTONE_WIRE, cell);
        if (state.isRedstoneConductor(level, cell)) {
            level.updateNeighborsAt(cell, state.getBlock());
        }
    }

    /** The same for blocks of the world. */
    private static void tell(final ServerLevel level, final LongSet places) {
        for (final long place : places.toLongArray()) {
            final BlockPos pos = BlockPos.of(place);
            if (level.isLoaded(pos)) {
                final BlockState state = level.getBlockState(pos);
                level.neighborChanged(pos, Blocks.REDSTONE_WIRE, pos);
                if (state.isRedstoneConductor(level, pos)) {
                    level.updateNeighborsAt(pos, state.getBlock());
                }
            }
        }
    }
}
