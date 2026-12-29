package dev.worldphysics.engine;

/** Tells which places are filled. */
@FunctionalInterface
public interface Solid {
    /** Whether the whole cube there is filled. */
    boolean at(int x, int y, int z);

    /** What the cube there is made of. */
    default Stuff stuff(final int x, final int y, final int z) {
        return Stuff.PLAIN;
    }

    /** What is in a cube that is filled only partly: from x, y, z to x, y, z, each from 0 to 1. Null for all other cubes. */
    default double[][] parts(final int x, final int y, final int z) {
        return null;
    }
}
