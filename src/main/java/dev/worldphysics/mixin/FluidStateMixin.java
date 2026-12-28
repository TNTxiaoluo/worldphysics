package dev.worldphysics.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dev.worldphysics.NaturalChanges;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.material.FluidState;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(FluidState.class)
abstract class FluidStateMixin {
    @WrapMethod(method = "tick")
    private void worldphysics$markNatural(final Level level, final BlockPos pos, final Operation<Void> original) {
        if (level.isClientSide) {
            original.call(level, pos);
            return;
        }
        NaturalChanges.begin();
        try {
            original.call(level, pos);
        } finally {
            NaturalChanges.end();
        }
    }
}