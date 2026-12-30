package dev.worldphysics;

import dev.worldphysics.joml.Vector3d;
import net.minecraft.block.state.IBlockState;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;

import java.util.List;

/** Works out whether what is left of a notched block can still hold the blocks that depend on it. */
final class Balance {
    /** Mass times distance that a beam holds with one, two and more quarters gone. A log weighs 0.5. */
    private static final double[] BEAM = {6, 1.5, 0.3};

    private Balance() {
    }

    /**
     * @param carried the blocks standing on an upright notch
     * @return the horizontal direction in which they tip over, or null if they stay
     */
    static Vector3d tips(final World world, final BlockPos notch, final List<BlockPos> carried) {
        double minX = Double.MAX_VALUE, minZ = Double.MAX_VALUE, maxX = -Double.MAX_VALUE, maxZ = -Double.MAX_VALUE;
        double total = 0, x = 0, z = 0;
        for (final BlockPos pos : carried) {
            final double mass = Masses.at(world, pos);
            total += mass;
            x += mass * (pos.getX() + 0.5);
            z += mass * (pos.getZ() + 0.5);
            if (pos.getY() != notch.getY() + 1) {
                continue;
            }
            final IBlockState below = world.getBlockState(pos.down());
            if (below.getBlock() instanceof SlantedBlock && ((SlantedBlock) below.getBlock()).axis == EnumFacing.Axis.Y && !SlantedBlock.severed(below)) {
                final double[] rest = SlantedBlock.rest(below);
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
        final Vector3d lean = new Vector3d(x - Masses.clamp(x, minX, maxX), 0, z - Masses.clamp(z, minZ, maxZ));
        // The fibres that are left hold a little against leaning.
        final double hold = 0.1 + 0.1 * (4 - SlantedBlock.total(world.getBlockState(notch)));
        return lean.length() > hold ? lean.normalize() : null;
    }

    /** Whether a notch in a lying beam breaks under what hangs on its free end. */
    static boolean snaps(final World world, final BlockPos notch, final List<BlockPos> carried) {
        final IBlockState state = world.getBlockState(notch);
        final EnumFacing.Axis axis = ((SlantedBlock) state.getBlock()).axis;
        double load = 0;
        for (final BlockPos pos : carried) {
            load += Masses.at(world, pos) * Math.abs(along(pos, axis) - along(notch, axis));
        }
        return load > BEAM[Math.min(SlantedBlock.total(state), 3) - 1];
    }

    static int along(final BlockPos pos, final EnumFacing.Axis axis) {
        return axis == EnumFacing.Axis.X ? pos.getX() : axis == EnumFacing.Axis.Y ? pos.getY() : pos.getZ();
    }
}
