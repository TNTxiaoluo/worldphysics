package dev.worldphysics;

import dev.worldphysics.engine.Body;
import dev.worldphysics.engine.Space;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongLinkedOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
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

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/** Collects block changes and, once per tick, turns whatever lost its support into a falling structure. */
final class CollapseManager {
    private static final int MAX_PENDING = 200_000;
    /** Nanoseconds per tick. */
    private static final long LOAD_TIME = 8_000_000;
    private static final int WARNING_INTERVAL = 100;
    /** Radians per second. */
    private static final double PUSH = 0.4;
    private final LongOpenHashSet fluidMade = new LongOpenHashSet();
    private ServerLevel fluidMadeLevel;
    private long nextLimitWarning;
    private final Map<ServerLevel, LongLinkedOpenHashSet> pending = new IdentityHashMap<>();
    private final Map<ServerLevel, LongLinkedOpenHashSet> loads = new IdentityHashMap<>();
    /** Where the load has been looked at, but not yet what everything stands on. */
    private final Map<ServerLevel, LongLinkedOpenHashSet> necks = new IdentityHashMap<>();
    /** What was hit lately. */
    private final Map<ServerLevel, List<Hit>> hits = new IdentityHashMap<>();
    private final Map<ServerLevel, Long2ObjectOpenHashMap<Vector3d>> pushes = new IdentityHashMap<>();

    void onNeighborNotify(final BlockEvent.NeighborNotifyEvent event) {
        if (event.getLevel() instanceof final ServerLevel changed) {
            if (Within.of(changed) != null) {
                return; // a block of a structure, not of the world
            }
            Structures.wake(changed, event.getPos());
            Linking.changed(changed, event.getPos());
        }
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
            this.necks.remove(level);
            this.hits.remove(level);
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
        this.judge(level);
        this.checkLoads(level);
        if (changes == null || changes.isEmpty()) {
            return;
        }
        if (!Config.ENABLED.get()) {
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

    /** What a building had to take at one place within a few ticks. */
    private static final class Hit {
        final Vector3d impulse = new Vector3d();
        /** The strongest push the building has stood here so far, and how often that was looked at. */
        double judged;
        int looks;
        double most;
        BlockPos at = BlockPos.ZERO;
        long since;
    }

    /** Ticks until a blow is judged, impulse that no building cares about, how many pieces of a wall may fly about, and how far away two blows count as one. */
    private static final int LARGE = 40;
    private static final int BLOW_TICKS = 6, HARMLESS = 300, FLYING = 40, SPREAD = 14, KNOWN = 60;

    /** Something heavy ran into the world. */
    void struck(final ServerLevel level, final List<Space.Blow> blows) {
        final List<Hit> all = this.hits.computeIfAbsent(level, l -> new ArrayList<>());
        final LongLinkedOpenHashSet out = new LongLinkedOpenHashSet();
        final Vector3d speed = new Vector3d();
        for (final Space.Blow blow : blows) {
            final BlockPos where = new BlockPos(blow.x(), blow.y(), blow.z());
            Hit hit = null;
            for (final Hit other : all) {
                hit = hit == null && other.at.distSqr(where) < SPREAD * SPREAD ? other : hit;
            }
            if (hit == null) {
                hit = new Hit();
                hit.since = level.getGameTime();
                hit.at = where;
                all.add(hit);
            }
            hit.impulse.add(blow.impulse());
            if (blow.impulse().length() > hit.most) {
                hit.most = blow.impulse().length();
                hit.at = where;
            }
            if (blow.broken()) {
                out.add(BlockPos.asLong(blow.x(), blow.y(), blow.z()));
                speed.add(blow.body().velocity);
            }
        }
        if (out.isEmpty()) {
            return;
        }
        speed.div(Math.max(1, blows.stream().filter(Space.Blow::broken).count())).mul(0.5);
        final SupportFinder finder = new SupportFinder(level, Config.MAX_BLOCKS.get());
        while (!out.isEmpty()) {
            final List<BlockPos> part = new ArrayList<>();
            part.add(BlockPos.of(out.removeFirstLong()));
            for (int i = 0; i < part.size(); i++) {
                for (final Direction direction : Direction.values()) {
                    final BlockPos next = part.get(i).relative(direction);
                    if (out.remove(next.asLong())) {
                        part.add(next);
                    }
                }
            }
            part.removeIf(pos -> level.getBlockState(pos).isAir() || finder.isAnchor(level.getBlockState(pos), pos));
            if (part.size() >= 2 && Structures.room(level) > FLYING) {
                final FallingStructure piece = this.collapse(level, part, part.get(0), part.get(0), null);
                if (piece != null) {
                    piece.body.velocity.add(speed);
                }
            } else {
                part.forEach(pos -> level.destroyBlock(pos, true));
            }
        }
    }

    /** Whether the buildings that were hit still stand. One per tick, that takes a while. */
    private void judge(final ServerLevel level) {
        final List<Hit> all = this.hits.get(level);
        if (all == null || all.isEmpty()) {
            return;
        }
        final long now = level.getGameTime();
        all.removeIf(hit -> now < hit.since || now - hit.since >= (hit.judged > 0 ? KNOWN : hit.impulse.length() < HARMLESS ? BLOW_TICKS : Integer.MAX_VALUE));
        for (final Hit hit : all) {
            if (now - hit.since >= BLOW_TICKS * (1L + hit.looks) && hit.impulse.length() > 1.5 * hit.judged) {
                hit.judged = hit.impulse.length();
                hit.looks++;
                final Vector3d pushed = new Vector3d(hit.impulse);
                hit.impulse.zero();
                new Necks(level, (blocks, start, cause, lean) -> this.collapse(level, blocks, start, cause, lean)).struck(hit.at, pushed);
                return;
            }
        }
    }

    /** Looks for overloaded blocks, one tick after the change and only as long as the game keeps running smoothly. */
    private void checkLoads(final ServerLevel level) {
        final LongLinkedOpenHashSet changes = this.loads.get(level);
        if (changes == null || changes.isEmpty() && this.necks.getOrDefault(level, changes).isEmpty()) {
            return;
        }
        if (!Config.ENABLED.get() || !Config.LOAD_LIMITS.get()) {
            changes.clear();
            this.necks.remove(level);
            return;
        }
        final Stress.Collapse fall = (blocks, start, cause, lean) -> this.collapse(level, blocks, start, cause, lean);
        final Stress stress = new Stress(level, fall);
        final LongLinkedOpenHashSet later = this.necks.computeIfAbsent(level, l -> new LongLinkedOpenHashSet());
        final long end = System.nanoTime() + LOAD_TIME;
        while (!changes.isEmpty() && System.nanoTime() < end) {
            final long changed = changes.removeFirstLong();
            stress.check(BlockPos.of(changed));
            if (later.size() < MAX_PENDING) {
                later.add(changed);
            }
        }
        // What sticks out too far breaks off first, then comes what the rest stands on.
        final Necks necks = new Necks(level, fall);
        while (changes.isEmpty() && !later.isEmpty() && System.nanoTime() < end && !necks.check(BlockPos.of(later.removeFirstLong()))) {
            // all that is left waits for the next tick once something fell
        }
    }

    /** Deletes all structures. */
    static int clear(final ServerLevel level) {
        final List<FallingStructure> all = List.copyOf(Structures.in(level));
        all.forEach(FallingStructure::discard);
        return all.size();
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
    private static double speedToTip(final org.joml.Vector3dc center, final List<BlockPos> blocks, final BlockPos cause, final Vector3d direction) {
        final double height = Math.max(0.5, center.y() - cause.getY() - 1);
        double edge = 0.5;
        for (final BlockPos pos : blocks) {
            if (pos.getY() == cause.getY() + 1) {
                final double ahead = (pos.getX() + 0.5 - center.x()) * direction.x + (pos.getZ() + 0.5 - center.z()) * direction.z + 0.5;
                edge = Math.max(edge, Math.min(ahead, 3));
            }
        }
        final double lift = Math.sqrt(height * height + edge * edge) - height;
        return Math.clamp(1.4 * Math.sqrt(2 * Structures.GRAVITY * lift / (4.0 / 3 * (height * height + edge * edge))), 0.6, 3);
    }

    /** Helps a chopped trunk to tip over, turning around the stump. */
    private void pushOver(final ServerLevel level, final Body own, final List<BlockPos> blocks, final BlockPos cause, final @Nullable Vector3d lean) {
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
            speed = speedToTip(own.position, blocks, cause, direction);
        }
        if (direction != null) {
            final Vector3d turn = up.cross(direction, new Vector3d()).mul(speed);
            own.spin.add(turn);
            own.velocity.add(turn.cross(new Vector3d(own.position).sub(cause.getX() + 0.5, cause.getY() + 0.5, cause.getZ() + 0.5), new Vector3d()));
        }
    }

    private void collapseIfFloating(final ServerLevel level, final SupportFinder finder, final BlockPos start, final BlockPos cause) {
        final List<BlockPos> blocks = finder.findFloating(start);
        if (blocks != null) {
            this.collapse(level, blocks, start, cause, null);
        }
    }

    /** @param lean where the structure tips over by its own weight, if it does */
    private @Nullable FallingStructure collapse(final ServerLevel level, final List<BlockPos> blocks, final BlockPos start, final BlockPos cause, final @Nullable Vector3d lean) {
        // Splinters shall not keep a whole building in the air.
        if (Structures.room(level) <= (blocks.size() >= LARGE ? -Config.MAX_STRUCTURES.get() / 2 : 0)) {
            // Never fail silently: the player has to know why the blocks stay in the air.
            if (level.getGameTime() >= this.nextLimitWarning || level.getGameTime() < this.nextLimitWarning - WARNING_INTERVAL) {
                this.nextLimitWarning = level.getGameTime() + WARNING_INTERVAL;
                level.players().forEach(p -> p.displayClientMessage(Component.translatable("worldphysics.limit", Config.MAX_STRUCTURES.get()), true));
            }
            return null;
        }

        final FallingStructure structure;
        WorldPhysics.LOGGER.debug("{} blocks fall, starting with {} at {}, after a change at {} (now {})", blocks.size(), level.getBlockState(start), start, cause, level.getBlockState(cause));
        try {
            structure = Structures.start(level, blocks);
            this.pushOver(level, structure.body, blocks, cause, lean);
        } catch (final RuntimeException e) {
            WorldPhysics.LOGGER.error("Could not turn {} blocks at {} into a physics structure", blocks.size(), start, e);
            return null;
        }

        // The old blocks are removed silently. Tell the surroundings, so water flows in and leftover leaves decay.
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
        return structure;
    }
}
