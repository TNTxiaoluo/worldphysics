package dev.worldphysics;

import net.minecraft.block.Block;
import net.minecraft.block.BlockBed;
import net.minecraft.block.BlockDoor;
import net.minecraft.block.BlockDoublePlant;
import net.minecraft.block.state.IBlockState;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.init.Blocks;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.WorldServer;

import java.util.Map;
import java.util.WeakHashMap;

/** Mining and chopping blocks that belong to a structure. */
public final class Hitting {
    /** The server knows positions a little later than the client. */
    private static final double TOLERANCE = 2;
    private static final Map<EntityPlayer, Work> WORK = new WeakHashMap<>();

    private static final class Work {
        private final int structure;
        private final BlockPos block;
        private final long since;

        private Work(final int structure, final BlockPos block, final long since) {
            this.structure = structure;
            this.block = block;
            this.since = since;
        }
    }

    private Hitting() {
    }

    /** Share of the block a player gets through per tick. */
    static float progress(final FallingStructure structure, final int cell, final EntityPlayer player) {
        return Drops.progress(player, structure.source(cell), new BlockPos(structure.middle(cell)));
    }

    /** @param block where the block is in the coordinates of the structure */
    static void receive(final EntityPlayerMP player, final FallingStructure structure, final BlockPos block, final EnumFacing face, final boolean done) {
        final int cell = structure.cell(block);
        if (cell < 0 || !player.isEntityAlive() || player.isSpectator() || !player.capabilities.allowEdit) {
            return;
        }
        final WorldServer world = player.getServerWorld();
        final Vec3d middle = structure.middle(cell);
        final double reach = player.getEntityAttribute(EntityPlayer.REACH_DISTANCE).getAttributeValue() + 1 + TOLERANCE;
        if (middle.squareDistanceTo(player.getPositionEyes(1)) > reach * reach || !world.isBlockModifiable(player, new BlockPos(middle))
                || player.capabilities.isCreativeMode && !player.getHeldItemMainhand().isEmpty()
                && !player.getHeldItemMainhand().getItem().canDestroyBlockInCreative(world, new BlockPos(middle), player.getHeldItemMainhand(), player)) {
            return;
        }
        final long now = world.getTotalWorldTime();
        if (!done) {
            WORK.put(player, new Work(structure.getEntityId(), block, now));
            return;
        }
        final float progress = progress(structure, cell, player);
        if (!player.capabilities.isCreativeMode && progress < 1) {
            // The same check the game makes for ordinary blocks.
            final Work work = WORK.remove(player);
            if (work == null || work.structure != structure.getEntityId() || !work.block.equals(block) || progress * (now - work.since + 1) < 0.7F) {
                WorldPhysics.LOGGER.debug("Refused a hit on {}: progress {}", block, progress);
                return;
            }
        }
        breakBlock(world, player, structure, cell, face);
    }

    /** @param face the side that was hit, in the coordinates of the structure */
    static void breakBlock(final WorldServer world, final EntityPlayerMP player, final FallingStructure structure, final int cell, final EnumFacing face) {
        final IBlockState state = structure.states[cell], source = structure.source(cell);
        final Block kind = state.getBlock();
        final BlockPos at = new BlockPos(structure.middle(cell)), block = structure.block(cell);
        final ItemStack tool = player.getHeldItemMainhand(), toolBefore = tool.copy();
        final boolean pays = !player.capabilities.isCreativeMode, harvest = Drops.harvests(player, source);
        if (Kind.of(state).hardness < 0 && pays) {
            return;
        }
        world.playEvent(2001, at, Block.getStateId(source));

        if (!Chopping.chops(state, player, at)) {
            if (pays && !tool.isEmpty()) {
                tool.onBlockDestroyed(world, state, at, player);
            }
            // Its contents drop, what hung on it falls off, and the other half of a door goes along.
            final int[] experience = new int[1];
            Within.run(structure, within -> {
                if (pays && harvest) {
                    experience[0] = Drops.silk(player) ? 0 : kind.getExpDrop(state, world, block, Drops.fortune(player));
                    kind.harvestBlock(world, player, block, state, world.getTileEntity(block), toolBefore);
                }
                world.setBlockState(block, Blocks.AIR.getDefaultState(), 3);
                if (!pays && (kind instanceof BlockDoor || kind instanceof BlockBed || kind instanceof BlockDoublePlant)) {
                    within.noDrops();
                }
                return true;
            });
            if (experience[0] > 0) {
                kind.dropXpOnBlockBreak(world, at, experience[0]);
            }
            return;
        }

        if (pays && !tool.isEmpty() && Chopping.wearsTool(state, player, at)) {
            tool.onBlockDestroyed(world, state, at, player);
        }
        final Vec3d offset = structure.toLocal(player.getPositionEyes(1)).subtract(block.getX() + 0.5, block.getY() + 0.5, block.getZ() + 0.5);
        final IBlockState next = Chopping.next(state, Chopping.front(Chopping.axis(state), face, offset));
        final int before = structure.contents[cell] == null ? 0 : structure.contents[cell].getInteger("given");
        final Chopping.Taken taken = pays && harvest ? new Chopping.Taken(world, at, source, player, Chopping.left(state), next == null, before) : null;
        final NBTTagCompound content = next == null ? null : SlantedEntity.tag(source, taken == null ? before : taken.given);
        structure.change(cell, next, content);
        if (taken != null) {
            taken.drop(world, at);
        }
        if (pays) {
            player.addExhaustion(0.005F / 4);
        }
    }
}
