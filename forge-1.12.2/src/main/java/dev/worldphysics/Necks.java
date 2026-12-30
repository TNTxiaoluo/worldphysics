package dev.worldphysics;

import net.minecraft.util.math.BlockPos;
import net.minecraft.world.WorldServer;
import net.minecraft.block.state.IBlockState;
import dev.worldphysics.joml.Vector3d;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Looks for the thinnest place of a building. What stands above it must not crush what is left there, and its middle has to
 * be above it, or the rest has to hold on tightly enough. Stress looks after everything that sticks out sideways.
 */
final class Necks {
    /** Mass that one block carries, for each unit of strength. One block of stone carries 75 others. Whole city buildings need up to 3. */
    private static final double CRUSH = 6;
    /** Loose ground carries more than it holds together. */
    private static final double LEAST = 10;

    private final WorldServer world;
    private final Stress.Collapse collapse;
    /** One for each height. */
    private final Map<Integer, SupportFinder> finders = new HashMap<>();

    Necks(final WorldServer world, final Stress.Collapse collapse) {
        this.world = world;
        this.collapse = collapse;
    }

    /** @return whether something fell */
    boolean check(final BlockPos changed) {
        for (int cut = changed.getY() - 1; cut <= changed.getY(); cut++) {
            final SupportFinder finder = this.finders.computeIfAbsent(cut, y -> SupportFinder.above(this.world, Config.maxBlocks, y));
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    final BlockPos start = new BlockPos(changed.getX() + dx, cut + 1, changed.getZ() + dz);
                    final List<BlockPos> above = finder.findFloating(start);
                    if (above == null) {
                        continue;
                    }
                    final Verdict verdict = this.look(finder, above, start, null, null);
                    if (verdict != null) {
                        verdict.fall.run();
                        this.finders.clear();
                        return true;
                    }
                    finder.holds(above);
                }
            }
        }
        return false;
    }

    /** A blow lasts about this long, compared with gravity: what it pushes with is as heavy as so much of its impulse. */
    private static final double BLOW = 0.6;
    /** So many layers are looked at below a blow, and every how many. */
    private static final int DOWN = 48, EVERY = 6;

    /**
     * Something ran into a building.
     *
     * @return whether it fell
     */
    boolean struck(final BlockPos at, final Vector3d impulse) {
        // It breaks where it is weakest.
        Verdict worst = null;
        for (int cut = at.getY() - 2; cut >= at.getY() - DOWN; cut -= EVERY) {
            final SupportFinder finder = SupportFinder.above(this.world, Config.maxBlocks, cut);
            for (final BlockPos near : BlockPos.getAllInBox(at.add(-2, -1, -2), at.add(2, 2, 2))) {
                final BlockPos start = near.toImmutable();
                final List<BlockPos> above = finder.findFloating(start);
                if (above != null) {
                    final Verdict verdict = this.look(finder, above, start, at, impulse);
                    if (verdict != null && (worst == null || verdict.ratio > worst.ratio)) {
                        worst = verdict;
                    }
                    finder.holds(above);
                }
            }
            if (finder.tooLarge()) {
                break;
            }
        }
        if (worst != null) {
            worst.fall.run();
        }
        return worst != null;
    }

    /** How much too much it is, and what happens then. */
    private static final class Verdict {
        final double ratio;
        final Runnable fall;

        Verdict(final double ratio, final Runnable fall) {
            this.ratio = ratio;
            this.fall = fall;
        }
    }

    private double strength(final BlockPos pos) {
        return Stress.strength(this.world, pos, this.world.getBlockState(pos));
    }

    private Verdict look(final SupportFinder finder, final List<BlockPos> above, final BlockPos start, final BlockPos at, final Vector3d blow) {
        final List<BlockPos> feet = new ArrayList<>(finder.feet());
        if (feet.isEmpty()) {
            return null; // it floats, or hangs on something else
        }
        double mass = 0, x = 0, z = 0;
        for (final BlockPos pos : above) {
            final IBlockState state = this.world.getBlockState(pos);
            if (finder.carries(state, pos)) {
                final double m = Masses.at(this.world, pos);
                mass += m;
                x += m * (pos.getX() + 0.5);
                z += m * (pos.getZ() + 0.5);
            }
        }
        x /= mass;
        z /= mass;
        double load = mass;
        if (at != null && blow != null) {
            // Pushing sideways high up is like moving the middle, pushing down like more weight.
            final double arm = BLOW * (at.getY() + 0.5 - feet.get(0).getY() - 1) / mass;
            x += arm * blow.x;
            z += arm * blow.z;
            load += BLOW * Math.max(0, -blow.y);
        }
        double carries = 0;
        final double[] strong = new double[feet.size()];
        for (int i = 0; i < strong.length; i++) {
            final BlockPos foot = feet.get(i);
            if (this.world.getBlockState(foot).getBlock() instanceof SlantedBlock || this.world.getBlockState(foot.up()).getBlock() instanceof SlantedBlock) {
                return null; // see Balance
            }
            strong[i] = Math.min(this.strength(foot), this.strength(foot.up())) * Config.strength;
            carries += Math.max(strong[i], LEAST * Config.strength) * CRUSH;
        }
        final Vector3d edge = edge(feet, x, z);
        if (load > carries) {
            // Whatever is left of the walls bursts.
            return new Verdict(load / carries, () -> {
                for (final BlockPos foot : feet) {
                    this.world.destroyBlock(foot, true);
                }
                this.collapse.accept(above, start, feet.get(0), null);
            });
        }
        final Vector3d out = new Vector3d(x - edge.x, 0, z - edge.z);
        final double far = out.length();
        if (far < 1.0E-6) {
            return null;
        }
        out.div(far);
        double holds = 0;
        BlockPos last = feet.get(0);
        double most = -Double.MAX_VALUE;
        for (int i = 0; i < strong.length; i++) {
            final BlockPos foot = feet.get(i);
            final double back = (edge.x - foot.getX() - 0.5) * out.x + (edge.z - foot.getZ() - 0.5) * out.z;
            holds += strong[i] * (0.5 + Math.max(0, back));
            if (-back > most) {
                most = -back;
                last = foot;
            }
        }
        if (mass * far <= holds) {
            return null;
        }
        final BlockPos cause = last;
        return new Verdict(mass * far / holds, () -> this.collapse.accept(above, start, cause, out));
    }

    /** The point closest to x, z of the area that these blocks span. */
    static Vector3d edge(final List<BlockPos> feet, final double x, final double z) {
        final List<double[]> points = new ArrayList<>();
        for (final BlockPos foot : feet) {
            for (int i = 0; i < 4; i++) {
                points.add(new double[]{foot.getX() + (i & 1), foot.getZ() + (i >> 1)});
            }
        }
        points.sort((a, b) -> a[0] != b[0] ? Double.compare(a[0], b[0]) : Double.compare(a[1], b[1]));
        // Once around it: first along one side, then back along the other.
        final List<double[]> hull = new ArrayList<>();
        for (int side = 0; side < 2; side++) {
            final int from = hull.size();
            for (int i = 0; i < points.size(); i++) {
                final double[] p = points.get(side == 0 ? i : points.size() - 1 - i);
                while (hull.size() >= from + 2 && cross(hull.get(hull.size() - 2), hull.get(hull.size() - 1), p[0], p[1]) <= 0) {
                    hull.remove(hull.size() - 1);
                }
                hull.add(p);
            }
            hull.remove(hull.size() - 1);
        }
        boolean inside = true;
        double best = Double.MAX_VALUE;
        final Vector3d closest = new Vector3d(x, 0, z);
        for (int i = 0; i < hull.size(); i++) {
            final double[] a = hull.get(i), b = hull.get((i + 1) % hull.size());
            inside &= cross(a, b, x, z) >= 0;
            final double bx = b[0] - a[0], bz = b[1] - a[1];
            final double t = Math.min(1, Math.max(0, ((x - a[0]) * bx + (z - a[1]) * bz) / Math.max(1.0E-9, bx * bx + bz * bz)));
            final double px = a[0] + t * bx, pz = a[1] + t * bz, distance = (px - x) * (px - x) + (pz - z) * (pz - z);
            if (distance < best) {
                best = distance;
                closest.set(px, 0, pz);
            }
        }
        return inside ? new Vector3d(x, 0, z) : closest;
    }

    private static double cross(final double[] a, final double[] b, final double x, final double z) {
        return (b[0] - a[0]) * (z - a[1]) - (b[1] - a[1]) * (x - a[0]);
    }
}