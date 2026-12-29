package dev.worldphysics;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix3d;
import org.joml.Vector3d;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Players, animals and items cannot walk through structures, stand on them and move along with them. */
public final class Standing {
    /** Bodies may overlap by this much, so that standing still is not a collision with the floor. */
    private static final double SLACK = 0.005;
    private static final double GAP = 1.0E-4;
    /** Farthest push out of a structure in one tick. */
    private static final double MAX_PUSH = 0.5;
    private static final double MAX_CARRY = 4;
    private static final Map<BlockState, List<AABB>> SHAPES = new ConcurrentHashMap<>();

    private Standing() {
    }

    /** What an entity stands on: the place in the coordinates of the structure stays the same while it moves. */
    public record Ride(FallingStructure structure, Vec3 local) {
    }

    /** Remembered by every entity, see EntityMixin. */
    public interface Rider {
        @Nullable Ride worldphysics$ride();

        void worldphysics$ride(@Nullable Ride ride);
    }

    /** A turned box: middle, half size and the directions of its edges. */
    private record Block(FallingStructure structure, Vector3d middle, Vector3d half, Vector3d[] edges) {
    }

    static List<AABB> boxes(final BlockState state) {
        return SHAPES.computeIfAbsent(state, s -> List.copyOf(s.getCollisionShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO).toAabbs()));
    }

    private static boolean ignores(final Entity entity) {
        return entity instanceof FallingStructure || Structures.in(entity.level()).isEmpty();
    }

    /** How far the structure under an entity has moved since the entity moved last. */
    public static Vec3 carried(final Entity entity) {
        final Ride ride = ((Rider) entity).worldphysics$ride();
        if (ride == null || ride.structure.isRemoved() || ride.structure.level() != entity.level() || entity instanceof ServerPlayer) {
            return Vec3.ZERO;
        }
        final Vec3 way = ride.structure.toWorld(ride.local).subtract(entity.position());
        return way.lengthSqr() > MAX_CARRY * MAX_CARRY ? Vec3.ZERO : way;
    }

    public static boolean touches(final Level level, final AABB box) {
        for (final Block block : near(level, box)) {
            if (time(box, block, 1, 1) != null) {
                return true;
            }
        }
        return false;
    }

    /** @return how far the entity really gets, or null if no structure is near */
    public static @Nullable Vec3 collide(final Entity entity, final Vec3 wanted) {
        if (ignores(entity)) {
            return null;
        }
        final double step = entity.maxUpStep();
        final AABB start = entity.getBoundingBox();
        final List<Block> blocks = near(entity.level(), start.expandTowards(wanted).inflate(0.1 + MAX_PUSH).expandTowards(0, step, 0));
        final Rider rider = (Rider) entity;
        if (blocks.isEmpty()) {
            rider.worldphysics$ride(null);
            return null;
        }
        final Vec3 out = escape(entity, start, blocks);
        final AABB from = start.move(out);
        final FallingStructure[] floor = new FallingStructure[1];
        Vec3 way = walk(entity, from, wanted, blocks, floor);
        final boolean stopped = way.x != wanted.x || way.z != wanted.z;
        if (step > 0 && stopped && (entity.onGround() || wanted.y < 0 && way.y != wanted.y)) {
            // Up, forward and down again, as on stairs.
            final double up = along(entity, from, 1, step, blocks, null);
            final AABB raised = from.move(0, up, 0);
            final Vec3 forward = walk(entity, raised, new Vec3(wanted.x, 0, wanted.z), blocks, null);
            if (forward.horizontalDistanceSqr() > way.horizontalDistanceSqr() + 1.0E-9) {
                final FallingStructure[] landed = new FallingStructure[1];
                final double down = along(entity, raised.move(forward), 1, -up + Math.min(0, wanted.y), blocks, landed);
                way = new Vec3(forward.x, up + down, forward.z);
                floor[0] = landed[0];
            }
        }
        way = way.add(out);
        rider.worldphysics$ride(floor[0] == null ? null : new Ride(floor[0], floor[0].toLocal(entity.position().add(way))));
        return way;
    }

    /** One direction after the other, like the game itself does it: first up or down, then the longer way. */
    private static Vec3 walk(final Entity entity, final AABB box, final Vec3 wanted, final List<Block> blocks, final FallingStructure @Nullable [] floor) {
        final double y = along(entity, box, 1, wanted.y, blocks, floor);
        AABB at = box.move(0, y, 0);
        final boolean zFirst = Math.abs(wanted.x) < Math.abs(wanted.z);
        double x = 0;
        if (!zFirst) {
            x = along(entity, at, 0, wanted.x, blocks, null);
            at = at.move(x, 0, 0);
        }
        final double z = along(entity, at, 2, wanted.z, blocks, null);
        if (zFirst) {
            x = along(entity, at.move(0, 0, z), 0, wanted.x, blocks, null);
        }
        return new Vec3(x, y, z);
    }

    private static double along(final Entity entity, final AABB box, final int axis, final double wanted, final List<Block> blocks, final FallingStructure @Nullable [] floor) {
        if (wanted == 0) {
            return 0;
        }
        double way = terrain(entity, box, axis, wanted);
        final int sign = way < 0 ? -1 : 1;
        for (final Block block : blocks) {
            final double[] time = time(box, block, axis, sign);
            if (time != null && time[0] > 0 && time[0] - GAP < Math.abs(way)) {
                way = sign * Math.max(0, time[0] - GAP);
                if (floor != null && wanted < 0) {
                    floor[0] = block.structure;
                }
            }
        }
        return way;
    }

    private static double terrain(final Entity entity, final AABB box, final int axis, final double wanted) {
        final Vec3 way = Entity.collideBoundingBox(entity, new Vec3(axis == 0 ? wanted : 0, axis == 1 ? wanted : 0, axis == 2 ? wanted : 0), box, entity.level(), List.of());
        return axis == 0 ? way.x : axis == 1 ? way.y : way.z;
    }

    /** The way out of structures that moved into the entity. */
    private static Vec3 escape(final Entity entity, final AABB start, final List<Block> blocks) {
        AABB box = start;
        for (int i = 0; i < 4; i++) {
            double best = 0;
            int bestAxis = -1;
            for (final Block block : blocks) {
                if (!overlaps(box, block)) {
                    continue;
                }
                final double up = time(box, block, 1, 1)[1] + GAP;
                if (up <= Math.max(MAX_PUSH, entity.maxUpStep()) && block.middle.y < box.getCenter().y) {
                    best = up;
                    bestAxis = 1;
                    break;
                }
                double least = Double.MAX_VALUE;
                for (int side = 0; side < 4; side++) {
                    final int axis = side < 2 ? 0 : 2, sign = (side & 1) == 0 ? 1 : -1;
                    final double way = time(box, block, axis, sign)[1] + GAP;
                    if (way < least) {
                        least = way;
                        best = sign * Math.min(way, MAX_PUSH);
                        bestAxis = axis;
                    }
                }
                break;
            }
            if (bestAxis < 0) {
                break;
            }
            final double way = terrain(entity, box, bestAxis, best);
            box = box.move(bestAxis == 0 ? way : 0, bestAxis == 1 ? way : 0, bestAxis == 2 ? way : 0);
            if (way != best) {
                break; // squeezed between the structure and a wall
            }
        }
        final Vec3 out = new Vec3(box.minX - start.minX, box.minY - start.minY, box.minZ - start.minZ);
        return new Vec3(Math.clamp(out.x, -MAX_PUSH, MAX_PUSH), out.y, Math.clamp(out.z, -MAX_PUSH, MAX_PUSH));
    }

    private static boolean overlaps(final AABB box, final Block block) {
        final double[] time = time(box, block, 1, 1);
        return time != null && time[0] <= 0 && time[1] > 0;
    }

    /**
     * Separating axes of two boxes while one of them moves.
     *
     * @return when they begin and stop to overlap if the entity moves one block per unit of time, or null for never
     */
    private static double @Nullable [] time(final AABB box, final Block block, final int axis, final int sign) {
        final double hx = box.getXsize() / 2, hy = box.getYsize() / 2, hz = box.getZsize() / 2;
        final double dx = block.middle.x - box.minX - hx, dy = block.middle.y - box.minY - hy, dz = block.middle.z - box.minZ - hz;
        final double[] span = {Double.NEGATIVE_INFINITY, Double.POSITIVE_INFINITY};
        final Vector3d n = new Vector3d();
        for (int i = 0; i < 15; i++) {
            if (i < 3) {
                n.set(i == 0 ? 1 : 0, i == 1 ? 1 : 0, i == 2 ? 1 : 0);
            } else if (i < 6) {
                n.set(block.edges[i - 3]);
            } else {
                final Vector3d edge = block.edges[(i - 6) % 3];
                final int own = (i - 6) / 3;
                n.set(own == 0 ? 0 : own == 1 ? edge.z : -edge.y, own == 0 ? -edge.z : own == 1 ? 0 : edge.x, own == 0 ? edge.y : own == 1 ? -edge.x : 0);
                final double length = n.length();
                if (length < 1.0E-3) {
                    continue;
                }
                n.div(length);
            }
            final double reach = hx * Math.abs(n.x) + hy * Math.abs(n.y) + hz * Math.abs(n.z)
                    + block.half.x * Math.abs(n.dot(block.edges[0])) + block.half.y * Math.abs(n.dot(block.edges[1])) + block.half.z * Math.abs(n.dot(block.edges[2])) - SLACK;
            final double distance = n.x * dx + n.y * dy + n.z * dz;
            final double speed = sign * n.get(axis);
            if (Math.abs(speed) < 1.0E-7) {
                if (Math.abs(distance) >= reach) {
                    return null;
                }
                continue;
            }
            final double a = (distance - reach) / speed, b = (distance + reach) / speed;
            span[0] = Math.max(span[0], Math.min(a, b));
            span[1] = Math.min(span[1], Math.max(a, b));
            if (span[0] >= span[1]) {
                return null;
            }
        }
        return span;
    }

    private static List<Block> near(final Level level, final AABB box) {
        final List<Block> found = new ArrayList<>();
        for (final FallingStructure s : Structures.in(level)) {
            if (!s.getBoundingBox().intersects(box)) {
                continue;
            }
            final Matrix3d turn = new Matrix3d().set(s.now);
            final Vector3d[] edges = {turn.getColumn(0, new Vector3d()), turn.getColumn(1, new Vector3d()), turn.getColumn(2, new Vector3d())};
            final Vec3 local = s.toLocal(box.getCenter());
            final double hx = box.getXsize() / 2, hy = box.getYsize() / 2, hz = box.getZsize() / 2;
            final double[] reach = new double[3];
            for (int i = 0; i < 3; i++) {
                reach[i] = hx * Math.abs(edges[i].x) + hy * Math.abs(edges[i].y) + hz * Math.abs(edges[i].z);
            }
            for (int x = (int) Math.floor(local.x - reach[0]); x <= local.x + reach[0]; x++) {
                for (int y = (int) Math.floor(local.y - reach[1]) - 1; y <= local.y + reach[1]; y++) {
                    for (int z = (int) Math.floor(local.z - reach[2]); z <= local.z + reach[2]; z++) {
                        final int cell = s.cell(x, y, z);
                        if (cell < 0) {
                            continue;
                        }
                        for (final AABB part : boxes(s.states[cell])) {
                            final Vec3 middle = s.toWorld(part.getCenter().add(x, y, z));
                            found.add(new Block(s, new Vector3d(middle.x, middle.y, middle.z),
                                    new Vector3d(part.getXsize() / 2, part.getYsize() / 2, part.getZsize() / 2), edges));
                        }
                    }
                }
            }
        }
        return found;
    }
}
