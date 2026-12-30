package dev.worldphysics;

import net.minecraft.block.Block;
import net.minecraft.block.BlockFalling;
import net.minecraft.block.SoundType;
import net.minecraft.block.material.EnumPushReaction;
import net.minecraft.block.material.Material;
import net.minecraft.block.properties.IProperty;
import net.minecraft.block.properties.PropertyInteger;
import net.minecraft.block.state.BlockFaceShape;
import net.minecraft.block.state.BlockStateContainer;
import net.minecraft.block.state.IBlockState;
import net.minecraft.client.particle.ParticleManager;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.init.Blocks;
import net.minecraft.item.ItemStack;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.BlockRenderLayer;
import net.minecraft.util.EnumBlockRenderType;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.EnumParticleTypes;
import net.minecraft.util.Mirror;
import net.minecraft.util.NonNullList;
import net.minecraft.util.Rotation;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.RayTraceResult;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.ChunkCache;
import net.minecraft.world.Explosion;
import net.minecraft.world.IBlockAccess;
import net.minecraft.world.World;
import net.minecraft.world.chunk.Chunk;
import net.minecraftforge.common.property.ExtendedBlockState;
import net.minecraftforge.common.property.IExtendedBlockState;
import net.minecraftforge.common.property.IUnlistedProperty;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * A block with slanted quarters cut away, from one side or from several. What it was is stored in its tile entity.
 * <p>
 * {@code front} is the side of the first cut and {@code axis} runs along the trunk. What is left always sits at the lower
 * end of the trunk, so the slopes face outwards and {@link #up}. A state has room for 16 values only, so there is one block
 * for each axis and front, and one set for logs and one for everything else.
 */
public final class SlantedBlock extends Block {
    public static final PropertyInteger CUTS = PropertyInteger.create("cuts", 1, 16);
    /** What the block was, for drawing. */
    public static final IUnlistedProperty<IBlockState> SOURCE = new IUnlistedProperty<IBlockState>() {
        @Override
        public String getName() {
            return "source";
        }

        @Override
        public boolean isValid(final IBlockState value) {
            return true;
        }

        @Override
        public Class<IBlockState> getType() {
            return IBlockState.class;
        }

        @Override
        public String valueToString(final IBlockState value) {
            return value.toString();
        }
    };
    /** Quarters taken from the front and the three sides following clockwise, for each value of {@link #CUTS}. */
    private static final List<String> LEVELS = Arrays.asList("1000", "2000", "3000", "1100", "1010", "1001", "2100", "2010", "2001",
            "1200", "1020", "1002", "1110", "1011", "1101", "1111");
    private static final int STEPS = 8;
    static final List<SlantedBlock> ALL = new ArrayList<>();

    static {
        for (final boolean log : new boolean[]{true, false}) {
            for (final EnumFacing.Axis axis : EnumFacing.Axis.values()) {
                for (final EnumFacing front : EnumFacing.values()) {
                    if (front.getAxis() != axis) {
                        ALL.add(new SlantedBlock(log, axis, front));
                    }
                }
            }
        }
    }

    final boolean log;
    final EnumFacing.Axis axis;
    final EnumFacing front;
    @SuppressWarnings("unchecked")
    private final List<AxisAlignedBB>[] shapes = new List[LEVELS.size()];

    private SlantedBlock(final boolean log, final EnumFacing.Axis axis, final EnumFacing front) {
        super(log ? Material.WOOD : Material.ROCK);
        this.log = log;
        this.axis = axis;
        this.front = front;
        this.setHardness(2);
        this.setResistance(10);
        this.setSoundType(log ? SoundType.WOOD : SoundType.STONE);
        this.setLightOpacity(0);
        this.useNeighborBrightness = true;
        this.setTranslationKey(WorldPhysics.MOD_ID + ".slanted_block");
        this.setRegistryName(WorldPhysics.MOD_ID, (log ? "notched_log_" : "slanted_block_") + axis.getName() + "_" + front.getName());
        this.setDefaultState(this.blockState.getBaseState().withProperty(CUTS, 1));
        for (int i = 0; i < this.shapes.length; i++) {
            this.shapes[i] = createShape(this.getDefaultState().withProperty(CUTS, i + 1));
        }
    }

    static IBlockState state(final boolean log, final EnumFacing.Axis axis, final EnumFacing front, final int cuts) {
        for (final SlantedBlock block : ALL) {
            if (block.log == log && block.axis == axis && block.front == front) {
                return block.getDefaultState().withProperty(CUTS, cuts);
            }
        }
        throw new IllegalArgumentException(axis + " " + front);
    }

    @Override
    protected BlockStateContainer createBlockState() {
        return new ExtendedBlockState(this, new IProperty[]{CUTS}, new IUnlistedProperty[]{SOURCE});
    }

    @Override
    public IBlockState getStateFromMeta(final int meta) {
        return this.getDefaultState().withProperty(CUTS, (meta & 15) + 1);
    }

    @Override
    public int getMetaFromState(final IBlockState state) {
        return state.getValue(CUTS) - 1;
    }

    // ---- What it was

    /** Full, solid, breakable blocks without contents. Falling and glowing blocks would lose what makes them special. */
    static boolean canBe(final IBlockState state, final World world, final BlockPos pos) {
        final Kind kind = Kind.of(state);
        return !kind.whole && !kind.air && !kind.liquid && !kind.falling && kind.hardness > 0 && !(state.getBlock() instanceof SlantedBlock) && !state.getBlock().hasTileEntity(state)
                && state.getRenderType() == EnumBlockRenderType.MODEL && state.getLightValue() == 0 && !(state.getBlock() instanceof BlockFalling) && Shapes.isFull(world, pos, state);
    }

    /** @return the original block if this is a cut one, or else null */
    static IBlockState source(final IBlockAccess world, final BlockPos pos, final IBlockState state) {
        if (!(state.getBlock() instanceof SlantedBlock)) {
            return null;
        }
        final TileEntity entity = world == null ? null : world instanceof ChunkCache ? ((ChunkCache) world).getTileEntity(pos, Chunk.EnumCreateEntityType.CHECK) : world.getTileEntity(pos);
        return entity instanceof SlantedEntity ? ((SlantedEntity) entity).source() : ((SlantedBlock) state.getBlock()).log ? Blocks.LOG.getDefaultState() : Blocks.STONE.getDefaultState();
    }

    @Override
    public boolean hasTileEntity(final IBlockState state) {
        return true;
    }

    @Override
    public TileEntity createTileEntity(final World world, final IBlockState state) {
        return new SlantedEntity();
    }

    @Override
    public IBlockState getExtendedState(final IBlockState state, final IBlockAccess world, final BlockPos pos) {
        return state instanceof IExtendedBlockState ? ((IExtendedBlockState) state).withProperty(SOURCE, source(world, pos, state)) : state;
    }

    // ---- How it is cut

    /** Half through from a single side: nothing holds the next block along the trunk any more. */
    static boolean severed(final IBlockState state) {
        return state.getBlock() instanceof SlantedBlock && (state.getValue(CUTS) == 2 || state.getValue(CUTS) == 3);
    }

    /** Quarters taken from one of the four {@link #side}s. */
    static int level(final IBlockState state, final int side) {
        return LEVELS.get(state.getValue(CUTS) - 1).charAt(side) - '0';
    }

    /** Quarters taken off so far. */
    static int total(final IBlockState state) {
        int total = 0;
        for (int i = 0; i < 4; i++) {
            total += level(state, i);
        }
        return total;
    }

    /** What is left at the cut end of an upright trunk: min x, max x, min z, max z. */
    static double[] rest(final IBlockState state) {
        final double[] rest = {0, 1, 0, 1};
        for (int i = 0; i < 4; i++) {
            final EnumFacing side = side(state, i);
            final double depth = Math.min(1, level(state, i) / 2.0);
            final int index = side.getAxis() == EnumFacing.Axis.X ? 0 : 2;
            if (side.getAxisDirection() == EnumFacing.AxisDirection.POSITIVE) {
                rest[index + 1] = 1 - depth;
            } else {
                rest[index] = depth;
            }
        }
        for (int i = 0; i < 4; i += 2) {
            if (rest[i] > rest[i + 1]) {
                // Two slopes meet below the end and leave a ridge.
                final double ridge = rest[i] / (rest[i] + 1 - rest[i + 1]);
                rest[i] = ridge;
                rest[i + 1] = ridge;
            }
        }
        return rest;
    }

    private static EnumFacing facing(final int x, final int y, final int z) {
        for (final EnumFacing way : EnumFacing.values()) {
            if (way.getXOffset() == x && way.getYOffset() == y && way.getZOffset() == z) {
                return way;
            }
        }
        throw new IllegalArgumentException(x + " " + y + " " + z);
    }

    /** The sides in the order used by the levels: the front, then clockwise seen from the cut end. */
    static EnumFacing side(final IBlockState state, final int index) {
        final EnumFacing f = ((SlantedBlock) state.getBlock()).front, u = up(state);
        final EnumFacing second = facing(f.getYOffset() * u.getZOffset() - f.getZOffset() * u.getYOffset(), f.getZOffset() * u.getXOffset() - f.getXOffset() * u.getZOffset(),
                f.getXOffset() * u.getYOffset() - f.getYOffset() * u.getXOffset());
        return index == 0 ? f : index == 1 ? second : index == 2 ? f.getOpposite() : second.getOpposite();
    }

    /** @return the state after one more hit from that side, or null if nothing is left */
    static IBlockState cut(final IBlockState state, final EnumFacing from) {
        final char[] levels = LEVELS.get(state.getValue(CUTS) - 1).toCharArray();
        for (int i = 0; i < 4; i++) {
            if (side(state, i) == from) {
                levels[i]++;
            }
        }
        final int next = LEVELS.indexOf(new String(levels));
        return next < 0 ? null : state.withProperty(CUTS, next + 1);
    }

    /**
     * The opposite of {@link #cut}: puts a quarter back, on the given side if something is missing there.
     *
     * @return null if only one quarter was missing, so the block is whole again
     */
    static IBlockState uncut(final IBlockState state, final EnumFacing wanted) {
        final String levels = LEVELS.get(state.getValue(CUTS) - 1);
        final SlantedBlock block = (SlantedBlock) state.getBlock();
        IBlockState best = null;
        int bestScore = 0;
        for (int i = 0; i < 4; i++) {
            final int level = levels.charAt(i) - '0', score = side(state, i) == wanted ? 9 : level;
            if (level == 0 || score <= bestScore) {
                continue;
            }
            final char[] less = levels.toCharArray();
            less[i]--;
            for (int front = 0; front < 4; front++) {
                // The table starts at the first cut, which may be another side now.
                final String turned = new String(less).substring(front) + new String(less).substring(0, front);
                final int next = LEVELS.indexOf(turned);
                if (next < 0) {
                    continue;
                }
                final IBlockState result = state(block.log, block.axis, side(state, front), next + 1);
                if (up(result) == up(state)) {
                    best = result;
                    bestScore = score;
                    break;
                }
            }
        }
        return best;
    }

    /** The end of the trunk piece that is cut off. */
    static EnumFacing up(final IBlockState state) {
        final SlantedBlock block = (SlantedBlock) state.getBlock();
        if (block.axis == EnumFacing.Axis.Y) {
            return EnumFacing.UP;
        }
        if (block.front == EnumFacing.DOWN) {
            return block.axis == EnumFacing.Axis.Z ? EnumFacing.NORTH : EnumFacing.EAST;
        }
        if (block.front == EnumFacing.UP) {
            return block.axis == EnumFacing.Axis.Z ? EnumFacing.SOUTH : EnumFacing.WEST;
        }
        return block.front.rotateY();
    }

    // ---- Shape

    /** The game only knows boxes, so the slope is approximated by thin steps. */
    private static List<AxisAlignedBB> createShape(final IBlockState state) {
        final EnumFacing front = ((SlantedBlock) state.getBlock()).front, up = up(state);
        final int cuts = state.getValue(CUTS);
        final List<AxisAlignedBB> shape = new ArrayList<>();
        for (int i = 0; i < STEPS; i++) {
            final double middle = (i + 0.5) / STEPS;
            final double[] min = {0, 0, 0}, max = {1, 1, 1};
            boolean empty = false;
            if (cuts <= 3) {
                // A single slope is made of upright slices: a tree tipping over it rolls less than over flat ones.
                limit(min, max, up, 0, cuts == 1 ? Math.min(1, middle * 2) : cuts == 2 ? middle : middle / 2);
                limit(min, max, front.getOpposite(), (double) i / STEPS, (i + 1.0) / STEPS);
            } else {
                limit(min, max, up, (double) i / STEPS, (i + 1.0) / STEPS);
                for (int side = 0; side < 4; side++) {
                    final double depth = new double[]{0, middle / 2, middle, middle * 2}[level(state, side)];
                    empty |= depth >= 1;
                    cutFrom(min, max, side(state, side), depth);
                }
                empty |= Math.min(max[0] - min[0], Math.min(max[1] - min[1], max[2] - min[2])) <= 1.0E-4;
            }
            if (!empty) {
                add(shape, new AxisAlignedBB(min[0], min[1], min[2], max[0], max[1], max[2]));
            }
        }
        return shape;
    }

    /** Joins it with the last one if they make a larger box together. */
    private static void add(final List<AxisAlignedBB> shape, final AxisAlignedBB box) {
        final AxisAlignedBB last = shape.isEmpty() ? box : shape.get(shape.size() - 1);
        final int same = (last.minX == box.minX && last.maxX == box.maxX ? 1 : 0) + (last.minY == box.minY && last.maxY == box.maxY ? 1 : 0) + (last.minZ == box.minZ && last.maxZ == box.maxZ ? 1 : 0);
        if (last != box && same == 2) {
            shape.set(shape.size() - 1, last.union(box));
        } else {
            shape.add(box);
        }
    }

    private static void cutFrom(final double[] min, final double[] max, final EnumFacing side, final double depth) {
        final int axis = side.getAxis().ordinal();
        if (side.getAxisDirection() == EnumFacing.AxisDirection.POSITIVE) {
            max[axis] = Math.min(max[axis], 1 - depth);
        } else {
            min[axis] = Math.max(min[axis], depth);
        }
    }

    private static void limit(final double[] min, final double[] max, final EnumFacing toward, final double from, final double to) {
        final int axis = toward.getAxis().ordinal();
        final boolean positive = toward.getAxisDirection() == EnumFacing.AxisDirection.POSITIVE;
        min[axis] = positive ? from : 1 - to;
        max[axis] = positive ? to : 1 - from;
    }

    List<AxisAlignedBB> boxes(final IBlockState state) {
        return this.shapes[state.getValue(CUTS) - 1];
    }

    @Override
    public void addCollisionBoxToList(final IBlockState state, final World world, final BlockPos pos, final AxisAlignedBB around, final List<AxisAlignedBB> found, final Entity entity, final boolean actual) {
        for (final AxisAlignedBB box : this.boxes(state)) {
            addCollisionBoxToList(pos, around, found, box);
        }
    }

    @Override
    public AxisAlignedBB getBoundingBox(final IBlockState state, final IBlockAccess world, final BlockPos pos) {
        AxisAlignedBB all = null;
        for (final AxisAlignedBB box : this.boxes(state)) {
            all = all == null ? box : all.union(box);
        }
        return all;
    }

    @Override
    public RayTraceResult collisionRayTrace(final IBlockState state, final World world, final BlockPos pos, final Vec3d from, final Vec3d to) {
        RayTraceResult first = null;
        for (final AxisAlignedBB box : this.boxes(state)) {
            final RayTraceResult hit = this.rayTrace(pos, from, to, box);
            if (hit != null && (first == null || hit.hitVec.squareDistanceTo(from) < first.hitVec.squareDistanceTo(from))) {
                first = hit;
            }
        }
        return first;
    }

    @Override
    public boolean isOpaqueCube(final IBlockState state) {
        return false;
    }

    @Override
    public boolean isFullCube(final IBlockState state) {
        return false;
    }

    @Override
    public BlockFaceShape getBlockFaceShape(final IBlockAccess world, final IBlockState state, final BlockPos pos, final EnumFacing face) {
        return BlockFaceShape.UNDEFINED;
    }

    @Override
    public EnumPushReaction getPushReaction(final IBlockState state) {
        return EnumPushReaction.BLOCK;
    }

    @Override
    public IBlockState withRotation(final IBlockState state, final Rotation rotation) {
        final boolean swap = rotation == Rotation.CLOCKWISE_90 || rotation == Rotation.COUNTERCLOCKWISE_90;
        final EnumFacing.Axis turned = !swap || this.axis == EnumFacing.Axis.Y ? this.axis : this.axis == EnumFacing.Axis.X ? EnumFacing.Axis.Z : EnumFacing.Axis.X;
        return state(this.log, turned, rotation.rotate(this.front), state.getValue(CUTS));
    }

    @Override
    public IBlockState withMirror(final IBlockState state, final Mirror mirror) {
        final String levels = LEVELS.get(state.getValue(CUTS) - 1);
        final String swapped = "" + levels.charAt(0) + levels.charAt(3) + levels.charAt(2) + levels.charAt(1);
        return state(this.log, this.axis, mirror.mirror(this.front), LEVELS.indexOf(swapped) + 1);
    }

    // ---- Everything else is like the original

    @Override
    public float getBlockHardness(final IBlockState state, final World world, final BlockPos pos) {
        return world == null ? this.blockHardness : Math.max(0.1F, Kind.of(source(world, pos, state)).hardness);
    }

    @Override
    public float getPlayerRelativeBlockHardness(final IBlockState state, final EntityPlayer player, final World world, final BlockPos pos) {
        return Drops.progress(player, source(world, pos, state), pos);
    }

    @Override
    public boolean canHarvestBlock(final IBlockAccess world, final BlockPos pos, final EntityPlayer player) {
        return Drops.harvests(player, source(world, pos, world.getBlockState(pos)));
    }

    @Override
    public float getExplosionResistance(final World world, final BlockPos pos, final Entity exploder, final Explosion explosion) {
        return source(world, pos, world.getBlockState(pos)).getBlock().getExplosionResistance(exploder);
    }

    @Override
    public SoundType getSoundType(final IBlockState state, final World world, final BlockPos pos, final Entity entity) {
        final IBlockState source = source(world, pos, world.getBlockState(pos));
        return source == null ? super.getSoundType(state, world, pos, entity) : source.getBlock().getSoundType();
    }

    @Override
    public ItemStack getPickBlock(final IBlockState state, final RayTraceResult target, final World world, final BlockPos pos, final EntityPlayer player) {
        return Drops.whole(source(world, pos, state));
    }

    @Override
    public ItemStack getItem(final World world, final BlockPos pos, final IBlockState state) {
        return Drops.whole(source(world, pos, state));
    }

    @Override
    public boolean canSustainLeaves(final IBlockState state, final IBlockAccess world, final BlockPos pos) {
        return this.log;
    }

    @Override
    public boolean isWood(final IBlockAccess world, final BlockPos pos) {
        return this.log;
    }

    @Override
    public int getFlammability(final IBlockAccess world, final BlockPos pos, final EnumFacing face) {
        return this.log ? 5 : 0;
    }

    @Override
    public int getFireSpreadSpeed(final IBlockAccess world, final BlockPos pos, final EnumFacing face) {
        return this.log ? 5 : 0;
    }

    /** Whatever breaks the block, it always yields exactly what is left. */
    @Override
    public void getDrops(final NonNullList<ItemStack> drops, final IBlockAccess world, final BlockPos pos, final IBlockState state, final int fortune) {
        final TileEntity entity = world.getTileEntity(pos);
        if (!(entity instanceof SlantedEntity) || !(entity.getWorld() instanceof World)) {
            return;
        }
        final IBlockState source = ((SlantedEntity) entity).source();
        final List<ItemStack> whole = Drops.of(entity.getWorld(), pos, source, this.harvesters.get(), fortune);
        final ItemStack piece = this.log ? Quarters.of(Drops.whole(source)) : Quarters.ofDrops(whole);
        if (!piece.isEmpty()) {
            piece.setCount(4 - total(state));
            if (!piece.isEmpty()) {
                drops.add(piece);
            }
        } else if (((SlantedEntity) entity).given() == 0) {
            drops.addAll(whole);
        }
    }

    @Override
    public boolean canSilkHarvest(final World world, final BlockPos pos, final IBlockState state, final EntityPlayer player) {
        return false;
    }

    /** The drops depend on the tile entity, so it has to stay until they are known. */
    @Override
    public boolean removedByPlayer(final IBlockState state, final World world, final BlockPos pos, final EntityPlayer player, final boolean harvest) {
        return harvest || super.removedByPlayer(state, world, pos, player, false);
    }

    @Override
    public void harvestBlock(final World world, final EntityPlayer player, final BlockPos pos, final IBlockState state, final TileEntity entity, final ItemStack tool) {
        super.harvestBlock(world, player, pos, state, entity, tool);
        world.setBlockToAir(pos);
    }

    @Override
    public boolean canRenderInLayer(final IBlockState state, final BlockRenderLayer layer) {
        return true; // the model knows where the original belongs
    }

    @Override
    @SideOnly(Side.CLIENT)
    public boolean addDestroyEffects(final World world, final BlockPos pos, final ParticleManager manager) {
        final IBlockState state = world.getBlockState(pos);
        if (!(state.getBlock() instanceof SlantedBlock)) {
            return false;
        }
        manager.addBlockDestroyEffects(pos, source(world, pos, state));
        return true;
    }

    @Override
    @SideOnly(Side.CLIENT)
    public boolean addHitEffects(final IBlockState state, final World world, final RayTraceResult target, final ParticleManager manager) {
        if (target.hitVec != null && target.sideHit != null) {
            final EnumFacing side = target.sideHit;
            manager.spawnEffectParticle(EnumParticleTypes.BLOCK_CRACK.getParticleID(), target.hitVec.x + 0.1 * side.getXOffset(), target.hitVec.y + 0.1 * side.getYOffset(), target.hitVec.z + 0.1 * side.getZOffset(),
                    0, 0, 0, Block.getStateId(source(world, target.getBlockPos(), state)));
        }
        return true;
    }
}
