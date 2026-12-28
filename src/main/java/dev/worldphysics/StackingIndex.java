package dev.worldphysics;

import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

/** Numbers for the recipe book: far above all item ids, one for the quarters of each block. */
public final class StackingIndex {
    public static final int QUARTER = 1 << 30;

    private StackingIndex() {
    }

    /** @return 0 for anything that is not a quarter */
    public static int of(final ItemStack stack) {
        return stack.is(SlantedBlocks.PIECE.get()) ? QUARTER | Item.getId(SlantedBlocks.whole(stack)) : 0;
    }

    public static ItemStack toStack(final int index) {
        return SlantedBlocks.piece(Item.byId(index & ~QUARTER));
    }
}
