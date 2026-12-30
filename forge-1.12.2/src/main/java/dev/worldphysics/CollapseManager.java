package dev.worldphysics;

import dev.worldphysics.engine.Body;
import dev.worldphysics.engine.Space;
import dev.worldphysics.joml.Vector3d;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongLinkedOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.block.state.IBlockState;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.init.Blocks;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.text.TextComponentTranslation;
import net.minecraft.world.World;
import net.minecraft.world.WorldServer;
import net.minecraftforge.event.world.BlockEvent;
import net.minecraftforge.event.world.WorldEvent;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/** Collects block changes and, once per tick, turns whatever lost its support into a falling structure. */
public final class CollapseManager {
    private static final int MAX_PENDING = 200_000;
    /** Nanoseconds per tick. */
    private static final long LOAD_TIME = 8_000_000;
    private static final int WARNING_INTERVAL = 100;
    /** Radians per second. */
    private static final double PUSH = 0.4;
    private static final int DECAY = 4;
    static final CollapseManager INSTANCE = new CollapseManager();

    private final LongOpenHashSet fluidMade = new LongOpenHashSet();
    private World fluidMadeWorld;
    private long nextLimitWarning;
    private final Map<World, LongLinkedOpenHashSet> pending = new IdentityHashMap<>();
    private final Map<World, LongLinkedOpenHashSet> loads = new IdentityHashMap<>();
    /** Where the load has been looked at, but not yet what everything stands on. */
    private final Map<World, LongLinkedOpenHashSet> necks = new IdentityHashMap<>();
    /** What was hit lately. */
    private final Map<World, List<Hit>> hits = new IdentityHashMap<>();
    private final Map<World, Long2ObjectOpenHashMap<Vector3d>> pushes = new IdentityHashMap<>();

    private CollapseManager() {
    }

    @SubscribeEvent
    public void onNeighborNotify(final BlockEvent.NeighborNotifyEvent event) {
        if (!(event.getWorld() instanceof WorldServer)) {
            return;
        }
        final WorldServer world = (WorldServer) event.getWorld();
        if (Within.of(world) != null) {
            return; // a block of a structure, not of the world
        }
        final BlockPos pos = event.getPos();
        Structures.wake(world, pos);
        Linking.changed(world, pos);
        // Leaves carry nothing, so they never matter.
        if (NaturalChanges.active() || !Config.enabled || Kind.of(event.getState()).natural || world == this.fluidMadeWorld && this.fluidMade.contains(pos.toLong())) {
            return;
        }
        final LongLinkedOpenHashSet changes = this.pending.computeIfAbsent(world, l -> new LongLinkedOpenHashSet());
        if (changes.size() < MAX_PENDING) {
            changes.add(pos.toLong());
        }
    }

    /** Cobblestone, stone or obsidian made by lava touching water, also outside of fluid ticks. */
    @SubscribeEvent
    public void onFluidPlaceBlock(final BlockEvent.FluidPlaceBlockEvent event) {
        if (event.getWorld() instanceof WorldServer) {
            if (event.getWorld() != this.fluidMadeWorld) {
                this.fluidMade.clear();
                this.fluidMadeWorld = event.getWorld();
            }
            this.fluidMade.add(event.getPos().toLong());
        }
    }

    @SubscribeEvent
    public void onUnload(final WorldEvent.Unload event) {
        final World world = event.getWorld();
        if (world instanceof WorldServer) {
            this.pending.remove(world);
            this.pushes.remove(world);
            this.loads.remove(world);
            this.necks.remove(world);
            this.hits.remove(world);
            this.fluidMade.clear();
            this.fluidMadeWorld = null;
        }
    }

    @SubscribeEvent
    public void onWorldTick(final TickEvent.WorldTickEvent event) {
        if (!(event.world instanceof WorldServer)) {
            return;
        }
        if (event.phase == TickEvent.Phase.START) {
            NaturalChanges.reset();
            return;
        }
        final WorldServer world = (WorldServer) event.world;
        this.tick(world);
        Structures.tick(world);
        Crushing.tick(world);
    }

    private void tick(final WorldServer world) {
        if (world == this.fluidMadeWorld) {
            this.fluidMade.clear();
        }
        final LongLinkedOpenHashSet changes = this.pending.get(world);
        this.judge(world);
        this.checkLoads(world);
        if (changes == null || changes.isEmpty()) {
            return;
        }
        if (!Config.enabled) {
            changes.clear();
            return;
        }

        final SupportFinder finder = new SupportFinder(world, Config.maxBlocks);
        final LongLinkedOpenHashSet later = this.loads.computeIfAbsent(world, l -> new LongLinkedOpenHashSet());
        while (!changes.isEmpty() && finder.inspected() < Config.searchBudget) {
            final long changed = changes.removeFirstLong();
            if (later.size() < MAX_PENDING) {
                later.add(changed);
            }
            this.check(world, finder, BlockPos.fromLong(changed));
        }
        for (final BlockPos notch : finder.notches()) {
            this.settle(world, notch);
        }
        if (changes.isEmpty()) {
            this.pushes.remove(world);
        }
    }

    /** What a building had to take at one place within a few ticks. */
    private static final class Hit {
        final Vector3d impulse = new Vector3d();
        /** The strongest push the building has stood here so far, and how often that was looked at. */
        double judged;
        int looks;
        double most;
        BlockPos at = BlockPos.ORIGIN;
        long since;
    }

    /** Ticks until a blow is judged, impulse that no building cares about, how many pieces of a wall may fly about, and how far away two blows count as one. */
    private static final int LARGE = 40;
    private static final int BLOW_TICKS = 6, HARMLESS = 300, FLYING = 40, SPREAD = 14, KNOWN = 60;

    /** Something heavy ran into the world. */
    void struck(final WorldServer world, final List<Space.Blow> blows) {
        final List<Hit> all = this.hits.computeIfAbsent(world, l -> new ArrayList<>());
        final LongLinkedOpenHashSet out = new LongLinkedOpenHashSet();
        final Vector3d speed = new Vector3d();
        for (final Space.Blow blow : blows) {
            final BlockPos where = new BlockPos(blow.x, blow.y, blow.z);
            Hit hit = null;
            for (final Hit other : all) {
                hit = hit == null && other.at.distanceSq(where) < SPREAD * SPREAD ? other : hit;
            }
            if (hit == null) {
                hit = new Hit();
                hit.since = world.getTotalWorldTime();
                hit.at = where;
                all.add(hit);
            }
            hit.impulse.add(blow.impulse);
            if (blow.impulse.length() > hit.most) {
                hit.most = blow.impulse.length();
                hit.at = where;
            }
            if (blow.broken) {
                out.add(new BlockPos(blow.x, blow.y, blow.z).toLong());
                speed.add(blow.body.velocity);
            }
        }
        if (out.isEmpty()) {
            return;
        }
        speed.div(Math.max(1, blows.stream().filter(b -> b.broken).count())).mul(0.5);
        final SupportFinder finder = new SupportFinder(world, Config.maxBlocks);
        while (!out.isEmpty()) {
            final List<BlockPos> part = new ArrayList<>();
            part.add(BlockPos.fromLong(out.removeFirstLong()));
            for (int i = 0; i < part.size(); i++) {
                for (final EnumFacing direction : EnumFacing.values()) {
                    final BlockPos next = part.get(i).offset(direction);
                    if (out.remove(next.toLong())) {
                        part.add(next);
                    }
                }
            }
            part.removeIf(pos -> world.isAirBlock(pos) || finder.isAnchor(world.getBlockState(pos), pos));
            if (part.size() >= 2 && Structures.room(world) > FLYING) {
                final FallingStructure piece = this.collapse(world, part, part.get(0), part.get(0), null);
                if (piece != null) {
                    piece.body.velocity.add(speed);
                }
            } else {
                part.forEach(pos -> world.destroyBlock(pos, true));
            }
        }
    }

    /** Whether the buildings that were hit still stand. One per tick, that takes a while. */
    private void judge(final WorldServer world) {
        final List<Hit> all = this.hits.get(world);
        if (all == null || all.isEmpty()) {
            return;
        }
        final long now = world.getTotalWorldTime();
        all.removeIf(hit -> now < hit.since || now - hit.since >= (hit.judged > 0 ? KNOWN : hit.impulse.length() < HARMLESS ? BLOW_TICKS : Integer.MAX_VALUE));
        for (final Hit hit : all) {
            if (now - hit.since >= BLOW_TICKS * (1L + hit.looks) && hit.impulse.length() > 1.5 * hit.judged) {
                hit.judged = hit.impulse.length();
                hit.looks++;
                final Vector3d pushed = new Vector3d(hit.impulse);
                hit.impulse.zero();
                new Necks(world, (blocks, start, cause, lean) -> this.collapse(world, blocks, start, cause, lean)).struck(hit.at, pushed);
                return;
            }
        }
    }

    /** Looks for overloaded blocks, one tick after the change and only as long as the game keeps running smoothly. */
    private void checkLoads(final WorldServer world) {
        final LongLinkedOpenHashSet changes = this.loads.get(world);
        if (changes == null || changes.isEmpty() && this.necks.getOrDefault(world, changes).isEmpty()) {
            return;
        }
        if (!Config.enabled || !Config.loadLimits) {
            changes.clear();
            this.necks.remove(world);
            return;
        }
        final Stress.Collapse fall = (blocks, start, cause, lean) -> this.collapse(world, blocks, start, cause, lean);
        final Stress stress = new Stress(world, fall);
        final LongLinkedOpenHashSet later = this.necks.computeIfAbsent(world, l -> new LongLinkedOpenHashSet());
        final long end = System.nanoTime() + LOAD_TIME;
        while (!changes.isEmpty() && System.nanoTime() < end) {
            final long changed = changes.removeFirstLong();
            stress.check(BlockPos.fromLong(changed));
            if (later.size() < MAX_PENDING) {
                later.add(changed);
            }
        }
        // What sticks out too far breaks off first, then comes what the rest stands on.
        final Necks necks = new Necks(world, fall);
        while (changes.isEmpty() && !later.isEmpty() && System.nanoTime() < end && !necks.check(BlockPos.fromLong(later.removeFirstLong()))) {
            // all that is left waits for the next tick once something fell
        }
    }

    /** Deletes all structures. */
    static int clear(final World world) {
        final List<FallingStructure> all = new ArrayList<>(Structures.in(world));
        all.forEach(FallingStructure::discard);
        return all.size();
    }

    private void check(final WorldServer world, final SupportFinder finder, final BlockPos changed) {
        this.collapseIfFloating(world, finder, changed, changed);
        for (int dx = -1; dx <= 1; dx++) {
            for (int dy = -1; dy <= 1; dy++) {
                for (int dz = -1; dz <= 1; dz++) {
                    final int steps = Math.abs(dx) + Math.abs(dy) + Math.abs(dz);
                    if (steps == 0) {
                        continue;
                    }
                    final BlockPos neighbor = changed.add(dx, dy, dz);
                    if (steps > 1) {
                        final IBlockState state = finder.state(neighbor.getX(), neighbor.getY(), neighbor.getZ());
                        if (state == null || !Kind.of(state).log) {
                            continue;
                        }
                    }
                    this.collapseIfFloating(world, finder, neighbor, changed);
                }
            }
        }
    }

    /** Remembers where a structure should lean once the change at that position makes it fall. */
    void pushNext(final WorldServer world, final BlockPos cause, final Vector3d direction) {
        this.pushes.computeIfAbsent(world, l -> new Long2ObjectOpenHashMap<>()).put(cause.toLong(), direction);
    }

    /** A player walked into a notched trunk. */
    void topple(final WorldServer world, final BlockPos notch, final Vector3d direction) {
        this.pushNext(world, notch, direction);
        final SupportFinder finder = new SupportFinder(world, Config.maxBlocks, notch);
        this.collapseIfFloating(world, finder, notch.offset(SlantedBlock.up(world.getBlockState(notch))), notch);
        this.pushes.get(world).remove(notch.toLong());
    }

    /** Lets go of whatever has become too heavy or too lopsided for a notch. */
    private void settle(final WorldServer world, final BlockPos notch) {
        final IBlockState state = world.getBlockState(notch);
        if (!(state.getBlock() instanceof SlantedBlock)) {
            return; // fell together with something else
        }
        final EnumFacing up = SlantedBlock.up(state);
        final BlockPos end = notch.offset(up);
        final List<BlockPos> beyond = new SupportFinder(world, Config.maxBlocks, notch).findFloating(end);
        if (beyond != null) {
            final Vector3d direction = up == EnumFacing.UP ? Balance.tips(world, notch, beyond) : null;
            if (direction != null || (up != EnumFacing.UP && Balance.snaps(world, notch, beyond))) {
                this.collapse(world, beyond, end, notch, direction);
            }
            return;
        }
        // The other way round: the notched end itself hangs on the rest.
        final List<BlockPos> hanging = new SupportFinder(world, Config.maxBlocks, notch).findFloating(notch);
        if (hanging != null && (up == EnumFacing.UP ? SlantedBlock.total(state) >= 3 : Balance.snaps(world, notch, hanging))) {
            this.collapse(world, hanging, notch, notch, null);
        }
    }

    /** How fast a standing trunk has to turn so that it gets over its own edge, with some reserve. */
    private static double speedToTip(final Vector3d center, final List<BlockPos> blocks, final BlockPos cause, final Vector3d direction) {
        final double height = Math.max(0.5, center.y - cause.getY() - 1);
        double edge = 0.5;
        for (final BlockPos pos : blocks) {
            if (pos.getY() == cause.getY() + 1) {
                final double ahead = (pos.getX() + 0.5 - center.x) * direction.x + (pos.getZ() + 0.5 - center.z) * direction.z + 0.5;
                edge = Math.max(edge, Math.min(ahead, 3));
            }
        }
        final double lift = Math.sqrt(height * height + edge * edge) - height;
        return Masses.clamp(1.4 * Math.sqrt(2 * Structures.GRAVITY * lift / (4.0 / 3 * (height * height + edge * edge))), 0.6, 3);
    }

    /** Helps a chopped trunk to tip over, turning around the stump. */
    private void pushOver(final WorldServer world, final Body own, final List<BlockPos> blocks, final BlockPos cause, final Vector3d lean) {
        final IBlockState stump = world.getBlockState(cause);
        final Long2ObjectOpenHashMap<Vector3d> wanted = this.pushes.get(world);
        Vector3d direction = lean != null ? lean : wanted == null ? null : wanted.get(cause.toLong());
        Vector3d up = new Vector3d(0, 1, 0);
        double speed = PUSH;
        if (direction == null && SlantedBlock.severed(stump)) {
            final EnumFacing front = ((SlantedBlock) stump.getBlock()).front, end = SlantedBlock.up(stump);
            direction = new Vector3d(front.getXOffset(), front.getYOffset(), front.getZOffset());
            up = new Vector3d(end.getXOffset(), end.getYOffset(), end.getZOffset());
        } else if (direction != null && lean == null) {
            speed = speedToTip(own.position, blocks, cause, direction);
        }
        if (direction != null) {
            final Vector3d turn = up.cross(direction, new Vector3d()).mul(speed);
            own.spin.add(turn);
            own.velocity.add(turn.cross(new Vector3d(own.position).sub(cause.getX() + 0.5, cause.getY() + 0.5, cause.getZ() + 0.5), new Vector3d()));
        }
    }

    private void collapseIfFloating(final WorldServer world, final SupportFinder finder, final BlockPos start, final BlockPos cause) {
        final List<BlockPos> blocks = finder.findFloating(start);
        if (blocks != null) {
            this.collapse(world, blocks, start, cause, null);
        }
    }

    /** @param lean where the structure tips over by its own weight, if it does */
    private FallingStructure collapse(final WorldServer world, final List<BlockPos> blocks, final BlockPos start, final BlockPos cause, final Vector3d lean) {
        // Splinters shall not keep a whole building in the air.
        if (Structures.room(world) <= (blocks.size() >= LARGE ? -Config.maxStructures / 2 : 0)) {
            // Never fail silently: the player has to know why the blocks stay in the air.
            final long now = world.getTotalWorldTime();
            if (now >= this.nextLimitWarning || now < this.nextLimitWarning - WARNING_INTERVAL) {
                this.nextLimitWarning = now + WARNING_INTERVAL;
                for (final EntityPlayer player : world.playerEntities) {
                    player.sendStatusMessage(new TextComponentTranslation("worldphysics.limit", Config.maxStructures), true);
                }
            }
            return null;
        }

        final FallingStructure structure;
        WorldPhysics.LOGGER.debug("{} blocks fall, starting with {} at {}, after a change at {} (now {})", blocks.size(), world.getBlockState(start), start, cause, world.getBlockState(cause));
        final LongOpenHashSet logs = new LongOpenHashSet();
        for (final BlockPos pos : blocks) {
            if (Kind.of(world.getBlockState(pos)).log) {
                logs.add(pos.toLong());
            }
        }
        try {
            structure = Structures.start(world, blocks);
            this.pushOver(world, structure.body, blocks, cause, lean);
        } catch (final RuntimeException e) {
            WorldPhysics.LOGGER.error("Could not turn {} blocks at {} into a physics structure", blocks.size(), start, e);
            return null;
        }

        // The old blocks are removed silently. Tell the surroundings, so water flows in and leftover leaves decay.
        for (final BlockPos pos : blocks) {
            for (final EnumFacing direction : EnumFacing.values()) {
                if (!world.isAirBlock(pos.offset(direction))) {
                    world.notifyNeighborsOfStateChange(pos, Blocks.AIR, true);
                    break;
                }
            }
        }
        final LongOpenHashSet told = new LongOpenHashSet();
        for (final long log : logs.toLongArray()) {
            for (final BlockPos.MutableBlockPos near : BlockPos.getAllInBoxMutable(BlockPos.fromLong(log).add(-DECAY, -DECAY, -DECAY), BlockPos.fromLong(log).add(DECAY, DECAY, DECAY))) {
                if (told.add(near.toLong()) && world.isBlockLoaded(near)) {
                    final IBlockState state = world.getBlockState(near);
                    if (state.getBlock().isLeaves(state, world, near)) {
                        state.getBlock().beginLeavesDecay(state, world, near.toImmutable());
                    }
                }
            }
        }
        return structure;
    }
}
