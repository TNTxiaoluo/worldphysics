package dev.worldphysics;

import net.minecraft.block.Block;
import net.minecraft.block.BlockBrewingStand;
import net.minecraft.block.BlockChest;
import net.minecraft.block.BlockDispenser;
import net.minecraft.block.BlockEnderChest;
import net.minecraft.block.BlockFurnace;
import net.minecraft.block.BlockHopper;
import net.minecraft.block.BlockShulkerBox;
import net.minecraft.block.BlockWorkbench;
import net.minecraft.block.state.IBlockState;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.entity.player.InventoryPlayer;
import net.minecraft.init.Blocks;
import net.minecraft.init.SoundEvents;
import net.minecraft.inventory.Container;
import net.minecraft.inventory.ContainerBrewingStand;
import net.minecraft.inventory.ContainerChest;
import net.minecraft.inventory.ContainerDispenser;
import net.minecraft.inventory.ContainerFurnace;
import net.minecraft.inventory.ContainerHopper;
import net.minecraft.inventory.ContainerShulkerBox;
import net.minecraft.inventory.ContainerWorkbench;
import net.minecraft.inventory.IInventory;
import net.minecraft.inventory.ISidedInventory;
import net.minecraft.inventory.InventoryEnderChest;
import net.minecraft.inventory.InventoryLargeChest;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.tileentity.TileEntityHopper;
import net.minecraft.tileentity.TileEntityLockableLoot;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.EnumHand;
import net.minecraft.util.SoundCategory;
import net.minecraft.util.SoundEvent;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.text.ITextComponent;
import net.minecraft.util.text.TextComponentTranslation;
import net.minecraft.world.IInteractionObject;
import net.minecraft.world.ILockableContainer;
import net.minecraft.world.LockCode;
import net.minecraft.world.World;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;

/** Right clicks on structures: chests, furnaces and the like open, switches switch, and blocks are placed. */
final class Opening {
    /** The same distance the game allows for ordinary blocks. */
    private static final double TOLERANCE = 4;

    private Opening() {
    }

    static boolean opens(final IBlockState state) {
        final Block b = state.getBlock();
        return b instanceof BlockChest || b instanceof BlockShulkerBox || b instanceof BlockHopper || b instanceof BlockDispenser || b instanceof BlockFurnace || b instanceof BlockBrewingStand
                || b instanceof BlockEnderChest || b instanceof BlockWorkbench;
    }

    private static boolean near(final FallingStructure structure, final BlockPos block, final EntityPlayer player) {
        final int cell = structure.isDead ? -1 : structure.cell(block);
        final double reach = player.getEntityAttribute(EntityPlayer.REACH_DISTANCE).getAttributeValue() + TOLERANCE;
        return cell >= 0 && structure.world == player.world && structure.middle(cell).squareDistanceTo(player.getPositionEyes(1)) < reach * reach;
    }

    /** What is in a block of a structure. Everyone who opens it gets the same one, and every change is kept at once. */
    static final class Inside implements ILockableContainer {
        private final FallingStructure structure;
        private final BlockPos block;
        final TileEntity entity;
        private final IInventory items;
        /** Something in it went on without being saved, like the flame of a furnace. */
        boolean stale;
        /** As it is in the structure. If something else is there the block was broken, blown up or went off with another part. */
        private NBTTagCompound saved;
        private int viewers;

        private Inside(final FallingStructure structure, final BlockPos block, final TileEntity entity, final NBTTagCompound saved) {
            this.structure = structure;
            this.block = block;
            this.entity = entity;
            this.items = (IInventory) entity;
            this.saved = saved;
        }

        int cell() {
            final int cell = this.structure.isDead ? -1 : this.structure.cell(this.block);
            return cell >= 0 && this.structure.contents[cell] == this.saved ? cell : -1;
        }

        void save() {
            this.stale = false;
            final int cell = this.cell();
            if (cell >= 0) {
                this.saved = this.entity.writeToNBT(new NBTTagCompound());
                this.structure.contents[cell] = this.saved;
            }
        }

        private Container window(final InventoryPlayer own, final EntityPlayer player) {
            final int cell = this.cell(), size = this.getSizeInventory();
            final Block kind = cell < 0 ? null : this.structure.states[cell].getBlock();
            // Blocks of other mods may have a window of their own.
            return kind instanceof BlockChest && size == 27 ? new ContainerChest(own, this, player)
                    : kind instanceof BlockShulkerBox && size == 27 ? new ContainerShulkerBox(own, this, player)
                    : kind instanceof BlockHopper && size == 5 ? new ContainerHopper(own, this, player)
                    : kind instanceof BlockDispenser && size == 9 ? new ContainerDispenser(own, this)
                    : kind instanceof BlockBrewingStand && size == 5 ? new ContainerBrewingStand(own, this)
                    : kind instanceof BlockFurnace && size == 3 ? new ContainerFurnace(own, this) : null;
        }

        @Override
        public Container createContainer(final InventoryPlayer own, final EntityPlayer player) {
            return this.window(own, player);
        }

        @Override
        public String getGuiID() {
            return this.entity instanceof IInteractionObject ? ((IInteractionObject) this.entity).getGuiID() : "minecraft:container";
        }

        @Override
        public boolean isLocked() {
            return this.entity instanceof ILockableContainer && ((ILockableContainer) this.entity).isLocked();
        }

        @Override
        public void setLockCode(final LockCode code) {
            if (this.entity instanceof ILockableContainer) {
                ((ILockableContainer) this.entity).setLockCode(code);
                this.save();
            }
        }

        @Override
        public LockCode getLockCode() {
            return this.entity instanceof ILockableContainer ? ((ILockableContainer) this.entity).getLockCode() : LockCode.EMPTY_CODE;
        }

        @Override
        public String getName() {
            return this.items.getName();
        }

        @Override
        public boolean hasCustomName() {
            return this.items.hasCustomName();
        }

        @Override
        public ITextComponent getDisplayName() {
            return this.items.getDisplayName();
        }

        @Override
        public int getSizeInventory() {
            return this.items.getSizeInventory();
        }

        @Override
        public boolean isEmpty() {
            return this.items.isEmpty();
        }

        @Override
        public ItemStack getStackInSlot(final int slot) {
            return this.items.getStackInSlot(slot);
        }

        @Override
        public ItemStack decrStackSize(final int slot, final int count) {
            final ItemStack taken = this.cell() < 0 ? ItemStack.EMPTY : this.items.decrStackSize(slot, count);
            this.save();
            return taken;
        }

        @Override
        public ItemStack removeStackFromSlot(final int slot) {
            final ItemStack taken = this.cell() < 0 ? ItemStack.EMPTY : this.items.removeStackFromSlot(slot);
            this.save();
            return taken;
        }

        @Override
        public void setInventorySlotContents(final int slot, final ItemStack stack) {
            this.items.setInventorySlotContents(slot, stack);
            this.save();
        }

        @Override
        public int getInventoryStackLimit() {
            return this.items.getInventoryStackLimit();
        }

        @Override
        public void markDirty() {
            this.save();
        }

        @Override
        public boolean isUsableByPlayer(final EntityPlayer player) {
            return this.cell() >= 0 && near(this.structure, this.block, player);
        }

        @Override
        public void openInventory(final EntityPlayer player) {
            if (this.viewers++ == 0) {
                this.sound(true);
            }
        }

        @Override
        public void closeInventory(final EntityPlayer player) {
            if (--this.viewers == 0) {
                this.sound(false);
            }
        }

        @Override
        public boolean isItemValidForSlot(final int slot, final ItemStack stack) {
            return this.items.isItemValidForSlot(slot, stack);
        }

        @Override
        public int getField(final int id) {
            return this.items.getField(id);
        }

        @Override
        public void setField(final int id, final int value) {
            this.items.setField(id, value);
        }

        @Override
        public int getFieldCount() {
            return this.items.getFieldCount();
        }

        @Override
        public void clear() {
            this.items.clear();
            this.save();
        }

        private void sound(final boolean open) {
            final int cell = this.cell();
            final Block kind = cell < 0 ? null : this.structure.states[cell].getBlock();
            final SoundEvent sound = kind instanceof BlockChest && otherHalf(this.structure, cell) <= cell ? open ? SoundEvents.BLOCK_CHEST_OPEN : SoundEvents.BLOCK_CHEST_CLOSE
                    : kind instanceof BlockShulkerBox ? open ? SoundEvents.BLOCK_SHULKER_BOX_OPEN : SoundEvents.BLOCK_SHULKER_BOX_CLOSE : null;
            if (sound != null) {
                final Vec3d at = this.structure.middle(cell);
                this.structure.world.playSound(null, at.x, at.y, at.z, sound, SoundCategory.BLOCKS, 0.5F, this.structure.world.rand.nextFloat() * 0.1F + 0.9F);
            }
        }
    }

    /** @return the contents of that block, or null if it has none */
    static Inside inside(final FallingStructure structure, final int cell) {
        final NBTTagCompound saved = structure.contents[cell];
        final BlockPos block = structure.block(cell);
        final Inside before = structure.opened.get(block);
        if (before != null && before.cell() == cell) {
            return before;
        }
        final TileEntity entity = saved == null ? null : structure.tileEntity(cell, block);
        if (!(entity instanceof IInventory)) {
            return null;
        }
        entity.setWorld(null); // see Within
        final Inside inside = new Inside(structure, block, entity, saved);
        structure.opened.put(block, inside);
        return inside;
    }

    /**
     * What a hopper or dropper finds at a point where the game itself finds nothing: for one of the world the chest of a structure,
     * for one of a structure the chest of the world or of another structure.
     */
    static IInventory at(final World world, final Vec3d point) {
        final Within within = Within.of(world);
        if (within != null) {
            if (!Kind.of(within.state(new BlockPos(point))).air) {
                return null;
            }
            final Vec3d real = within.toWorld(point);
            final IInventory found = within.outside(() -> TileEntityHopper.getInventoryAtPosition(world, real.x, real.y, real.z));
            return found == null ? null : (IInventory) stand(found instanceof ISidedInventory, (proxy, method, arguments) -> within.outside(() -> {
                final Object[] turned = arguments == null ? new Object[0] : arguments.clone();
                for (int i = 0; i < turned.length; i++) {
                    turned[i] = turned[i] instanceof EnumFacing ? within.structure().toWorld((EnumFacing) turned[i]) : turned[i];
                }
                return call(method, found, turned);
            }));
        }
        for (final FallingStructure structure : Structures.in(world)) {
            if (structure.isDead || structure.position().distanceTo(point) > structure.reach()) {
                continue;
            }
            final int cell = structure.cell(new BlockPos(structure.toLocal(point)));
            final Inside inside = cell < 0 || !opens(structure.states[cell]) ? null : inside(structure, cell);
            if (inside == null) {
                continue;
            }
            unpack(inside, null);
            final int half = otherHalf(structure, cell);
            final Inside second = half < 0 ? null : inside(structure, half);
            if (second != null) {
                unpack(second, null);
                return both(structure, cell, half, inside, second);
            }
            return !(inside.items instanceof ISidedInventory) ? inside : (IInventory) stand(true, (proxy, method, arguments) -> {
                if (method.getDeclaringClass() != ISidedInventory.class) {
                    return call(method, inside, arguments);
                }
                for (int i = 0; i < arguments.length; i++) {
                    arguments[i] = arguments[i] instanceof EnumFacing ? structure.toLocal((EnumFacing) arguments[i]) : arguments[i];
                }
                return call(method, inside.items, arguments);
            });
        }
        return null;
    }

    private static Object stand(final boolean sided, final InvocationHandler answers) {
        return Proxy.newProxyInstance(Opening.class.getClassLoader(), new Class<?>[]{sided ? ISidedInventory.class : IInventory.class}, answers);
    }

    private static Object call(final Method method, final Object on, final Object[] arguments) {
        try {
            return method.invoke(on, arguments);
        } catch (final ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    private static InventoryLargeChest both(final FallingStructure structure, final int cell, final int half, final Inside inside, final Inside second) {
        final BlockPos at = structure.block(cell), other = structure.block(half);
        final boolean first = at.getX() + at.getZ() < other.getX() + other.getZ();
        return new InventoryLargeChest("container.chestDouble", first ? inside : second, first ? second : inside);
    }

    /** The other half of a double chest, or -1. */
    private static int otherHalf(final FallingStructure structure, final int cell) {
        final IBlockState state = structure.states[cell];
        if (state.getBlock() instanceof BlockChest) {
            for (final EnumFacing side : EnumFacing.HORIZONTALS) {
                final int other = structure.cell(structure.block(cell).offset(side));
                if (other >= 0 && structure.states[other].getBlock() == state.getBlock()) {
                    return other;
                }
            }
        }
        return -1;
    }

    /** The same order as in the world: first the block itself, then what the player holds. Sneaking skips the block. All places are in the coordinates of the structure. */
    static void receive(final EntityPlayerMP player, final FallingStructure structure, final BlockPos pos, final EnumFacing face, final Vec3d point, final boolean offhand) {
        if (!player.isEntityAlive() || player.isSpectator() || !near(structure, pos, player) || !(point.squareDistanceTo(Within.middle(pos)) <= 3)) {
            return;
        }
        final int cell = structure.cell(pos);
        if (!player.world.isBlockModifiable(player, new BlockPos(structure.middle(cell)))) {
            return;
        }
        final EnumHand hand = offhand ? EnumHand.OFF_HAND : EnumHand.MAIN_HAND;
        final IBlockState state = structure.states[cell];
        final boolean block = !skips(player);
        if (block && opens(state)) {
            open(player, structure, cell);
        } else if (!block || !Within.clickable(state) || !Within.click(player, structure, pos, face, point, hand)) {
            Placing.use(player, structure, pos, face, point, hand, block);
        }
    }

    /** Whether somebody who sneaks with something in a hand wants to use that and not the block. */
    static boolean skips(final EntityPlayer player) {
        return player.isSneaking() && !(player.getHeldItemMainhand().isEmpty() && player.getHeldItemOffhand().isEmpty());
    }

    private static void open(final EntityPlayerMP player, final FallingStructure structure, final int cell) {
        final IBlockState state = structure.states[cell];
        final Block block = state.getBlock();
        final BlockPos at = structure.block(cell);
        if (block instanceof BlockWorkbench) {
            player.displayGui(new Bench(structure, at));
            return;
        }
        if (block instanceof BlockEnderChest) {
            final InventoryEnderChest own = player.getInventoryEnderChest();
            own.setChestTileEntity(null);
            player.displayGUIChest(own);
            return;
        }
        final Inside inside = opens(state) ? inside(structure, cell) : null;
        if (inside == null || inside.window(player.inventory, player) == null) {
            return;
        }
        unpack(inside, player);
        final int half = otherHalf(structure, cell);
        final Inside second = half < 0 ? null : inside(structure, half);
        if (second == null) {
            player.displayGUIChest(inside);
            return;
        }
        unpack(second, player);
        player.displayGUIChest(both(structure, cell, half, inside, second));
    }

    /** Treasure is only rolled when somebody looks, or, without a player, when a hopper takes something. */
    private static void unpack(final Inside inside, final EntityPlayerMP player) {
        if (inside.entity instanceof TileEntityLockableLoot && ((TileEntityLockableLoot) inside.entity).getLootTable() != null && (player == null || !player.isSpectator())) {
            Within.run(inside.structure, within -> {
                inside.entity.setWorld(inside.structure.world);
                ((TileEntityLockableLoot) inside.entity).fillWithLoot(player);
                return false;
            });
            inside.save();
        }
    }

    private static final class Bench implements IInteractionObject {
        private final FallingStructure structure;
        private final BlockPos block;

        private Bench(final FallingStructure structure, final BlockPos block) {
            this.structure = structure;
            this.block = block;
        }

        @Override
        public Container createContainer(final InventoryPlayer own, final EntityPlayer player) {
            return new ContainerWorkbench(own, player.world, new BlockPos(player)) {
                @Override
                public boolean canInteractWith(final EntityPlayer who) {
                    return near(Bench.this.structure, Bench.this.block, who);
                }
            };
        }

        @Override
        public String getGuiID() {
            return "minecraft:crafting_table";
        }

        @Override
        public String getName() {
            return "crafting_table";
        }

        @Override
        public boolean hasCustomName() {
            return false;
        }

        @Override
        public ITextComponent getDisplayName() {
            return new TextComponentTranslation(Blocks.CRAFTING_TABLE.getTranslationKey() + ".name");
        }
    }
}
