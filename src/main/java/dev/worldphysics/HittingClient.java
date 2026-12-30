package dev.worldphysics;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.core.BlockPos;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.UseAnim;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;

/** Aiming at blocks of structures and mining them, on the side of the player. */
final class HittingClient {
    /** Pause between two blocks, as for ordinary ones. */
    private static final int PAUSE = 5;
    /** How long to wait for the server to take a block away. */
    private static final int PATIENCE = 20;
    static @Nullable FallingStructure target;
    /** In the coordinates of the structure. */
    static @Nullable BlockHitResult aim;
    /** 0 to 1. */
    static float progress;
    private static @Nullable BlockPos working;
    private static int pause, ticks;
    private static @Nullable BlockState waiting;

    private HittingClient() {
    }

    static void init() {
        NeoForge.EVENT_BUS.addListener(HittingClient::onClientTick);
        NeoForge.EVENT_BUS.addListener(HittingClient::onClick);
    }

    /** Attacking must not reach what is behind the structure. */
    private static void onClick(final InputEvent.InteractionKeyMappingTriggered event) {
        final Minecraft mc = Minecraft.getInstance();
        if (event.isAttack() && mc.player != null) {
            look(mc, mc.player);
            if (target != null) {
                event.setCanceled(true);
                event.setSwingHand(false);
            }
        }
        if (event.isUseItem() && mc.player != null && !mc.player.isSpectator()) {
            final InteractionHand hand = use(mc, mc.player);
            if (hand != null) {
                event.setCanceled(true);
                event.setSwingHand(false);
                mc.player.swing(hand);
            }
        }
    }

    /** @return the hand if the click was for a structure, so that it must not do anything else */
    private static @Nullable InteractionHand use(final Minecraft mc, final LocalPlayer player) {
        look(mc, player);
        if (target == null) {
            return null;
        }
        final BlockPos pos = aim.getBlockPos();
        final BlockState state = target.states[target.cell(pos.getX(), pos.getY(), pos.getZ())];
        final ItemStack main = player.getMainHandItem();
        final InteractionHand hand;
        if (!Opening.skips(player) && (Opening.opens(state) || Within.clickable(state)) || Placing.acts(main, state)) {
            hand = InteractionHand.MAIN_HAND;
        } else if (main.getUseAnimation() == UseAnim.NONE && Placing.acts(player.getOffhandItem(), state)) {
            hand = InteractionHand.OFF_HAND;
        } else {
            return null;
        }
        PacketDistributor.sendToServer(new Opening.Use(target.getId(), pos, aim.getDirection(), aim.getLocation(), hand == InteractionHand.OFF_HAND));
        return hand;
    }

    /** Fires in structures flicker and smoke like all others. */
    private static void animate(final Minecraft mc) {
        final Vec3 eye = mc.player.getEyePosition();
        for (final FallingStructure structure : Structures.in(mc.level)) {
            final double distance = structure.position().distanceTo(eye) - structure.reach();
            if (distance < 32) {
                Within.animate(structure, distance < 16 ? 0.03 : 0.005, mc.level.random);
            }
        }
    }

    private static void look(final Minecraft mc, final LocalPlayer player) {
        target = null;
        aim = null;
        final Vec3 eye = player.getEyePosition();
        double reach = player.blockInteractionRange();
        if (mc.hitResult != null && mc.hitResult.getType() != HitResult.Type.MISS) {
            reach = Math.min(reach, mc.hitResult.getLocation().distanceTo(eye));
        }
        final Vec3 end = eye.add(player.getViewVector(1).scale(reach));
        final boolean bucket = !mc.options.keyAttack.isDown() && (player.getMainHandItem().is(Items.BUCKET) || player.getOffhandItem().is(Items.BUCKET));
        for (final FallingStructure structure : Structures.in(player.level())) {
            if (structure.distanceToSqr(eye) > (structure.reach() + reach) * (structure.reach() + reach)) {
                continue;
            }
            final BlockHitResult hit = structure.clip(eye, end, false, bucket);
            if (hit != null) {
                final double distance = structure.toWorld(hit.getLocation()).distanceTo(eye);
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

    private static void onClientTick(final ClientTickEvent.Post event) {
        final Minecraft mc = Minecraft.getInstance();
        final LocalPlayer player = mc.player;
        if (player == null || mc.level == null || player.isSpectator()) {
            target = null;
            aim = null;
            stop();
            return;
        }
        if (!mc.isPaused()) {
            animate(mc);
        }
        look(mc, player);
        pause = Math.max(0, pause - 1);
        if (target == null || !mc.options.keyAttack.isDown() || mc.screen != null || !player.mayBuild() || player.isUsingItem()) {
            stop();
            return;
        }
        final BlockPos pos = aim.getBlockPos();
        final int cell = target.cell(pos.getX(), pos.getY(), pos.getZ());
        final BlockState state = target.states[cell];
        if (waiting != null && ++ticks < PATIENCE && waiting == state && pos.equals(working)) {
            return;
        }
        player.swing(InteractionHand.MAIN_HAND);
        if (pause > 0) {
            return;
        }
        if (waiting != null || !pos.equals(working)) {
            stop();
            working = pos;
            ticks = 0;
            PacketDistributor.sendToServer(new Hitting.Hit(target.getId(), pos, aim.getDirection().get3DDataValue(), false));
        }
        final BlockPos at = BlockPos.containing(target.middle(cell));
        if (ticks++ % 4 == 0) {
            final SoundType sound = (target.sources[cell] != null ? target.sources[cell] : state).getSoundType(mc.level, at, player);
            mc.getSoundManager().play(new SimpleSoundInstance(sound.getHitSound(), SoundSource.BLOCKS, (sound.getVolume() + 1) / 8, sound.getPitch() * 0.5F, player.getRandom(), at));
        }
        progress += player.hasInfiniteMaterials() ? 1 : Hitting.progress(target, cell, player);
        if (progress >= 1) {
            PacketDistributor.sendToServer(new Hitting.Hit(target.getId(), pos, aim.getDirection().get3DDataValue(), true));
            progress = 0;
            waiting = state;
            ticks = 0;
            // The quarters of one block follow each other without a pause.
            pause = player.hasInfiniteMaterials() || !Chopping.chops(state, player, at) || Chopping.left(state) <= 1 ? PAUSE : 0;
        }
    }
}
