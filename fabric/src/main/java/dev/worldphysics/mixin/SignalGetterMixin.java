package dev.worldphysics.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import dev.worldphysics.Linking;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.SignalGetter;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Redstone also comes from structures that lie next to a block, and the other way round. */
@Mixin(SignalGetter.class)
interface SignalGetterMixin {
    @ModifyReturnValue(method = "getSignal", at = @At("RETURN"))
    private int worldphysics$signal(final int signal, final BlockPos pos, final Direction way) {
        return Linking.signal((SignalGetter) this, signal, pos, way, false);
    }

    @ModifyReturnValue(method = "getDirectSignal", at = @At("RETURN"))
    private int worldphysics$direct(final int signal, final BlockPos pos, final Direction way) {
        return Linking.signal((SignalGetter) this, signal, pos, way, true);
    }
}