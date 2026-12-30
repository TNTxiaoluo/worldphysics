package dev.worldphysics;

import dev.worldphysics.joml.Quaternionf;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import net.minecraft.block.BlockNote;
import net.minecraft.block.BlockRedstoneLight;
import net.minecraft.block.BlockRedstoneWire;
import net.minecraft.block.BlockTNT;
import net.minecraft.block.properties.IProperty;
import net.minecraft.block.state.IBlockState;
import net.minecraft.init.Blocks;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;
import net.minecraft.world.WorldServer;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.IntSupplier;

/**
 * Redstone between the world and structures that lie still. A block of a structure and a block of the world touch if the middle of the
 * place next to the one lies in the other. Power goes across this gap as usual, one tick later.
 */
final class Linking {
    /** Farther than this and it is not the same place any more. */
    private static final double MOVED = 0.1, TURNED = 0.998;
    /** Wire only climbs a step if the structure stands about upright. */
    private static final double UPRIGHT = 0.9;
    private static final EnumFacing[] WAYS = EnumFacing.values();
    private static final Set<String> SWITCHED = new HashSet<>(Arrays.asList("powered", "power", "extended", "triggered", "enabled"));
    /** The structures that give or take power, all on the server thread. */
    private static final Map<World, List<FallingStructure>> LINKED = new IdentityHashMap<>();
    private static boolean alone;

    private Linking() {
    }

    /** What a structure gives and takes while it lies in one place. */
    static final class Link {
        private final Vec3d local, world;
        private final Quaternionf turn;
        /** For blocks of the world: the power from each side, first the usual one, then the one that goes through full blocks, then that again without what came out of wire. */
        private Long2ObjectOpenHashMap<byte[]> given = new Long2ObjectOpenHashMap<>();
        /** For blocks of the structure: the power from the world, the usual one and 16 times the other. */
        private Long2IntOpenHashMap taken = new Long2IntOpenHashMap();
        /** Something changed here or there. */
        boolean touched = true;

        private Link(final FallingStructure structure) {
            this.local = Within.middle(structure.block(0));
            this.world = structure.toWorld(this.local);
            this.turn = new Quaternionf(structure.now);
        }

        private boolean moved(final FallingStructure structure) {
            return structure.toWorld(this.local).squareDistanceTo(this.world) > MOVED * MOVED || Math.abs(this.turn.dot(structure.now)) < TURNED;
        }
    }

    /** Whether redstone does something to this block, or the other way round. */
    static boolean reacts(final IBlockState state) {
        if (state.canProvidePower() || state.getBlock() instanceof BlockRedstoneLight || state.getBlock() instanceof BlockTNT || state.getBlock() instanceof BlockNote) {
            return true;
        }
        final Collection<IProperty<?>> properties = state.getPropertyKeys();
        for (final IProperty<?> property : properties) {
            if (SWITCHED.contains(property.getName())) {
                return true;
            }
        }
        return false;
    }

    private static boolean conducts(final World world, final BlockPos pos, final IBlockState state) {
        return state.getBlock().isNormalCube(state, world, pos);
    }

    /** @param way from the block that asks to the one at this position */
    static int signal(final World world, final int signal, final BlockPos pos, final EnumFacing way, final boolean direct) {
        if (signal >= 15 || world.isRemote || LINKED.isEmpty()) {
            return signal;
        }
        final Within within = Within.of(world);
        if (within != null) {
            return Math.max(signal, within.received(pos, way, direct));
        }
        final List<FallingStructure> linked = alone ? null : LINKED.get(world);
        if (linked == null) {
            return signal;
        }
        int best = signal;
        final long asks = pos.offset(way.getOpposite()).toLong();
        // Wire that asks gives nothing itself in the meantime.
        final int kind = !direct ? 0 : Blocks.REDSTONE_WIRE.getDefaultState().canProvidePower() ? 6 : 12;
        for (final FallingStructure structure : linked) {
            final byte[] given = structure.link == null ? null : structure.link.given.get(asks);
            if (given != null) {
                best = Math.max(best, given[way.getIndex() + kind]);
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
    static void changed(final World world, final BlockPos pos) {
        final List<FallingStructure> linked = LINKED.isEmpty() ? null : LINKED.get(world);
        if (linked != null) {
            for (final FallingStructure structure : linked) {
                final double reach = structure.reach() + 2;
                if (structure.link != null && structure.getDistanceSqToCenter(pos) < reach * reach) {
                    structure.link.touched = true;
                }
            }
        }
    }

    static void forget(final World world) {
        if (!world.isRemote) {
            LINKED.remove(world);
        }
    }

    /** The structure is gone, or only sleeps with its part of the world. */
    static void forget(final FallingStructure structure) {
        final Link link = structure.link;
        if (link != null && structure.world instanceof WorldServer) {
            drop(structure);
            if (structure.isDead) {
                tell(structure.world, link.given.keySet());
            }
        }
    }

    private static void drop(final FallingStructure structure) {
        structure.link = null;
        final List<FallingStructure> linked = LINKED.get(structure.world);
        if (linked != null && linked.remove(structure) && linked.isEmpty()) {
            LINKED.remove(structure.world);
        }
    }

    /** Server, once per tick. */
    static void tick(final FallingStructure structure) {
        final World world = structure.world;
        if (structure.torn) {
            // The power that came from what it was part of is gone.
            structure.torn = false;
            if (structure.wired) {
                Within.run(structure, within -> {
                    for (int i = 0; i < structure.states.length; i++) {
                        if (reacts(structure.states[i])) {
                            world.neighborChanged(structure.block(i), Blocks.REDSTONE_WIRE, structure.block(i));
                        }
                    }
                    return true;
                });
            }
        }
        if (structure.isDead) {
            return;
        }
        final Link link = structure.link;
        if (link == null) {
            if (structure.wired && structure.body.asleep()) {
                structure.link = new Link(structure);
                LINKED.computeIfAbsent(world, l -> new ArrayList<>()).add(structure);
                look(structure, world, structure.link);
            }
        } else if (!structure.wired || link.moved(structure)) {
            drop(structure);
            final LongSet cells = link.taken.keySet();
            if (!cells.isEmpty()) {
                Within.run(structure, within -> {
                    for (final long cell : cells.toLongArray()) {
                        hear(world, BlockPos.fromLong(cell));
                    }
                    return true;
                });
            }
            tell(world, link.given.keySet());
        } else if (link.touched) {
            look(structure, world, link);
        }
    }

    /** Works out what goes both ways, and tells those for whom it is not what it was. */
    private static void look(final FallingStructure structure, final World world, final Link link) {
        link.touched = false;
        final Long2ObjectOpenHashMap<byte[]> given = new Long2ObjectOpenHashMap<>();
        final Long2IntOpenHashMap taken = new Long2IntOpenHashMap();
        Within.run(structure, within -> {
            for (int i = 0; i < structure.states.length; i++) {
                final IBlockState state = structure.states[i];
                final BlockPos cell = structure.block(i);
                final boolean reacts = reacts(state), solid = conducts(world, cell, state);
                if (reacts || solid) {
                    look(structure, world, cell, state, reacts, solid, given, taken);
                }
            }
            final LongOpenHashSet other = new LongOpenHashSet();
            for (final long cell : taken.keySet().toLongArray()) {
                if (link.taken.get(cell) != taken.get(cell)) {
                    other.add(cell);
                }
            }
            for (final long cell : link.taken.keySet().toLongArray()) {
                if (!taken.containsKey(cell)) {
                    other.add(cell);
                }
            }
            link.taken = taken;
            for (final long cell : other.toLongArray()) {
                hear(world, BlockPos.fromLong(cell));
            }
            return !other.isEmpty();
        });
        if (structure.isDead || structure.link != link) {
            return;
        }
        final LongOpenHashSet other = new LongOpenHashSet();
        for (final long pos : given.keySet().toLongArray()) {
            if (!Arrays.equals(link.given.get(pos), given.get(pos))) {
                other.add(pos);
            }
        }
        for (final long pos : link.given.keySet().toLongArray()) {
            if (!given.containsKey(pos)) {
                other.add(pos);
            }
        }
        link.given = given;
        tell(world, other);
    }

    private static void look(final FallingStructure structure, final World world, final BlockPos cell, final IBlockState state, final boolean reacts, final boolean solid,
                             final Long2ObjectOpenHashMap<byte[]> given, final Long2IntOpenHashMap taken) {
        boolean open = false;
        int usual = 0, through = 0, all = 0, wireless = 0;
        for (final EnumFacing way : WAYS) {
            final BlockPos next = cell.offset(way);
            final boolean free = structure.cell(next) < 0;
            open |= free;
            if (free && reacts) {
                usual = Math.max(usual, world.getRedstonePower(next, way));
            }
            if (solid) {
                final int direct = world.getStrongPower(next, way);
                all = Math.max(all, direct);
                if (direct > wireless && (free ? Within.real(world, place(structure, next)) : world.getBlockState(next)).getBlock() != Blocks.REDSTONE_WIRE) {
                    wireless = direct;
                }
                through = Math.max(through, free ? direct : 0);
            }
        }
        if (usual > 0 || through > 0) {
            taken.put(cell.toLong(), usual | through << 4);
        }
        if (!open || !state.canProvidePower() && all == 0) {
            return;
        }
        for (final EnumFacing way : WAYS) {
            final BlockPos next = cell.offset(way);
            if (structure.cell(next) >= 0) {
                continue;
            }
            final EnumFacing back = way.getOpposite();
            final BlockPos at = place(structure, next);
            // As in the world, wire gets nothing that came out of wire, or it would keep itself going for ever.
            final boolean wire = Within.real(world, at).getBlock() == Blocks.REDSTONE_WIRE;
            if (state.getBlock() == Blocks.REDSTONE_WIRE) {
                // One less with every step, so it dies down by itself when the source is gone.
                final BlockPos other = wire(world, structure, cell, way, at);
                if (other != null) {
                    give(given, other, structure.toWorld(back), state.getValue(BlockRedstoneWire.POWER) - 1, 0, 0);
                }
                if (wire) {
                    continue;
                }
            }
            final int weak = Math.max(wire ? wireless : all, state.getWeakPower(world, cell, back)), strong = state.getStrongPower(world, cell, back);
            give(given, at, structure.toWorld(back), weak, strong, state.getBlock() == Blocks.REDSTONE_WIRE ? 0 : strong);
        }
    }

    private static void give(final Long2ObjectOpenHashMap<byte[]> given, final BlockPos at, final EnumFacing from, final int weak, final int strong, final int wireless) {
        if (weak <= 0 && strong <= 0) {
            return;
        }
        byte[] power = given.get(at.toLong());
        if (power == null) {
            power = new byte[18];
            given.put(at.toLong(), power);
        }
        final int side = from.getIndex();
        power[side] = (byte) Math.max(power[side], weak);
        power[side + 6] = (byte) Math.max(power[side + 6], strong);
        power[side + 12] = (byte) Math.max(power[side + 12], wireless);
    }

    /**
     * The wire of the world that the wire of a structure leads to, up or down a step as well, or null.
     *
     * @param at the place in the world next to the wire of the structure
     */
    static BlockPos wire(final World world, final FallingStructure structure, final BlockPos cell, final EnumFacing way, final BlockPos at) {
        final IBlockState there = Within.real(world, at);
        if (there.getBlock() == Blocks.REDSTONE_WIRE) {
            return at;
        }
        if (way.getAxis().isVertical() || structure.turn(new Vec3d(0, 1, 0)).y < UPRIGHT) {
            return null;
        }
        final int above = structure.cell(cell.up());
        if (there.isNormalCube() && above >= 0 && structure.states[above].isNormalCube()) {
            return null;
        }
        final BlockPos step = there.isNormalCube() ? at.up() : at.down();
        return Within.real(world, step).getBlock() == Blocks.REDSTONE_WIRE ? step : null;
    }

    /** The block of the world where this one of the structure lies. */
    private static BlockPos place(final FallingStructure structure, final BlockPos local) {
        return new BlockPos(structure.toWorld(Within.middle(local)));
    }

    /** A block learns that its surroundings changed, and passes it on if power goes through it. */
    private static void hear(final World world, final BlockPos pos) {
        final IBlockState state = world.getBlockState(pos);
        world.neighborChanged(pos, Blocks.REDSTONE_WIRE, pos);
        if (conducts(world, pos, state)) {
            world.notifyNeighborsOfStateChange(pos, Blocks.REDSTONE_WIRE, false); // doors only listen to what can give power
        }
    }

    /** The same for blocks of the world. */
    private static void tell(final World world, final LongSet places) {
        for (final long place : places.toLongArray()) {
            final BlockPos pos = BlockPos.fromLong(place);
            if (world.isBlockLoaded(pos)) {
                hear(world, pos);
            }
        }
    }
}
