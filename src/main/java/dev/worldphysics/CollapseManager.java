package dev.worldphysics;

import dev.ryanhcode.sable.api.SubLevelAssemblyHelper;
import dev.ryanhcode.sable.api.physics.handle.RigidBodyHandle;
import dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.companion.math.BoundingBox3i;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.SubLevel;
import dev.ryanhcode.sable.sublevel.storage.SubLevelRemovalReason;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongLinkedOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;

import org.jetbrains.annotations.Nullable;
import org.joml.Vector3d;

import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/** Collects block changes and, once per tick, turns whatever lost its support into a Sable sub-level. */
final class CollapseManager {
    private static final int MAX_PENDING = 200_000;
    /** Nanoseconds per tick. */
    private static final long LOAD_TIME = 8_000_000;
    private static final int WARNING_INTERVAL = 100;
    /** Radians per second. */
    private static final double PUSH = 0.4;
    private static final double GRAVITY = 11;
    private static final String OWN_TAG = "worldphysics";
    private final LongOpenHashSet fluidMade = new LongOpenHashSet();
    private ServerLevel fluidMadeLevel;
    private long nextLimitWarning;
    private final Map<ServerLevel, LongLinkedOpenHashSet> pending = new IdentityHashMap<>();
    private final Map<ServerLevel, LongLinkedOpenHashSet> loads = new IdentityHashMap<>();
    private final Map<ServerLevel, Long2ObjectOpenHashMap<Vector3d>> pushes = new IdentityHashMap<>();

    void onNeighborNotify(final BlockEvent.NeighborNotifyEvent event) {
        if (NaturalChanges.active() || !(event.getLevel() instanceof final ServerLevel level) || !Config.ENABLED.get()) {
            return;
        }
        // Leaves keep updating their distance to the trunk. They carry nothing, so this never matters.
        if (SupportFinder.isNaturalLeaf(event.getState())) {
            return;
        }
        final BlockPos pos = event.getPos();
        if (level == this.fluidMadeLevel && this.fluidMade.contains(pos.asLong())) {
            return;
        }
        final ServerSubLevelContainer container = SubLevelContainer.getContainer(level);
        // Blocks inside sub-levels live in far away plots of the same level; Sable splits those itself.
        if (container == null || container.inBounds(pos)) {
            return;
        }
        final LongLinkedOpenHashSet changes = this.pending.computeIfAbsent(level, l -> new LongLinkedOpenHashSet());
        if (changes.size() < MAX_PENDING) {
            changes.add(pos.asLong());
        }
    }

    /** Cobblestone, stone or obsidian made by lava touching water, also outside of fluid ticks. */
    void onFluidPlaceBlock(final BlockEvent.FluidPlaceBlockEvent event) {
        if (event.getLevel() instanceof final ServerLevel level) {
            if (level != this.fluidMadeLevel) {
                this.fluidMade.clear();
                this.fluidMadeLevel = level;
            }
            this.fluidMade.add(event.getPos().asLong());
        }
    }

    void onUnload(final LevelEvent.Unload event) {
        if (event.getLevel() instanceof final ServerLevel level) {
            this.pending.remove(level);
            this.pushes.remove(level);
            this.loads.remove(level);
            this.fluidMade.clear();
            this.fluidMadeLevel = null;
        }
    }

    void onLevelTick(final LevelTickEvent.Post event) {
        if (!(event.getLevel() instanceof final ServerLevel level)) {
            return;
        }
        if (level == this.fluidMadeLevel) {
            this.fluidMade.clear();
        }
        final LongLinkedOpenHashSet changes = this.pending.get(level);
        this.checkLoads(level);
        if (changes == null || changes.isEmpty()) {
            return;
        }
        final ServerSubLevelContainer container = SubLevelContainer.getContainer(level);
        if (container == null || !Config.ENABLED.get()) {
            changes.clear();
            return;
        }

        final int budget = Config.SEARCH_BUDGET.get();
        final SupportFinder finder = new SupportFinder(level, Config.MAX_BLOCKS.get());
        final LongLinkedOpenHashSet loads = this.loads.computeIfAbsent(level, l -> new LongLinkedOpenHashSet());
        while (!changes.isEmpty() && finder.inspected() < budget) {
            final long changed = changes.removeFirstLong();
            if (loads.size() < MAX_PENDING) {
                loads.add(changed);
            }
            this.check(level, finder, BlockPos.of(changed));
        }
        for (final BlockPos notch : finder.notches()) {
            this.settle(level, notch);
        }
        if (changes.isEmpty()) {
            this.pushes.remove(level);
        }
    }

    /** Looks for overloaded blocks, one tick after the change and only as long as the game keeps running smoothly. */
    private void checkLoads(final ServerLevel level) {
        final LongLinkedOpenHashSet changes = this.loads.get(level);
        if (changes == null || changes.isEmpty()) {
            return;
        }
        if (!Config.ENABLED.get() || !Config.LOAD_LIMITS.get() || SubLevelContainer.getContainer(level) == null) {
            changes.clear();
            return;
        }
        final Stress stress = new Stress(level, (blocks, start, cause, lean) -> this.collapse(level, blocks, start, cause, lean));
        final long end = System.nanoTime() + LOAD_TIME;
        while (!changes.isEmpty() && System.nanoTime() < end) {
            stress.check(BlockPos.of(changes.removeFirstLong()));
        }
    }

    /** Deletes the structures created by this mod, but nothing a player assembled. */
    static int clear(final ServerLevel level) {
        final ServerSubLevelContainer container = SubLevelContainer.getContainer(level);
        int removed = 0;
        for (final SubLevel subLevel : List.copyOf(container.getAllSubLevels())) {
            if (!subLevel.isRemoved() && subLevel instanceof final ServerSubLevel own && own.getUserDataTag() != null && own.getUserDataTag().getBoolean(OWN_TAG)) {
                container.removeSubLevel(own, SubLevelRemovalReason.REMOVED);
                removed++;
            }
        }
        return removed;
    }

    private void check(final ServerLevel level, final SupportFinder finder, final BlockPos changed) {
        this.collapseIfFloating(level, finder, changed, changed);
        for (int dx = -1; dx <= 1; dx++) {
            for (int dy = -1; dy <= 1; dy++) {
                for (int dz = -1; dz <= 1; dz++) {
                    final int steps = Math.abs(dx) + Math.abs(dy) + Math.abs(dz);
                    if (steps == 0) {
                        continue;
                    }
                    final BlockPos neighbor = changed.offset(dx, dy, dz);
                    if (steps > 1) {
                        final BlockState state = finder.state(neighbor.getX(), neighbor.getY(), neighbor.getZ());
                        if (state == null || !state.is(BlockTags.LOGS)) {
                            continue;
                        }
                    }
                    this.collapseIfFloating(level, finder, neighbor, changed);
                }
            }
        }
    }

    /** Remembers where a structure should lean once the change at that position makes it fall. */
    void pushNext(final ServerLevel level, final BlockPos cause, final Vector3d direction) {
        this.pushes.computeIfAbsent(level, l -> new Long2ObjectOpenHashMap<>()).put(cause.asLong(), direction);
    }

    /** A player walked into a notched trunk. */
    void topple(final ServerLevel level, final BlockPos notch, final Vector3d direction) {
        final ServerSubLevelContainer container = SubLevelContainer.getContainer(level);
        if (container == null || container.inBounds(notch)) {
            return;
        }
        this.pushNext(level, notch, direction);
        final SupportFinder finder = new SupportFinder(level, Config.MAX_BLOCKS.get(), notch);
        this.collapseIfFloating(level, finder, notch.relative(NotchedLogBlock.up(level.getBlockState(notch))), notch);
        this.pushes.get(level).remove(notch.asLong());
    }

    /** Lets go of whatever has become too heavy or too lopsided for a notch. */
    private void settle(final ServerLevel level, final BlockPos notch) {
        final BlockState state = level.getBlockState(notch);
        if (!(state.getBlock() instanceof NotchedLogBlock)) {
            return; // fell together with something else
        }
        final Direction up = NotchedLogBlock.up(state);
        final BlockPos end = notch.relative(up);
        final List<BlockPos> beyond = new SupportFinder(level, Config.MAX_BLOCKS.get(), notch).findFloating(end);
        if (beyond != null) {
            final Vector3d direction = up == Direction.UP ? Balance.tips(level, notch, beyond) : null;
            if (direction != null || (up != Direction.UP && Balance.snaps(level, notch, beyond))) {
                this.collapse(level, beyond, end, notch, direction);
            }
            return;
        }
        // The other way round: the notched end itself hangs on the rest.
        final List<BlockPos> hanging = new SupportFinder(level, Config.MAX_BLOCKS.get(), notch).findFloating(notch);
        if (hanging != null && (up == Direction.UP ? NotchedLogBlock.total(state) >= 3 : Balance.snaps(level, notch, hanging))) {
            this.collapse(level, hanging, notch, notch, null);
        }
    }

    /** How fast a standing trunk has to turn so that it gets over its own edge, with some reserve. */
    private static double speedToTip(final ServerSubLevel structure, final List<BlockPos> blocks, final BlockPos cause, final Vector3d direction) {
        final var center = structure.logicalPose().position();
        final double height = Math.max(0.5, center.y() - cause.getY() - 1);
        double edge = 0.5;
        for (final BlockPos pos : blocks) {
            if (pos.getY() == cause.getY() + 1) {
                final double ahead = (pos.getX() + 0.5 - center.x()) * direction.x + (pos.getZ() + 0.5 - center.z()) * direction.z + 0.5;
                edge = Math.max(edge, Math.min(ahead, 3));
            }
        }
        final double lift = Math.sqrt(height * height + edge * edge) - height;
        return Math.clamp(1.4 * Math.sqrt(2 * GRAVITY * lift / (4.0 / 3 * (height * height + edge * edge))), 0.6, 3);
    }

    /** Helps a chopped trunk to tip over, turning around the stump. */
    private void pushOver(final ServerLevel level, final ServerSubLevel structure, final List<BlockPos> blocks, final BlockPos cause, final @Nullable Vector3d lean) {
        final BlockState stump = level.getBlockState(cause);
        final Long2ObjectOpenHashMap<Vector3d> wanted = this.pushes.get(level);
        Vector3d direction = lean != null ? lean : wanted == null ? null : wanted.get(cause.asLong());
        Vector3d up = new Vector3d(0, 1, 0);
        double speed = PUSH;
        if (direction == null && NotchedLogBlock.severed(stump)) {
            final Direction front = stump.getValue(NotchedLogBlock.FRONT);
            final Direction end = NotchedLogBlock.up(stump);
            direction = new Vector3d(front.getStepX(), front.getStepY(), front.getStepZ());
            up = new Vector3d(end.getStepX(), end.getStepY(), end.getStepZ());
        } else if (direction != null && lean == null) {
            speed = speedToTip(structure, blocks, cause, direction);
        }
        final RigidBodyHandle body = direction == null || structure.isRemoved() ? null : RigidBodyHandle.of(structure);
        if (body == null) {
            return;
        }
        final Vector3d spin = up.cross(direction).mul(speed);
        final Vector3d arm = new Vector3d(structure.logicalPose().position())
                .sub(cause.getX() + 0.5, cause.getY() + 0.5, cause.getZ() + 0.5);
        body.addLinearAndAngularVelocity(spin.cross(arm, new Vector3d()), spin);
    }

    private void collapseIfFloating(final ServerLevel level, final SupportFinder finder, final BlockPos start, final BlockPos cause) {
        final List<BlockPos> blocks = finder.findFloating(start);
        if (blocks != null) {
            this.collapse(level, blocks, start, cause, null);
        }
    }

    /** @param lean where the structure tips over by its own weight, if it does */
    private void collapse(final ServerLevel level, final List<BlockPos> blocks, final BlockPos start, final BlockPos cause, final @Nullable Vector3d lean) {
        final ServerSubLevelContainer container = SubLevelContainer.getContainer(level);
        if (container.getLoadedCount() >= Config.MAX_STRUCTURES.get()) {
            // Never fail silently: the player has to know why the blocks stay in the air.
            if (level.getGameTime() >= this.nextLimitWarning || level.getGameTime() < this.nextLimitWarning - WARNING_INTERVAL) {
                this.nextLimitWarning = level.getGameTime() + WARNING_INTERVAL;
                level.players().forEach(p -> p.displayClientMessage(Component.translatable("worldphysics.limit", Config.MAX_STRUCTURES.get()), true));
            }
            return;
        }

        int minX = Integer.MAX_VALUE, minY = Integer.MAX_VALUE, minZ = Integer.MAX_VALUE;
        int maxX = Integer.MIN_VALUE, maxY = Integer.MIN_VALUE, maxZ = Integer.MIN_VALUE;
        for (final BlockPos pos : blocks) {
            minX = Math.min(minX, pos.getX());
            minY = Math.min(minY, pos.getY());
            minZ = Math.min(minZ, pos.getZ());
            maxX = Math.max(maxX, pos.getX());
            maxY = Math.max(maxY, pos.getY());
            maxZ = Math.max(maxZ, pos.getZ());
        }

        WorldPhysics.LOGGER.debug("{} blocks fall, starting with {} at {}, after a change at {} (now {})", blocks.size(), level.getBlockState(start), start, cause, level.getBlockState(cause));
        try {
            final ServerSubLevel structure = SubLevelAssemblyHelper.assembleBlocks(level, start.immutable(), blocks, new BoundingBox3i(minX, minY, minZ, maxX, maxY, maxZ));
            final CompoundTag tag = structure.getUserDataTag() == null ? new CompoundTag() : structure.getUserDataTag();
            tag.putBoolean(OWN_TAG, true);
            structure.setUserDataTag(tag);
            this.pushOver(level, structure, blocks, cause, lean);
        } catch (final RuntimeException e) {
            WorldPhysics.LOGGER.error("Could not turn {} blocks at {} into a physics structure", blocks.size(), start, e);
            return;
        }

        // Sable removes the old blocks silently. Tell the surroundings, so water flows in and leftover leaves decay.
        final BlockState air = Blocks.AIR.defaultBlockState();
        for (final BlockPos pos : blocks) {
            for (final Direction direction : Direction.values()) {
                if (!level.getBlockState(pos.relative(direction)).isAir()) {
                    level.blockUpdated(pos, Blocks.AIR);
                    air.updateNeighbourShapes(level, pos, Block.UPDATE_ALL);
                    break;
                }
            }
        }
    }
}