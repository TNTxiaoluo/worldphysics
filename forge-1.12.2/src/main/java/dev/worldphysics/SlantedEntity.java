package dev.worldphysics;

import net.minecraft.block.state.IBlockState;
import net.minecraft.init.Blocks;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTUtil;
import net.minecraft.network.NetworkManager;
import net.minecraft.network.play.server.SPacketUpdateTileEntity;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;

/** Remembers which block was cut and how many quarters it already gave. */
public final class SlantedEntity extends TileEntity {
    private IBlockState source = Blocks.STONE.getDefaultState();
    private int given;

    IBlockState source() {
        return this.source;
    }

    int given() {
        return this.given;
    }

    void set(final IBlockState newSource, final int newGiven) {
        this.source = newSource;
        this.given = newGiven;
        this.markDirty();
        this.refresh();
    }

    private void refresh() {
        if (this.world != null) {
            final IBlockState state = this.world.getBlockState(this.pos);
            this.world.notifyBlockUpdate(this.pos, state, state, 2);
        }
    }

    static NBTTagCompound tag(final IBlockState source, final int given) {
        final NBTTagCompound tag = new NBTTagCompound();
        tag.setString("id", WorldPhysics.MOD_ID + ":slanted_block");
        tag.setTag("source", NBTUtil.writeBlockState(new NBTTagCompound(), source));
        tag.setInteger("given", given);
        return tag;
    }

    @Override
    public boolean shouldRefresh(final World where, final BlockPos at, final IBlockState old, final IBlockState now) {
        return !(now.getBlock() instanceof SlantedBlock);
    }

    @Override
    public NBTTagCompound writeToNBT(final NBTTagCompound tag) {
        super.writeToNBT(tag);
        tag.setTag("source", NBTUtil.writeBlockState(new NBTTagCompound(), this.source));
        tag.setInteger("given", this.given);
        return tag;
    }

    @Override
    public void readFromNBT(final NBTTagCompound tag) {
        super.readFromNBT(tag);
        this.source = NBTUtil.readBlockState(tag.getCompoundTag("source"));
        this.given = tag.getInteger("given");
    }

    @Override
    public NBTTagCompound getUpdateTag() {
        return this.writeToNBT(new NBTTagCompound());
    }

    @Override
    public SPacketUpdateTileEntity getUpdatePacket() {
        return new SPacketUpdateTileEntity(this.pos, 0, this.getUpdateTag());
    }

    @Override
    public void onDataPacket(final NetworkManager net, final SPacketUpdateTileEntity packet) {
        this.readFromNBT(packet.getNbtCompound());
        this.refresh();
    }
}
