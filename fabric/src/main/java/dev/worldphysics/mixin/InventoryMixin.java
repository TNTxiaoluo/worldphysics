package dev.worldphysics.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.worldphysics.QuarterRecipes;
import net.minecraft.core.Holder;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(Inventory.class)
abstract class InventoryMixin {
    @WrapOperation(method = "findSlotMatchingCraftingIngredient", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/item/ItemStack;is(Lnet/minecraft/core/Holder;)Z"))
    private boolean worldphysics$rightQuarter(final ItemStack stack, final Holder<Item> wanted, final Operation<Boolean> original) {
        return QuarterRecipes.matches(stack, wanted, original.call(stack, wanted));
    }
}