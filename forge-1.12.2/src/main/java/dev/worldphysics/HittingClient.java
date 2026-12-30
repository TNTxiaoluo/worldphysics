package dev.worldphysics;

import dev.worldphysics.joml.Vector3d;
import net.minecraft.block.SoundType;
import net.minecraft.block.state.IBlockState;
import net.minecraft.client.Minecraft;
import net.minecraft.client.audio.PositionedSoundRecord;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.init.Items;
import net.minecraft.item.EnumAction;
import net.minecraft.item.ItemStack;
import net.minecraft.util.EnumHand;
import net.minecraft.util.SoundCategory;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.RayTraceResult;
import net.minecraft.util.math.Vec3d;
import net.minecraftforge.client.event.DrawBlockHighlightEvent;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;

/** Aiming at blocks of structures, mining and using them, and walking against notched trunks, on the side of the player. */
final class HittingClient {
    /** Pause between two blocks, as for ordinary ones. */
    private static final int PAUSE = 5;
    /** How long to wait for the server to take a block away. */
    private static final int PATIENCE = 20;
    private static final int BUMPS = 10;
    static FallingStructure target;
    /** In the coordinates of the structure. */
    static RayTraceResult aim;
    /** 0 to 1. */
    static float progress;
    private static BlockPos working;
    private static int pause, ticks, bump;
    private static IBlockState waiting;

    HittingClient() {
    }

    /** @return the hand if the click was for a structure, so that it must not do anything else */
    static EnumHand use(final Minecraft mc) {
        final EntityPlayerSP player = mc.player;
        look(mc, player);
        if (target == null || player.isSpectator()) {
            return null;
        }
        final BlockPos pos = aim.getBlockPos();
        final IBlockState state = target.states[target.cell(pos)];
        final ItemStack main = player.getHeldItemMainhand();
        final EnumHand hand;
        if (!Opening.skips(player) && (Opening.opens(state) || Within.clickable(state)) || Placing.acts(main, state)) {
            hand = EnumHand.MAIN_HAND;
        } else if (main.getItemUseAction() == EnumAction.NONE && Placing.acts(player.getHeldItemOffhand(), state)) {
            hand = EnumHand.OFF_HAND;
        } else {
            return null;
        }
        Net.CHANNEL.sendToServer(new Net.Use(target.getEntityId(), pos, aim.sideHit, aim.hitVec, hand == EnumHand.OFF_HAND));
        return hand;
    }

    /** Fires in structures flicker and smoke like all others. */
    private static void animate(final Minecraft mc) {
        final Vec3d eye = mc.player.getPositionEyes(1);
        for (final FallingStructure structure : Structures.in(mc.world)) {
            final double distance = structure.position().distanceTo(eye) - structure.reach();
            if (distance < 32) {
                Within.animate(structure, distance < 16 ? 0.03 : 0.005, mc.world.rand);
            }
        }
    }

    static void look(final Minecraft mc, final EntityPlayerSP player) {
        target = null;
        aim = null;
        if (player == null || Structures.in(player.world).isEmpty()) {
            return;
        }
        final Vec3d eye = player.getPositionEyes(1);
        double reach = mc.playerController.getBlockReachDistance();
        if (mc.objectMouseOver != null && mc.objectMouseOver.typeOfHit != RayTraceResult.Type.MISS && mc.objectMouseOver.hitVec != null) {
            reach = Math.min(reach, mc.objectMouseOver.hitVec.distanceTo(eye));
        }
        final Vec3d end = eye.add(player.getLook(1).scale(reach));
        final boolean bucket = player.getHeldItemMainhand().getItem() == Items.BUCKET || player.getHeldItemOffhand().getItem() == Items.BUCKET;
        for (final FallingStructure structure : Structures.in(player.world)) {
            if (structure.getDistanceSq(eye.x, eye.y, eye.z) > (structure.reach() + reach) * (structure.reach() + reach)) {
                continue;
            }
            final RayTraceResult hit = structure.clip(eye, end, false, bucket);
            if (hit != null) {
                final double distance = structure.toWorld(hit.hitVec).distanceTo(eye);
                if (distance < reach) {
                    reach = distance;
                    target = structure;
                    aim = hit;
                }
            }
        }
    }

    private static void stop() {
        progress = 0;
        working = null;
        waiting = null;
    }

    /** The outline of the ordinary block behind it would be wrong. */
    @SubscribeEvent
    public void onHighlight(final DrawBlockHighlightEvent event) {
        if (target != null) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public void onClientTick(final TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        final Minecraft mc = Minecraft.getMinecraft();
        StructureRenderer.tick(mc.world);
        final EntityPlayerSP player = mc.player;
        if (player == null || mc.world == null || player.isSpectator()) {
            target = null;
            aim = null;
            stop();
            return;
        }
        if (!mc.isGamePaused()) {
            animate(mc);
            bump(player);
        }
        look(mc, player);
        pause = Math.max(0, pause - 1);
        if (target == null || !mc.gameSettings.keyBindAttack.isKeyDown() || mc.currentScreen != null || !player.capabilities.allowEdit || player.isHandActive()) {
            stop();
            return;
        }
        final BlockPos pos = aim.getBlockPos();
        final int cell = target.cell(pos);
        final IBlockState state = target.states[cell];
        if (waiting != null && ++ticks < PATIENCE && waiting == state && pos.equals(working)) {
            return;
        }
        player.swingArm(EnumHand.MAIN_HAND);
        if (pause > 0) {
            return;
        }
        if (waiting != null || !pos.equals(working)) {
            stop();
            working = pos;
            ticks = 0;
            Net.CHANNEL.sendToServer(new Net.Hit(target.getEntityId(), pos, aim.sideHit, false));
        }
        final BlockPos at = new BlockPos(target.middle(cell));
        if (ticks++ % 4 == 0) {
            final IBlockState source = target.source(cell);
            final SoundType sound = source.getBlock().getSoundType(source, mc.world, at, player);
            mc.getSoundHandler().playSound(new PositionedSoundRecord(sound.getHitSound(), SoundCategory.NEUTRAL, (sound.getVolume() + 1) / 8, sound.getPitch() * 0.5F, at));
        }
        progress += player.capabilities.isCreativeMode ? 1 : Hitting.progress(target, cell, player);
        if (progress >= 1) {
            Net.CHANNEL.sendToServer(new Net.Hit(target.getEntityId(), pos, aim.sideHit, true));
            progress = 0;
            waiting = state;
            ticks = 0;
            // The quarters of one block follow each other without a pause.
            pause = player.capabilities.isCreativeMode || !Chopping.chops(state, player, at) || Chopping.left(state) <= 1 ? PAUSE : 0;
        }
    }

    /** Notices that the player walks against a notched trunk. */
    private static void bump(final EntityPlayerSP player) {
        if (bump > 0) {
            bump--;
            return;
        }
        final float left = player.movementInput.moveStrafe, ahead = player.movementInput.moveForward;
        if (!player.collidedHorizontally || left * left + ahead * ahead < 1.0E-4F) {
            return;
        }
        final double yaw = Math.toRadians(player.rotationYaw);
        final Vector3d push = new Vector3d(left * Math.cos(yaw) - ahead * Math.sin(yaw), 0, ahead * Math.cos(yaw) + left * Math.sin(yaw)).normalize();
        final BlockPos notch = Bumping.findNotch(player.world, player.getEntityBoundingBox(), push, null);
        if (notch != null) {
            bump = BUMPS;
            Net.CHANNEL.sendToServer(new Net.Bump(notch, (float) Math.atan2(push.z, push.x)));
        }
    }
}
