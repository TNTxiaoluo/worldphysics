package dev.worldphysics;

import com.google.common.collect.MapMaker;
import dev.worldphysics.engine.Stuff;
import net.minecraft.block.Block;
import net.minecraft.block.BlockBed;
import net.minecraft.block.BlockHay;
import net.minecraft.block.BlockSlime;
import net.minecraft.block.BlockSnow;
import net.minecraft.block.BlockSnowBlock;
import net.minecraft.block.material.Material;
import net.minecraft.block.state.IBlockState;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;

import java.util.List;
import java.util.Map;

/** What blocks are like for the physics: shape, weight, strength, how slippery, how bouncy, how fragile. */
final class Materials {
    /** Blocks per second. Leaves of standing trees give way sooner, so that trees do not stay hanging in their neighbours. */
    private static final double LEAVES = 4, STANDING_LEAVES = 1.5, GLASS = 3.5;
    private static final double SLIPPERY = 0.97;
    private static final Map<IBlockState, Stuff> FALLEN = new MapMaker().weakKeys().makeMap(), STANDING = new MapMaker().weakKeys().makeMap();

    private Materials() {
    }

    /** @param source the original block of a cut one, or null */
    static Stuff of(final IBlockState state, final IBlockState source, final List<AxisAlignedBB> boxes) {
        if (source != null || Shapes.parts(boxes) != Shapes.FULL) {
            return make(state, source, boxes, false);
        }
        Stuff stuff = FALLEN.get(state);
        if (stuff == null) {
            stuff = make(state, null, boxes, false);
            FALLEN.put(state, stuff);
        }
        return stuff;
    }

    static Stuff standing(final World world, final BlockPos pos, final IBlockState state) {
        Stuff stuff = STANDING.get(state);
        if (stuff == null) {
            stuff = make(state, SlantedBlock.source(world, pos, state), Shapes.of(world, pos, state), true);
            STANDING.put(state, stuff);
        }
        return stuff;
    }

    private static Stuff make(final IBlockState state, final IBlockState source, final List<AxisAlignedBB> boxes, final boolean standing) {
        final IBlockState real = source != null ? source : state;
        final Kind kind = Kind.of(real), own = Kind.of(state);
        final Block block = real.getBlock();
        final double breaks = own.natural ? standing ? STANDING_LEAVES : LEAVES : kind.fragile ? GLASS : 0;
        double grip = 1, bounce = 0, cushion = 1;
        if (block instanceof BlockSlime) {
            grip = 1.5;
            bounce = 0.8;
            cushion = 0.25;
        } else if (block instanceof BlockBed) {
            bounce = 0.5;
            cushion = 0.4;
        } else if (block instanceof BlockHay) {
            cushion = 0.25;
        } else if (real.getMaterial() == Material.CLOTH || block instanceof BlockSnow || block instanceof BlockSnowBlock) {
            cushion = 0.4;
        } else if (block.slipperiness >= SLIPPERY) {
            grip = 0.06;
        } else if (kind.glass) {
            grip = 0.6;
        } else if (kind.storage) {
            grip = 0.7;
        }
        final double[][] shape = Shapes.parts(boxes);
        final boolean ghost = shape == Shapes.EMPTY;
        // A trunk splinters before a crown tears, and what hangs on a wall goes along with it.
        final double strength = own.leaf || ghost ? Stuff.UNBREAKABLE
                : Stress.strength(state, source) * toughness(kind) * (shape == Shapes.FULL ? 1 : Masses.clamp(Shapes.volume(boxes), 0.25, 1));
        return new Stuff(Masses.of(state, source, boxes), shape == Shapes.FULL || ghost ? null : shape, ghost, breaks, kind.fragile ? GLASS : 0, grip, bounce, cushion, strength, own.log);
    }

    /** How the strength in a crash compares with the one for standing still. Trunks and metal give way a little, walls crack at their joints. */
    private static double toughness(final Kind kind) {
        if (kind.log) {
            return 6;
        }
        if (kind.strong) {
            return 12; // bends instead
        }
        if (kind.tool == Kind.Tool.AXE) {
            return 0.6; // planks weigh little, a house of them still stands a fall from 8 blocks
        }
        return kind.tool == Kind.Tool.SHOVEL ? 3 : 1.5;
    }
}
