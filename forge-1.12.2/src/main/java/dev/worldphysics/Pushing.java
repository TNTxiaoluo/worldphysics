package dev.worldphysics;

import dev.worldphysics.joml.Vector3d;
import net.minecraft.block.BlockDirectional;
import net.minecraft.block.BlockPistonMoving;
import net.minecraft.block.state.BlockPistonStructureHelper;
import net.minecraft.block.state.IBlockState;
import net.minecraft.init.Blocks;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;
import net.minecraft.world.WorldServer;
import net.minecraftforge.fml.common.network.NetworkRegistry;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** A piston in a structure meets something outside of it. Either that makes way, or the structure pushes itself away from it. */
final class Pushing {
    /** Blocks a piston can move, as in the world. */
    private static final int MOST = 12;
    /** The mass it can move, about as much as a hundred blocks of stone, and the number of structures. */
    private static final double MIGHT = 200;
    private static final int CROWD = 8;
    /** Terrain only moves along the axes of the world, so the piston must point along one of them, more or less. */
    private static final double STRAIGHT = 0.9;

    private final FallingStructure own;
    private final WorldServer world;
    /** Where the piston points in the world, and the points that arrive at a new place. */
    private final Vec3d way;
    private final List<Vec3d> front;
    /** Blocks of the structure that move along with the piston. */
    private final Collection<BlockPos> moving;

    Pushing(final FallingStructure own, final Vec3d way, final List<Vec3d> front, final Collection<BlockPos> moving) {
        this.own = own;
        this.world = (WorldServer) own.world;
        this.way = way;
        this.front = front;
        this.moving = moving;
    }

    /** @return whether there is room now */
    boolean makeRoom() {
        final Set<BlockPos> terrain = new LinkedHashSet<>();
        final Set<FallingStructure> others = new LinkedHashSet<>();
        for (final Vec3d at : this.front) {
            final BlockPos pos = new BlockPos(at);
            if (this.world.isOutsideBuildHeight(pos)) {
                return false;
            }
            if (solid(this.world, at)) {
                terrain.add(pos);
            }
            for (final FallingStructure other : Structures.in(this.world)) {
                if (other != this.own && holds(other, at)) {
                    others.add(other);
                }
            }
        }
        if (terrain.isEmpty() && others.isEmpty()) {
            return true;
        }
        double weight = 0;
        for (final FallingStructure other : others) {
            weight += other.body.mass;
        }
        // The lighter one goes. What cannot go stays, and the other one has to.
        return this.own.body.mass < weight ? this.recoil() || this.push(terrain, others) : this.push(terrain, others) || this.recoil();
    }

    private boolean push(final Set<BlockPos> terrain, final Set<FallingStructure> others) {
        final Map<BlockPos, IBlockState> blocks = new LinkedHashMap<>();
        final Set<BlockPos> broken = new LinkedHashSet<>();
        final EnumFacing to = EnumFacing.getFacingFromVector((float) this.way.x, (float) this.way.y, (float) this.way.z);
        if (!terrain.isEmpty()) {
            if (this.way.dotProduct(new Vec3d(to.getDirectionVec())) < STRAIGHT) {
                return false;
            }
            for (final BlockPos pos : terrain) {
                if (blocks.containsKey(pos) || broken.contains(pos)) {
                    continue;
                }
                final BlockPistonStructureHelper found = new BlockPistonStructureHelper(this.world, pos.offset(to.getOpposite()), to, true);
                if (!found.canMove()) {
                    return false;
                }
                found.getBlocksToMove().forEach(p -> blocks.put(p.toImmutable(), this.world.getBlockState(p).getActualState(this.world, p)));
                found.getBlocksToDestroy().forEach(p -> broken.add(p.toImmutable()));
            }
            if (blocks.size() > MOST) {
                return false;
            }
        }
        if (!others.isEmpty()) {
            final double far = this.distance(others);
            final Vec3d shift = this.way.scale(far);
            final List<FallingStructure> all = far < 0 ? null : this.along(others, shift);
            if (all == null) {
                return false;
            }
            all.forEach(s -> shift(s, shift));
        }
        if (!terrain.isEmpty()) {
            this.move(blocks, broken, to);
        }
        return true;
    }

    /** The shortest way after which nothing is in the way of the piston any more, or -1. */
    private double distance(final Set<FallingStructure> others) {
        for (double far = 0.25; far <= 1; far += 0.25) {
            final Vec3d back = this.way.scale(-far);
            boolean free = true;
            for (final Vec3d at : this.front) {
                for (final FallingStructure other : others) {
                    free &= !holds(other, at.add(back));
                }
            }
            if (free) {
                return far;
            }
        }
        return -1;
    }

    /** These structures and all that stand in their way, or null if they cannot be moved that far. */
    private List<FallingStructure> along(final Set<FallingStructure> first, final Vec3d shift) {
        final List<FallingStructure> all = new ArrayList<>(first);
        double weight = 0;
        for (int i = 0; i < all.size(); i++) {
            final FallingStructure one = all.get(i);
            weight += one.body.mass;
            if (weight > MIGHT || all.size() > CROWD) {
                return null;
            }
            for (int cell = 0; cell < one.states.length; cell++) {
                for (final Vec3d at : Within.points(one, one.block(cell), one.boxes(cell))) {
                    final Vec3d then = at.add(shift);
                    if (solid(this.world, then) && !solid(this.world, at)) {
                        return null;
                    }
                    for (final FallingStructure other : Structures.in(this.world)) {
                        if (!all.contains(other) && holds(other, then) && !holds(other, at)) {
                            if (other == this.own) {
                                return null;
                            }
                            all.add(other);
                        }
                    }
                }
            }
        }
        return all;
    }

    /** The structure pushes itself away from whatever does not move. */
    private boolean recoil() {
        if (this.own.body.mass > MIGHT) {
            return false;
        }
        for (double far = 0.25; far <= 1; far += 0.25) {
            final Vec3d back = this.way.scale(-far);
            boolean free = true;
            for (final Vec3d at : this.front) {
                free = free && !this.taken(at.add(back));
            }
            if (!free) {
                continue;
            }
            for (int cell = 0; cell < this.own.states.length; cell++) {
                if (!this.moving.contains(this.own.block(cell))) {
                    for (final Vec3d at : Within.points(this.own, this.own.block(cell), this.own.boxes(cell))) {
                        if (this.taken(at.add(back)) && !this.taken(at)) {
                            return false; // farther back there is no more room
                        }
                    }
                }
            }
            shift(this.own, back);
            return true;
        }
        return false;
    }

    private boolean taken(final Vec3d at) {
        if (solid(this.world, at)) {
            return true;
        }
        for (final FallingStructure other : Structures.in(this.world)) {
            if (other != this.own && holds(other, at)) {
                return true;
            }
        }
        return false;
    }

    /** Moves blocks of the world just as a piston there does it. */
    private void move(final Map<BlockPos, IBlockState> blocks, final Set<BlockPos> broken, final EnumFacing to) {
        final Map<BlockPos, IBlockState> before = new LinkedHashMap<>();
        for (final BlockPos pos : broken) {
            final IBlockState state = this.world.getBlockState(pos);
            before.put(pos, state);
            state.getBlock().dropBlockAsItem(this.world, pos, state, 0);
            this.world.setBlockState(pos, Blocks.AIR.getDefaultState(), 2 | 16);
        }
        final List<BlockPos> order = new ArrayList<>(blocks.keySet());
        order.sort((a, b) -> Integer.compare(along(b, to), along(a, to))); // the farthest one first
        Structures.pass(this.world, order, to);
        for (final BlockPos pos : order) {
            before.put(pos, this.world.getBlockState(pos));
            this.world.setBlockState(pos, Blocks.AIR.getDefaultState(), 2);
            final BlockPos next = pos.offset(to);
            slide(this.world, next, blocks.get(pos), to);
        }
        before.forEach((pos, state) -> this.world.notifyNeighborsOfStateChange(pos, state.getBlock(), true));
        for (final BlockPos pos : order) {
            // Clients do not hear of it by themselves, as they work it out for pistons of the world.
            Net.CHANNEL.sendToAllAround(new Net.Moved(pos, blocks.get(pos), to), new NetworkRegistry.TargetPoint(this.world.provider.getDimension(), pos.getX(), pos.getY(), pos.getZ(), 64));
        }
    }

    /** Both sides: this block arrives there in two ticks. */
    static void slide(final World world, final BlockPos pos, final IBlockState state, final EnumFacing to) {
        world.setBlockState(pos, Blocks.PISTON_EXTENSION.getDefaultState().withProperty(BlockDirectional.FACING, to), 4);
        world.setTileEntity(pos, BlockPistonMoving.createTilePiston(state, to, true, false));
    }

    private static int along(final BlockPos pos, final EnumFacing to) {
        return pos.getX() * to.getXOffset() + pos.getY() * to.getYOffset() + pos.getZ() * to.getZOffset();
    }

    private static void shift(final FallingStructure structure, final Vec3d way) {
        structure.body.position.add(new Vector3d(way.x, way.y, way.z));
        structure.body.wake();
        structure.setPosition(structure.body.position.x, structure.body.position.y, structure.body.position.z);
        for (final FallingStructure other : Structures.in(structure.world)) {
            if (other.position().distanceTo(structure.position()) < other.reach() + structure.reach() + 1) {
                other.body.wake();
            }
        }
    }

    static boolean solid(final World world, final Vec3d at) {
        final BlockPos pos = new BlockPos(at);
        final IBlockState state = world.getBlockState(pos);
        return !Kind.of(state).air && Shapes.contains(Shapes.of(world, pos, state), at.x - pos.getX(), at.y - pos.getY(), at.z - pos.getZ());
    }

    static boolean holds(final FallingStructure structure, final Vec3d at) {
        if (structure.position().distanceTo(at) >= structure.reach()) {
            return false;
        }
        final Vec3d local = structure.toLocal(at);
        final BlockPos block = new BlockPos(local);
        final int cell = structure.cell(block);
        return cell >= 0 && Shapes.contains(structure.boxes(cell), local.x - block.getX(), local.y - block.getY(), local.z - block.getZ());
    }
}