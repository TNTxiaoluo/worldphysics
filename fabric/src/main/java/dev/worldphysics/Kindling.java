package dev.worldphysics;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.BaseFireBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LevelEvent;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/** Lava and the fires of the world set fire to structures next to them, and what lies in lava burns away. */
final class Kindling {
    /** Ticks between two looks, and how many blocks are looked at each time. */
    private static final int PAUSE = 10, LOOKS = 48;
    /** For each look: that a block in lava is gone, that it catches fire, and that it does so next to lava or fire. */
    private static final double GONE = 0.08, INSIDE = 0.4, BESIDE = 0.05;

    private Kindling() {
    }

    static boolean burns(final BlockState state, final @Nullable BlockState source) {
        return (source != null ? source : state).ignitedByLava();
    }

    /** Server, once per tick. */
    static void tick(final FallingStructure structure) {
        final ServerLevel level = (ServerLevel) structure.level();
        if (!structure.burnable || Math.floorMod(level.getGameTime() + structure.getId(), PAUSE) != 0) {
            return;
        }
        final RandomSource random = level.getRandom();
        final int count = structure.states.length, looks = Math.min(count, LOOKS), first = random.nextInt(count);
        final double each = (double) count / looks; // so that large structures burn no slower
        final List<BlockPos> gone = new ArrayList<>(), lit = new ArrayList<>();
        for (int i = 0; i < looks; i++) {
            final int cell = (first + (int) (i * each)) % count;
            if (!burns(structure.states[cell], structure.sources[cell])) {
                continue;
            }
            final BlockPos at = BlockPos.containing(structure.middle(cell));
            final boolean inside = level.getFluidState(at).is(FluidTags.LAVA);
            if (!inside && !hot(level, at) || !spreads(level, at)) {
                continue;
            }
            if (inside && random.nextDouble() < GONE * each) {
                gone.add(structure.block(cell));
            } else if (random.nextDouble() < (inside ? INSIDE : BESIDE) * each) {
                lit.add(structure.block(cell));
            }
        }
        if (gone.isEmpty() && lit.isEmpty()) {
            return;
        }
        Within.run(structure, within -> {
            lit.forEach(pos -> light(structure, level, pos));
            for (final BlockPos pos : gone) {
                level.levelEvent(LevelEvent.LAVA_FIZZ, pos, 0);
                level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
            }
            return true;
        });
    }

    /** Whether fire spreads at that place, as the game rules say. */
    static boolean spreads(final ServerLevel level, final BlockPos pos) {
        //#if >=1.21.11
        return level.canSpreadFireAround(pos);
        //#elseif >=1.21.5
        //$$ return level.getGameRules().getBoolean(net.minecraft.world.level.GameRules.RULE_DOFIRETICK)
        //$$         && (level.getGameRules().getBoolean(net.minecraft.world.level.GameRules.RULE_ALLOWFIRETICKAWAYFROMPLAYERS) || level.anyPlayerCloseEnoughForSpawning(pos));
        //#else
        //$$ return level.getGameRules().getBoolean(net.minecraft.world.level.GameRules.RULE_DOFIRETICK);
        //#endif
    }

    private static boolean hot(final ServerLevel level, final BlockPos pos) {
        for (final Direction way : Direction.values()) {
            final BlockState state = level.getBlockState(pos.relative(way));
            if (state.getFluidState().is(FluidTags.LAVA) || state.getBlock() instanceof BaseFireBlock) {
                return true;
            }
        }
        return false;
    }

    /** Flames on the upper side if there is room, or else on any other one. */
    static void light(final FallingStructure structure, final ServerLevel level, final BlockPos pos) {
        final List<Direction> ways = new ArrayList<>(Direction.allShuffled(level.getRandom()));
        final Direction up = structure.toLocal(Direction.UP);
        ways.remove(up);
        ways.addFirst(up);
        for (final Direction way : ways) {
            final BlockPos next = pos.relative(way);
            if (level.getBlockState(next).isAir() && level.setBlock(next, BaseFireBlock.getState(level, next), Block.UPDATE_ALL)) {
                return;
            }
        }
    }
}