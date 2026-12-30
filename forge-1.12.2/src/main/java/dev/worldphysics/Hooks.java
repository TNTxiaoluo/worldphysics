package dev.worldphysics;

import com.google.common.base.Predicate;
import net.minecraft.inventory.IInventory;
import net.minecraft.block.Block;
import net.minecraft.block.state.IBlockState;
import net.minecraft.entity.Entity;
import net.minecraft.entity.MoverType;
import net.minecraft.entity.item.EntityItem;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.projectile.EntityArrow;
import net.minecraft.item.ItemStack;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.tileentity.TileEntitySign;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.EnumParticleTypes;
import net.minecraft.util.SoundCategory;
import net.minecraft.util.SoundEvent;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.RayTraceResult;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;
import net.minecraft.world.biome.Biome;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

/** Called from the changed methods of the game, see core.Transformer. */
@SuppressWarnings("unused")
public final class Hooks {
    private Hooks() {
    }

    // ---- The world stands for a structure

    public static boolean within(final World world) {
        return Within.of(world) != null;
    }

    public static IBlockState getBlockState(final World world, final BlockPos pos) {
        return Within.of(world).state(pos);
    }

    public static TileEntity getTileEntity(final World world, final BlockPos pos) {
        return Within.of(world).entity(pos);
    }

    public static boolean setBlockState(final World world, final BlockPos pos, final IBlockState state, final int flags) {
        return Within.of(world).change(pos, state, flags);
    }

    public static void setTileEntity(final World world, final BlockPos pos, final TileEntity entity) {
        Within.of(world).entity(pos, entity);
    }

    public static void removeTileEntity(final World world, final BlockPos pos) {
        Within.of(world).entity(pos, null);
    }

    public static boolean isRainingAt(final World world, final BlockPos pos) {
        return Within.of(world).raining(pos);
    }

    public static void notifyBlockUpdate(final World world, final BlockPos pos, final IBlockState old, final IBlockState now, final int flags) {
    }

    public static void markChunkDirty(final World world, final BlockPos pos, final TileEntity entity) {
    }

    public static boolean isBlockLoaded(final World world, final BlockPos pos) {
        return true;
    }

    public static boolean isBlockLoaded(final World world, final BlockPos pos, final boolean empty) {
        return true;
    }

    public static boolean isAreaLoaded(final World world, final int x1, final int y1, final int z1, final int x2, final int y2, final int z2, final boolean empty) {
        return true;
    }

    /** Whoever clicked hears it too, since the client does not know beforehand. */
    public static void playSound(final World world, final EntityPlayer except, final double x, final double y, final double z, final SoundEvent sound, final SoundCategory category, final float volume, final float pitch) {
        final Within within = Within.of(world);
        final Vec3d at = within.toWorld(new Vec3d(x, y, z));
        within.outside(() -> {
            world.playSound(null, at.x, at.y, at.z, sound, category, volume, pitch);
            return null;
        });
    }

    public static void playSound(final World world, final double x, final double y, final double z, final SoundEvent sound, final SoundCategory category, final float volume, final float pitch, final boolean delay) {
        final Within within = Within.of(world);
        final Vec3d at = within.toWorld(new Vec3d(x, y, z));
        within.outside(() -> {
            world.playSound(at.x, at.y, at.z, sound, category, volume, pitch, delay);
            return null;
        });
    }

    public static void playEvent(final World world, final EntityPlayer except, final int type, final BlockPos pos, final int data) {
        final Within within = Within.of(world);
        final BlockPos at = within.toWorld(pos);
        within.outside(() -> {
            world.playEvent(null, type, at, data);
            return null;
        });
        if (type == 2005 && !world.isRemote) {
            within.sparkle(pos); // the client looks for the plant in the world
        }
    }

    public static boolean spawnEntity(final World world, final Entity entity) {
        Within.of(world).add(entity);
        return true;
    }

    /** Who is at that place in the world has nothing to do with the structure, except for items that lie there. */
    public static List<Entity> getEntities(final World world, final Entity except, final AxisAlignedBB box, final Predicate<? super Entity> filter) {
        final List<Entity> found = new ArrayList<>();
        for (final EntityItem item : Within.of(world).items(box)) {
            if (item != except && (filter == null || filter.apply(item))) {
                found.add(item);
            }
        }
        return found;
    }

    @SuppressWarnings("unchecked")
    public static <T extends Entity> List<T> getEntities(final World world, final Class<? extends T> kind, final AxisAlignedBB box, final Predicate<? super T> filter) {
        final List<T> found = new ArrayList<>();
        if (kind.isAssignableFrom(EntityItem.class)) {
            for (final EntityItem item : Within.of(world).items(box)) {
                if (filter == null || filter.apply((T) item)) {
                    found.add((T) item);
                }
            }
        }
        return found;
    }

    /** Whether somebody stands there is checked when the block is set. */
    public static boolean checkNoEntityCollision(final World world, final AxisAlignedBB box, final Entity except) {
        return true;
    }

    public static int getLight(final World world, final BlockPos pos) {
        final Within within = Within.of(world);
        final BlockPos at = within.toWorld(pos);
        return within.outside(() -> world.getLight(at));
    }

    public static int getLight(final World world, final BlockPos pos, final boolean neighbors) {
        final Within within = Within.of(world);
        final BlockPos at = within.toWorld(pos);
        return within.outside(() -> world.getLight(at, neighbors));
    }

    public static boolean canSeeSky(final World world, final BlockPos pos) {
        final Within within = Within.of(world);
        final BlockPos at = within.toWorld(pos);
        return within.outside(() -> world.canSeeSky(at));
    }

    public static boolean isSideSolid(final World world, final BlockPos pos, final EnumFacing side, final boolean unknown) {
        return Within.of(world).state(pos).isSideSolid(world, pos, side);
    }

    public static boolean isBlockNormalCube(final World world, final BlockPos pos, final boolean unknown) {
        final IBlockState state = Within.of(world).state(pos);
        return state.getBlock().isNormalCube(state, world, pos);
    }

    public static Biome getBiome(final World world, final BlockPos pos) {
        final Within within = Within.of(world);
        final BlockPos at = within.toWorld(pos);
        return within.outside(() -> world.getBiome(at));
    }

    public static void spawnParticle(final World world, final int type, final boolean far, final double x, final double y, final double z, final double dx, final double dy, final double dz, final int[] data) {
        final Within within = Within.of(world);
        final Vec3d at = within.toWorld(new Vec3d(x, y, z));
        // For some kinds these are colours and not a speed.
        final boolean colour = type == EnumParticleTypes.REDSTONE.getParticleID() || type == EnumParticleTypes.NOTE.getParticleID();
        final Vec3d way = colour ? new Vec3d(dx, dy, dz) : within.turn(new Vec3d(dx, dy, dz));
        within.outside(() -> {
            world.spawnParticle(EnumParticleTypes.getParticleFromId(type), at.x, at.y, at.z, way.x, way.y, way.z, data);
            return null;
        });
    }

    public static void updateBlockTick(final World world, final BlockPos pos, final Block block, final int delay, final int priority) {
        Within.of(world).schedule(pos, block, delay, priority);
    }

    public static boolean isUpdateScheduled(final World world, final BlockPos pos, final Block block) {
        return Within.of(world).scheduled(pos, block);
    }

    public static void addBlockEvent(final World world, final BlockPos pos, final Block block, final int id, final int data) {
        Within.of(world).event(pos, block, id, data);
    }

    // ---- Changed results

    public static int getRedstonePower(final int usual, final World world, final BlockPos pos, final EnumFacing side) {
        return Linking.signal(world, usual, pos, side, false);
    }

    public static int getStrongPower(final int usual, final World world, final BlockPos pos, final EnumFacing side) {
        return Linking.signal(world, usual, pos, side, true);
    }

    public static IInventory getInventoryAtPosition(final IInventory usual, final World world, final double x, final double y, final double z) {
        return usual != null || world == null || world.isRemote ? usual : Opening.at(world, new Vec3d(x, y, z));
    }

    public static int pack(final int usual, final ItemStack stack) {
        return Quarters.pack(usual, stack);
    }

    public static ItemStack unpack(final ItemStack usual, final int number) {
        return Quarters.unpack(usual, number);
    }

    // ---- What the world does by itself

    public static void updateTick(final Block block, final World world, final BlockPos pos, final IBlockState state, final Random random) {
        if (!Kind.of(state).liquid) {
            block.updateTick(world, pos, state, random);
            return;
        }
        NaturalChanges.begin();
        try {
            block.updateTick(world, pos, state, random);
        } finally {
            NaturalChanges.end();
        }
    }

    public static void randomTick(final Block block, final World world, final BlockPos pos, final IBlockState state, final Random random) {
        NaturalChanges.begin();
        try {
            block.randomTick(world, pos, state, random);
        } finally {
            NaturalChanges.end();
        }
    }

    public static void beginNatural() {
        NaturalChanges.begin();
    }

    public static void endNatural() {
        NaturalChanges.end();
    }

    public static void breakBlock(final Block block, final World world, final BlockPos pos, final IBlockState state) {
        if (!Structures.taking) {
            block.breakBlock(world, pos, state);
        }
    }

    // ---- Players break blocks

    public static boolean removedByPlayer(final Block block, final IBlockState state, final World world, final BlockPos pos, final EntityPlayer player, final boolean harvest) {
        if (Chopping.chops(state, player, pos)) {
            Chopping.chop(world, pos, state, player, harvest);
            return false; // the usual drops are not for this
        }
        return block.removedByPlayer(state, world, pos, player, harvest);
    }

    public static void onBlockDestroyed(final ItemStack stack, final World world, final IBlockState state, final BlockPos pos, final EntityPlayer player) {
        if (Chopping.wearsTool(state, player, pos)) {
            stack.onBlockDestroyed(world, state, pos, player);
        }
    }

    /** No pause between the quarters of one block. */
    public static int hitDelay(final int usual) {
        if (Chopping.goOn) {
            Chopping.goOn = false;
            return 0;
        }
        return usual;
    }

    public static boolean noSign(final EntityPlayer player, final TileEntitySign sign) {
        return Within.of(player.world) != null;
    }

    // ---- Moving and hitting

    public static void carry(final Entity entity, final MoverType type, final double x, final double y, final double z) {
        Standing.begin(entity, type, x, y, z);
    }

    public static void collide(final Entity entity, final double wantedX, final double wantedY, final double wantedZ, final double x, final double y, final double z) {
        Standing.end(entity, new Vec3d(wantedX, wantedY, wantedZ), x, y, z);
    }

    public static double wayX() {
        return Standing.move().x;
    }

    public static double wayY() {
        return Standing.move().y;
    }

    public static double wayZ() {
        return Standing.move().z;
    }

    /** Whoever sneaks does not fall off a structure either. */
    public static List<AxisAlignedBB> edge(final World world, final Entity entity, final AxisAlignedBB box) {
        final List<AxisAlignedBB> found = world.getCollisionBoxes(entity, box);
        return found.isEmpty() && Standing.touches(world, box) ? Collections.singletonList(box) : found;
    }

    /** Standing on a structure is not flying. */
    public static boolean checkBlockCollision(final World world, final AxisAlignedBB box) {
        return world.checkBlockCollision(box) || Standing.touches(world, box);
    }

    public static RayTraceResult rayTrace(final World world, final Vec3d from, final Vec3d to, final boolean liquid, final boolean solid, final boolean last) {
        return Shooting.clip(world, from, to, world.rayTraceBlocks(from, to, liquid, solid, last));
    }

    public static RayTraceResult rayTrace(final World world, final Vec3d from, final Vec3d to) {
        return Shooting.clip(world, from, to, world.rayTraceBlocks(from, to));
    }

    public static boolean arrowTick(final EntityArrow arrow) {
        return Shooting.follow(arrow);
    }

    public static boolean arrowHit(final EntityArrow arrow, final RayTraceResult hit) {
        Shooting.stick(arrow, hit);
        return false;
    }

    public static void impact(final Entity thrown, final RayTraceResult hit) {
        Shooting.hit(thrown, hit);
    }
}
