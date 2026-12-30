package dev.worldphysics;

import net.fabricmc.fabric.api.networking.v1.PlayerLookup;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.piston.MovingPistonBlock;
import net.minecraft.world.level.block.piston.PistonStructureResolver;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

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
    private static final int QUIETLY = Block.UPDATE_KNOWN_SHAPE | Block.UPDATE_MOVE_BY_PISTON
            //#if >=1.21.5
            | Block.UPDATE_SKIP_BLOCK_ENTITY_SIDEEFFECTS
            //#endif
            ;

    private final FallingStructure own;
    private final ServerLevel level;
    /** Where the piston points in the world, and the points that arrive at a new place. */
    private final Vec3 way;
    private final List<Vec3> front;
    /** Blocks of the structure that move along with the piston. */
    private final Collection<BlockPos> moving;

    Pushing(final FallingStructure own, final Vec3 way, final List<Vec3> front, final Collection<BlockPos> moving) {
        this.own = own;
        this.level = (ServerLevel) own.level();
        this.way = way;
        this.front = front;
        this.moving = moving;
    }

    /** @return whether there is room now */
    boolean makeRoom() {
        final Set<BlockPos> terrain = new LinkedHashSet<>();
        final Set<FallingStructure> others = new LinkedHashSet<>();
        for (final Vec3 at : this.front) {
            final BlockPos pos = BlockPos.containing(at);
            if (!this.level.isInWorldBounds(pos)) {
                return false;
            }
            if (solid(this.level, at)) {
                terrain.add(pos);
            }
            for (final FallingStructure other : Structures.in(this.level)) {
                if (other != this.own && holds(other, at)) {
                    others.add(other);
                }
            }
        }
        if (terrain.isEmpty() && others.isEmpty()) {
            return true;
        }
        final double weight = others.stream().mapToDouble(other -> other.body.mass).sum();
        // The lighter one goes. What cannot go stays, and the other one has to.
        return this.own.body.mass < weight ? this.recoil() || this.push(terrain, others) : this.push(terrain, others) || this.recoil();
    }

    private boolean push(final Set<BlockPos> terrain, final Set<FallingStructure> others) {
        final Map<BlockPos, BlockState> blocks = new LinkedHashMap<>();
        final Set<BlockPos> broken = new LinkedHashSet<>();
        final Direction to = Direction.getApproximateNearest(this.way.x, this.way.y, this.way.z);
        if (!terrain.isEmpty()) {
            if (this.way.dot(new Vec3(to.getStepX(), to.getStepY(), to.getStepZ())) < STRAIGHT) {
                return false;
            }
            for (final BlockPos pos : terrain) {
                if (blocks.containsKey(pos) || broken.contains(pos)) {
                    continue;
                }
                final PistonStructureResolver found = new PistonStructureResolver(this.level, pos.relative(to.getOpposite()), to, true);
                if (!found.resolve()) {
                    return false;
                }
                found.getToPush().forEach(p -> blocks.put(p.immutable(), this.level.getBlockState(p)));
                found.getToDestroy().forEach(p -> broken.add(p.immutable()));
            }
            if (blocks.size() > MOST) {
                return false;
            }
        }
        if (!others.isEmpty()) {
            final double far = this.distance(others);
            final Vec3 shift = this.way.scale(far);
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
            final Vec3 back = this.way.scale(-far);
            if (this.front.stream().noneMatch(at -> others.stream().anyMatch(other -> holds(other, at.add(back))))) {
                return far;
            }
        }
        return -1;
    }

    /** These structures and all that stand in their way, or null if they cannot be moved that far. */
    private @Nullable List<FallingStructure> along(final Set<FallingStructure> first, final Vec3 shift) {
        final List<FallingStructure> all = new ArrayList<>(first);
        double weight = 0;
        for (int i = 0; i < all.size(); i++) {
            final FallingStructure one = all.get(i);
            weight += one.body.mass;
            if (weight > MIGHT || all.size() > CROWD) {
                return null;
            }
            for (int cell = 0; cell < one.states.length; cell++) {
                for (final Vec3 at : Within.points(one, one.block(cell), Standing.boxes(one.states[cell]))) {
                    final Vec3 then = at.add(shift);
                    if (solid(this.level, then) && !solid(this.level, at)) {
                        return null;
                    }
                    for (final FallingStructure other : Structures.in(this.level)) {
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
            final Vec3 back = this.way.scale(-far);
            if (this.front.stream().anyMatch(at -> this.taken(at.add(back)))) {
                continue;
            }
            for (int cell = 0; cell < this.own.states.length; cell++) {
                if (!this.moving.contains(this.own.block(cell))) {
                    for (final Vec3 at : Within.points(this.own, this.own.block(cell), Standing.boxes(this.own.states[cell]))) {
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

    private boolean taken(final Vec3 at) {
        return taken(this.level, this.own, at);
    }

    /** Whether something outside of this structure is there. */
    static boolean taken(final Level level, final FallingStructure own, final Vec3 at) {
        if (solid(level, at)) {
            return true;
        }
        for (final FallingStructure other : Structures.in(level)) {
            if (other != own && holds(other, at)) {
                return true;
            }
        }
        return false;
    }

    /** Moves blocks of the world just as a piston there does it. */
    private void move(final Map<BlockPos, BlockState> blocks, final Set<BlockPos> broken, final Direction to) {
        final BlockState air = Blocks.AIR.defaultBlockState();
        final Map<BlockPos, BlockState> before = new LinkedHashMap<>();
        for (final BlockPos pos : broken) {
            final BlockState state = this.level.getBlockState(pos);
            before.put(pos, state);
            Block.dropResources(state, this.level, pos, state.hasBlockEntity() ? this.level.getBlockEntity(pos) : null);
            this.level.setBlock(pos, air, Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
        }
        final List<BlockPos> order = new ArrayList<>(blocks.keySet());
        order.sort((a, b) -> Integer.compare(along(b, to), along(a, to))); // the farthest one first
        Structures.pass(this.level, order, to);
        for (final BlockPos pos : order) {
            before.put(pos, blocks.get(pos));
            this.level.setBlock(pos, air, Block.UPDATE_CLIENTS | QUIETLY);
            slide(this.level, pos.relative(to), blocks.get(pos), to);
        }
        before.forEach((pos, state) -> {
            if (this.level.getBlockState(pos).isAir()) {
                state.updateIndirectNeighbourShapes(this.level, pos, Block.UPDATE_CLIENTS);
                air.updateNeighbourShapes(this.level, pos, Block.UPDATE_CLIENTS);
                air.updateIndirectNeighbourShapes(this.level, pos, Block.UPDATE_CLIENTS);
            }
        });
        before.forEach((pos, state) -> this.level.updateNeighborsAt(pos, state.getBlock()));
        for (final BlockPos pos : order) {
            // Clients do not hear of it by themselves, as they work it out for pistons of the world.
            for (final ServerPlayer player : PlayerLookup.tracking(this.level, pos)) {
                ServerPlayNetworking.send(player, new Sliding.Moved(pos, blocks.get(pos), to));
            }
        }
    }

    /** Both sides: this block arrives there in two ticks. */
    static void slide(final Level level, final BlockPos pos, final BlockState state, final Direction to) {
        final BlockState moving = Blocks.MOVING_PISTON.defaultBlockState().setValue(MovingPistonBlock.FACING, to);
        level.setBlock(pos, moving, Block.UPDATE_INVISIBLE | QUIETLY);
        level.setBlockEntity(MovingPistonBlock.newMovingBlockEntity(pos, moving, state, to, true, false));
    }

    private static int along(final BlockPos pos, final Direction to) {
        return pos.getX() * to.getStepX() + pos.getY() * to.getStepY() + pos.getZ() * to.getStepZ();
    }

    private static void shift(final FallingStructure structure, final Vec3 way) {
        structure.body.position.add(way.x, way.y, way.z);
        structure.body.wake();
        structure.setPos(structure.body.position.x, structure.body.position.y, structure.body.position.z);
        for (final FallingStructure other : Structures.in(structure.level())) {
            if (other.distanceTo(structure) < other.reach() + structure.reach() + 1) {
                other.body.wake();
            }
        }
    }

    static boolean solid(final Level level, final Vec3 at) {
        final BlockPos pos = BlockPos.containing(at);
        return contains(Standing.boxes(level.getBlockState(pos)), at, pos);
    }

    static boolean holds(final FallingStructure structure, final Vec3 at) {
        if (structure.position().distanceTo(at) >= structure.reach()) {
            return false;
        }
        final Vec3 local = structure.toLocal(at);
        final BlockPos block = BlockPos.containing(local);
        final int cell = structure.cell(block.getX(), block.getY(), block.getZ());
        return cell >= 0 && contains(Standing.boxes(structure.states[cell]), local, block);
    }

    private static boolean contains(final List<AABB> boxes, final Vec3 at, final BlockPos pos) {
        for (final AABB box : boxes) {
            if (box.contains(at.x - pos.getX(), at.y - pos.getY(), at.z - pos.getZ())) {
                return true;
            }
        }
        return false;
    }
}