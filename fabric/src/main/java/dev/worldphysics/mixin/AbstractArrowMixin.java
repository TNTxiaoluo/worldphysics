package dev.worldphysics.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.worldphysics.Shooting;
import net.minecraft.world.entity.projectile.arrow.AbstractArrow;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(AbstractArrow.class)
abstract class AbstractArrowMixin {
    @Shadow
    private @Nullable BlockState lastState;
    @Unique
    private Shooting.@Nullable Stuck worldphysics$stuck;

    @Shadow
    protected abstract boolean isInGround();

    @Shadow
    protected abstract void setInGround(boolean inGround);

    @WrapOperation(method = "tick", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/Level;clipIncludingBorder(Lnet/minecraft/world/level/ClipContext;)Lnet/minecraft/world/phys/BlockHitResult;"))
    private BlockHitResult worldphysics$clip(final Level level, final ClipContext way, final Operation<BlockHitResult> original) {
        return Shooting.clip(level, way, original.call(level, way));
    }

    @WrapMethod(method = "tick")
    private void worldphysics$follow(final Operation<Void> original) {
        final AbstractArrow self = (AbstractArrow) (Object) this;
        if (!this.isInGround()) {
            this.worldphysics$stuck = null;
        } else if (this.worldphysics$stuck != null && this.worldphysics$stuck.holds(self)) {
            this.worldphysics$stuck.move(self);
        } else if (this.lastState != null && this.lastState.isAir()) {
            // The structure it was stuck in is gone, or the world was loaded again.
            this.worldphysics$stuck = null;
            this.setInGround(false);
        }
        original.call();
    }

    @WrapMethod(method = "onHitBlock")
    private void worldphysics$stick(final BlockHitResult hit, final Operation<Void> original) {
        original.call(hit);
        this.worldphysics$stuck = hit instanceof final Shooting.StructureHit structure ? Shooting.Stuck.of((AbstractArrow) (Object) this, structure) : null;
    }

    @WrapMethod(method = "shouldFall")
    private boolean worldphysics$stay(final Operation<Boolean> original) {
        return this.worldphysics$stuck == null && original.call();
    }
}