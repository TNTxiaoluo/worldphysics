package dev.worldphysics;

import net.minecraft.block.Block;
import net.minecraft.block.BlockDoor;
import net.minecraft.block.BlockFire;
import net.minecraft.block.BlockLiquid;
import net.minecraft.block.material.Material;
import net.minecraft.block.state.IBlockState;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.init.Blocks;
import net.minecraft.init.Items;
import net.minecraft.init.SoundEvents;
import net.minecraft.item.ItemStack;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.EnumHand;
import net.minecraft.util.SoundCategory;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;

import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/**
 * Water in structures. It spreads as in the world, but only where a part of the structure is somewhere below it, and it runs out when
 * the structure tips over. It is always the block of still water, so that the game does not try to let it flow by itself.
 */
final class Flowing {
    /** Ticks between two steps, as in the world. */
    private static final int PAUSE = 5;
    /** Tilted farther than about 45 degrees nothing stays in. */
    private static final double SPILLS = 0.7;
    private static final int FALLING = 8, FARTHEST = 7;

    private Flowing() {
    }

    static boolean wet(final IBlockState state) {
        return state.getBlock() == Blocks.WATER;
    }

    private static IBlockState water(final int level) {
        return Blocks.WATER.getDefaultState().withProperty(BlockLiquid.LEVEL, level);
    }

    /** @return 0 for a source, more for what flows, or -1 if there is no water */
    private static int level(final IBlockState state) {
        return wet(state) ? state.getValue(BlockLiquid.LEVEL) : -1;
    }

    private static boolean upright(final FallingStructure structure) {
        return structure.turn(new Vec3d(0, 1, 0)).y > SPILLS;
    }

    /** The same as in the world: whether water cannot get into this block. */
    private static boolean blocked(final IBlockState state) {
        final Block block = state.getBlock();
        final Material material = state.getMaterial();
        return block instanceof BlockDoor || block == Blocks.STANDING_SIGN || block == Blocks.LADDER || block == Blocks.REEDS || material == Material.PORTAL || material == Material.STRUCTURE_VOID
                || material == Material.LAVA || material.blocksMovement();
    }

    /** Server, once per tick. */
    static void tick(final FallingStructure structure) {
        if (!structure.wet || !structure.flows || Math.floorMod(structure.world.getTotalWorldTime() + structure.getEntityId(), PAUSE) != 0 && upright(structure)) {
            return;
        }
        structure.flows = false;
        Within.run(structure, within -> {
            final Map<BlockPos, IBlockState> changes = upright(structure) ? step(structure, within) : spill(structure);
            within.pour(changes);
            return !changes.isEmpty();
        });
    }

    private static Map<BlockPos, IBlockState> spill(final FallingStructure structure) {
        final Map<BlockPos, IBlockState> changes = new LinkedHashMap<>();
        for (int i = 0; i < structure.states.length; i++) {
            if (wet(structure.states[i])) {
                changes.put(structure.block(i), Blocks.AIR.getDefaultState());
            }
        }
        structure.world.playSound(null, structure.block(0), SoundEvents.ENTITY_GENERIC_SPLASH, SoundCategory.BLOCKS, 0.5F, 1);
        return changes;
    }

    private static Map<BlockPos, IBlockState> step(final FallingStructure structure, final Within within) {
        final Set<BlockPos> places = new HashSet<>();
        for (int i = 0; i < structure.states.length; i++) {
            if (wet(structure.states[i])) {
                final BlockPos pos = structure.block(i);
                places.add(pos);
                places.add(pos.down());
                for (final EnumFacing side : EnumFacing.HORIZONTALS) {
                    places.add(pos.offset(side));
                }
            }
        }
        final Map<BlockPos, IBlockState> changes = new LinkedHashMap<>();
        for (final BlockPos pos : places) {
            final IBlockState state = within.state(pos);
            final int before = level(state);
            if (before == 0 || before < 0 && blocked(state)) {
                continue;
            }
            final int now = arrives(within, pos);
            if (now == before || now >= 0 && before < 0 && (!below(structure, pos) || !within.open(pos))) {
                continue;
            }
            changes.put(pos, now < 0 ? Blocks.AIR.getDefaultState() : water(now));
        }
        return changes;
    }

    /** What the water around makes of this place. */
    private static int arrives(final Within within, final BlockPos pos) {
        if (wet(within.state(pos.up()))) {
            return FALLING;
        }
        int least = FARTHEST + 1, sources = 0;
        for (final EnumFacing side : EnumFacing.HORIZONTALS) {
            final BlockPos beside = pos.offset(side);
            final int level = level(within.state(beside));
            if (level < 0) {
                continue;
            }
            sources += level == 0 ? 1 : 0;
            final IBlockState under = within.state(beside.down());
            if (blocked(under) || level == 0 && wet(under)) {
                least = Math.min(least, level >= FALLING ? 0 : level);
            }
        }
        final IBlockState under = within.state(pos.down());
        if (sources >= 2 && (under.getMaterial().isSolid() || level(under) == 0)) {
            return 0;
        }
        return least + 1 > FARTHEST ? -1 : least + 1;
    }

    /** Whether water that falls from there falls onto the structure. */
    private static boolean below(final FallingStructure structure, final BlockPos pos) {
        int lowest = pos.getY();
        for (int i = 0; i < structure.states.length; i++) {
            lowest = Math.min(lowest, structure.cells[3 * i + 1]);
        }
        for (int y = pos.getY() - 1; y >= lowest; y--) {
            final int cell = structure.cell(pos.getX(), y, pos.getZ());
            if (cell >= 0 && blocked(structure.states[cell])) {
                return true;
            }
        }
        return false;
    }

    /**
     * A bucket of water.
     *
     * @return whether the water stays in the structure
     */
    static boolean pour(final EntityPlayerMP player, final FallingStructure structure, final BlockPos clicked, final EnumFacing face, final EnumHand hand) {
        final World world = player.world;
        if (!upright(structure) || world.provider.doesWaterVaporize()) {
            return false;
        }
        final IBlockState state = structure.states[structure.cell(clicked)];
        final BlockPos pos = !blocked(state) && state.getBlock().isReplaceable(world, clicked) ? clicked : clicked.offset(face);
        return below(structure, pos) && Within.run(structure, within -> {
            final IBlockState there = within.state(pos);
            if (level(there) == 0 || !wet(there) && (blocked(there) || !within.open(pos))) {
                return false;
            }
            final Map<BlockPos, IBlockState> changes = new LinkedHashMap<>();
            changes.put(pos, water(0));
            within.pour(changes);
            world.playSound(null, pos, SoundEvents.ITEM_BUCKET_EMPTY, SoundCategory.BLOCKS, 1, 1);
            if (!player.capabilities.isCreativeMode) {
                player.setHeldItem(hand, new ItemStack(Items.BUCKET));
            }
            return true;
        });
    }

    /** Whether an empty bucket can take this. */
    static boolean scoops(final IBlockState state, final ItemStack stack) {
        return stack.getItem() == Items.BUCKET && level(state) == 0;
    }

    static boolean scoop(final EntityPlayerMP player, final FallingStructure structure, final BlockPos pos, final EnumHand hand) {
        return Within.run(structure, within -> {
            final Map<BlockPos, IBlockState> changes = new LinkedHashMap<>();
            changes.put(pos, Blocks.AIR.getDefaultState());
            within.pour(changes);
            player.world.playSound(null, pos, SoundEvents.ITEM_BUCKET_FILL, SoundCategory.BLOCKS, 1, 1);
            if (!player.capabilities.isCreativeMode) {
                final ItemStack held = player.getHeldItem(hand), full = new ItemStack(Items.WATER_BUCKET);
                held.shrink(1);
                if (held.isEmpty()) {
                    player.setHeldItem(hand, full);
                } else if (!player.inventory.addItemStackToInventory(full)) {
                    player.dropItem(full, false);
                }
            }
            return true;
        });
    }

    /** What is in the way of water: flames go out, torches and flowers drop. */
    static void wash(final World world, final BlockPos pos, final IBlockState state) {
        if (state.getBlock() instanceof BlockFire) {
            world.playSound(null, pos, SoundEvents.BLOCK_FIRE_EXTINGUISH, SoundCategory.BLOCKS, 0.5F, 2.6F);
        } else if (!Kind.of(state).air && !wet(state)) {
            state.getBlock().dropBlockAsItem(world, pos, state, 0);
        }
    }
}