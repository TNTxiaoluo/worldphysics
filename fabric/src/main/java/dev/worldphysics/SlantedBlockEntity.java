package dev.worldphysics;

import net.minecraft.core.BlockPos;
//#if >=26.4
import net.minecraft.core.HolderGetter;
//#else
//$$ import net.minecraft.core.HolderLookup;
//#endif
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;

/** Remembers which block was cut and how many quarters it already gave. */
public final class SlantedBlockEntity extends BlockEntity {
    private BlockState source = Blocks.STONE.defaultBlockState();
    private int given;

    SlantedBlockEntity(final BlockPos pos, final BlockState state) {
        super(SlantedBlocks.ENTITY, pos, state);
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
            this.level.sendBlockUpdated(this.worldPosition, this.getBlockState(), this.getBlockState(), Block.UPDATE_CLIENTS);
        }
    }

    /** What the model needs to know, handed over to the threads that build the chunks. */
    @Override
    public Object getRenderData() {
        return this.source;
    }

    @Override
    //#if >=1.21.6
    protected void saveAdditional(final ValueOutput output) {
        super.saveAdditional(output);
    //#else
    //$$ protected void saveAdditional(final CompoundTag tag, final net.minecraft.core.HolderLookup.Provider registries) {
    //$$     super.saveAdditional(tag, registries);
    //$$     final ValueOutput output = new ValueOutput(tag);
    //#endif
        output.store("source", BlockState.CODEC, this.source);
        output.putInt("given", this.given);
    }

    @Override
    //#if >=1.21.6
    protected void loadAdditional(final ValueInput input) {
        super.loadAdditional(input);
    //#else
    //$$ protected void loadAdditional(final CompoundTag tag, final net.minecraft.core.HolderLookup.Provider registries) {
    //$$     super.loadAdditional(tag, registries);
    //$$     final ValueInput input = new ValueInput(tag);
    //#endif
        this.source = input.read("source", BlockState.CODEC).orElse(Blocks.STONE.defaultBlockState());
        this.given = input.getIntOr("given", 0);
        if (this.level != null && this.level.isClientSide()) {
            this.refresh();
        }
    }

    @Override
    //#if >=26.4
    public CompoundTag getUpdateTag(final HolderGetter.Provider registries) {
    //#else
    //$$ public CompoundTag getUpdateTag(final HolderLookup.Provider registries) {
    //#endif
        return this.saveCustomOnly(registries);
    }

    @Override
    public ClientboundBlockEntityDataPacket getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }
}