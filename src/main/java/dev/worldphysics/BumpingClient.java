package dev.worldphysics;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec2;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import org.joml.Vector3d;

/** Notices that the player walks against a notched trunk. */
final class BumpingClient {
    private static final int PAUSE = 10;
    private static int wait;

    private BumpingClient() {
    }

    static void onClientTick(final ClientTickEvent.Post event) {
        if (wait > 0) {
            wait--;
            return;
        }
        final LocalPlayer player = Minecraft.getInstance().player;
        if (player == null || !player.horizontalCollision || player.isSpectator()) {
            return;
        }
        final Vec2 input = player.input.getMoveVector();
        if (input.lengthSquared() < 1.0E-4F) {
            return;
        }
        // x is to the left and y ahead, both relative to where the player looks
        final double yaw = Math.toRadians(player.getYRot());
        final Vector3d push = new Vector3d(input.x * Math.cos(yaw) - input.y * Math.sin(yaw), 0, input.y * Math.cos(yaw) + input.x * Math.sin(yaw)).normalize();
        final BlockPos notch = Bumping.findNotch(player.level(), player.getBoundingBox(), push, null);
        if (notch != null) {
            wait = PAUSE;
            PacketDistributor.sendToServer(new Bumping.Bump(notch, (float) Math.atan2(push.z, push.x)));
        }
    }
}
