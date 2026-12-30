package dev.worldphysics;

import dev.worldphysics.joml.Vector3d;
import net.minecraft.block.Block;
import net.minecraft.block.properties.IProperty;
import net.minecraft.block.state.IBlockState;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.init.Blocks;
import net.minecraft.item.ItemStack;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;
import net.minecraft.world.WorldServer;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

/** Slanted chopping: every hit takes a quarter off a block, from the side the player hits. Sneaking breaks it whole. */
public final class Chopping {
    /** One block needs four hits, so each hit is four times as fast: the total stays what it was. */
    private static final int QUARTERS = 4;
    /** The side each player hit last. Client and server players are different objects, possibly on different threads. */
    private static final Map<EntityPlayer, EnumFacing> LAST_FACE = Collections.synchronizedMap(new WeakHashMap<>());
    /** Client: the block that was just hit still has something left. */
    static volatile boolean goOn;

    Chopping() {
    }

    @SubscribeEvent
    public void rememberFace(final PlayerInteractEvent.LeftClickBlock event) {
        if (event.getFace() != null) {
            LAST_FACE.put(event.getEntityPlayer(), event.getFace());
        }
    }

    @SubscribeEvent
    public void adjustSpeed(final PlayerEvent.BreakSpeed event) {
        if (chops(event.getState(), event.getEntityPlayer(), event.getPos())) {
            event.setNewSpeed(event.getNewSpeed() * QUARTERS);
        }
    }

    /** Whether breaking this block only takes a slanted quarter off it. */
    static boolean chops(final IBlockState state, final EntityPlayer player, final BlockPos pos) {
        if (player.isSneaking()) {
            return false;
        }
        if (state.getBlock() instanceof SlantedBlock) {
            return true;
        }
        return (Kind.of(state).log ? Config.slantedChopping : Config.slantedBlocks) && SlantedBlock.canBe(state, player.world, pos);
    }

    /** The first hit on a block wears the tool as usual, the other three are free. */
    static boolean wearsTool(final IBlockState state, final EntityPlayer player, final BlockPos pos) {
        return !(state.getBlock() instanceof SlantedBlock) || !chops(state, player, pos);
    }

    static EnumFacing.Axis axis(final IBlockState state) {
        if (state.getBlock() instanceof SlantedBlock) {
            return ((SlantedBlock) state.getBlock()).axis;
        }
        for (final Map.Entry<IProperty<?>, Comparable<?>> property : state.getProperties().entrySet()) {
            if (property.getKey().getName().equals("axis")) {
                final EnumFacing.Axis axis = EnumFacing.Axis.byName(property.getValue().toString());
                return axis == null ? EnumFacing.Axis.Y : axis;
            }
        }
        return EnumFacing.Axis.Y;
    }

    /**
     * Runs on both sides, so the client shows the cut without waiting for the server.
     *
     * @param harvest whether the tool is good enough to get anything
     */
    static void chop(final World world, final BlockPos pos, final IBlockState state, final EntityPlayer player, final boolean harvest) {
        final IBlockState source = state.getBlock() instanceof SlantedBlock ? SlantedBlock.source(world, pos, state) : state;
        final EnumFacing from = front(axis(state), LAST_FACE.get(player), player.getPositionEyes(1).subtract(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5));
        final int left = left(state);
        final IBlockState next = next(state, from);
        if (next == null && world instanceof WorldServer) {
            // The rest of the notch is gone: let whatever stood on it go down on the side of the last hit.
            CollapseManager.INSTANCE.pushNext((WorldServer) world, pos, new Vector3d(from.getXOffset(), from.getYOffset(), from.getZOffset()));
        }

        final boolean drops = !world.isRemote && !player.capabilities.isCreativeMode;
        final TileEntity old = world.getTileEntity(pos);
        final Taken taken = drops && harvest ? new Taken(world, pos, source, player, left, next == null, old instanceof SlantedEntity ? ((SlantedEntity) old).given() : 0) : null;
        world.setBlockState(pos, next == null ? Blocks.AIR.getDefaultState() : next, 11);
        if (next != null) {
            final TileEntity entity = world.getTileEntity(pos);
            if (entity instanceof SlantedEntity) {
                ((SlantedEntity) entity).set(source, taken != null ? taken.given : old instanceof SlantedEntity ? ((SlantedEntity) old).given() : 0);
            }
        }
        if (taken != null) {
            taken.drop(world, pos);
        }
        if (drops) {
            player.addExhaustion(0.005F / QUARTERS);
        }
        goOn = world.isRemote ? !player.capabilities.isCreativeMode && next != null : goOn;
    }

    /** What one hit yields. */
    static final class Taken {
        final int given;
        private final IBlockState source;
        private final ItemStack piece;
        private final List<ItemStack> all;
        private final int experience;

        /** @param last whether nothing is left after this hit */
        Taken(final World world, final BlockPos pos, final IBlockState source, final EntityPlayer player, final int left, final boolean last, final int before) {
            this.source = source;
            final int fortune = Drops.fortune(player);
            final List<ItemStack> drops = Drops.of(world, pos, source, player, fortune);
            this.piece = left <= 0 ? ItemStack.EMPTY : Kind.of(source).log ? Quarters.of(Drops.whole(source)) : Quarters.ofDrops(drops);
            this.given = before + (this.piece.isEmpty() ? 0 : 1);
            // Ores and the like cannot be split: they give their usual drops once the last bit is gone.
            final boolean whole = last && this.given == 0;
            this.all = whole ? drops : Collections.emptyList();
            this.experience = whole && !Drops.silk(player) ? source.getBlock().getExpDrop(source, world, pos, fortune) : 0;
        }

        void drop(final World world, final BlockPos pos) {
            if (!this.piece.isEmpty()) {
                Block.spawnAsEntity(world, pos, this.piece);
            }
            this.all.forEach(stack -> Block.spawnAsEntity(world, pos, stack));
            if (this.experience > 0) {
                this.source.getBlock().dropXpOnBlockBreak(world, pos, this.experience);
            }
        }
    }

    /** Quarters that are still there. */
    static int left(final IBlockState state) {
        return state.getBlock() instanceof SlantedBlock ? QUARTERS - SlantedBlock.total(state) : QUARTERS;
    }

    /** @return the block after one more hit from that side, or null if nothing is left */
    static IBlockState next(final IBlockState state, final EnumFacing from) {
        return state.getBlock() instanceof SlantedBlock ? SlantedBlock.cut(state, from) : SlantedBlock.state(Kind.of(state).log, axis(state), from, 1);
    }

    /**
     * The bark side that was hit, or, for a hit on the end of the log, the one closest to the player.
     *
     * @param eye from the middle of the block to the eyes of the player
     */
    static EnumFacing front(final EnumFacing.Axis axis, final EnumFacing face, final Vec3d eye) {
        if (face != null && face.getAxis() != axis) {
            return face;
        }
        final Vec3d offset = new Vec3d(axis == EnumFacing.Axis.X ? 0 : eye.x, axis == EnumFacing.Axis.Y ? 0 : eye.y, axis == EnumFacing.Axis.Z ? 0 : eye.z);
        if (axis != EnumFacing.Axis.Y && offset.lengthSquared() <= 1.0E-6) {
            return EnumFacing.UP;
        }
        final EnumFacing nearest = EnumFacing.getFacingFromVector((float) offset.x, (float) offset.y, (float) offset.z);
        return nearest.getAxis() == axis ? EnumFacing.NORTH : nearest;
    }
}
