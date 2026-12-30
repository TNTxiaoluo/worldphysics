package dev.worldphysics;

import com.google.common.collect.MapMaker;
import net.minecraft.block.state.IBlockState;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/** The boxes one bumps into, relative to the block. In this version of the game fences and the like need to see their neighbours for it. */
final class Shapes {
    static final List<AxisAlignedBB> NONE = Collections.emptyList();
    static final double[][] FULL = {}, EMPTY = {};
    private static final AxisAlignedBB AROUND = new AxisAlignedBB(-1, -1, -1, 2, 3, 2);
    /** Of blocks that look the same everywhere. */
    private static final Map<IBlockState, List<AxisAlignedBB>> FIXED = new MapMaker().weakKeys().makeMap();
    private static final Map<List<AxisAlignedBB>, double[][]> PARTS = new MapMaker().weakKeys().makeMap();

    private Shapes() {
    }

    static List<AxisAlignedBB> of(final World world, final BlockPos pos, final IBlockState state) {
        final List<AxisAlignedBB> known = FIXED.get(state);
        if (known != null) {
            return known;
        }
        final Kind kind = Kind.of(state);
        if (kind.air || kind.liquid) {
            return NONE;
        }
        final List<AxisAlignedBB> found = new ArrayList<>(2);
        try {
            state.addCollisionBoxToList(world, pos, AROUND.offset(pos), found, null, false);
        } catch (final RuntimeException e) {
            WorldPhysics.LOGGER.debug("{} does not say what shape it has", state, e);
            found.clear();
            if (state.getMaterial().blocksMovement()) {
                found.add(new AxisAlignedBB(pos));
            }
        }
        // A thin layer of snow has a box without height.
        found.removeIf(box -> box == null || box.maxX - box.minX < 1.0E-4 || box.maxY - box.minY < 1.0E-4 || box.maxZ - box.minZ < 1.0E-4);
        for (int i = 0; i < found.size(); i++) {
            found.set(i, found.get(i).offset(-pos.getX(), -pos.getY(), -pos.getZ()));
        }
        final List<AxisAlignedBB> result = found.isEmpty() ? NONE : found;
        if (state.isFullCube() || state.getBlock() instanceof SlantedBlock || found.isEmpty() && !state.getMaterial().blocksMovement()) {
            FIXED.put(state, result);
        }
        return result;
    }

    /** The same for the physics: every box as six numbers, or FULL or EMPTY. */
    static double[][] parts(final List<AxisAlignedBB> boxes) {
        if (boxes.isEmpty()) {
            return EMPTY;
        }
        double[][] parts = PARTS.get(boxes);
        if (parts == null) {
            parts = new double[boxes.size()][];
            for (int i = 0; i < parts.length; i++) {
                final AxisAlignedBB b = boxes.get(i);
                parts[i] = new double[]{Math.max(0, b.minX), Math.max(0, b.minY), Math.max(0, b.minZ), Math.min(1, b.maxX), Math.min(1, b.maxY), Math.min(1, b.maxZ)};
            }
            final double[] p = parts[0];
            // Coordinates far from the middle of the world leave tiny errors.
            if (parts.length == 1 && p[0] < 1.0E-6 && p[1] < 1.0E-6 && p[2] < 1.0E-6 && p[3] > 1 - 1.0E-6 && p[4] > 1 - 1.0E-6 && p[5] > 1 - 1.0E-6) {
                parts = FULL;
            }
            PARTS.put(boxes, parts);
        }
        return parts;
    }

    static boolean isFull(final World world, final BlockPos pos, final IBlockState state) {
        return parts(of(world, pos, state)) == FULL;
    }

    static double volume(final List<AxisAlignedBB> boxes) {
        double volume = 0;
        for (final AxisAlignedBB b : boxes) {
            volume += (b.maxX - b.minX) * (Math.min(1, b.maxY) - b.minY) * (b.maxZ - b.minZ);
        }
        return volume;
    }

    static boolean contains(final List<AxisAlignedBB> boxes, final double x, final double y, final double z) {
        for (final AxisAlignedBB b : boxes) {
            if (x >= b.minX && x < b.maxX && y >= b.minY && y < b.maxY && z >= b.minZ && z < b.maxZ) {
                return true;
            }
        }
        return false;
    }
}
