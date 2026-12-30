package dev.worldphysics;

import dev.worldphysics.mixin.BrewingData;
import dev.worldphysics.mixin.FurnaceData;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.CompoundContainer;
import net.minecraft.world.Container;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.RandomizableContainer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.WorldlyContainer;
import net.minecraft.world.entity.ContainerUser;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.BlastFurnaceMenu;
import net.minecraft.world.inventory.BrewingStandMenu;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.ContainerLevelAccess;
import net.minecraft.world.inventory.CraftingMenu;
import net.minecraft.world.inventory.DispenserMenu;
import net.minecraft.world.inventory.FurnaceMenu;
import net.minecraft.world.inventory.HopperMenu;
import net.minecraft.world.inventory.ShulkerBoxMenu;
import net.minecraft.world.inventory.ContainerData;
import net.minecraft.world.inventory.SmokerMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BarrelBlock;
import net.minecraft.world.level.block.BlastFurnaceBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.BrewingStandBlock;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.CraftingTableBlock;
import net.minecraft.world.level.block.DispenserBlock;
import net.minecraft.world.level.block.EnderChestBlock;
import net.minecraft.world.level.block.FurnaceBlock;
import net.minecraft.world.level.block.HopperBlock;
import net.minecraft.world.level.block.ShulkerBoxBlock;
import net.minecraft.world.level.block.SmokerBlock;
import net.minecraft.world.level.block.entity.AbstractFurnaceBlockEntity;
import net.minecraft.world.level.block.entity.BaseContainerBlockEntity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BrewingStandBlockEntity;
import net.minecraft.world.level.block.entity.HopperBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.ChestType;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;

/** Right clicks on structures: chests, furnaces and the like open, switches switch, and blocks are placed. */
public final class Opening {
    /** The same distance the game allows for ordinary blocks. */
    private static final double TOLERANCE = 4;

    /** @param block where the block is in the coordinates of the structure, and so are the side and the point that were clicked */
    record Use(int structure, BlockPos block, Direction face, Vec3 point, boolean offhand) implements CustomPacketPayload {
        static final Type<Use> TYPE = new Type<>(WorldPhysics.id("use"));
        static final StreamCodec<ByteBuf, Use> CODEC = StreamCodec.composite(ByteBufCodecs.VAR_INT, Use::structure, BlockPos.STREAM_CODEC, Use::block,
                Direction.STREAM_CODEC, Use::face, Vec3.STREAM_CODEC, Use::point, ByteBufCodecs.BOOL, Use::offhand, Use::new);

        @Override
        public Type<Use> type() {
            return TYPE;
        }
    }

    private Opening() {
    }

    static boolean opens(final BlockState state) {
        final Block b = state.getBlock();
        return b instanceof ChestBlock || b instanceof BarrelBlock || b instanceof ShulkerBoxBlock || b instanceof HopperBlock || b instanceof DispenserBlock
                || b instanceof FurnaceBlock || b instanceof SmokerBlock || b instanceof BlastFurnaceBlock || b instanceof BrewingStandBlock
                || b instanceof EnderChestBlock || b instanceof CraftingTableBlock;
    }

    private static boolean near(final FallingStructure structure, final BlockPos block, final Player player) {
        final int cell = structure.isRemoved() ? -1 : structure.cell(block.getX(), block.getY(), block.getZ());
        final double reach = player.blockInteractionRange() + TOLERANCE;
        return cell >= 0 && structure.level() == player.level() && structure.middle(cell).distanceToSqr(player.getEyePosition()) < reach * reach;
    }

    /** What is in a block of a structure. Everyone who opens it gets the same one, and every change is kept at once. */
    static final class Inside implements Container {
        private final FallingStructure structure;
        private final BlockPos block;
        final BlockEntity entity;
        private final Container items;
        /** Something in it went on without being saved, like the flame of a furnace. */
        boolean stale;
        /** As it is in the structure. If something else is there the block was broken, blown up or went off with another part. */
        private CompoundTag saved;
        private int viewers;

        private Inside(final FallingStructure structure, final BlockPos block, final BlockEntity entity, final CompoundTag saved) {
            this.structure = structure;
            this.block = block;
            this.entity = entity;
            this.items = (Container) entity;
            this.saved = saved;
        }

        int cell() {
            final int cell = this.structure.isRemoved() ? -1 : this.structure.cell(this.block.getX(), this.block.getY(), this.block.getZ());
            return cell >= 0 && this.structure.contents[cell] == this.saved ? cell : -1;
        }

        void save() {
            this.stale = false;
            final int cell = this.cell();
            if (cell >= 0) {
                this.saved = this.entity.saveWithFullMetadata(this.structure.registryAccess());
                this.structure.contents[cell] = this.saved;
            }
        }

        @Override
        public int getContainerSize() {
            return this.items.getContainerSize();
        }

        @Override
        public boolean isEmpty() {
            return this.items.isEmpty();
        }

        @Override
        public ItemStack getItem(final int slot) {
            return this.items.getItem(slot);
        }

        @Override
        public ItemStack removeItem(final int slot, final int count) {
            final ItemStack taken = this.cell() < 0 ? ItemStack.EMPTY : this.items.removeItem(slot, count);
            this.save();
            return taken;
        }

        @Override
        public ItemStack removeItemNoUpdate(final int slot) {
            final ItemStack taken = this.cell() < 0 ? ItemStack.EMPTY : this.items.removeItemNoUpdate(slot);
            this.save();
            return taken;
        }

        @Override
        public void setItem(final int slot, final ItemStack stack) {
            this.items.setItem(slot, stack);
            this.save();
        }

        @Override
        public int getMaxStackSize() {
            return this.items.getMaxStackSize();
        }

        @Override
        public boolean canPlaceItem(final int slot, final ItemStack stack) {
            return this.items.canPlaceItem(slot, stack);
        }

        @Override
        public void setChanged() {
            this.save();
        }

        @Override
        public boolean stillValid(final Player player) {
            return this.cell() >= 0 && near(this.structure, this.block, player);
        }

        @Override
        public void clearContent() {
            this.items.clearContent();
            this.save();
        }

        @Override
        public void startOpen(final ContainerUser user) {
            if (this.viewers++ == 0) {
                this.sound(true);
            }
        }

        @Override
        public void stopOpen(final ContainerUser user) {
            if (--this.viewers == 0) {
                this.sound(false);
            }
        }

        private void sound(final boolean open) {
            final int cell = this.cell();
            final BlockState state = cell < 0 ? null : this.structure.states[cell];
            final SoundEvent sound = state == null ? null
                    : state.getBlock() instanceof ChestBlock && state.getValue(ChestBlock.TYPE) != ChestType.LEFT ? open ? SoundEvents.CHEST_OPEN : SoundEvents.CHEST_CLOSE
                    : state.getBlock() instanceof BarrelBlock ? open ? SoundEvents.BARREL_OPEN : SoundEvents.BARREL_CLOSE
                    : state.getBlock() instanceof ShulkerBoxBlock ? open ? SoundEvents.SHULKER_BOX_OPEN : SoundEvents.SHULKER_BOX_CLOSE : null;
            if (sound != null) {
                final Vec3 at = this.structure.middle(cell);
                this.structure.level().playSound(null, at.x, at.y, at.z, sound, SoundSource.BLOCKS, 0.5F, this.structure.level().getRandom().nextFloat() * 0.1F + 0.9F);
            }
        }
    }

    /** @return the contents of that block, or null if it has none */
    static @Nullable Inside inside(final FallingStructure structure, final int cell) {
        final CompoundTag saved = structure.contents[cell];
        final BlockPos block = structure.block(cell);
        final Inside before = structure.opened.get(block);
        if (before != null && before.cell() == cell) {
            return before;
        }
        final BlockEntity entity = saved == null ? null : structure.blockEntity(cell, block);
        if (!(entity instanceof Container)) {
            return null;
        }
        entity.setLevel(structure.level());
        final Inside inside = new Inside(structure, block, entity, saved);
        structure.opened.put(block, inside);
        return inside;
    }

    /**
     * What a hopper or dropper finds at a point where the game itself finds nothing: for one of the world the chest of a structure,
     * for one of a structure the chest of the world or of another structure.
     */
    public static @Nullable Container at(final Level level, final Vec3 point) {
        final Within within = Within.of(level);
        if (within != null) {
            if (!within.state(BlockPos.containing(point)).isAir()) {
                return null;
            }
            final BlockPos real = BlockPos.containing(within.toWorld(point));
            final Container found = within.outside(() -> HopperBlockEntity.getContainerAt(level, real));
            return found == null ? null : stand(found instanceof WorldlyContainer, (proxy, method, arguments) -> within.outside(() -> {
                final Object[] turned = arguments == null ? new Object[0] : arguments.clone();
                for (int i = 0; i < turned.length; i++) {
                    turned[i] = turned[i] instanceof final Direction way ? within.structure().toWorld(way) : turned[i];
                }
                return call(method, found, turned);
            }));
        }
        for (final FallingStructure structure : Structures.in(level)) {
            if (structure.isRemoved() || structure.position().distanceTo(point) > structure.reach()) {
                continue;
            }
            final BlockPos block = BlockPos.containing(structure.toLocal(point));
            final int cell = structure.cell(block.getX(), block.getY(), block.getZ());
            final Inside inside = cell < 0 || !opens(structure.states[cell]) ? null : inside(structure, cell);
            if (inside == null) {
                continue;
            }
            unpack(inside, null);
            final int half = otherHalf(structure, cell);
            final Inside second = half < 0 ? null : inside(structure, half);
            if (second != null) {
                unpack(second, null);
                return both(structure, cell, inside, second);
            }
            return !(inside.items instanceof WorldlyContainer) ? inside : stand(true, (proxy, method, arguments) -> {
                if (method.getDeclaringClass() != WorldlyContainer.class) {
                    return call(method, inside, arguments);
                }
                for (int i = 0; i < arguments.length; i++) {
                    arguments[i] = arguments[i] instanceof final Direction way ? structure.toLocal(way) : arguments[i];
                }
                return call(method, inside.items, arguments);
            });
        }
        return null;
    }

    private static Container stand(final boolean sided, final InvocationHandler answers) {
        return (Container) Proxy.newProxyInstance(Opening.class.getClassLoader(), new Class<?>[]{sided ? WorldlyContainer.class : Container.class}, answers);
    }

    private static Object call(final Method method, final Object on, final Object @Nullable [] arguments) {
        try {
            return method.invoke(on, arguments);
        } catch (final ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    private static Container both(final FallingStructure structure, final int cell, final Inside inside, final Inside second) {
        final boolean first = structure.states[cell].getValue(ChestBlock.TYPE) == ChestType.RIGHT;
        return new CompoundContainer(first ? inside : second, first ? second : inside);
    }

    /** The other half of a double chest, or -1. */
    private static int otherHalf(final FallingStructure structure, final int cell) {
        final BlockState state = structure.states[cell];
        if (!(state.getBlock() instanceof ChestBlock) || state.getValue(ChestBlock.TYPE) == ChestType.SINGLE) {
            return -1;
        }
        final var side = ChestBlock.getConnectedDirection(state);
        final int other = structure.cell(structure.cells[3 * cell] + side.getStepX(), structure.cells[3 * cell + 1], structure.cells[3 * cell + 2] + side.getStepZ());
        return other >= 0 && structure.states[other].is(state.getBlock()) && structure.states[other].getValue(ChestBlock.TYPE) == state.getValue(ChestBlock.TYPE).getOpposite()
                && structure.states[other].getValue(ChestBlock.FACING) == state.getValue(ChestBlock.FACING) ? other : -1;
    }

    /** The same order as in the world: first the block itself, then what the player holds. Sneaking skips the block. */
    static void receive(final ServerPlayer player, final Use use) {
        if (!(player.level().getEntity(use.structure) instanceof final FallingStructure structure) || !player.isAlive() || player.isSpectator() || !near(structure, use.block, player)
                || use.point.distanceToSqr(Vec3.atCenterOf(use.block)) > 3) {
            return;
        }
        final int cell = structure.cell(use.block.getX(), use.block.getY(), use.block.getZ());
        if (!player.level().mayInteract(player, BlockPos.containing(structure.middle(cell)))) {
            return;
        }
        final InteractionHand hand = use.offhand ? InteractionHand.OFF_HAND : InteractionHand.MAIN_HAND;
        final BlockHitResult hit = new BlockHitResult(use.point, use.face, use.block, false);
        final BlockState state = structure.states[cell];
        final boolean block = !skips(player);
        final boolean done;
        if (block && opens(state)) {
            open(player, structure, cell);
            done = true;
        } else {
            done = block && Within.clickable(state) && Within.click(player, structure, hit) || Placing.use(player, structure, hit, hand, block);
        }
        if (done) {
            //#if >=26.3
            player.swing(hand, player.getItemInHand(hand).getInteractAnimation(), false);
            //#else
            //$$ player.swing(hand);
            //#endif
        }
    }

    /** Whether somebody who sneaks with something in a hand wants to use that and not the block. */
    static boolean skips(final Player player) {
        return player.isSecondaryUseActive() && !(player.getMainHandItem().isEmpty() && player.getOffhandItem().isEmpty());
    }

    /** Experience for what was taken out of a furnace. */
    public static void award(final Container from, final ServerPlayer player) {
        if (from instanceof final Inside inside && inside.entity instanceof final AbstractFurnaceBlockEntity furnace && inside.cell() >= 0) {
            furnace.awardUsedRecipesAndPopExperience(player);
            inside.save();
        }
    }

    private static void open(final ServerPlayer player, final FallingStructure structure, final int cell) {
        final ServerLevel level = player.level();
        final BlockState state = structure.states[cell];
        final Block block = state.getBlock();
        final BlockPos at = structure.block(cell);
        if (block instanceof CraftingTableBlock) {
            player.openMenu(new SimpleMenuProvider((id, items, p) -> new CraftingMenu(id, items, ContainerLevelAccess.create(level, BlockPos.containing(structure.middle(cell)))) {
                @Override
                public boolean stillValid(final Player who) {
                    return near(structure, at, who);
                }
            }, Component.translatable("container.crafting")));
            return;
        }
        if (block instanceof EnderChestBlock) {
            final var own = player.getEnderChestInventory();
            own.setActiveChest(null);
            player.openMenu(new SimpleMenuProvider((id, items, p) -> ChestMenu.threeRows(id, items, own), Component.translatable("container.enderchest")));
            return;
        }
        final Inside inside = opens(state) ? inside(structure, cell) : null;
        if (inside == null || inside.entity instanceof final BaseContainerBlockEntity locked && !locked.canOpen(player)) {
            return;
        }
        Component title = inside.entity instanceof final BaseContainerBlockEntity named ? named.getDisplayName() : block.getName();
        unpack(inside, player);
        Container all = inside;
        final int half = otherHalf(structure, cell);
        final Inside second = half < 0 ? null : inside(structure, half);
        if (second != null) {
            if (second.entity instanceof final BaseContainerBlockEntity locked && !locked.canOpen(player)) {
                return;
            }
            unpack(second, player);
            all = both(structure, cell, inside, second);
            title = inside.entity instanceof final BaseContainerBlockEntity named && named.hasCustomName() ? title : Component.translatable("container.chestDouble");
        }
        final Container shown = all;
        final BlockEntity entity = inside.entity;
        if (menu(0, player.getInventory(), block, shown, entity, true) != null) {
            player.openMenu(new SimpleMenuProvider((id, items, p) -> menu(id, items, block, shown, entity, false), title));
        }
    }

    private static void unpack(final Inside inside, final @Nullable ServerPlayer player) {
        if (inside.entity instanceof final RandomizableContainer loot && loot.getLootTable() != null) {
            loot.unpackLootTable(player);
            inside.save();
        }
    }

    /** @param ask only find out whether there is one */
    private static @Nullable AbstractContainerMenu menu(final int id, final Inventory items, final Block block, final Container c, final BlockEntity entity, final boolean ask) {
        final int size = c.getContainerSize();
        final boolean chest = block instanceof ChestBlock || block instanceof BarrelBlock;
        if (chest ? size != 27 && size != 54 : size != (block instanceof ShulkerBoxBlock ? 27 : block instanceof HopperBlock || block instanceof BrewingStandBlock ? 5 : block instanceof DispenserBlock ? 9 : 3)) {
            return null; // a block of another mod with a window of its own
        }
        if (ask) {
            return items.player.inventoryMenu;
        }
        if (chest) {
            return size == 54 ? ChestMenu.sixRows(id, items, c) : ChestMenu.threeRows(id, items, c);
        }
        if (block instanceof ShulkerBoxBlock) {
            return new ShulkerBoxMenu(id, items, c);
        }
        if (block instanceof HopperBlock) {
            return new HopperMenu(id, items, c);
        }
        if (block instanceof DispenserBlock) {
            return new DispenserMenu(id, items, c);
        }
        if (block instanceof BrewingStandBlock) {
            return entity instanceof final BrewingStandBlockEntity stand ? new BrewingStandMenu(id, items, c, ((BrewingData) stand).worldphysics$data()) : null;
        }
        if (!(entity instanceof final AbstractFurnaceBlockEntity furnace)) {
            return null;
        }
        final ContainerData fire = ((FurnaceData) furnace).worldphysics$data();
        return block instanceof SmokerBlock ? new SmokerMenu(id, items, c, fire) : block instanceof BlastFurnaceBlock ? new BlastFurnaceMenu(id, items, c, fire) : new FurnaceMenu(id, items, c, fire);
    }
}