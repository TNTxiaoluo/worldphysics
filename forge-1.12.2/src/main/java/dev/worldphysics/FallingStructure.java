package dev.worldphysics;

import dev.worldphysics.engine.Body;
import dev.worldphysics.engine.Fracture;
import dev.worldphysics.engine.Stuff;
import dev.worldphysics.joml.Quaterniond;
import dev.worldphysics.joml.Quaternionf;
import dev.worldphysics.joml.Vector3d;
import io.netty.buffer.ByteBuf;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import net.minecraft.block.Block;
import net.minecraft.block.BlockFire;
import net.minecraft.block.material.EnumPushReaction;
import net.minecraft.block.state.IBlockState;
import net.minecraft.entity.Entity;
import net.minecraft.init.Blocks;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagDouble;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.nbt.NBTUtil;
import net.minecraft.network.PacketBuffer;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.EnumParticleTypes;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.RayTraceResult;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;
import net.minecraft.world.WorldServer;
import net.minecraftforge.fml.common.registry.IEntityAdditionalSpawnData;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/**
 * Blocks that move together. The position is the centre of mass. The blocks keep the coordinates they had in the world,
 * called local coordinates here; the pose says where those are now.
 */
public final class FallingStructure extends Entity implements IEntityAdditionalSpawnData {
    /** So many breaking blocks at a time look and sound as if someone broke them by hand. */
    static final int LOUD = 16;
    /** Loose bits of a crown up to this size fall apart. */
    private static final int CRUMBS = 6;
    /** A structure breaks into parts of this share of what it once was, not smaller. */
    private static final int GRAINS = 40;
    private int grain;
    /** x, y, z of every block. */
    int[] cells = new int[0];
    public IBlockState[] states = new IBlockState[0];
    /** The original block of cut blocks. */
    IBlockState[] sources = new IBlockState[0];
    /** What is in chests and the like. Clients only know what one can see from outside. */
    NBTTagCompound[] contents = new NBTTagCompound[0];
    private List<AxisAlignedBB>[] boxes = lists(0);
    private final Long2IntOpenHashMap index = new Long2IntOpenHashMap();
    final Vector3d center = new Vector3d();
    private double radius = 1;
    /** Only on the server. */
    public Body body;
    /** Chests and the like that someone has opened, and furnaces. */
    final Map<BlockPos, Opening.Inside> opened = new HashMap<>();
    /** Only on the server: switches that jump back and the like, and where the furnaces are. See Within. */
    final List<Later> ticks = new ArrayList<>();
    final List<BlockPos> cooking = new ArrayList<>();
    /** Only on the server: whether something is on fire or could be, whether redstone matters at all, and whether it just lost its surroundings. See Linking. */
    boolean burning, burnable, wired, torn;
    /** Only on the server: whether there is water in it, and whether that may still change. */
    boolean wet, flows;
    Linking.Link link;
    /** Only for drawing: chests and the like. */
    final Map<BlockPos, TileEntity> shown = new HashMap<>();
    /** Only for drawing: what pistons are moving. */
    final List<Net.Slide> slides = new ArrayList<>();
    /** Counts how often the blocks have changed, for drawing. */
    int version;
    /** Only on the server: what clients see of the contents. */
    private final Map<NBTTagCompound, NBTTagCompound> looks = new IdentityHashMap<>();
    final Quaternionf before = new Quaternionf(), now = new Quaternionf();
    private final Quaternionf next = new Quaternionf(), told = new Quaternionf();
    private double nextX, nextY, nextZ, toldX, toldY, toldZ;
    private boolean placed;

    /** A block that wants to do something later. */
    static final class Later {
        final BlockPos pos;
        final Block block;
        final long time;
        final int priority;

        Later(final BlockPos pos, final Block block, final long time, final int priority) {
            this.pos = pos;
            this.block = block;
            this.time = time;
            this.priority = priority;
        }
    }

    public FallingStructure(final World world) {
        super(world);
        this.noClip = true;
        this.forceSpawn = true;
        this.isImmuneToFire = true;
        this.setSize(0.5F, 0.5F);
        this.index.defaultReturnValue(-1);
    }

    @SuppressWarnings("unchecked")
    private static List<AxisAlignedBB>[] lists(final int count) {
        return new List[count];
    }

    static FallingStructure create(final WorldServer world, final int[] cells, final IBlockState[] states, final NBTTagCompound[] contents) {
        final FallingStructure structure = new FallingStructure(world);
        structure.fill(cells, states, contents);
        structure.follow();
        structure.before.set(structure.now);
        return structure;
    }

    /** Server: takes these blocks and works out the body, at its original place. */
    void fill(final int[] newCells, final IBlockState[] newStates, final NBTTagCompound[] newContents) {
        this.cells = newCells;
        this.states = newStates;
        this.contents = newContents;
        this.sources = new IBlockState[newStates.length];
        this.looks.keySet().retainAll(new IdentityKeys(newContents));
        final Stuff[] stuff = new Stuff[newStates.length];
        this.cooking.clear();
        this.burning = false;
        this.burnable = false;
        this.wired = false;
        this.wet = false;
        this.flows = true;
        this.reindex();
        for (int i = 0; i < newStates.length; i++) {
            if (newStates[i].getBlock() instanceof SlantedBlock) {
                this.sources[i] = newContents[i] == null ? SlantedBlock.source(null, null, newStates[i]) : NBTUtil.readBlockState(newContents[i].getCompoundTag("source"));
            }
        }
        this.shape();
        for (int i = 0; i < newStates.length; i++) {
            if (newContents[i] != null && Within.cooks(newStates[i])) {
                this.cooking.add(this.block(i));
            }
            this.burning |= newStates[i].getBlock() instanceof BlockFire;
            this.wired |= Linking.reacts(newStates[i]);
            this.wet |= Flowing.wet(newStates[i]);
            this.burnable |= Kindling.burns(this.source(i));
            stuff[i] = Materials.of(newStates[i], this.sources[i], this.boxes[i]);
        }
        this.grain = Math.max(this.grain, newStates.length / GRAINS);
        this.body = new Body(newCells, stuff);
        this.body.grain = this.grain;
        this.center.set(this.body.center);
        this.measure();
        this.version++;
    }

    /** Membership by identity, as equal tags may belong to different chests. */
    private static final class IdentityKeys extends java.util.AbstractCollection<NBTTagCompound> {
        private final Map<NBTTagCompound, Boolean> all = new IdentityHashMap<>();

        IdentityKeys(final NBTTagCompound[] tags) {
            for (final NBTTagCompound tag : tags) {
                if (tag != null) {
                    this.all.put(tag, true);
                }
            }
        }

        @Override
        public boolean contains(final Object tag) {
            return this.all.containsKey(tag);
        }

        @Override
        public java.util.Iterator<NBTTagCompound> iterator() {
            return this.all.keySet().iterator();
        }

        @Override
        public int size() {
            return this.all.size();
        }
    }

    private void reindex() {
        this.index.clear();
        for (int i = 0; i < this.states.length; i++) {
            this.index.put(new BlockPos(this.cells[3 * i], this.cells[3 * i + 1], this.cells[3 * i + 2]).toLong(), i);
        }
    }

    private void measure() {
        double far = 0;
        for (int i = 0; i < this.states.length; i++) {
            far = Math.max(far, this.center.distanceSquared(this.cells[3 * i] + 0.5, this.cells[3 * i + 1] + 0.5, this.cells[3 * i + 2] + 0.5));
        }
        this.radius = Math.sqrt(far) + 0.9;
    }

    /** Doors, fences and stairs look at their neighbours in the structure to know their shape. */
    private void shape() {
        this.boxes = lists(this.states.length);
        if (!Within.run(this, within -> {
            this.shapeNow();
            return true;
        })) {
            this.shapeNow();
        }
    }

    private void shapeNow() {
        for (int i = 0; i < this.states.length; i++) {
            this.boxes[i] = Shapes.of(this.world, this.block(i), this.states[i]);
        }
    }

    List<AxisAlignedBB> boxes(final int cell) {
        return this.boxes[cell];
    }

    IBlockState source(final int cell) {
        return this.sources[cell] != null ? this.sources[cell] : this.states[cell];
    }

    /** @return the number of the block at these local coordinates, or -1 */
    int cell(final int x, final int y, final int z) {
        return y < -2048 || y > 2047 ? -1 : this.index.get((x & 0x3FFFFFFL) << 38 | (y & 0xFFFL) << 26 | z & 0x3FFFFFFL);
    }

    int cell(final BlockPos pos) {
        return this.cell(pos.getX(), pos.getY(), pos.getZ());
    }

    BlockPos block(final int cell) {
        return new BlockPos(this.cells[3 * cell], this.cells[3 * cell + 1], this.cells[3 * cell + 2]);
    }

    double reach() {
        return this.radius;
    }

    public Vec3d position() {
        return new Vec3d(this.posX, this.posY, this.posZ);
    }

    Vec3d toLocal(final Vec3d at) {
        final Vector3d v = new Quaterniond(this.now).transformInverse(new Vector3d(at.x - this.posX, at.y - this.posY, at.z - this.posZ)).add(this.center);
        return new Vec3d(v.x, v.y, v.z);
    }

    Vec3d toWorld(final Vec3d local) {
        final Vector3d v = new Quaterniond(this.now).transform(new Vector3d(local.x, local.y, local.z).sub(this.center));
        return new Vec3d(v.x + this.posX, v.y + this.posY, v.z + this.posZ);
    }

    public Vec3d middle(final int cell) {
        return this.toWorld(new Vec3d(this.cells[3 * cell] + 0.5, this.cells[3 * cell + 1] + 0.5, this.cells[3 * cell + 2] + 0.5));
    }

    /** Directions only turn, they have no place. */
    Vec3d turn(final Vec3d way) {
        final Vector3d v = new Quaterniond(this.now).transform(new Vector3d(way.x, way.y, way.z));
        return new Vec3d(v.x, v.y, v.z);
    }

    Vec3d turnBack(final Vec3d way) {
        final Vector3d v = new Quaterniond(this.now).transformInverse(new Vector3d(way.x, way.y, way.z));
        return new Vec3d(v.x, v.y, v.z);
    }

    EnumFacing toWorld(final EnumFacing local) {
        final Vec3d v = this.turn(new Vec3d(local.getDirectionVec()));
        return EnumFacing.getFacingFromVector((float) v.x, (float) v.y, (float) v.z);
    }

    EnumFacing toLocal(final EnumFacing way) {
        final Vec3d v = this.turnBack(new Vec3d(way.getDirectionVec()));
        return EnumFacing.getFacingFromVector((float) v.x, (float) v.y, (float) v.z);
    }

    /**
     * The first block on a line in the world. The result is in local coordinates.
     *
     * @param solid whether to look for what stops an arrow instead of what one can aim at
     */
    RayTraceResult clip(final Vec3d from, final Vec3d to, final boolean solid) {
        return this.clip(from, to, solid, false);
    }

    /** @param water whether to stop at sources of water */
    RayTraceResult clip(final Vec3d from, final Vec3d to, final boolean solid, final boolean water) {
        final Vec3d a = this.toLocal(from), b = this.toLocal(to);
        final RayTraceResult[] hit = new RayTraceResult[1];
        Within.run(this, within -> {
            hit[0] = this.world.rayTraceBlocks(a, b, water, solid, false);
            return false;
        });
        return hit[0] == null || hit[0].typeOfHit != RayTraceResult.Type.BLOCK || this.cell(hit[0].getBlockPos()) < 0 ? null : hit[0];
    }

    /** Server: takes over what the engine worked out. */
    void follow() {
        this.setPosition(this.body.position.x, this.body.position.y, this.body.position.z);
        this.before.set(this.now);
        this.now.set(this.body.rotation);
    }

    /** Server: tells all players nearby where it is, if it has moved. */
    void tell() {
        if (this.addedToChunk && (this.posX != this.toldX || this.posY != this.toldY || this.posZ != this.toldZ || !this.now.equals(this.told))) {
            this.toldX = this.posX;
            this.toldY = this.posY;
            this.toldZ = this.posZ;
            this.told.set(this.now);
            Net.send(this, new Net.Pose(this));
        }
    }

    /** Client. */
    void pose(final double x, final double y, final double z, final Quaternionf turn) {
        this.nextX = x;
        this.nextY = y;
        this.nextZ = z;
        this.next.set(turn);
    }

    /** Server: a copy of all contents as they are right now. */
    NBTTagCompound[] contentsNow() {
        for (final Opening.Inside inside : this.opened.values()) {
            if (inside.stale) {
                inside.save();
            }
        }
        return this.contents.clone();
    }

    /** What others can see of the contents of this block, like the flower in a pot, or null. */
    NBTTagCompound look(final int cell) {
        final NBTTagCompound content = this.contents[cell];
        if (content == null || this.states[cell].getBlock() instanceof SlantedBlock) {
            return null;
        }
        if (!this.looks.containsKey(content)) {
            NBTTagCompound look = null;
            try {
                final TileEntity entity = this.tileEntity(cell, this.block(cell));
                look = entity == null || entity.getUpdatePacket() == null ? null : entity.getUpdateTag();
            } catch (final RuntimeException e) {
                WorldPhysics.LOGGER.debug("{} does not say how it looks", this.states[cell], e);
            }
            this.looks.put(content, look);
        }
        return this.looks.get(content);
    }

    /** Both sides: these blocks look different now, but are as heavy and as large as before. */
    void show(final Map<BlockPos, IBlockState> changes, final Map<BlockPos, NBTTagCompound> look) {
        changes.forEach((pos, state) -> {
            final int cell = this.cell(pos);
            if (cell >= 0) {
                this.states[cell] = state;
                this.shown.remove(pos);
            }
        });
        look.forEach((pos, tag) -> {
            final int cell = this.cell(pos);
            if (cell >= 0) {
                this.contents[cell] = tag;
                this.shown.remove(pos);
            }
        });
        this.version++;
    }

    /** Server: other blocks than before, new ones among them. Air takes a block away. */
    void rearrange(final Map<BlockPos, IBlockState> changes, final Map<BlockPos, NBTTagCompound> content) {
        final List<BlockPos> added = new ArrayList<>();
        for (final BlockPos pos : changes.keySet()) {
            if (this.cell(pos) < 0) {
                added.add(pos);
            }
        }
        final int count = this.states.length;
        final NBTTagCompound[] data = Arrays.copyOf(this.contentsNow(), count + added.size());
        final IBlockState[] all = Arrays.copyOf(this.states, count + added.size());
        this.cells = Arrays.copyOf(this.cells, 3 * all.length);
        for (int i = 0; i < added.size(); i++) {
            final BlockPos pos = added.get(i);
            this.cells[3 * (count + i)] = pos.getX();
            this.cells[3 * (count + i) + 1] = pos.getY();
            this.cells[3 * (count + i) + 2] = pos.getZ();
            this.index.put(pos.toLong(), count + i);
        }
        changes.forEach((pos, state) -> all[this.cell(pos)] = Kind.of(state).air ? null : state);
        content.forEach((pos, saved) -> {
            final int cell = this.cell(pos);
            if (cell >= 0) {
                data[cell] = saved;
            }
        });
        this.rebuild(all, data, null);
    }

    /** Server: replaces or, with null, removes one block. What is no longer connected goes its own way. */
    void change(final int cell, final IBlockState state, final NBTTagCompound content) {
        final IBlockState[] all = this.states.clone();
        final NBTTagCompound[] data = this.contentsNow();
        all[cell] = state;
        data[cell] = content;
        this.rebuild(all, data, null);
    }

    /** Server: takes away what broke, splits the rest along the cracks. Loose bits of a crown fall apart. */
    void wreck(final Fracture fracture) {
        final WorldServer at = (WorldServer) this.world;
        final IBlockState[] all = this.states.clone();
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
                crumble(at, this.source(cell), this.middle(cell), count++ < LOUD / 4);
            }
        }
        for (final IntArrayList part : this.parts(all, fracture == null ? null : fracture.piece)) {
            boolean leaves = part.size() <= CRUMBS;
            for (int i = 0; leaves && i < part.size(); i++) {
                leaves = Kind.of(all[part.getInt(i)]).leaf;
            }
            if (leaves) {
                for (int i = 0; i < part.size(); i++) {
                    all[part.getInt(i)] = null;
                    gone.add(part.getInt(i));
                }
            }
        }
        for (int i = 0; i < gone.size(); i++) {
            final int cell = gone.getInt(i);
            final Vec3d middle = this.middle(cell);
            crumble(at, this.states[cell], middle, i < LOUD);
            Within.drops(this, cell, null, 0).forEach(stack -> Block.spawnAsEntity(at, new BlockPos(middle), stack)); // saplings and apples, as when leaves decay
        }
        if (!gone.isEmpty() || fracture != null) {
            this.rebuild(all, this.contentsNow(), fracture);
        }
    }

    /** Particles of a broken block, with sound for the first ones only. */
    static void crumble(final WorldServer world, final IBlockState state, final Vec3d at, final boolean loud) {
        if (loud) {
            world.playEvent(2001, new BlockPos(at), Block.getStateId(state));
        } else {
            world.spawnParticle(EnumParticleTypes.BLOCK_CRACK, at.x, at.y, at.z, 12, 0.3, 0.3, 0.3, 0.05, Block.getStateId(state));
        }
    }

    /** Takes over the blocks that are not null. */
    List<FallingStructure> rebuild(final IBlockState[] all, final NBTTagCompound[] data, final Fracture fracture) {
        final List<IntArrayList> parts = this.parts(all, fracture == null ? null : fracture.piece);
        final List<FallingStructure> result = new ArrayList<>();
        if (parts.isEmpty()) {
            this.discard();
            return result;
        }
        final Body old = this.body;
        final Vector3d oldCenter = new Vector3d(old.center), oldPosition = new Vector3d(old.position);
        final Quaterniond turned = new Quaterniond(old.rotation);
        final int[] oldCells = this.cells;
        final List<Later> waiting = new ArrayList<>(this.ticks);
        this.ticks.clear();
        parts.sort((a, b) -> b.size() - a.size());
        for (int p = parts.size() - 1; p >= 0; p--) {
            final IntArrayList part = parts.get(p);
            final int[] c = new int[3 * part.size()];
            final IBlockState[] s = new IBlockState[part.size()];
            final NBTTagCompound[] d = new NBTTagCompound[part.size()];
            for (int i = 0; i < s.length; i++) {
                System.arraycopy(oldCells, 3 * part.getInt(i), c, 3 * i, 3);
                s[i] = all[part.getInt(i)];
                d[i] = data[part.getInt(i)];
            }
            // The largest part stays this entity, so whoever is working on it does not lose it.
            final FallingStructure target = p == 0 ? this : new FallingStructure(this.world);
            if (p == 0) {
                Structures.leave(this);
            }
            target.grain = this.grain;
            target.fill(c, s, d);
            target.torn |= parts.size() > 1;
            for (final Later tick : waiting) {
                if (target.cell(tick.pos) >= 0) {
                    target.ticks.add(tick);
                }
            }
            final Vector3d arm = turned.transform(new Vector3d(target.body.center).sub(oldCenter));
            final Vector3d velocity = new Vector3d(old.spin).cross(arm).add(old.velocity), spin = new Vector3d(old.spin);
            if (fracture != null && !fracture.changes.isEmpty()) {
                final Fracture.Change change = fracture.changes.get(fracture.piece[part.getInt(0)]);
                velocity.add(change.velocity()).add(change.spin().cross(arm.sub(change.arm(), new Vector3d()), new Vector3d()));
                spin.add(change.spin());
            }
            target.body.place(new Vector3d(oldPosition).add(arm), turned, velocity, spin);
            target.follow();
            target.before.set(target.now);
            if (p == 0) {
                this.opened.values().removeIf(inside -> inside.cell() < 0);
                Structures.join(this);
                Net.send(this, new Net.Blocks(this));
            } else {
                this.world.spawnEntity(target);
            }
            result.add(target);
        }
        return result;
    }

    /** Groups of connected blocks. Wood also holds diagonally, as branches do. What has different numbers is separated by a crack. Flames and water hold nothing, but water goes with other water. */
    private List<IntArrayList> parts(final IBlockState[] all, final int[] pieces) {
        final List<IntArrayList> parts = new ArrayList<>();
        final boolean[] seen = new boolean[all.length];
        for (int start = 0; start < all.length; start++) {
            if (seen[start] || all[start] == null || all[start].getBlock() instanceof BlockFire || Flowing.wet(all[start])) {
                continue;
            }
            final IntArrayList part = new IntArrayList();
            part.add(start);
            seen[start] = true;
            for (int i = 0; i < part.size(); i++) {
                final int at = part.getInt(i);
                if (all[at].getBlock() instanceof BlockFire) {
                    continue;
                }
                final boolean wood = Kind.of(all[at]).log, wet = Flowing.wet(all[at]);
                for (int k = 0; k < 27; k++) {
                    final int dx = k % 3 - 1, dy = k / 3 % 3 - 1, dz = k / 9 - 1, steps = Math.abs(dx) + Math.abs(dy) + Math.abs(dz);
                    if (steps == 0 || steps > 1 && !wood) {
                        continue;
                    }
                    final int other = this.cell(this.cells[3 * at] + dx, this.cells[3 * at + 1] + dy, this.cells[3 * at + 2] + dz);
                    if (other >= 0 && !seen[other] && all[other] != null && (!wet || Flowing.wet(all[other])) && (pieces == null || pieces[at] == pieces[other]) && (steps == 1 || Kind.of(all[other]).log)) {
                        seen[other] = true;
                        part.add(other);
                    }
                }
            }
            parts.add(part);
        }
        return parts;
    }

    // ---- An entity that does nothing by itself

    void discard() {
        this.setDead();
    }

    @Override
    public void setDead() {
        super.setDead();
        this.gone();
    }

    private void gone() {
        Structures.leave(this);
        Linking.forget(this);
    }

    @Override
    protected void entityInit() {
    }

    @Override
    public void onUpdate() {
        this.prevPosX = this.posX;
        this.prevPosY = this.posY;
        this.prevPosZ = this.posZ;
        if (this.world.isRemote) {
            this.before.set(this.now);
            this.now.set(this.next);
            if (this.placed) {
                this.setPosition(this.nextX, this.nextY, this.nextZ);
            }
        } else if (this.posY < -64) {
            this.setDead();
        }
    }

    @Override
    public void onAddedToWorld() {
        super.onAddedToWorld();
        if (this.world.isRemote || this.body != null) {
            Structures.join(this);
        } else {
            this.setDead(); // nothing useful was saved
        }
    }

    @Override
    public void onRemovedFromWorld() {
        super.onRemovedFromWorld();
        this.gone();
    }

    @Override
    public void setPosition(final double x, final double y, final double z) {
        this.posX = x;
        this.posY = y;
        this.posZ = z;
        final double r = this.radius;
        this.setEntityBoundingBox(new AxisAlignedBB(x - r, y - r, z - r, x + r, y + r, z + r));
    }

    /** The usual way is not exact enough. See Net.Pose. */
    @Override
    public void setPositionAndRotationDirect(final double x, final double y, final double z, final float yaw, final float pitch, final int steps, final boolean teleport) {
    }

    @Override
    public boolean isImmuneToExplosions() {
        return true; // see Blasting
    }

    @Override
    public boolean doesEntityNotTriggerPressurePlate() {
        return true;
    }

    /** Pistons of the world only see a large box. What they move pushes the blocks inside of it, see Space. */
    @Override
    public EnumPushReaction getPushReaction() {
        return EnumPushReaction.IGNORE;
    }

    @Override
    public boolean isPushedByWater() {
        return false;
    }

    @Override
    public boolean isInRangeToRenderDist(final double distance) {
        return false; // see StructureRenderer
    }

    private static NBTTagList list(final double... values) {
        final NBTTagList list = new NBTTagList();
        for (final double value : values) {
            list.appendTag(new NBTTagDouble(value));
        }
        return list;
    }

    @Override
    protected void writeEntityToNBT(final NBTTagCompound tag) {
        if (this.body == null) {
            return;
        }
        final Map<IBlockState, Integer> palette = new HashMap<>();
        final NBTTagList kinds = new NBTTagList(), inside = new NBTTagList();
        final int[] numbers = new int[this.states.length];
        final NBTTagCompound[] saved = this.contentsNow();
        for (int i = 0; i < numbers.length; i++) {
            Integer number = palette.get(this.states[i]);
            if (number == null) {
                number = palette.size();
                palette.put(this.states[i], number);
                kinds.appendTag(NBTUtil.writeBlockState(new NBTTagCompound(), this.states[i]));
            }
            numbers[i] = number;
            if (saved[i] != null) {
                final NBTTagCompound content = new NBTTagCompound();
                content.setInteger("block", i);
                content.setTag("data", saved[i]);
                inside.appendTag(content);
            }
        }
        final NBTTagList later = new NBTTagList();
        for (final Later tick : this.ticks) {
            final int cell = this.cell(tick.pos);
            if (cell >= 0) {
                final NBTTagCompound one = new NBTTagCompound();
                one.setInteger("block", cell);
                one.setInteger("delay", (int) Math.max(1, tick.time - this.world.getTotalWorldTime()));
                later.appendTag(one);
            }
        }
        tag.setTag("ticks", later);
        tag.setIntArray("cells", this.cells);
        tag.setIntArray("blocks", numbers);
        tag.setTag("palette", kinds);
        tag.setTag("contents", inside);
        final Quaterniond q = this.body.rotation;
        tag.setTag("turn", list(q.x, q.y, q.z, q.w));
        tag.setTag("velocity", list(this.body.velocity.x, this.body.velocity.y, this.body.velocity.z));
        tag.setTag("spin", list(this.body.spin.x, this.body.spin.y, this.body.spin.z));
        tag.setBoolean("asleep", this.body.asleep());
        tag.setInteger("grain", this.grain);
    }

    @Override
    protected void readEntityFromNBT(final NBTTagCompound tag) {
        final int[] savedCells = tag.getIntArray("cells"), numbers = tag.getIntArray("blocks");
        final NBTTagList palette = tag.getTagList("palette", 10), inside = tag.getTagList("contents", 10);
        if (numbers.length == 0 || savedCells.length != 3 * numbers.length) {
            return;
        }
        final IBlockState[] kinds = new IBlockState[palette.tagCount()], read = new IBlockState[numbers.length];
        for (int i = 0; i < kinds.length; i++) {
            kinds[i] = NBTUtil.readBlockState(palette.getCompoundTagAt(i));
            if (Kind.of(kinds[i]).air) {
                kinds[i] = Blocks.COBBLESTONE.getDefaultState(); // from a mod that is gone
            }
        }
        for (int i = 0; i < read.length; i++) {
            read[i] = kinds[numbers[i]];
        }
        final NBTTagCompound[] data = new NBTTagCompound[read.length];
        for (int i = 0; i < inside.tagCount(); i++) {
            data[inside.getCompoundTagAt(i).getInteger("block")] = inside.getCompoundTagAt(i).getCompoundTag("data");
        }
        this.grain = tag.getInteger("grain");
        this.fill(savedCells, read, data);
        final NBTTagList later = tag.getTagList("ticks", 10);
        for (int i = 0; i < later.tagCount(); i++) {
            final int block = later.getCompoundTagAt(i).getInteger("block");
            if (block >= 0 && block < read.length) {
                this.ticks.add(new Later(this.block(block), read[block].getBlock(), this.world.getTotalWorldTime() + later.getCompoundTagAt(i).getInteger("delay"), 0));
            }
        }
        final NBTTagList q = tag.getTagList("turn", 6), v = tag.getTagList("velocity", 6), w = tag.getTagList("spin", 6);
        this.body.place(new Vector3d(this.posX, this.posY, this.posZ), new Quaterniond(q.getDoubleAt(0), q.getDoubleAt(1), q.getDoubleAt(2), q.getDoubleAt(3)).normalize(),
                new Vector3d(v.getDoubleAt(0), v.getDoubleAt(1), v.getDoubleAt(2)), new Vector3d(w.getDoubleAt(0), w.getDoubleAt(1), w.getDoubleAt(2)));
        if (tag.getBoolean("asleep")) {
            this.body.sleep();
        }
        this.follow();
        this.before.set(this.now);
    }

    @Override
    public void writeSpawnData(final ByteBuf out) {
        this.writeBlocks(out);
    }

    void writeBlocks(final ByteBuf raw) {
        final PacketBuffer out = new PacketBuffer(raw);
        final List<Integer> seen = new ArrayList<>();
        out.writeVarInt(this.states.length);
        out.writeInt(this.cells[0]).writeInt(this.cells[1]).writeInt(this.cells[2]);
        for (int i = 0; i < this.states.length; i++) {
            for (int k = 0; k < 3; k++) {
                out.writeShort(this.cells[3 * i + k] - this.cells[k]);
            }
            out.writeVarInt(Block.getStateId(this.states[i]));
            if (this.states[i].getBlock() instanceof SlantedBlock) {
                out.writeVarInt(Block.getStateId(this.sources[i]));
            }
            if (this.look(i) != null) {
                seen.add(i);
            }
        }
        out.writeVarInt(seen.size());
        for (final int cell : seen) {
            out.writeVarInt(cell);
            out.writeCompoundTag(this.look(cell));
        }
        out.writeDouble(this.center.x).writeDouble(this.center.y).writeDouble(this.center.z);
        out.writeDouble(this.posX).writeDouble(this.posY).writeDouble(this.posZ);
        out.writeFloat(this.now.x).writeFloat(this.now.y).writeFloat(this.now.z).writeFloat(this.now.w);
    }

    @Override
    public void readSpawnData(final ByteBuf in) {
        this.readBlocks(in);
    }

    void readBlocks(final ByteBuf raw) {
        final PacketBuffer in = new PacketBuffer(raw);
        final int count = in.readVarInt();
        final int[] first = {in.readInt(), in.readInt(), in.readInt()}, newCells = new int[3 * count];
        final IBlockState[] newStates = new IBlockState[count], newSources = new IBlockState[count];
        final NBTTagCompound[] newContents = new NBTTagCompound[count];
        for (int i = 0; i < count; i++) {
            for (int k = 0; k < 3; k++) {
                newCells[3 * i + k] = first[k] + in.readShort();
            }
            newStates[i] = Block.getStateById(in.readVarInt());
            if (newStates[i].getBlock() instanceof SlantedBlock) {
                newSources[i] = Block.getStateById(in.readVarInt());
            }
        }
        try {
            for (int i = in.readVarInt(); i > 0; i--) {
                newContents[in.readVarInt()] = in.readCompoundTag();
            }
        } catch (final IOException e) {
            throw new IllegalStateException(e);
        }
        final Vector3d moved = new Vector3d(this.center);
        this.shown.clear();
        this.cells = newCells;
        this.states = newStates;
        this.sources = newSources;
        this.contents = newContents;
        this.center.set(in.readDouble(), in.readDouble(), in.readDouble());
        final double x = in.readDouble(), y = in.readDouble(), z = in.readDouble();
        final Quaternionf turn = new Quaternionf(in.readFloat(), in.readFloat(), in.readFloat(), in.readFloat());
        this.reindex();
        this.measure();
        this.shape();
        this.version++;
        if (this.placed) {
            // Only the centre is another one. The movement goes on as before, or it would stutter with every breaking leaf.
            this.center.sub(moved, moved);
            final Vector3d old = this.before.transform(moved, new Vector3d()), current = this.now.transform(moved, new Vector3d()), then = this.next.transform(moved, new Vector3d());
            this.setPosition(this.posX + current.x, this.posY + current.y, this.posZ + current.z);
            this.prevPosX = this.lastTickPosX += old.x;
            this.prevPosY = this.lastTickPosY += old.y;
            this.prevPosZ = this.lastTickPosZ += old.z;
            this.nextX += then.x;
            this.nextY += then.y;
            this.nextZ += then.z;
            return;
        }
        this.placed = true;
        this.pose(x, y, z, turn);
        this.setPosition(x, y, z);
        this.prevPosX = this.lastTickPosX = x;
        this.prevPosY = this.lastTickPosY = y;
        this.prevPosZ = this.lastTickPosZ = z;
        this.now.set(turn);
        this.before.set(turn);
    }

    /** The tile entity a block had, for drops. */
    TileEntity tileEntity(final int cell, final BlockPos pos) {
        final Opening.Inside inside = this.opened.get(this.block(cell));
        if (inside != null && inside.stale) {
            inside.save();
        }
        if (this.contents[cell] == null) {
            return null;
        }
        final TileEntity entity = TileEntity.create(this.world, this.contents[cell].copy());
        if (entity != null) {
            entity.setWorld(this.world);
            entity.setPos(pos);
        }
        return entity;
    }
}
