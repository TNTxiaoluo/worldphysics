package dev.worldphysics.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dev.worldphysics.SlantedBlock;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Explosion;
import net.minecraft.world.level.ExplosionDamageCalculator;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import org.spongepowered.asm.mixin.Mixin;

import java.util.Optional;

@Mixin(ExplosionDamageCalculator.class)
abstract class ExplosionDamageCalculatorMixin {
    /** Cut obsidian is still obsidian. */
    @WrapMethod(method = "getBlockExplosionResistance")
    private Optional<Float> worldphysics$sourceResists(final Explosion explosion, final BlockGetter level, final BlockPos pos, final BlockState state, final FluidState fluid, final Operation<Optional<Float>> original) {
        return original.call(explosion, level, pos, SlantedBlock.behind(level, pos, state), fluid);
    }
}