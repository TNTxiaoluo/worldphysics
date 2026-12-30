package dev.worldphysics.engine;

import dev.worldphysics.joml.Matrix3d;
import dev.worldphysics.joml.Vector3d;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Works out whether and where a body breaks from the pushes it got.
 * <p>
 * A rigid body changes its speed as a whole although it is only pushed at a few places. What the rest needs has to pass
 * through the cubes in between. For every plane between two layers of cubes this is known exactly: the bending, the pull
 * and the shearing of the cubes that touch there are compared with what their material stands, like in a beam.
 * It breaks at the weakest place, then the parts are looked at again.
 */
public final class Fracture {
    /** Uneven ground: by how much the push on neighbouring cubes differs in a hard fall. */
    private static final double ROUGH = 0.6, LUMPS = 1.2;
    private static final double WIDE = 3;
    /** How much the strength of one place differs from the next. */
    private static final double UNEVEN = 0.3;
    private static final double MAX_CHANGE = 20;
    /** Parts of fewer cubes than this do not break again. */
    private static final int CRUMB = 4;

    /** What happens to one part: how its speed and its spin change, and where its middle is from the middle of the body. */
    public static final class Change {
        private final Vector3d velocity;
        private final Vector3d spin;
        private final Vector3d arm;

        public Change(final Vector3d velocity, final Vector3d spin, final Vector3d arm) {
            this.velocity = velocity;
            this.spin = spin;
            this.arm = arm;
        }

        public Vector3d velocity() {
            return this.velocity;
        }

        public Vector3d spin() {
            return this.spin;
        }

        public Vector3d arm() {
            return this.arm;
        }
    }

    private static final class Motion {
        private final double mass;
        private final Vector3d middle;
        private final Vector3d velocity;
        private final Vector3d spin;

        public Motion(final double mass, final Vector3d middle, final Vector3d velocity, final Vector3d spin) {
            this.mass = mass;
            this.middle = middle;
            this.velocity = velocity;
            this.spin = spin;
        }

        public double mass() {
            return this.mass;
        }

        public Vector3d middle() {
            return this.middle;
        }

        public Vector3d velocity() {
            return this.velocity;
        }

        public Vector3d spin() {
            return this.spin;
        }
    }

    /** The place that breaks first. */
    private static final class Break {
        double ratio;
        int[] bonds;
        int seed;
        double total;
        final Vector3d push = new Vector3d(), moment = new Vector3d();
    }

    private static final class Section {
        int[] bonds = new int[8];
        int count;

        void add(final int bond) {
            if (this.count == this.bonds.length) {
                this.bonds = Arrays.copyOf(this.bonds, 2 * this.count);
            }
            this.bonds[this.count++] = bond;
        }
    }

    private final Body body;
    private final double unit;
    private final int n;
    /** Number of the part each cube belongs to now. */
    public final int[] piece;
    /** One for each part. */
    public final List<Change> changes = new ArrayList<>();
    /** Cubes on one side of the cracks. */
    public final List<Integer> cracked = new ArrayList<>();
    /** Fragile cubes that did not stand the blow. */
    public final List<Integer> shattered = new ArrayList<>();
    private int count = 1;

    /** Pushes on every cube, and their moments about the middle of the body. */
    private final double[] push, moment;
    private final boolean[] held;
    /** Middles of the cubes seen as whole ones. */
    private final double[] at;

    private int[] from, to;
    private double[] hold;
    private boolean[] cut;
    /** Bonds of each cube: numbers of them, beginning at start. */
    private int[] start, near;
    /** Bonds sorted by their upper end, for all three axes in both directions. */
    private final int[][] order = new int[6][];

    private final int[] root, size;
    private final double[] sum, own;
    private final Section[] sections;

    private Fracture(final Body body, final double unit) {
        this.body = body;
        this.unit = unit;
        this.n = body.stuff.length;
        this.piece = new int[this.n];
        this.push = new double[3 * this.n];
        this.moment = new double[3 * this.n];
        this.held = new boolean[this.n];
        this.at = new double[3 * this.n];
        this.root = new int[this.n];
        this.size = new int[this.n];
        this.sum = new double[6 * this.n];
        this.own = new double[6 * this.n];
        this.sections = new Section[this.n];
        for (int i = 0; i < 3 * this.n; i++) {
            this.at[i] = body.cells[i] + 0.5 - body.center.get(i % 3);
        }
    }

    /**
     * @param unit     speed that gravity gives within the time the pushes were collected; strengths count weights
     * @param most     number of cracks at most
     * @param thorough whether to look at bodies too that only lie there
     * @return null if everything holds
     */
    public static Fracture of(final Body body, final double unit, final int most, final boolean thorough) {
        if (body.loaded == 0) {
            return null;
        }
        double all = 0;
        for (int i = 0; i < body.loaded; i++) {
            all += body.loads[Body.LOAD * i + 6];
        }
        if (!thorough && all < 1.6 * unit * body.mass) {
            return null;
        }
        final Fracture f = new Fracture(body, unit);
        f.gather();
        final int[] everything = new int[f.n];
        Arrays.setAll(everything, i -> i);
        final Motion whole = f.motion(everything);
        f.shatter(whole);
        if (most > 0 && f.n > 1) {
            f.work(everything, whole, most);
        }
        return f.count == 1 && f.shattered.isEmpty() ? null : f;
    }

    /** From -1 to 1, always the same for the same number and cube. */
    private static double noise(final int x, final int y, final int z, final int salt) {
        long h = x * 73428767L ^ y * 912931L ^ z * 42317861L ^ salt * 7919L;
        h = (h ^ h >>> 13) * 0x5bd1e995L;
        h = (h ^ h >>> 15) * 0x27d4eb2dL;
        return ((h ^ h >>> 16) & 1023) / 511.5 - 1;
    }

    private double noise(final int cube, final int salt) {
        return noise(this.body.cells[3 * cube], this.body.cells[3 * cube + 1], this.body.cells[3 * cube + 2], salt);
    }

    /** The same, but neighbours are alike. */
    private double hollows(final int cube) {
        final int[] c = this.body.cells;
        final double x = c[3 * cube] / WIDE, y = c[3 * cube + 1] / WIDE, z = c[3 * cube + 2] / WIDE;
        final int ix = (int) Math.floor(x), iy = (int) Math.floor(y), iz = (int) Math.floor(z);
        double sum = 0;
        for (int k = 0; k < 8; k++) {
            final int a = k & 1, b = k >> 1 & 1, d = k >> 2 & 1;
            sum += noise(ix + a, iy + b, iz + d, 5) * (a == 0 ? 1 - x + ix : x - ix) * (b == 0 ? 1 - y + iy : y - iy) * (d == 0 ? 1 - z + iz : z - iz);
        }
        return sum;
    }

    /** The cube at a point where something pushes. */
    private int cube(final double x, final double y, final double z, final double nx, final double ny, final double nz) {
        final Vector3d c = this.body.center;
        for (double in = 0.1; in < 0.5; in += 0.3) {
            final int found = this.body.number((int) Math.floor(x + in * nx + c.x), (int) Math.floor(y + in * ny + c.y), (int) Math.floor(z + in * nz + c.z));
            if (found >= 0) {
                return found;
            }
        }
        int best = 0;
        double least = Double.MAX_VALUE;
        for (int i = 0; i < this.n; i++) {
            final double dx = this.at[3 * i] - x, dy = this.at[3 * i + 1] - y, dz = this.at[3 * i + 2] - z, d = dx * dx + dy * dy + dz * dz;
            if (d < least) {
                least = d;
                best = i;
            }
        }
        return best;
    }

    private void add(final int cube, final double x, final double y, final double z, final double px, final double py, final double pz) {
        this.push[3 * cube] += px;
        this.push[3 * cube + 1] += py;
        this.push[3 * cube + 2] += pz;
        this.moment[3 * cube] += y * pz - z * py;
        this.moment[3 * cube + 1] += z * px - x * pz;
        this.moment[3 * cube + 2] += x * py - y * px;
    }

    /**
     * Collects the pushes by cube. The solver only cares that their sum is right, and may let two corners carry
     * everything. So they are spread as evenly as the same sum and the same moment allow.
     */
    private void gather() {
        final Map<Integer, Map<Integer, double[]>> sides = new HashMap<>();
        final double[] l = this.body.loads;
        for (int i = 0, k = 0; i < this.body.loaded; i++, k += Body.LOAD) {
            final int cube = this.cube(l[k], l[k + 1], l[k + 2], l[k + 3], l[k + 4], l[k + 5]);
            final double p = l[k + 6];
            if (this.body.sides[i] < 0) {
                this.add(cube, l[k], l[k + 1], l[k + 2], p * l[k + 3], p * l[k + 4], p * l[k + 5]);
                continue;
            }
            final double[] spot = sides.computeIfAbsent(this.body.sides[i], s -> new HashMap<>()).computeIfAbsent(cube, c -> new double[Body.LOAD + 1]);
            for (int j = 0; j < 6; j++) {
                spot[j] += p * l[k + j];
            }
            spot[6] += p;
            for (int j = 7; j < 10; j++) {
                spot[j] += l[k + j];
            }
            spot[10] = cube;
        }
        for (final Map<Integer, double[]> side : sides.values()) {
            final List<double[]> spots = new ArrayList<>(side.values());
            double total = 0;
            final Vector3d n = new Vector3d(), t = new Vector3d();
            for (final double[] s : spots) {
                n.add(s[3], s[4], s[5]);
                t.add(s[7], s[8], s[9]);
                total += s[6];
                for (int j = 0; j < 3; j++) {
                    s[j] /= s[6];
                }
            }
            n.normalize();
            final double[] spread = this.spread(spots, n, total);
            final double rough = ROUGH * Stuff.clamp((total / this.body.mass - 1.5) / 3, 0, 1);
            double after = 0;
            for (int i = 0; i < spread.length; i++) {
                // Pebbles under single cubes, and hollows as wide as a few of them.
                spread[i] *= Math.max(0, 1 + rough * (this.noise((int) spots.get(i)[10], 1) + LUMPS / ROUGH * this.hollows((int) spots.get(i)[10])));
                after += spread[i];
            }
            for (int i = 0; i < spread.length; i++) {
                final double[] s = spots.get(i);
                final double share = spread[i] / after, p = share * total;
                this.add((int) s[10], s[0], s[1], s[2], p * n.x + share * t.x, p * n.y + share * t.y, p * n.z + share * t.z);
                this.held[(int) s[10]] |= share > 0;
            }
        }
    }

    private double[] spread(final List<double[]> spots, final Vector3d n, final double total) {
        final int count = spots.size();
        final double[] result = new double[count];
        final boolean[] out = new boolean[count];
        final Vector3d d = new Vector3d();
        for (int round = 0; round < 8; round++) {
            final Vector3d mean = new Vector3d();
            int left = 0;
            for (int i = 0; i < count; i++) {
                if (!out[i]) {
                    mean.add(spots.get(i)[0], spots.get(i)[1], spots.get(i)[2]);
                    left++;
                }
            }
            mean.div(left);
            final Matrix3d c = new Matrix3d().scaling(1.0E-6);
            final Vector3d m = new Vector3d();
            for (int i = 0; i < count; i++) {
                flat(spots.get(i), mean, n, d);
                m.fma(spots.get(i)[6], d);
                if (!out[i]) {
                    c.m00 += d.x * d.x; c.m11 += d.y * d.y; c.m22 += d.z * d.z;
                    c.m01 += d.x * d.y; c.m10 += d.x * d.y;
                    c.m02 += d.x * d.z; c.m20 += d.x * d.z;
                    c.m12 += d.y * d.z; c.m21 += d.y * d.z;
                }
            }
            final Vector3d slope = c.invert().transform(m);
            boolean negative = false;
            int positive = 0;
            for (int i = 0; i < count; i++) {
                result[i] = out[i] ? 0 : total / left + slope.dot(flat(spots.get(i), mean, n, d));
                positive += result[i] > 0 ? 1 : 0;
                negative |= result[i] < 0;
            }
            if (!negative || positive == 0) {
                break;
            }
            for (int i = 0; i < count; i++) {
                out[i] |= result[i] <= 0;
                result[i] = Math.max(0, result[i]);
            }
        }
        double sum = 0;
        for (int i = 0; i < count; i++) {
            result[i] = Math.max(0, result[i]);
            sum += result[i];
        }
        for (int i = 0; i < count; i++) {
            result[i] = sum > 0 ? result[i] * total / sum : spots.get(i)[6];
        }
        return result;
    }

    private static Vector3d flat(final double[] spot, final Vector3d mean, final Vector3d n, final Vector3d result) {
        result.set(spot[0], spot[1], spot[2]).sub(mean);
        return result.fma(-result.dot(n), n);
    }

    /** How the pushes on these cubes would move them if they were a body of their own. */
    private Motion motion(final int[] cubes) {
        double mass = 0;
        final Vector3d c = new Vector3d(), p = new Vector3d(), l = new Vector3d();
        final double[] r = this.body.middles;
        for (final int i : cubes) {
            final double m = this.body.stuff[i].mass();
            mass += m;
            c.add(m * r[3 * i], m * r[3 * i + 1], m * r[3 * i + 2]);
            p.add(this.push[3 * i], this.push[3 * i + 1], this.push[3 * i + 2]);
            l.add(this.moment[3 * i], this.moment[3 * i + 1], this.moment[3 * i + 2]);
        }
        c.div(mass);
        final Matrix3d inertia = new Matrix3d().zero();
        for (final int i : cubes) {
            final double m = this.body.stuff[i].mass(), x = r[3 * i] - c.x, y = r[3 * i + 1] - c.y, z = r[3 * i + 2] - c.z;
            inertia.m00 += m * (y * y + z * z + 1 / 6.0);
            inertia.m11 += m * (x * x + z * z + 1 / 6.0);
            inertia.m22 += m * (x * x + y * y + 1 / 6.0);
            inertia.m01 -= m * x * y; inertia.m10 -= m * x * y;
            inertia.m02 -= m * x * z; inertia.m20 -= m * x * z;
            inertia.m12 -= m * y * z; inertia.m21 -= m * y * z;
        }
        l.sub(c.cross(p, new Vector3d()));
        return new Motion(mass, c, p.div(mass), inertia.invert().transform(l));
    }

    private Vector3d speed(final Motion m, final int cube) {
        final double[] r = this.body.middles;
        return m.spin.cross(new Vector3d(r[3 * cube], r[3 * cube + 1], r[3 * cube + 2]).sub(m.middle), new Vector3d()).add(m.velocity);
    }

    private void shatter(final Motion whole) {
        for (int i = 0; i < this.n; i++) {
            final double shock = this.body.stuff[i].shock();
            if (shock > 0 && this.speed(whole, i).length() > shock * (1 + 0.2 * this.noise(i, 2))) {
                this.shattered.add(i);
            }
        }
    }

    /** Finds out which cubes hold on to each other. */
    private void connect() {
        final int[] c = this.body.cells;
        int[] a = new int[4 * this.n], b = new int[a.length];
        double[] s = new double[a.length];
        int m = 0;
        for (int i = 0; i < this.n; i++) {
            final Stuff mine = this.body.stuff[i];
            // Every pair once: only the 13 directions that come later.
            for (int k = 14; k < 27; k++) {
                final int dx = k / 9 - 1, dy = k / 3 % 3 - 1, dz = k % 3 - 1, steps = Math.abs(dx) + Math.abs(dy) + Math.abs(dz);
                if (steps > 1 && !mine.branch()) {
                    continue;
                }
                final int j = this.body.number(c[3 * i] + dx, c[3 * i + 1] + dy, c[3 * i + 2] + dz);
                if (j < 0 || steps > 1 && !this.body.stuff[j].branch()) {
                    continue;
                }
                if (m == a.length) {
                    a = Arrays.copyOf(a, 2 * m);
                    b = Arrays.copyOf(b, 2 * m);
                    s = Arrays.copyOf(s, 2 * m);
                }
                a[m] = i;
                b[m] = j;
                s[m++] = Math.min(mine.strength(), this.body.stuff[j].strength()) * (1 + UNEVEN * noise(c[3 * i] + c[3 * j], c[3 * i + 1] + c[3 * j + 1], c[3 * i + 2] + c[3 * j + 2], 3));
            }
        }
        this.from = Arrays.copyOf(a, m);
        this.to = Arrays.copyOf(b, m);
        this.hold = Arrays.copyOf(s, m);
        this.cut = new boolean[m];
        this.start = new int[this.n + 1];
        for (int e = 0; e < m; e++) {
            this.start[a[e]]++;
            this.start[b[e]]++;
        }
        for (int i = 0, all = 0; i <= this.n; i++) {
            all += this.start[i];
            this.start[i] = all;
        }
        this.near = new int[2 * m];
        for (int e = 0; e < m; e++) {
            this.near[--this.start[a[e]]] = e;
            this.near[--this.start[b[e]]] = e;
        }
        for (int o = 0; o < 6; o++) {
            int low = Integer.MAX_VALUE, high = Integer.MIN_VALUE;
            for (int e = 0; e < m; e++) {
                low = Math.min(low, this.upper(e, o));
                high = Math.max(high, this.upper(e, o));
            }
            final int[] places = new int[m == 0 ? 1 : high - low + 2];
            for (int e = 0; e < m; e++) {
                places[this.upper(e, o) - low + 1]++;
            }
            for (int i = 1; i < places.length; i++) {
                places[i] += places[i - 1];
            }
            this.order[o] = new int[m];
            for (int e = 0; e < m; e++) {
                this.order[o][places[this.upper(e, o) - low]++] = e;
            }
        }
    }

    /** Layer of a cube, counted along the axis or against it. */
    private int layer(final int cube, final int o) {
        final int c = this.body.cells[3 * cube + o / 2];
        return (o & 1) == 0 ? c : -c;
    }

    private int upper(final int bond, final int o) {
        return Math.max(this.layer(this.from[bond], o), this.layer(this.to[bond], o));
    }

    private int find(final int cube) {
        int r = cube;
        while (this.root[r] != r) {
            r = this.root[r] = this.root[this.root[r]];
        }
        return r;
    }

    private void work(final int[] everything, final Motion whole, final int most) {
        this.connect();
        final ArrayDeque<int[]> open = new ArrayDeque<>();
        final List<int[]> parts = new ArrayList<>();
        parts.add(everything);
        open.add(everything);
        for (int cracks = 0; !open.isEmpty() && cracks < most; ) {
            final int[] part = open.poll();
            final Motion motion = this.motion(part);
            final Break weakest = part.length < Math.max(CRUMB, this.body.grain) ? null : this.weakest(part, motion);
            if (weakest == null) {
                continue;
            }
            final int id = this.count++;
            final int[] off = this.separate(weakest, id);
            final int[] rest = new int[part.length - off.length];
            int k = 0;
            for (final int i : part) {
                if (this.piece[i] != id) {
                    rest[k++] = i;
                }
            }
            this.release(off, motion, weakest, id, 1);
            this.release(rest, motion, weakest, id, -1);
            parts.set(this.piece[rest[0]], rest);
            parts.add(off);
            open.add(rest);
            open.add(off);
            cracks++;
        }
        if (this.count == 1) {
            return;
        }
        for (final int[] part : parts) {
            final Motion m = this.motion(part);
            final Vector3d velocity = new Vector3d(), spin = new Vector3d();
            if (!this.isHeld(part)) {
                // Nothing stops it any more: it flies on as before.
                whole.spin.cross(m.middle.sub(whole.middle, new Vector3d()), velocity).add(whole.velocity).negate().add(m.velocity);
                m.spin.sub(whole.spin, spin);
                velocity.mul(Math.min(1, MAX_CHANGE / Math.max(1.0E-9, velocity.length())));
                spin.mul(Math.min(1, MAX_CHANGE / Math.max(1.0E-9, spin.length())));
            }
            this.changes.add(new Change(this.body.turn.transform(velocity), this.body.turn.transform(spin), this.body.turn.transform(new Vector3d(m.middle))));
        }
        for (int e = 0; e < this.cut.length; e++) {
            if (this.cut[e]) {
                this.cracked.add(this.from[e]);
                // Cracks are not straight.
                final boolean wood = this.body.stuff[this.from[e]].branch() || this.body.stuff[this.to[e]].branch();
                final double way = this.noise(this.from[e], 4);
                if (!wood && Math.abs(way) > 0.6 && this.isWide(e)) {
                    this.piece[way > 0 ? this.from[e] : this.to[e]] = this.piece[way > 0 ? this.to[e] : this.from[e]];
                }
            }
        }
    }

    /** Whether the crack goes on beside that bond. */
    private boolean isWide(final int bond) {
        int beside = 0;
        for (int k = this.start[this.from[bond]]; k < this.start[this.from[bond] + 1]; k++) {
            final int e = this.near[k];
            if (!this.cut[e]) {
                final int other = this.from[e] == this.from[bond] ? this.to[e] : this.from[e];
                for (int j = this.start[other]; j < this.start[other + 1]; j++) {
                    beside += this.cut[this.near[j]] ? 1 : 0;
                }
            }
        }
        return beside >= 2;
    }

    private boolean isHeld(final int[] cubes) {
        for (final int i : cubes) {
            if (this.held[i]) {
                return true;
            }
        }
        return false;
    }

    /** Goes through all sections of a part. @return the weakest one, or null if everything holds */
    private Break weakest(final int[] part, final Motion motion) {
        final int id = this.piece[part[0]];
        final double[] r = this.body.middles;
        for (final int i : part) {
            final double m = this.body.stuff[i].mass();
            final Vector3d v = this.speed(motion, i).mul(m);
            final double x = r[3 * i], y = r[3 * i + 1], z = r[3 * i + 2];
            this.own[6 * i] = v.x - this.push[3 * i];
            this.own[6 * i + 1] = v.y - this.push[3 * i + 1];
            this.own[6 * i + 2] = v.z - this.push[3 * i + 2];
            this.own[6 * i + 3] = y * v.z - z * v.y + m / 6 * motion.spin.x - this.moment[3 * i];
            this.own[6 * i + 4] = z * v.x - x * v.z + m / 6 * motion.spin.y - this.moment[3 * i + 1];
            this.own[6 * i + 5] = x * v.y - y * v.x + m / 6 * motion.spin.z - this.moment[3 * i + 2];
        }
        // Large bodies break into large parts first, those may break again.
        final int least = Math.max(1, Math.max(this.body.grain / 4, part.length / 20));
        final Break best = new Break();
        best.ratio = 1;
        final List<Integer> touched = new ArrayList<>();
        for (int o = 0; o < 6; o++) {
            for (final int i : part) {
                this.root[i] = i;
                this.size[i] = 1;
                System.arraycopy(this.own, 6 * i, this.sum, 6 * i, 6);
            }
            final int[] sorted = this.order[o];
            for (int k = 0; k < sorted.length; ) {
                final int layer = this.upper(sorted[k], o);
                int end = k;
                touched.clear();
                for (; end < sorted.length && this.upper(sorted[end], o) == layer; end++) {
                    final int e = sorted[end], a = this.layer(this.from[e], o), b = this.layer(this.to[e], o);
                    if (a == b || this.cut[e] || this.piece[this.from[e]] != id || this.piece[this.to[e]] != id) {
                        continue;
                    }
                    final int low = this.find(a < b ? this.from[e] : this.to[e]);
                    if (this.sections[low] == null) {
                        this.sections[low] = new Section();
                        touched.add(low);
                    }
                    this.sections[low].add(e);
                }
                for (final int low : touched) {
                    if (Math.min(this.size[low], part.length - this.size[low]) >= least) {
                        this.judge(this.sections[low], low, o, best);
                    }
                    this.sections[low] = null;
                }
                for (; k < end; k++) {
                    final int e = sorted[k];
                    if (this.cut[e] || this.piece[this.from[e]] != id || this.piece[this.to[e]] != id) {
                        continue;
                    }
                    int a = this.find(this.from[e]), b = this.find(this.to[e]);
                    if (a != b) {
                        if (this.size[a] < this.size[b]) {
                            final int swap = a;
                            a = b;
                            b = swap;
                        }
                        this.root[b] = a;
                        this.size[a] += this.size[b];
                        for (int j = 0; j < 6; j++) {
                            this.sum[6 * a + j] += this.sum[6 * b + j];
                        }
                    }
                }
            }
        }
        return best.bonds == null ? null : best;
    }

    /** Compares what passes through a section with what it stands. */
    private void judge(final Section section, final int low, final int o, final Break best) {
        final int a = o / 2, u = (a + 1) % 3, v = (a + 2) % 3;
        double total = 0;
        final double[] c = new double[3];
        for (int i = 0; i < section.count; i++) {
            final int e = section.bonds[i];
            total += this.hold[e];
            for (int j = 0; j < 3; j++) {
                c[j] += this.hold[e] * (this.at[3 * this.from[e] + j] + this.at[3 * this.to[e] + j]) / 2;
            }
        }
        for (int j = 0; j < 3; j++) {
            c[j] /= total;
        }
        double iu = 0, iv = 0, eu = 0.5, ev = 0.5;
        for (int i = 0; i < section.count; i++) {
            final int e = section.bonds[i];
            final double du = (this.at[3 * this.from[e] + u] + this.at[3 * this.to[e] + u]) / 2 - c[u], dv = (this.at[3 * this.from[e] + v] + this.at[3 * this.to[e] + v]) / 2 - c[v];
            iu += this.hold[e] * (dv * dv + 1 / 12.0);
            iv += this.hold[e] * (du * du + 1 / 12.0);
            eu = Math.max(eu, Math.abs(du) + 0.5);
            ev = Math.max(ev, Math.abs(dv) + 0.5);
        }
        final double[] p = {this.sum[6 * low], this.sum[6 * low + 1], this.sum[6 * low + 2]};
        final double[] m = {this.sum[6 * low + 3] - (c[1] * p[2] - c[2] * p[1]), this.sum[6 * low + 4] - (c[2] * p[0] - c[0] * p[2]), this.sum[6 * low + 5] - (c[0] * p[1] - c[1] * p[0])};
        final double bend = (Math.abs(m[u]) * ev / iu + Math.abs(m[v]) * eu / iv) / 6;
        final double pull = ((o & 1) == 0 ? p[a] : -p[a]) / (6 * total);
        final double shear = Math.hypot(p[u], p[v]) / (6 * total) + Math.abs(m[a]) * Math.max(eu, ev) / (6 * (iu + iv));
        final double stress = bend + pull, ratio = (stress / 2 + Math.sqrt(stress * stress / 4 + shear * shear)) / this.unit;
        if (ratio > best.ratio) {
            best.ratio = ratio;
            best.bonds = Arrays.copyOf(section.bonds, section.count);
            final int e = section.bonds[0];
            best.seed = this.layer(this.from[e], o) < this.layer(this.to[e], o) ? this.from[e] : this.to[e];
            best.total = total;
            best.push.set(p);
            best.moment.set(m);
        }
    }

    /** Cuts the bonds. @return the cubes that belong to the new part */
    private int[] separate(final Break weakest, final int id) {
        for (final int e : weakest.bonds) {
            this.cut[e] = true;
        }
        final int old = this.piece[weakest.seed];
        int[] off = new int[16];
        int n = 0;
        off[n++] = weakest.seed;
        this.piece[weakest.seed] = id;
        for (int i = 0; i < n; i++) {
            for (int k = this.start[off[i]]; k < this.start[off[i] + 1]; k++) {
                final int e = this.near[k], next = this.from[e] == off[i] ? this.to[e] : this.from[e];
                if (!this.cut[e] && this.piece[next] == old) {
                    if (n == off.length) {
                        off = Arrays.copyOf(off, 2 * n);
                    }
                    this.piece[next] = id;
                    off[n++] = next;
                }
            }
        }
        return Arrays.copyOf(off, n);
    }

    /** One side of a crack only gets as much from the other side as the material passed on before it broke. */
    private void release(final int[] cubes, final Motion before, final Break crack, final int id, final int sign) {
        final double passed = sign / crack.ratio;
        if (this.isHeld(cubes)) {
            // It is stopped as before, but that takes less now.
            final Vector3d wanted = new Vector3d(crack.push).mul(-passed), have = new Vector3d();
            for (final int i : cubes) {
                wanted.fma(this.body.stuff[i].mass(), this.speed(before, i));
                have.add(this.push[3 * i], this.push[3 * i + 1], this.push[3 * i + 2]);
            }
            final double less = Stuff.clamp(wanted.dot(have) / Math.max(1.0E-9, have.lengthSquared()), 0, 1);
            for (final int i : cubes) {
                for (int j = 0; j < 3; j++) {
                    this.push[3 * i + j] *= less;
                    this.moment[3 * i + j] *= less;
                }
            }
        }
        for (final int e : crack.bonds) {
            final int end = (this.piece[this.from[e]] == id) == (sign > 0) ? this.from[e] : this.to[e];
            final double share = passed * this.hold[e] / crack.total;
            final int a = 3 * this.from[e], b = 3 * this.to[e];
            this.add(end, (this.at[a] + this.at[b]) / 2, (this.at[a + 1] + this.at[b + 1]) / 2, (this.at[a + 2] + this.at[b + 2]) / 2, share * crack.push.x, share * crack.push.y, share * crack.push.z);
            this.moment[3 * end] += share * crack.moment.x;
            this.moment[3 * end + 1] += share * crack.moment.y;
            this.moment[3 * end + 2] += share * crack.moment.z;
        }
    }
}