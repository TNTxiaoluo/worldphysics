package dev.worldphysics.mixin;

import dev.worldphysics.StackingIndex;
import net.minecraft.world.entity.player.StackedContents;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** The recipe book only looks at item types. Quarters of different blocks are the same type, so tell them apart here. */
@Mixin(StackedContents.class)
abstract class StackedContentsMixin {
    @Inject(method = "getStackingIndex", at = @At("HEAD"), cancellable = true)
    private static void worldphysics$indexQuarter(final ItemStack stack, final CallbackInfoReturnable<Integer> cir) {
        final int index = StackingIndex.of(stack);
        if (index != 0) {
            cir.setReturnValue(index);
        }
    }

    @Inject(method = "fromStackingIndex", at = @At("HEAD"), cancellable = true)
    private static void worldphysics$quarterOf(final int index, final CallbackInfoReturnable<ItemStack> cir) {
        if ((index & StackingIndex.QUARTER) != 0) {
            cir.setReturnValue(StackingIndex.toStack(index));
        }
    }
}
