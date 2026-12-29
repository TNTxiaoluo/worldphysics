package dev.worldphysics.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dev.worldphysics.NaturalChanges;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(FluidState.class)
abstract class FluidStateMixin {
    @WrapMethod(method = "tick")
    private void worldphysics$markNatural(final ServerLevel level, final BlockPos pos, final BlockState state, final Operation<Void> original) {
        NaturalChanges.begin();
        try {
            original.call(level, pos, state);
        } finally {
            NaturalChanges.end();
        }
    }
}