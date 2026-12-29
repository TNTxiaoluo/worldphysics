package dev.worldphysics.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import dev.worldphysics.Within;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** See Within. What is asked for most often is written so that it costs next to nothing the rest of the time. */
@Mixin(Level.class)
abstract class LevelMixin {
    /** Keeps the level from looking for a chunk. */
    //#if >=1.21.11
    @ModifyExpressionValue(method = {"getBlockState", "getFluidState", "getBlockEntity"}, at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/Level;isInValidBounds(Lnet/minecraft/core/BlockPos;)Z"))
    private boolean worldphysics$skip(final boolean valid) {
        return valid && Within.of((Level) (Object) this) == null;
    }
    //#else
    //$$ @ModifyExpressionValue(method = {"getBlockState", "getFluidState", "getBlockEntity"}, at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/Level;isOutsideBuildHeight(Lnet/minecraft/core/BlockPos;)Z"))
    //$$ private boolean worldphysics$skip(final boolean outside) {
    //$$     return outside || Within.of((Level) (Object) this) != null;
    //$$ }
    //#endif

    @ModifyReturnValue(method = "getBlockState", at = @At("RETURN"))
    private BlockState worldphysics$state(final BlockState state, final BlockPos pos) {
        final Within within = Within.of((Level) (Object) this);
        return within == null ? state : within.state(pos);
    }

    @ModifyReturnValue(method = "getFluidState", at = @At("RETURN"))
    private FluidState worldphysics$fluid(final FluidState state, final BlockPos pos) {
        return Within.of((Level) (Object) this) == null ? state : Fluids.EMPTY.defaultFluidState();
    }

    @ModifyReturnValue(method = "getBlockEntity", at = @At("RETURN"))
    private @Nullable BlockEntity worldphysics$entity(final @Nullable BlockEntity entity, final BlockPos pos) {
        final Within within = Within.of((Level) (Object) this);
        return within == null ? entity : within.entity(pos);
    }

    @Inject(method = "setBlock(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;II)Z", at = @At("HEAD"), cancellable = true)
    private void worldphysics$set(final BlockPos pos, final BlockState state, final int flags, final int limit, final CallbackInfoReturnable<Boolean> cir) {
        final Within within = Within.of((Level) (Object) this);
        if (within != null) {
            cir.setReturnValue(within.change(pos, state, flags, limit));
        }
    }

    @Inject(method = "isRainingAt", at = @At("HEAD"), cancellable = true)
    private void worldphysics$rain(final BlockPos pos, final CallbackInfoReturnable<Boolean> cir) {
        final Within within = Within.of((Level) (Object) this);
        if (within != null) {
            cir.setReturnValue(within.raining(pos));
        }
    }

    @Inject(method = "setBlockEntity", at = @At("HEAD"), cancellable = true)
    private void worldphysics$setEntity(final BlockEntity entity, final CallbackInfo ci) {
        final Within within = Within.of((Level) (Object) this);
        if (within != null) {
            within.entity(entity.getBlockPos(), entity);
            ci.cancel();
        }
    }

    @Inject(method = "removeBlockEntity", at = @At("HEAD"), cancellable = true)
    private void worldphysics$removeEntity(final BlockPos pos, final CallbackInfo ci) {
        final Within within = Within.of((Level) (Object) this);
        if (within != null) {
            within.entity(pos, null);
            ci.cancel();
        }
    }
}