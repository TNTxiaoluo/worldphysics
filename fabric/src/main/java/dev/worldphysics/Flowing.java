package dev.worldphysics;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.stats.Stats;
//#if >=26.3
import net.minecraft.tags.BlockTags;
//#endif
import net.minecraft.world.InteractionHand;
//#if >=1.21.11
import net.minecraft.world.attribute.EnvironmentAttributes;
//#endif
import net.minecraft.world.item.BucketItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ItemUtils;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.BaseFireBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.LiquidBlockContainer;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/**
 * Water in structures. It spreads as in the world, but only where a part of the structure is somewhere below it, and it runs out when
 * the structure tips over.
 */
final class Flowing {
    /** Ticks between two steps, as in the world. */
    private static final int PAUSE = 5;
    /** Tilted farther than about 45 degrees nothing stays in. */
    private static final double SPILLS = 0.7;
    private static final int FALLING = 8, FARTHEST = 7;

    private Flowing() {
    }

    static boolean wet(final BlockState state) {
        return state.is(Blocks.WATER);
    }

    private static BlockState water(final int level) {
        return Blocks.WATER.defaultBlockState().setValue(LiquidBlock.LEVEL, level);
    }

    /** @return 0 for a source, more for what flows, or -1 if there is no water */
    static int level(final BlockState state) {
        return wet(state) ? state.getValue(LiquidBlock.LEVEL) : -1;
    }

    private static boolean upright(final FallingStructure structure) {
        return structure.turn(new Vec3(0, 1, 0)).y > SPILLS;
    }

    /** Whether water cannot get into this block. */
    private static boolean blocked(final BlockState state) {
        if (state.isAir() || wet(state)) {
            return false;
        }
        //#if >=26.3
        return state.getBlock() instanceof LiquidBlockContainer || !state.is(BlockTags.WASHED_AWAY_BY_FLUIDS);
        //#else
        //$$ final Block block = state.getBlock();
        //$$ return block instanceof LiquidBlockContainer || state.blocksMotion() || block instanceof LiquidBlock || block instanceof net.minecraft.world.level.block.DoorBlock
        //$$         || state.is(net.minecraft.tags.BlockTags.SIGNS) || state.is(Blocks.SUGAR_CANE) || state.is(Blocks.STRUCTURE_VOID) || state.is(Blocks.NETHER_PORTAL);
        //#endif
    }

    /** Server, once per tick. */
    static void tick(final FallingStructure structure) {
        if (!structure.wet || !structure.flows || Math.floorMod(structure.level().getGameTime() + structure.getId(), PAUSE) != 0 && upright(structure)) {
            return;
        }
        structure.flows = false;
        Within.run(structure, within -> {
            final Map<BlockPos, BlockState> changes = upright(structure) ? step(structure, within) : spill(structure);
            within.pour(changes);
            return !changes.isEmpty();
        });
    }

    private static Map<BlockPos, BlockState> spill(final FallingStructure structure) {
        final Map<BlockPos, BlockState> changes = new LinkedHashMap<>();
        for (int i = 0; i < structure.states.length; i++) {
            if (wet(structure.states[i])) {
                changes.put(structure.block(i), Blocks.AIR.defaultBlockState());
            }
        }
        structure.level().playSound(null, structure.block(0), SoundEvents.GENERIC_SPLASH, SoundSource.BLOCKS, 0.5F, 1);
        return changes;
    }

    private static Map<BlockPos, BlockState> step(final FallingStructure structure, final Within within) {
        final Set<BlockPos> places = new HashSet<>();
        for (int i = 0; i < structure.states.length; i++) {
            if (wet(structure.states[i])) {
                final BlockPos pos = structure.block(i);
                places.add(pos);
                places.add(pos.below());
                for (final Direction side : Direction.Plane.HORIZONTAL) {
                    places.add(pos.relative(side));
                }
            }
        }
        final Map<BlockPos, BlockState> changes = new LinkedHashMap<>();
        for (final BlockPos pos : places) {
            final BlockState state = within.state(pos);
            final int before = level(state);
            if (before == 0 || before < 0 && blocked(state)) {
                continue;
            }
            final int now = arrives(within, pos);
            if (now == before || now >= 0 && before < 0 && (!below(structure, pos) || !within.open(pos))) {
                continue;
            }
            changes.put(pos, now < 0 ? Blocks.AIR.defaultBlockState() : water(now));
        }
        return changes;
    }

    /** What the water around makes of this place. */
    private static int arrives(final Within within, final BlockPos pos) {
        if (wet(within.state(pos.above()))) {
            return FALLING;
        }
        int least = FARTHEST + 1, sources = 0;
        for (final Direction side : Direction.Plane.HORIZONTAL) {
            final BlockPos beside = pos.relative(side);
            final int level = level(within.state(beside));
            if (level < 0) {
                continue;
            }
            sources += level == 0 ? 1 : 0;
            final BlockState under = within.state(beside.below());
            if (blocked(under) || level == 0 && wet(under)) {
                least = Math.min(least, level >= FALLING ? 0 : level);
            }
        }
        final BlockState under = within.state(pos.below());
        if (sources >= 2 && (!Standing.boxes(under).isEmpty() || level(under) == 0)) {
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

    private static boolean evaporates(final ServerLevel level, final BlockPos pos) {
        //#if >=1.21.11
        return level.environmentAttributes().getValue(EnvironmentAttributes.WATER_EVAPORATES, pos);
        //#else
        //$$ return level.dimensionType().ultraWarm();
        //#endif
    }

    /**
     * A bucket of water.
     *
     * @return whether the water stays in the structure
     */
    static boolean pour(final ServerPlayer player, final FallingStructure structure, final BlockHitResult hit, final InteractionHand hand) {
        final ServerLevel level = player.level();
        final BlockPos clicked = hit.getBlockPos();
        if (!upright(structure) || evaporates(level, BlockPos.containing(structure.toWorld(hit.getLocation())))) {
            return false;
        }
        final BlockState state = structure.states[structure.cell(clicked.getX(), clicked.getY(), clicked.getZ())];
        final BlockPos pos = !blocked(state) && state.canBeReplaced() ? clicked : clicked.relative(hit.getDirection());
        return below(structure, pos) && Within.run(structure, within -> {
            final BlockState there = within.state(pos);
            if (level(there) == 0 || !wet(there) && (blocked(there) || !within.open(pos))) {
                return false;
            }
            final ItemStack stack = player.getItemInHand(hand);
            within.pour(Map.of(pos, water(0)));
            level.playSound(null, pos, SoundEvents.BUCKET_EMPTY, SoundSource.BLOCKS, 1, 1);
            player.awardStat(Stats.ITEM_USED.get(stack.getItem()));
            player.setItemInHand(hand, ItemUtils.createFilledResult(stack, player, BucketItem.getEmptySuccessItem(stack, player)));
            return true;
        });
    }

    /** Whether an empty bucket can take this. */
    static boolean scoops(final BlockState state, final ItemStack stack) {
        return stack.is(Items.BUCKET) && level(state) == 0;
    }

    static boolean scoop(final ServerPlayer player, final FallingStructure structure, final BlockPos pos, final InteractionHand hand) {
        return Within.run(structure, within -> {
            final ItemStack stack = player.getItemInHand(hand);
            within.pour(Map.of(pos, Blocks.AIR.defaultBlockState()));
            player.level().playSound(null, pos, SoundEvents.BUCKET_FILL, SoundSource.BLOCKS, 1, 1);
            player.awardStat(Stats.ITEM_USED.get(stack.getItem()));
            player.setItemInHand(hand, ItemUtils.createFilledResult(stack, player, new ItemStack(Items.WATER_BUCKET)));
            return true;
        });
    }

    /** What is in the way of water: flames go out, torches and flowers drop. */
    static void wash(final ServerLevel level, final BlockPos pos, final BlockState state) {
        if (state.getBlock() instanceof BaseFireBlock) {
            level.playSound(null, pos, SoundEvents.FIRE_EXTINGUISH, SoundSource.BLOCKS, 0.5F, 2.6F);
        } else if (!state.isAir() && !wet(state)) {
            Block.dropResources(state, level, pos, state.hasBlockEntity() ? level.getBlockEntity(pos) : null);
        }
    }
}