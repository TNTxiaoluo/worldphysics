package dev.worldphysics;

import dev.worldphysics.engine.Fracture;
import dev.worldphysics.engine.Solid;
import dev.worldphysics.engine.Space;
import dev.worldphysics.engine.Stuff;
import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.minecraft.block.state.IBlockState;
import net.minecraft.init.Blocks;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;
import net.minecraft.world.WorldServer;
import net.minecraftforge.event.world.WorldEvent;
import net.minecraftforge.fml.common.eventhandler.EventPriority;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** All moving structures of every world, on both sides, and on the server the physics that move them. */
public final class Structures {
    static final double GRAVITY = 11;
    private static final double FRICTION = 0.6;
    /** Steps of the physics per game tick. */
    private static final int PARTS = 8;
    private static final Map<World, Structures> ALL = new ConcurrentHashMap<>();
    private static final double TICK = 0.05;
    /** Cracks through one structure at a time, and ticks between two looks at those that only lie there. */
    private static final int CRACKS = 8, PATIENCE = 10;
    public static double lastMillis;
    /** Milliseconds per tick from which on the physics take larger steps, so that the game keeps running. */
    static double busy = 20;
    /** See Space.ram: a wall of stone takes a blow of 300, that is a mass of 30 at 10 blocks per second, on every block. */
    private static final double RAM = 8;
    private double usual;
    /** Blocks leave the world to become a structure, with all that is in them. */
    static boolean taking;

    private final List<FallingStructure> list = new ArrayList<>();
    private final Space space;
    /** Fences, stairs and the like look around to know their shape, so they are asked only once per tick. */
    private final Long2ObjectOpenHashMap<double[][]> shapes = new Long2ObjectOpenHashMap<>();

    /** Terrain that a piston of a structure is moving, and until when. It is in nobodys way. */
    private final Long2LongOpenHashMap passing = new Long2LongOpenHashMap();

    Structures() {
        this.space = null;
    }

    private Structures(final World world) {
        final BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        this.space = new Space(new Solid() {
            private double[][] shape(final int x, final int y, final int z) {
                final IBlockState state = world.getBlockState(at.setPos(x, y, z));
                if (!Structures.this.passing.isEmpty() && Structures.this.passing.containsKey(at.toLong())) {
                    return Shapes.EMPTY;
                }
                final Kind kind = Kind.of(state);
                if (kind.air || kind.liquid) {
                    return Shapes.EMPTY;
                }
                if (state.isFullCube()) {
                    return Shapes.parts(Shapes.of(world, at, state));
                }
                final long key = at.toLong();
                double[][] parts = Structures.this.shapes.get(key);
                if (parts == null) {
                    parts = Shapes.parts(Shapes.of(world, at.toImmutable(), state));
                    Structures.this.shapes.put(key, parts);
                }
                return parts;
            }

            @Override
            public boolean at(final int x, final int y, final int z) {
                return this.shape(x, y, z) == Shapes.FULL;
            }

            @Override
            public Stuff stuff(final int x, final int y, final int z) {
                return Materials.standing(world, at.setPos(x, y, z), world.getBlockState(at));
            }

            @Override
            public double[][] parts(final int x, final int y, final int z) {
                final double[][] parts = this.shape(x, y, z);
                return parts == Shapes.FULL || parts == Shapes.EMPTY ? null : parts;
            }
        }, GRAVITY, FRICTION);
        // Wood floats on lava as well, for as long as it lasts.
        this.space.water = (x, y, z) -> Kind.of(world.getBlockState(at.setPos(x, y, z))).liquid;
    }

    /** How many more structures may appear. Those that lie still hardly cost anything. */
    static int room(final World world) {
        int busy = 0;
        for (final FallingStructure structure : in(world)) {
            busy += structure.body.asleep() ? 1 : 4;
        }
        return Config.maxStructures - (busy + 3) / 4;
    }

    public static List<FallingStructure> in(final World world) {
        final Structures structures = world == null || ALL.isEmpty() ? null : ALL.get(world);
        return structures == null ? Collections.emptyList() : structures.list;
    }

    static void join(final FallingStructure structure) {
        final List<FallingStructure> list = ALL.computeIfAbsent(structure.world, Structures::new).list;
        if (!list.contains(structure)) {
            list.add(structure);
        }
    }

    static void leave(final FallingStructure structure) {
        final Structures structures = ALL.get(structure.world);
        if (structures != null && structures.list.remove(structure) && !structure.world.isRemote) {
            // Whatever leaned on it has to move on.
            for (final FallingStructure other : structures.list) {
                if (other.position().distanceTo(structure.position()) < other.reach() + structure.reach()) {
                    other.body.wake();
                }
            }
        }
    }

    /** These blocks of the world slide one further. */
    static void pass(final WorldServer world, final List<BlockPos> blocks, final EnumFacing to) {
        final Structures structures = ALL.get(world);
        if (structures != null) {
            for (final BlockPos pos : blocks) {
                structures.passing.put(pos.toLong(), world.getTotalWorldTime() + 3);
                structures.passing.put(pos.offset(to).toLong(), world.getTotalWorldTime() + 3);
            }
        }
    }

    /** A block changed: structures next to it may have lost their hold. */
    static void wake(final WorldServer world, final BlockPos pos) {
        for (final FallingStructure structure : in(world)) {
            final double reach = structure.reach() + 2;
            if (structure.body.asleep() && structure.getDistanceSq(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5) < reach * reach) {
                structure.body.wake();
            }
        }
    }

    @SubscribeEvent(priority = EventPriority.LOW)
    public void onUnload(final WorldEvent.Unload event) {
        ALL.remove(event.getWorld());
        Linking.forget(event.getWorld());
    }

    /** Takes the blocks out of the world and lets them fall together. */
    static FallingStructure start(final WorldServer world, final List<BlockPos> blocks) {
        final int[] cells = new int[3 * blocks.size()];
        final IBlockState[] states = new IBlockState[blocks.size()];
        final NBTTagCompound[] contents = new NBTTagCompound[states.length];
        for (int i = 0; i < states.length; i++) {
            final BlockPos pos = blocks.get(i);
            cells[3 * i] = pos.getX();
            cells[3 * i + 1] = pos.getY();
            cells[3 * i + 2] = pos.getZ();
            states[i] = world.getBlockState(pos);
            final TileEntity entity = states[i].getBlock().hasTileEntity(states[i]) ? world.getTileEntity(pos) : null;
            contents[i] = entity == null ? null : entity.writeToNBT(new NBTTagCompound());
        }
        final FallingStructure structure = FallingStructure.create(world, cells, states, contents);
        Within.takeTicks(world, structure);
        structure.torn = true;
        final boolean before = taking;
        taking = true;
        try {
            for (final BlockPos pos : blocks) {
                world.removeTileEntity(pos); // first, so that chests do not spill what goes along
                world.setBlockState(pos, Blocks.AIR.getDefaultState(), 2 | 16);
            }
        } finally {
            taking = before;
        }
        world.spawnEntity(structure);
        return structure;
    }

    static void tick(final WorldServer world) {
        final Structures structures = ALL.get(world);
        if (structures == null || structures.list.isEmpty()) {
            return;
        }
        final long start = System.nanoTime();
        structures.shapes.clear();
        structures.passing.values().removeIf(until -> until < world.getTotalWorldTime());
        structures.space.bodies.clear();
        final List<FallingStructure> active = new ArrayList<>();
        for (final FallingStructure structure : structures.list) {
            // Wait at the edge of the loaded world instead of falling into nothing.
            final AxisAlignedBB box = structure.getEntityBoundingBox().grow(4);
            if (loaded(world, box)) {
                structures.space.bodies.add(structure.body);
                active.add(structure);
            }
        }
        structures.space.ram = Config.chainCollapse ? RAM * Config.strength : 0;
        structures.space.step(TICK, structures.usual > busy ? Space.FEW : PARTS);
        active.forEach(FallingStructure::follow);
        int count = 0;
        for (final int[] cube : new ArrayList<>(structures.space.broken)) {
            final BlockPos pos = new BlockPos(cube[0], cube[1], cube[2]);
            final IBlockState state = world.getBlockState(pos);
            if (!Kind.of(state).air && Materials.standing(world, pos, state).breaks() > 0) {
                state.getBlock().dropBlockAsItem(world, pos, state, 0);
                world.setBlockToAir(pos);
                FallingStructure.crumble(world, state, new Vec3d(pos).add(0.5, 0.5, 0.5), count++ < FallingStructure.LOUD);
            }
        }
        int room = room(world);
        for (final FallingStructure structure : active) {
            final Fracture fracture = !Config.fractures || structure.body.asleep() ? null : Fracture.of(structure.body, GRAVITY * TICK * Config.strength, Math.min(CRACKS, room / 2),
                    (structure.ticksExisted + structure.getEntityId()) % PATIENCE == 0);
            structure.body.forget();
            if (fracture != null || !structure.body.broken.isEmpty()) {
                room -= fracture == null ? 0 : fracture.changes.size();
                structure.wreck(fracture);
            }
        }
        active.forEach(Within::tick);
        if (!structures.space.blows.isEmpty()) {
            CollapseManager.INSTANCE.struck(world, structures.space.blows);
        }
        structures.list.forEach(FallingStructure::tell);
        lastMillis = (System.nanoTime() - start) / 1e6;
        structures.usual += 0.1 * (Math.min(lastMillis, 100) - structures.usual);
    }

    private static boolean loaded(final WorldServer world, final AxisAlignedBB box) {
        for (int x = (int) Math.floor(box.minX) >> 4; x <= (int) Math.floor(box.maxX) >> 4; x++) {
            for (int z = (int) Math.floor(box.minZ) >> 4; z <= (int) Math.floor(box.maxZ) >> 4; z++) {
                if (!world.getChunkProvider().chunkExists(x, z)) {
                    return false;
                }
            }
        }
        return true;
    }
}
