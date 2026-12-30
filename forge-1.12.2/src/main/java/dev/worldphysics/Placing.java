package dev.worldphysics;

import net.minecraft.block.Block;
import net.minecraft.block.BlockCauldron;
import net.minecraft.block.BlockFlowerPot;
import net.minecraft.block.BlockTNT;
import net.minecraft.block.SoundType;
import net.minecraft.block.state.IBlockState;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.init.Items;
import net.minecraft.item.EnumDyeColor;
import net.minecraft.item.Item;
import net.minecraft.item.ItemBed;
import net.minecraft.item.ItemBlock;
import net.minecraft.item.ItemBlockSpecial;
import net.minecraft.item.ItemBucket;
import net.minecraft.item.ItemDoor;
import net.minecraft.item.ItemFireball;
import net.minecraft.item.ItemFlintAndSteel;
import net.minecraft.item.ItemHoe;
import net.minecraft.item.ItemRedstone;
import net.minecraft.item.ItemSeeds;
import net.minecraft.item.ItemSign;
import net.minecraft.item.ItemSkull;
import net.minecraft.item.ItemSpade;
import net.minecraft.item.ItemStack;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.EnumActionResult;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.EnumHand;
import net.minecraft.util.SoundCategory;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;

import java.util.function.BooleanSupplier;

/** Puts quarters back, into a cut of the same block or on their own as a small slope, and everything else onto structures. */
final class Placing {
    private Placing() {
    }

    /** @param whole the block that was cut into the quarter */
    static EnumActionResult quarter(final EntityPlayer player, final World world, final BlockPos clicked, final EnumHand hand, final EnumFacing face, final ItemStack whole) {
        if (fits(world, clicked, whole)) {
            return refill(player, world, hand, clicked, face, whole);
        }
        final BlockPos beside = clicked.offset(face);
        if (fits(world, beside, whole)) {
            return refill(player, world, hand, beside, face.getOpposite(), whole);
        }
        final BlockPos pos = world.getBlockState(clicked).getBlock().isReplaceable(world, clicked) ? clicked : beside;
        final IBlockState source = Quarters.block(whole);
        if (source == null || !world.getBlockState(pos).getBlock().isReplaceable(world, pos) || !SlantedBlock.canBe(source, world, pos)) {
            return EnumActionResult.FAIL;
        }
        // The thick end leans against the block that was clicked, otherwise the slope faces the player.
        final EnumFacing front = face.getAxis().isHorizontal() ? face : player.getHorizontalFacing().getOpposite();
        return set(player, world, hand, face, pos, SlantedBlock.state(Kind.of(source).log, EnumFacing.Axis.Y, front, 3), source, 3);
    }

    /** Whether it can be put onto a structure. */
    static boolean places(final ItemStack stack) {
        final Item item = stack.getItem();
        return item instanceof ItemBlock || item == Quarters.PIECE || item instanceof ItemBlockSpecial || item instanceof ItemDoor || item instanceof ItemBed || item instanceof ItemRedstone
                || item instanceof ItemSkull || item instanceof ItemSign || item instanceof ItemSeeds;
    }

    private static boolean isBoneMeal(final ItemStack stack) {
        return stack.getItem() == Items.DYE && stack.getMetadata() == EnumDyeColor.WHITE.getDyeDamage();
    }

    private static boolean lights(final ItemStack stack) {
        return stack.getItem() instanceof ItemFlintAndSteel || stack.getItem() instanceof ItemFireball;
    }

    /** Tools that change the block they are used on. */
    private static boolean works(final ItemStack stack) {
        return lights(stack) || isBoneMeal(stack) || stack.getItem() instanceof ItemHoe || stack.getItem() instanceof ItemSpade;
    }

    /** Whether the block itself does something with what is held against it. */
    private static boolean takes(final IBlockState state, final ItemStack stack) {
        final Item item = stack.getItem();
        return state.getBlock() instanceof BlockTNT && lights(stack) || state.getBlock() instanceof BlockFlowerPot
                || state.getBlock() instanceof BlockCauldron && (item instanceof ItemBucket || item == Items.POTIONITEM || item == Items.GLASS_BOTTLE);
    }

    private static boolean pours(final Item item) {
        return item instanceof ItemBucket && item != Items.BUCKET;
    }

    /** Whether a right click with this on that block of a structure is for the structure. Both sides have to agree. */
    static boolean acts(final ItemStack stack, final IBlockState state) {
        return !stack.isEmpty() && (places(stack) || works(stack) || pours(stack.getItem()) || Flowing.scoops(state, stack) || takes(state, stack));
    }

    /** Which way a block will face depends on how the structure lies, not on the compass: for a moment the player is where the structure sees them. */
    static boolean aiming(final EntityPlayer player, final FallingStructure structure, final BooleanSupplier work) {
        final double x = player.posX, y = player.posY, z = player.posZ;
        final float yaw = player.rotationYaw, pitch = player.rotationPitch;
        final Vec3d eye = structure.toLocal(player.getPositionEyes(1)), look = structure.turnBack(player.getLookVec());
        player.posX = eye.x;
        player.posY = eye.y - player.getEyeHeight();
        player.posZ = eye.z;
        player.rotationYaw = (float) Math.toDegrees(Math.atan2(-look.x, look.z));
        player.rotationPitch = (float) -Math.toDegrees(Math.asin(Masses.clamp(look.y, -1, 1)));
        try {
            return work.getAsBoolean();
        } finally {
            player.posX = x;
            player.posY = y;
            player.posZ = z;
            player.rotationYaw = yaw;
            player.rotationPitch = pitch;
        }
    }

    /**
     * All places are in the coordinates of the structure.
     *
     * @param block whether the block itself comes first
     */
    static boolean use(final EntityPlayerMP player, final FallingStructure structure, final BlockPos pos, final EnumFacing face, final Vec3d point, final EnumHand hand, final boolean block) {
        final ItemStack stack = player.getHeldItem(hand);
        if (stack.isEmpty() || !player.capabilities.allowEdit) {
            return false;
        }
        if (block && takes(structure.states[structure.cell(pos)], stack) && Within.click(player, structure, pos, face, point, hand)) {
            return true;
        }
        if (Flowing.scoops(structure.states[structure.cell(pos)], stack)) {
            return Flowing.scoop(player, structure, pos, hand);
        }
        if (stack.getItem() == Items.WATER_BUCKET && Flowing.pour(player, structure, pos, face, hand)) {
            return true;
        }
        return pours(stack.getItem()) ? pour(player, structure, face, point, hand) : put(player, structure, pos, face, point, hand);
    }

    /** Lava does not stay in a structure, it runs into the world next to it, and so does water if there is no room for it. */
    private static boolean pour(final EntityPlayerMP player, final FallingStructure structure, final EnumFacing face, final Vec3d point, final EnumHand hand) {
        final ItemStack stack = player.getHeldItem(hand);
        final World world = player.world;
        final Vec3d out = new Vec3d(face.getDirectionVec());
        for (final double far : new double[]{0.5, 0.1}) {
            final BlockPos pos = new BlockPos(structure.toWorld(point.add(out.scale(far))));
            if (world.isBlockModifiable(player, pos) && player.canPlayerEdit(pos, structure.toWorld(face), stack) && ((ItemBucket) stack.getItem()).tryPlaceContainedLiquid(null, world, pos)) {
                if (!player.capabilities.isCreativeMode) {
                    player.setHeldItem(hand, new ItemStack(Items.BUCKET));
                }
                return true;
            }
        }
        return false;
    }

    /** All places are in the coordinates of the structure. */
    static boolean put(final EntityPlayerMP player, final FallingStructure structure, final BlockPos pos, final EnumFacing face, final Vec3d point, final EnumHand hand) {
        final ItemStack stack = player.getHeldItem(hand);
        if (!places(stack) && !works(stack) || !player.capabilities.allowEdit) {
            return false;
        }
        final ItemStack before = stack.copy();
        final boolean grows = isBoneMeal(stack);
        final boolean done = Within.run(structure, within -> aiming(player, structure, () -> {
            final EnumActionResult result = stack.onItemUse(player, player.world, pos, hand, face, (float) (point.x - pos.getX()), (float) (point.y - pos.getY()), (float) (point.z - pos.getZ()));
            return result == EnumActionResult.SUCCESS && (!within.refused() || grows); // a tree grows as far as it can
        }));
        if (done ? player.capabilities.isCreativeMode : !ItemStack.areItemStacksEqual(stack, before)) {
            player.setHeldItem(hand, before);
        }
        return done;
    }

    /** Whether there is a cut that this quarter belongs into. */
    private static boolean fits(final World world, final BlockPos pos, final ItemStack whole) {
        final IBlockState state = world.getBlockState(pos);
        if (!(state.getBlock() instanceof SlantedBlock)) {
            return false;
        }
        final IBlockState source = SlantedBlock.source(world, pos, state);
        if (Quarters.same(Drops.whole(source), whole)) {
            return true;
        }
        // Grass gives quarters of dirt and stone gives quarters of cobblestone, so those fit as well. Only the server knows.
        if (Kind.of(source).log) {
            return false;
        }
        if (!world.isRemote) {
            final ItemStack piece = Quarters.ofDrops(Drops.of(world, pos, source, null, 0));
            return !piece.isEmpty() && Quarters.same(Quarters.whole(piece), whole);
        }
        return true;
    }

    private static EnumActionResult refill(final EntityPlayer player, final World world, final EnumHand hand, final BlockPos pos, final EnumFacing side, final ItemStack whole) {
        final IBlockState state = world.getBlockState(pos), source = SlantedBlock.source(world, pos, state);
        final IBlockState next = SlantedBlock.total(state) == 1 ? source : SlantedBlock.uncut(state, side);
        final TileEntity entity = world.getTileEntity(pos);
        final int given = entity instanceof SlantedEntity ? Math.max(0, ((SlantedEntity) entity).given() - 1) : 0;
        return next == null ? EnumActionResult.FAIL : set(player, world, hand, side, pos, next, source, given);
    }

    private static EnumActionResult set(final EntityPlayer player, final World world, final EnumHand hand, final EnumFacing face, final BlockPos pos, final IBlockState state, final IBlockState source, final int given) {
        final ItemStack stack = player.getHeldItem(hand);
        if (!player.canPlayerEdit(pos, face, stack)) {
            return EnumActionResult.FAIL;
        }
        for (final AxisAlignedBB box : Shapes.of(world, pos, state)) {
            if (!world.checkNoEntityCollision(box.offset(pos))) {
                return EnumActionResult.FAIL;
            }
        }
        if (world.isRemote) {
            return EnumActionResult.SUCCESS;
        }
        world.setBlockState(pos, state, 11);
        final TileEntity entity = world.getTileEntity(pos);
        if (entity instanceof SlantedEntity) {
            ((SlantedEntity) entity).set(source, given);
        }
        final Block block = source.getBlock();
        final SoundType sound = block.getSoundType(source, world, pos, player);
        world.playSound(null, pos, sound.getPlaceSound(), SoundCategory.BLOCKS, (sound.getVolume() + 1) / 2, sound.getPitch() * 0.8F);
        if (!player.capabilities.isCreativeMode) {
            stack.shrink(1);
        }
        return EnumActionResult.SUCCESS;
    }
}
