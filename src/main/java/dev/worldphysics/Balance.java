package dev.worldphysics;

import dev.ryanhcode.sable.physics.config.block_properties.PhysicsBlockPropertyHelper;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3d;

import java.util.List;

/** Works out whether what is left of a notched block can still hold the blocks that depend on it. */
final class Balance {
    /** Mass times distance that a beam holds with one, two and more quarters gone. A log weighs 0.5. */
    private static final double[] BEAM = {6, 1.5, 0.3};

    private Balance() {
    }

    static double mass(final ServerLevel level, final BlockPos pos) {
        final BlockState state = level.getBlockState(pos);
        if (state.getBlock() instanceof NotchedLogBlock) {
            final BlockState whole = state.getBlock() instanceof SlantedBlock ? SlantedBlock.source(level, pos)
                    : ((NotchedLogBlock) state.getBlock()).log().defaultBlockState();
            return PhysicsBlockPropertyHelper.getMass(level, pos, whole) * (4 - NotchedLogBlock.total(state)) / 4;
        }
        return PhysicsBlockPropertyHelper.getMass(level, pos, state);
    }

    /**
     * @param carried the blocks standing on an upright notch
     * @return the horizontal direction in which they tip over, or null if they stay
     */
    static @Nullable Vector3d tips(final ServerLevel level, final BlockPos notch, final List<BlockPos> carried) {
        double minX = Double.MAX_VALUE, minZ = Double.MAX_VALUE, maxX = -Double.MAX_VALUE, maxZ = -Double.MAX_VALUE;
        double total = 0, x = 0, z = 0;
        for (final BlockPos pos : carried) {
            final double mass = mass(level, pos);
            total += mass;
            x += mass * (pos.getX() + 0.5);
            z += mass * (pos.getZ() + 0.5);
            if (pos.getY() != notch.getY() + 1) {
                continue;
            }
            final BlockState below = level.getBlockState(pos.below());
            if (below.getBlock() instanceof NotchedLogBlock && below.getValue(NotchedLogBlock.AXIS) == Direction.Axis.Y && !NotchedLogBlock.severed(below)) {
                final double[] rest = NotchedLogBlock.rest(below);
                minX = Math.min(minX, pos.getX() + rest[0]);
                maxX = Math.max(maxX, pos.getX() + rest[1]);
                minZ = Math.min(minZ, pos.getZ() + rest[2]);
                maxZ = Math.max(maxZ, pos.getZ() + rest[3]);
            }
        }
        if (total <= 0 || minX > maxX) {
            return null;
        }
        x /= total;
        z /= total;
        final Vector3d lean = new Vector3d(x - Math.clamp(x, minX, maxX), 0, z - Math.clamp(z, minZ, maxZ));
        // The fibres that are left hold a little against leaning.
        final double hold = 0.1 + 0.1 * (4 - NotchedLogBlock.total(level.getBlockState(notch)));
        return lean.length() > hold ? lean.normalize() : null;
    }

    /** Whether a notch in a lying beam breaks under what hangs on its free end. */
    static boolean snaps(final ServerLevel level, final BlockPos notch, final List<BlockPos> carried) {
        final BlockState state = level.getBlockState(notch);
        final Direction.Axis axis = state.getValue(NotchedLogBlock.AXIS);
        double load = 0;
        for (final BlockPos pos : carried) {
            load += mass(level, pos) * Math.abs(pos.get(axis) - notch.get(axis));
        }
        return load > BEAM[Math.min(NotchedLogBlock.total(state), 3) - 1];
    }
}
