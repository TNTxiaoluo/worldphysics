package dev.worldphysics.mixin;

import dev.worldphysics.Within;
import net.minecraft.core.BlockPos;
import net.minecraft.world.ticks.LevelTicks;
import net.minecraft.world.ticks.ScheduledTick;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Structures keep their own ticks. See Within. */
@Mixin(LevelTicks.class)
abstract class LevelTicksMixin<T> {
    @Inject(method = "schedule", at = @At("HEAD"), cancellable = true)
    private void worldphysics$schedule(final ScheduledTick<T> tick, final CallbackInfo ci) {
        final Within within = Within.onServer();
        if (within != null) {
            within.schedule(tick);
            ci.cancel();
        }
    }

    @Inject(method = "hasScheduledTick", at = @At("HEAD"), cancellable = true)
    private void worldphysics$has(final BlockPos pos, final T type, final CallbackInfoReturnable<Boolean> cir) {
        final Within within = Within.onServer();
        if (within != null) {
            cir.setReturnValue(within.scheduled(pos, type));
        }
    }
}