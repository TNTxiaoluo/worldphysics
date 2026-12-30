package dev.worldphysics.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import dev.worldphysics.Opening;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.HopperBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Hoppers and droppers find chests on the other side of the gap between the world and a structure. */
@Mixin(HopperBlockEntity.class)
abstract class HopperBlockEntityMixin {
    @ModifyReturnValue(method = "getContainerAt(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;DDD)Lnet/minecraft/world/Container;", at = @At("RETURN"))
    private static @Nullable Container worldphysics$beyond(final @Nullable Container found, final Level level, final BlockPos pos, final BlockState state, final double x, final double y, final double z) {
        return found == null && level instanceof ServerLevel ? Opening.at(level, new Vec3(x, y, z)) : found;
    }
}