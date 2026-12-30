package dev.worldphysics;

/**
 * Marks block changes the world makes by itself: flowing water, new terrain and random ticks. They must not
 * trigger a collapse. Lava meeting water, for example, keeps creating blocks that float in the lava, and each one
 * taken away would immediately be replaced by the next.
 * <p>
 * Only used on the server thread.
 */
final class NaturalChanges {
    private static int depth;

    private NaturalChanges() {
    }

    static void begin() {
        depth++;
    }

    static void end() {
        depth--;
    }

    /** At the beginning of a tick, in case something failed in between. */
    static void reset() {
        depth = 0;
    }

    static boolean active() {
        return depth > 0;
    }
}
