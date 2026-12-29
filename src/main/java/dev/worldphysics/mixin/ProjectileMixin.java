package dev.worldphysics.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dev.worldphysics.Shooting;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.phys.BlockHitResult;
import org.spongepowered.asm.mixin.Mixin;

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
}