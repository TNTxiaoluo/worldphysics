package dev.worldphysics;

import dev.worldphysics.engine.Stuff;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.HayBlock;
import net.minecraft.world.level.block.HoneyBlock;
import net.minecraft.world.level.block.SlimeBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.common.Tags;
import org.jetbrains.annotations.Nullable;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** What blocks are like for the physics: shape, weight, strength, how slippery, how bouncy, how fragile. */
final class Materials {
    private static final TagKey<Block> FRAGILE = TagKey.create(Registries.BLOCK, ResourceLocation.fromNamespaceAndPath(WorldPhysics.MOD_ID, "fragile"));
    /** Blocks per second. Leaves of standing trees give way sooner, so that trees do not stay hanging in their neighbours. */
    private static final double LEAVES = 4, STANDING_LEAVES = 1.5, GLASS = 3.5;
    private static final double SLIPPERY = 0.97;
    private static final double[][] FULL = {}, EMPTY = {};
    private static final Map<BlockState, double[][]> SHAPES = new ConcurrentHashMap<>();
    private static final Map<BlockState, Stuff> FALLEN = new ConcurrentHashMap<>(), STANDING = new ConcurrentHashMap<>();

    private Materials() {
    }

    /** Tags may be different now. */
    static void forget() {
        FALLEN.clear();
        STANDING.clear();
    }

    private static double[][] shape(final BlockState state) {
        return SHAPES.computeIfAbsent(state, s -> {
            final List<AABB> boxes = Standing.boxes(s);
            if (boxes.isEmpty()) {
                return EMPTY;
            }
            final double[][] parts = new double[boxes.size()][];
            for (int i = 0; i < parts.length; i++) {
                final AABB b = boxes.get(i);
                parts[i] = new double[]{Math.max(0, b.minX), Math.max(0, b.minY), Math.max(0, b.minZ), Math.min(1, b.maxX), Math.min(1, b.maxY), Math.min(1, b.maxZ)};
            }
            return parts.length == 1 && Arrays.equals(parts[0], new double[]{0, 0, 0, 1, 1, 1}) ? FULL : parts;
        });
    }

    static boolean isFull(final BlockState state) {
        return shape(state) == FULL;
    }

    /** The boxes of a block that is neither full nor empty, or null. */
    static double @Nullable [][] parts(final BlockState state) {
        final double[][] shape = shape(state);
        return shape == FULL || shape == EMPTY ? null : shape;
    }

    /** @param source the original block of a cut one, or null */
    static Stuff of(final BlockState state, final @Nullable BlockState source) {
        return source != null ? make(state, source, false) : FALLEN.computeIfAbsent(state, s -> make(s, null, false));
    }

    static Stuff standing(final BlockState state) {
        return STANDING.computeIfAbsent(state, s -> make(s, null, true));
    }

    private static Stuff make(final BlockState state, final @Nullable BlockState source, final boolean standing) {
        final BlockState kind = source != null ? source : state.getBlock() instanceof final NotchedLogBlock cut && !(cut instanceof SlantedBlock) ? cut.log().defaultBlockState() : state;
        final Block block = kind.getBlock();
        final boolean leaf = FallingStructure.isLeaf(state), fragile = kind.is(FRAGILE);
        final double breaks = FallingStructure.isFragile(state) ? standing ? STANDING_LEAVES : LEAVES : fragile ? GLASS : 0;
        double grip = 1, bounce = 0, cushion = 1;
        if (block instanceof SlimeBlock) {
            grip = 1.5;
            bounce = 0.8;
            cushion = 0.25;
        } else if (block instanceof HoneyBlock) {
            grip = 2;
            cushion = 0.4;
        } else if (block instanceof BedBlock) {
            bounce = 0.5;
            cushion = 0.4;
        } else if (block instanceof HayBlock) {
            cushion = 0.25;
        } else if (kind.is(BlockTags.WOOL) || kind.is(BlockTags.SNOW)) {
            cushion = 0.4;
        } else if (block.getFriction() >= SLIPPERY) {
            grip = 0.06;
        } else if (kind.is(Tags.Blocks.GLASS_BLOCKS)) {
            grip = 0.6;
        } else if (kind.is(Tags.Blocks.STORAGE_BLOCKS) && kind.is(BlockTags.MINEABLE_WITH_PICKAXE)) {
            grip = 0.7;
        }
        final double[][] shape = shape(state);
        final boolean ghost = shape == EMPTY;
        // A trunk splinters before a crown tears, and what hangs on a wall goes along with it.
        final double strength = leaf || ghost ? Stuff.UNBREAKABLE : Stress.strength(state, source) * toughness(kind) * (shape == FULL ? 1 : Math.clamp(volume(shape), 0.25, 1));
        return new Stuff(Masses.of(state, source), parts(state), ghost, breaks, fragile ? GLASS : 0, grip, bounce, cushion, strength, state.is(BlockTags.LOGS));
    }

    private static double volume(final double[][] shape) {
        double volume = 0;
        for (final double[] p : shape) {
            volume += (p[3] - p[0]) * (p[4] - p[1]) * (p[5] - p[2]);
        }
        return volume;
    }

    /** How the strength in a crash compares with the one for standing still. Trunks and metal give way a little, walls crack at their joints. */
    private static double toughness(final BlockState state) {
        if (state.is(BlockTags.LOGS)) {
            return 6;
        }
        if (state.is(Stress.STRONG)) {
            return 12; // bends instead
        }
        if (state.is(BlockTags.MINEABLE_WITH_AXE)) {
            return 0.6; // planks weigh little, a house of them still stands a fall from 8 blocks
        }
        return state.is(BlockTags.MINEABLE_WITH_SHOVEL) ? 3 : 1.5;
    }
}