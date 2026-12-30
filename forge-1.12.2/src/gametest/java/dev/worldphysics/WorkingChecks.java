package dev.worldphysics;

import net.minecraft.block.Block;
import net.minecraft.block.BlockButton;
import net.minecraft.block.BlockCauldron;
import net.minecraft.block.BlockDirectional;
import net.minecraft.block.BlockDispenser;
import net.minecraft.block.BlockDoor;
import net.minecraft.block.BlockFenceGate;
import net.minecraft.block.BlockHopper;
import net.minecraft.block.BlockHorizontal;
import net.minecraft.block.BlockLever;
import net.minecraft.block.BlockPistonBase;
import net.minecraft.block.BlockRedstoneWire;
import net.minecraft.block.BlockTorch;
import net.minecraft.block.BlockTrapDoor;
import net.minecraft.block.state.IBlockState;
import net.minecraft.entity.item.EntityItem;
import net.minecraft.entity.item.EntityTNTPrimed;
import net.minecraft.entity.passive.EntityVillager;
import net.minecraft.init.Blocks;
import net.minecraft.init.Items;
import net.minecraft.init.PotionTypes;
import net.minecraft.inventory.IInventory;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.potion.PotionUtils;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraftforge.common.util.FakePlayer;

import static dev.worldphysics.H.check;
import static dev.worldphysics.H.holding;
import static dev.worldphysics.H.same;
import static dev.worldphysics.H.turn;

/** Doors, switches, machines, redstone, fire and lava in structures. */
@SuppressWarnings("unused")
final class WorkingChecks {
    static final IBlockState LEVER = Blocks.LEVER.getDefaultState().withProperty(BlockLever.FACING, BlockLever.EnumOrientation.UP_Z), BUTTON = Blocks.STONE_BUTTON.getDefaultState().withProperty(BlockDirectional.FACING, EnumFacing.UP);
    private static final EnumFacing UP = EnumFacing.UP;

    private static void door(final H h, final Block door, final int x, final int y, final int z) {
        final IBlockState lower = door.getDefaultState().withProperty(BlockDoor.FACING, EnumFacing.SOUTH);
        h.world.setBlockState(h.pos(x, y, z), lower, 2);
        h.world.setBlockState(h.pos(x, y + 1, z), lower.withProperty(BlockDoor.HALF, BlockDoor.EnumDoorHalf.UPPER), 2);
    }

    static ItemStack in(final H h, final FallingStructure s, final int x, final int y, final int z, final int slot) {
        return Opening.inside(s, s.cell(h.pos(x, y, z))).getStackInSlot(slot);
    }

    static int sum(final H h, final FallingStructure s, final int x, final int y, final int z, final Item item) {
        final IInventory all = Opening.inside(s, s.cell(h.pos(x, y, z)));
        int sum = 0;
        for (int i = 0; i < all.getSizeInventory(); i++) {
            sum += all.getStackInSlot(i).getItem() == item ? all.getStackInSlot(i).getCount() : 0;
        }
        return sum;
    }

    static void lever(final H h, final int x, final int y, final int z) {
        h.get(x, y, z).getBlock().onBlockActivated(h.world, h.pos(x, y, z), h.get(x, y, z), h.player((Item) null), net.minecraft.util.EnumHand.MAIN_HAND, UP, 0, 0, 0);
    }

    static void switches(final H h) {
        h.floor();
        h.planks(1);
        door(h, Blocks.OAK_DOOR, 3, 2, 6);
        door(h, Blocks.IRON_DOOR, 6, 2, 6);
        h.set(5, 2, 6, LEVER);
        h.fill(5, 2, 7, 6, 2, 7, Blocks.REDSTONE_WIRE);
        h.set(7, 2, 7, Blocks.REDSTONE_LAMP);
        h.set(9, 2, 6, BUTTON);
        h.set(9, 2, 5, Blocks.TRAPDOOR);
        h.set(8, 2, 5, Blocks.OAK_FENCE_GATE);
        final FallingStructure s = h.loose();
        turn(s, 90, 6);
        final int count = s.states.length;
        final FakePlayer player = h.near(s, 6, 2, 6, UP);
        h.click(player, s, 3, 3, 6, EnumFacing.NORTH);
        h.has(s, 3, 2, 6, BlockDoor.OPEN, true);
        h.click(player, s, 3, 2, 6, EnumFacing.NORTH);
        h.has(s, 3, 2, 6, BlockDoor.OPEN, false);
        h.click(player, s, 6, 2, 6, EnumFacing.NORTH);
        h.has(s, 6, 2, 6, BlockDoor.OPEN, false);
        h.click(player, s, 5, 2, 6, UP);
        h.has(s, 5, 2, 6, BlockLever.POWERED, true);
        h.has(s, 6, 2, 6, BlockDoor.OPEN, true);
        h.has(s, 5, 2, 7, BlockRedstoneWire.POWER, 15);
        h.has(s, 7, 2, 7, Blocks.LIT_REDSTONE_LAMP);
        h.click(player, s, 5, 2, 6, UP);
        h.has(s, 6, 2, 6, BlockDoor.OPEN, false);
        h.click(player, s, 8, 2, 5, UP);
        h.has(s, 8, 2, 5, BlockFenceGate.OPEN, true);
        h.click(player, s, 9, 2, 5, UP);
        h.has(s, 9, 2, 5, BlockTrapDoor.OPEN, true);
        h.click(player, s, 9, 2, 5, UP);
        h.click(player, s, 9, 2, 6, UP);
        h.has(s, 9, 2, 6, BlockButton.POWERED, true);
        h.has(s, 9, 2, 5, BlockTrapDoor.OPEN, true);
        same("blocks", s.states.length, count);
        h.at(12, () -> h.has(s, 7, 2, 7, Blocks.REDSTONE_LAMP));
        h.at(15, () -> h.has(s, 9, 2, 6, BlockButton.POWERED, true));
        h.at(30, () -> {
            h.has(s, 9, 2, 6, BlockButton.POWERED, false);
            h.has(s, 9, 2, 5, BlockTrapDoor.OPEN, false);
            h.is(Blocks.AIR, 3, 2, 6);
            s.discard();
        });
    }

    static void furnace(final H h) {
        h.floor();
        h.planks(2);
        h.set(6, 3, 6, Blocks.FURNACE);
        final IInventory before = (IInventory) h.world.getTileEntity(h.pos(6, 3, 6));
        before.setInventorySlotContents(0, new ItemStack(Blocks.IRON_ORE, 2));
        before.setInventorySlotContents(1, new ItemStack(Items.COAL));
        final FallingStructure s = h.loose();
        h.at(60, () -> {
            h.has(s, 6, 3, 6, Blocks.LIT_FURNACE);
            final int spent = s.contentsNow()[s.cell(h.pos(6, 3, 6))].getInteger("CookTime");
            check(spent > 40 && spent < 70, "after 60 ticks it says " + spent);
            h.click(holding(h.near(s, 6, 3, 6, UP), new ItemStack(Blocks.STONE)), s, 5, 2, 6, UP);
            h.has(s, 5, 3, 6, Blocks.STONE);
        });
        h.at(290, () -> check(in(h, s, 6, 3, 6, 2).getItem() == Items.IRON_INGOT && in(h, s, 6, 3, 6, 2).getCount() == 1, "made " + in(h, s, 6, 3, 6, 2)));
    }

    static void placing(final H h) {
        h.floor();
        h.planks(2);
        h.set(9, 3, 6, Blocks.STONE_SLAB);
        final FallingStructure s = h.loose();
        turn(s, 90, 5);
        final int count = s.states.length;
        final FakePlayer player = h.near(s, 6, 2, 6, UP);
        holding(player, new ItemStack(Blocks.PLANKS, 5));
        h.click(player, s, 5, 2, 6, UP);
        h.has(s, 5, 3, 6, Blocks.PLANKS);
        same("left in the hand", player.getHeldItemMainhand().getCount(), 4);
        same("blocks", s.states.length, count + 1);
        holding(player, new ItemStack(Blocks.TORCH, 5));
        h.click(player, s, 5, 3, 6, EnumFacing.NORTH);
        h.has(s, 5, 3, 5, BlockTorch.FACING, EnumFacing.NORTH);
        holding(player, new ItemStack(Items.OAK_DOOR));
        h.click(player, s, 7, 2, 6, UP);
        h.has(s, 7, 3, 6, Blocks.OAK_DOOR);
        h.has(s, 7, 4, 6, BlockDoor.HALF, BlockDoor.EnumDoorHalf.UPPER);
        holding(player, new ItemStack(Blocks.STONE_SLAB, 2));
        h.click(player, s, 9, 3, 6, UP);
        h.has(s, 9, 3, 6, Blocks.DOUBLE_STONE_SLAB);
        holding(player, new ItemStack(Blocks.CHEST));
        h.click(player, s, 3, 2, 6, UP);
        Opening.inside(s, s.cell(h.pos(3, 3, 6))).setInventorySlotContents(0, new ItemStack(Items.DIAMOND, 3));
        holding(player, new ItemStack(Blocks.STONE, 3));
        final Vec3d there = s.toWorld(h.vec(8.5, 3.5, 5.5));
        h.world.setBlockState(new BlockPos(there), Blocks.BEDROCK.getDefaultState());
        h.click(player, s, 8, 2, 5, UP);
        check(h.state(s, 8, 3, 5).getBlock() == Blocks.AIR && player.getHeldItemMainhand().getCount() == 3, "a block in bedrock");
        h.world.setBlockToAir(new BlockPos(there));
        h.click(player, s, 8, 2, 5, UP);
        h.has(s, 8, 3, 5, Blocks.STONE);
        h.at(80, () -> {
            int diamonds = 0;
            for (final FallingStructure part : h.structures()) {
                final int cell = part.cell(h.pos(3, 3, 6));
                diamonds += cell >= 0 ? ((IInventory) part.tileEntity(cell, BlockPos.ORIGIN)).getStackInSlot(0).getCount() : 0;
            }
            same("diamonds", diamonds, 3);
        });
    }

    static void quarters(final H h) {
        h.floor();
        h.fill(6, 1, 6, 6, 5, 6, Blocks.LOG);
        final FallingStructure s = h.loose();
        turn(s, 90, 1);
        final FakePlayer player = holding(h.near(s, 6, 3, 6, EnumFacing.EAST), new ItemStack(Items.IRON_AXE));
        Hitting.breakBlock(h.world, player, s, s.cell(h.pos(6, 3, 6)), EnumFacing.EAST);
        check(h.state(s, 6, 3, 6).getBlock() instanceof SlantedBlock, "not cut");
        final ItemStack two = Quarters.of(new ItemStack(Blocks.LOG));
        two.setCount(2);
        holding(player, two);
        h.click(player, s, 6, 3, 6, EnumFacing.EAST);
        h.has(s, 6, 3, 6, Blocks.LOG);
        same("quarters left", two.getCount(), 1);
        h.click(player, s, 6, 4, 6, EnumFacing.EAST);
        check(h.state(s, 7, 4, 6).getBlock() instanceof SlantedBlock, "no quarter on the bark: " + h.state(s, 7, 4, 6));
        s.discard();
    }

    static void comesOut(final H h) {
        h.floor();
        h.planks(1);
        h.set(3, 2, 6, Blocks.PLANKS);
        h.set(3, 2, 5, Blocks.TORCH.getDefaultState().withProperty(BlockTorch.FACING, EnumFacing.NORTH));
        h.set(6, 2, 6, Blocks.TNT);
        h.set(6, 2, 7, LEVER);
        h.set(8, 2, 6, Blocks.DISPENSER.getDefaultState().withProperty(BlockDispenser.FACING, UP));
        ((IInventory) h.world.getTileEntity(h.pos(8, 2, 6))).setInventorySlotContents(0, new ItemStack(Items.DIAMOND));
        h.set(8, 2, 7, BUTTON);
        door(h, Blocks.OAK_DOOR, 9, 2, 5);
        final FallingStructure s = h.loose();
        turn(s, 90, 7);
        final FakePlayer player = holding(h.near(s, 6, 2, 6, UP), new ItemStack(Items.IRON_AXE));
        player.setSneaking(true);
        Hitting.breakBlock(h.world, player, s, s.cell(h.pos(3, 2, 6)), UP);
        check(h.state(s, 3, 2, 6).getBlock() == Blocks.AIR && h.state(s, 3, 2, 5).getBlock() == Blocks.AIR, "the torch hangs in the air");
        same("torches", h.items(Item.getItemFromBlock(Blocks.TORCH)), 1);
        Hitting.breakBlock(h.world, player, s, s.cell(h.pos(9, 3, 5)), UP);
        h.has(s, 9, 2, 5, Blocks.AIR);
        same("doors", h.items(Items.OAK_DOOR), 1);
        player.setSneaking(false);
        holding(player, ItemStack.EMPTY);
        h.click(player, s, 6, 2, 7, UP);
        same("TNT", h.entities(EntityTNTPrimed.class).size(), 1);
        h.entities(EntityTNTPrimed.class).forEach(net.minecraft.entity.Entity::setDead);
        h.click(player, s, 8, 2, 7, UP);
        h.at(12, () -> {
            same("diamonds", h.items(Items.DIAMOND), 1);
            s.discard();
        });
    }

    static void errors(final H h) {
        h.floor();
        h.planks(1);
        final FallingStructure s = h.loose();
        final boolean kept = Within.run(s, within -> {
            h.set(6, 1, 6, Blocks.STONE);
            h.world.captureBlockSnapshots = true;
            throw new IllegalStateException("on purpose");
        });
        check(!kept && Within.of(h.world) == null && !h.world.captureBlockSnapshots, "the world still stands for the structure");
        h.has(s, 6, 1, 6, Blocks.PLANKS);
        h.is(Blocks.AIR, 6, 1, 6);
        s.discard();
    }

    static void pistons(final H h) {
        h.floor();
        h.planks(1);
        h.set(4, 2, 6, Blocks.STICKY_PISTON.getDefaultState().withProperty(BlockDirectional.FACING, EnumFacing.EAST));
        h.set(5, 2, 6, Blocks.STONE);
        h.set(4, 2, 5, LEVER);
        final FallingStructure s = h.loose();
        turn(s, 90, 6);
        final FakePlayer player = h.near(s, 6, 2, 6, UP);
        h.click(player, s, 4, 2, 5, UP);
        h.at(6, () -> {
            h.has(s, 4, 2, 6, BlockPistonBase.EXTENDED, true);
            h.has(s, 5, 2, 6, Blocks.PISTON_HEAD);
            h.has(s, 6, 2, 6, Blocks.STONE);
            h.click(player, s, 4, 2, 5, UP);
        });
        h.at(12, () -> {
            h.has(s, 4, 2, 6, BlockPistonBase.EXTENDED, false);
            h.has(s, 5, 2, 6, Blocks.STONE);
            h.has(s, 6, 2, 6, Blocks.AIR);
            s.discard();
        });
    }

    static void hoppers(final H h) {
        h.floor();
        h.planks(1);
        h.set(5, 2, 6, Blocks.CHEST);
        h.set(5, 3, 6, Blocks.HOPPER.getDefaultState().withProperty(BlockHopper.FACING, EnumFacing.DOWN));
        ((IInventory) h.world.getTileEntity(h.pos(5, 3, 6))).setInventorySlotContents(0, new ItemStack(Items.DIAMOND, 3));
        final FallingStructure s = h.loose();
        turn(s, 0, 0.02);
        final Vec3d above = s.toWorld(h.vec(5.5, 4.2, 6.5));
        final EntityItem item = new EntityItem(h.world, above.x, above.y, above.z, new ItemStack(Items.EMERALD, 2));
        item.motionX = item.motionZ = 0;
        h.world.spawnEntity(item);
        h.at(110, () -> {
            same("diamonds", sum(h, s, 5, 2, 6, Items.DIAMOND), 3);
            same("emeralds", sum(h, s, 5, 2, 6, Items.EMERALD), 2);
            check(item.isDead, "the item is still there");
        });
    }

    static void tools(final H h) {
        h.floor();
        h.planks(1);
        h.set(4, 2, 6, Blocks.TNT);
        h.set(6, 2, 6, Blocks.CAULDRON);
        h.set(8, 1, 6, Blocks.DIRT);
        h.set(8, 2, 6, Blocks.SAPLING);
        final FallingStructure s = h.loose();
        turn(s, 20, 3);
        final FakePlayer player = holding(h.near(s, 6, 2, 6, UP), new ItemStack(Items.FLINT_AND_STEEL));
        h.click(player, s, 4, 2, 6, UP);
        same("TNT", h.entities(EntityTNTPrimed.class).size(), 1);
        h.entities(EntityTNTPrimed.class).forEach(net.minecraft.entity.Entity::setDead);
        h.click(player, s, 4, 1, 6, UP);
        h.has(s, 4, 2, 6, Blocks.FIRE);
        check(s.burning, "it does not burn");
        holding(player, new ItemStack(Items.WATER_BUCKET));
        h.click(player, s, 6, 2, 6, UP);
        h.has(s, 6, 2, 6, BlockCauldron.LEVEL, 3);
        check(player.getHeldItemMainhand().getItem() == Items.BUCKET, "still holding " + player.getHeldItemMainhand());
        holding(player, new ItemStack(Items.DYE, 64, 15));
        for (int i = 0; i < 60 && h.state(s, 8, 2, 6).getBlock() == Blocks.SAPLING; i++) {
            h.click(player, s, 8, 2, 6, UP);
        }
        h.has(s, 8, 2, 6, Blocks.LOG);
        check(H.count(s, Blocks.LEAVES) > 20, "only " + H.count(s, Blocks.LEAVES) + " leaves");
        h.structures().forEach(FallingStructure::discard);
    }

    static void fire(final H h) {
        h.floor();
        h.fill(3, 1, 4, 9, 2, 8, Blocks.WOOL);
        final FallingStructure s = h.loose();
        final int count = s.states.length;
        final FakePlayer player = holding(h.near(s, 6, 2, 6, UP), new ItemStack(Items.FLINT_AND_STEEL));
        for (int x = 4; x <= 8; x += 2) {
            h.click(player, s, x, 2, 6, UP);
        }
        final EntityVillager victim = h.victim(6.5, 3, 6.5);
        h.at(8, () -> check(victim.isBurning() && victim.getHealth() < 20, "nobody burns, health " + victim.getHealth()));
        h.at(690, () -> {
            final int left = h.count(Blocks.WOOL);
            h.say(left + " of " + count + " left");
            check(left < count / 2, left + " of " + count + " left");
        });
    }

    static void lava(final H h) {
        h.floor();
        h.fill(1, 1, 1, 9, 2, 7, Blocks.STONE);
        h.fill(2, 1, 2, 8, 2, 6, Blocks.LAVA);
        h.fill(3, 4, 3, 7, 4, 3, Checks.log(EnumFacing.Axis.X));
        h.fill(3, 4, 5, 7, 4, 5, Blocks.STONE);
        final FallingStructure logs = h.loose(3, 4, 3, 7, 4, 3), rocks = h.loose(3, 4, 5, 7, 4, 5);
        h.at(30, () -> {
            check(logs.isDead || logs.states.length < 5 || h.height(logs) > 1.2, "wood sinks to " + h.height(logs));
            check(h.height(rocks) < 1, "stone floats at " + h.height(rocks));
        });
        h.at(660, () -> {
            same("logs left", h.count(Blocks.LOG), 0);
            same("stone", h.count(Blocks.STONE), 5);
        });
    }

    static void linked(final H h) {
        h.floor();
        h.fill(4, 1, 6, 7, 1, 6, Blocks.PLANKS);
        h.set(8, 1, 6, Blocks.REDSTONE_LAMP);
        h.set(4, 2, 6, LEVER);
        door(h, Blocks.IRON_DOOR, 6, 2, 6);
        final FallingStructure s = h.loose();
        final FakePlayer player = h.near(s, 5, 2, 6, UP);
        h.set(9, 1, 6, LEVER);
        h.set(3, 1, 6, Blocks.REDSTONE_LAMP);
        h.set(4, 1, 7, Blocks.UNPOWERED_REPEATER.getDefaultState().withProperty(BlockHorizontal.FACING, EnumFacing.NORTH));
        h.set(4, 1, 8, Blocks.REDSTONE_LAMP);
        h.set(6, 1, 9, LEVER);
        h.fill(6, 1, 7, 6, 1, 8, Blocks.REDSTONE_WIRE);
        h.at(40, () -> {
            check(s.link != null, "not linked, asleep " + s.body.asleep());
            h.has(s, 8, 1, 6, Blocks.REDSTONE_LAMP);
            lever(h, 9, 1, 6);
            lever(h, 6, 1, 9);
        });
        h.at(46, () -> {
            h.has(s, 8, 1, 6, Blocks.LIT_REDSTONE_LAMP);
            h.has(s, 6, 2, 6, BlockDoor.OPEN, true);
            h.is(Blocks.REDSTONE_LAMP, 3, 1, 6);
            h.click(player, s, 4, 2, 6, UP);
        });
        for (int t = 54; t < 90; t += 3) {
            h.at(t, () -> {
                h.is(Blocks.LIT_REDSTONE_LAMP, 3, 1, 6);
                h.is(Blocks.LIT_REDSTONE_LAMP, 4, 1, 8);
                h.has(s, 8, 1, 6, Blocks.LIT_REDSTONE_LAMP);
            });
        }
        h.at(90, () -> {
            lever(h, 9, 1, 6);
            lever(h, 6, 1, 9);
        });
        h.at(100, () -> {
            h.has(s, 8, 1, 6, Blocks.REDSTONE_LAMP);
            same("wire", h.get(6, 1, 7).getValue(BlockRedstoneWire.POWER), 0);
            h.has(s, 6, 2, 6, BlockDoor.OPEN, false);
            s.discard();
        });
        h.at(110, () -> h.is(Blocks.REDSTONE_LAMP, 3, 1, 6));
    }

    static void brewing(final H h) {
        h.floor();
        h.planks(1);
        h.set(6, 2, 6, Blocks.BREWING_STAND);
        final IInventory stand = (IInventory) h.world.getTileEntity(h.pos(6, 2, 6));
        stand.setInventorySlotContents(0, PotionUtils.addPotionToItemStack(new ItemStack(Items.POTIONITEM), PotionTypes.WATER));
        stand.setInventorySlotContents(3, new ItemStack(Items.NETHER_WART));
        stand.setInventorySlotContents(4, new ItemStack(Items.BLAZE_POWDER));
        final FallingStructure s = h.loose();
        h.at(440, () -> check(PotionUtils.getPotionFromItem(in(h, s, 6, 2, 6, 0)) == PotionTypes.AWKWARD && in(h, s, 6, 2, 6, 3).isEmpty(), "brewed " + in(h, s, 6, 2, 6, 0)));
    }
}
