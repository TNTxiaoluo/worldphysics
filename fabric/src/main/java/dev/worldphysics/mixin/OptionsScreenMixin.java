package dev.worldphysics.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.worldphysics.SettingsButton;
import net.minecraft.client.gui.layouts.HeaderAndFooterLayout;
import net.minecraft.client.gui.layouts.LayoutElement;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.options.OptionsScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Puts the settings of this mod next to the "Done" button of the options. */
@Mixin(OptionsScreen.class)
abstract class OptionsScreenMixin {
    @WrapOperation(method = "init", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/gui/layouts/HeaderAndFooterLayout;addToFooter(Lnet/minecraft/client/gui/layouts/LayoutElement;)Lnet/minecraft/client/gui/layouts/LayoutElement;"))
    private LayoutElement worldphysics$addSettings(final HeaderAndFooterLayout layout, final LayoutElement done, final Operation<LayoutElement> original) {
        original.call(layout, SettingsButton.beside(done, (Screen) (Object) this));
        return done;
    }
}
