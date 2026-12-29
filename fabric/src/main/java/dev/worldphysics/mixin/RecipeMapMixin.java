package dev.worldphysics.mixin;

import com.google.common.collect.ImmutableMap;
import com.google.common.collect.ImmutableMultimap;
import com.llamalad7.mixinextras.sugar.Local;
import dev.worldphysics.QuarterRecipes;
import net.minecraft.core.HolderLookup;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeMap;
import net.minecraft.world.item.crafting.RecipeType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(RecipeMap.class)
abstract class RecipeMapMixin {
    //#if >=26.3
    @Inject(method = "create", at = @At(value = "INVOKE", target = "Ljava/util/stream/Stream;forEach(Ljava/util/function/Consumer;)V", shift = At.Shift.AFTER))
    private static void worldphysics$addQuarters(final HolderLookup<Recipe<?>> recipes, final CallbackInfoReturnable<RecipeMap> cir,
    //#else
    //$$ @Inject(method = "create", at = @At(value = "INVOKE", target = "Lcom/google/common/collect/ImmutableMultimap$Builder;build()Lcom/google/common/collect/ImmutableMultimap;"))
    //$$ private static void worldphysics$addQuarters(final Iterable<RecipeHolder<?>> recipes, final CallbackInfoReturnable<RecipeMap> cir,
    //#endif
                                                 @Local final ImmutableMultimap.Builder<RecipeType<?>, RecipeHolder<?>> byType,
                                                 @Local final ImmutableMap.Builder<ResourceKey<Recipe<?>>, RecipeHolder<?>> byKey) {
        QuarterRecipes.addTo(byType, byKey);
    }
}