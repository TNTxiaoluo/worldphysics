package dev.worldphysics;

import net.minecraft.block.state.IBlockState;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;

import java.util.List;

/** How heavy blocks are. A cube of water would weigh about 1, wood half of that, solid rock twice as much and metal four times. */
final class Masses {
    private Masses() {
    }

    static double clamp(final double value, final double least, final double most) {
        return Math.min(most, Math.max(least, value));
    }

    /** @param source the original block of a cut one, or null */
    static double of(final IBlockState state, final IBlockState source, final List<AxisAlignedBB> boxes) {
        if (state.getBlock() instanceof SlantedBlock) {
            return (source != null ? Kind.of(source).density : 1) * Math.max(0.25, (4 - SlantedBlock.total(state)) / 4.0);
        }
        return Kind.of(state).density * clamp(Shapes.volume(boxes), 0.05, 1);
    }

    static double at(final World world, final BlockPos pos) {
        final IBlockState state = world.getBlockState(pos);
        return of(state, SlantedBlock.source(world, pos, state), Shapes.of(world, pos, state));
    }
}
