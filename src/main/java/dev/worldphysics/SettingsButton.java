package dev.worldphysics;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.layouts.LayoutElement;
import net.minecraft.client.gui.layouts.LinearLayout;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.client.gui.ConfigurationScreen;
import net.neoforged.neoforge.client.gui.IConfigScreenFactory;

/** Opens the settings of this mod from the options, and from the list of mods. Client only. */
public final class SettingsButton {
    private SettingsButton() {
    }

    static void register(final ModContainer container) {
        container.registerExtensionPoint(IConfigScreenFactory.class, ConfigurationScreen::new);
    }

    public static LayoutElement beside(final LayoutElement done, final Screen parent) {
        if (done instanceof final AbstractWidget button) {
            button.setWidth(Button.DEFAULT_WIDTH);
        }
        final LinearLayout row = LinearLayout.horizontal().spacing(8);
        row.addChild(Button.builder(Component.translatable("worldphysics.options"), b -> Minecraft.getInstance().setScreen(open(parent))).width(Button.DEFAULT_WIDTH).build());
        row.addChild(done);
        return row;
    }

    static Screen open(final Screen parent) {
        return new ConfigurationScreen(ModList.get().getModContainerById(WorldPhysics.MOD_ID).orElseThrow(), parent);
    }
}
