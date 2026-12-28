package dev.worldphysics;

import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.client.model.data.ModelData;
import net.neoforged.neoforge.client.model.data.ModelProperty;

/** Remembers which block was cut and how many quarters it already gave. */
public final class SlantedBlockEntity extends BlockEntity {
    static final ModelProperty<BlockState> SOURCE = new ModelProperty<>();
    private BlockState source = Blocks.STONE.defaultBlockState();
    private int given;

    SlantedBlockEntity(final BlockPos pos, final BlockState state) {
        super(SlantedBlocks.ENTITY.get(), pos, state);
    }

    BlockState source() {
        return this.source;
    }

    int given() {
        return this.given;
    }

    void set(final BlockState newSource, final int newGiven) {
        this.source = newSource;
        this.given = newGiven;
        this.setChanged();
        this.refresh();
    }

    private void refresh() {
        if (this.level != null) {
            if (this.level.isClientSide) {
                this.requestModelDataUpdate();
            }
            this.level.sendBlockUpdated(this.worldPosition, this.getBlockState(), this.getBlockState(), Block.UPDATE_CLIENTS);
        }
    }

    @Override
    public ModelData getModelData() {
        return ModelData.of(SOURCE, this.source);
    }

    @Override
    protected void saveAdditional(final CompoundTag tag, final HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.put("source", NbtUtils.writeBlockState(this.source));
        tag.putInt("given", this.given);
    }

    @Override
    protected void loadAdditional(final CompoundTag tag, final HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        this.source = NbtUtils.readBlockState(registries.lookupOrThrow(Registries.BLOCK), tag.getCompound("source"));
        this.given = tag.getInt("given");
        if (this.level != null && this.level.isClientSide) {
            this.refresh();
        }
    }

    @Override
    public CompoundTag getUpdateTag(final HolderLookup.Provider registries) {
        return this.saveCustomOnly(registries);
    }

    @Override
    public ClientboundBlockEntityDataPacket getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }
}
