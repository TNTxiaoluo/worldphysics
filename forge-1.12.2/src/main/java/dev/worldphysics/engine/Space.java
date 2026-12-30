package dev.worldphysics.engine;

import dev.worldphysics.joml.Matrix3d;
import dev.worldphysics.joml.Vector3d;

import java.util.ArrayList;
import java.util.List;

/** Moves bodies: gravity, contacts with the terrain and with each other, friction. Knows nothing about Minecraft. */
public final class Space {
    private static final double REACH = 0.08;
    private static final double SLOP = 0.005;
    private static final double MAX_PUSH = 2;
    /** Force at one point that breaks cubes of the terrain without any speed, for those that break at one block per second. A trunk of four logs weighs 22. */
    private static final double PRESSING = 8.0 / 3;
    /** Slower than this nothing bounces. */
    private static final double BOUNCING = 0.7;
    /** How strongly soft cubes brake the rolling, per second. */
    public double drag = 0.5;
    private static final int ITERATIONS = 8, HUGE = 1500;
    /** Steps per tick that still look right when there is too much to do. */
    public static final int FEW = 4;
    private static final double MAX_SPEED = 60;
    private static final double QUIET_SPEED = 0.04;
    private static final double QUIET_TIME = 0.5;
    private static final int[][] DIRECTIONS = {{1, 0, 0}, {-1, 0, 0}, {0, 1, 0}, {0, -1, 0}, {0, 0, 1}, {0, 0, -1}};

    /** Mass of the water a whole cube pushes aside. */
    private static final double WATER = 0.9;
    private static final double WATER_DRAG = 1.5;
    /** Where water is, or null. */
    public Solid water;
    /** Soft cubes of the terrain that broke during this tick, x, y, z each. */
    public final List<int[]> broken = new ArrayList<>();
    public final List<Body> bodies = new ArrayList<>();
    /** Where something heavy ran into the terrain or lay on it during this tick. */
    public final List<Blow> blows = new ArrayList<>();
    /** Impulse that knocks a cube of the terrain out of its place, for each unit of strength. 0 if nothing can. */
    public double ram;
    /** Lighter bodies and slower ones do no harm to walls. */
    private static final double RAM_MASS = 150, RAM_SPEED = 4;
    /** Whatever is thicker than that is ground and not a wall. */
    private static final int WALL = 4;

    /** A push on one cube of the terrain, and whether that gave way. */
    public static final class Blow {
        public final Body body;
        public final int x, y, z;
        public final Vector3d impulse;
        public final boolean broken;

        Blow(final Body body, final int x, final int y, final int z, final Vector3d impulse, final boolean broken) {
            this.body = body;
            this.x = x;
            this.y = y;
            this.z = z;
            this.impulse = impulse;
            this.broken = broken;
        }
    }
    private final Solid terrain;
    private final double gravity;
    private final double friction;
    private double time;
    private final List<Contact> contacts = new ArrayList<>();

    private static final class Contact {
        Body a, b;
        double nx, ny, nz, depth;
        final double[] ra = new double[3], rb = new double[3];
        /** Normal and two directions along the surface. */
        double[][] axes;
        double[] weight, impulse;
        /** Where the pushes of the last step are kept, if anywhere. */
        double[] store;
        int memory = -1;
        int direction;
        /** The contacts of the same two bodies that push the same way, if they are many. */
        Group group;
        double grip = 1, bounce, cushion = 1;
        /** Speed at which it bounces off. */
        double rebound;
        /** Whether a soft cube of body a rests here. */
        boolean soft;
        /** A soft cube of the terrain, or null. */
        int[] ground;
        /** The cube of a wall that is touched by something heavy, or null, and the most it can hold back when it is hit. */
        int[] wall;
        double holds;
    }

    private static final class Group {
        final List<Contact> all = new ArrayList<>();
        /** What the ones that are left carry in this step. */
        double force;
        Near near;
        int direction;
    }

    /** The corners of one body that are close to another one. Two bodies that lie on each other hardly move, so this stays right for long. */
    static final class Near {
        final Vector3d at = new Vector3d();
        final Matrix3d turn = new Matrix3d();
        int[] corners;
        /** Like the memory of a body, but for these corners. */
        double[] memory = new double[0];
        /** Last step it was needed. */
        long used;
        /** The strongest push from each side during this tick. */
        final double[] noted = new double[6];
        long tick;
    }

    /** How far two bodies may move against each other until the close corners are looked for again. */
    private static final double MARGIN = 0.25;
    /**
     * Rubble fits together like a puzzle, and jams. Then the pushes on both sides grow with every step, so a part of
     * them is forgotten; what overlaps parts gently; and between two bodies there is a little play.
     */
    private static final double KEPT = 0.9, MAX_PARTING = 0.5, PLAY = 0.015;
    /**
     * A part of a heap touches at least that many others. Something heavy on top of splinters would sink for ever, a real
     * heap locks: whatever is slower than CREEP gets stuck, and may count as resting while it is still a little faster.
     */
    private static final int CROWD = 3;
    private static final double CREEP = 1, STICK = 8, CALM = 6;
    /** With too much to do, whatever leans on something and trembles comes to rest so much sooner. */
    private static final double HURRY = 2.5;
    private boolean busy;
    /** Costs of a way out that does not lead back along the surface the corner belongs to. */
    private static final double SEAM = 0.3, BACKWARDS = -0.2;
    /** More contacts between two bodies than this get thinned out. */
    private static final int MANY = 10;
    private static final int ENOUGH = 5;
    private long now, tick;
    private final List<Near> near = new ArrayList<>();
    private final List<Contact> spare = new ArrayList<>();

    private interface Hit {
        void accept(int direction, double depth);
    }

    public Space(final Solid terrain, final double gravity, final double friction) {
        this.terrain = terrain;
        this.gravity = gravity;
        this.friction = friction;
    }

    public int contacts() {
        return this.contacts.size();
    }

    public void step(final double time, final int parts) {
        this.time = time;
        this.broken.clear();
        this.blows.clear();
        this.tick++;
        int count = 0;
        for (final Body body : this.bodies) {
            body.id = ++count;
            if (!body.near.isEmpty()) {
                body.near.values().removeIf(n -> n.used < this.now - 4L * parts);
            }
            body.around = null;
            if (!body.asleep) {
                this.dip(body);
            }
        }
        this.busy = parts <= FEW || this.contacts.size() > HUGE;
        // A mountain that comes down shall not stop the game.
        final int steps = this.contacts.size() > HUGE ? Math.min(parts, FEW) : parts;
        for (int i = 0; i < steps; i++) {
            this.step(time / steps);
        }
    }

    private void dip(final Body body) {
        if (this.water == null) {
            return;
        }
        final double[] found = new double[body.middles.length / 3 * 4];
        int n = 0;
        final Vector3d p = new Vector3d();
        for (int i = 0; i < body.middles.length; i += 3) {
            body.turn.transform(body.middles[i], body.middles[i + 1], body.middles[i + 2], p);
            final double half = body.halves[i / 3], bottom = p.y + body.position.y - half, top = bottom + 2 * half;
            if (half <= 0) {
                continue;
            }
            final int x = (int) Math.floor(p.x + body.position.x), y = (int) Math.floor(bottom), z = (int) Math.floor(p.z + body.position.z);
            final double under = (this.water.at(x, y, z) ? Math.min(y + 1, top) - bottom : 0) + (top > y + 1 && this.water.at(x, y + 1, z) ? top - y - 1 : 0);
            if (under > 0) {
                found[n++] = p.x; found[n++] = p.y; found[n++] = p.z; found[n++] = under / (2 * half) * body.volumes[i / 3];
            }
        }
        body.wet = java.util.Arrays.copyOf(found, n);
    }

    private void lift(final Body body, final double h) {
        final double[] r = new double[3];
        for (int i = 0; i < body.wet.length; i += 4) {
            System.arraycopy(body.wet, i, r, 0, 3);
            final double part = body.wet[i + 3] * h;
            for (int axis = 0; axis < 3; axis++) {
                final double[] n = {axis == 0 ? 1 : 0, axis == 1 ? 1 : 0, axis == 2 ? 1 : 0};
                push(body, r, n, part * ((axis == 1 ? WATER * this.gravity : 0) - WATER_DRAG * speed(body, r, n)));
            }
        }
    }

    private void step(final double h) {
        boolean moving = false;
        for (final Body body : this.bodies) {
            if (body.asleep) {
                continue;
            }
            moving = true;
            body.velocity.y -= this.gravity * h;
            this.lift(body, h);
            body.velocity.mul(1 - 0.02 * h);
            body.spin.mul(1 - 0.05 * h);
            final double speed = body.velocity.length();
            if (speed > MAX_SPEED) {
                body.velocity.mul(MAX_SPEED / speed);
            }
        }
        this.contacts.clear();
        this.spare.clear();
        this.near.clear();
        for (final Body body : this.bodies) {
            body.others = 0;
        }
        this.now++;
        if (!moving) {
            return;
        }
        for (int i = 0; i < this.bodies.size(); i++) {
            final Body a = this.bodies.get(i);
            if (!a.asleep) {
                if (a.around == null) {
                    a.around = this.around(a, this.time); // it just woke up
                }
                this.touchTerrain(a);
            }
            for (int j = i + 1; j < this.bodies.size(); j++) {
                final Body b = this.bodies.get(j);
                if ((!a.asleep || !b.asleep) && a.position.distanceSquared(b.position) < (a.radius + b.radius) * (a.radius + b.radius)) {
                    final int from = this.contacts.size();
                    this.touch(a, b);
                    this.touch(b, a);
                    if (this.contacts.size() > from) {
                        a.others++;
                        b.others++;
                    }
                    if (this.contacts.size() - from > MANY) {
                        this.thin(from);
                    }
                }
            }
        }
        for (final Body body : this.bodies) {
            body.rustling = false;
            body.haste = body.velocity.length() + body.spin.length() * body.radius;
            body.limit = body.haste;
        }
        for (final Contact c : this.contacts) {
            this.prepare(c, h);
        }
        for (final Contact c : this.contacts) {
            this.resume(c);
            if (c.b != null) {
                c.a.limit = Math.max(c.a.limit, Math.max(c.rebound, c.b.haste));
                c.b.limit = Math.max(c.b.limit, Math.max(c.rebound, c.a.haste));
            }
            if (c.soft && !c.a.rustling && !c.a.asleep) {
                c.a.rustling = true;
                c.a.spin.mul(1 - this.drag * h);
            }
        }
        final int rounds = this.contacts.size() > HUGE ? ITERATIONS / 2 : ITERATIONS;
        for (int i = 0; i < rounds; i++) {
            for (final Contact c : this.contacts) {
                this.solve(c, h, true);
            }
        }
        for (final Body body : this.bodies) {
            if (!body.asleep) {
                body.move(h);
            }
        }
        // Once more without the push out of the ground, so that it does not turn into speed.
        for (int i = 0; i < 2; i++) {
            for (final Contact c : this.contacts) {
                this.solve(c, h, false);
            }
        }
        for (final Body body : this.bodies) {
            if (body.others > 0 && !body.asleep) {
                // Nothing gets faster than what hit it. Jammed parts would shoot out otherwise.
                final double fast = body.velocity.length() + body.spin.length() * body.radius;
                if (fast > body.limit + MAX_PARTING) {
                    body.velocity.mul((body.limit + MAX_PARTING) / fast);
                    body.spin.mul((body.limit + MAX_PARTING) / fast);
                }
            }
            if (body.others >= CROWD && !body.asleep && body.velocity.length() + body.spin.length() * Math.min(body.radius, 4) < CREEP) {
                body.velocity.mul(1 - STICK * h);
                body.spin.mul(1 - STICK * h);
            }
        }
        for (final Body body : this.bodies) {
            java.util.Arrays.fill(body.memory, 0);
        }
        for (final Near n : this.near) {
            java.util.Arrays.fill(n.memory, 0);
        }
        for (final Contact c : this.contacts) {
            if (c.ground != null && c.a.around != null && c.a.around.any(c.ground[0], c.ground[1], c.ground[2])) {
                final double breaks = c.a.around.stuff(c.ground[0], c.ground[1], c.ground[2]).breaks();
                if (c.impulse[0] > PRESSING * breaks * breaks * h) {
                    this.crushGround(c.a, c.ground);
                }
            }
            if (c.wall != null && c.impulse[0] > 0) {
                final boolean breaks = c.impulse[0] >= 0.999 * c.holds;
                this.blows.add(new Blow(c.a, c.wall[0], c.wall[1], c.wall[2], new Vector3d(-c.nx, -c.ny, -c.nz).mul(c.impulse[0]), breaks));
                if (breaks && c.a.around != null) {
                    c.a.around.clear(c.wall[0], c.wall[1], c.wall[2]);
                }
            }
            note(c);
            if (c.memory >= 0) {
                c.store[c.memory] = c.direction + 1;
                System.arraycopy(c.impulse, 0, c.store, c.memory + 1, 3);
            }
        }
        for (final Contact c : this.spare) {
            this.noteSpare(c);
        }
        for (final Body body : this.bodies) {
            if (body.asleep) {
                continue;
            }
            // Trembling does not count, only getting somewhere. The outermost corner counts, long bodies turn slowly but still move.
            if (body.position.distance(body.restPosition) + distance(body.turn, body.restTurn) * Math.min(body.radius, 4) < (body.others >= CROWD ? CALM : 1) * (this.busy && body.others > 0 ? HURRY : 1) * QUIET_SPEED * QUIET_TIME) {
                body.quiet += h;
            } else {
                body.quiet = 0;
                body.restPosition.set(body.position);
                body.restTurn.set(body.turn);
            }
            if (body.quiet > QUIET_TIME) {
                body.asleep = true;
                body.velocity.zero();
                body.spin.zero();
            }
        }
    }

    private static double distance(final Matrix3d a, final Matrix3d b) {
        final double x = a.m00 - b.m00, y = a.m01 - b.m01, z = a.m02 - b.m02, u = a.m10 - b.m10, v = a.m11 - b.m11, w = a.m12 - b.m12, r = a.m20 - b.m20, s = a.m21 - b.m21, t = a.m22 - b.m22;
        return Math.sqrt(x * x + y * y + z * z + u * u + v * v + w * w + r * r + s * s + t * t);
    }

    /** Which corners of body b are so close to body a that they could touch it before this is looked up again. */
    private Near near(final Body a, final Body b) {
        final Near found = a.near.computeIfAbsent(b, x -> new Near());
        final Vector3d at = a.turn.transformTranspose(b.position.sub(a.position, new Vector3d()));
        final Matrix3d turn = a.turn.transpose(new Matrix3d()).mul(b.turn);
        if (found.corners == null || at.distance(found.at) + distance(turn, found.turn) * Math.min(b.radius, at.length() + a.radius + MARGIN) > MARGIN) {
            found.at.set(at);
            found.turn.set(turn);
            final int[] before = found.corners == null ? new int[0] : found.corners;
            final int[] now = b.closeTo(a, turn, at.add(a.center, new Vector3d()), MARGIN + REACH);
            final int n = now.length;
            final double[] memory = new double[4 * n];
            for (int i = 0, k = 0; i < n; i++) {
                while (k < before.length && before[k] < now[i]) {
                    k++;
                }
                if (k < before.length && before[k] == now[i]) {
                    System.arraycopy(found.memory, 4 * k, memory, 4 * i, 4);
                }
            }
            found.corners = now;
            found.memory = memory;
        }
        if (found.used < this.now - 1) {
            java.util.Arrays.fill(found.memory, 0); // parted since
        }
        found.used = this.now;
        this.near.add(found);
        return found;
    }

    /**
     * Two parts that fit together like a puzzle touch at hundreds of corners. For those that push the same way the
     * outermost ones and the deepest do the same job.
     */
    private void thin(final int from) {
        final List<Contact> found = this.contacts.subList(from, this.contacts.size());
        final Body first = found.get(0).a;
        final List<Group> groups = new ArrayList<>();
        final List<Contact> kept = new ArrayList<>();
        for (final Contact c : found) {
            if (c.soft || c.memory < 0) {
                kept.add(c);
                continue;
            }
            final double sign = c.a == first ? 1 : -1;
            Group own = null;
            for (final Group g : groups) {
                final Contact o = g.all.get(0);
                if (sign * (o.a == first ? 1 : -1) * (o.nx * c.nx + o.ny * c.ny + o.nz * c.nz) > 0.98) {
                    own = g;
                    break;
                }
            }
            if (own == null) {
                own = new Group();
                own.near = (c.a == first ? c.a.near.get(c.b) : c.a.near.get(first));
                own.direction = c.direction;
                groups.add(own);
            }
            own.all.add(c);
            c.group = own;
        }
        for (final Group g : groups) {
            if (g.all.size() <= ENOUGH) {
                kept.addAll(g.all);
                continue;
            }
            final Contact o = g.all.get(0);
            final Vector3d n = new Vector3d(o.nx, o.ny, o.nz), t = Math.abs(o.nx) < 0.6 ? new Vector3d(1, 0, 0) : new Vector3d(0, 0, 1);
            t.fma(-t.dot(n), n).normalize();
            final Vector3d s = n.cross(t, new Vector3d());
            double deepest = -1;
            for (final Contact c : g.all) {
                deepest = Math.max(deepest, c.depth);
            }
            final Contact[] best = new Contact[ENOUGH];
            final double[] most = new double[ENOUGH];
            for (final Contact c : g.all) {
                final double x = c.ra[0] + c.a.position.x - first.position.x, y = c.ra[1] + c.a.position.y - first.position.y, z = c.ra[2] + c.a.position.z - first.position.z;
                final double u = x * t.x + y * t.y + z * t.z, v = x * s.x + y * s.y + z * s.z;
                // Rather the same ones as before, they know what they have to carry.
                final double base = 8 * (c.depth - deepest) + (c.store[c.memory] == c.direction + 1 ? 0.3 : 0);
                for (int k = 0; k < ENOUGH; k++) {
                    final double score = base + (k == 0 ? 8 * (c.depth - deepest) : k == 1 ? 0.9 * u + 0.44 * v : k == 2 ? 0.9 * v - 0.44 * u : k == 3 ? -0.9 * u - 0.44 * v : 0.44 * u - 0.9 * v);
                    if (best[k] == null || score > most[k]) {
                        best[k] = c;
                        most[k] = score;
                    }
                }
            }
            for (final Contact c : g.all) {
                boolean keep = false;
                for (final Contact k : best) {
                    keep |= k == c;
                }
                (keep ? kept : this.spare).add(c);
            }
        }
        found.clear();
        this.contacts.addAll(kept);
    }

    /** A contact that was left out takes part in the load all the same, see Fracture: there it gets its share. */
    private void noteSpare(final Contact c) {
        final Group g = c.group;
        if (g.force <= 0 || c.depth < -SLOP) {
            return;
        }
        if (g.near.tick != this.tick) {
            g.near.tick = this.tick;
            java.util.Arrays.fill(g.near.noted, 0);
        }
        // Once per tick is enough, unless the real blow comes later.
        if (g.force <= 1.5 * g.near.noted[g.direction] && g.all != null) {
            return;
        }
        g.near.noted[g.direction] = g.force;
        g.all.removeIf(o -> o.impulse != null && o.impulse[0] > 0 || o.depth < -SLOP);
        final double little = 1.0E-6 * g.force;
        for (final Contact o : g.all) {
            final Vector3d n = new Vector3d(o.nx, o.ny, o.nz);
            if (!o.a.asleep) {
                o.a.load(o.ra, n, little, new Vector3d(), o.b.id);
            }
            if (!o.b.asleep) {
                o.b.load(o.rb, n.negate(), little, new Vector3d(), o.a.id);
            }
        }
        g.force = 0;
    }

    /** Both bodies remember what they were pushed with, see Fracture. */
    private static void note(final Contact c) {
        final double force = c.impulse[0] * c.cushion;
        if (force <= 0) {
            return;
        }
        if (c.group != null) {
            c.group.force += force;
        }
        final Vector3d n = new Vector3d(c.nx, c.ny, c.nz);
        final double t = c.impulse[1] * c.cushion, s = c.impulse[2] * c.cushion;
        final Vector3d side = new Vector3d(t * c.axes[1][0] + s * c.axes[2][0], t * c.axes[1][1] + s * c.axes[2][1], t * c.axes[1][2] + s * c.axes[2][2]);
        if (!c.a.asleep) {
            c.a.load(c.ra, n, force, side, c.b == null ? 0 : c.b.id);
        }
        if (c.b != null && !c.b.asleep) {
            c.b.load(c.rb, n.negate(), force, side.negate(), c.a.id);
        }
    }

    /** Finds the way out for a point inside a cube, or the surfaces right next to a point outside. */
    private static void probe(final Solid solid, final double x, final double y, final double z, final Hit hit) {
        probe(solid, x, y, z, null, hit);
    }

    /** How much pushing in that direction moves a corner towards its own body. The other way would only drive it in deeper. */
    private static double back(final Vector3d inward, final int direction) {
        return inward == null ? 1 : inward.dot(DIRECTIONS[direction][0], DIRECTIONS[direction][1], DIRECTIONS[direction][2]);
    }

    /** @param inward from the corner to its body, or null */
    private static void probe(final Solid solid, final double x, final double y, final double z, final Vector3d inward, final Hit hit) {
        final int cx = (int) Math.floor(x), cy = (int) Math.floor(y), cz = (int) Math.floor(z);
        final double fx = x - cx, fy = y - cy, fz = z - cz;
        if (!solid.at(cx, cy, cz)) {
            if (inside(fx) && inside(fy) && inside(fz)) {
                return; // most of them are nowhere near anything
            }
            for (int d = 0; d < 6; d++) {
                final double gap = gap(d, fx, fy, fz);
                if (gap < REACH && back(inward, d ^ 1) > 0.3 && solid.at(cx + DIRECTIONS[d][0], cy + DIRECTIONS[d][1], cz + DIRECTIONS[d][2])) {
                    hit.accept(d ^ 1, Body.INSET - gap);
                }
            }
            return;
        }
        int best = 2;
        double depth = Double.MAX_VALUE, least = Double.MAX_VALUE;
        for (int far = 1; far <= 3 && depth == Double.MAX_VALUE; far++) {
            for (int d = 0; d < 6; d++) {
                final double way = gap(d, fx, fy, fz) + far - 1, back = back(inward, d);
                // Where two stones lie side by side below a third one, it is held up and not pushed aside.
                final double cost = way + SEAM * (1 - back);
                if (cost < least && back > BACKWARDS && !solid.at(cx + far * DIRECTIONS[d][0], cy + far * DIRECTIONS[d][1], cz + far * DIRECTIONS[d][2])) {
                    least = cost;
                    depth = way;
                    best = d;
                }
            }
        }
        if (inward == null || depth < Double.MAX_VALUE) {
            hit.accept(best, depth == Double.MAX_VALUE ? 1 : depth + Body.INSET);
        }
    }

    /** The same for the parts of cubes that are filled only partly. */
    private static void probeParts(final Solid terrain, final double x, final double y, final double z, final Hit hit) {
        final int cx = (int) Math.floor(x), cy = (int) Math.floor(y), cz = (int) Math.floor(z);
        for (int d = -1; d < 6; d++) {
            if (d >= 0 && gap(d, x - cx, y - cy, z - cz) >= REACH) {
                continue;
            }
            final int bx = d < 0 ? cx : cx + DIRECTIONS[d][0], by = d < 0 ? cy : cy + DIRECTIONS[d][1], bz = d < 0 ? cz : cz + DIRECTIONS[d][2];
            final double[][] parts = terrain.parts(bx, by, bz);
            if (parts == null) {
                continue;
            }
            final double fx = x - bx, fy = y - by, fz = z - bz;
            for (final double[] part : parts) {
                int outside = 0, face = -1, best = -1;
                double least = Double.MAX_VALUE, away = 0;
                for (int k = 0; k < 6; k++) {
                    // How far the point is inside of this side.
                    final double f = k < 2 ? fx : k < 4 ? fy : fz;
                    final double in = (k & 1) == 0 ? part[3 + k / 2] - f : f - part[k / 2];
                    if (in < 0) {
                        outside++;
                        face = k;
                        away = -in;
                    } else if (in < least && !Surroundings.filled(terrain, x + (in + 1.0E-4) * DIRECTIONS[k][0], y + (in + 1.0E-4) * DIRECTIONS[k][1], z + (in + 1.0E-4) * DIRECTIONS[k][2])) {
                        least = in;
                        best = k;
                    }
                }
                if (outside == 0) {
                    hit.accept(best < 0 ? 2 : best, best < 0 ? 0.1 : least + Body.INSET);
                } else if (outside == 1 && away < REACH) {
                    hit.accept(face, Body.INSET - away);
                }
            }
        }
    }

    private static boolean inside(final double f) {
        return f >= REACH && f <= 1 - REACH;
    }

    private static double gap(final int direction, final double fx, final double fy, final double fz) {
        final double f = direction < 2 ? fx : direction < 4 ? fy : fz;
        return (direction & 1) == 0 ? 1 - f : f;
    }

    private void touchTerrain(final Body a) {
        final Vector3d r = new Vector3d();
        for (int i = 0; i < a.corners.length; i += 3) {
            a.turn.transform(a.corners[i], a.corners[i + 1], a.corners[i + 2], r);
            final int memory = i / 3 * 4;
            if (a.gone(i / 3)) {
                continue;
            }
            final int soft = a.softCorner[i / 3] ? i / 3 : -1;
            final double px = r.x + a.position.x, py = r.y + a.position.y, pz = r.z + a.position.z;
            final Hit hit = (d, depth) -> this.meet(a, null, DIRECTIONS[d][0], DIRECTIONS[d][1], DIRECTIONS[d][2], depth, px, py, pz, memory, d, soft, null, -1, this.leaf(a, px, py, pz, d), a.memory);
            probe(a.around, px, py, pz, hit);
            probeParts(a.around, px, py, pz, hit);
        }
        // The other way round: edges of the terrain poking into the body between its corners.
        final double ex = this.extent(a, 0), ey = this.extent(a, 1), ez = this.extent(a, 2);
        final double[] edges = a.around.edges;
        final Vector3d p = new Vector3d();
        for (int i = 0; i < edges.length; i += 3) {
            final int x = (int) Math.floor(edges[i]), y = (int) Math.floor(edges[i + 1]), z = (int) Math.floor(edges[i + 2]);
            if (!a.around.any(x, y, z)) {
                continue; // broke a moment ago
            }
            if (Math.abs(edges[i] - a.position.x) < ex && Math.abs(edges[i + 1] - a.position.y) < ey && Math.abs(edges[i + 2] - a.position.z) < ez) {
                this.touchPoint(a, null, p.set(edges[i], edges[i + 1], edges[i + 2]), a.turn, -1, null, -1, null);
            }
        }
    }

    /** The soft cube of the terrain that pushes in that direction, or null. */
    private int[] leaf(final Body a, final double px, final double py, final double pz, final int d) {
        int x = (int) Math.floor(px), y = (int) Math.floor(py), z = (int) Math.floor(pz);
        if (!Surroundings.filled(a.around, px, py, pz)) {
            x -= DIRECTIONS[d][0];
            y -= DIRECTIONS[d][1];
            z -= DIRECTIONS[d][2];
        }
        return a.around.soft(x, y, z) ? new int[]{x, y, z} : null;
    }

    /** Copies the terrain the body can reach within this tick. */
    private Surroundings around(final Body a, final double time) {
        final double more = (a.velocity.length() + a.spin.length() * a.radius + this.gravity * time) * time + 0.2;
        final double x = this.extent(a, 0) + more, y = this.extent(a, 1) + more, z = this.extent(a, 2) + more;
        final Vector3d p = a.position;
        return new Surroundings(this.terrain, (int) Math.floor(p.x - x) - 1, (int) Math.floor(p.y - y) - 1, (int) Math.floor(p.z - z) - 1,
                (int) Math.floor(p.x + x) + 1, (int) Math.floor(p.y + y) + 1, (int) Math.floor(p.z + z) + 1);
    }
    private double extent(final Body a, final int axis) {
        double most = 0;
        final Vector3d row = a.turn.getRow(axis, new Vector3d());
        for (int i = 0; i < a.corners.length; i += 3) {
            most = Math.max(most, Math.abs(row.x * a.corners[i] + row.y * a.corners[i + 1] + row.z * a.corners[i + 2]));
        }
        return most + 0.1;
    }

    /** Corners of the other body inside this one. */
    private void touch(final Body a, final Body b) {
        final Vector3d p = new Vector3d();
        final Near close = this.near(a, b);
        final Vector3d inward = new Vector3d();
        for (int k = 0; k < close.corners.length; k++) {
            final int i = 3 * close.corners[k];
            b.turn.transform(b.points[i], b.points[i + 1], b.points[i + 2], p).add(b.position);
            if (p.distanceSquared(a.position) < a.radius * a.radius && !b.gone(i / 3)) {
                a.turn.transformTranspose(b.turn.transform(b.inward[i], b.inward[i + 1], b.inward[i + 2], inward));
                this.touchPoint(a, b, p, a.turn, b.softPoint(i / 3) ? i / 3 : -1, close.memory, 4 * k, inward.lengthSquared() > 0 ? inward : null);
            }
        }
    }

    /** A point of the terrain or of another body pushes body a away. */
    private void touchPoint(final Body a, final Body b, final Vector3d p, final Matrix3d turn, final int softB, final double[] store, final int memory, final Vector3d inward) {
        final Vector3d local = turn.transformTranspose(p.sub(a.position, new Vector3d())).add(a.center);
        final int x = (int) Math.floor(local.x), y = (int) Math.floor(local.y), z = (int) Math.floor(local.z);
        final int[] cube = a.soft(x, y, z) ? new int[]{x, y, z} : null;
        final Hit hit = (d, depth) -> {
            final Vector3d n = turn.transform(new Vector3d(-DIRECTIONS[d][0], -DIRECTIONS[d][1], -DIRECTIONS[d][2]));
            // From outside the touched cube is the neighbour in that direction.
            final int[] next = {x + DIRECTIONS[d ^ 1][0], y + DIRECTIONS[d ^ 1][1], z + DIRECTIONS[d ^ 1][2]};
            final int gx = (int) Math.floor(p.x), gy = (int) Math.floor(p.y), gz = (int) Math.floor(p.z);
            final int[] ground = b == null && a.around.soft(gx, gy, gz) ? new int[]{gx, gy, gz} : null;
            this.meet(a, b, n.x, n.y, n.z, depth, p.x, p.y, p.z, memory, d, -1, cube != null ? cube : !a.at(x, y, z) && a.soft(next[0], next[1], next[2]) ? next : null, softB, ground, store);
        };
        probe(a, local.x, local.y, local.z, inward, hit);
        if (a.partial) {
            probeParts(a, local.x, local.y, local.z, hit);
        }
    }

    /** Two surfaces meet: soft cubes break if it is fast, everything else is held back. */
    private void meet(final Body a, final Body b, final double nx, final double ny, final double nz, final double depth, final double x, final double y, final double z,
                      final int memory, final int direction, final int cornerA, final int[] cubeA, final int cornerB, final int[] ground, final double[] store) {
        if (ground != null && !a.around.any(ground[0], ground[1], ground[2])) {
            return;
        }
        if (ground != null || cornerA >= 0 || cubeA != null || cornerB >= 0) {
            final double[] n = {nx, ny, nz}, ra = {x - a.position.x, y - a.position.y, z - a.position.z};
            final double[] rb = b == null ? null : new double[]{x - b.position.x, y - b.position.y, z - b.position.z};
            final double speed = (b == null ? 0 : speed(b, rb, n)) - speed(a, ra, n);
            // A bed of hay saves even glass.
            final double feltA = speed <= a.frailest ? 0 : speed * (b != null ? touched(b, rb, -nx, -ny, -nz) : beneath(a, x, y, z, nx, ny, nz)).cushion();
            final double feltB = cornerB < 0 || speed <= b.frailest ? 0 : speed * touched(a, ra, nx, ny, nz).cushion();
            final int[] ownA = breaking(a, feltA <= a.frailest ? null : cubeA != null ? cubeA : cornerA >= 0 ? a.first(cornerA, new Vector3d(-nx, -ny, -nz)) : null, feltA);
            final int[] ownB = feltB <= 0 ? null : breaking(b, b.first(cornerB, new Vector3d(nx, ny, nz)), feltB);
            final boolean yields = ground != null && speed > a.around.stuff(ground[0], ground[1], ground[2]).breaks();
            if (yields || ownA != null || ownB != null) {
                // What breaks does not hold anything back, the next cube has to.
                if (depth + speed * this.time / 8 > 0) {
                    if (yields) {
                        this.crushGround(a, ground);
                    }
                    if (ownA != null) {
                        a.breakCube(ownA[0], ownA[1], ownA[2]);
                    }
                    if (ownB != null) {
                        b.breakCube(ownB[0], ownB[1], ownB[2]);
                    }
                }
                return;
            }
        }
        final Contact c = this.add(a, b, nx, ny, nz, b == null ? depth : depth - PLAY, x, y, z, memory, direction);
        c.ground = ground;
        c.store = store;
        c.soft = cornerA >= 0 || cubeA != null;
    }

    /** The cube, if it breaks at that speed. */
    private static int[] breaking(final Body body, final int[] cube, final double speed) {
        return cube != null && speed > body.stuff(cube[0], cube[1], cube[2]).breaks() ? cube : null;
    }

    /** What a body is made of where it is touched. The direction points into the body. */
    private static Stuff touched(final Body body, final double[] r, final double nx, final double ny, final double nz) {
        final Vector3d p = body.turn.transformTranspose(new Vector3d(r[0] + 0.1 * nx, r[1] + 0.1 * ny, r[2] + 0.1 * nz)).add(body.center);
        return body.stuff((int) Math.floor(p.x), (int) Math.floor(p.y), (int) Math.floor(p.z));
    }

    /** The same for the terrain below a point. The direction points away from it. */
    private static Stuff beneath(final Body a, final double x, final double y, final double z, final double nx, final double ny, final double nz) {
        return a.around.stuff((int) Math.floor(x - 0.1 * nx), (int) Math.floor(y - 0.1 * ny), (int) Math.floor(z - 0.1 * nz));
    }

    private void crushGround(final Body a, final int[] cube) {
        a.around.clear(cube[0], cube[1], cube[2]);
        this.broken.add(cube);
    }

    private Contact add(final Body a, final Body b, final double nx, final double ny, final double nz, final double depth,
                     final double x, final double y, final double z, final int memory, final int direction) {
        final Contact c = new Contact();
        c.a = a; c.b = b;
        c.nx = nx; c.ny = ny; c.nz = nz;
        c.depth = depth;
        c.ra[0] = x - a.position.x; c.ra[1] = y - a.position.y; c.ra[2] = z - a.position.z;
        if (b != null) {
            c.rb[0] = x - b.position.x; c.rb[1] = y - b.position.y; c.rb[2] = z - b.position.z;
            if (a.asleep || b.asleep) {
                final Body awake = a.asleep ? b : a;
                if (awake.velocity.length() + awake.spin.length() > 10 * QUIET_SPEED) {
                    a.wake();
                    b.wake();
                }
            }
        }
        c.memory = memory;
        c.direction = direction;
        this.contacts.add(c);
        return c;
    }

    private void prepare(final Contact c, final double h) {
        final Body a = c.a, b = c.b;
        final Stuff own = touched(a, c.ra, c.nx, c.ny, c.nz);
        final Stuff other = b != null ? touched(b, c.rb, -c.nx, -c.ny, -c.nz) : beneath(a, c.ra[0] + a.position.x, c.ra[1] + a.position.y, c.ra[2] + a.position.z, c.nx, c.ny, c.nz);
        // Ice is slippery whatever lies on it, honey sticks to everything.
        c.grip = Math.max(own.grip(), other.grip()) > 1 ? Math.max(own.grip(), other.grip()) : Math.min(own.grip(), other.grip());
        c.bounce = Math.max(own.bounce(), other.bounce());
        c.cushion = Math.min(own.cushion(), other.cushion());
        c.axes = new double[3][3];
        c.weight = new double[3];
        c.impulse = new double[3];
        final Vector3d n = new Vector3d(c.nx, c.ny, c.nz);
        final Vector3d t = Math.abs(c.nx) < 0.6 ? new Vector3d(1, 0, 0) : new Vector3d(0, 0, 1);
        t.fma(-t.dot(n), n).normalize();
        final Vector3d s = n.cross(t, new Vector3d());
        final Vector3d[] all = {n, t, s};
        for (int i = 0; i < 3; i++) {
            c.axes[i][0] = all[i].x; c.axes[i][1] = all[i].y; c.axes[i][2] = all[i].z;
            c.weight[i] = 1 / (give(c.a, c.ra, all[i]) + (c.b == null ? 0 : give(c.b, c.rb, all[i])));
        }
        final double speed = c.bounce > 0 ? -speed(c, 0) : 0;
        c.rebound = speed > BOUNCING && c.depth + speed * h > 0 ? c.bounce * speed : 0;
        if (b == null && this.ram > 0 && a.mass >= RAM_MASS && c.ground == null) {
            final double fast = -speed(c, 0);
            this.strike(c, other, fast > RAM_SPEED && c.depth + fast * h > 0);
        }
    }

    private void strike(final Contact c, final Stuff stuff, final boolean hard) {
        final Surroundings around = c.a.around;
        final int x = (int) Math.floor(c.ra[0] + c.a.position.x - 0.1 * c.nx), y = (int) Math.floor(c.ra[1] + c.a.position.y - 0.1 * c.ny), z = (int) Math.floor(c.ra[2] + c.a.position.z - 0.1 * c.nz);
        if (!around.any(x, y, z)) {
            return;
        }
        final double ax = Math.abs(c.nx), ay = Math.abs(c.ny), az = Math.abs(c.nz);
        final int dx = ax >= ay && ax >= az ? (int) -Math.signum(c.nx) : 0, dy = dx == 0 && ay >= az ? (int) -Math.signum(c.ny) : 0, dz = dx == 0 && dy == 0 ? (int) -Math.signum(c.nz) : 0;
        for (int k = 1; k <= WALL; k++) {
            if (!around.any(x + k * dx, y + k * dy, z + k * dz)) {
                c.wall = new int[]{x, y, z};
                c.holds = !hard || stuff.strength() >= Stuff.UNBREAKABLE ? Double.MAX_VALUE : this.ram * stuff.strength();
                return;
            }
        }
    }

    /** Starts with what held the body in the step before. */
    private void resume(final Contact c) {
        if (c.memory >= 0 && c.store[c.memory] == c.direction + 1) {
            for (int i = 0; i < 3; i++) {
                c.impulse[i] = (c.b == null ? 1 : KEPT) * c.store[c.memory + 1 + i];
                this.push(c, i, c.impulse[i]);
            }
        }
    }

    /** How easily a body gives way at that point. */
    private static double give(final Body body, final double[] r, final Vector3d axis) {
        if (body.asleep) {
            return 0;
        }
        final Vector3d arm = new Vector3d(r[0], r[1], r[2]).cross(axis);
        return 1 / body.mass + arm.dot(body.inverseInertia.transform(arm, new Vector3d()));
    }

    private void solve(final Contact c, final double h, final boolean push) {
        final double wanted = c.rebound > 0 ? c.rebound : c.depth < 0 ? c.depth / h : push ? Math.min(c.b == null ? MAX_PUSH : MAX_PARTING, 0.2 / h * Math.max(0, c.depth - SLOP)) : 0;
        double normal = Math.max(0, c.impulse[0] - c.weight[0] * (speed(c, 0) - wanted));
        if (c.wall != null) {
            normal = Math.min(normal, c.holds);
        }
        this.push(c, 0, normal - c.impulse[0]);
        c.impulse[0] = normal;
        final double limit = this.friction * c.grip * normal;
        final double t = c.impulse[1] - c.weight[1] * speed(c, 1), s = c.impulse[2] - c.weight[2] * speed(c, 2);
        final double size = Math.sqrt(t * t + s * s), scale = size > limit ? limit / size : 1;
        this.push(c, 1, t * scale - c.impulse[1]);
        this.push(c, 2, s * scale - c.impulse[2]);
        c.impulse[1] = t * scale;
        c.impulse[2] = s * scale;
    }

    private static double speed(final Contact c, final int axis) {
        return speed(c.a, c.ra, c.axes[axis]) - (c.b == null ? 0 : speed(c.b, c.rb, c.axes[axis]));
    }

    private static double speed(final Body b, final double[] r, final double[] n) {
        final Vector3d v = b.velocity, w = b.spin;
        return n[0] * (v.x + w.y * r[2] - w.z * r[1]) + n[1] * (v.y + w.z * r[0] - w.x * r[2]) + n[2] * (v.z + w.x * r[1] - w.y * r[0]);
    }

    private void push(final Contact c, final int axis, final double impulse) {
        push(c.a, c.ra, c.axes[axis], impulse);
        if (c.b != null) {
            push(c.b, c.rb, c.axes[axis], -impulse);
        }
    }

    private static void push(final Body b, final double[] r, final double[] n, final double impulse) {
        if (b.asleep || impulse == 0) {
            return;
        }
        final double m = impulse / b.mass;
        b.velocity.add(n[0] * m, n[1] * m, n[2] * m);
        final double x = (r[1] * n[2] - r[2] * n[1]) * impulse, y = (r[2] * n[0] - r[0] * n[2]) * impulse, z = (r[0] * n[1] - r[1] * n[0]) * impulse;
        final Matrix3d i = b.inverseInertia;
        b.spin.add(i.m00 * x + i.m10 * y + i.m20 * z, i.m01 * x + i.m11 * y + i.m21 * z, i.m02 * x + i.m12 * y + i.m22 * z);
    }
}
