package dev.worldphysics;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.common.Tags;
import org.jetbrains.annotations.Nullable;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** How heavy blocks are. A cube of water would weigh about 1, wood half of that, solid rock twice as much and metal four times. */
final class Masses {
    private static final TagKey<Block> VERY_LIGHT = tag("very_light"), LIGHT = tag("light"), HEAVY = tag("heavy"), VERY_HEAVY = tag("very_heavy");
    private static final Map<BlockState, Double> VOLUMES = new ConcurrentHashMap<>();

    private Masses() {
    }

    private static TagKey<Block> tag(final String name) {
        return TagKey.create(Registries.BLOCK, ResourceLocation.fromNamespaceAndPath(WorldPhysics.MOD_ID, name));
    }

    private static double density(final BlockState state) {
        if (state.is(VERY_HEAVY)) {
            return 4;
        }
        if (state.is(HEAVY)) {
            return 2;
        }
        if (state.is(LIGHT)) {
            return 0.5;
        }
        if (state.is(VERY_LIGHT)) {
            return 0.25;
        }
        if (state.is(Tags.Blocks.STORAGE_BLOCKS) && state.is(BlockTags.MINEABLE_WITH_PICKAXE)) {
            return 4;
        }
        return state.is(BlockTags.MINEABLE_WITH_AXE) ? 0.5 : 1;
    }

    private static double volume(final BlockState state) {
        return VOLUMES.computeIfAbsent(state, s -> {
            double volume = 0;
            for (final AABB box : s.getShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO).toAabbs()) {
                volume += box.getXsize() * box.getYsize() * box.getZsize();
            }
            return Math.clamp(volume, 0.05, 1);
        });
    }

    /** @param source the original block of a cut one, or null */
    static double of(final BlockState state, final @Nullable BlockState source) {
        if (state.getBlock() instanceof final NotchedLogBlock cut) {
            return density(source != null ? source : cut.log().defaultBlockState()) * Math.max(0.25, (4 - NotchedLogBlock.total(state)) / 4.0);
        }
        return density(state) * volume(state);
    }

    static double at(final ServerLevel level, final BlockPos pos) {
        final BlockState state = level.getBlockState(pos);
        return of(state, state.getBlock() instanceof SlantedBlock ? SlantedBlock.source(level, pos) : null);
    }
}
