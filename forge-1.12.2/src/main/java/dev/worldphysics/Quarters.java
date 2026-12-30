package dev.worldphysics;

import net.minecraft.block.Block;
import net.minecraft.block.BlockNewLog;
import net.minecraft.block.BlockOldLog;
import net.minecraft.block.BlockPlanks;
import net.minecraft.block.state.IBlockState;
import net.minecraft.creativetab.CreativeTabs;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.init.Blocks;
import net.minecraft.init.Items;
import net.minecraft.inventory.InventoryCrafting;
import net.minecraft.item.Item;
import net.minecraft.item.ItemBlock;
import net.minecraft.item.ItemStack;
import net.minecraft.item.crafting.IRecipe;
import net.minecraft.item.crafting.Ingredient;
import net.minecraft.item.crafting.ShapelessRecipes;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.EnumActionResult;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.EnumHand;
import net.minecraft.util.NonNullList;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import net.minecraftforge.event.RegistryEvent;
import net.minecraftforge.fml.common.eventhandler.EventPriority;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;
import net.minecraftforge.fml.common.registry.ForgeRegistries;
import net.minecraftforge.fml.common.registry.GameRegistry;
import net.minecraftforge.registries.IForgeRegistryEntry;

import java.util.ArrayList;
import java.util.List;

/** Quarters of blocks: one item stands in for all of them. Four of the same kind make a block again. */
public final class Quarters {
    static final Item PIECE = new Quarter();
    /** Marks quarters among the numbers the recipe book uses for items. */
    private static final int QUARTER = 1 << 31;

    Quarters() {
    }

    private static final class Quarter extends Item {
        Quarter() {
            this.setRegistryName(WorldPhysics.MOD_ID, "quarter_block");
            this.setTranslationKey(WorldPhysics.MOD_ID + ".quarter_block");
            this.setCreativeTab(CreativeTabs.MATERIALS);
        }

        @Override
        public EnumActionResult onItemUse(final EntityPlayer player, final World world, final BlockPos pos, final EnumHand hand, final EnumFacing face, final float x, final float y, final float z) {
            return Placing.quarter(player, world, pos, hand, face, whole(player.getHeldItem(hand)));
        }

        @Override
        @SuppressWarnings("deprecation")
        public String getItemStackDisplayName(final ItemStack stack) {
            return net.minecraft.util.text.translation.I18n.translateToLocalFormatted(this.getTranslationKey() + ".name", whole(stack).getDisplayName());
        }

        @Override
        public void getSubItems(final CreativeTabs tab, final NonNullList<ItemStack> items) {
            if (this.isInCreativeTab(tab)) {
                for (final BlockPlanks.EnumType wood : BlockPlanks.EnumType.values()) {
                    items.add(of(Drops.whole(wood.getMetadata() < 4 ? Blocks.LOG.getDefaultState().withProperty(BlockOldLog.VARIANT, wood)
                            : Blocks.LOG2.getDefaultState().withProperty(BlockNewLog.VARIANT, wood))));
                }
            }
        }
    }

    static ItemStack of(final ItemStack whole) {
        if (whole.isEmpty()) {
            return ItemStack.EMPTY;
        }
        final ItemStack piece = new ItemStack(PIECE);
        final NBTTagCompound tag = new NBTTagCompound();
        tag.setString("of", whole.getItem().getRegistryName().toString());
        tag.setInteger("meta", whole.getMetadata());
        piece.setTagCompound(tag);
        return piece;
    }

    /** @return a quarter of what a block drops, or nothing unless it drops exactly one whole block */
    static ItemStack ofDrops(final List<ItemStack> drops) {
        if (drops.size() != 1 || drops.get(0).getCount() != 1 || !(drops.get(0).getItem() instanceof ItemBlock) || drops.get(0).hasTagCompound()) {
            return ItemStack.EMPTY;
        }
        return of(drops.get(0));
    }

    public static ItemStack whole(final ItemStack piece) {
        final NBTTagCompound tag = piece.getTagCompound();
        final Item item = tag == null ? null : Item.getByNameOrId(tag.getString("of"));
        return item == null || item == Items.AIR ? new ItemStack(Blocks.STONE) : new ItemStack(item, 1, tag.getInteger("meta"));
    }

    /** The block that a block item stands for, or null. */
    @SuppressWarnings("deprecation")
    public static IBlockState block(final ItemStack whole) {
        if (!(whole.getItem() instanceof ItemBlock)) {
            return null;
        }
        try {
            return ((ItemBlock) whole.getItem()).getBlock().getStateFromMeta(whole.getItem().getMetadata(whole.getMetadata()));
        } catch (final RuntimeException e) {
            return ((ItemBlock) whole.getItem()).getBlock().getDefaultState();
        }
    }

    static boolean same(final ItemStack a, final ItemStack b) {
        return a.getItem() == b.getItem() && a.getMetadata() == b.getMetadata();
    }

    @SubscribeEvent
    public void blocks(final RegistryEvent.Register<Block> event) {
        SlantedBlock.ALL.forEach(event.getRegistry()::register);
        GameRegistry.registerTileEntity(SlantedEntity.class, new ResourceLocation(WorldPhysics.MOD_ID, "slanted_block"));
    }

    @SubscribeEvent
    public void items(final RegistryEvent.Register<Item> event) {
        event.getRegistry().register(PIECE);
    }

    /** One recipe for every full block, so that the recipe book can show them. Late, so that the blocks of all mods are there. */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public void recipes(final RegistryEvent.Register<IRecipe> event) {
        event.getRegistry().register(new Any().setRegistryName(WorldPhysics.MOD_ID, "quarter_block"));
        for (final Item item : new ArrayList<>(ForgeRegistries.ITEMS.getValuesCollection())) {
            if (!(item instanceof ItemBlock)) {
                continue;
            }
            final NonNullList<ItemStack> kinds = NonNullList.create();
            try {
                item.getSubItems(CreativeTabs.SEARCH, kinds);
            } catch (final RuntimeException e) {
                WorldPhysics.LOGGER.debug("{} has no list of its kinds", item, e);
            }
            for (final ItemStack whole : kinds) {
                if (whole.hasTagCompound() || !isFull(whole) || event.getRegistry().containsKey(id(whole))) {
                    continue;
                }
                final Ingredient quarter = new Same(of(whole));
                event.getRegistry().register(new ShapelessRecipes("", new ItemStack(whole.getItem(), 1, whole.getMetadata()), NonNullList.from(Ingredient.EMPTY, quarter, quarter, quarter, quarter)).setRegistryName(id(whole)));
            }
        }
    }

    static ResourceLocation id(final ItemStack whole) {
        final ResourceLocation item = whole.getItem().getRegistryName();
        return new ResourceLocation(WorldPhysics.MOD_ID, "quarters/" + item.getNamespace() + "/" + item.getPath() + "/" + whole.getMetadata());
    }

    private static boolean isFull(final ItemStack whole) {
        try {
            final IBlockState state = block(whole);
            return state != null && SlantedBlock.canBe(state, null, BlockPos.ORIGIN);
        } catch (final RuntimeException e) {
            return false; // some blocks only know their shape inside a world
        }
    }

    /** Quarters of different blocks are the same item, so a recipe has to look at what they are quarters of. */
    private static final class Same extends Ingredient {
        private final ItemStack piece;

        Same(final ItemStack piece) {
            super(piece);
            this.piece = piece;
        }

        @Override
        public boolean apply(final ItemStack stack) {
            return stack != null && stack.getItem() == PIECE && Quarters.same(whole(stack), whole(this.piece));
        }

        @Override
        public boolean isSimple() {
            return false;
        }
    }

    /** Four quarters of the same block, in any arrangement: also for blocks that are not on any list. */
    private static final class Any extends IForgeRegistryEntry.Impl<IRecipe> implements IRecipe {
        @Override
        public boolean matches(final InventoryCrafting grid, final World world) {
            return !this.getCraftingResult(grid).isEmpty();
        }

        @Override
        public ItemStack getCraftingResult(final InventoryCrafting grid) {
            ItemStack whole = ItemStack.EMPTY;
            int count = 0;
            for (int i = 0; i < grid.getSizeInventory(); i++) {
                final ItemStack stack = grid.getStackInSlot(i);
                if (stack.isEmpty()) {
                    continue;
                }
                if (stack.getItem() != PIECE || count > 0 && !same(whole, whole(stack))) {
                    return ItemStack.EMPTY;
                }
                whole = whole(stack);
                count++;
            }
            return count == 4 ? whole : ItemStack.EMPTY;
        }

        @Override
        public boolean canFit(final int width, final int height) {
            return width * height >= 4;
        }

        @Override
        public ItemStack getRecipeOutput() {
            return ItemStack.EMPTY;
        }

        @Override
        public boolean isDynamic() {
            return true;
        }
    }

    /** Whoever has a quarter knows what to do with it. */
    @SubscribeEvent
    public void playerTick(final TickEvent.PlayerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !(event.player instanceof EntityPlayerMP) || event.player.ticksExisted % 20 != 0) {
            return;
        }
        final EntityPlayerMP player = (EntityPlayerMP) event.player;
        final List<IRecipe> learned = new ArrayList<>();
        for (final ItemStack stack : player.inventory.mainInventory) {
            final IRecipe recipe = stack.getItem() == PIECE ? ForgeRegistries.RECIPES.getValue(id(whole(stack))) : null;
            if (recipe != null && !player.getRecipeBook().isUnlocked(recipe) && !learned.contains(recipe)) {
                learned.add(recipe);
            }
        }
        if (!learned.isEmpty()) {
            player.unlockRecipes(learned);
        }
    }

    // ---- The recipe book only knows items by number

    static int pack(final int usual, final ItemStack stack) {
        if (stack.getItem() != PIECE) {
            return usual;
        }
        final ItemStack whole = whole(stack);
        return QUARTER | Item.getIdFromItem(whole.getItem()) << 16 | whole.getMetadata() & 0xFFFF;
    }

    static ItemStack unpack(final ItemStack usual, final int number) {
        return (number & QUARTER) == 0 ? usual : of(new ItemStack(Item.getItemById(number >> 16 & 0x7FFF), 1, number & 0xFFFF));
    }
}
