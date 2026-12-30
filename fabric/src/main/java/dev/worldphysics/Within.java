package dev.worldphysics;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.AbstractFurnaceBlock;
import net.minecraft.world.level.block.BaseFireBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.BrewingStandBlock;
import net.minecraft.world.level.block.ButtonBlock;
import net.minecraft.world.level.block.ComparatorBlock;
import net.minecraft.world.level.block.DispenserBlock;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.block.FireBlock;
import net.minecraft.world.level.block.HopperBlock;
import net.minecraft.world.level.block.LeverBlock;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.NetherPortalBlock;
import net.minecraft.world.level.block.NoteBlock;
import net.minecraft.world.level.block.RedstoneLampBlock;
import net.minecraft.world.level.block.RepeaterBlock;
import net.minecraft.world.level.block.TrapDoorBlock;
import net.minecraft.world.level.block.entity.AbstractFurnaceBlockEntity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BrewingStandBlockEntity;
import net.minecraft.world.level.block.entity.HopperBlockEntity;
import net.minecraft.world.level.block.piston.PistonBaseBlock;
import net.minecraft.world.level.block.piston.PistonHeadBlock;
import net.minecraft.world.level.block.piston.PistonStructureResolver;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.PistonType;
import net.minecraft.world.level.entity.LevelEntityGetter;
import net.minecraft.world.level.material.PushReaction;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.ticks.ScheduledTick;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3d;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * Lets the blocks of a structure work by the rules of the game itself. For a moment the level shows the blocks of the structure
 * instead of its own, in the coordinates of the structure, and takes every change for it. So doors, switches, redstone, furnaces
 * and placing blocks need no rules of their own. The mixins of the level ask here.
 */
public final class Within {
    /** New blocks may reach this far into others, since nothing lies perfectly straight. */
    private static final double SLACK = 0.15;
    /** One for each side, as both may run in the same game. */
    private static @Nullable Within server, client;

    private final FallingStructure structure;
    private final Level level;
    private final Thread thread = Thread.currentThread();
    private final Map<BlockPos, BlockState> changes = new LinkedHashMap<>();
    /** Those somebody asked for. None is remembered as null. */
    private final Map<BlockPos, @Nullable BlockEntity> entities = new HashMap<>();
    /** Items, lit TNT and the like that came into being. */
    private final List<Entity> made = new ArrayList<>();
    private boolean refused, pouring;
    /** What pistons moved, for whoever watches. */
    private final List<Sliding.Slide> slides = new ArrayList<>();
    /** Pistons and notes wait until everything else is done, as in the world. */
    private final ArrayDeque<Runnable> events = new ArrayDeque<>();

    private Within(final FallingStructure structure) {
        this.structure = structure;
        this.level = structure.level();
    }

    /** @return the structure this level stands for at the moment, or null */
    public static @Nullable Within of(final Level level) {
        final Within within = level.isClientSide() ? client : server;
        return within != null && within.level == level && within.thread == Thread.currentThread() ? within : null;
    }

    /** The same for things that do not know their level. */
    public static @Nullable Within onServer() {
        final Within within = server;
        return within != null && within.thread == Thread.currentThread() ? within : null;
    }

    private void set(final @Nullable Within now) {
        if (this.level.isClientSide()) {
            client = now;
        } else {
            server = now;
        }
    }

    /**
     * @param work whether its changes are to be kept
     * @return whether they were
     */
    static boolean run(final FallingStructure structure, final Predicate<Within> work) {
        if (of(structure.level()) != null || structure.isRemoved()) {
            return false;
        }
        final Within within = new Within(structure);
        boolean keep = false;
        within.set(within);
        try {
            keep = work.test(within);
            for (int i = 0; keep && i < 64 && !within.events.isEmpty(); i++) {
                within.events.poll().run();
            }
        } catch (final RuntimeException e) {
            // Blocks of other mods may not expect this. Better a furnace that goes out than a world that cannot be opened any more.
            WorldPhysics.LOGGER.error("A block in {} does not work there, nothing was changed", structure, e);
            structure.cooking.clear();
            keep = false;
        } finally {
            within.set(null);
        }
        if (keep) {
            within.finish();
        }
        return keep;
    }

    /** A look at the real world in between. */
    <T> T outside(final Supplier<T> look) {
        this.set(null);
        try {
            return look.get();
        } finally {
            this.set(this);
        }
    }

    // ---- What the level answers

    public BlockState state(final BlockPos pos) {
        final BlockState changed = this.changes.get(pos);
        return changed != null ? changed : this.before(pos);
    }

    /** What is really there in the world. */
    static BlockState real(final Level level, final BlockPos pos) {
        final Within within = of(level);
        return within == null ? level.getBlockState(pos) : within.outside(() -> level.getBlockState(pos));
    }

    private BlockState before(final BlockPos pos) {
        final int cell = this.structure.cell(pos.getX(), pos.getY(), pos.getZ());
        return cell < 0 ? Blocks.AIR.defaultBlockState() : this.structure.states[cell];
    }

    public @Nullable BlockEntity entity(final BlockPos pos) {
        if (this.entities.containsKey(pos)) {
            return this.entities.get(pos);
        }
        final BlockPos at = pos.immutable();
        final int cell = this.structure.cell(at.getX(), at.getY(), at.getZ());
        BlockEntity entity = null;
        if (cell >= 0 && this.structure.contents.length > cell && this.structure.contents[cell] != null) {
            final Opening.Inside inside = Opening.inside(this.structure, cell);
            entity = inside != null ? inside.entity : this.structure.blockEntity(cell, at);
            if (entity != null) {
                entity.setLevel(this.level);
            }
        }
        this.entities.put(at, entity);
        return entity;
    }

    public void entity(final BlockPos pos, final @Nullable BlockEntity entity) {
        this.entities.put(pos.immutable(), entity);
    }

    /** The same steps as in the level itself. */
    public boolean change(final BlockPos pos, final BlockState wanted, final int flags, final int limit) {
        final BlockPos at = pos.immutable();
        final BlockState old = this.state(at);
        final BlockState state = wanted.getValueOrElse(BlockStateProperties.WATERLOGGED, false) ? wanted.setValue(BlockStateProperties.WATERLOGGED, false) : wanted;
        if (old == state || !(this.level instanceof final ServerLevel on)) {
            return false;
        }
        final boolean liquid = state.getBlock() instanceof LiquidBlock;
        if (liquid && (Flowing.wet(state) ? !this.pouring : old.getBlock() instanceof LiquidBlock)) {
            return false; // see Flowing
        }
        if (state.getBlock() instanceof NetherPortalBlock || liquid && !this.pouring || !this.pouring && (old.isAir() || Flowing.wet(old)) && !state.isAir() && !this.outside(() -> this.room(at, state))) {
            this.refused = true;
            return false;
        }
        final BlockEntity entity = old.hasBlockEntity() ? this.entity(at) : null;
        this.changes.put(at, state);
        final boolean other = !old.is(state.getBlock());
        //#if >=1.21.5
        if (entity != null && (other || !entity.isValidBlockState(state))) {
            entity.preRemoveSideEffects(at, old); // chests spill what is in them
        }
        //#else
        //$$ if (other && (entity != null || old.isSignalSource() || old.getBlock() instanceof PistonHeadBlock)) {
        //$$     old.onRemove(on, at, state, (flags & Block.UPDATE_MOVE_BY_PISTON) != 0); // chests spill what is in them
        //$$     if (!this.state(at).is(state.getBlock())) {
        //$$         return false;
        //$$     }
        //$$ }
        //#endif
        if (other) {
            final BlockEntity next = state.getBlock() instanceof final EntityBlock block ? block.newBlockEntity(at, state) : null;
            if (next != null) {
                next.setLevel(this.level);
            }
            this.entities.put(at, next);
        } else if (entity != null) {
            entity.setBlockState(state);
        }
        //#if >=1.21.5
        if (other && (old.isSignalSource() || old.getBlock() instanceof PistonHeadBlock)) {
            old.affectNeighborsAfterRemoval(on, at, false);
        }
        //#endif
        if (state.isSignalSource() || state.getBlock() instanceof BaseFireBlock) {
            state.onPlace(on, at, old, false);
        }
        if ((flags & Block.UPDATE_NEIGHBORS) != 0) {
            on.updateNeighborsAt(at, old.getBlock());
            if (state.hasAnalogOutputSignal()) {
                on.updateNeighbourForOutputSignal(at, state.getBlock());
            }
        }
        if ((flags & Block.UPDATE_KNOWN_SHAPE) == 0 && limit > 0) {
            final int next = flags & ~(Block.UPDATE_NEIGHBORS | Block.UPDATE_SUPPRESS_DROPS);
            old.updateIndirectNeighbourShapes(on, at, next, limit - 1);
            state.updateNeighbourShapes(on, at, next, limit - 1);
            state.updateIndirectNeighbourShapes(on, at, next, limit - 1);
        }
        return true;
    }

    /** Water comes and goes. */
    void pour(final Map<BlockPos, BlockState> water) {
        this.pouring = true;
        water.forEach((pos, state) -> {
            if (!state.isAir()) {
                Flowing.wash((ServerLevel) this.level, pos, this.state(pos));
            }
            this.level.setBlock(pos, state, Block.UPDATE_ALL);
        });
        this.pouring = false;
    }

    /** Whether the world leaves room for water there. */
    boolean open(final BlockPos pos) {
        final BlockPos at = this.toWorld(pos);
        return this.structure.states.length + this.changes.size() < Config.MAX_BLOCKS.get() && this.outside(() -> this.level.isInWorldBounds(at) && !Materials.isFull(this.level.getBlockState(at)));
    }

    /** Ticks for switches and the like. Leaves, sand and water stay as they are while they lie around. */
    public void schedule(final ScheduledTick<?> tick) {
        if (tick.type() instanceof final Block block && works(block) && !this.scheduled(tick.pos(), block)) {
            long time = tick.triggerTick();
            if (block instanceof FireBlock) {
                // A large house burns in fewer, larger steps, since every step changes the whole structure.
                time += Math.floorMod(-time, (long) Math.clamp(this.structure.states.length / 50, 1, 40));
            }
            this.structure.ticks.add(new ScheduledTick<>(block, tick.pos().immutable(), time, tick.priority(), tick.subTickOrder()));
        }
    }

    public boolean scheduled(final BlockPos pos, final Object type) {
        return this.structure.ticks.stream().anyMatch(t -> t.type() == type && t.pos().equals(pos));
    }

    public void add(final Entity entity) {
        this.made.add(entity);
    }

    public void event(final BlockPos pos, final Block block, final int a, final int b) {
        final BlockPos at = pos.immutable();
        if (block instanceof PistonBaseBlock) {
            this.events.add(() -> this.piston(at, a == PistonBaseBlock.TRIGGER_EXTEND));
        } else if (block instanceof NoteBlock) {
            this.events.add(() -> {
                final BlockState state = this.state(at);
                if (state.is(block)) {
                    state.triggerEvent(this.level, at, a, b);
                }
            });
        }
    }

    /** What moves is found by the rules of the game. It arrives at once, only players see it slide. For terrain and other structures see Pushing. */
    private void piston(final BlockPos pos, final boolean out) {
        final BlockState base = this.state(pos);
        if (!(base.getBlock() instanceof PistonBaseBlock) || base.getValue(PistonBaseBlock.EXTENDED) == out || !(this.level instanceof final ServerLevel on)) {
            return;
        }
        final Direction way = base.getValue(PistonBaseBlock.FACING), to = out ? way : way.getOpposite();
        final boolean sticky = base.is(Blocks.STICKY_PISTON);
        final BlockPos arm = pos.relative(way);
        final Map<BlockPos, BlockState> after = new LinkedHashMap<>();
        after.put(pos, base.setValue(PistonBaseBlock.EXTENDED, out));
        final BlockState head = this.state(arm);
        if (!out && head.is(Blocks.PISTON_HEAD)) {
            this.changes.put(arm, Blocks.AIR.defaultBlockState()); // it is in nobodys way
            after.put(arm, Blocks.AIR.defaultBlockState());
        }
        final Map<BlockPos, BlockState> slide = new HashMap<>();
        if (!out && head.is(Blocks.PISTON_HEAD)) {
            slide.put(pos, head);
        }
        final Map<BlockPos, BlockState> before = new HashMap<>(Map.of(pos, base, arm, head));
        if (out || sticky && this.pulls(arm.relative(way), way)) {
            final PistonStructureResolver found = new PistonStructureResolver(this.level, pos, way, out);
            final boolean moves = found.resolve() && this.free(found, to, arm, out);
            if (!moves && out) {
                return;
            }
            if (moves) {
                for (final BlockPos popped : found.getToDestroy().reversed()) {
                    final BlockState state = this.state(popped);
                    before.put(popped, state);
                    Block.dropResources(state, this.level, popped, state.hasBlockEntity() ? this.entity(popped) : null);
                    this.change(popped, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE, 512);
                }
                final Map<BlockPos, BlockState> pushed = new LinkedHashMap<>();
                found.getToPush().forEach(p -> pushed.put(p.immutable(), this.state(p)));
                pushed.forEach((p, state) -> {
                    before.put(p, state);
                    before.putIfAbsent(p.relative(to), this.state(p.relative(to)));
                    after.put(p, Blocks.AIR.defaultBlockState());
                });
                pushed.forEach((p, state) -> {
                    after.put(p.relative(to), state);
                    slide.put(p.relative(to), state);
                });
            }
            if (out) {
                after.put(arm, Blocks.PISTON_HEAD.defaultBlockState().setValue(PistonHeadBlock.FACING, way)
                        .setValue(PistonHeadBlock.TYPE, sticky ? PistonType.STICKY : PistonType.DEFAULT));
                slide.put(arm, after.get(arm));
            }
        }
        this.slides.add(new Sliding.Slide(this.structure.getId(), pos, out ? Blocks.AIR.defaultBlockState() : base, to, slide));
        // First everything is in its place, then the neighbours hear of it.
        after.forEach((p, state) -> {
            this.changes.put(p, state);
            this.entities.put(p, null); // nothing with contents can be pushed
        });
        after.forEach((p, state) -> {
            final BlockState old = before.get(p);
            old.updateIndirectNeighbourShapes(on, p, Block.UPDATE_CLIENTS);
            state.updateNeighbourShapes(on, p, Block.UPDATE_CLIENTS);
            state.updateIndirectNeighbourShapes(on, p, Block.UPDATE_CLIENTS);
        });
        after.forEach((p, state) -> {
            final BlockState old = before.get(p);
            if (!old.is(state.getBlock())) {
                if (old.isSignalSource()) {
                    //#if >=1.21.5
                    old.affectNeighborsAfterRemoval(on, p, true);
                    //#else
                    //$$ old.onRemove(on, p, state, true);
                    //#endif
                }
                if (state.isSignalSource()) {
                    state.onPlace(on, p, old, true);
                }
            }
            on.updateNeighborsAt(p, old.getBlock());
            on.neighborChanged(p, state.getBlock(), null);
        });
        on.playSound(null, pos, out ? SoundEvents.PISTON_EXTEND : SoundEvents.PISTON_CONTRACT, SoundSource.BLOCKS, 0.5F, on.getRandom().nextFloat() * 0.2F + 0.6F);
    }

    /** Whether a sticky piston takes this block along. */
    private boolean pulls(final BlockPos pos, final Direction way) {
        final BlockState state = this.state(pos);
        return !state.isAir() && PistonBaseBlock.isPushable(state, this.level, pos, way.getOpposite(), false, way)
                && (state.getPistonPushReaction() == PushReaction.PUSH_PULL || state.getBlock() instanceof PistonBaseBlock);
    }

    /** Whether nothing outside the structure stops the piston, after it has pushed away what it can. People are pushed away, see Standing. */
    private boolean free(final PistonStructureResolver found, final Direction to, final BlockPos arm, final boolean out) {
        final List<BlockPos> pushed = found.getToPush();
        if (this.structure.states.length + this.changes.size() >= Config.MAX_BLOCKS.get()) {
            return false;
        }
        final List<Vec3> front = new ArrayList<>();
        if (out && this.state(arm).isAir()) {
            front.addAll(points(this.structure, arm, Standing.boxes(Blocks.STONE.defaultBlockState())));
        }
        for (final BlockPos pos : pushed) {
            final BlockPos next = pos.relative(to);
            if (!pushed.contains(next) && this.state(next).isAir()) {
                front.addAll(points(this.structure, next, Standing.boxes(this.state(pos))));
            }
        }
        final Pushing pushing = new Pushing(this.structure, this.structure.turn(new Vec3(to.getStepX(), to.getStepY(), to.getStepZ())), front, List.copyOf(pushed));
        return this.outside(pushing::makeRoom);
    }

    /** The items that lie in a box of the structure. Nothing falls into a hopper that lies on its side. */
    void items(final LevelEntityGetter<Entity> all, final AABB box, final Consumer<Entity> output) {
        if (this.turn(new Vec3(0, 1, 0)).y > 0.3) {
            final double size = Math.sqrt(box.getXsize() * box.getXsize() + box.getYsize() * box.getYsize() + box.getZsize() * box.getZsize());
            all.get(AABB.ofSize(this.toWorld(box.getCenter()), size, size, size), entity -> {
                if (entity instanceof ItemEntity && box.inflate(0.125).contains(this.structure.toLocal(entity.getBoundingBox().getCenter()))) {
                    output.accept(entity);
                }
            });
        }
    }

    /** Rain falls on a structure unless another part of it is above. */
    public boolean raining(final BlockPos pos) {
        if (!this.level.isRaining()) {
            return false;
        }
        final Vec3 at = this.structure.toWorld(Vec3.atCenterOf(pos));
        for (int i = 1; i < 32; i++) {
            final BlockPos over = BlockPos.containing(this.structure.toLocal(at.add(0, i, 0)));
            if (!over.equals(pos) && !Standing.boxes(this.state(over)).isEmpty()) {
                return false;
            }
        }
        return this.outside(() -> this.level.isRainingAt(BlockPos.containing(at)));
    }

    public boolean spreadsFire(final BlockPos pos) {
        return this.outside(() -> Kindling.spreads((ServerLevel) this.level, this.toWorld(pos)));
    }

    /** Green stars of something that grows. */
    public void sparkle(final BlockPos pos) {
        final Vec3 at = this.toWorld(Vec3.atCenterOf(pos));
        ((ServerLevel) this.level).sendParticles(ParticleTypes.HAPPY_VILLAGER, at.x, at.y, at.z, 15, 0.4, 0.4, 0.4, 0);
    }

    /** What a block of the structure gets from the world next to it. */
    int received(final BlockPos pos, final Direction way, final boolean direct) {
        if (this.structure.link == null || !this.state(pos).isAir()) {
            return 0;
        }
        final BlockPos at = this.toWorld(pos);
        final Direction real = this.structure.toWorld(way);
        final BlockPos asks = pos.relative(way.getOpposite());
        int wired = 0;
        if (!direct && this.state(asks).is(Blocks.REDSTONE_WIRE)) {
            final BlockPos wire = Linking.wire(this.level, this.structure, asks, way, at);
            if (wire != null) {
                wired = Math.max(0, real(this.level, wire).getValue(BlockStateProperties.POWER) - 1);
                if (wire.equals(at)) {
                    return wired;
                }
            }
        }
        return Math.max(wired, this.outside(() -> Linking.withoutStructures(() -> direct ? this.level.getDirectSignal(at, real) : this.level.getSignal(at, real))));
    }

    public Vec3 toWorld(final Vec3 local) {
        return this.structure.toWorld(local);
    }

    public BlockPos toWorld(final BlockPos local) {
        return BlockPos.containing(this.structure.toWorld(Vec3.atCenterOf(local)));
    }

    public Vec3 turn(final Vec3 way) {
        return this.structure.turn(way);
    }

    FallingStructure structure() {
        return this.structure;
    }

    /** Whether a new block did not get its place. */
    boolean refused() {
        return this.refused;
    }

    /** Nothing drops, as when a door is broken in creative mode. */
    void noDrops() {
        this.made.clear();
    }

    // ---- What becomes of it

    private void finish() {
        final FallingStructure s = this.structure;
        this.changes.entrySet().removeIf(e -> e.getValue() == this.before(e.getKey()));
        final Vector3d speed = s.body == null ? new Vector3d() : s.body.velocity;
        for (final Entity entity : this.made) {
            entity.setDeltaMovement(this.turn(entity.getDeltaMovement()).add(new Vec3(speed.x, speed.y, speed.z).scale(0.05)));
            entity.setPos(s.toWorld(entity.position()));
        }

        boolean rebuild = false;
        for (final Map.Entry<BlockPos, BlockState> change : this.changes.entrySet()) {
            final BlockState old = this.before(change.getKey()), state = change.getValue();
            rebuild |= old.isAir() || state.isAir() || state.getBlock() instanceof SlantedBlock || !alike(old, state);
        }
        final Map<BlockPos, @Nullable CompoundTag> contents = new HashMap<>();
        for (final Map.Entry<BlockPos, @Nullable BlockEntity> entry : this.entities.entrySet()) {
            final BlockPos pos = entry.getKey();
            final BlockEntity entity = entry.getValue();
            final Opening.Inside inside = s.opened.get(pos);
            if (entity != null && inside != null && inside.entity == entity) {
                inside.stale = true;
                continue;
            }
            final int cell = s.cell(pos.getX(), pos.getY(), pos.getZ());
            final CompoundTag saved = entity == null ? null : entity.saveWithFullMetadata(s.registryAccess()), old = cell < 0 ? null : s.contents[cell];
            if (saved == null ? old != null : !saved.equals(old)) {
                contents.put(pos, saved);
                rebuild |= entity instanceof SlantedBlockEntity;
            }
        }
        s.flows |= !this.changes.isEmpty();
        if (s.link != null && !this.changes.isEmpty()) {
            s.link.touched = true;
        }
        if (rebuild) {
            s.rearrange(this.changes, contents);
        } else {
            contents.forEach((pos, saved) -> {
                final int cell = s.cell(pos.getX(), pos.getY(), pos.getZ());
                if (cell >= 0) {
                    s.contents[cell] = saved;
                }
            });
            if (!this.changes.isEmpty()) {
                s.show(this.changes);
                Structures.send(s, new Hitting.Changed(s.getId(), Map.copyOf(this.changes)));
            }
        }
        this.slides.forEach(slide -> Structures.send(s, slide));
        this.made.forEach(this.level::addFreshEntity);
    }

    /** Whether the physics do not notice the difference. */
    private static boolean alike(final BlockState a, final BlockState b) {
        return a.is(b.getBlock()) && Masses.of(a, null) == Masses.of(b, null) && Standing.boxes(a).equals(Standing.boxes(b));
    }

    /** Whether nothing in the world is in the way of a new block, neither terrain nor other structures nor somebody standing there. */
    private boolean room(final BlockPos pos, final BlockState state) {
        final int most = Config.MAX_BLOCKS.get();
        if (this.structure.states.length + this.changes.size() >= most) {
            return false;
        }
        final Vec3 middle = this.structure.toWorld(Vec3.atCenterOf(pos));
        if (!this.level.isInWorldBounds(BlockPos.containing(middle))) {
            return false;
        }
        final List<AABB> boxes = Standing.boxes(state);
        if (boxes.isEmpty()) {
            final BlockState there = this.level.getBlockState(BlockPos.containing(middle));
            return !Materials.isFull(there) && !(state.getBlock() instanceof BaseFireBlock && !there.getFluidState().isEmpty());
        }
        for (final AABB box : boxes) {
            if (points(this.structure, pos, List.of(box)).stream().anyMatch(at -> Pushing.taken(this.level, this.structure, at))) {
                return false;
            }
        }
        for (final Entity entity : this.level.getEntities((Entity) null, AABB.ofSize(middle, 2, 2, 2), e -> e.blocksBuilding && !e.isSpectator())) {
            final AABB body = entity.getBoundingBox();
            for (double x = 0; x <= 1; x += 0.5) {
                for (double z = 0; z <= 1; z += 0.5) {
                    for (double y = 0; y <= 1; y += 0.125) {
                        final Vec3 local = this.structure.toLocal(new Vec3(body.minX + x * body.getXsize(), body.minY + y * body.getYsize(), body.minZ + z * body.getZsize()))
                                .subtract(pos.getX(), pos.getY(), pos.getZ());
                        if (boxes.stream().anyMatch(box -> box.deflate(0.05).contains(local))) {
                            return false;
                        }
                    }
                }
            }
        }
        return true;
    }

    /** Points inside of a block of the structure that stand for all of it, in the world. */
    static List<Vec3> points(final FallingStructure structure, final BlockPos pos, final List<AABB> boxes) {
        final List<Vec3> all = new ArrayList<>(27 * boxes.size());
        for (final AABB box : boxes) {
            for (int i = 0; i < 27; i++) {
                all.add(structure.toWorld(new Vec3(pos.getX() + between(box.minX, box.maxX, i % 3), pos.getY() + between(box.minY, box.maxY, i / 3 % 3), pos.getZ() + between(box.minZ, box.maxZ, i / 9))));
            }
        }
        return all;
    }

    private static double between(final double from, final double to, final int which) {
        final double half = Math.max(0, (to - from) / 2 - SLACK);
        return (from + to) / 2 + (which - 1) * half;
    }

    // ---- What uses it

    private static boolean works(final Block block) {
        return block.defaultBlockState().isSignalSource() || block instanceof RedstoneLampBlock || block instanceof DispenserBlock || block instanceof FireBlock;
    }

    /** Doors, switches and the like. */
    static boolean clickable(final BlockState state) {
        final Block block = state.getBlock();
        return block instanceof final DoorBlock door ? door.type().canOpenByHand()
                : block instanceof TrapDoorBlock ? !state.is(Blocks.IRON_TRAPDOOR)
                : block instanceof FenceGateBlock || block instanceof LeverBlock || block instanceof ButtonBlock || block instanceof RepeaterBlock
                || block instanceof ComparatorBlock || block instanceof NoteBlock;
    }

    /** @param hit in the coordinates of the structure */
    static boolean click(final ServerPlayer player, final FallingStructure structure, final BlockHitResult hit) {
        return run(structure, within -> within.state(hit.getBlockPos()).useWithoutItem(player.level(), player, hit).consumesAction());
    }

    /** What does something in every tick. */
    static boolean cooks(final BlockState state) {
        return state.getBlock() instanceof AbstractFurnaceBlock || state.getBlock() instanceof BrewingStandBlock || state.getBlock() instanceof HopperBlock;
    }

    /** Switches that were about to change when everything fell go on in the structure. */
    static void takeTicks(final ServerLevel level, final FallingStructure structure) {
        for (int i = 0; i < structure.states.length; i++) {
            final Block block = structure.states[i].getBlock();
            if (works(block)) {
                final BlockPos pos = structure.block(i);
                if (level.getBlockTicks().hasScheduledTick(pos, block)) {
                    structure.ticks.add(new ScheduledTick<>(block, pos, level.getGameTime() + 10, level.nextSubTickCount()));
                }
            }
        }
    }

    /** Whoever stands in the flames of a structure burns, and water puts that out. */
    private static void burn(final FallingStructure structure, final ServerLevel level) {
        for (final Entity entity : level.getEntities(structure, structure.getBoundingBox(), e -> e.isAlive() && !e.isSpectator() && !(e instanceof FallingStructure))) {
            for (double y = 0.1; y < entity.getBbHeight(); y += 0.5) {
                final BlockPos at = BlockPos.containing(structure.toLocal(entity.position().add(0, y, 0)));
                final int cell = structure.cell(at.getX(), at.getY(), at.getZ());
                if (cell >= 0 && Flowing.wet(structure.states[cell])) {
                    entity.clearFire();
                    entity.resetFallDistance();
                    break;
                }
                if (cell >= 0 && structure.states[cell].getBlock() instanceof BaseFireBlock) {
                    //#if >=1.21.5
                    BaseFireBlock.fireIgnite(entity);
                    //#else
                    //$$ if (entity.getRemainingFireTicks() < -1) {
                    //$$     entity.setRemainingFireTicks(entity.getRemainingFireTicks() + 1); // players have a moment to get out before they burn, as in the world
                    //$$ } else if (!entity.fireImmune()) {
                    //$$     entity.igniteForSeconds(8);
                    //$$ }
                    //#endif
                    entity.hurtServer(level, level.damageSources().inFire(), 1);
                    break;
                }
            }
        }
    }

    /** Server, once per tick: switches jump back, furnaces and fires burn, hoppers move things. */
    static void tick(final FallingStructure structure) {
        if (structure.isRemoved()) {
            return;
        }
        if (structure.burning || structure.wet) {
            burn(structure, (ServerLevel) structure.level());
        }
        Flowing.tick(structure);
        if (structure.isRemoved()) {
            return;
        }
        Linking.tick(structure);
        if (!structure.isRemoved()) {
            Kindling.tick(structure);
        }
        final long time = structure.level().getGameTime();
        final List<ScheduledTick<Block>> due = structure.ticks.isEmpty() ? List.of()
                : structure.ticks.stream().filter(t -> t.triggerTick() <= time).sorted(ScheduledTick.DRAIN_ORDER).toList();
        if (due.isEmpty() && structure.cooking.isEmpty()) {
            return;
        }
        structure.ticks.removeAll(due);
        final ServerLevel level = (ServerLevel) structure.level();
        run(structure, within -> {
            for (final ScheduledTick<Block> tick : due) {
                final BlockState state = within.state(tick.pos());
                if (state.getBlock() instanceof BaseFireBlock && !within.outside(() -> level.getFluidState(within.toWorld(tick.pos()))).isEmpty()) {
                    level.setBlock(tick.pos(), Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
                } else if (state.is(tick.type())) {
                    state.tick(level, tick.pos(), level.getRandom());
                }
            }
            for (final BlockPos pos : structure.cooking) {
                final BlockState state = within.state(pos);
                final BlockEntity entity = cooks(state) ? within.entity(pos) : null;
                if (entity instanceof final AbstractFurnaceBlockEntity furnace) {
                    AbstractFurnaceBlockEntity.serverTick(level, pos, state, furnace);
                } else if (entity instanceof final BrewingStandBlockEntity stand) {
                    BrewingStandBlockEntity.serverTick(level, pos, state, stand);
                } else if (entity instanceof final HopperBlockEntity hopper) {
                    HopperBlockEntity.pushItemsTick(level, pos, state, hopper);
                }
            }
            return true;
        });
    }

    /** Client: flames and smoke of some of the blocks, about as often as in the world. */
    static void animate(final FallingStructure structure, final double share, final RandomSource random) {
        final double wanted = structure.states.length * share;
        final int count = (int) wanted + (random.nextDouble() < wanted % 1 ? 1 : 0);
        if (count > 0) {
            run(structure, within -> {
                for (int i = 0; i < count; i++) {
                    final int cell = random.nextInt(structure.states.length);
                    final BlockState state = structure.states[cell];
                    if (!FallingStructure.isLeaf(state)) {
                        state.getBlock().animateTick(state, structure.level(), structure.block(cell), random);
                    }
                }
                return false;
            });
        }
    }
}
