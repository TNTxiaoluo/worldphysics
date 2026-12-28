package dev.worldphysics;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Explosion;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.FallingBlock;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.PushReaction;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;

import java.util.ArrayList;
import java.util.List;

/** Any other full block with slanted quarters cut away. Which block it was is stored in its block entity. */
public final class SlantedBlock extends NotchedLogBlock implements EntityBlock {
    private static final TagKey<Block> NEVER = TagKey.create(Registries.BLOCK, ResourceLocation.fromNamespaceAndPath(WorldPhysics.MOD_ID, "never_slanted"));

    SlantedBlock() {
        super(BlockBehaviour.Properties.of().strength(2, 6).noOcclusion().pushReaction(PushReaction.BLOCK), Blocks.STONE, () -> ItemStack.EMPTY, false);
    }

    /** Full, solid, breakable blocks without contents. Falling and glowing blocks would lose what makes them special. */
    static boolean canBe(final BlockState state, final BlockGetter level, final BlockPos pos) {
        return !state.is(NEVER) && couldBe(state, level, pos);
    }

    /** The same without tags, which are not known yet while recipes load. */
    static boolean couldBe(final BlockState state, final BlockGetter level, final BlockPos pos) {
        return !state.isAir() && !state.hasBlockEntity() && state.getRenderShape() == RenderShape.MODEL
                && !(state.getBlock() instanceof FallingBlock) && !(state.getBlock() instanceof NotchedLogBlock)
                && state.getLightEmission(level, pos) == 0 && state.getFluidState().isEmpty()
                && state.getDestroySpeed(level, pos) > 0 && state.isCollisionShapeFullBlock(level, pos);
    }

    static BlockState source(final BlockGetter level, final BlockPos pos) {
        return level.getBlockEntity(pos) instanceof final SlantedBlockEntity entity ? entity.source() : Blocks.STONE.defaultBlockState();
    }

    @Override
    public BlockEntity newBlockEntity(final BlockPos pos, final BlockState state) {
        return new SlantedBlockEntity(pos, state);
    }

    @Override
    protected float getDestroyProgress(final BlockState state, final Player player, final BlockGetter level, final BlockPos pos) {
        return source(level, pos).getDestroyProgress(player, level, pos);
    }

    @Override
    public boolean canHarvestBlock(final BlockState state, final BlockGetter level, final BlockPos pos, final Player player) {
        return source(level, pos).canHarvestBlock(level, pos, player);
    }

    @Override
    public float getExplosionResistance(final BlockState state, final BlockGetter level, final BlockPos pos, final Explosion explosion) {
        return source(level, pos).getExplosionResistance(level, pos, explosion);
    }

    @Override
    public SoundType getSoundType(final BlockState state, final LevelReader level, final BlockPos pos, final Entity entity) {
        return source(level, pos).getSoundType(level, pos, entity);
    }

    @Override
    public ItemStack getCloneItemStack(final LevelReader level, final BlockPos pos, final BlockState state) {
        final BlockState source = source(level, pos);
        return source.getBlock().getCloneItemStack(level, pos, source);
    }

    @Override
    protected List<ItemStack> getDrops(final BlockState state, final LootParams.Builder params) {
        if (!(params.getOptionalParameter(LootContextParams.BLOCK_ENTITY) instanceof final SlantedBlockEntity entity)) {
            return new ArrayList<>();
        }
        final List<ItemStack> whole = entity.source().getDrops(params);
        final ItemStack piece = SlantedBlocks.pieceOf(whole);
        if (!piece.isEmpty()) {
            piece.setCount(4 - total(state));
            return piece.isEmpty() ? new ArrayList<>() : new ArrayList<>(List.of(piece));
        }
        return entity.given() == 0 ? whole : new ArrayList<>();
    }
}
