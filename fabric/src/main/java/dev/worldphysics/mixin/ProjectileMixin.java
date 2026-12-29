package dev.worldphysics.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import dev.worldphysics.Shooting;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(Projectile.class)
abstract class ProjectileMixin {
    @WrapMethod(method = "onHitBlock")
    private void worldphysics$hit(final BlockHitResult hit, final Operation<Void> original) {
        if (hit instanceof final Shooting.StructureHit structure) {
            Shooting.hit((Projectile) (Object) this, structure);
        } else {
            original.call(hit);
        }
    }

    //#if >=26.3
    /** Where a structure is, the world itself is empty. */
    @WrapOperation(method = "hitTargetOrDeflectSelf", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/block/state/BlockState;isAir()Z"))
    private boolean worldphysics$notAir(final BlockState state, final Operation<Boolean> original, @Local(argsOnly = true) final HitResult hit) {
        return !(hit instanceof Shooting.StructureHit) && original.call(state);
    }
    //#endif
}