package dev.worldphysics.testmixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.gametest.framework.GameTestServer;
import net.minecraft.util.RandomSource;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Tests normally run millions of blocks away, where the physics engine can only resolve whole blocks. */
@Mixin(GameTestServer.class)
abstract class GameTestServerMixin {
    @WrapOperation(method = "startTests", at = @At(value = "INVOKE", target = "Lnet/minecraft/util/RandomSource;nextIntBetweenInclusive(II)I"))
    private int worldphysics$stayNearOrigin(final RandomSource random, final int min, final int max, final Operation<Integer> original) {
        return 100;
    }
}