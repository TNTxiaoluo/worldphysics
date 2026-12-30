package dev.worldphysics;

import net.minecraft.block.Block;
import net.minecraft.block.BlockDirectional;
import net.minecraft.block.BlockLever;
import net.minecraft.block.BlockPistonBase;
import net.minecraft.block.BlockRedstoneWire;
import net.minecraft.init.Blocks;
import net.minecraft.init.Items;
import net.minecraft.util.EnumFacing;

/** What came after the first version: buildings that are too weak at one place, and those that others run into. */
final class NewChecks {
    private NewChecks() {
    }

    private static void check(final boolean right, final String what) {
        if (!right) {
            throw new AssertionError(what);
        }
    }

    /** A house with floors every four blocks. */
    private static void house(final H h, final int top) {
        h.fill(0, 0, 0, 12, 0, 12, Blocks.BEDROCK);
        h.fill(2, 1, 2, 10, top, 10, Blocks.STONEBRICK);
        for (int y = 1; y < top; y += 4) {
            h.fill(3, y, 3, 9, Math.min(top - 1, y + 2), 9, Blocks.AIR);
        }
    }

    static void twoBlocks(final H h) {
        house(h, 14);
        h.at(30, () -> {
            h.expect(0);
            h.fill(4, 2, 2, 8, 2, 2, Blocks.AIR);
        });
        h.at(50, () -> {
            h.expect(0);
            for (int x = 2; x <= 10; x++) {
                for (int z = 2; z <= 10; z++) {
                    if (z != 6 || x != 2 && x != 10) {
                        h.set(x, 2, z, Blocks.AIR);
                    }
                }
            }
        });
        h.at(80, () -> check(!h.structures().isEmpty(), "two blocks hold a building"));
    }

    static void oneWall(final H h) {
        house(h, 10);
        h.at(30, () -> {
            h.expect(0);
            h.fill(3, 2, 2, 10, 2, 10, Blocks.AIR);
        });
        h.at(70, () -> check(!h.structures().isEmpty(), "one wall holds a building"));
    }

    static void onOneFoot(final H h) {
        h.fill(0, 0, 0, 12, 0, 12, Blocks.BEDROCK);
        h.fill(2, 1, 2, 2, 28, 2, Blocks.DIRT);
        h.fill(7, 1, 7, 7, 7, 7, Blocks.LOG);
        h.fill(5, 8, 5, 9, 11, 9, Blocks.PLANKS);
        h.fill(6, 9, 6, 8, 10, 8, Blocks.AIR);
        h.at(30, () -> {
            h.set(2, 5, 3, Blocks.STONE);
            h.set(7, 3, 8, Blocks.STONE);
        });
        h.at(70, () -> h.expect(0));
    }

    /** Makers of maps hide command blocks in walls. Nothing hangs on them. */
    static void hiddenMachine(final H h) {
        h.fill(0, 0, 0, 12, 0, 12, Blocks.BEDROCK);
        h.fill(6, 1, 6, 6, 4, 6, Blocks.STONE);
        h.fill(4, 5, 4, 8, 7, 8, Blocks.STONEBRICK);
        h.set(5, 6, 5, Blocks.COMMAND_BLOCK);
        h.at(20, () -> {
            h.expect(0);
            h.set(6, 3, 6, Blocks.AIR);
        });
        h.at(40, () -> check(!h.structures().isEmpty(), "it hangs on a command block"));
    }

    private static void fling(final H h, final int size, final Block block) {
        h.fill(0, 0, 0, 12, 0, 12, Blocks.BEDROCK);
        h.fill(8, 1, 4, 11, 14, 7, Blocks.STONEBRICK);
        h.fill(9, 1, 5, 10, 13, 6, Blocks.AIR);
        h.at(20, () -> {
            h.expect(0);
            h.fill(1, 9, 3, size, 8 + size, 2 + size, block);
        });
        h.at(23, () -> h.structures().forEach(s -> s.body.velocity.set(14, 2, 0)));
    }

    static void neighbourFalls(final H h) {
        fling(h, 6, Blocks.STONEBRICK);
        h.at(80, () -> {
            h.is(Blocks.AIR, 8, 14, 4);
            h.is(Blocks.AIR, 11, 14, 7);
        });
    }

    static void neighbourStands(final H h) {
        fling(h, 3, Blocks.LOG);
        h.at(80, () -> {
            for (int y = 1; y <= 14; y++) {
                h.is(Blocks.STONEBRICK, 8, y, 4);
                h.is(Blocks.STONEBRICK, 8, y, 6);
            }
        });
    }

    /** The setting for it is switched off: no harm is done to the other building. */
    static void alone_neighbourSwitchedOff(final H h) {
        Config.chainCollapse = false;
        fling(h, 6, Blocks.STONEBRICK);
        h.at(80, () -> {
            Config.chainCollapse = true;
            for (int y = 1; y <= 14; y++) {
                h.is(Blocks.STONEBRICK, 8, y, 4);
                h.is(Blocks.STONEBRICK, 8, y, 6);
                h.is(Blocks.STONEBRICK, 11, y, 7);
            }
        });
    }

    // ---- Pistons

    /** Planks with a piston at the end that pushes a stone beyond the edge. */
    private static FallingStructure pusher(final H h) {
        h.floor();
        h.planks(1);
        h.set(8, 2, 6, Blocks.STICKY_PISTON.getDefaultState().withProperty(BlockDirectional.FACING, EnumFacing.EAST));
        h.set(9, 2, 6, Blocks.STONE);
        h.set(8, 2, 5, Blocks.LEVER.getDefaultState().withProperty(BlockLever.FACING, BlockLever.EnumOrientation.UP_X));
        h.fill(10, 1, 5, 14, 1, 7, Blocks.BEDROCK);
        return h.loose(3, 1, 5, 9, 2, 7);
    }

    private static void pull(final H h, final FallingStructure s) {
        h.click(h.near(s, 6, 1, 6, EnumFacing.UP), s, 8, 2, 5, EnumFacing.UP);
    }

    static void pistonPushesTerrain(final H h) {
        final FallingStructure s = pusher(h);
        h.fill(10, 2, 6, 12, 2, 6, Blocks.BRICK_BLOCK);
        h.at(10, () -> pull(h, s));
        h.at(20, () -> {
            h.has(s, 10, 2, 6, Blocks.STONE);
            h.is(Blocks.AIR, 10, 2, 6);
            for (int x = 11; x <= 13; x++) {
                h.is(Blocks.BRICK_BLOCK, x, 2, 6);
            }
            check(Math.abs(s.toWorld(h.vec(3, 1, 5)).x - h.vec(3, 1, 5).x) < 0.3, "it moved itself to " + s.toWorld(h.vec(3, 1, 5)).subtract(h.vec(3, 1, 5)));
            pull(h, s);
        });
        h.at(30, () -> {
            h.has(s, 9, 2, 6, Blocks.STONE);
            h.is(Blocks.BRICK_BLOCK, 11, 2, 6);
        });
    }

    static void pistonPushesOther(final H h) {
        final FallingStructure s = pusher(h);
        h.fill(10, 2, 5, 11, 2, 7, Blocks.PLANKS);
        final FallingStructure other = h.loose(10, 2, 5, 11, 2, 7);
        final double before = other.posX;
        h.at(10, () -> pull(h, s));
        h.at(20, () -> {
            h.has(s, 10, 2, 6, Blocks.STONE);
            check(other.posX - before > 0.8 && other.posX - before < 1.3, "the other one went " + (other.posX - before));
        });
    }

    static void pistonPushesItself(final H h) {
        final FallingStructure s = pusher(h);
        h.set(10, 2, 6, Blocks.BEDROCK);
        final double before = s.posX;
        h.at(10, () -> pull(h, s));
        h.at(20, () -> {
            h.has(s, 10, 2, 6, Blocks.STONE);
            h.is(Blocks.BEDROCK, 10, 2, 6);
            check(s.toWorld(h.vec(3, 1, 5)).x - h.vec(3, 1, 5).x < -0.8, "it is still at " + s.toWorld(h.vec(3, 1, 5)).subtract(h.vec(3, 1, 5)) + " from " + before);
        });
    }

    static void pistonIsStuck(final H h) {
        final FallingStructure s = pusher(h);
        h.set(10, 2, 6, Blocks.BEDROCK);
        h.fill(1, 1, 5, 2, 1, 7, Blocks.BEDROCK);
        h.at(10, () -> pull(h, s));
        h.at(20, () -> {
            h.has(s, 8, 2, 6, BlockPistonBase.EXTENDED, false);
            h.has(s, 9, 2, 6, Blocks.STONE);
        });
    }

    // ---- Wire and hoppers across the gap

    /** A lever and wire on planks, then wire of the world one step down, on the same level and one step up. */
    private static FallingStructure wires(final H h, final boolean here) {
        h.floor();
        h.planks(1);
        h.fill(4, 2, 6, 9, 2, 6, Blocks.REDSTONE_WIRE);
        h.set(3, 2, 6, here ? Blocks.LEVER.getDefaultState().withProperty(BlockLever.FACING, BlockLever.EnumOrientation.UP_X) : Blocks.REDSTONE_LAMP.getDefaultState());
        return h.loose(3, 1, 5, 9, 2, 7);
    }

    private static int power(final H h, final int x, final int y, final int z) {
        return h.get(x, y, z).getValue(BlockRedstoneWire.POWER);
    }

    static void wireToWorld(final H h) {
        final FallingStructure s = wires(h, true);
        h.fill(10, 1, 6, 11, 1, 6, Blocks.REDSTONE_WIRE);
        h.set(12, 1, 6, Blocks.REDSTONE_LAMP);
        h.at(20, () -> h.click(h.near(s, 6, 1, 6, EnumFacing.UP), s, 3, 2, 6, EnumFacing.UP));
        h.at(30, () -> {
            h.has(s, 9, 2, 6, BlockRedstoneWire.POWER, 10);
            H.same("first wire", power(h, 10, 1, 6), 9);
            H.same("second wire", power(h, 11, 1, 6), 8);
            h.is(Blocks.LIT_REDSTONE_LAMP, 12, 1, 6);
            h.click(h.near(s, 6, 1, 6, EnumFacing.UP), s, 3, 2, 6, EnumFacing.UP);
        });
        h.at(70, () -> {
            h.has(s, 9, 2, 6, BlockRedstoneWire.POWER, 0);
            H.same("first wire afterwards", power(h, 10, 1, 6), 0);
            h.is(Blocks.REDSTONE_LAMP, 12, 1, 6);
        });
    }

    static void wireFromWorld(final H h) {
        final FallingStructure s = wires(h, false);
        h.fill(10, 1, 6, 11, 1, 6, Blocks.BEDROCK);
        h.set(10, 2, 6, Blocks.REDSTONE_WIRE);
        h.at(20, () -> h.set(11, 2, 6, Blocks.REDSTONE_BLOCK));
        h.at(35, () -> {
            H.same("wire of the world", power(h, 10, 2, 6), 15);
            h.has(s, 9, 2, 6, BlockRedstoneWire.POWER, 14);
            h.has(s, 3, 2, 6, Blocks.LIT_REDSTONE_LAMP);
            h.set(11, 2, 6, Blocks.AIR);
        });
        h.at(75, () -> {
            H.same("wire of the world afterwards", power(h, 10, 2, 6), 0);
            h.has(s, 3, 2, 6, Blocks.REDSTONE_LAMP);
        });
    }

    static void wireUpAStep(final H h) {
        final FallingStructure s = wires(h, true);
        h.fill(10, 1, 6, 10, 2, 6, Blocks.STONE); // the wire also powers this, which does not count for other wire
        h.set(10, 3, 6, Blocks.REDSTONE_WIRE);
        h.at(20, () -> h.click(h.near(s, 6, 1, 6, EnumFacing.UP), s, 3, 2, 6, EnumFacing.UP));
        h.at(30, () -> H.same("wire on the step", power(h, 10, 3, 6), 9));
    }

    private static int count(final net.minecraft.inventory.IInventory in, final net.minecraft.item.Item item) {
        int sum = 0;
        for (int i = 0; i < in.getSizeInventory(); i++) {
            sum += in.getStackInSlot(i).getItem() == item ? in.getStackInSlot(i).getCount() : 0;
        }
        return sum;
    }

    private static void put(final H h, final int x, final int y, final int z, final int slot, final net.minecraft.item.Item item, final int count) {
        ((net.minecraft.inventory.IInventory) h.world.getTileEntity(h.pos(x, y, z))).setInventorySlotContents(slot, new net.minecraft.item.ItemStack(item, count));
    }

    /** A double chest and a furnace lie on hoppers of the world. */
    static void hopperTakesFromStructure(final H h) {
        h.floor();
        h.fill(3, 2, 5, 9, 2, 7, Blocks.PLANKS);
        h.fill(4, 2, 6, 5, 2, 6, Blocks.CHEST);
        h.set(8, 2, 6, Blocks.FURNACE);
        put(h, 4, 2, 6, 3, Items.DIAMOND, 3);
        put(h, 5, 2, 6, 20, Items.EMERALD, 2);
        put(h, 8, 2, 6, 0, Items.IRON_INGOT, 4);
        put(h, 8, 2, 6, 2, Items.GOLD_INGOT, 2);
        h.set(4, 1, 6, Blocks.HOPPER);
        h.set(8, 1, 6, Blocks.HOPPER);
        final FallingStructure s = h.loose(3, 2, 5, 9, 2, 7);
        h.at(80, () -> {
            final net.minecraft.inventory.IInventory chest = (net.minecraft.inventory.IInventory) h.world.getTileEntity(h.pos(4, 1, 6)), oven = (net.minecraft.inventory.IInventory) h.world.getTileEntity(h.pos(8, 1, 6));
            H.same("diamonds", count(chest, Items.DIAMOND), 3);
            H.same("emeralds", count(chest, Items.EMERALD), 2);
            H.same("gold", count(oven, Items.GOLD_INGOT), 2);
            H.same("iron", count(oven, Items.IRON_INGOT), 0);
            H.same("left in the chest", count(Opening.inside(s, s.cell(h.pos(4, 2, 6))), Items.DIAMOND), 0);
        });
    }

    /** One hopper of the world fills a chest of a structure from above, one of the structure fills one of the world below. */
    static void hopperGivesToStructure(final H h) {
        h.floor();
        h.planks(3);
        h.set(4, 3, 6, Blocks.CHEST);
        h.set(8, 3, 6, Blocks.HOPPER);
        put(h, 8, 3, 6, 0, Items.EMERALD, 3);
        h.fill(6, 1, 5, 6, 2, 7, Blocks.BEDROCK);
        h.fill(3, 1, 5, 3, 2, 7, Blocks.BEDROCK);
        final FallingStructure s = h.loose(3, 3, 5, 9, 3, 7);
        h.set(4, 4, 5, Blocks.BEDROCK);
        h.set(8, 1, 6, Blocks.BEDROCK);
        h.set(4, 4, 6, Blocks.HOPPER);
        put(h, 4, 4, 6, 0, Items.DIAMOND, 3);
        h.set(8, 2, 6, Blocks.CHEST);
        h.at(80, () -> {
            H.same("diamonds", count(Opening.inside(s, s.cell(h.pos(4, 3, 6))), Items.DIAMOND), 3);
            H.same("emeralds", count((net.minecraft.inventory.IInventory) h.world.getTileEntity(h.pos(8, 2, 6)), Items.EMERALD), 3);
        });
    }

    // ---- Water

    /** A tub of planks, 7 long. */
    private static FallingStructure tub(final H h) {
        h.floor();
        h.fill(2, 1, 4, 10, 3, 8, Blocks.PLANKS);
        h.fill(3, 2, 5, 9, 3, 7, Blocks.AIR);
        return h.loose(2, 1, 4, 10, 3, 8);
    }

    private static int level(final H h, final FallingStructure s, final int x, final int y, final int z) {
        final int cell = s.cell(h.pos(x, y, z));
        return cell < 0 || !Flowing.wet(s.states[cell]) ? -1 : s.states[cell].getValue(net.minecraft.block.BlockLiquid.LEVEL);
    }

    static void waterStays(final H h) {
        final FallingStructure s = tub(h);
        final net.minecraftforge.common.util.FakePlayer player = h.near(s, 3, 1, 6, EnumFacing.UP);
        h.at(20, () -> {
            H.holding(player, new net.minecraft.item.ItemStack(Items.WATER_BUCKET));
            h.click(player, s, 3, 1, 6, EnumFacing.UP);
            H.same("bucket", player.getHeldItemMainhand().getItem(), Items.BUCKET);
        });
        h.at(90, () -> {
            H.same("source", level(h, s, 3, 2, 6), 0);
            H.same("near", level(h, s, 4, 2, 6), 1);
            H.same("far", level(h, s, 9, 2, 6), 6);
            H.same("corner", level(h, s, 9, 2, 5), 7);
            H.same("above", level(h, s, 4, 3, 6), -1);
            h.is(Blocks.AIR, 1, 1, 6);
            H.same("structures", h.structures().size(), 1);
            check(s.body.asleep(), "it does not rest");
            h.click(player, s, 3, 2, 6, EnumFacing.UP);
            H.same("full bucket", player.getHeldItemMainhand().getItem(), Items.WATER_BUCKET);
        });
        h.at(200, () -> {
            for (int x = 3; x <= 9; x++) {
                H.same("dry at " + x, level(h, s, x, 2, 6), -1);
            }
        });
    }

    /** Two sources make more, torches are washed away, and a hole in the floor lets it fall onto the ground below. */
    static void waterFlows(final H h) {
        final FallingStructure s = tub(h);
        final net.minecraftforge.common.util.FakePlayer player = h.near(s, 3, 1, 6, EnumFacing.UP);
        player.capabilities.isCreativeMode = true;
        Within.run(s, within -> {
            h.set(5, 2, 6, Blocks.TORCH);
            h.set(6, 2, 6, Blocks.FIRE);
            return true;
        });
        h.at(20, () -> {
            H.holding(player, new net.minecraft.item.ItemStack(Items.WATER_BUCKET));
            h.click(player, s, 3, 1, 5, EnumFacing.UP);
            h.click(player, s, 3, 1, 7, EnumFacing.UP);
        });
        h.at(80, () -> {
            H.same("between two", level(h, s, 3, 2, 6), 0);
            check(level(h, s, 5, 2, 6) > 0 && level(h, s, 6, 2, 6) > 0, "torch or fire is still there");
            H.same("torches", h.items(net.minecraft.item.Item.getItemFromBlock(Blocks.TORCH)), 1);
            Within.run(s, within -> h.world.setBlockState(h.pos(4, 1, 6), Blocks.AIR.getDefaultState(), 3));
        });
        h.at(120, () -> {
            H.same("in the hole", level(h, s, 4, 1, 6), -1);
            H.same("structures", h.structures().size(), 1);
        });
    }

    static void waterSpills(final H h) {
        final FallingStructure s = tub(h);
        final net.minecraftforge.common.util.FakePlayer player = h.near(s, 3, 1, 6, EnumFacing.UP);
        h.at(10, () -> {
            H.holding(player, new net.minecraft.item.ItemStack(Items.WATER_BUCKET));
            h.click(player, s, 3, 1, 6, EnumFacing.UP);
        });
        h.at(40, () -> {
            check(s.wet, "no water");
            H.turn(s, 80, 6);
        });
        h.at(50, () -> check(!s.wet && level(h, s, 3, 2, 6) < 0, "it is still full"));
    }
}
