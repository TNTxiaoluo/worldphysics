package dev.worldphysics;

/**
 * Marks block changes the world makes by itself: flowing fluids, chunk generation and random ticks. They must not
 * trigger a collapse. Lava meeting water, for example, keeps creating blocks that float in the lava, and each one
 * taken away would immediately be replaced by the next.
 * <p>
 * Only used on the server thread.
 */
public final class NaturalChanges {
    private static int depth;

    public static void begin() {
        depth++;
    }

    public static void end() {
        depth--;
    }

    static boolean active() {
        return depth > 0;
    }

    private NaturalChanges() {
    }
}