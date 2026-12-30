package dev.worldphysics;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiOptions;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.resources.I18n;
import net.minecraftforge.client.event.GuiScreenEvent;
import net.minecraftforge.common.config.ConfigElement;
import net.minecraftforge.common.config.Configuration;
import net.minecraftforge.fml.client.IModGuiFactory;
import net.minecraftforge.fml.client.config.GuiConfig;
import net.minecraftforge.fml.client.event.ConfigChangedEvent;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;

import java.util.Set;

/** Opens the settings of this mod from the options, and from the list of mods. */
public final class SettingsFactory implements IModGuiFactory {
    private static final int BUTTON = 0x5750;

    @Override
    public void initialize(final Minecraft mc) {
    }

    @Override
    public boolean hasConfigGui() {
        return true;
    }

    @Override
    public GuiScreen createConfigGui(final GuiScreen parent) {
        return new GuiConfig(parent, new ConfigElement(Config.file.getCategory(Configuration.CATEGORY_GENERAL)).getChildElements(), WorldPhysics.MOD_ID, false, false,
                I18n.format("worldphysics.configuration.title"));
    }

    @Override
    public Set<RuntimeOptionCategoryElement> runtimeGuiCategories() {
        return null;
    }

    /** Listens on the event bus. */
    static final class Button {
        @SubscribeEvent
        public void onOpen(final GuiScreenEvent.InitGuiEvent.Post event) {
            if (event.getGui() instanceof GuiOptions) {
                event.getButtonList().add(new GuiButton(BUTTON, event.getGui().width / 2 - 100, event.getGui().height / 6 + 144 - 6, I18n.format("worldphysics.options")));
            }
        }

        @SubscribeEvent
        public void onClick(final GuiScreenEvent.ActionPerformedEvent.Post event) {
            if (event.getGui() instanceof GuiOptions && event.getButton().id == BUTTON) {
                event.getGui().mc.displayGuiScreen(new SettingsFactory().createConfigGui(event.getGui()));
            }
        }

        @SubscribeEvent
        public void onChange(final ConfigChangedEvent.OnConfigChangedEvent event) {
            if (event.getModID().equals(WorldPhysics.MOD_ID)) {
                Config.read();
            }
        }
    }
}
