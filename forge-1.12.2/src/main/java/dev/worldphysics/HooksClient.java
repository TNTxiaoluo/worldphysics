package dev.worldphysics;

import net.minecraft.client.Minecraft;
import net.minecraft.util.EnumHand;
import net.minecraftforge.fml.relauncher.ReflectionHelper;

import java.lang.reflect.Field;

/** Called from the main class of the game, see core.Transformer. Whatever is meant for a structure must not reach what is behind it. */
@SuppressWarnings("unused")
public final class HooksClient {
    private static final Field DELAY = ReflectionHelper.findField(Minecraft.class, "rightClickDelayTimer", "field_71467_ac");

    private HooksClient() {
    }

    public static boolean clickMouse(final Minecraft mc) {
        HittingClient.look(mc, mc.player);
        return HittingClient.target != null && !mc.player.isSpectator();
    }

    public static boolean rightClickMouse(final Minecraft mc) {
        final EnumHand hand = mc.playerController.getIsHittingBlock() || mc.player.isRowingBoat() ? null : HittingClient.use(mc);
        if (hand == null) {
            return false;
        }
        try {
            DELAY.setInt(mc, 4);
        } catch (final IllegalAccessException e) {
            throw new IllegalStateException(e);
        }
        mc.player.swingArm(hand);
        return true;
    }

    public static boolean holdMouse(final Minecraft mc, final boolean down) {
        if (!down || HittingClient.target == null || mc.player.isSpectator()) {
            return false;
        }
        mc.playerController.resetBlockRemoving();
        return true;
    }
}
