package dev.worldphysics;

import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3d;

/**
 * Notched trunks and pillars that still stand go down when a player walks into them.
 * Only the client knows that its player is blocked by something, so it reports the bump and the server checks it.
 */
final class Bumping {
    private static final double REACH = 0.3;
    private static final int MAX_TRUNK = 64;

    private Bumping() {
    }

    /** @param angle direction of the push, in radians from the x towards the z axis */
    record Bump(BlockPos notch, float angle) implements CustomPacketPayload {
        static final Type<Bump> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(WorldPhysics.MOD_ID, "bump"));
        static final StreamCodec<ByteBuf, Bump> CODEC = StreamCodec.composite(
                BlockPos.STREAM_CODEC, Bump::notch, ByteBufCodecs.FLOAT, Bump::angle, Bump::new);

        @Override
        public Type<Bump> type() {
            return TYPE;
        }
    }

    static void registerPayload(final RegisterPayloadHandlersEvent event, final CollapseManager manager) {
        event.registrar("1").playToServer(Bump.TYPE, Bump.CODEC, (bump, context) -> receive(context.player(), bump, manager));
    }

    static void receive(final Player player, final Bump bump, final CollapseManager manager) {
        if (!(player.level() instanceof final ServerLevel level) || player.isSpectator() || !Config.ENABLED.get() || !Float.isFinite(bump.angle())) {
            return;
        }
        final Vector3d push = new Vector3d(Math.cos(bump.angle()), 0, Math.sin(bump.angle()));
        // Checked again here, because the client may say anything. The server knows the player's position a little later than the client, hence the wider reach.
        if (level.isLoaded(bump.notch())
                && bump.notch().equals(findNotch(level, player.getBoundingBox().inflate(0.5), push, bump.notch()))) {
            manager.topple(level, bump.notch(), push);
        }
    }

    /**
     * Looks for a trunk in front of the player and follows it to a notch.
     *
     * @param wanted only accept this notch, or null for any
     */
    static @Nullable BlockPos findNotch(final BlockGetter level, final AABB body, final Vector3d push, final @Nullable BlockPos wanted) {
        final AABB front = body.expandTowards(push.x * REACH, 0, push.z * REACH).deflate(0.01, 0.05, 0.01);
        for (final BlockPos touched : BlockPos.betweenClosed(BlockPos.containing(front.minX, front.minY, front.minZ), BlockPos.containing(front.maxX, front.maxY, front.maxZ))) {
            if (!isTrunk(level, touched)) {
                continue;
            }
            // Pushing works best above the notch, so look down first and take the closest one.
            BlockPos found = null;
            final BlockPos.MutableBlockPos pos = touched.mutable();
            for (int i = 0; i < MAX_TRUNK && found == null && isTrunk(level, pos); i++, pos.move(0, -1, 0)) {
                found = level.getBlockState(pos).getBlock() instanceof NotchedLogBlock ? pos.immutable() : null;
            }
            pos.set(touched);
            for (int i = 0; i < MAX_TRUNK && found == null && isTrunk(level, pos); i++, pos.move(0, 1, 0)) {
                found = level.getBlockState(pos).getBlock() instanceof NotchedLogBlock ? pos.immutable() : null;
            }
            if (found != null && (wanted == null || wanted.equals(found))) {
                return found;
            }
        }
        return null;
    }

    private static boolean isTrunk(final BlockGetter level, final BlockPos pos) {
        final BlockState state = level.getBlockState(pos);
        return !state.isAir() && !SupportFinder.isNaturalLeaf(state) && !state.getCollisionShape(level, pos).isEmpty();
    }
}
