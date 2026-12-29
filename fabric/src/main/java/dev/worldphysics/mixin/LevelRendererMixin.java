//#only >=26.1 && <26.2
package dev.worldphysics.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.blaze3d.vertex.PoseStack;
import dev.worldphysics.Cracks;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.block.dispatch.BlockStateModel;
import net.minecraft.client.renderer.state.level.BlockBreakingRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(LevelRenderer.class)
abstract class LevelRendererMixin {
    /** The cracks are drawn later, when nobody knows any more which block they belong to. What a cut block looks like depends on that. */
    @WrapOperation(method = "submitBlockDestroyAnimation", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/SubmitNodeCollector;submitBreakingBlockModel(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/block/dispatch/BlockStateModel;JI)V"))
    private void worldphysics$cracks(final SubmitNodeCollector collector, final PoseStack pose, final BlockStateModel model, final long seed, final int progress, final Operation<Void> original,
                                     @Local final BlockBreakingRenderState state) {
        original.call(collector, pose, Cracks.known(model, state.blockPos(), state.blockState()), seed, progress);
    }
}
