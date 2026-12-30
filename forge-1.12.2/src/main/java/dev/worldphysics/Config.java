package dev.worldphysics;

import net.minecraftforge.common.config.Configuration;
import net.minecraftforge.common.config.Property;

import java.io.File;

/** The settings, kept in config/worldphysics.cfg. */
public final class Config {
    static Configuration file;
    static boolean enabled = true, slantedChopping = true, slantedBlocks = true, loadLimits = true, fractures = true, chainCollapse = true;
    static double crushDamage = 1, strength = 1;
    static int maxBlocks = 20_000, maxStructures = 150, searchBudget = 40_000;

    private Config() {
    }

    static void open(final File path) {
        file = new Configuration(path);
        read();
    }

    static void read() {
        final String c = Configuration.CATEGORY_GENERAL;
        enabled = file.get(c, "enabled", true, "Master switch").getBoolean();
        slantedChopping = file.get(c, "slantedChopping", true, "Logs are chopped in slanted quarters, sneak to break them whole").getBoolean();
        slantedBlocks = file.get(c, "slantedBlocks", true, "The same for all other full blocks").getBoolean();
        crushDamage = file.get(c, "crushDamage", 1.0, "Multiplier for the damage done by falling structures, 0 turns it off", 0, 100).getDouble();
        loadLimits = file.get(c, "loadLimits", true, "Overhangs break when they are too long or carry too much").getBoolean();
        fractures = file.get(c, "fractures", true, "Structures break apart when they hit something hard enough").getBoolean();
        chainCollapse = file.get(c, "chainCollapse", true, "Large falling structures smash the walls they hit and can bring down other buildings").getBoolean();
        strength = file.get(c, "strength", 1.0, "Multiplier for the strength of all materials", 0.01, 1000).getDouble();
        maxBlocks = file.get(c, "maxBlocksPerStructure", 20_000, "Larger unsupported structures stay in place", 1, 100_000).getInt();
        maxStructures = file.get(c, "maxActiveStructures", 150, "No new structures are created above this count", 1, 5_000).getInt();
        searchBudget = file.get(c, "searchBudgetPerTick", 40_000, "Blocks inspected per dimension per tick; the rest waits", 1_000, 1_000_000).getInt();
        for (final Property property : file.getCategory(c).values()) {
            property.setLanguageKey(WorldPhysics.MOD_ID + ".configuration." + property.getName());
        }
        if (file.hasChanged()) {
            file.save();
        }
    }

    static void enable(final boolean on) {
        final Property property = file.get(Configuration.CATEGORY_GENERAL, "enabled", true);
        property.set(on);
        read();
    }
}