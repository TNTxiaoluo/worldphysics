package dev.worldphysics.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dev.worldphysics.NaturalChanges;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.state.BlockBehaviour;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(BlockBehaviour.BlockStateBase.class)
abstract class BlockStateBaseMixin {
    @WrapMethod(method = "randomTick")
    private void worldphysics$markNatural(final ServerLevel level, final BlockPos pos, final RandomSource random, final Operation<Void> original) {
        NaturalChanges.begin();
        try {
            original.call(level, pos, random);
        } finally {
            NaturalChanges.end();
        }
    }
}