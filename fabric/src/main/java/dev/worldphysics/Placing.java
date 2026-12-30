package dev.worldphysics;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.stats.Stats;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.BoneMealItem;
import net.minecraft.world.item.BucketItem;
import net.minecraft.world.item.FireChargeItem;
import net.minecraft.world.item.FlintAndSteelItem;
import net.minecraft.world.item.HoneycombItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ItemUtils;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.SolidBucketItem;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.AbstractCauldronBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.RotatedPillarBlock;
//#if >=26.4
import net.minecraft.world.level.block.sounds.BlockSoundSet;
//#else
//$$ import net.minecraft.world.level.block.SoundType;
//#endif
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.gameevent.GameEvent;
import net.minecraft.world.level.block.TntBlock;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import org.jetbrains.annotations.Nullable;

/** Puts quarters back, into a cut of the same block or on their own as a small slope, and everything else onto structures. */
final class Placing {
    private Placing() {
    }

    static InteractionResult use(final UseOnContext context, final Item whole) {
        final Level level = context.getLevel();
        final Direction face = context.getClickedFace();
        final BlockPos clicked = context.getClickedPos();
        if (fits(level, clicked, whole)) {
            return refill(context, clicked, face);
        }
        final BlockPos beside = clicked.relative(face);
        if (fits(level, beside, whole)) {
            return refill(context, beside, face.getOpposite());
        }
        final BlockPlaceContext place = context instanceof final Aim aim ? aim.place() : new BlockPlaceContext(context);
        if (!place.canPlace() || !(whole instanceof final BlockItem item)) {
            return InteractionResult.FAIL;
        }
        final BlockPos pos = place.getClickedPos();
        final BlockState source = item.getBlock().defaultBlockState();
        final NotchedLogBlock log = Chopping.notched(item.getBlock());
        if (log == null && !SlantedBlock.canBe(source, level, pos)) {
            return InteractionResult.FAIL;
        }
        // The thick end leans against the block that was clicked, otherwise the slope faces the player.
        final Direction front = face.getAxis().isHorizontal() ? face : context.getHorizontalDirection().getOpposite();
        final BlockState quarter = (log == null ? SlantedBlocks.BLOCK : log).defaultBlockState()
                .setValue(NotchedLogBlock.FRONT, front).setValue(NotchedLogBlock.CUTS, 3);
        return set(context, pos, quarter, source, 3);
    }

    /** Whether it can be put onto a structure. What can be eaten is eaten. */
    static boolean places(final ItemStack stack) {
        return (stack.getItem() instanceof BlockItem || stack.is(SlantedBlocks.PIECE) || Chopping.PIECES.containsValue(stack.getItem())) && !stack.has(DataComponents.CONSUMABLE);
    }

    /** Tools that change the block they are used on. */
    private static boolean works(final ItemStack stack) {
        final Item item = stack.getItem();
        return item instanceof FlintAndSteelItem || item instanceof FireChargeItem || item instanceof BoneMealItem || item instanceof HoneycombItem
                //#if >=26.3
                || stack.has(DataComponents.BLOCK_TRANSFORMER); // axes, shovels and hoes
                //#else
                //$$ || item instanceof net.minecraft.world.item.AxeItem || item instanceof net.minecraft.world.item.ShovelItem || item instanceof net.minecraft.world.item.HoeItem;
                //#endif
    }

    /** Whether the block itself does something with what is held against it. */
    private static boolean takes(final BlockState state, final ItemStack stack) {
        final Item item = stack.getItem();
        return state.getBlock() instanceof TntBlock && (item instanceof FlintAndSteelItem || item instanceof FireChargeItem)
                || state.getBlock() instanceof AbstractCauldronBlock && (item instanceof BucketItem || item instanceof SolidBucketItem || stack.is(Items.POTION) || stack.is(Items.GLASS_BOTTLE));
    }

    private static boolean pours(final Item item) {
        //#if >=1.21.9
        return item instanceof final BucketItem bucket && bucket.getContent() != Fluids.EMPTY;
        //#else
        //$$ return item instanceof BucketItem && item != net.minecraft.world.item.Items.BUCKET;
        //#endif
    }

    /** Whether a right click with this on that block of a structure is for the structure. Both sides have to agree. */
    static boolean acts(final ItemStack stack, final BlockState state) {
        return places(stack) || works(stack) || pours(stack.getItem()) || Flowing.scoops(state, stack) || takes(state, stack);
    }

    /**
     * @param hit   in the coordinates of the structure
     * @param block whether the block itself comes first
     */
    static boolean use(final ServerPlayer player, final FallingStructure structure, final BlockHitResult hit, final InteractionHand hand, final boolean block) {
        final ItemStack stack = player.getItemInHand(hand);
        if (stack.isEmpty() || !player.mayBuild() || !stack.isItemEnabled(player.level().enabledFeatures())) {
            return false;
        }
        final BlockPos pos = hit.getBlockPos();
        final BlockState state = structure.states[structure.cell(pos.getX(), pos.getY(), pos.getZ())];
        if (block && takes(state, stack) && Within.run(structure, within -> state.useItemOn(stack, player.level(), player, hand, hit).consumesAction())) {
            return true;
        }
        if (Flowing.scoops(state, stack)) {
            return Flowing.scoop(player, structure, pos, hand);
        }
        if (stack.is(Items.WATER_BUCKET) && Flowing.pour(player, structure, hit, hand)) {
            return true;
        }
        return pours(stack.getItem()) ? pour(player, structure, hit, hand) : put(player, structure, hit, hand);
    }

    /** Lava does not stay in a structure, it runs into the world next to it, and so does water if there is no room for it. */
    private static boolean pour(final ServerPlayer player, final FallingStructure structure, final BlockHitResult hit, final InteractionHand hand) {
        final ItemStack stack = player.getItemInHand(hand);
        final BucketItem bucket = (BucketItem) stack.getItem();
        final ServerLevel level = player.level();
        final Vec3 out = new Vec3(hit.getDirection().getStepX(), hit.getDirection().getStepY(), hit.getDirection().getStepZ());
        for (final double far : new double[]{0.5, 0.1}) {
            final BlockPos pos = BlockPos.containing(structure.toWorld(hit.getLocation().add(out.scale(far))));
            if (level.mayInteract(player, pos) && player.mayUseItemAt(pos, structure.toWorld(hit.getDirection()), stack) && bucket.emptyContents(player, level, pos, null)) {
                bucket.checkExtraContent(player, level, stack, pos);
                player.awardStat(Stats.ITEM_USED.get(bucket));
                player.setItemInHand(hand, ItemUtils.createFilledResult(stack, player, BucketItem.getEmptySuccessItem(stack, player)));
                return true;
            }
        }
        return false;
    }

    /** @param hit in the coordinates of the structure */
    static boolean put(final ServerPlayer player, final FallingStructure structure, final BlockHitResult hit, final InteractionHand hand) {
        final ItemStack stack = player.getItemInHand(hand);
        if (!places(stack) && !works(stack) || !player.mayBuild() || !stack.isItemEnabled(player.level().enabledFeatures())) {
            return false;
        }
        final ItemStack before = stack.copy();
        final Item kind = stack.getItem();
        final boolean done = Within.run(structure, within -> {
            final Aim aim = new Aim(player, hand, hit, structure);
            final InteractionResult result = kind instanceof final BlockItem item ? item.place(aim.place()) : stack.useOn(aim);
            return result.consumesAction() && (!within.refused() || kind instanceof BoneMealItem); // a tree grows as far as it can
        });
        if (!done) {
            if (!ItemStack.matches(stack, before)) {
                player.setItemInHand(hand, before);
            }
        } else if (kind instanceof BlockItem) {
            player.awardStat(Stats.ITEM_USED.get(kind));
        }
        return done;
    }

    /** Whether there is a cut that this quarter belongs into. */
    private static boolean fits(final Level level, final BlockPos pos, final Item whole) {
        final BlockState state = level.getBlockState(pos);
        if (!(state.getBlock() instanceof final NotchedLogBlock block)) {
            return false;
        }
        if (!(block instanceof SlantedBlock)) {
            return block.log().asItem() == whole;
        }
        final BlockState source = SlantedBlock.source(level, pos);
        if (source.getBlock().asItem() == whole) {
            return true;
        }
        // Grass gives quarters of dirt and stone gives quarters of cobblestone, so those fit as well. Only the server knows.
        if (level instanceof final ServerLevel server) {
            final ItemStack piece = SlantedBlocks.pieceOf(Block.getDrops(source, server, pos, null, null, ItemStack.EMPTY));
            return !piece.isEmpty() && SlantedBlocks.whole(piece) == whole;
        }
        return true;
    }

    private static InteractionResult refill(final UseOnContext context, final BlockPos pos, final Direction side) {
        final Level level = context.getLevel();
        final BlockState state = level.getBlockState(pos);
        final BlockState source = state.getBlock() instanceof SlantedBlock ? SlantedBlock.source(level, pos)
                : ((NotchedLogBlock) state.getBlock()).log().defaultBlockState().setValue(RotatedPillarBlock.AXIS, state.getValue(NotchedLogBlock.AXIS));
        final BlockState next = NotchedLogBlock.total(state) == 1 ? source : NotchedLogBlock.uncut(state, side);
        final int given = level.getBlockEntity(pos) instanceof final SlantedBlockEntity entity ? Math.max(0, entity.given() - 1) : 0;
        return next == null ? InteractionResult.FAIL : set(context, pos, next, source, given);
    }

    private static InteractionResult set(final UseOnContext context, final BlockPos pos, final BlockState state, final BlockState source, final int given) {
        final Level level = context.getLevel();
        final @Nullable Player player = context.getPlayer();
        if ((player != null && !player.mayUseItemAt(pos, context.getClickedFace(), context.getItemInHand()))
                || !level.isUnobstructed(state, pos, player == null ? CollisionContext.empty() : CollisionContext.of(player))) {
            return InteractionResult.FAIL;
        }
        if (level.isClientSide()) {
            return InteractionResult.SUCCESS;
        }
        level.setBlock(pos, state, Block.UPDATE_ALL_IMMEDIATE);
        if (level.getBlockEntity(pos) instanceof final SlantedBlockEntity entity) {
            entity.set(source, given);
        }
        //#if >=26.4
        final BlockSoundSet sounds = source.getSounds(level);
        sounds.placeSound().ifPresent(sound -> level.playSound(null, pos, sound.value(), SoundSource.BLOCKS, (sounds.volume() + 1) / 2, sounds.pitch() * 0.8F));
        //#else
        //$$ final SoundType sounds = source.getSoundType();
        //$$ level.playSound(null, pos, sounds.getPlaceSound(), SoundSource.BLOCKS, (sounds.getVolume() + 1) / 2, sounds.getPitch() * 0.8F);
        //#endif
        level.gameEvent(GameEvent.BLOCK_PLACE, pos, GameEvent.Context.of(player, state));
        context.getItemInHand().consume(1, player);
        return InteractionResult.CONSUME;
    }
}
