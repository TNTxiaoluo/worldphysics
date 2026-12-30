package dev.worldphysics;

import com.google.common.collect.MapMaker;
import dev.worldphysics.joml.Matrix3d;
import dev.worldphysics.joml.Vector3d;
import net.minecraft.entity.Entity;
import net.minecraft.entity.MoverType;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Players, animals and items cannot walk through structures, stand on them and move along with them. */
final class Standing {
    /** Bodies may overlap by this much, so that standing still is not a collision with the floor. */
    private static final double SLACK = 0.005;
    private static final double GAP = 1.0E-4;
    /** Farthest push out of a structure in one tick. */
    private static final double MAX_PUSH = 0.5;
    private static final double MAX_CARRY = 4;
    /** By the entity itself, as two of them on different sides may have the same number. */
    private static final Map<Entity, Ride> RIDES = new MapMaker().weakKeys().makeMap();
    private static final ThreadLocal<Move> MOVE = ThreadLocal.withInitial(Move::new);

    private Standing() {
    }

    /** What an entity stands on: the place in the coordinates of the structure stays the same while it moves. */
    private static final class Ride {
        private final FallingStructure structure;
        private final Vec3d local;

        private Ride(final FallingStructure structure, final Vec3d local) {
            this.structure = structure;
            this.local = local;
        }
    }

    /** What the game is just working out for an entity. */
    static final class Move {
        /** Where it began, or null if structures do not matter. */
        private AxisAlignedBB start;
        double x, y, z;
    }

    /** A turned box: middle, half size and the directions of its edges. */
    private static final class Block {
        private final FallingStructure structure;
        private final Vector3d middle, half;
        private final Vector3d[] edges;

        private Block(final FallingStructure structure, final Vector3d middle, final Vector3d half, final Vector3d[] edges) {
            this.structure = structure;
            this.middle = middle;
            this.half = half;
            this.edges = edges;
        }
    }

    static Move move() {
        return MOVE.get();
    }

    /** An entity starts to move: what it stands on takes it along. */
    static void begin(final Entity entity, final MoverType type, final double x, final double y, final double z) {
        final Move move = MOVE.get();
        move.x = x;
        move.y = y;
        move.z = z;
        // Real players decide on their own computer where they go; the server follows what it is told.
        if (entity.noClip || type == MoverType.PLAYER || entity instanceof FallingStructure || Structures.in(entity.world).isEmpty()) {
            move.start = null;
            return;
        }
        move.start = entity.getEntityBoundingBox();
        final Ride ride = RIDES.get(entity);
        if (ride == null || type == MoverType.PISTON || ride.structure.isDead || ride.structure.world != entity.world || entity instanceof EntityPlayerMP) {
            return;
        }
        final Vec3d way = ride.structure.toWorld(ride.local).subtract(entity.getPositionVector());
        if (way.lengthSquared() <= MAX_CARRY * MAX_CARRY) {
            move.x += way.x;
            move.y += way.y;
            move.z += way.z;
        }
    }

    /** The game knows how far the entity gets in the world. With structures around it is worked out again. */
    static void end(final Entity entity, final Vec3d wanted, final double x, final double y, final double z) {
        final Move move = MOVE.get();
        final AxisAlignedBB start = move.start;
        move.start = null;
        final Vec3d way = start == null ? null : collide(entity, start, wanted);
        if (way == null) {
            move.x = x;
            move.y = y;
            move.z = z;
            return;
        }
        entity.setEntityBoundingBox(start.offset(way));
        move.x = way.x;
        move.y = way.y;
        move.z = way.z;
    }

    static boolean touches(final World world, final AxisAlignedBB box) {
        if (Structures.in(world).isEmpty()) {
            return false;
        }
        for (final Block block : near(world, box)) {
            if (time(box, block, 1, 1) != null) {
                return true;
            }
        }
        return false;
    }

    /** @return how far the entity really gets, or null if no structure is near */
    private static Vec3d collide(final Entity entity, final AxisAlignedBB start, final Vec3d wanted) {
        final double step = entity.stepHeight;
        final List<Block> blocks = near(entity.world, start.expand(wanted.x, wanted.y, wanted.z).grow(0.1 + MAX_PUSH).expand(0, step, 0));
        if (blocks.isEmpty()) {
            RIDES.remove(entity);
            return null;
        }
        final Vec3d out = escape(entity, start, blocks);
        final AxisAlignedBB from = start.offset(out);
        final FallingStructure[] floor = new FallingStructure[1];
        Vec3d way = walk(entity, from, wanted, blocks, floor);
        final boolean stopped = way.x != wanted.x || way.z != wanted.z;
        if (step > 0 && stopped && (entity.onGround || wanted.y < 0 && way.y != wanted.y)) {
            // Up, forward and down again, as on stairs.
            final double up = along(entity, from, 1, step, blocks, null);
            final AxisAlignedBB raised = from.offset(0, up, 0);
            final Vec3d forward = walk(entity, raised, new Vec3d(wanted.x, 0, wanted.z), blocks, null);
            if (forward.x * forward.x + forward.z * forward.z > way.x * way.x + way.z * way.z + 1.0E-9) {
                final FallingStructure[] landed = new FallingStructure[1];
                final double down = along(entity, raised.offset(forward), 1, -up + Math.min(0, wanted.y), blocks, landed);
                way = new Vec3d(forward.x, up + down, forward.z);
                floor[0] = landed[0];
            }
        }
        way = way.add(out);
        if (floor[0] == null) {
            RIDES.remove(entity);
        } else {
            RIDES.put(entity, new Ride(floor[0], floor[0].toLocal(entity.getPositionVector().add(way))));
        }
        return way;
    }

    /** One direction after the other, like the game itself does it: first up or down, then the longer way. */
    private static Vec3d walk(final Entity entity, final AxisAlignedBB box, final Vec3d wanted, final List<Block> blocks, final FallingStructure[] floor) {
        final double y = along(entity, box, 1, wanted.y, blocks, floor);
        AxisAlignedBB at = box.offset(0, y, 0);
        final boolean zFirst = Math.abs(wanted.x) < Math.abs(wanted.z);
        double x = 0;
        if (!zFirst) {
            x = along(entity, at, 0, wanted.x, blocks, null);
            at = at.offset(x, 0, 0);
        }
        final double z = along(entity, at, 2, wanted.z, blocks, null);
        if (zFirst) {
            x = along(entity, at.offset(0, 0, z), 0, wanted.x, blocks, null);
        }
        return new Vec3d(x, y, z);
    }

    private static double along(final Entity entity, final AxisAlignedBB box, final int axis, final double wanted, final List<Block> blocks, final FallingStructure[] floor) {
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

    private static double terrain(final Entity entity, final AxisAlignedBB box, final int axis, final double wanted) {
        double way = wanted;
        for (final AxisAlignedBB other : entity.world.getCollisionBoxes(entity, box.expand(axis == 0 ? wanted : 0, axis == 1 ? wanted : 0, axis == 2 ? wanted : 0))) {
            way = axis == 0 ? other.calculateXOffset(box, way) : axis == 1 ? other.calculateYOffset(box, way) : other.calculateZOffset(box, way);
        }
        return way;
    }

    /** The way out of structures that moved into the entity. */
    private static Vec3d escape(final Entity entity, final AxisAlignedBB start, final List<Block> blocks) {
        AxisAlignedBB box = start;
        for (int i = 0; i < 4; i++) {
            double best = 0;
            int bestAxis = -1;
            for (final Block block : blocks) {
                if (!overlaps(box, block)) {
                    continue;
                }
                final double up = time(box, block, 1, 1)[1] + GAP;
                if (up <= Math.max(MAX_PUSH, entity.stepHeight) && block.middle.y < (box.minY + box.maxY) / 2) {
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
            box = box.offset(bestAxis == 0 ? way : 0, bestAxis == 1 ? way : 0, bestAxis == 2 ? way : 0);
            if (way != best) {
                break; // squeezed between the structure and a wall
            }
        }
        return new Vec3d(Masses.clamp(box.minX - start.minX, -MAX_PUSH, MAX_PUSH), box.minY - start.minY, Masses.clamp(box.minZ - start.minZ, -MAX_PUSH, MAX_PUSH));
    }

    private static boolean overlaps(final AxisAlignedBB box, final Block block) {
        final double[] time = time(box, block, 1, 1);
        return time != null && time[0] <= 0 && time[1] > 0;
    }

    /**
     * Separating axes of two boxes while one of them moves.
     *
     * @return when they begin and stop to overlap if the entity moves one block per unit of time, or null for never
     */
    private static double[] time(final AxisAlignedBB box, final Block block, final int axis, final int sign) {
        final double hx = (box.maxX - box.minX) / 2, hy = (box.maxY - box.minY) / 2, hz = (box.maxZ - box.minZ) / 2;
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

    private static List<Block> near(final World world, final AxisAlignedBB box) {
        final List<Block> found = new ArrayList<>();
        for (final FallingStructure s : Structures.in(world)) {
            if (!s.getEntityBoundingBox().intersects(box)) {
                continue;
            }
            final Matrix3d turn = new Matrix3d().set(s.now);
            final Vector3d[] edges = {turn.getColumn(0, new Vector3d()), turn.getColumn(1, new Vector3d()), turn.getColumn(2, new Vector3d())};
            final Vec3d local = s.toLocal(new Vec3d((box.minX + box.maxX) / 2, (box.minY + box.maxY) / 2, (box.minZ + box.maxZ) / 2));
            final double hx = (box.maxX - box.minX) / 2, hy = (box.maxY - box.minY) / 2, hz = (box.maxZ - box.minZ) / 2;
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
                        for (final AxisAlignedBB part : s.boxes(cell)) {
                            final Vec3d middle = s.toWorld(new Vec3d((part.minX + part.maxX) / 2 + x, (part.minY + part.maxY) / 2 + y, (part.minZ + part.maxZ) / 2 + z));
                            found.add(new Block(s, new Vector3d(middle.x, middle.y, middle.z),
                                    new Vector3d((part.maxX - part.minX) / 2, (part.maxY - part.minY) / 2, (part.maxZ - part.minZ) / 2), edges));
                        }
                    }
                }
            }
        }
        return found;
    }
}
