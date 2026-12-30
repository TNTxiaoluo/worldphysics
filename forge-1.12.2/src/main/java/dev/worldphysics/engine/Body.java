package dev.worldphysics.engine;

import dev.worldphysics.joml.Matrix3d;
import dev.worldphysics.joml.Quaterniond;
import dev.worldphysics.joml.Vector3d;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** A rigid body made of unit cubes. Knows nothing about Minecraft. */
public final class Body implements Solid {
    /** Corners are pulled in by this much, so that a corner exactly on a block border still finds the block. */
    static final double INSET = 0.02;
    private final int minX, minY, minZ, sizeX, sizeY, sizeZ;
    private final boolean[] filled;
    /** The whole cubes that break when they hit something. */
    private final boolean[] springy;
    /** Number of the cube at each place, counted from 1. */
    private final int[] numbers;
    /** Whether some cubes are filled only partly. */
    final boolean partial;
    final int[] cells;
    final Stuff[] stuff;
    /** The lowest speed at which any cube breaks. */
    final double frailest;
    /** Pushes since the last look: where and which way, relative to the middle and turned back, how hard, and sideways. */
    double[] loads = new double[0];
    /** What pushed, and from which side; -1 for a blow without contact. */
    int[] sides = new int[0];
    int loaded;
    static final int LOAD = 10;
    /** Bodies of fewer cubes do not break again, so that a mountain ends up as rocks and not as sand. */
    public int grain;
    /** Different for all bodies of a space. */
    int id;
    /** Centre of mass, in the coordinates the cubes were given in. */
    public final Vector3d center = new Vector3d();
    public final double mass;
    public final double radius;
    private final Matrix3d localInverseInertia;
    final Matrix3d inverseInertia = new Matrix3d();
    final Matrix3d turn = new Matrix3d();
    /** Exposed corners relative to the centre of mass. */
    final double[] corners;
    /** The corners and the middles of the outer edges. Two bodies often meet edge on edge. */
    final double[] points;
    /** The points sorted into neighbourhoods: middle and radius of each, and where its points start in the order. Only made when needed. */
    private double[] crowds;
    private int[] crowdStart, crowdOrder;
    /** Per point: which way the body is, seen from there. Zero where that is not clear. */
    final double[] inward;
    /** Middle of every cube relative to the centre of mass. */
    final double[] middles;
    /** Half the height and the volume of every cube. */
    final double[] halves, volumes;
    /** Lift by water: point relative to the middle and how much of the cube is under water. */
    double[] wet = new double[0];
    /** Per corner: only soft cubes around it. */
    final boolean[] softCorner;
    /** Per corner: where it is in the grid of cubes. */
    private final int[] lattice;
    /** Soft cubes that broke during this tick, x, y, z each. */
    public final List<int[]> broken = new ArrayList<>();
    /** Impulses of the last step per corner: direction, normal and two sideways. */
    final double[] memory;
    public final Vector3d position = new Vector3d();
    public final Quaterniond rotation = new Quaterniond();
    public final Vector3d velocity = new Vector3d();
    public final Vector3d spin = new Vector3d();
    /** The terrain near by, only valid for the current tick. */
    Surroundings around;
    double quiet;
    /** Where it was when it became quiet. */
    final Vector3d restPosition = new Vector3d();
    final Matrix3d restTurn = new Matrix3d();
    final Map<Body, Space.Near> near = new IdentityHashMap<>(0);
    /** Whether one of its soft cubes touches something. */
    boolean rustling;
    /** How many other bodies it touches. */
    int others;
    /** How fast its fastest point is before the pushes, and how fast that of the bodies around it. */
    double haste, limit;
    boolean asleep;

    public Body(final int[] cells, final double[] masses) {
        this(cells, Arrays.stream(masses).mapToObj(Stuff::of).toArray(Stuff[]::new));
    }

    /**
     * @param cells x, y, z of every cube
     * @param made  what each cube is made of; a body of nothing but ghosts counts as solid
     */
    public Body(final int[] cells, final Stuff[] made) {
        this.cells = cells;
        this.stuff = made.clone();
        if (Arrays.stream(made).allMatch(Stuff::ghost)) {
            Arrays.setAll(this.stuff, i -> made[i].solid());
        }
        final int cubes = made.length;
        this.halves = new double[cubes];
        this.volumes = new double[cubes];
        final double[] middle = new double[3 * cubes];
        boolean some = false;
        double least = Double.MAX_VALUE;
        for (int i = 0; i < cubes; i++) {
            final Stuff s = this.stuff[i];
            this.volumes[i] = s.volume();
            this.halves[i] = Math.cbrt(this.volumes[i]) / 2;
            final double[] m = s.middle();
            for (int k = 0; k < 3; k++) {
                middle[3 * i + k] = cells[3 * i + k] + m[k];
            }
            some |= s.parts() != null && !s.ghost();
            least = s.breaks() > 0 ? Math.min(least, s.breaks()) : least;
        }
        this.partial = some;
        this.frailest = least;
        int x0 = Integer.MAX_VALUE, y0 = x0, z0 = x0, x1 = Integer.MIN_VALUE, y1 = x1, z1 = x1;
        double total = 0;
        for (int i = 0; i < cubes; i++) {
            final int x = cells[3 * i], y = cells[3 * i + 1], z = cells[3 * i + 2];
            final double m = this.stuff[i].mass();
            x0 = Math.min(x0, x); y0 = Math.min(y0, y); z0 = Math.min(z0, z);
            x1 = Math.max(x1, x); y1 = Math.max(y1, y); z1 = Math.max(z1, z);
            total += m;
            this.center.add(middle[3 * i] * m, middle[3 * i + 1] * m, middle[3 * i + 2] * m);
        }
        this.mass = total;
        this.center.div(total);
        this.minX = x0; this.minY = y0; this.minZ = z0;
        this.sizeX = x1 - x0 + 1; this.sizeY = y1 - y0 + 1; this.sizeZ = z1 - z0 + 1;
        this.filled = new boolean[this.sizeX * this.sizeY * this.sizeZ];
        this.middles = new double[cells.length];
        this.springy = new boolean[this.filled.length];
        this.numbers = new int[this.filled.length];
        final Matrix3d inertia = new Matrix3d().zero();
        for (int i = 0; i < cubes; i++) {
            final int place = this.index(cells[3 * i], cells[3 * i + 1], cells[3 * i + 2]);
            this.numbers[place] = i + 1;
            if (!this.stuff[i].ghost() && this.stuff[i].parts() == null) {
                (this.stuff[i].breaks() > 0 ? this.springy : this.filled)[place] = true;
            }
            final double x = middle[3 * i] - this.center.x, y = middle[3 * i + 1] - this.center.y, z = middle[3 * i + 2] - this.center.z, m = this.stuff[i].mass();
            this.middles[3 * i] = x;
            this.middles[3 * i + 1] = y;
            this.middles[3 * i + 2] = z;
            inertia.m00 += m * (y * y + z * z + 1 / 6.0);
            inertia.m11 += m * (x * x + z * z + 1 / 6.0);
            inertia.m22 += m * (x * x + y * y + 1 / 6.0);
            inertia.m01 -= m * x * y; inertia.m10 -= m * x * y;
            inertia.m02 -= m * x * z; inertia.m20 -= m * x * z;
            inertia.m12 -= m * y * z; inertia.m21 -= m * y * z;
        }
        this.localInverseInertia = inertia.invert(new Matrix3d());

        final List<double[]> more = this.partial ? this.partCorners() : new ArrayList<>();
        final double[] found = new double[3 * (this.sizeX + 1) * (this.sizeY + 1) * (this.sizeZ + 1) + 3 * more.size()];
        final boolean[] softs = new boolean[found.length / 3];
        final int[] grid = new int[found.length];
        final double[] ways = new double[found.length];
        int n = 0;
        double far = 0;
        for (int x = x0; x <= x1 + 1; x++) {
            for (int y = y0; y <= y1 + 1; y++) {
                for (int z = z0; z <= z1 + 1; z++) {
                    int count = 0, dx = 0, dy = 0, dz = 0;
                    boolean isSoft = false;
                    for (int k = 0; k < 16; k++) {
                        final int a = k & 1, b = k >> 1 & 1, c = k >> 2 & 1;
                        if (k == 8) {
                            if (count > 0) {
                                break;
                            }
                            isSoft = true;
                        }
                        if (this.in(isSoft ? this.springy : this.filled, x - a, y - b, z - c)) {
                            count++;
                            dx += 1 - 2 * a; dy += 1 - 2 * b; dz += 1 - 2 * c;
                        }
                    }
                    if (count == 0 || count == 8) {
                        continue;
                    }
                    final double px = x + Integer.signum(dx) * INSET - this.center.x, py = y + Integer.signum(dy) * INSET - this.center.y, pz = z + Integer.signum(dz) * INSET - this.center.z;
                    softs[n / 3] = isSoft;
                    grid[n] = x; grid[n + 1] = y; grid[n + 2] = z;
                    final double size = Math.max(1, Math.sqrt(dx * dx + dy * dy + dz * dz));
                    ways[n] = dx / size; ways[n + 1] = dy / size; ways[n + 2] = dz / size;
                    found[n++] = px; found[n++] = py; found[n++] = pz;
                    far = Math.max(far, px * px + py * py + pz * pz);
                }
            }
        }
        for (final double[] p : more) {
            for (int k = 0; k < 3; k++) {
                found[n++] = p[k] - this.center.get(k);
            }
            far = Math.max(far, this.center.distanceSquared(p[0], p[1], p[2]));
        }
        this.corners = Arrays.copyOf(found, n);
        this.lattice = Arrays.copyOf(grid, n);
        final double[] middles = this.edgeMiddles();
        this.points = Arrays.copyOf(this.corners, n + middles.length / 2);
        this.inward = Arrays.copyOf(ways, this.points.length);
        for (int i = 0, k = n; i < middles.length; i += 6, k += 3) {
            System.arraycopy(middles, i, this.points, k, 3);
            System.arraycopy(middles, i + 3, this.inward, k, 3);
        }
        this.softCorner = Arrays.copyOf(softs, n / 3);
        this.memory = new double[n / 3 * 4];
        this.radius = Math.sqrt(far) + 0.1;
        this.position.set(this.center);
        this.refresh();
    }

    private int index(final int x, final int y, final int z) {
        return ((x - this.minX) * this.sizeY + y - this.minY) * this.sizeZ + z - this.minZ;
    }

    @Override
    public boolean at(final int x, final int y, final int z) {
        return this.in(this.filled, x, y, z) || this.in(this.springy, x, y, z);
    }

    /** Middles of the edges that stick out, relative to the centre of mass, and the way into the body from there. */
    private double[] edgeMiddles() {
        double[] found = new double[96];
        int n = 0;
        final int[] p = new int[3], c = new int[3], size = {this.sizeX, this.sizeY, this.sizeZ}, least = {this.minX, this.minY, this.minZ};
        for (int along = 0; along < 3; along++) {
            final int u = (along + 1) % 3, v = (along + 2) % 3;
            for (p[along] = 0; p[along] < size[along]; p[along]++) {
                for (p[u] = 0; p[u] <= size[u]; p[u]++) {
                    for (p[v] = 0; p[v] <= size[v]; p[v]++) {
                        int count = 0, du = 0, dv = 0;
                        for (int k = 0; k < 4; k++) {
                            c[along] = least[along] + p[along];
                            c[u] = least[u] + p[u] - (k & 1);
                            c[v] = least[v] + p[v] - (k >> 1);
                            if (this.in(this.filled, c[0], c[1], c[2])) {
                                count++;
                                du += 1 - 2 * (k & 1);
                                dv += 1 - 2 * (k >> 1);
                            }
                        }
                        if (count != 1) {
                            continue;
                        }
                        if (n + 6 > found.length) {
                            found = Arrays.copyOf(found, 2 * n);
                        }
                        found[n + along] = least[along] + p[along] + 0.5 - this.center.get(along);
                        found[n + u] = least[u] + p[u] + du * INSET - this.center.get(u);
                        found[n + v] = least[v] + p[v] + dv * INSET - this.center.get(v);
                        found[n + 3 + along] = 0;
                        found[n + 3 + u] = du * Math.sqrt(0.5);
                        found[n + 3 + v] = dv * Math.sqrt(0.5);
                        n += 6;
                    }
                }
            }
        }
        return Arrays.copyOf(found, n);
    }

    /** The corners of slabs, fences and the like. */
    private List<double[]> partCorners() {
        final List<double[]> all = new ArrayList<>();
        final Set<Long> seen = new HashSet<>();
        for (int i = 0; i < this.stuff.length; i++) {
            final double[][] parts = this.stuff[i].parts();
            if (parts == null || this.stuff[i].ghost()) {
                continue;
            }
            final double[] points = new double[36 * parts.length];
            final int n = Surroundings.part(points, 0, parts, this.cells[3 * i], this.cells[3 * i + 1], this.cells[3 * i + 2]);
            for (int k = 0; k < n; k += 3) {
                // Neighbours share their corners.
                final long key = (Math.round(10 * (points[k] - this.minX)) << 42) + (Math.round(10 * (points[k + 1] - this.minY)) << 21) + Math.round(10 * (points[k + 2] - this.minZ));
                if (seen.add(key)) {
                    all.add(new double[]{points[k], points[k + 1], points[k + 2]});
                }
            }
        }
        return all;
    }

    /** Which cube is there, or -1. */
    int number(final int x, final int y, final int z) {
        return x >= this.minX && y >= this.minY && z >= this.minZ && x < this.minX + this.sizeX && y < this.minY + this.sizeY && z < this.minZ + this.sizeZ
                ? this.numbers[this.index(x, y, z)] - 1 : -1;
    }

    /** Edge of a neighbourhood of points. */
    private static final int CROWD = 4;

    private void crowds() {
        final int n = this.points.length / 3;
        final long[] keys = new long[n];
        for (int i = 0; i < n; i++) {
            final long x = (long) Math.floor((this.points[3 * i] + this.center.x - this.minX) / CROWD) + 1, y = (long) Math.floor((this.points[3 * i + 1] + this.center.y - this.minY) / CROWD) + 1,
                    z = (long) Math.floor((this.points[3 * i + 2] + this.center.z - this.minZ) / CROWD) + 1;
            keys[i] = (x * (this.sizeY / CROWD + 3) + y) * (this.sizeZ / CROWD + 3) + z << 32 | i;
        }
        Arrays.sort(keys);
        this.crowdOrder = new int[n];
        int[] start = new int[n + 1];
        int count = 0;
        for (int i = 0; i < n; i++) {
            this.crowdOrder[i] = (int) keys[i];
            if (i == 0 || keys[i] >> 32 != keys[i - 1] >> 32) {
                start[count++] = i;
            }
        }
        start[count] = n;
        this.crowdStart = Arrays.copyOf(start, count + 1);
        final double[] found = new double[4 * count];
        for (int k = 0; k < count; k++) {
            final double[] low = {Double.MAX_VALUE, Double.MAX_VALUE, Double.MAX_VALUE}, high = {-Double.MAX_VALUE, -Double.MAX_VALUE, -Double.MAX_VALUE};
            for (int i = start[k]; i < start[k + 1]; i++) {
                for (int axis = 0; axis < 3; axis++) {
                    final double at = this.points[3 * this.crowdOrder[i] + axis];
                    low[axis] = Math.min(low[axis], at);
                    high[axis] = Math.max(high[axis], at);
                }
            }
            double square = 0;
            for (int axis = 0; axis < 3; axis++) {
                found[4 * k + axis] = (low[axis] + high[axis]) / 2;
                square += (high[axis] - low[axis]) * (high[axis] - low[axis]) / 4;
            }
            found[4 * k + 3] = Math.sqrt(square) + 1.0E-6;
        }
        this.crowds = found;
    }

    /**
     * The points of this body that are close to a cube of another one, in ascending order.
     *
     * @param turn and at lead from here into the coordinates of the other body's cubes
     */
    int[] closeTo(final Body other, final Matrix3d turn, final Vector3d at, final double far) {
        if (this.crowds == null) {
            this.crowds();
        }
        int[] found = new int[16];
        int n = 0;
        final Vector3d p = new Vector3d();
        for (int k = 0; k < this.crowdStart.length - 1; k++) {
            turn.transform(this.crowds[4 * k], this.crowds[4 * k + 1], this.crowds[4 * k + 2], p).add(at);
            if (!other.inBox(p, far + this.crowds[4 * k + 3])) {
                continue;
            }
            for (int i = this.crowdStart[k]; i < this.crowdStart[k + 1]; i++) {
                final int point = this.crowdOrder[i];
                turn.transform(this.points[3 * point], this.points[3 * point + 1], this.points[3 * point + 2], p).add(at);
                if (other.inBox(p, far) && other.close(p, far)) {
                    if (n == found.length) {
                        found = Arrays.copyOf(found, 2 * n);
                    }
                    found[n++] = point;
                }
            }
        }
        found = Arrays.copyOf(found, n);
        Arrays.sort(found);
        return found;
    }

    private boolean inBox(final Vector3d p, final double far) {
        return p.x > this.minX - far && p.y > this.minY - far && p.z > this.minZ - far && p.x < this.minX + this.sizeX + far && p.y < this.minY + this.sizeY + far && p.z < this.minZ + this.sizeZ + far;
    }

    /** Whether a cube is no further away than that along any axis. */
    boolean close(final Vector3d p, final double far) {
        final int x1 = (int) Math.floor(p.x + far), y1 = (int) Math.floor(p.y + far), z1 = (int) Math.floor(p.z + far);
        for (int x = (int) Math.floor(p.x - far); x <= x1; x++) {
            for (int y = (int) Math.floor(p.y - far); y <= y1; y++) {
                for (int z = (int) Math.floor(p.z - far); z <= z1; z++) {
                    if (this.number(x, y, z) >= 0) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    @Override
    public double[][] parts(final int x, final int y, final int z) {
        final int i = this.partial ? this.number(x, y, z) : -1;
        return i < 0 || this.stuff[i].ghost() ? null : this.stuff[i].parts();
    }

    @Override
    public Stuff stuff(final int x, final int y, final int z) {
        final int i = this.number(x, y, z);
        return i < 0 ? Stuff.PLAIN : this.stuff[i];
    }

    boolean soft(final int x, final int y, final int z) {
        return this.in(this.springy, x, y, z);
    }

    /** Remembers a push. The point is relative to the middle. */
    void load(final double[] r, final Vector3d way, final double force, final Vector3d sideways, final int other) {
        if (this.stuff.length < 2 && this.stuff[0].shock() <= 0) {
            return;
        }
        if (this.loads.length < LOAD * (this.loaded + 1)) {
            this.loads = Arrays.copyOf(this.loads, Math.max(16 * LOAD, 2 * this.loads.length));
            this.sides = Arrays.copyOf(this.sides, this.loads.length / LOAD);
        }
        final Vector3d p = this.turn.transformTranspose(new Vector3d(r[0], r[1], r[2])), n = this.turn.transformTranspose(way, new Vector3d()), t = this.turn.transformTranspose(sideways, new Vector3d());
        this.sides[this.loaded] = other < 0 ? -1 : 343 * other + 49 * (int) Math.round(3 * n.x + 3) + 7 * (int) Math.round(3 * n.y + 3) + (int) Math.round(3 * n.z + 3);
        final int i = LOAD * this.loaded++;
        this.loads[i] = p.x; this.loads[i + 1] = p.y; this.loads[i + 2] = p.z;
        this.loads[i + 3] = n.x; this.loads[i + 4] = n.y; this.loads[i + 5] = n.z;
        this.loads[i + 6] = force;
        this.loads[i + 7] = t.x; this.loads[i + 8] = t.y; this.loads[i + 9] = t.z;
    }

    /** Forgets all pushes. */
    public void forget() {
        this.loaded = 0;
    }

    void breakCube(final int x, final int y, final int z) {
        if (this.soft(x, y, z)) {
            this.springy[this.index(x, y, z)] = false;
            this.numbers[this.index(x, y, z)] = 0;
            this.broken.add(new int[]{x, y, z});
        }
    }

    /** Which of the soft cubes that share a corner hit first: the one that is furthest in that direction. */
    int[] first(final int corner, final Vector3d direction) {
        final Vector3d d = this.turn.transformTranspose(direction, new Vector3d());
        int first = -1;
        double most = 0;
        for (int k = 0; k < 8; k++) {
            final double far = -(k & 1) * d.x - (k >> 1 & 1) * d.y - (k >> 2 & 1) * d.z;
            if ((first < 0 || far > most + 1.0E-6) && this.soft(this.lattice[3 * corner] - (k & 1), this.lattice[3 * corner + 1] - (k >> 1 & 1), this.lattice[3 * corner + 2] - (k >> 2 & 1))) {
                first = k;
                most = far;
            }
        }
        return first < 0 ? null : new int[]{this.lattice[3 * corner] - (first & 1), this.lattice[3 * corner + 1] - (first >> 1 & 1), this.lattice[3 * corner + 2] - (first >> 2 & 1)};
    }

    /** Whether there are only soft cubes around that point. */
    boolean softPoint(final int point) {
        return point < this.softCorner.length && this.softCorner[point];
    }

    /** Whether the cubes around a soft corner are all broken. */
    boolean gone(final int corner) {
        if (!this.softPoint(corner)) {
            return false;
        }
        for (int k = 0; k < 8; k++) {
            if (this.soft(this.lattice[3 * corner] - (k & 1), this.lattice[3 * corner + 1] - (k >> 1 & 1), this.lattice[3 * corner + 2] - (k >> 2 & 1))) {
                return false;
            }
        }
        return true;
    }

    private boolean in(final boolean[] which, final int x, final int y, final int z) {
        return x >= this.minX && y >= this.minY && z >= this.minZ && x < this.minX + this.sizeX && y < this.minY + this.sizeY && z < this.minZ + this.sizeZ
                && which[this.index(x, y, z)];
    }

    public boolean asleep() {
        return this.asleep;
    }

    public void wake() {
        this.asleep = false;
        this.quiet = 0;
    }

    /** A sudden push at a point in the world. */
    public void kick(final Vector3d point, final Vector3d impulse) {
        this.wake();
        this.velocity.fma(1 / this.mass, impulse);
        final Vector3d arm = point.sub(this.position, new Vector3d());
        final double force = impulse.length();
        if (force > 0) {
            this.load(new double[]{arm.x, arm.y, arm.z}, impulse.div(force, new Vector3d()), force, new Vector3d(), -1);
        }
        this.spin.add(this.inverseInertia.transform(arm.cross(impulse)));
    }

    public void sleep() {
        this.asleep = true;
        this.velocity.zero();
        this.spin.zero();
    }

    public void place(final Vector3d newPosition, final Quaterniond newRotation, final Vector3d newVelocity, final Vector3d newSpin) {
        this.position.set(newPosition);
        this.rotation.set(newRotation);
        this.velocity.set(newVelocity);
        this.spin.set(newSpin);
        this.refresh();
    }

    void refresh() {
        this.turn.set(this.rotation);
        final Matrix3d back = this.turn.transpose(new Matrix3d());
        this.turn.mul(this.localInverseInertia, this.inverseInertia).mul(back);
    }

    void move(final double h) {
        this.position.fma(h, this.velocity);
        final double speed = this.spin.length();
        if (speed > 1e-9) {
            this.rotation.premul(new Quaterniond().rotationAxis(speed * h, this.spin.x / speed, this.spin.y / speed, this.spin.z / speed)).normalize();
        }
        this.refresh();
    }

    /** Degrees between the original upright direction and the current one. */
    public double turnedOver() {
        return Math.toDegrees(Math.acos(Stuff.clamp(this.turn.m11, -1, 1)));
    }

    public double energy(final double gravity) {
        final Vector3d turned = new Matrix3d(this.inverseInertia).invert().transform(this.spin, new Vector3d());
        return this.mass * (this.velocity.lengthSquared() / 2 + gravity * this.position.y) + this.spin.dot(turned) / 2;
    }
}
