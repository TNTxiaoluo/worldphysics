package dev.worldphysics;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.Vec3;
import net.fabricmc.fabric.api.creativetab.v1.CreativeModeTabEvents;
import net.fabricmc.fabric.api.registry.FlammableBlockRegistry;
//#if <26.3
//$$ import net.fabricmc.fabric.api.registry.FuelValueEvents;
//#endif
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3d;

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.WeakHashMap;

/** Slanted chopping: every hit takes a quarter off a log, from the side the player hits. Sneaking breaks it whole. */
public final class Chopping {
    /** One log needs four hits, so each hit is four times as fast: the total stays what it was. */
    private static final int QUARTERS = 4;
    static final Map<String, NotchedLogBlock> NOTCHED = new LinkedHashMap<>();
    static final Map<String, Item> PIECES = new LinkedHashMap<>();
    private static final Map<Block, NotchedLogBlock> BY_LOG = new IdentityHashMap<>();
    /** The side each player hit last. Client and server players are different objects, possibly on different threads. */
    private static final Map<Player, Direction> LAST_FACE = Collections.synchronizedMap(new WeakHashMap<>());

    static {
        register("oak_log", Blocks.OAK_LOG, true);
        register("spruce_log", Blocks.SPRUCE_LOG, true);
        register("birch_log", Blocks.BIRCH_LOG, true);
        register("jungle_log", Blocks.JUNGLE_LOG, true);
        register("acacia_log", Blocks.ACACIA_LOG, true);
        register("dark_oak_log", Blocks.DARK_OAK_LOG, true);
        register("mangrove_log", Blocks.MANGROVE_LOG, true);
        register("cherry_log", Blocks.CHERRY_LOG, true);
        //#if >=1.21.4
        register("pale_oak_log", Blocks.PALE_OAK_LOG, true);
        //#endif
        //#if >=26.3
        register("poplar_log", Blocks.POPLAR_LOG, true);
        //#endif
        register("crimson_stem", Blocks.CRIMSON_STEM, false);
        register("warped_stem", Blocks.WARPED_STEM, false);
    }

    private Chopping() {
    }

    private static void register(final String name, final Block log, final boolean burns) {
        final Item piece = SlantedBlocks.item("quarter_" + name, properties -> new Item(burns ? fuel(properties) : properties) {
            @Override
            public InteractionResult useOn(final UseOnContext context) {
                return Placing.use(context, log.asItem());
            }
        });
        final var id = WorldPhysics.id("notched_" + name);
        final NotchedLogBlock notched = Registry.register(BuiltInRegistries.BLOCK, id, new NotchedLogBlock(
                BlockBehaviour.Properties.ofFullCopy(log).noOcclusion().setId(ResourceKey.create(Registries.BLOCK, id)), log, () -> new ItemStack(piece)));
        PIECES.put(name, piece);
        NOTCHED.put(name, notched);
        BY_LOG.put(log, notched);
        if (burns) {
            FlammableBlockRegistry.getDefaultInstance().add(notched, 5, 5);
            //#if <26.3
            //$$ FuelValueEvents.BUILD.register((builder, context) -> builder.add(piece, context.baseSmeltTime() * 3 / 2 / QUARTERS));
            //#endif
        }
    }

    /** A quarter of a log burns a quarter as long. */
    private static Item.Properties fuel(final Item.Properties properties) {
        //#if >=26.3
        return properties.cookingFuel(ResourceKey.create(Registries.CONTEXT_INT_PROVIDER, WorldPhysics.id("cooking/time_quarter_log")));
        //#else
        //$$ return properties;
        //#endif
    }

    /** The notched version of a log, or null for any other block. */
    static @Nullable NotchedLogBlock notched(final Block log) {
        return BY_LOG.get(log);
    }

    static void init() {
        CreativeModeTabEvents.modifyOutputEvent(CreativeModeTabs.INGREDIENTS).register(tab -> PIECES.values().forEach(tab::accept));
    }

    /** Called whenever a player starts, continues or finishes hitting a block, on both sides. */
    public static void rememberFace(final Player player, final Direction face) {
        LAST_FACE.put(player, face);
    }

    /** How many times as fast as usual this block breaks. */
    public static int speed(final BlockState state, final Player player, final BlockPos pos) {
        // A slanted block asks the block it was, so that one is counted already.
        return !(state.getBlock() instanceof SlantedBlock) && chops(state, player, pos) ? QUARTERS : 1;
    }
    /** Whether breaking this block only takes a slanted quarter off it. */
    public static boolean chops(final BlockState state, final Player player, final BlockPos pos) {
        if (player.isShiftKeyDown()) {
            return false;
        }
        if (state.getBlock() instanceof SlantedBlock) {
            return true;
        }
        if (state.getBlock() instanceof NotchedLogBlock || BY_LOG.containsKey(state.getBlock())) {
            return Config.SLANTED_CHOPPING.get();
        }
        return Config.SLANTED_BLOCKS.get() && SlantedBlock.canBe(state, player.level(), pos);
    }

    /** The first hit on a block wears the tool as usual, the other three are free. */
    public static boolean wearsTool(final BlockState state, final Player player, final BlockPos pos) {
        return !(state.getBlock() instanceof NotchedLogBlock) || !chops(state, player, pos);
    }

    /** Runs on both sides, so the client shows the cut without waiting for the server. */
    public static void chop(final Level level, final BlockPos pos, final BlockState state, final Player player) {
        final BlockState source = state.getBlock() instanceof SlantedBlock ? SlantedBlock.source(level, pos) : state;
        final Direction.Axis axis = state.getOptionalValue(BlockStateProperties.AXIS).orElse(Direction.Axis.Y);
        final Direction from = front(axis, LAST_FACE.get(player), player.getEyePosition().subtract(Vec3.atCenterOf(pos)));
        final int left = left(state);
        final NotchedLogBlock block = block(state);
        final BlockState next = next(state, axis, from);
        if (next == null && level instanceof final ServerLevel server) {
            // The rest of the notch is gone: let whatever stood on it go down on the side of the last hit.
            WorldPhysics.MANAGER.pushNext(server, pos, new Vector3d(from.getStepX(), from.getStepY(), from.getStepZ()));
        }

        final boolean drops = level instanceof ServerLevel && !player.hasInfiniteMaterials();
        if (!(block instanceof SlantedBlock)) {
            level.setBlock(pos, next == null ? Blocks.AIR.defaultBlockState() : next, Block.UPDATE_ALL_IMMEDIATE);
            if (drops && left > 0) { // a log notched on all four sides already gave everything
                Block.popResource(level, pos, block.quarters(1));
            }
        } else {
            int given = level.getBlockEntity(pos) instanceof final SlantedBlockEntity old ? old.given() : 0;
            ItemStack piece = ItemStack.EMPTY;
            boolean all = false;
            if (drops && player.hasCorrectToolForDrops(source)) {
                piece = left > 0 ? SlantedBlocks.pieceOf(Block.getDrops(source, (ServerLevel) level, pos, null, player, player.getMainHandItem())) : ItemStack.EMPTY;
                given += piece.isEmpty() ? 0 : 1;
                // Ores and the like cannot be split: they give their usual drops once the last bit is gone.
                all = next == null && given == 0;
            }
            level.setBlock(pos, next == null ? Blocks.AIR.defaultBlockState() : next, Block.UPDATE_ALL_IMMEDIATE);
            if (next != null && level.getBlockEntity(pos) instanceof final SlantedBlockEntity entity) {
                entity.set(source, given);
            }
            if (!piece.isEmpty()) {
                Block.popResource(level, pos, piece);
            }
            if (all) {
                Block.dropResources(source, level, pos, null, player, player.getMainHandItem());
            }
        }
        if (drops) {
            player.causeFoodExhaustion(0.005F / QUARTERS);
        }
    }

    /** The cut version of a block, or the block itself if it is cut already. */
    static NotchedLogBlock block(final BlockState state) {
        final NotchedLogBlock log = notched(state.getBlock());
        return state.getBlock() instanceof final NotchedLogBlock cut ? cut : log != null ? log : SlantedBlocks.BLOCK;
    }

    /** Quarters that are still there. */
    static int left(final BlockState state) {
        return state.getBlock() instanceof NotchedLogBlock ? QUARTERS - NotchedLogBlock.total(state) : QUARTERS;
    }

    /** @return the block after one more hit from that side, or null if nothing is left */
    static @Nullable BlockState next(final BlockState state, final Direction.Axis axis, final Direction from) {
        return state.getBlock() instanceof NotchedLogBlock ? NotchedLogBlock.cut(state, from)
                : block(state).defaultBlockState().setValue(NotchedLogBlock.AXIS, axis).setValue(NotchedLogBlock.FRONT, from);
    }

    /**
     * The bark side that was hit, or, for a hit on the end of the log, the one closest to the player.
     *
     * @param eye from the middle of the block to the eyes of the player
     */
    static Direction front(final Direction.Axis axis, final @Nullable Direction face, final Vec3 eye) {
        if (face != null && face.getAxis() != axis) {
            return face;
        }
        final Vec3 offset = eye.with(axis, 0);
        final Direction nearest = Direction.getApproximateNearest(offset);
        return axis == Direction.Axis.Y || offset.lengthSqr() > 1.0E-6 ? nearest.getAxis() == axis ? Direction.NORTH : nearest : Direction.UP;
    }
}
