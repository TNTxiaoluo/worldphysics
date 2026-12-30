package dev.worldphysics;

import net.minecraft.block.Block;
import net.minecraft.block.state.IBlockState;
import net.minecraft.enchantment.EnchantmentHelper;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.init.Enchantments;
import net.minecraft.init.Items;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.tileentity.TileEntityShulkerBox;
import net.minecraft.util.NonNullList;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import net.minecraftforge.event.ForgeEventFactory;
import net.minecraftforge.fml.relauncher.ReflectionHelper;

import java.lang.reflect.Method;
import java.util.List;

/** What blocks give and how long it takes to break them, for blocks that are not really there. */
final class Drops {
    private static final Method SILK = ReflectionHelper.findMethod(Block.class, "getSilkTouchDrop", "func_180643_i", IBlockState.class);

    private Drops() {
    }

    static int fortune(final EntityPlayer player) {
        return player == null ? 0 : EnchantmentHelper.getEnchantmentLevel(Enchantments.FORTUNE, player.getHeldItemMainhand());
    }

    /** @param player who breaks it, or null */
    static List<ItemStack> of(final World world, final BlockPos pos, final IBlockState state, final EntityPlayer player, final int fortune) {
        final NonNullList<ItemStack> drops = NonNullList.create();
        final Block block = state.getBlock();
        final boolean silk = silk(player) && block.canSilkHarvest(world, pos, state, player);
        if (silk) {
            ItemStack stack;
            try {
                stack = (ItemStack) SILK.invoke(block, state);
            } catch (final ReflectiveOperationException e) {
                stack = whole(state);
            }
            if (!stack.isEmpty()) {
                drops.add(stack);
            }
        } else {
            block.getDrops(drops, world, pos, state, fortune);
        }
        final float chance = ForgeEventFactory.fireBlockHarvesting(drops, world, pos, state, silk ? 0 : fortune, 1, silk, player);
        drops.removeIf(stack -> stack.isEmpty() || world.rand.nextFloat() > chance);
        return drops;
    }

    static boolean silk(final EntityPlayer player) {
        return player != null && EnchantmentHelper.getEnchantmentLevel(Enchantments.SILK_TOUCH, player.getHeldItemMainhand()) > 0;
    }

    /** A shulker box with everything in it. */
    static ItemStack packed(final IBlockState state, final TileEntity entity) {
        final ItemStack stack = new ItemStack(Item.getItemFromBlock(state.getBlock()));
        if (entity instanceof TileEntityShulkerBox && !((TileEntityShulkerBox) entity).isEmpty()) {
            final NBTTagCompound tag = new NBTTagCompound();
            tag.setTag("BlockEntityTag", ((TileEntityShulkerBox) entity).saveToNbt(new NBTTagCompound()));
            stack.setTagCompound(tag);
            if (((TileEntityShulkerBox) entity).hasCustomName()) {
                stack.setStackDisplayName(((TileEntityShulkerBox) entity).getName());
            }
        }
        return stack;
    }

    /** The block itself as an item. */
    static ItemStack whole(final IBlockState state) {
        final Item item = Item.getItemFromBlock(state.getBlock());
        return item == Items.AIR ? ItemStack.EMPTY : new ItemStack(item, 1, item.getHasSubtypes() ? state.getBlock().damageDropped(state) : 0);
    }

    /** Whether the tool is good enough to get anything. */
    static boolean harvests(final EntityPlayer player, final IBlockState state) {
        if (state.getMaterial().isToolNotRequired()) {
            return true;
        }
        final ItemStack stack = player.getHeldItemMainhand();
        final String tool = state.getBlock().getHarvestTool(state);
        final int level = stack.isEmpty() || tool == null ? -1 : stack.getItem().getHarvestLevel(stack, tool, player, state);
        return level < 0 ? player.canHarvestBlock(state) : level >= state.getBlock().getHarvestLevel(state);
    }

    /** Share of the block a player gets through per tick. */
    static float progress(final EntityPlayer player, final IBlockState state, final BlockPos pos) {
        final float hardness = Kind.of(state).hardness;
        return hardness < 0 ? 0 : hardness == 0 ? 1 : player.getDigSpeed(state, pos) / hardness / (harvests(player, state) ? 30 : 100);
    }
}
