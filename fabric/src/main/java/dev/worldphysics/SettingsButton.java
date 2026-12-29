package dev.worldphysics;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.layouts.LayoutElement;
import net.minecraft.client.gui.layouts.LinearLayout;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/** Opens the settings of this mod from the options. Client only. */
public final class SettingsButton {
    private SettingsButton() {
    }

    public static LayoutElement beside(final LayoutElement done, final Screen parent) {
        if (done instanceof final AbstractWidget button) {
            button.setWidth(Button.DEFAULT_WIDTH);
        }
        final LinearLayout row = LinearLayout.horizontal().spacing(8);
        row.addChild(Button.builder(Component.translatable("worldphysics.options"), b -> Minecraft.getInstance().gui.setScreen(new SettingsScreen(parent))).width(Button.DEFAULT_WIDTH).build());
        row.addChild(done);
        return row;
    }
}