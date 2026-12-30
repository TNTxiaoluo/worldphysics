package dev.worldphysics;

import com.google.common.collect.MapMaker;
import net.minecraft.block.Block;
import net.minecraft.block.BlockAnvil;
import net.minecraft.block.BlockCactus;
import net.minecraft.block.BlockCake;
import net.minecraft.block.BlockCarpet;
import net.minecraft.block.BlockFalling;
import net.minecraft.block.BlockFlowerPot;
import net.minecraft.block.BlockGlowstone;
import net.minecraft.block.BlockHay;
import net.minecraft.block.BlockHugeMushroom;
import net.minecraft.block.BlockIce;
import net.minecraft.block.BlockLeaves;
import net.minecraft.block.BlockLilyPad;
import net.minecraft.block.BlockLog;
import net.minecraft.block.BlockMelon;
import net.minecraft.block.BlockObserver;
import net.minecraft.block.BlockObsidian;
import net.minecraft.block.BlockPackedIce;
import net.minecraft.block.BlockPistonMoving;
import net.minecraft.block.BlockPortal;
import net.minecraft.block.BlockPumpkin;
import net.minecraft.block.BlockRedstoneLight;
import net.minecraft.block.BlockSeaLantern;
import net.minecraft.block.BlockShulkerBox;
import net.minecraft.block.BlockSnow;
import net.minecraft.block.BlockSnowBlock;
import net.minecraft.block.BlockSponge;
import net.minecraft.block.BlockStone;
import net.minecraft.block.BlockTNT;
import net.minecraft.block.BlockWeb;
import net.minecraft.block.material.Material;
import net.minecraft.block.state.IBlockState;
import net.minecraft.init.Blocks;
import net.minecraft.init.Items;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import net.minecraftforge.oredict.OreDictionary;

import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/** What the physics want to know about a block, whatever mod it comes from. Worked out once for each state. */
final class Kind {
    enum Tool {
        NONE, AXE, PICKAXE, SHOVEL
    }

    private static final Map<IBlockState, Kind> ALL = new MapMaker().weakKeys().makeMap();

    final boolean air, liquid, water, lava;
    /** Any leaves, and those that belong to a tree. */
    final boolean leaf, natural;
    /** Trunks, cut ones too. */
    final boolean log;
    /** Nobody can break them, but makers of maps hide them in walls, and a wall does not hang on them. */
    final boolean machine;
    final boolean glass, ice, strong, fragile, falling, anchor, floats, whole, storage;
    final Tool tool;
    /** Compared to water. */
    final double density;
    /** As the game counts, less than 0 for bedrock and the like. */
    final float hardness;
    private Boolean solid;

    static Kind of(final IBlockState state) {
        Kind kind = ALL.get(state);
        if (kind == null) {
            kind = new Kind(state);
            ALL.put(state, kind);
        }
        return kind;
    }

    private Kind(final IBlockState state) {
        final Block block = state.getBlock();
        final Material material = state.getMaterial();
        final Set<String> names = names(state);
        final boolean cut = block instanceof SlantedBlock;
        this.air = material == Material.AIR;
        this.liquid = material.isLiquid();
        this.water = material == Material.WATER;
        this.lava = material == Material.LAVA;
        this.leaf = block instanceof BlockLeaves || material == Material.LEAVES;
        this.natural = block instanceof BlockLeaves && (!state.getPropertyKeys().contains(BlockLeaves.DECAYABLE) || state.getValue(BlockLeaves.DECAYABLE));
        this.log = cut ? ((SlantedBlock) block).log : block instanceof BlockLog || names.contains("logWood");
        this.glass = names.contains("blockGlass") || names.contains("paneGlass") || material == Material.GLASS && !(block instanceof BlockGlowstone || block instanceof BlockSeaLantern);
        this.ice = block instanceof BlockIce || block instanceof BlockPackedIce;
        final boolean metal = block == Blocks.IRON_BLOCK || block == Blocks.GOLD_BLOCK || block == Blocks.DIAMOND_BLOCK || block == Blocks.EMERALD_BLOCK;
        this.strong = metal || block instanceof BlockObsidian || block == Blocks.IRON_BARS || block instanceof BlockAnvil || block instanceof BlockHugeMushroom;
        this.fragile = this.glass || block instanceof BlockIce || block instanceof BlockGlowstone || block instanceof BlockSeaLantern || block instanceof BlockRedstoneLight || block instanceof BlockMelon
                || block instanceof BlockPumpkin || block instanceof BlockCactus || block instanceof BlockFlowerPot || block instanceof BlockCake;
        this.falling = block instanceof BlockFalling;
        this.floats = this.ice || block instanceof BlockLilyPad;
        this.whole = this.ice && block != Blocks.PACKED_ICE || block instanceof BlockTNT || block instanceof BlockObserver || this.leaf || block instanceof BlockShulkerBox;
        this.tool = tool(state, block, material);
        boolean stored = false, rock = block instanceof BlockStone || block instanceof BlockObsidian || block == Blocks.COBBLESTONE || block == Blocks.MOSSY_COBBLESTONE || block == Blocks.BONE_BLOCK;
        for (final String name : names) {
            stored |= name.startsWith("block") && !name.startsWith("blockGlass");
            rock |= name.startsWith("stone") || name.startsWith("cobblestone") || name.equals("obsidian");
        }
        this.storage = stored && this.tool == Tool.PICKAXE;
        float hard = 1;
        try {
            hard = state.getBlockHardness(null, BlockPos.ORIGIN);
        } catch (final RuntimeException e) {
            // it wants to know where it is
        }
        this.hardness = hard;
        this.machine = block instanceof net.minecraft.block.BlockCommandBlock || block instanceof net.minecraft.block.BlockStructure;
        this.anchor = hard < 0 && !this.machine || block instanceof BlockPistonMoving || block instanceof BlockPortal;
        this.density = metal || block instanceof BlockAnvil ? 4 : rock ? 2
                : this.log || names.contains("plankWood") || block instanceof BlockHugeMushroom || block == Blocks.NETHER_WART_BLOCK || block instanceof BlockMelon || block instanceof BlockPumpkin ? 0.5
                : this.leaf || material == Material.CLOTH || block instanceof BlockCarpet || block instanceof BlockHay || block instanceof BlockSponge || block instanceof BlockWeb
                || block instanceof BlockSnow || block instanceof BlockSnowBlock ? 0.25
                : this.storage ? 4 : this.tool == Tool.AXE ? 0.5 : 1;
    }

    private static Tool tool(final IBlockState state, final Block block, final Material material) {
        final String tool = block.getHarvestTool(state);
        if ("axe".equals(tool) || material == Material.WOOD || material == Material.GOURD) {
            return Tool.AXE;
        }
        if ("shovel".equals(tool) || material == Material.GROUND || material == Material.GRASS || material == Material.SAND || material == Material.CLAY
                || material == Material.SNOW || material == Material.CRAFTED_SNOW) {
            return Tool.SHOVEL;
        }
        return "pickaxe".equals(tool) || material == Material.ROCK || material == Material.IRON || material == Material.ANVIL || material == Material.PISTON ? Tool.PICKAXE : Tool.NONE;
    }

    /** What the block is called in the dictionary that all mods share. */
    private static Set<String> names(final IBlockState state) {
        final Set<String> names = new HashSet<>();
        try {
            final Item item = Item.getItemFromBlock(state.getBlock());
            if (item != Items.AIR) {
                for (final int id : OreDictionary.getOreIDs(new ItemStack(item, 1, item.getHasSubtypes() ? state.getBlock().damageDropped(state) : 0))) {
                    names.add(OreDictionary.getOreName(id));
                }
            }
        } catch (final RuntimeException e) {
            WorldPhysics.LOGGER.debug("{} has no usual item", state, e);
        }
        return names;
    }

    /** Blocks that carry load: anything solid except the leaves of trees. */
    boolean carries(final World world, final BlockPos pos, final IBlockState state) {
        if (this.air || this.natural || this.liquid) {
            return false;
        }
        if (this.solid == null) {
            // The answer hardly ever depends on the place.
            this.solid = !Shapes.of(world, pos, state).isEmpty();
        }
        return this.solid;
    }
}
