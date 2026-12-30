package dev.worldphysics.engine;

/**
 * What a cube is made of.
 *
 * @param parts    the boxes that fill it, from x, y, z to x, y, z, each from 0 to 1, or null if it is filled entirely
 * @param ghost    only weighs something, like a torch
 * @param breaks   speed in blocks per second at which it breaks when it hits something, 0 for never
 * @param shock    the same for a blow that reaches it through the rest of the body
 * @param grip     friction compared to ordinary blocks; above 1 it is sticky
 * @param bounce   share of the speed it throws back
 * @param cushion  share of a blow it lets through
 * @param strength bending moment that one cube of it stands
 * @param branch   holds on to its like diagonally too
 */
public final class Stuff {
    private final double mass;
    private final double[][] parts;
    private final boolean ghost;
    private final double breaks;
    private final double shock;
    private final double grip;
    private final double bounce;
    private final double cushion;
    private final double strength;
    private final boolean branch;

    public Stuff(final double mass, final double[][] parts, final boolean ghost, final double breaks, final double shock, final double grip, final double bounce, final double cushion, final double strength, final boolean branch) {
        this.mass = mass;
        this.parts = parts;
        this.ghost = ghost;
        this.breaks = breaks;
        this.shock = shock;
        this.grip = grip;
        this.bounce = bounce;
        this.cushion = cushion;
        this.strength = strength;
        this.branch = branch;
    }

    public double mass() {
        return this.mass;
    }

    public double[][] parts() {
        return this.parts;
    }

    public boolean ghost() {
        return this.ghost;
    }

    public double breaks() {
        return this.breaks;
    }

    public double shock() {
        return this.shock;
    }

    public double grip() {
        return this.grip;
    }

    public double bounce() {
        return this.bounce;
    }

    public double cushion() {
        return this.cushion;
    }

    public double strength() {
        return this.strength;
    }

    public boolean branch() {
        return this.branch;
    }

    static double clamp(final double value, final double least, final double most) {
        return Math.min(most, Math.max(least, value));
    }

    public static final double UNBREAKABLE = 1.0E9;
    public static final Stuff PLAIN = of(1);

    public static Stuff of(final double mass) {
        return new Stuff(mass, null, false, 0, 0, 1, 0, 1, UNBREAKABLE, false);
    }

    Stuff solid() {
        return new Stuff(this.mass, null, false, 0, 0, this.grip, this.bounce, this.cushion, this.strength, this.branch);
    }

    double volume() {
        if (this.ghost) {
            return 0;
        }
        if (this.parts == null) {
            return 1;
        }
        double volume = 0;
        for (final double[] p : this.parts) {
            volume += (p[3] - p[0]) * (p[4] - p[1]) * (p[5] - p[2]);
        }
        return Stuff.clamp(volume, 0.001, 1);
    }

    /** Where its middle is, from 0 to 1. */
    double[] middle() {
        final double[] m = new double[3];
        double volume = 0;
        if (this.parts != null) {
            for (final double[] p : this.parts) {
                final double v = (p[3] - p[0]) * (p[4] - p[1]) * (p[5] - p[2]);
                volume += v;
                for (int i = 0; i < 3; i++) {
                    m[i] += v * (p[i] + p[i + 3]) / 2;
                }
            }
        }
        return volume <= 0 ? new double[]{0.5, 0.5, 0.5} : new double[]{m[0] / volume, m[1] / volume, m[2] / volume};
    }
}