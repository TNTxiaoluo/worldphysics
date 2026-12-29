package dev.worldphysics.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.worldphysics.QuarterRecipes;
import net.minecraft.core.Holder;
import net.minecraft.world.entity.player.StackedItemContents;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** The recipe book only looks at kinds of items. Quarters of different blocks are the same item, so tell them apart here. */
@Mixin(StackedItemContents.class)
abstract class StackedItemContentsMixin {
    //#if >=26.1
    @WrapOperation(method = "accountStack(Lnet/minecraft/world/item/ItemStack;I)V", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/item/ItemStack;typeHolder()Lnet/minecraft/core/Holder;"))
    //#else
    //$$ @WrapOperation(method = "accountStack(Lnet/minecraft/world/item/ItemStack;I)V", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/item/ItemStack;getItemHolder()Lnet/minecraft/core/Holder;"))
    //#endif
    private Holder<Item> worldphysics$quarterOf(final ItemStack stack, final Operation<Holder<Item>> original) {
        return QuarterRecipes.kind(stack, original.call(stack));
    }
}