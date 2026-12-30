package dev.worldphysics;

import net.neoforged.neoforge.common.ModConfigSpec;

public final class Config {
    static final ModConfigSpec SPEC;
    static final ModConfigSpec.BooleanValue ENABLED;
    static final ModConfigSpec.BooleanValue SLANTED_CHOPPING;
    static final ModConfigSpec.BooleanValue SLANTED_BLOCKS;
    static final ModConfigSpec.DoubleValue CRUSH_DAMAGE;
    static final ModConfigSpec.BooleanValue LOAD_LIMITS;
    static final ModConfigSpec.BooleanValue FRACTURES;
    static final ModConfigSpec.BooleanValue CHAIN;
    static final ModConfigSpec.DoubleValue STRENGTH;
    static final ModConfigSpec.IntValue MAX_BLOCKS;
    static final ModConfigSpec.IntValue MAX_STRUCTURES;
    static final ModConfigSpec.IntValue SEARCH_BUDGET;

    static {
        final ModConfigSpec.Builder b = new ModConfigSpec.Builder();
        ENABLED = b.comment("Master switch. 总开关").define("enabled", true);
        SLANTED_CHOPPING = b.comment("Logs are chopped in slanted quarters, sneak to break them whole. 斜着砍树，潜行时整格砍").define("slantedChopping", true);
        SLANTED_BLOCKS = b.comment("The same for all other full blocks. 其他完整方块也斜着砍").define("slantedBlocks", true);
        CRUSH_DAMAGE = b.comment("Multiplier for the damage done by falling structures, 0 turns it off. 砸伤倍率，0 为关闭")
                .defineInRange("crushDamage", 1.0, 0, 100);
        LOAD_LIMITS = b.comment("Overhangs break when they are too long or carry too much. 悬空太长或挂得太重就会断").define("loadLimits", true);
        FRACTURES = b.comment("Structures break apart when they hit something hard enough. 摔得太重会裂开").define("fractures", true);
        CHAIN = b.comment("Large falling structures smash the walls they hit and can bring down other buildings. 大型倒塌物会撞坏旁边的建筑，也可能把它撞塌").define("chainCollapse", true);
        STRENGTH = b.comment("Multiplier for the strength of all materials. 所有材料的强度倍率，越大越结实").defineInRange("strength", 1.0, 0.01, 1000);
        MAX_BLOCKS = b.comment("Larger unsupported structures stay in place. 超过这个方块数的悬空结构不会掉落")
                .defineInRange("maxBlocksPerStructure", 20_000, 1, 100_000);
        MAX_STRUCTURES = b.comment("No new structures are created above this count. 同时存在的物理结构上限")
                .defineInRange("maxActiveStructures", 150, 1, 5_000);
        SEARCH_BUDGET = b.comment("Blocks inspected per dimension per tick; the rest waits. 每个维度每刻最多检查的方块数")
                .defineInRange("searchBudgetPerTick", 40_000, 1_000, 1_000_000);
        SPEC = b.build();
    }

    private Config() {
    }
}