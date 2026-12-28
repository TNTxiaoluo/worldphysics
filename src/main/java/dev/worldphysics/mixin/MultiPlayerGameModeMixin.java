package dev.worldphysics.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.worldphysics.Chopping;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;

@Mixin(MultiPlayerGameMode.class)
abstract class MultiPlayerGameModeMixin {
    @Shadow
    private int destroyDelay;
    @Unique
    private boolean worldphysics$goOn;

    /** No pause between the quarters of one block, so mining it takes as long as ever. */
    @WrapMethod(method = "continueDestroyBlock")
    private boolean worldphysics$noPause(final BlockPos pos, final Direction face, final Operation<Boolean> original) {
        this.worldphysics$goOn = false;
        final boolean result = original.call(pos, face);
        if (this.worldphysics$goOn) {
            this.destroyDelay = 0;
        }
        return result;
    }

    @WrapOperation(method = "destroyBlock", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/block/state/BlockState;onDestroyedByPlayer(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/entity/player/Player;ZLnet/minecraft/world/level/material/FluidState;)Z"))
    private boolean worldphysics$chop(final BlockState state, final Level level, final BlockPos pos, final Player player, final boolean willHarvest, final FluidState fluid, final Operation<Boolean> original) {
        if (Chopping.chops(state, player, pos)) {
            Chopping.chop(level, pos, state, player, willHarvest);
            this.worldphysics$goOn = !player.hasInfiniteMaterials() && !level.getBlockState(pos).isAir();
            return false; // the block is still there, so no drops of the whole log
        }
        return original.call(state, level, pos, player, willHarvest, fluid);
    }
}
