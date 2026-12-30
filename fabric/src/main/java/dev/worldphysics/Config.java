package dev.worldphysics;

import net.fabricmc.loader.api.FabricLoader;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

/** The settings, kept in config/worldphysics.toml: one "name = value" per line. */
public final class Config {
    static final List<Value<?>> ALL = new ArrayList<>();

    static final Value<Boolean> ENABLED = flag("enabled", true, "Master switch. 总开关");
    static final Value<Boolean> SLANTED_CHOPPING = flag("slantedChopping", true,
            "Logs are chopped in slanted quarters, sneak to break them whole. 斜着砍树，潜行时整格砍");
    static final Value<Boolean> SLANTED_BLOCKS = flag("slantedBlocks", true, "The same for all other full blocks. 其他完整方块也斜着砍");
    static final Value<Double> CRUSH_DAMAGE = number("crushDamage", 1.0, 0, 100,
            "Multiplier for the damage done by falling structures, 0 turns it off. 砸伤倍率，0 为关闭");
    static final Value<Boolean> LOAD_LIMITS = flag("loadLimits", true,
            "Overhangs break when they are too long or carry too much. 悬空太长或挂得太重就会断");
    static final Value<Boolean> FRACTURES = flag("fractures", true, "Structures break apart when they hit something hard enough. 摔得太重会裂开");
    static final Value<Boolean> CHAIN = flag("chainCollapse", true,
            "Large falling structures smash the walls they hit and can bring down other buildings. 大型倒塌物会撞坏旁边的建筑，也可能把它撞塌");
    static final Value<Double> STRENGTH = number("strength", 1.0, 0.01, 1000,
            "Multiplier for the strength of all materials. 所有材料的强度倍率，越大越结实");
    static final Value<Integer> MAX_BLOCKS = whole("maxBlocksPerStructure", 20_000, 1, 100_000,
            "Larger unsupported structures stay in place. 超过这个方块数的悬空结构不会掉落");
    static final Value<Integer> MAX_STRUCTURES = whole("maxActiveStructures", 150, 1, 5_000,
            "No new structures are created above this count. 同时存在的物理结构上限");
    static final Value<Integer> SEARCH_BUDGET = whole("searchBudgetPerTick", 40_000, 1_000, 1_000_000,
            "Blocks inspected per dimension per tick; the rest waits. 每个维度每刻最多检查的方块数");

    private Config() {
    }

    private static Value<Boolean> flag(final String name, final boolean standard, final String comment) {
        return new Value<>(name, comment, standard, 0, 1, text -> switch (text) {
            case "true" -> true;
            case "false" -> false;
            default -> null;
        });
    }

    private static Value<Double> number(final String name, final double standard, final double min, final double max, final String comment) {
        return new Value<>(name, comment + " (" + min + " - " + max + ")", standard, min, max, text -> {
            final double value = Double.parseDouble(text);
            return Double.isNaN(value) ? null : Math.clamp(value, min, max);
        });
    }

    private static Value<Integer> whole(final String name, final int standard, final int min, final int max, final String comment) {
        return new Value<>(name, comment + " (" + min + " - " + max + ")", standard, min, max,
                text -> Math.clamp(Math.round(Double.parseDouble(text)), min, max));
    }

    private static Path file() {
        return FabricLoader.getInstance().getConfigDir().resolve(WorldPhysics.MOD_ID + ".toml");
    }

    static void load() {
        if (Files.exists(file())) {
            try {
                for (final String line : Files.readAllLines(file())) {
                    final int split = line.indexOf('=');
                    if (split > 0 && !line.stripLeading().startsWith("#")) {
                        read(line.substring(0, split).strip(), line.substring(split + 1).strip());
                    }
                }
            } catch (final IOException e) {
                WorldPhysics.LOGGER.error("Could not read the settings, using the defaults", e);
                return; // leave the file alone, somebody may want to look at it
            }
        }
        save();
    }

    private static void read(final String name, final String text) {
        for (final Value<?> value : ALL) {
            if (value == MAX_BLOCKS && text.equals("8192")) {
                continue; // the default of older versions, too little for a tower
            }
            if (value.name.equals(name) && !value.parse(text)) {
                WorldPhysics.LOGGER.warn("Setting {} cannot be {}, using {}", name, text, value.get());
            }
        }
    }

    static synchronized void save() {
        final List<String> lines = new ArrayList<>();
        for (final Value<?> value : ALL) {
            lines.add("# " + value.comment);
            lines.add(value.name + " = " + value.get());
        }
        try {
            Files.createDirectories(file().getParent());
            Files.write(file(), lines);
        } catch (final IOException e) {
            WorldPhysics.LOGGER.error("Could not save the settings", e);
        }
    }

    /** One setting. The game and the settings screen run on different threads. */
    static final class Value<T> {
        final String name;
        final T standard;
        final double min, max;
        private final String comment;
        private final Function<String, @Nullable T> parser;
        private volatile T value;

        private Value(final String name, final String comment, final T standard, final double min, final double max, final Function<String, @Nullable T> parser) {
            this.name = name;
            this.min = min;
            this.max = max;
            this.comment = comment;
            this.standard = standard;
            this.parser = parser;
            this.value = standard;
            ALL.add(this);
        }

        T get() {
            return this.value;
        }

        void set(final T newValue) {
            this.value = newValue;
        }

        void reset() {
            this.value = this.standard;
        }

        /** @return whether the text made sense; numbers outside of the range are moved to its end */
        boolean parse(final String text) {
            try {
                final T parsed = this.parser.apply(text);
                if (parsed != null) {
                    this.value = parsed;
                }
                return parsed != null;
            } catch (final NumberFormatException e) {
                return false;
            }
        }
    }
}