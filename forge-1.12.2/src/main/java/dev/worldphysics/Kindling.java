package dev.worldphysics;

import net.minecraft.block.BlockFire;
import net.minecraft.block.state.IBlockState;
import net.minecraft.init.Blocks;
import net.minecraft.init.SoundEvents;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.SoundCategory;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.WorldServer;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Random;

/** Lava and the fires of the world set fire to structures next to them, and what lies in lava burns away. */
final class Kindling {
    /** Ticks between two looks, and how many blocks are looked at each time. */
    private static final int PAUSE = 10, LOOKS = 48;
    /** For each look: that a block in lava is gone, that it catches fire, and that it does so next to lava or fire. */
    private static final double GONE = 0.08, INSIDE = 0.4, BESIDE = 0.05;

    private Kindling() {
    }

    static boolean burns(final IBlockState state) {
        return state.getMaterial().getCanBurn();
    }

    /** Server, once per tick. */
    static void tick(final FallingStructure structure) {
        final WorldServer world = (WorldServer) structure.world;
        if (!structure.burnable || Math.floorMod(world.getTotalWorldTime() + structure.getEntityId(), PAUSE) != 0 || !world.getGameRules().getBoolean("doFireTick")) {
            return;
        }
        final Random random = world.rand;
        final int count = structure.states.length, looks = Math.min(count, LOOKS), first = random.nextInt(count);
        final double each = (double) count / looks; // so that large structures burn no slower
        final List<BlockPos> gone = new ArrayList<>(), lit = new ArrayList<>();
        for (int i = 0; i < looks; i++) {
            final int cell = (first + (int) (i * each)) % count;
            if (!burns(structure.source(cell))) {
                continue;
            }
            final BlockPos at = new BlockPos(structure.middle(cell));
            final boolean inside = Kind.of(world.getBlockState(at)).lava;
            if (!inside && !hot(world, at)) {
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
            lit.forEach(pos -> light(structure, world, pos));
            for (final BlockPos pos : gone) {
                world.playSound(null, pos, SoundEvents.BLOCK_LAVA_EXTINGUISH, SoundCategory.BLOCKS, 0.5F, 2.6F + (random.nextFloat() - random.nextFloat()) * 0.8F);
                world.setBlockState(pos, Blocks.AIR.getDefaultState(), 3);
            }
            return true;
        });
    }

    private static boolean hot(final WorldServer world, final BlockPos pos) {
        for (final EnumFacing way : EnumFacing.values()) {
            final IBlockState state = world.getBlockState(pos.offset(way));
            if (Kind.of(state).lava || state.getBlock() instanceof BlockFire) {
                return true;
            }
        }
        return false;
    }

    /** Flames on the upper side if there is room, or else on any other one. */
    private static void light(final FallingStructure structure, final WorldServer world, final BlockPos pos) {
        final List<EnumFacing> ways = new ArrayList<>(Arrays.asList(EnumFacing.values()));
        Collections.shuffle(ways, world.rand);
        final EnumFacing up = structure.toLocal(EnumFacing.UP);
        ways.remove(up);
        ways.add(0, up);
        for (final EnumFacing way : ways) {
            final BlockPos next = pos.offset(way);
            if (world.isAirBlock(next) && world.setBlockState(next, Blocks.FIRE.getDefaultState(), 3)) {
                return;
            }
        }
    }
}
