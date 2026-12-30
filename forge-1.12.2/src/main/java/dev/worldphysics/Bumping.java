package dev.worldphysics;

import dev.worldphysics.joml.Vector3d;
import net.minecraft.block.state.IBlockState;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import net.minecraft.world.WorldServer;

/**
 * Notched trunks and pillars that still stand go down when a player walks into them.
 * Only the client knows that its player is blocked by something, so it reports the bump and the server checks it.
 */
public final class Bumping {
    private static final double REACH = 0.3;
    private static final int MAX_TRUNK = 64;

    private Bumping() {
    }

    /** @param angle direction of the push, in radians from the x towards the z axis */
    static void receive(final EntityPlayer player, final BlockPos notch, final float angle) {
        if (!(player.world instanceof WorldServer) || player.isSpectator() || !Config.enabled || Float.isNaN(angle) || Float.isInfinite(angle)) {
            return;
        }
        final Vector3d push = new Vector3d(Math.cos(angle), 0, Math.sin(angle));
        // Checked again here, because the client may say anything. The server knows the player's position a little later than the client, hence the wider reach.
        if (player.world.isBlockLoaded(notch) && notch.equals(findNotch(player.world, player.getEntityBoundingBox().grow(0.5), push, notch))) {
            CollapseManager.INSTANCE.topple((WorldServer) player.world, notch, push);
        }
    }

    /**
     * Looks for a trunk in front of the player and follows it to a notch.
     *
     * @param wanted only accept this notch, or null for any
     */
    public static BlockPos findNotch(final World world, final AxisAlignedBB body, final Vector3d push, final BlockPos wanted) {
        final AxisAlignedBB front = body.expand(push.x * REACH, 0, push.z * REACH).grow(-0.01, -0.05, -0.01);
        for (final BlockPos touched : BlockPos.getAllInBox(new BlockPos(front.minX, front.minY, front.minZ), new BlockPos(front.maxX, front.maxY, front.maxZ))) {
            if (!isTrunk(world, touched)) {
                continue;
            }
            // Pushing works best above the notch, so look down first and take the closest one.
            BlockPos found = null;
            for (final int way : new int[]{-1, 1}) {
                BlockPos pos = touched;
                for (int i = 0; i < MAX_TRUNK && found == null && isTrunk(world, pos); i++, pos = pos.up(way)) {
                    found = world.getBlockState(pos).getBlock() instanceof SlantedBlock ? pos : null;
                }
            }
            if (found != null && (wanted == null || wanted.equals(found))) {
                return found;
            }
        }
        return null;
    }

    private static boolean isTrunk(final World world, final BlockPos pos) {
        final IBlockState state = world.getBlockState(pos);
        return Kind.of(state).carries(world, pos, state);
    }
}
