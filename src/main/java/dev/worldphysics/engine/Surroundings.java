package dev.worldphysics.engine;

import java.util.Arrays;

/** A copy of the terrain around a body for one tick, because it is asked for the same places over and over. */
final class Surroundings implements Solid {
    private static final int[][] DIRECTIONS = {{1, 0, 0}, {-1, 0, 0}, {0, 1, 0}, {0, -1, 0}, {0, 0, 1}, {0, 0, -1}};
    private final Solid terrain;
    private final int x0, y0, z0, sx, sy, sz;
    private final boolean[] full;
    private final double[][][] parts;
    private final Stuff[] stuff;
    /** Points on the edges of the terrain, x, y, z each. */
    final double[] edges;

    Surroundings(final Solid terrain, final int x0, final int y0, final int z0, final int x1, final int y1, final int z1) {
        this.terrain = terrain;
        this.x0 = x0; this.y0 = y0; this.z0 = z0;
        this.sx = x1 - x0 + 1; this.sy = y1 - y0 + 1; this.sz = z1 - z0 + 1;
        this.full = new boolean[this.sx * this.sy * this.sz];
        this.parts = new double[this.full.length][][];
        this.stuff = new Stuff[this.full.length];
        for (int x = x0, i = 0; x <= x1; x++) {
            for (int y = y0; y <= y1; y++) {
                for (int z = z0; z <= z1; z++, i++) {
                    this.full[i] = terrain.at(x, y, z);
                    this.parts[i] = this.full[i] ? null : terrain.parts(x, y, z);
                }
            }
        }
        double[] found = new double[192];
        int n = 0;
        for (int x = x0 + 1; x < x1; x++) {
            for (int y = y0 + 1; y < y1; y++) {
                for (int z = z0 + 1; z < z1; z++) {
                    if (found.length < n + 3 * 36) {
                        found = Arrays.copyOf(found, 2 * found.length);
                    }
                    if (this.at(x, y, z)) {
                        n = this.cube(found, n, x, y, z);
                        continue;
                    }
                    final double[][] some = this.parts(x, y, z);
                    if (some != null) {
                        found = Arrays.copyOf(found, Math.max(found.length, n + 36 * some.length));
                        n = part(found, n, some, x, y, z);
                    }
                }
            }
        }
        this.edges = Arrays.copyOf(found, n);
    }

    private int index(final int x, final int y, final int z) {
        final int dx = x - this.x0, dy = y - this.y0, dz = z - this.z0;
        return dx < 0 || dy < 0 || dz < 0 || dx >= this.sx || dy >= this.sy || dz >= this.sz ? -1 : (dx * this.sy + dy) * this.sz + dz;
    }

    @Override
    public boolean at(final int x, final int y, final int z) {
        final int i = this.index(x, y, z);
        return i < 0 ? this.terrain.at(x, y, z) : this.full[i];
    }

    @Override
    public double[][] parts(final int x, final int y, final int z) {
        final int i = this.index(x, y, z);
        return i < 0 ? this.terrain.parts(x, y, z) : this.parts[i];
    }

    @Override
    public Stuff stuff(final int x, final int y, final int z) {
        final int i = this.index(x, y, z);
        if (i < 0) {
            return this.terrain.stuff(x, y, z);
        }
        if (this.stuff[i] == null) {
            this.stuff[i] = this.terrain.stuff(x, y, z);
        }
        return this.stuff[i];
    }

    /** Whether anything is there. */
    boolean any(final int x, final int y, final int z) {
        return this.at(x, y, z) || this.parts(x, y, z) != null;
    }

    /** Whether something is there that breaks when it is hit. */
    boolean soft(final int x, final int y, final int z) {
        return this.any(x, y, z) && this.stuff(x, y, z).breaks() > 0;
    }

    /** Forgets a cube that just broke. */
    void clear(final int x, final int y, final int z) {
        final int i = this.index(x, y, z);
        if (i >= 0) {
            this.full[i] = false;
            this.parts[i] = null;
        }
    }

    private int cube(final double[] found, final int start, final int x, final int y, final int z) {
        int n = start;
        for (int d = 0; d < 6; d++) {
            final int[] u = DIRECTIONS[d];
            if (this.at(x + u[0], y + u[1], z + u[2])) {
                continue;
            }
            for (int e = (d | 1) + 1; e < 6; e++) {
                final int[] v = DIRECTIONS[e];
                if (this.at(x + v[0], y + v[1], z + v[2]) || this.at(x + u[0] + v[0], y + u[1] + v[1], z + u[2] + v[2])) {
                    continue;
                }
                final int along = 3 - d / 2 - e / 2;
                final double side = 0.5 - Body.INSET;
                for (int k = -1; k <= 1; k++, n += 3) {
                    found[n] = x + 0.5 + side * (u[0] + v[0]);
                    found[n + 1] = y + 0.5 + side * (u[1] + v[1]);
                    found[n + 2] = z + 0.5 + side * (u[2] + v[2]);
                    found[n + along] += k * side;
                }
            }
        }
        return n;
    }

    /** Points on the edges of a cube that is filled only partly. */
    static int part(final double[] found, final int start, final double[][] parts, final int x, final int y, final int z) {
        int n = start;
        for (final double[] part : parts) {
            final double[] size = {part[3] - part[0], part[4] - part[1], part[5] - part[2]};
            final int along = size[0] >= size[1] && size[0] >= size[2] ? 0 : size[2] >= size[1] ? 2 : 1;
            for (int k = 0; k < 12; k++) {
                final double[] p = new double[3];
                for (int axis = 0, side = 0; axis < 3; axis++) {
                    final double share = axis == along ? (k >> 2) / 2.0 : k >> side++ & 1;
                    p[axis] = part[axis] + share * size[axis] + (share == 0 ? 1 : share == 1 ? -1 : 0) * Math.min(Body.INSET, size[axis] / 2);
                }
                final double r = 2 * Body.INSET;
                // Skip what other parts surround.
                if (!filled(parts, p[0] - r, p[1] + r, p[2]) || !filled(parts, p[0] + r, p[1] + r, p[2]) || !filled(parts, p[0], p[1] + r, p[2] - r) || !filled(parts, p[0], p[1] + r, p[2] + r)) {
                    found[n++] = x + p[0];
                    found[n++] = y + p[1];
                    found[n++] = z + p[2];
                }
            }
        }
        return n;
    }

    /** Whether that point is inside of something. */
    static boolean filled(final Solid solid, final double x, final double y, final double z) {
        final int cx = (int) Math.floor(x), cy = (int) Math.floor(y), cz = (int) Math.floor(z);
        if (solid.at(cx, cy, cz)) {
            return true;
        }
        final double[][] parts = solid.parts(cx, cy, cz);
        return parts != null && filled(parts, x - cx, y - cy, z - cz);
    }

    static boolean filled(final double[][] parts, final double x, final double y, final double z) {
        for (final double[] p : parts) {
            if (x > p[0] && y > p[1] && z > p[2] && x < p[3] && y < p[4] && z < p[5]) {
                return true;
            }
        }
        return false;
    }
}
