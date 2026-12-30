package dev.worldphysics;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.DoublePlantBlock;
import net.minecraft.world.level.block.LevelEvent;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.Vec3;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.Map;
import java.util.WeakHashMap;

/** Mining and chopping blocks that belong to a structure. */
final class Hitting {
    /** The server knows positions a little later than the client. */
    private static final double TOLERANCE = 2;
    //#if >=1.21.10
    /** For the largest structure the settings allow. */
    private static final int MOST_BYTES = 4 * 1024 * 1024;
    //#endif
    private static final Map<Player, Work> WORK = new WeakHashMap<>();

    private record Work(int structure, BlockPos block, long since) {
    }

    /** @param block where the block is in the coordinates of the structure */
    record Hit(int structure, BlockPos block, int face, boolean done) implements CustomPacketPayload {
        static final Type<Hit> TYPE = new Type<>(WorldPhysics.id("hit"));
        static final StreamCodec<ByteBuf, Hit> CODEC = StreamCodec.composite(ByteBufCodecs.VAR_INT, Hit::structure, BlockPos.STREAM_CODEC, Hit::block,
                ByteBufCodecs.VAR_INT, Hit::face, ByteBufCodecs.BOOL, Hit::done, Hit::new);

        @Override
        public Type<Hit> type() {
            return TYPE;
        }
    }

    /** The new blocks of a structure after one of them changed. */
    record Blocks(int structure, byte[] data) implements CustomPacketPayload {
        static final Type<Blocks> TYPE = new Type<>(WorldPhysics.id("blocks"));
        static final StreamCodec<ByteBuf, Blocks> CODEC = StreamCodec.composite(ByteBufCodecs.VAR_INT, Blocks::structure, ByteBufCodecs.BYTE_ARRAY, Blocks::data, Blocks::new);

        static Blocks of(final FallingStructure structure) {
            final ByteBuf out = Unpooled.buffer();
            structure.writeBlocks(out);
            final byte[] data = new byte[out.readableBytes()];
            out.readBytes(data);
            return new Blocks(structure.getId(), data);
        }

        @Override
        public Type<Blocks> type() {
            return TYPE;
        }
    }

    /** Blocks that only look different, like a lamp that goes on. */
    record Changed(int structure, Map<BlockPos, BlockState> blocks) implements CustomPacketPayload {
        static final Type<Changed> TYPE = new Type<>(WorldPhysics.id("changed"));
        static final StreamCodec<ByteBuf, Changed> CODEC = StreamCodec.composite(ByteBufCodecs.VAR_INT, Changed::structure,
                ByteBufCodecs.map(HashMap::new, BlockPos.STREAM_CODEC, ByteBufCodecs.VAR_INT.map(Block::stateById, Block::getId)), Changed::blocks, Changed::new);

        @Override
        public Type<Changed> type() {
            return TYPE;
        }
    }

    private Hitting() {
    }

    /** For the client, which registers the receiver of the blocks itself. */
    static void take(final @Nullable Level level, final Blocks blocks) {
        if (level != null && level.getEntity(blocks.structure) instanceof final FallingStructure structure) {
            structure.readBlocks(Unpooled.wrappedBuffer(blocks.data));
        }
    }

    static void take(final @Nullable Level level, final Changed changed) {
        if (level != null && level.getEntity(changed.structure) instanceof final FallingStructure structure) {
            structure.show(changed.blocks);
        }
    }

    static void init() {
        PayloadTypeRegistry.serverboundPlay().register(Hit.TYPE, Hit.CODEC);
        PayloadTypeRegistry.serverboundPlay().register(Opening.Use.TYPE, Opening.Use.CODEC);
        //#if >=1.21.10
        PayloadTypeRegistry.clientboundPlay().registerLarge(Blocks.TYPE, Blocks.CODEC, MOST_BYTES);
        //#else
        //$$ PayloadTypeRegistry.clientboundPlay().register(Blocks.TYPE, Blocks.CODEC); // up to one megabyte, which is enough for about 100000 blocks
        //#endif
        PayloadTypeRegistry.clientboundPlay().register(Changed.TYPE, Changed.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(Sliding.Slide.TYPE, Sliding.Slide.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(Sliding.Moved.TYPE, Sliding.Moved.CODEC);
        ServerPlayNetworking.registerGlobalReceiver(Hit.TYPE, (hit, context) -> receive(context.player(), hit));
        ServerPlayNetworking.registerGlobalReceiver(Opening.Use.TYPE, (use, context) -> Opening.receive(context.player(), use));
    }

    /** Share of the block a player gets through per tick. */
    static float progress(final FallingStructure structure, final int cell, final Player player) {
        final BlockState state = structure.sources[cell] != null ? structure.sources[cell] : structure.states[cell];
        return state.getDestroyProgress(player, player.level(), BlockPos.containing(structure.middle(cell)));
    }

    static void receive(final ServerPlayer player, final Hit hit) {
        final ServerLevel level = player.level();
        if (!(level.getEntity(hit.structure) instanceof final FallingStructure structure) || !player.isAlive() || player.isSpectator()) {
            return;
        }
        final int cell = structure.cell(hit.block.getX(), hit.block.getY(), hit.block.getZ());
        if (cell < 0 || Flowing.wet(structure.states[cell])) {
            return;
        }
        final Vec3 middle = structure.middle(cell);
        final BlockPos at = BlockPos.containing(middle);
        final double reach = player.blockInteractionRange() + 1 + TOLERANCE;
        if (middle.distanceToSqr(player.getEyePosition()) > reach * reach || !level.mayInteract(player, at)
                || player.blockActionRestricted(level, at, player.gameMode.getGameModeForPlayer())
                || !player.getMainHandItem().canDestroyBlock(structure.states[cell], level, at, player)) {
            return;
        }
        final long now = level.getGameTime();
        if (!hit.done) {
            WORK.put(player, new Work(hit.structure, hit.block, now));
            return;
        }
        final float progress = progress(structure, cell, player);
        if (!player.hasInfiniteMaterials() && progress < 1) {
            // The same check the game makes for ordinary blocks.
            final Work work = WORK.remove(player);
            if (work == null || work.structure != hit.structure || !work.block.equals(hit.block) || progress * (now - work.since + 1) < 0.7F) {
                WorldPhysics.LOGGER.debug("Refused {}: progress {} at {} started {} ground {}", hit, progress, now, work, player.onGround());
                return;
            }
        }
        breakBlock(level, player, structure, cell, Direction.from3DDataValue(hit.face));
    }

    /** @param face the side that was hit, in the coordinates of the structure */
    static void breakBlock(final ServerLevel level, final ServerPlayer player, final FallingStructure structure, final int cell, final @Nullable Direction face) {
        final BlockState state = structure.states[cell];
        final BlockState source = structure.sources[cell] != null ? structure.sources[cell] : state;
        final BlockPos at = BlockPos.containing(structure.middle(cell));
        final ItemStack tool = player.getMainHandItem();
        final boolean pays = !player.hasInfiniteMaterials();
        final boolean harvest = player.hasCorrectToolForDrops(source);
        final BlockEntity entity = structure.blockEntity(cell, at);
        final ItemStack toolBefore = tool.copy();
        if (state.getDestroySpeed(level, at) < 0 && pays) {
            return;
        }
        level.levelEvent(LevelEvent.PARTICLES_DESTROY_BLOCK, at, Block.getId(source));

        if (!Chopping.chops(state, player, at)) {
            if (pays) {
                tool.mineBlock(level, state, at, player);
            }
            // Its contents drop, what hung on it falls off, and the other half of a door goes along.
            final BlockPos block = structure.block(cell);
            Within.run(structure, within -> {
                final boolean gone = level.setBlock(block, net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
                if (!pays && (state.getBlock() instanceof DoorBlock || state.getBlock() instanceof BedBlock || state.getBlock() instanceof DoublePlantBlock)) {
                    within.noDrops();
                }
                return gone;
            });
            if (pays && harvest) {
                Block.dropResources(state, level, at, entity, player, toolBefore);
            }
            if (pays) {
                player.causeFoodExhaustion(0.005F);
            }
            return;
        }

        if (pays && Chopping.wearsTool(state, player, at)) {
            tool.mineBlock(level, state, at, player);
        }
        final Direction.Axis axis = state.getOptionalValue(BlockStateProperties.AXIS).orElse(Direction.Axis.Y);
        final int[] c = structure.cells;
        final Vec3 offset = structure.toLocal(player.getEyePosition()).subtract(c[3 * cell] + 0.5, c[3 * cell + 1] + 0.5, c[3 * cell + 2] + 0.5);
        final BlockState next = Chopping.next(state, axis, Chopping.front(axis, face, offset));
        final int left = Chopping.left(state);
        ItemStack piece = ItemStack.EMPTY;
        CompoundTag content = null;
        boolean all = false;
        if (Chopping.block(state) instanceof SlantedBlock) {
            int given = entity instanceof final SlantedBlockEntity old ? old.given() : 0;
            if (pays && harvest) {
                piece = left > 0 ? SlantedBlocks.pieceOf(Block.getDrops(source, level, at, null, player, toolBefore)) : ItemStack.EMPTY;
                given += piece.isEmpty() ? 0 : 1;
                all = next == null && given == 0;
            }
            if (next != null) {
                final SlantedBlockEntity rest = new SlantedBlockEntity(at, next);
                rest.set(source, given);
                content = rest.saveWithFullMetadata(level.registryAccess());
            }
        } else if (pays && left > 0) {
            piece = Chopping.block(state).quarters(1);
        }
        structure.change(cell, next, content);
        if (!piece.isEmpty()) {
            Block.popResource(level, at, piece);
        }
        if (all) {
            Block.dropResources(source, level, at, null, player, toolBefore);
        }
        if (pays) {
            player.causeFoodExhaustion(0.005F / 4);
        }
    }
}
