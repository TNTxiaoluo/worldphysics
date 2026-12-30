package dev.worldphysics;

import dev.worldphysics.engine.Body;
import dev.worldphysics.engine.Fracture;
import dev.worldphysics.engine.Stuff;
import com.mojang.serialization.Codec;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
//#if >=1.21.5
import net.minecraft.world.entity.InterpolationHandler;
//#endif
import net.minecraft.world.entity.MobCategory;
//#if >=26.3
import net.minecraft.world.entity.PositionPath;
//#endif
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseFireBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import net.minecraft.world.level.material.PushReaction;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.minecraft.world.ticks.ScheduledTick;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaterniond;
import org.joml.Quaternionf;
import org.joml.Quaternionfc;
import org.joml.Vector3d;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Blocks that move together. The position is the centre of mass. The blocks keep the coordinates they had in the world,
 * called local coordinates here; the pose says where those are now.
 */
public final class FallingStructure extends Entity {
    private static final ResourceKey<EntityType<?>> KEY = ResourceKey.create(Registries.ENTITY_TYPE, WorldPhysics.id("structure"));
    static final EntityType<FallingStructure> TYPE = Registry.register(BuiltInRegistries.ENTITY_TYPE, KEY,
            EntityType.Builder.<FallingStructure>of(FallingStructure::new, MobCategory.MISC).sized(0.5F, 0.5F).clientTrackingRange(10).updateInterval(1).fireImmune().noLootTable().build(KEY));
    private static final EntityDataAccessor<Quaternionfc> ROTATION = SynchedEntityData.defineId(FallingStructure.class, EntityDataSerializers.QUATERNION);

    private static final Codec<List<Double>> NUMBERS = Codec.DOUBLE.listOf();
    /** So many breaking blocks at a time look and sound as if someone broke them by hand. */
    static final int LOUD = 16;
    /** Loose bits of a crown up to this size fall apart. */
    private static final int CRUMBS = 6;
    /** A structure breaks into parts of this share of what it once was, not smaller. */
    private static final int GRAINS = 40;
    /** As high as water stands. */
    private static final VoxelShape SOURCE = Shapes.box(0, 0, 0, 1, 8 / 9.0, 1);
    private int grain;
    /** x, y, z of every block. */
    int[] cells = new int[0];
    BlockState[] states = new BlockState[0];
    /** The original block of cut blocks. */
    BlockState[] sources = new BlockState[0];
    /** Contents of chests and the like, only on the server. */
    CompoundTag[] contents = new CompoundTag[0];
    private final Long2IntOpenHashMap index = new Long2IntOpenHashMap();
    final Vector3d center = new Vector3d();
    private double radius = 1;
    /** Only on the server. */
    Body body;
    /** Chests and the like that someone has opened, and furnaces. */
    final Map<BlockPos, Opening.Inside> opened = new HashMap<>();
    /** Only on the server: switches that jump back and the like, and where the furnaces are. See Within. */
    final List<ScheduledTick<Block>> ticks = new ArrayList<>();
    final List<BlockPos> cooking = new ArrayList<>();
    /** Only on the server: whether something is on fire or could be, whether redstone matters at all, and whether it just lost its surroundings. See Linking. */
    boolean burning, burnable, wired, torn;
    /** Only on the server: whether there is water in it, and whether that may still change. See Flowing. */
    boolean wet, flows;
    Linking.@Nullable Link link;
    /** Only for drawing: chests and the like without what is in them. */
    final Map<BlockPos, BlockEntity> shown = new HashMap<>();
    /** Only for drawing: the surfaces of all blocks, see StructureMesh. */
    @Nullable Object drawn;
    /** Only for drawing: what pistons move at the moment. */
    final List<Sliding> slides = new ArrayList<>();
    final Quaternionf before = new Quaternionf(), now = new Quaternionf();
    private double nextX, nextY, nextZ;
    private boolean placed;

    public FallingStructure(final EntityType<?> type, final Level level) {
        super(type, level);
        this.noPhysics = true;
        this.index.defaultReturnValue(-1);
    }

    static void init() {
        ServerEntityEvents.ENTITY_LOAD.register((entity, level) -> {
            if (entity instanceof final FallingStructure structure) {
                if (structure.body != null) {
                    Structures.join(structure);
                } else {
                    structure.discard(); // nothing useful was saved
                }
            }
        });
        ServerEntityEvents.ENTITY_UNLOAD.register((entity, level) -> {
            if (entity instanceof final FallingStructure structure) {
                Structures.leave(structure);
                Linking.forget(structure);
            }
        });
    }

    static FallingStructure create(final ServerLevel level, final int[] cells, final BlockState[] states, final CompoundTag[] contents) {
        final FallingStructure structure = new FallingStructure(TYPE, level);
        structure.fill(cells, states, contents);
        structure.follow();
        return structure;
    }

    /** Server: takes these blocks and works out the body, at its original place. */
    void fill(final int[] newCells, final BlockState[] newStates, final CompoundTag[] newContents) {
        this.cells = newCells;
        this.states = newStates;
        this.contents = newContents;
        this.sources = new BlockState[newStates.length];
        final Stuff[] stuff = new Stuff[newStates.length];
        this.cooking.clear();
        this.burning = false;
        this.burnable = false;
        this.wired = false;
        this.wet = false;
        this.flows = true;
        for (int i = 0; i < newStates.length; i++) {
            if (newContents[i] != null && Within.cooks(newStates[i])) {
                this.cooking.add(this.block(i));
            }
            this.burning |= newStates[i].getBlock() instanceof BaseFireBlock;
            this.wired |= Linking.reacts(newStates[i]);
            this.wet |= Flowing.wet(newStates[i]);
            if (newStates[i].getBlock() instanceof SlantedBlock && newContents[i] != null) {
                this.sources[i] = newContents[i].read("source", BlockState.CODEC).orElse(null);
            }
            this.burnable |= Kindling.burns(newStates[i], this.sources[i]);
            stuff[i] = Materials.of(newStates[i], this.sources[i]);
        }
        this.grain = Math.max(this.grain, newStates.length / GRAINS);
        this.body = new Body(newCells, stuff);
        this.body.grain = this.grain;
        this.center.set(this.body.center);
        this.reindex();
    }

    private void reindex() {
        this.index.clear();
        double far = 0;
        for (int i = 0; i < this.states.length; i++) {
            final int x = this.cells[3 * i], y = this.cells[3 * i + 1], z = this.cells[3 * i + 2];
            this.index.put(BlockPos.asLong(x, y, z), i);
            far = Math.max(far, this.center.distanceSquared(x + 0.5, y + 0.5, z + 0.5));
        }
        this.radius = Math.sqrt(far) + 0.9;
    }

    /** @return the number of the block at these local coordinates, or -1 */
    int cell(final int x, final int y, final int z) {
        return this.index.get(BlockPos.asLong(x, y, z));
    }

    BlockPos block(final int cell) {
        return new BlockPos(this.cells[3 * cell], this.cells[3 * cell + 1], this.cells[3 * cell + 2]);
    }

    double reach() {
        return this.radius;
    }

    Vec3 toLocal(final Vec3 world) {
        final Vector3d v = new Quaterniond(this.now).transformInverse(new Vector3d(world.x - this.getX(), world.y - this.getY(), world.z - this.getZ())).add(this.center);
        return new Vec3(v.x, v.y, v.z);
    }

    Vec3 toWorld(final Vec3 local) {
        final Vector3d v = new Quaterniond(this.now).transform(new Vector3d(local.x, local.y, local.z).sub(this.center));
        return new Vec3(v.x + this.getX(), v.y + this.getY(), v.z + this.getZ());
    }

    /** The same direction in the world. */
    Vec3 turn(final Vec3 way) {
        final Vector3d v = new Quaterniond(this.now).transform(new Vector3d(way.x, way.y, way.z));
        return new Vec3(v.x, v.y, v.z);
    }

    Vec3 middle(final int cell) {
        return this.toWorld(new Vec3(this.cells[3 * cell] + 0.5, this.cells[3 * cell + 1] + 0.5, this.cells[3 * cell + 2] + 0.5));
    }

    /** The first block on a line in the world. The result is in local coordinates. */
    @Nullable BlockHitResult clip(final Vec3 from, final Vec3 to) {
        return this.clip(from, to, false, false);
    }

    /**
     * @param solid whether to look for what stops an arrow instead of what one can aim at
     * @param water whether to stop at sources of water
     */
    @Nullable BlockHitResult clip(final Vec3 from, final Vec3 to, final boolean solid, final boolean water) {
        final Vec3 a = this.toLocal(from), b = this.toLocal(to);
        return BlockGetter.traverseBlocks(a, b, this, (s, pos) -> {
            final int cell = s.cell(pos.getX(), pos.getY(), pos.getZ());
            if (cell < 0) {
                return null;
            }
            if (water && Flowing.level(s.states[cell]) == 0) {
                return SOURCE.clip(a, b, pos);
            }
            return (solid ? s.states[cell].getCollisionShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO) : s.states[cell].getShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO)).clip(a, b, pos);
        }, s -> null);
    }

    /** Server: takes over what the engine worked out. */
    void follow() {
        this.setPos(this.body.position.x, this.body.position.y, this.body.position.z);
        this.before.set(this.now);
        this.now.set(this.body.rotation);
        if (!this.now.equals(this.entityData.get(ROTATION))) {
            this.entityData.set(ROTATION, new Quaternionf(this.now));
        }
    }

    /** Server: a copy of all contents as they are right now. */
    CompoundTag[] contentsNow() {
        for (final Opening.Inside inside : this.opened.values()) {
            if (inside.stale) {
                inside.save();
            }
        }
        return this.contents.clone();
    }

    /** Both sides: these blocks look different now, but are as heavy and as large as before. */
    void show(final Map<BlockPos, BlockState> changes) {
        changes.forEach((pos, state) -> {
            final int cell = this.cell(pos.getX(), pos.getY(), pos.getZ());
            if (cell >= 0) {
                this.states[cell] = state;
                this.shown.remove(pos);
            }
        });
        this.drawn = null;
    }

    /** Server: other blocks than before, new ones among them. Air takes a block away. */
    void rearrange(final Map<BlockPos, BlockState> changes, final Map<BlockPos, @Nullable CompoundTag> content) {
        final List<BlockPos> added = changes.keySet().stream().filter(pos -> this.cell(pos.getX(), pos.getY(), pos.getZ()) < 0).toList();
        final int count = this.states.length;
        final CompoundTag[] data = Arrays.copyOf(this.contentsNow(), count + added.size());
        final BlockState[] all = Arrays.copyOf(this.states, count + added.size());
        this.cells = Arrays.copyOf(this.cells, 3 * all.length);
        for (int i = 0; i < added.size(); i++) {
            final BlockPos pos = added.get(i);
            this.cells[3 * (count + i)] = pos.getX();
            this.cells[3 * (count + i) + 1] = pos.getY();
            this.cells[3 * (count + i) + 2] = pos.getZ();
            this.index.put(pos.asLong(), count + i);
        }
        changes.forEach((pos, state) -> all[this.cell(pos.getX(), pos.getY(), pos.getZ())] = state.isAir() ? null : state);
        content.forEach((pos, saved) -> {
            final int cell = this.cell(pos.getX(), pos.getY(), pos.getZ());
            if (cell >= 0) {
                data[cell] = saved;
            }
        });
        this.rebuild(all, data, null);
    }

    /** Server: replaces or, with null, removes one block. What is no longer connected goes its own way. */
    void change(final int cell, final @Nullable BlockState state, final @Nullable CompoundTag content) {
        final BlockState[] all = this.states.clone();
        final CompoundTag[] data = this.contentsNow();
        all[cell] = state;
        data[cell] = content;
        this.rebuild(all, data, null);
    }

    /** Server: takes away what broke, splits the rest along the cracks. Loose bits of a crown fall apart. */
    void wreck(final @Nullable Fracture fracture) {
        final ServerLevel level = (ServerLevel) this.level();
        final BlockState[] all = this.states.clone();
        final IntArrayList gone = new IntArrayList();
        for (final int[] cube : this.body.broken) {
            final int cell = this.cell(cube[0], cube[1], cube[2]);
            if (cell >= 0 && all[cell] != null) {
                all[cell] = null;
                gone.add(cell);
            }
        }
        this.body.broken.clear();
        if (fracture != null) {
            for (final int cell : fracture.shattered) {
                if (all[cell] != null) {
                    all[cell] = null;
                    gone.add(cell);
                }
            }
            int count = 0;
            for (final int cell : fracture.cracked) {
                crumble(level, this.sources[cell] != null ? this.sources[cell] : this.states[cell], this.middle(cell), count++ < LOUD / 4);
            }
        }
        final int[] pieces = fracture == null ? null : fracture.piece;
        for (final IntArrayList part : this.parts(all, pieces)) {
            if (part.size() <= CRUMBS && part.intStream().allMatch(i -> isLeaf(all[i]))) {
                part.forEach(i -> {
                    all[i] = null;
                    gone.add(i);
                });
            }
        }
        for (int i = 0; i < gone.size(); i++) {
            final int cell = gone.getInt(i);
            final Vec3 at = this.middle(cell);
            crumble(level, this.states[cell], at, i < LOUD);
            Block.dropResources(this.states[cell], level, BlockPos.containing(at)); // saplings and apples, as when leaves decay
        }
        if (!gone.isEmpty() || fracture != null) {
            this.rebuild(all, this.contentsNow(), fracture);
        }
    }

    /** Leaves break, but not those a player has put somewhere. */
    static boolean isFragile(final BlockState state) {
        return isLeaf(state) && !(state.hasProperty(LeavesBlock.PERSISTENT) && state.getValue(LeavesBlock.PERSISTENT));
    }

    /** Particles of a broken block, with sound for the first ones only. */
    static void crumble(final ServerLevel level, final BlockState state, final Vec3 at, final boolean loud) {
        if (loud) {
            level.levelEvent(net.minecraft.world.level.block.LevelEvent.PARTICLES_DESTROY_BLOCK, BlockPos.containing(at), Block.getId(state));
        } else {
            level.sendParticles(new net.minecraft.core.particles.BlockParticleOption(net.minecraft.core.particles.ParticleTypes.BLOCK, state), at.x, at.y, at.z, 12, 0.3, 0.3, 0.3, 0.05);
        }
    }

    static boolean isLeaf(final BlockState state) {
        return state.is(BlockTags.LEAVES) || state.getBlock() instanceof LeavesBlock;
    }

    /** Takes over the blocks that are not null. */
    List<FallingStructure> rebuild(final BlockState[] all, final CompoundTag[] data, final @Nullable Fracture fracture) {
        final List<IntArrayList> parts = this.parts(all, fracture == null ? null : fracture.piece);
        final List<FallingStructure> result = new ArrayList<>();
        if (parts.isEmpty()) {
            this.discard();
            return result;
        }
        final Body old = this.body;
        final int[] oldCells = this.cells;
        final List<ScheduledTick<Block>> waiting = List.copyOf(this.ticks);
        this.ticks.clear();
        parts.sort((a, b) -> b.size() - a.size());
        for (int p = parts.size() - 1; p >= 0; p--) {
            final IntArrayList part = parts.get(p);
            final int[] c = new int[3 * part.size()];
            final BlockState[] s = new BlockState[part.size()];
            final CompoundTag[] d = new CompoundTag[part.size()];
            for (int i = 0; i < s.length; i++) {
                System.arraycopy(oldCells, 3 * part.getInt(i), c, 3 * i, 3);
                s[i] = all[part.getInt(i)];
                d[i] = data[part.getInt(i)];
            }
            // The largest part stays this entity, so whoever is working on it does not lose it.
            final FallingStructure target = p == 0 ? this : new FallingStructure(TYPE, this.level());
            if (p == 0) {
                Structures.leave(this);
            }
            target.grain = this.grain;
            target.fill(c, s, d);
            target.torn |= parts.size() > 1;
            for (final ScheduledTick<Block> tick : waiting) {
                if (target.cell(tick.pos().getX(), tick.pos().getY(), tick.pos().getZ()) >= 0) {
                    target.ticks.add(tick);
                }
            }
            final Vector3d arm = old.rotation.transform(new Vector3d(target.body.center).sub(old.center));
            final Vector3d velocity = new Vector3d(old.spin).cross(arm).add(old.velocity), spin = new Vector3d(old.spin);
            if (fracture != null && !fracture.changes.isEmpty()) {
                final Fracture.Change change = fracture.changes.get(fracture.piece[part.getInt(0)]);
                velocity.add(change.velocity()).add(change.spin().cross(arm.sub(change.arm(), new Vector3d()), new Vector3d()));
                spin.add(change.spin());
            }
            target.body.place(new Vector3d(old.position).add(arm), old.rotation, velocity, spin);
            target.follow();
            target.before.set(target.now);
            if (p == 0) {
                this.opened.values().removeIf(inside -> inside.cell() < 0);
                Structures.join(this);
                Structures.send(this, Hitting.Blocks.of(this));
            } else {
                this.level().addFreshEntity(target);
            }
            result.add(target);
        }
        return result;
    }

    /** Groups of connected blocks. Wood also holds diagonally, as branches do. What has different numbers is separated by a crack. Flames and water hold nothing, but water goes with other water. */
    private List<IntArrayList> parts(final BlockState[] all, final int @Nullable [] pieces) {
        final List<IntArrayList> parts = new ArrayList<>();
        final boolean[] seen = new boolean[all.length];
        for (int start = 0; start < all.length; start++) {
            if (seen[start] || all[start] == null || all[start].getBlock() instanceof BaseFireBlock || Flowing.wet(all[start])) {
                continue;
            }
            final IntArrayList part = new IntArrayList();
            part.add(start);
            seen[start] = true;
            for (int i = 0; i < part.size(); i++) {
                final int at = part.getInt(i);
                if (all[at].getBlock() instanceof BaseFireBlock) {
                    continue;
                }
                final boolean wood = all[at].is(BlockTags.LOGS), wet = Flowing.wet(all[at]);
                for (int k = 0; k < 27; k++) {
                    final int dx = k % 3 - 1, dy = k / 3 % 3 - 1, dz = k / 9 - 1;
                    final int next = this.cell(this.cells[3 * at] + dx, this.cells[3 * at + 1] + dy, this.cells[3 * at + 2] + dz);
                    if (next >= 0 && !seen[next] && all[next] != null && (!wet || Flowing.wet(all[next])) && (pieces == null || pieces[at] == pieces[next]) && (Math.abs(dx) + Math.abs(dy) + Math.abs(dz) == 1 || wood && all[next].is(BlockTags.LOGS))) {
                        seen[next] = true;
                        part.add(next);
                    }
                }
            }
            parts.add(part);
        }
        return parts;
    }

    @Override
    public boolean ignoreExplosion(final net.minecraft.world.level.Explosion explosion) {
        return true; // see Blasting
    }

    @Override
    public void tick() {
        if (this.level().isClientSide()) {
            this.before.set(this.now);
            this.now.set(this.entityData.get(ROTATION));
            if (this.placed) {
                this.setPos(this.nextX, this.nextY, this.nextZ);
            }
        } else if (this.getY() < this.level().getMinY() - 64) {
            this.discard();
        }
    }

    /** The blocks follow right after the entity itself. */
    @Override
    public void startSeenByPlayer(final ServerPlayer player) {
        super.startSeenByPlayer(player);
        ServerPlayNetworking.send(player, Hitting.Blocks.of(this));
    }

    @Override
    public boolean hurtServer(final ServerLevel level, final DamageSource source, final float damage) {
        return false;
    }

    @Override
    //#if >=1.21.4
    protected AABB makeBoundingBox(final Vec3 position) {
    //#else
    //$$ protected AABB makeBoundingBox() {
    //$$     final Vec3 position = this.position();
    //#endif
        final double r = this.radius;
        return new AABB(position.x - r, position.y - r, position.z - r, position.x + r, position.y + r, position.z + r);
    }

    /** The position arrives once per tick, together with the rotation, and is taken over in the next one. */
    //#if >=26.3
    @Override
    protected InterpolationHandler createInterpolationHandler() {
        return new InterpolationHandler.NoOpInterpolationHandler() {
            @Override
            public boolean interpolateTo(final @Nullable PositionPath position, final float yRot, final float xRot, final boolean hasRotation) {
                if (position != null) {
                    FallingStructure.this.arrive(position.endPosition());
                }
                return true;
            }
        };
    }
    //#elseif >=1.21.5
    //$$ private final InterpolationHandler arrival = new InterpolationHandler(this) {
    //$$     @Override
    //$$     public void interpolateTo(final Vec3 position, final float yRot, final float xRot) {
    //$$         FallingStructure.this.arrive(position);
    //$$     }
    //$$ };
    //$$
    //$$ @Override
    //$$ public InterpolationHandler getInterpolation() {
    //$$     return this.arrival;
    //$$ }
    //#else
    //$$ @Override
    //$$ public void lerpTo(final double x, final double y, final double z, final float yRot, final float xRot, final int steps) {
    //$$     this.arrive(new Vec3(x, y, z));
    //$$ }
    //#endif

    private void arrive(final Vec3 next) {
        this.nextX = next.x;
        this.nextY = next.y;
        this.nextZ = next.z;
        this.placed = true;
    }

    /** Pistons of the world only see a large box. What they move pushes the blocks inside of it, see Space. */
    @Override
    public PushReaction getPistonPushReaction() {
        return PushReaction.IGNORE_ENTITY;
    }

    @Override
    public boolean shouldRenderAtSqrDistance(final double distance) {
        return distance < 160 * 160;
    }

    @Override
    protected void defineSynchedData(final SynchedEntityData.Builder builder) {
        builder.define(ROTATION, new Quaternionf());
    }

    @Override
    //#if >=1.21.6
    protected void addAdditionalSaveData(final ValueOutput out) {
    //#else
    //$$ protected void addAdditionalSaveData(final CompoundTag tag) {
    //$$     final ValueOutput out = new ValueOutput(tag);
    //#endif
        if (this.body == null) {
            return;
        }
        final Map<BlockState, Integer> known = new HashMap<>();
        final List<BlockState> palette = new ArrayList<>();
        final int[] numbers = new int[this.states.length];
        final CompoundTag[] saved = this.contentsNow();
        final ValueOutput.ValueOutputList inside = out.childrenList("contents");
        for (int i = 0; i < numbers.length; i++) {
            numbers[i] = known.computeIfAbsent(this.states[i], s -> {
                palette.add(s);
                return palette.size() - 1;
            });
            if (saved[i] != null) {
                final ValueOutput content = inside.addChild();
                content.putInt("block", i);
                content.store("data", CompoundTag.CODEC, saved[i]);
            }
        }
        final ValueOutput.ValueOutputList later = out.childrenList("ticks");
        for (final ScheduledTick<Block> tick : this.ticks) {
            final int cell = this.cell(tick.pos().getX(), tick.pos().getY(), tick.pos().getZ());
            if (cell >= 0) {
                final ValueOutput one = later.addChild();
                one.putInt("block", cell);
                one.putInt("delay", (int) Math.max(1, tick.triggerTick() - this.level().getGameTime()));
            }
        }
        out.putIntArray("cells", this.cells);
        out.putIntArray("blocks", numbers);
        out.store("palette", BlockState.CODEC.listOf(), palette);
        final Quaterniond q = this.body.rotation;
        final Vector3d v = this.body.velocity, w = this.body.spin;
        out.store("turn", NUMBERS, List.of(q.x, q.y, q.z, q.w));
        out.store("velocity", NUMBERS, List.of(v.x, v.y, v.z));
        out.store("spin", NUMBERS, List.of(w.x, w.y, w.z));
        out.putBoolean("asleep", this.body.asleep());
        out.putInt("grain", this.grain);
    }

    private static Vector3d vector(final ValueInput in, final String name) {
        final List<Double> n = in.read(name, NUMBERS).filter(l -> l.size() == 3).orElse(List.of(0.0, 0.0, 0.0));
        return new Vector3d(n.get(0), n.get(1), n.get(2));
    }

    @Override
    //#if >=1.21.6
    protected void readAdditionalSaveData(final ValueInput in) {
    //#else
    //$$ protected void readAdditionalSaveData(final CompoundTag tag) {
    //$$     final ValueInput in = new ValueInput(tag);
    //#endif
        final int[] savedCells = in.getIntArray("cells").orElse(new int[0]), numbers = in.getIntArray("blocks").orElse(new int[0]);
        final List<BlockState> palette = in.read("palette", BlockState.CODEC.listOf()).orElse(List.of());
        if (numbers.length == 0 || savedCells.length != 3 * numbers.length) {
            return;
        }
        final BlockState[] read = new BlockState[numbers.length];
        for (int i = 0; i < read.length; i++) {
            if (numbers[i] < 0 || numbers[i] >= palette.size()) {
                return;
            }
            read[i] = palette.get(numbers[i]);
        }
        final CompoundTag[] data = new CompoundTag[read.length];
        for (final ValueInput content : in.childrenListOrEmpty("contents")) {
            final int block = content.getIntOr("block", -1);
            if (block >= 0 && block < data.length) {
                data[block] = content.read("data", CompoundTag.CODEC).orElse(null);
            }
        }
        this.grain = in.getIntOr("grain", 0);
        this.fill(savedCells, read, data);
        for (final ValueInput tick : in.childrenListOrEmpty("ticks")) {
            final int block = tick.getIntOr("block", -1);
            if (block >= 0 && block < read.length) {
                this.ticks.add(new ScheduledTick<>(read[block].getBlock(), this.block(block), this.level().getGameTime() + tick.getIntOr("delay", 1), this.ticks.size()));
            }
        }
        final List<Double> q = in.read("turn", NUMBERS).filter(l -> l.size() == 4).orElse(List.of(0.0, 0.0, 0.0, 1.0));
        this.body.place(new Vector3d(this.getX(), this.getY(), this.getZ()), new Quaterniond(q.get(0), q.get(1), q.get(2), q.get(3)).normalize(),
                vector(in, "velocity"), vector(in, "spin"));
        if (in.getBooleanOr("asleep", false)) {
            this.body.sleep();
        }
        this.follow();
        this.before.set(this.now);
    }
    void writeBlocks(final io.netty.buffer.ByteBuf raw) {
        final net.minecraft.network.FriendlyByteBuf out = new net.minecraft.network.FriendlyByteBuf(raw);
        out.writeVarInt(this.states.length);
        for (int i = 0; i < this.states.length; i++) {
            for (int k = 0; k < 3; k++) {
                final int way = this.cells[3 * i + k] - this.cells[k];
                out.writeVarInt(way << 1 ^ way >> 31); // short for negative numbers as well
            }
            out.writeVarInt(Block.getId(this.states[i]));
            if (this.states[i].getBlock() instanceof SlantedBlock) {
                out.writeVarInt(this.sources[i] == null ? 0 : Block.getId(this.sources[i]));
            }
        }
        out.writeInt(this.cells[0]).writeInt(this.cells[1]).writeInt(this.cells[2]);
        out.writeDouble(this.center.x).writeDouble(this.center.y).writeDouble(this.center.z);
        out.writeDouble(this.getX()).writeDouble(this.getY()).writeDouble(this.getZ());
        out.writeQuaternion(this.now);
    }

    void readBlocks(final io.netty.buffer.ByteBuf raw) {
        final net.minecraft.network.FriendlyByteBuf in = new net.minecraft.network.FriendlyByteBuf(raw);
        final int count = in.readVarInt();
        final int[] newCells = new int[3 * count];
        final BlockState[] newStates = new BlockState[count], newSources = new BlockState[count];
        for (int i = 0; i < count; i++) {
            for (int k = 0; k < 3; k++) {
                final int way = in.readVarInt();
                newCells[3 * i + k] = way >>> 1 ^ -(way & 1);
            }
            newStates[i] = Block.stateById(in.readVarInt());
            if (newStates[i].getBlock() instanceof SlantedBlock) {
                newSources[i] = Block.stateById(in.readVarInt());
            }
        }
        final int[] first = {in.readInt(), in.readInt(), in.readInt()};
        for (int i = 0; i < newCells.length; i++) {
            newCells[i] += first[i % 3];
        }
        final Vector3d moved = new Vector3d(this.center);
        this.shown.clear();
        this.drawn = null;
        this.cells = newCells;
        this.states = newStates;
        this.sources = newSources;
        this.center.set(in.readDouble(), in.readDouble(), in.readDouble());
        this.reindex();
        if (this.placed) {
            // Only the centre is another one. The movement goes on as before, or it would stutter with every breaking leaf.
            this.center.sub(moved, moved);
            final Vector3d old = this.before.transform(moved, new Vector3d()), current = this.now.transform(moved, new Vector3d()),
                    next = this.entityData.get(ROTATION).transform(moved, new Vector3d());
            this.setPos(this.getX() + current.x, this.getY() + current.y, this.getZ() + current.z);
            this.xo = this.xOld += old.x;
            this.yo = this.yOld += old.y;
            this.zo = this.zOld += old.z;
            this.nextX += next.x;
            this.nextY += next.y;
            this.nextZ += next.z;
            return;
        }
        this.nextX = in.readDouble();
        this.nextY = in.readDouble();
        this.nextZ = in.readDouble();
        this.placed = true;
        this.setPos(this.nextX, this.nextY, this.nextZ);
        this.setOldPosAndRot();
        this.now.set(in.readQuaternion());
        this.before.set(this.now);
    }

    /** The block entity a block had, for drops. */
    @Nullable BlockEntity blockEntity(final int cell, final BlockPos pos) {
        final Opening.Inside inside = this.opened.get(this.block(cell));
        if (inside != null && inside.stale) {
            inside.save();
        }
        return this.contents[cell] == null ? null : BlockEntity.loadStatic(pos, this.states[cell], this.contents[cell], this.registryAccess());
    }

    Direction toWorld(final Direction local) {
        final Vector3d v = new Quaterniond(this.now).transform(new Vector3d(local.getStepX(), local.getStepY(), local.getStepZ()));
        return Direction.getApproximateNearest(v.x, v.y, v.z);
    }

    Direction toLocal(final Direction world) {
        final Vector3d v = new Quaterniond(this.now).transformInverse(new Vector3d(world.getStepX(), world.getStepY(), world.getStepZ()));
        return Direction.getApproximateNearest(v.x, v.y, v.z);
    }
}
