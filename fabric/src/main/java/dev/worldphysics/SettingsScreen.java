package dev.worldphysics;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.layouts.LinearLayout;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.options.OptionsSubScreen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;

import java.math.BigDecimal;
import java.math.MathContext;
import java.util.ArrayList;
import java.util.List;

/** All settings of this mod on one page. */
final class SettingsScreen extends OptionsSubScreen {
    private static final int WIDTH = 150, HEIGHT = 20;

    SettingsScreen(final Screen parent) {
        super(parent, Minecraft.getInstance().options, Component.translatable("worldphysics.configuration.title"));
    }

    private static Component name(final Config.Value<?> value) {
        return Component.translatable("worldphysics.configuration." + value.name);
    }

    private static Tooltip tooltip(final Config.Value<?> value) {
        return Tooltip.create(Component.translatable("worldphysics.configuration." + value.name + ".tooltip"));
    }

    @Override
    protected void addOptions() {
        final List<AbstractWidget> widgets = new ArrayList<>();
        for (final Config.Value<?> value : Config.ALL) {
            widgets.add(value.standard instanceof Boolean ? flag(value) : new Slider(value));
        }
        this.list.addSmall(widgets);
    }

    @SuppressWarnings("unchecked")
    private static AbstractWidget flag(final Config.Value<?> value) {
        final Config.Value<Boolean> flag = (Config.Value<Boolean>) value;
        return CycleButton.onOffBuilder(flag.get()).withTooltip(on -> tooltip(flag)).create(0, 0, WIDTH, HEIGHT, name(flag), (button, on) -> flag.set(on));
    }

    @Override
    protected void addFooter() {
        final LinearLayout row = this.layout.addToFooter(LinearLayout.horizontal().spacing(8));
        row.addChild(Button.builder(Component.translatable("worldphysics.configuration.reset"), button -> {
            Config.ALL.forEach(Config.Value::reset);
            this.rebuildWidgets();
        }).width(WIDTH).build());
        row.addChild(Button.builder(CommonComponents.GUI_DONE, button -> this.onClose()).width(WIDTH).build());
    }

    @Override
    public void removed() {
        Config.save();
    }

    /** The ranges are wide, so every step to the right multiplies the value. */
    private static final class Slider extends AbstractSliderButton {
        /** What the slider starts with if zero is possible too, compared to the greatest value. */
        private static final double LEAST = 0.001;
        private final Config.Value<?> setting;

        Slider(final Config.Value<?> setting) {
            super(0, 0, WIDTH, HEIGHT, Component.empty(), 0);
            this.setting = setting;
            final double value = ((Number) setting.get()).doubleValue();
            this.value = value < least(setting) ? 0 : Math.clamp(Math.log(value / least(setting)) / Math.log(setting.max / least(setting)), 0, 1);
            this.setTooltip(tooltip(setting));
            this.updateMessage();
        }

        private static double least(final Config.Value<?> setting) {
            return setting.min > 0 ? setting.min : setting.max * LEAST;
        }

        @Override
        protected void updateMessage() {
            this.setMessage(Component.translatable("options.generic_value", name(this.setting), String.valueOf(this.setting.get())));
        }

        @Override
        protected void applyValue() {
            final double value = this.value <= 0 ? this.setting.min : least(this.setting) * Math.pow(this.setting.max / least(this.setting), this.value);
            this.setting.parse(new BigDecimal(value).round(new MathContext(2)).toPlainString());
        }
    }
}