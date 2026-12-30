package dev.worldphysics;

import dev.worldphysics.engine.Stuff;
import dev.worldphysics.joml.Vector3d;
import net.minecraft.block.Block;
import net.minecraft.block.BlockBrewingStand;
import net.minecraft.block.BlockButton;
import net.minecraft.block.BlockDispenser;
import net.minecraft.block.BlockDoor;
import net.minecraft.block.BlockFenceGate;
import net.minecraft.block.BlockFire;
import net.minecraft.block.BlockFlowerPot;
import net.minecraft.block.BlockFurnace;
import net.minecraft.block.BlockHopper;
import net.minecraft.block.BlockLever;
import net.minecraft.block.BlockNote;
import net.minecraft.block.BlockPistonBase;
import net.minecraft.block.BlockPistonExtension;
import net.minecraft.block.BlockPortal;
import net.minecraft.block.BlockRailBase;
import net.minecraft.block.BlockRedstoneComparator;
import net.minecraft.block.BlockRedstoneLight;
import net.minecraft.block.BlockRedstoneRepeater;
import net.minecraft.block.BlockRedstoneWire;
import net.minecraft.block.BlockTNT;
import net.minecraft.block.BlockTrapDoor;
import net.minecraft.block.material.EnumPushReaction;
import net.minecraft.block.material.Material;
import net.minecraft.block.state.BlockPistonStructureHelper;
import net.minecraft.block.state.IBlockState;
import net.minecraft.entity.Entity;
import net.minecraft.entity.item.EntityItem;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.init.Blocks;
import net.minecraft.init.SoundEvents;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.DamageSource;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.EnumHand;
import net.minecraft.util.EnumParticleTypes;
import net.minecraft.util.ITickable;
import net.minecraft.util.SoundCategory;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;
import net.minecraft.world.WorldServer;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * Lets the blocks of a structure work by the rules of the game itself. For a moment the world shows the blocks of the structure
 * instead of its own, in the coordinates of the structure, and takes every change for it. So doors, switches, redstone, furnaces
 * and placing blocks need no rules of their own. The changed methods of the world ask here, see Hooks.
 */
public final class Within {
    /** New blocks may reach this far into others, since nothing lies perfectly straight. */
    private static final double SLACK = 0.15;
    /** Ticks in flames, on average. */
    private static final int GRACE = 10;
    private static final IBlockState AIR = Blocks.AIR.getDefaultState();
    /** One for each side, as both may run in the same game. */
    private static volatile Within server, client;

    private final FallingStructure structure;
    private final World world;
    private final Thread thread = Thread.currentThread();
    private final Map<BlockPos, IBlockState> changes = new LinkedHashMap<>();
    /** Those somebody asked for. None is remembered as null. */
    private final Map<BlockPos, TileEntity> entities = new HashMap<>();
    /** Items, lit TNT and the like that came into being. */
    private final List<Entity> made = new ArrayList<>();
    private boolean refused, rebuild, pouring;
    private final List<Net.Slide> slides = new ArrayList<>();
    /** Pistons and notes wait until everything else is done, as in the world. */
    private final ArrayDeque<Runnable> events = new ArrayDeque<>();

    private Within(final FallingStructure structure) {
        this.structure = structure;
        this.world = structure.world;
    }

    /** @return the structure this world stands for at the moment, or null */
    public static Within of(final World world) {
        final Within within = world.isRemote ? client : server;
        return within != null && within.world == world && within.thread == Thread.currentThread() ? within : null;
    }

    private void set(final Within now) {
        if (this.world.isRemote) {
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
        if (of(structure.world) != null || structure.isDead) {
            return false;
        }
        final Within within = new Within(structure);
        final boolean capturing = within.world.captureBlockSnapshots;
        boolean keep = false;
        within.set(within);
        try {
            keep = work.test(within);
            for (int i = 0; keep && i < 64 && !within.events.isEmpty(); i++) {
                within.events.poll().run();
            }
            if (keep) {
                within.compare();
            }
        } catch (final RuntimeException e) {
            // Blocks of other mods may not expect this. Better a furnace that goes out than a world that cannot be opened any more.
            WorldPhysics.LOGGER.error("A block in {} does not work there, nothing was changed", structure, e);
            structure.cooking.clear();
            keep = false;
        } finally {
            within.set(null);
            within.world.captureBlockSnapshots = capturing; // an error while something was placed would leave it on
        }
        if (keep) {
            within.finish();
        }
        for (final Opening.Inside inside : structure.opened.values()) {
            inside.entity.setWorld(null); // from now on there is no world around it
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

    // ---- What the world answers

    IBlockState state(final BlockPos pos) {
        final IBlockState changed = this.changes.isEmpty() ? null : this.changes.get(pos);
        return changed != null ? changed : this.before(pos);
    }

    /** What is really there in the world. */
    static IBlockState real(final World world, final BlockPos pos) {
        final Within within = of(world);
        return within == null ? world.getBlockState(pos) : within.outside(() -> world.getBlockState(pos));
    }

    private IBlockState before(final BlockPos pos) {
        final int cell = this.structure.cell(pos.getX(), pos.getY(), pos.getZ());
        return cell < 0 ? AIR : this.structure.states[cell];
    }

    TileEntity entity(final BlockPos pos) {
        final BlockPos at = pos.toImmutable();
        if (this.entities.containsKey(at)) {
            return this.entities.get(at);
        }
        final int cell = this.structure.cell(at);
        TileEntity entity = null;
        if (cell >= 0 && this.structure.contents.length > cell && this.structure.contents[cell] != null) {
            final Opening.Inside inside = this.world.isRemote ? null : Opening.inside(this.structure, cell);
            entity = inside != null ? inside.entity : this.structure.tileEntity(cell, at);
            if (entity != null) {
                entity.setWorld(this.world);
                entity.setPos(at);
                entity.updateContainingBlockInfo();
            }
        }
        this.entities.put(at, entity);
        return entity;
    }

    void entity(final BlockPos pos, final TileEntity entity) {
        final BlockPos at = pos.toImmutable();
        if (entity != null) {
            entity.setWorld(this.world);
            entity.setPos(at);
            entity.validate();
            entity.updateContainingBlockInfo();
        }
        this.entities.put(at, entity);
    }

    private static boolean starts(final IBlockState state) {
        final Block block = state.getBlock();
        return state.canProvidePower() || block instanceof BlockFire || block instanceof BlockPistonBase || block instanceof BlockRedstoneLight || block instanceof BlockTNT || block instanceof BlockRailBase;
    }

    /** The same steps as in the world itself. */
    boolean change(final BlockPos pos, final IBlockState state, final int flags) {
        final BlockPos at = pos.toImmutable();
        final IBlockState old = this.state(at);
        if (old == state || !(this.world instanceof WorldServer)) {
            return false;
        }
        if (Kind.of(state).liquid && (Flowing.wet(state) ? !this.pouring : Kind.of(old).liquid)) {
            return false; // see Flowing
        }
        if (state.getBlock() instanceof BlockPortal || Kind.of(state).liquid && !Flowing.wet(state) || !this.pouring && (Kind.of(old).air || Kind.of(old).liquid) && !Kind.of(state).air && !this.room(at, state, true)) {
            this.refused = true;
            return false;
        }
        final Block block = state.getBlock(), before = old.getBlock();
        final TileEntity entity = before.hasTileEntity(old) ? this.entity(at) : null;
        this.changes.put(at, state);
        final boolean other = before != block;
        if (other && (entity != null || old.canProvidePower() || before instanceof BlockPistonExtension)) {
            before.breakBlock(this.world, at, old); // chests spill what is in them
            if (this.state(at).getBlock() != block) {
                return false;
            }
        }
        if (other) {
            this.entity(at, block.hasTileEntity(state) ? block.createTileEntity(this.world, state) : null);
        } else if (entity != null) {
            entity.updateContainingBlockInfo();
        }
        if (other && starts(state)) {
            block.onBlockAdded(this.world, at, state);
        }
        if ((flags & 1) != 0) {
            this.world.notifyNeighborsRespectDebug(at, before, true);
            if (state.hasComparatorInputOverride()) {
                this.world.updateComparatorOutputLevel(at, block);
            }
        } else if ((flags & 16) == 0) {
            this.world.updateObservingBlocksAt(at, block);
        }
        return true;
    }

    /** Water comes and goes. */
    void pour(final Map<BlockPos, IBlockState> water) {
        this.pouring = true;
        water.forEach((pos, state) -> {
            if (!Kind.of(state).air) {
                Flowing.wash(this.world, pos, this.state(pos));
            }
            this.world.setBlockState(pos, state, 3);
        });
        this.pouring = false;
    }

    /** Whether the world leaves room for water there. */
    boolean open(final BlockPos pos) {
        final BlockPos at = this.toWorld(pos);
        return this.structure.states.length + this.changes.size() < Config.maxBlocks && this.outside(() -> !this.world.isOutsideBuildHeight(at) && !Shapes.isFull(this.world, at, this.world.getBlockState(at)));
    }

    /** Ticks for switches and the like. Leaves, sand and water stay as they are while they lie around. */
    void schedule(final BlockPos pos, final Block block, final int delay, final int priority) {
        if (works(block) && !this.scheduled(pos, block)) {
            long time = this.world.getTotalWorldTime() + delay;
            if (block instanceof BlockFire) {
                // A large house burns in fewer, larger steps, since every step changes the whole structure.
                time += Math.floorMod(-time, (long) Math.max(1, Math.min(40, this.structure.states.length / 50)));
            }
            this.structure.ticks.add(new FallingStructure.Later(pos.toImmutable(), block, time, priority));
        }
    }

    boolean scheduled(final BlockPos pos, final Block block) {
        for (final FallingStructure.Later tick : this.structure.ticks) {
            if (tick.block == block && tick.pos.equals(pos)) {
                return true;
            }
        }
        return false;
    }

    void add(final Entity entity) {
        this.made.add(entity);
    }

    void event(final BlockPos pos, final Block block, final int id, final int data) {
        final BlockPos at = pos.toImmutable();
        if (block instanceof BlockPistonBase) {
            this.events.add(() -> this.piston(at, id == 0));
        } else if (block instanceof BlockNote) {
            this.events.add(() -> {
                final IBlockState state = this.state(at);
                if (state.getBlock() == block) {
                    state.onBlockEventReceived(this.world, at, id, data);
                }
            });
        }
    }

    /** What moves is found by the rules of the game. It arrives at once, only players see it slide. For terrain and other structures see Pushing. */
    private void piston(final BlockPos pos, final boolean out) {
        final IBlockState base = this.state(pos);
        if (!(base.getBlock() instanceof BlockPistonBase) || base.getValue(BlockPistonBase.EXTENDED) == out || this.world.isRemote) {
            return;
        }
        final EnumFacing way = base.getValue(BlockPistonBase.FACING), to = out ? way : way.getOpposite();
        final boolean sticky = base.getBlock() == Blocks.STICKY_PISTON;
        final BlockPos arm = pos.offset(way);
        final Map<BlockPos, IBlockState> after = new LinkedHashMap<>();
        after.put(pos, base.withProperty(BlockPistonBase.EXTENDED, out));
        final IBlockState head = this.state(arm);
        if (!out && head.getBlock() == Blocks.PISTON_HEAD) {
            this.changes.put(arm, AIR); // it is in nobodys way
            after.put(arm, AIR);
        }
        final Net.Slide slide = new Net.Slide(this.structure, pos, out ? null : base, to);
        if (!out && head.getBlock() == Blocks.PISTON_HEAD) {
            slide.blocks.put(pos, head);
        }
        final Map<BlockPos, IBlockState> before = new HashMap<>();
        before.put(pos, base);
        before.put(arm, head);
        if (out || sticky && this.pulls(arm.offset(way), way)) {
            final BlockPistonStructureHelper found = new BlockPistonStructureHelper(this.world, pos, way, out);
            final boolean moves = found.canMove() && this.free(found, to, arm, out);
            if (!moves && out) {
                return;
            }
            if (moves) {
                final List<BlockPos> popped = new ArrayList<>(found.getBlocksToDestroy());
                Collections.reverse(popped);
                for (final BlockPos p : popped) {
                    final IBlockState state = this.state(p);
                    before.put(p, state);
                    state.getBlock().dropBlockAsItem(this.world, p, state, 0);
                    this.change(p, AIR, 2 | 16);
                }
                final Map<BlockPos, IBlockState> pushed = new LinkedHashMap<>();
                found.getBlocksToMove().forEach(p -> pushed.put(p.toImmutable(), this.state(p)));
                pushed.forEach((p, state) -> {
                    before.put(p, state);
                    before.putIfAbsent(p.offset(to), this.state(p.offset(to)));
                    after.put(p, AIR);
                });
                pushed.forEach((p, state) -> {
                    after.put(p.offset(to), state);
                    slide.blocks.put(p.offset(to), state);
                });
            }
            if (out) {
                after.put(arm, Blocks.PISTON_HEAD.getDefaultState().withProperty(BlockPistonExtension.FACING, way)
                        .withProperty(BlockPistonExtension.TYPE, sticky ? BlockPistonExtension.EnumPistonType.STICKY : BlockPistonExtension.EnumPistonType.DEFAULT));
                slide.blocks.put(arm, after.get(arm));
            }
        }
        this.slides.add(slide);
        // First everything is in its place, then the neighbours hear of it.
        after.forEach((p, state) -> {
            this.changes.put(p, state);
            this.entities.put(p, null); // nothing with contents can be pushed
        });
        after.forEach((p, state) -> {
            final IBlockState old = before.get(p);
            if (old.getBlock() != state.getBlock()) {
                if (old.canProvidePower()) {
                    old.getBlock().breakBlock(this.world, p, old);
                }
                if (state.canProvidePower()) {
                    state.getBlock().onBlockAdded(this.world, p, state);
                }
            }
            this.world.notifyNeighborsOfStateChange(p, old.getBlock(), true);
            this.world.neighborChanged(p, state.getBlock(), p);
        });
        this.world.playSound(null, pos, out ? SoundEvents.BLOCK_PISTON_EXTEND : SoundEvents.BLOCK_PISTON_CONTRACT, SoundCategory.BLOCKS, 0.5F, this.world.rand.nextFloat() * 0.2F + 0.6F);
    }

    /** Whether a sticky piston takes this block along. */
    private boolean pulls(final BlockPos pos, final EnumFacing way) {
        final IBlockState state = this.state(pos);
        return !Kind.of(state).air && BlockPistonBase.canPush(state, this.world, pos, way.getOpposite(), false, way)
                && (state.getPushReaction() == EnumPushReaction.NORMAL || state.getBlock() instanceof BlockPistonBase);
    }

    /** Whether nothing outside the structure stops the piston, after it has pushed away what it can. People are pushed away, see Standing. */
    private boolean free(final BlockPistonStructureHelper found, final EnumFacing to, final BlockPos arm, final boolean out) {
        final List<BlockPos> pushed = found.getBlocksToMove();
        if (this.structure.states.length + this.changes.size() >= Config.maxBlocks) {
            return false;
        }
        final List<Vec3d> front = new ArrayList<>();
        if (out && Kind.of(this.state(arm)).air) {
            front.addAll(points(this.structure, arm, Shapes.of(this.world, arm, Blocks.STONE.getDefaultState())));
        }
        for (final BlockPos pos : pushed) {
            final BlockPos next = pos.offset(to);
            if (!pushed.contains(next) && Kind.of(this.state(next)).air) {
                front.addAll(points(this.structure, next, Shapes.of(this.world, pos, this.state(pos))));
            }
        }
        final Pushing pushing = new Pushing(this.structure, this.structure.turn(new Vec3d(to.getDirectionVec())), front, new ArrayList<>(pushed));
        return this.outside(pushing::makeRoom);
    }

    /** The items that lie in a box of the structure. Nothing falls into a hopper that lies on its side. */
    List<EntityItem> items(final AxisAlignedBB box) {
        if (this.structure.turn(new Vec3d(0, 1, 0)).y <= 0.3) {
            return new ArrayList<>();
        }
        final Vec3d size = new Vec3d(box.maxX - box.minX, box.maxY - box.minY, box.maxZ - box.minZ);
        final Vec3d middle = this.structure.toWorld(new Vec3d(box.minX + size.x / 2, box.minY + size.y / 2, box.minZ + size.z / 2));
        final AxisAlignedBB inside = box.grow(0.125);
        return this.outside(() -> this.world.getEntitiesWithinAABB(EntityItem.class, new AxisAlignedBB(middle, middle).grow(size.length() / 2),
                e -> e.isEntityAlive() && inside.contains(this.structure.toLocal(e.getPositionVector().add(0, e.height / 2, 0)))));
    }

    /** Rain falls on a structure unless another part of it is above. */
    boolean raining(final BlockPos pos) {
        if (!this.world.isRaining()) {
            return false;
        }
        final Vec3d at = this.structure.toWorld(middle(pos));
        for (int i = 1; i < 32; i++) {
            final int over = this.structure.cell(new BlockPos(this.structure.toLocal(at.add(0, i, 0))));
            if (over >= 0 && !this.structure.block(over).equals(pos) && !this.structure.boxes(over).isEmpty()) {
                return false;
            }
        }
        return this.outside(() -> this.world.isRainingAt(new BlockPos(at)));
    }

    /** Green stars of something that grows. */
    void sparkle(final BlockPos pos) {
        final Vec3d at = this.structure.toWorld(middle(pos));
        ((WorldServer) this.world).spawnParticle(EnumParticleTypes.VILLAGER_HAPPY, at.x, at.y, at.z, 15, 0.4, 0.4, 0.4, 0.0);
    }

    /** What a block of the structure gets from the world next to it. */
    int received(final BlockPos pos, final EnumFacing way, final boolean direct) {
        if (this.structure.link == null || !Kind.of(this.state(pos)).air) {
            return 0;
        }
        final BlockPos at = this.toWorld(pos);
        final EnumFacing real = this.structure.toWorld(way);
        final BlockPos asks = pos.offset(way.getOpposite());
        int wired = 0;
        if (!direct && this.state(asks).getBlock() == Blocks.REDSTONE_WIRE) {
            final BlockPos wire = Linking.wire(this.world, this.structure, asks, way, at);
            if (wire != null) {
                wired = Math.max(0, real(this.world, wire).getValue(BlockRedstoneWire.POWER) - 1);
                if (wire.equals(at)) {
                    return wired;
                }
            }
        }
        return Math.max(wired, this.outside(() -> Linking.withoutStructures(() -> direct ? this.world.getStrongPower(at, real) : this.world.getRedstonePower(at, real))));
    }

    FallingStructure structure() {
        return this.structure;
    }

    static Vec3d middle(final BlockPos pos) {
        return new Vec3d(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5);
    }

    Vec3d toWorld(final Vec3d local) {
        return this.structure.toWorld(local);
    }

    BlockPos toWorld(final BlockPos local) {
        return new BlockPos(this.structure.toWorld(middle(local)));
    }

    Vec3d turn(final Vec3d way) {
        return this.structure.turn(way);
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

    /** Finds out whether the physics have to know. While the world still stands for the structure, as shapes depend on what is around. */
    private void compare() {
        this.changes.entrySet().removeIf(e -> e.getValue() == this.before(e.getKey()));
        for (final Map.Entry<BlockPos, IBlockState> change : this.changes.entrySet()) {
            this.rebuild |= !this.alike(change.getKey(), this.before(change.getKey()), change.getValue());
        }
    }

    /** Whether the physics do not notice the difference. */
    private boolean alike(final BlockPos pos, final IBlockState a, final IBlockState b) {
        if (Kind.of(a).air || Kind.of(b).air || a.getBlock() instanceof SlantedBlock || b.getBlock() instanceof SlantedBlock || Linking.reacts(a) != Linking.reacts(b)
                || cooks(a) != cooks(b) || Kindling.burns(a) != Kindling.burns(b) || a.getBlock() instanceof BlockFire != b.getBlock() instanceof BlockFire || Kind.of(a).liquid != Kind.of(b).liquid) {
            return false;
        }
        final int cell = this.structure.cell(pos);
        final List<AxisAlignedBB> now = Shapes.of(this.world, pos, b);
        if (cell < 0 || !now.equals(this.structure.boxes(cell))) {
            return false;
        }
        final Stuff x = Materials.of(a, null, now), y = Materials.of(b, null, now);
        return x.mass() == y.mass() && x.strength() == y.strength() && x.breaks() == y.breaks() && x.ghost() == y.ghost();
    }

    private void finish() {
        final FallingStructure s = this.structure;
        final Vector3d speed = s.body == null ? new Vector3d() : s.body.velocity;
        for (final Entity entity : this.made) {
            final Vec3d motion = this.turn(new Vec3d(entity.motionX, entity.motionY, entity.motionZ)), at = s.toWorld(entity.getPositionVector());
            entity.motionX = motion.x + speed.x * 0.05;
            entity.motionY = motion.y + speed.y * 0.05;
            entity.motionZ = motion.z + speed.z * 0.05;
            entity.setLocationAndAngles(at.x, at.y, at.z, entity.rotationYaw, entity.rotationPitch);
        }
        final Map<BlockPos, NBTTagCompound> contents = new HashMap<>();
        for (final Map.Entry<BlockPos, TileEntity> entry : this.entities.entrySet()) {
            final BlockPos pos = entry.getKey();
            final TileEntity entity = entry.getValue();
            final Opening.Inside inside = s.opened.get(pos);
            if (entity != null && inside != null && inside.entity == entity) {
                inside.stale = true;
                continue;
            }
            final int cell = s.cell(pos);
            final NBTTagCompound saved = entity == null ? null : entity.writeToNBT(new NBTTagCompound()), old = cell < 0 ? null : s.contents[cell];
            if (saved == null ? old != null : !saved.equals(old)) {
                contents.put(pos, saved);
                this.rebuild |= entity instanceof SlantedEntity;
            }
        }
        s.flows |= !this.changes.isEmpty();
        if (s.link != null && !this.changes.isEmpty()) {
            s.link.touched = true;
        }
        if (this.rebuild) {
            s.rearrange(this.changes, contents);
        } else if (!this.changes.isEmpty() || !contents.isEmpty()) {
            final Map<BlockPos, NBTTagCompound> before = new HashMap<>(), looks = new HashMap<>();
            contents.keySet().forEach(pos -> before.put(pos, s.cell(pos) < 0 ? null : s.look(s.cell(pos))));
            s.show(this.changes, contents);
            contents.keySet().forEach(pos -> {
                final NBTTagCompound look = s.cell(pos) < 0 ? null : s.look(s.cell(pos));
                if (look == null ? before.get(pos) != null : !look.equals(before.get(pos))) {
                    looks.put(pos, look);
                }
            });
            if (!this.changes.isEmpty() || !looks.isEmpty()) {
                Net.send(s, new Net.Changed(s, this.changes, looks));
            }
        }
        this.slides.forEach(slide -> Net.send(s, slide));
        this.made.forEach(this.world::spawnEntity);
    }

    /** Whether nothing in the world is in the way of a new block, neither terrain nor other structures nor somebody standing there. */
    private boolean room(final BlockPos pos, final IBlockState state, final boolean people) {
        if (Kind.of(state).liquid || this.structure.states.length + this.changes.size() >= Config.maxBlocks) {
            return false;
        }
        final List<AxisAlignedBB> boxes = Shapes.of(this.world, pos, state);
        return this.outside(() -> this.room(pos, state, boxes, people));
    }

    private boolean room(final BlockPos pos, final IBlockState state, final List<AxisAlignedBB> boxes, final boolean people) {
        final Vec3d middle = this.structure.toWorld(middle(pos));
        final BlockPos at = new BlockPos(middle);
        if (this.world.isOutsideBuildHeight(at)) {
            return false;
        }
        if (boxes.isEmpty()) {
            final IBlockState there = this.world.getBlockState(at);
            return !Shapes.isFull(this.world, at, there) && !(state.getBlock() instanceof BlockFire && Kind.of(there).liquid);
        }
        for (final Vec3d point : points(this.structure, pos, boxes)) {
            if (this.taken(point)) {
                return false;
            }
        }
        if (!people) {
            return true;
        }
        for (final Entity entity : this.world.getEntitiesInAABBexcluding(null, new AxisAlignedBB(middle, middle).grow(1),
                e -> e.preventEntitySpawning && !(e instanceof EntityPlayer && ((EntityPlayer) e).isSpectator()))) {
            final AxisAlignedBB body = entity.getEntityBoundingBox();
            for (double x = 0; x <= 1; x += 0.5) {
                for (double z = 0; z <= 1; z += 0.5) {
                    for (double y = 0; y <= 1; y += 0.125) {
                        final Vec3d local = this.structure.toLocal(new Vec3d(body.minX + x * (body.maxX - body.minX), body.minY + y * (body.maxY - body.minY), body.minZ + z * (body.maxZ - body.minZ)))
                                .subtract(pos.getX(), pos.getY(), pos.getZ());
                        for (final AxisAlignedBB box : boxes) {
                            if (box.shrink(0.05).contains(local)) {
                                return false;
                            }
                        }
                    }
                }
            }
        }
        return true;
    }

    /** Points inside of a block of the structure that stand for all of it, in the world. */
    static List<Vec3d> points(final FallingStructure structure, final BlockPos pos, final List<AxisAlignedBB> boxes) {
        final List<Vec3d> all = new ArrayList<>(27 * boxes.size());
        for (final AxisAlignedBB box : boxes) {
            for (int i = 0; i < 27; i++) {
                all.add(structure.toWorld(new Vec3d(pos.getX() + between(box.minX, box.maxX, i % 3), pos.getY() + between(box.minY, box.maxY, i / 3 % 3), pos.getZ() + between(box.minZ, box.maxZ, i / 9))));
            }
        }
        return all;
    }

    private static double between(final double from, final double to, final int which) {
        final double half = Math.max(0, (to - from) / 2 - SLACK);
        return (from + to) / 2 + (which - 1) * half;
    }

    private boolean taken(final Vec3d at) {
        if (Pushing.solid(this.world, at)) {
            return true;
        }
        for (final FallingStructure other : Structures.in(this.world)) {
            if (other != this.structure && Pushing.holds(other, at)) {
                return true;
            }
        }
        return false;
    }

    // ---- What uses it

    private static boolean works(final Block block) {
        return block.getDefaultState().canProvidePower() || block instanceof BlockRedstoneLight || block instanceof BlockDispenser || block instanceof BlockFire;
    }

    /** What a block of a structure drops. */
    static List<ItemStack> drops(final FallingStructure structure, final int cell, final EntityPlayer player, final int fortune) {
        final List<ItemStack> all = new ArrayList<>();
        run(structure, within -> {
            all.addAll(Drops.of(structure.world, structure.block(cell), structure.states[cell], player, fortune));
            return false;
        });
        return all;
    }

    /** Doors, switches and the like. */
    static boolean clickable(final IBlockState state) {
        final Block block = state.getBlock();
        return block instanceof BlockDoor || block instanceof BlockTrapDoor ? state.getMaterial() != Material.IRON
                : block instanceof BlockFenceGate || block instanceof BlockLever || block instanceof BlockButton || block instanceof BlockRedstoneRepeater
                || block instanceof BlockRedstoneComparator || block instanceof BlockNote || block instanceof BlockFlowerPot;
    }

    /** A right click on a block. All places are in the coordinates of the structure. */
    static boolean click(final EntityPlayerMP player, final FallingStructure structure, final BlockPos pos, final EnumFacing face, final Vec3d point, final EnumHand hand) {
        return run(structure, within -> Placing.aiming(player, structure, () -> {
            final IBlockState state = within.state(pos);
            return state.getBlock().onBlockActivated(within.world, pos, state, player, hand, face, (float) (point.x - pos.getX()), (float) (point.y - pos.getY()), (float) (point.z - pos.getZ()));
        }));
    }

    /** What does something in every tick. */
    static boolean cooks(final IBlockState state) {
        return state.getBlock() instanceof BlockFurnace || state.getBlock() instanceof BlockBrewingStand || state.getBlock() instanceof BlockHopper;
    }

    /** Switches that were about to change when everything fell go on in the structure. */
    static void takeTicks(final WorldServer world, final FallingStructure structure) {
        for (int i = 0; i < structure.states.length; i++) {
            final Block block = structure.states[i].getBlock();
            if (works(block)) {
                final BlockPos pos = structure.block(i);
                if (world.isUpdateScheduled(pos, block)) {
                    structure.ticks.add(new FallingStructure.Later(pos, block, world.getTotalWorldTime() + 10, 0));
                }
            }
        }
    }

    /** Whoever stands in the flames of a structure burns, and water puts that out. */
    private static void burn(final FallingStructure structure, final World world) {
        for (final Entity entity : world.getEntitiesInAABBexcluding(structure, structure.getEntityBoundingBox(),
                e -> e.isEntityAlive() && !(e instanceof FallingStructure) && !(e instanceof EntityPlayer && ((EntityPlayer) e).isSpectator()))) {
            for (double y = 0.1; y < entity.height; y += 0.5) {
                final int cell = structure.cell(new BlockPos(structure.toLocal(entity.getPositionVector().add(0, y, 0))));
                if (cell >= 0 && Flowing.wet(structure.states[cell])) {
                    entity.extinguish();
                    entity.fallDistance = 0;
                    break;
                }
                if (cell >= 0 && structure.states[cell].getBlock() instanceof BlockFire) {
                    // Players have a moment to get out before they burn, as in the world.
                    if (!entity.isImmuneToFire() && (!(entity instanceof EntityPlayer) || world.rand.nextInt(GRACE) == 0)) {
                        entity.setFire(8);
                    }
                    entity.attackEntityFrom(DamageSource.IN_FIRE, 1);
                    break;
                }
            }
        }
    }

    /** Server, once per tick: switches jump back, furnaces and fires burn, hoppers move things. */
    static void tick(final FallingStructure structure) {
        if (structure.isDead) {
            return;
        }
        final World world = structure.world;
        if (structure.burning || structure.wet) {
            burn(structure, world);
        }
        Flowing.tick(structure);
        if (structure.isDead) {
            return;
        }
        Linking.tick(structure);
        if (!structure.isDead) {
            Kindling.tick(structure);
        }
        final long time = world.getTotalWorldTime();
        final List<FallingStructure.Later> due = new ArrayList<>();
        for (final FallingStructure.Later tick : structure.ticks) {
            if (tick.time <= time) {
                due.add(tick);
            }
        }
        if (due.isEmpty() && structure.cooking.isEmpty()) {
            return;
        }
        structure.ticks.removeAll(due);
        due.sort((a, b) -> a.time != b.time ? Long.compare(a.time, b.time) : Integer.compare(a.priority, b.priority));
        run(structure, within -> {
            for (final FallingStructure.Later tick : due) {
                final IBlockState state = within.state(tick.pos);
                if (state.getBlock() instanceof BlockFire && Kind.of(real(world, within.toWorld(tick.pos))).liquid) {
                    world.setBlockState(tick.pos, AIR, 3);
                } else if (state.getBlock() == tick.block) {
                    tick.block.updateTick(world, tick.pos, state, world.rand);
                }
            }
            for (final BlockPos pos : new ArrayList<>(structure.cooking)) {
                final TileEntity entity = cooks(within.state(pos)) ? within.entity(pos) : null;
                if (entity instanceof ITickable) {
                    ((ITickable) entity).update();
                }
            }
            return true;
        });
    }

    /** Client: flames and smoke of some of the blocks, about as often as in the world. */
    static void animate(final FallingStructure structure, final double share, final Random random) {
        final double wanted = structure.states.length * share;
        final int count = (int) wanted + (random.nextDouble() < wanted % 1 ? 1 : 0);
        if (count > 0) {
            run(structure, within -> {
                for (int i = 0; i < count; i++) {
                    final int cell = random.nextInt(structure.states.length);
                    final IBlockState state = structure.states[cell];
                    if (!Kind.of(state).leaf) {
                        state.getBlock().randomDisplayTick(state, structure.world, structure.block(cell), random);
                    }
                }
                return false;
            });
        }
    }
}
