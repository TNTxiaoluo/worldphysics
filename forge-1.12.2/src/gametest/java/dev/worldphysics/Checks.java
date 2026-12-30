package dev.worldphysics;

import dev.worldphysics.joml.Vector3d;
import net.minecraft.block.Block;
import net.minecraft.block.BlockButton;
import net.minecraft.block.BlockDirectional;
import net.minecraft.block.BlockLeaves;
import net.minecraft.block.BlockLever;
import net.minecraft.block.BlockLog;
import net.minecraft.block.BlockNewLeaf;
import net.minecraft.block.BlockNewLog;
import net.minecraft.block.BlockOldLog;
import net.minecraft.block.BlockPlanks;
import net.minecraft.block.BlockTorch;
import net.minecraft.block.state.IBlockState;
import net.minecraft.entity.EntityLiving;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.MoverType;
import net.minecraft.entity.item.EntityItem;
import net.minecraft.entity.item.EntityTNTPrimed;
import net.minecraft.entity.projectile.EntitySnowball;
import net.minecraft.entity.projectile.EntityTippedArrow;
import net.minecraft.init.Blocks;
import net.minecraft.init.Items;
import net.minecraft.inventory.Container;
import net.minecraft.inventory.IInventory;
import net.minecraft.inventory.InventoryCrafting;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.crafting.CraftingManager;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.GameType;
import net.minecraft.world.gen.feature.WorldGenAbstractTree;
import net.minecraft.world.gen.feature.WorldGenBigTree;
import net.minecraft.world.gen.feature.WorldGenSavannaTree;
import net.minecraft.world.gen.feature.WorldGenTrees;
import net.minecraft.world.gen.feature.WorldGenCanopyTree;
import net.minecraft.world.gen.feature.WorldGenMegaPineTree;
import net.minecraftforge.common.util.FakePlayer;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import static dev.worldphysics.H.check;
import static dev.worldphysics.H.holding;
import static dev.worldphysics.H.same;
import static dev.worldphysics.H.top;
import static dev.worldphysics.H.turn;

/** What the version for Minecraft 1.12.2 has to do, collapsing, chopping, loads and breaking. Names with alone_ change something for all. */
@SuppressWarnings("unused")
final class Checks {
    static final IBlockState OAK_LEAVES = Blocks.LEAVES.getDefaultState().withProperty(BlockLeaves.DECAYABLE, false);

    static IBlockState log(final EnumFacing.Axis axis) {
        return Blocks.LOG.getDefaultState().withProperty(BlockLog.LOG_AXIS, BlockLog.EnumAxis.fromFacingAxis(axis));
    }

    static IBlockState log(final BlockPlanks.EnumType kind) {
        return kind.getMetadata() < 4 ? Blocks.LOG.getDefaultState().withProperty(BlockOldLog.VARIANT, kind) : Blocks.LOG2.getDefaultState().withProperty(BlockNewLog.VARIANT, kind);
    }

    static IBlockState notch(final int cuts, final EnumFacing front) {
        return SlantedBlock.state(true, EnumFacing.Axis.Y, front, cuts);
    }

    static ItemStack stack(final Block block) {
        return new ItemStack(block);
    }

    // ---- Collapsing

    static void seesaw(final H h) {
        h.floor();
        h.fill(6, 1, 6, 6, 4, 6, Blocks.LOG);
        h.fill(3, 5, 6, 9, 5, 6, Blocks.PLANKS);
        h.set(3, 6, 6, Blocks.DIAMOND_BLOCK);
        h.at(10, () -> {
            h.expect(0);
            h.set(6, 4, 6, Blocks.AIR);
        });
        h.at(14, () -> {
            h.expect(1);
            h.is(Blocks.AIR, 3, 6, 6);
            h.is(Blocks.LOG, 6, 3, 6);
        });
        final double[] tilt = {0};
        for (int t = 14; t < 100; t++) {
            h.at(t, () -> h.structures().forEach(s -> tilt[0] = Math.max(tilt[0], s.body.turnedOver())));
        }
        h.at(101, () -> check(tilt[0] > 10, "tilted only " + tilt[0]));
    }

    static void supportedStays(final H h) {
        h.floor();
        h.fill(2, 1, 2, 2, 5, 2, Blocks.STONEBRICK);
        h.fill(5, 1, 2, 5, 5, 2, Blocks.STONEBRICK);
        h.fill(3, 5, 2, 4, 5, 2, Blocks.PLANKS);
        h.at(5, () -> h.set(5, 1, 2, Blocks.AIR));
        h.at(20, () -> {
            h.expect(0);
            h.set(2, 1, 2, Blocks.AIR);
        });
        h.at(25, () -> h.expect(1));
    }

    private static void tree(final H h, final int x, final int z) {
        for (int dx = -2; dx <= 2; dx++) {
            for (int dz = -2; dz <= 2; dz++) {
                if (dx != 0 || dz != 0) {
                    h.fill(x + dx, 4, z + dz, x + dx, 5, z + dz, Blocks.LEAVES.getDefaultState());
                }
            }
        }
        h.fill(x, 1, z, x, 5, z, Blocks.LOG);
    }

    static void cutTreeFallsAlone(final H h) {
        h.floor();
        tree(h, 3, 6);
        tree(h, 8, 6);
        h.at(10, () -> {
            h.expect(0);
            h.set(3, 1, 6, Blocks.AIR);
        });
        h.at(13, () -> {
            h.expect(1);
            h.is(Blocks.AIR, 3, 5, 6);
            h.is(Blocks.AIR, 2, 5, 6);
            h.is(Blocks.AIR, 1, 4, 4);
            h.is(Blocks.LOG, 8, 5, 6);
            h.is(Blocks.LEAVES, 6, 5, 6);
        });
    }

    static void diagonalBranch(final H h) {
        h.floor();
        final IBlockState acacia = log(BlockPlanks.EnumType.ACACIA);
        h.fill(5, 1, 5, 5, 2, 5, acacia);
        h.set(6, 3, 5, acacia);
        h.set(7, 4, 5, acacia);
        h.set(8, 4, 5, Blocks.STONE);
        h.at(5, () -> h.set(8, 4, 5, Blocks.AIR));
        h.at(10, () -> {
            h.expect(0);
            h.set(5, 1, 5, Blocks.AIR);
        });
        h.at(13, () -> {
            h.expect(1);
            h.is(Blocks.AIR, 7, 4, 5);
        });
    }

    static void torchAndChestComeAlong(final H h) {
        h.floor();
        h.fill(5, 1, 5, 5, 2, 5, Blocks.STONE);
        h.set(5, 3, 5, Blocks.CHEST);
        ((IInventory) h.world.getTileEntity(h.pos(5, 3, 5))).setInventorySlotContents(0, new ItemStack(Items.DIAMOND, 7));
        h.set(6, 2, 5, Blocks.TORCH.getDefaultState().withProperty(BlockTorch.FACING, EnumFacing.EAST));
        h.at(5, () -> h.set(5, 1, 5, Blocks.AIR));
        h.at(12, () -> {
            h.expect(1);
            h.is(Blocks.AIR, 6, 2, 5);
            check(h.entities(EntityItem.class).isEmpty(), "something dropped as an item");
            same("torches", h.count(Blocks.TORCH), 1);
            same("diamonds", content(h.first(), Blocks.CHEST, 0).getCount(), 7);
        });
    }

    static ItemStack content(final FallingStructure s, final Block block, final int slot) {
        for (int i = 0; i < s.states.length; i++) {
            if (s.states[i].getBlock() == block) {
                return ((IInventory) s.tileEntity(i, BlockPos.ORIGIN)).getStackInSlot(slot);
            }
        }
        throw new AssertionError("no " + block);
    }

    static void sandIsLeftToVanilla(final H h) {
        h.floor();
        h.set(5, 1, 5, Blocks.STONE);
        h.fill(5, 2, 5, 5, 3, 5, Blocks.SAND);
        h.at(5, () -> h.set(5, 1, 5, Blocks.AIR));
        h.at(40, () -> {
            h.expect(0);
            h.is(Blocks.SAND, 5, 1, 5);
        });
    }

    static void solidGround(final H h) {
        h.floor();
        h.fill(0, 1, 0, 12, 10, 12, Blocks.STONE);
        h.at(10, () -> h.fill(3, 5, 3, 9, 10, 9, Blocks.AIR));
        h.at(20, () -> h.expect(0));
    }

    private static void generated(final H h, final WorldGenAbstractTree tree, final int wide) {
        h.floor();
        h.fill(4, 1, 4, 9, 1, 9, Blocks.GRASS);
        boolean placed = false;
        for (int i = 0; i < 50 && !placed; i++) {
            tree.setDecorationDefaults();
            placed = tree.generate(h.world, new Random(i), h.pos(6, 2, 6));
        }
        check(placed, "did not grow");
        h.at(10, () -> {
            h.expect(0);
            check(logs(h) > 3, "no trunk");
            h.fill(6, 2, 6, 5 + wide, 2, 5 + wide, Blocks.AIR);
        });
        h.at(20, () -> {
            check(!h.structures().isEmpty(), "did not fall");
            same("logs left floating", logs(h), 0);
        });
    }

    private static int logs(final H h) {
        int count = 0;
        for (int x = -5; x <= 17; x++) {
            for (int z = -5; z <= 17; z++) {
                for (int y = 2; y <= 32; y++) {
                    count += h.get(x, y, z).getBlock() instanceof BlockLog ? 1 : 0;
                }
            }
        }
        return count;
    }

    static void grownAcacia(final H h) {
        generated(h, new WorldGenSavannaTree(true), 1);
    }

    static void grownBigOak(final H h) {
        generated(h, new WorldGenBigTree(true), 1);
    }

    static void grownOak(final H h) {
        generated(h, new WorldGenTrees(true), 1);
    }

    static void grownDarkOak(final H h) {
        generated(h, new WorldGenCanopyTree(true), 2);
    }

    static void hutBlownUp(final H h) {
        h.floor();
        for (final int x : new int[]{4, 8}) {
            for (final int z : new int[]{4, 8}) {
                h.fill(x, 1, z, x, 3, z, Blocks.OAK_FENCE);
            }
        }
        h.fill(3, 4, 3, 9, 4, 9, Blocks.OBSIDIAN);
        h.at(5, () -> {
            h.expect(0);
            final Vec3d c = h.vec(6.5, 1.5, 6.5);
            h.world.createExplosion(null, c.x, c.y, c.z, 6, true);
        });
        h.at(12, () -> {
            check(!h.structures().isEmpty(), "kept floating");
            h.is(Blocks.AIR, 6, 4, 6);
        });
    }

    static void large(final H h) {
        h.floor();
        h.set(6, 1, 6, Blocks.STONE);
        h.fill(1, 2, 1, 11, 23, 11, Blocks.STONEBRICK);
        final long[] start = {0};
        h.at(5, () -> {
            h.expect(0);
            start[0] = System.nanoTime();
            h.set(6, 1, 6, Blocks.AIR);
        });
        h.at(8, () -> {
            h.expect(1);
            h.say("2700 blocks, 3 ticks took " + (System.nanoTime() - start[0]) / 1_000_000 + " ms");
            h.structures().forEach(FallingStructure::discard);
        });
    }

    static void alone_switchedOff(final H h) {
        h.floor();
        h.fill(5, 1, 5, 5, 2, 5, Blocks.STONE);
        Config.enabled = false;
        h.set(5, 1, 5, Blocks.AIR);
        h.at(5, () -> {
            final int count = h.structures().size();
            Config.enabled = true;
            same("moved while switched off", count, 0);
            h.is(Blocks.STONE, 5, 2, 5);
        });
    }

    static void lavaAndWater(final H h) {
        h.floor();
        h.fill(2, 1, 2, 10, 4, 10, Blocks.BEDROCK);
        h.fill(3, 1, 3, 9, 4, 9, Blocks.AIR);
        h.fill(3, 1, 3, 9, 2, 9, Blocks.LAVA);
        h.set(6, 3, 6, Blocks.FLOWING_WATER);
        h.at(150, () -> h.expect(0));
    }

    static void diamondT(final H h) {
        h.floor();
        h.fill(6, 1, 6, 6, 4, 6, log(BlockPlanks.EnumType.JUNGLE));
        h.fill(6, 5, 6, 6, 6, 6, Blocks.DIAMOND_BLOCK);
        h.fill(4, 7, 6, 9, 7, 6, Blocks.DIAMOND_BLOCK);
        h.at(5, () -> h.world.destroyBlock(h.pos(6, 5, 6), false));
        h.at(9, () -> {
            h.expect(1);
            h.is(Blocks.AIR, 4, 7, 6);
        });
    }

    static void alone_clear(final H h) {
        h.floor();
        h.fill(5, 1, 5, 5, 2, 5, Blocks.STONE);
        h.at(5, () -> h.set(5, 1, 5, Blocks.AIR));
        h.at(10, () -> {
            h.expect(1);
            h.world.getMinecraftServer().getCommandManager().executeCommand(h.world.getMinecraftServer(), "worldphysics clear");
        });
        h.at(15, () -> check(Structures.in(h.world).isEmpty(), "left over"));
    }

    // ---- Loads

    static void lapisOnTrunk(final H h) {
        h.floor();
        h.fill(9, 1, 6, 9, 7, 6, Blocks.LOG);
        h.fill(7, 6, 6, 8, 6, 6, Blocks.LAPIS_BLOCK);
        h.at(40, () -> {
            h.expect(0);
            h.fill(6, 6, 5, 8, 6, 7, Blocks.LAPIS_BLOCK);
        });
        h.at(80, () -> {
            check(!h.structures().isEmpty(), "nine blocks hold");
            h.is(Blocks.AIR, 7, 6, 6);
            h.is(Blocks.LOG, 9, 6, 6);
        });
    }

    static void materials(final H h) {
        final IBlockState[] blocks = {Blocks.DIRT.getDefaultState(), Blocks.STONE.getDefaultState(), Blocks.PLANKS.getDefaultState(), log(EnumFacing.Axis.X), Blocks.IRON_BLOCK.getDefaultState(), Blocks.GLASS.getDefaultState()};
        final int[] holds = {2, 5, 10, 11, 8, 4};
        for (int i = 0; i < blocks.length; i++) {
            final int z = 1 + 2 * i;
            h.fill(0, 0, z, 0, 5, z, Blocks.BEDROCK);
            for (int x = 1; x <= holds[i]; x++) {
                h.set(x, 5, z, blocks[i]);
            }
        }
        h.at(40, () -> {
            for (int i = 0; i < blocks.length; i++) {
                h.is(blocks[i].getBlock(), holds[i], 5, 1 + 2 * i);
            }
            h.set(3, 5, 1, Blocks.DIRT);
            h.set(6, 5, 3, Blocks.STONE);
            h.set(11, 5, 5, Blocks.PLANKS);
            h.set(12, 5, 5, Blocks.PLANKS);
            h.set(5, 5, 11, Blocks.GLASS);
        });
        h.at(80, () -> {
            for (final int i : new int[]{0, 1, 2, 5}) {
                h.is(Blocks.AIR, 1, 5, 1 + 2 * i);
            }
            h.is(Blocks.LOG, 1, 5, 7);
            h.is(Blocks.IRON_BLOCK, 1, 5, 9);
        });
    }

    static void bridge(final H h) {
        h.fill(1, 0, 6, 1, 4, 6, Blocks.BEDROCK);
        h.fill(11, 0, 6, 11, 4, 6, Blocks.BEDROCK);
        h.fill(2, 4, 6, 10, 4, 6, Blocks.STONE);
        h.at(40, () -> {
            h.expect(0);
            h.set(10, 4, 6, Blocks.AIR);
        });
        h.at(60, () -> {
            for (int x = 2; x <= 10; x++) {
                h.is(Blocks.AIR, x, 4, 6);
            }
        });
    }

    static void trunkSnaps(final H h) {
        h.floor();
        h.fill(9, 1, 6, 9, 7, 6, Blocks.LOG);
        h.fill(5, 5, 6, 8, 7, 6, Blocks.IRON_BLOCK);
        h.at(50, () -> {
            h.expect(1);
            h.is(Blocks.AIR, 9, 5, 6);
            h.is(Blocks.LOG, 9, 4, 6);
        });
    }

    static void houseStands(final H h) {
        h.floor();
        h.fill(1, 1, 1, 11, 4, 11, Blocks.COBBLESTONE);
        h.fill(2, 1, 2, 10, 4, 10, Blocks.AIR);
        h.fill(0, 5, 0, 12, 5, 12, Blocks.PLANKS);
        h.fill(4, 2, 1, 8, 3, 1, Blocks.GLASS);
        h.fill(6, 1, 11, 6, 2, 11, Blocks.AIR);
        h.at(40, () -> {
            h.expect(0);
            h.fill(5, 1, 11, 7, 3, 11, Blocks.AIR);
            h.set(6, 5, 6, Blocks.AIR);
            h.set(1, 2, 6, Blocks.AIR);
        });
        h.at(80, () -> {
            h.expect(0);
            h.is(Blocks.PLANKS, 5, 5, 6);
        });
    }

    static void ceilings(final H h) {
        for (final int z : new int[]{0, 7}) {
            h.fill(0, 0, z, 0, 8, z + 5, Blocks.BEDROCK);
            h.fill(12, 0, z, 12, 8, z + 5, Blocks.BEDROCK);
        }
        h.fill(1, 4, 0, 11, 8, 5, Blocks.STONE);
        // The dirt comes once everything around it has been looked at, or it falls because of the walls.
        h.at(60, () -> {
            for (int x = 1; x <= 11; x++) {
                for (int z = 7; z <= 12; z++) {
                    h.world.setBlockState(h.pos(x, 6, z), Blocks.DIRT.getDefaultState(), 2);
                }
            }
        });
        h.at(80, () -> {
            h.expect(0);
            h.set(6, 4, 3, Blocks.AIR);
            h.set(6, 6, 10, Blocks.AIR);
        });
        h.at(120, () -> {
            h.is(Blocks.STONE, 6, 5, 3);
            h.is(Blocks.AIR, 5, 6, 9);
        });
    }

    // ---- Chopping

    private static void fell(final H h, final EnumFacing side) {
        h.walls();
        tree(h, 6, 6);
        final FakePlayer player = h.player(Items.IRON_AXE);
        final ItemStack oak = stack(Blocks.LOG);
        h.at(5, () -> h.hit(player, 6, 2, 6, side));
        h.at(15, () -> {
            h.expect(0);
            final IBlockState cut = h.get(6, 2, 6);
            check(cut.getBlock() instanceof SlantedBlock && ((SlantedBlock) cut.getBlock()).front == side && cut.getValue(SlantedBlock.CUTS) == 1, "cut into " + cut);
            same("quarters", h.quarters(oak), 1);
            h.hit(player, 6, 2, 6, side);
        });
        h.at(18, () -> {
            h.expect(1);
            same("cuts", h.get(6, 2, 6).getValue(SlantedBlock.CUTS), 2);
            h.is(Blocks.AIR, 6, 3, 6);
            h.is(Blocks.AIR, 6, 5, 7);
            check(h.quarters(oak) == 2 && h.items(Item.getItemFromBlock(Blocks.LOG)) == 0, "quarters " + h.quarters(oak));
            same("damage of the axe", player.getHeldItemMainhand().getItemDamage(), 1);
        });
        h.at(110, () -> {
            final FallingStructure tree = h.first();
            final Vec3d way = tree.position().subtract(h.vec(6.5, 2.5, 6.5));
            final double toward = way.x * side.getXOffset() + way.z * side.getZOffset(), aside = Math.abs(way.x * side.getZOffset()) + Math.abs(way.z * side.getXOffset());
            check(toward > 2 && aside < 0.7 && tree.body.turnedOver() > 60, "fell " + toward + " towards the notch, " + aside + " aside, tilt " + tree.body.turnedOver());
        });
    }

    static void fellsNorth(final H h) {
        fell(h, EnumFacing.NORTH);
    }

    static void fellsSouth(final H h) {
        fell(h, EnumFacing.SOUTH);
    }

    static void fellsWest(final H h) {
        fell(h, EnumFacing.WEST);
    }

    static void fellsEast(final H h) {
        fell(h, EnumFacing.EAST);
    }

    static void thickTrunk(final H h) {
        h.floor();
        h.fill(5, 1, 5, 6, 8, 6, log(BlockPlanks.EnumType.DARK_OAK));
        final FakePlayer player = h.player(Items.IRON_AXE);
        final int[][] trunk = {{5, 5}, {6, 5}, {5, 6}, {6, 6}};
        for (int i = 0; i < 4; i++) {
            final int[] at = trunk[i];
            h.at(5 + 5 * i, () -> {
                h.expect(0);
                h.hit(player, at[0], 2, at[1], EnumFacing.NORTH);
                h.hit(player, at[0], 2, at[1], EnumFacing.NORTH);
            });
        }
        h.at(28, () -> h.expect(1));
        h.at(140, () -> check(-top(h.first()).z > 0.7, "fell the wrong way: " + top(h.first())));
    }

    private static void bump(final H h, final EnumFacing push, final EnumFacing... sides) {
        h.floor();
        h.fill(6, 1, 6, 6, 6, 6, log(BlockPlanks.EnumType.BIRCH));
        h.set(6, 7, 6, OAK_LEAVES);
        final FakePlayer player = h.player(Items.IRON_AXE);
        for (final EnumFacing side : sides) {
            h.hit(player, 6, 2, 6, side);
        }
        final float angle = (float) Math.atan2(push.getZOffset(), push.getXOffset());
        final Vec3d feet = h.vec(6.5, 1, 6.5), way = new Vec3d(push.getDirectionVec());
        h.at(20, () -> {
            h.expect(0);
            same("quarters", h.quarters(new ItemStack(Blocks.LOG, 1, 2)), sides.length);
            Vec3d at = feet.subtract(way.scale(3));
            player.setPosition(at.x, at.y, at.z);
            Bumping.receive(player, h.pos(6, 2, 6), angle);
            h.expect(0);
            at = feet.subtract(way.scale(0.81));
            player.setPosition(at.x, at.y, at.z);
            Bumping.receive(player, h.pos(6, 2, 6), angle);
        });
        h.at(22, () -> {
            h.expect(1);
            check(h.get(6, 2, 6).getBlock() instanceof SlantedBlock, "the stump is gone");
        });
        h.at(115, () -> check(top(h.first()).dot(push.getXOffset(), 0, push.getZOffset()) > 0.7, "fell the wrong way: " + top(h.first())));
    }

    static void bumpOverNotch(final H h) {
        bump(h, EnumFacing.NORTH, EnumFacing.NORTH, EnumFacing.SOUTH);
    }

    static void bumpAlongRidge(final H h) {
        bump(h, EnumFacing.EAST, EnumFacing.NORTH, EnumFacing.SOUTH);
    }

    static void bumpPencil(final H h) {
        bump(h, EnumFacing.WEST, EnumFacing.NORTH, EnumFacing.EAST, EnumFacing.SOUTH, EnumFacing.WEST);
    }

    static void bumpBackwards(final H h) {
        bump(h, EnumFacing.EAST, EnumFacing.WEST);
    }

    static void lastHitDecides(final H h) {
        h.floor();
        h.fill(6, 1, 6, 6, 6, 6, Blocks.LOG);
        final FakePlayer player = h.player(Items.IRON_AXE);
        for (final EnumFacing side : new EnumFacing[]{EnumFacing.NORTH, EnumFacing.SOUTH, EnumFacing.EAST, EnumFacing.EAST}) {
            h.hit(player, 6, 2, 6, side);
        }
        h.at(100, () -> {
            h.is(Blocks.AIR, 6, 2, 6);
            same("quarters", h.quarters(stack(Blocks.LOG)), 4);
            check(top(h.first()).x > 0.7, "fell the wrong way: " + top(h.first()));
        });
    }

    static void everyFullBlock(final H h) {
        h.floor();
        final Block[] blocks = {Blocks.STONE, Blocks.GRASS, Blocks.PLANKS, Blocks.DIAMOND_ORE, Blocks.SAND, Blocks.CHEST, Blocks.CLAY, Blocks.GLASS, Blocks.OBSIDIAN};
        final FakePlayer player = h.player(Items.IRON_PICKAXE);
        for (int i = 0; i < blocks.length; i++) {
            h.set(i + 2, 1, 6, blocks[i]);
        }
        for (int i = 0; i < blocks.length; i++) {
            final int x = i + 2;
            final boolean cuts = blocks[i] != Blocks.SAND && blocks[i] != Blocks.CHEST;
            final float whole = h.get(x, 1, 6).getPlayerRelativeBlockHardness(player, h.world, h.pos(x, 1, 6));
            h.hit(player, x, 1, 6, EnumFacing.NORTH);
            same(blocks[i] + " cut", h.get(x, 1, 6).getBlock() instanceof SlantedBlock, cuts);
            if (cuts) {
                check(SlantedBlock.source(h.world, h.pos(x, 1, 6), h.get(x, 1, 6)).getBlock() == blocks[i], "source of " + blocks[i]);
                final float later = h.get(x, 1, 6).getPlayerRelativeBlockHardness(player, h.world, h.pos(x, 1, 6));
                check(Math.abs(later - whole) < 1.0E-6, blocks[i] + " speed changed from " + whole + " to " + later);
                final TileEntity loaded = TileEntity.create(h.world, h.world.getTileEntity(h.pos(x, 1, 6)).writeToNBT(new NBTTagCompound()));
                check(((SlantedEntity) loaded).source().getBlock() == blocks[i], "saved source of " + blocks[i]);
                for (final EnumFacing side : new EnumFacing[]{EnumFacing.SOUTH, EnumFacing.EAST, EnumFacing.EAST}) {
                    h.hit(player, x, 1, 6, side);
                }
            }
            h.is(Blocks.AIR, x, 1, 6);
        }
        h.at(5, () -> {
            check(h.quarters(stack(Blocks.COBBLESTONE)) == 4 && h.items(Item.getItemFromBlock(Blocks.COBBLESTONE)) == 0, "stone gave " + h.quarters(stack(Blocks.COBBLESTONE)));
            same("dirt", h.quarters(stack(Blocks.DIRT)), 4);
            same("planks", h.quarters(stack(Blocks.PLANKS)), 4);
            check(h.items(Items.DIAMOND) == 1 && h.quarters(stack(Blocks.DIAMOND_ORE)) == 0, "ore gave " + h.items(Items.DIAMOND));
            check(h.items(Item.getItemFromBlock(Blocks.SAND)) == 1 && h.items(Item.getItemFromBlock(Blocks.CHEST)) == 1, "sand or chest");
            same("clay", h.items(Items.CLAY_BALL), 4);
            check(h.quarters(stack(Blocks.GLASS)) == 0 && h.quarters(stack(Blocks.OBSIDIAN)) == 0, "glass or obsidian");
        });
    }

    static void crafting(final H h) {
        int recipes = 0;
        for (final net.minecraft.util.ResourceLocation id : CraftingManager.REGISTRY.getKeys()) {
            recipes += id.getNamespace().equals(WorldPhysics.MOD_ID) ? 1 : 0;
        }
        h.say(recipes + " recipes");
        check(recipes > 100, "only " + recipes + " recipes");
        final Block[] kinds = {Blocks.COBBLESTONE, Blocks.DIRT, Blocks.LOG, Blocks.LOG2, Blocks.PLANKS};
        for (final Block block : kinds) {
            for (final Block other : new Block[]{block, Blocks.IRON_BLOCK}) {
                final InventoryCrafting grid = new InventoryCrafting(new Container() {
                    @Override
                    public boolean canInteractWith(final EntityPlayer player) {
                        return true;
                    }

                    @Override
                    public void onCraftMatrixChanged(final IInventory inventory) {
                    }
                }, 2, 2);
                for (int i = 0; i < 4; i++) {
                    grid.setInventorySlotContents(i, Quarters.of(stack(i == 3 ? other : block)));
                }
                final ItemStack made = CraftingManager.findMatchingResult(grid, h.world);
                check(block == other ? made.getItem() == Item.getItemFromBlock(block) && made.getCount() == 1 : made.isEmpty(), block + " crafted " + made);
            }
        }
    }

    static void amountOfWood(final H h) {
        h.floor();
        final BlockPlanks.EnumType[] kinds = {BlockPlanks.EnumType.BIRCH, BlockPlanks.EnumType.SPRUCE, BlockPlanks.EnumType.ACACIA, BlockPlanks.EnumType.JUNGLE};
        final int[][] at = {{3, 3}, {9, 3}, {3, 9}, {9, 9}};
        for (int i = 0; i < 4; i++) {
            h.set(at[i][0], 1, at[i][1], log(kinds[i]));
        }
        final FakePlayer player = h.player(Items.IRON_AXE), sneaking = h.player(Items.IRON_AXE), creative = h.player(GameType.CREATIVE, new ItemStack(Items.IRON_AXE));
        sneaking.setSneaking(true);
        final IBlockState log = h.get(3, 1, 3);
        final float ratio = log.getPlayerRelativeBlockHardness(player, h.world, h.pos(3, 1, 3)) / log.getPlayerRelativeBlockHardness(sneaking, h.world, h.pos(3, 1, 3));
        check(Math.abs(ratio - 4) < 0.01, "speed ratio " + ratio);
        for (int i = 0; i < 4; i++) {
            h.hit(player, 3, 1, 3, EnumFacing.NORTH);
            h.hit(creative, 9, 1, 9, EnumFacing.NORTH);
        }
        h.hit(sneaking, 9, 1, 3, EnumFacing.NORTH);
        h.hit(player, 3, 1, 9, EnumFacing.EAST);
        h.hit(sneaking, 3, 1, 9, EnumFacing.EAST);
        h.at(5, () -> {
            for (final int[] p : at) {
                h.is(Blocks.AIR, p[0], 1, p[1]);
            }
            same("birch", h.quarters(new ItemStack(Blocks.LOG, 1, 2)), 4);
            same("spruce", h.items(Item.getItemFromBlock(Blocks.LOG)), 1);
            same("acacia", h.quarters(new ItemStack(Blocks.LOG2, 1, 0)), 4);
            same("jungle", h.quarters(new ItemStack(Blocks.LOG, 1, 3)), 0);
        });
    }

    static void fallenLogCanBeChopped(final H h) {
        h.floor();
        h.set(5, 1, 6, Blocks.STONE);
        h.fill(5, 2, 6, 8, 2, 6, log(EnumFacing.Axis.X));
        h.at(5, () -> h.set(5, 1, 6, Blocks.AIR));
        final FakePlayer player = h.player(Items.IRON_AXE);
        h.at(40, () -> {
            final FallingStructure s = h.first();
            final Vec3d eye = s.toWorld(new Vec3d(s.cells[0] - 0.5, s.cells[1] + 0.5, s.cells[2] + 2.5));
            player.setPosition(eye.x, eye.y - player.getEyeHeight(), eye.z);
            Hitting.breakBlock(h.world, player, s, 0, EnumFacing.WEST);
            check(s.states[0].getBlock() instanceof SlantedBlock && ((SlantedBlock) s.states[0].getBlock()).front == EnumFacing.SOUTH, "wrong cut " + s.states[0]);
            Hitting.breakBlock(h.world, player, s, 0, EnumFacing.SOUTH);
        });
        h.at(50, () -> {
            same("quarters", h.quarters(stack(Blocks.LOG)), 2);
            h.expect(1);
        });
    }

    static void refill(final H h) {
        final IBlockState[] blocks = {Blocks.GRASS.getDefaultState(), Blocks.STONE.getDefaultState(), Blocks.PLANKS.getDefaultState(), log(BlockPlanks.EnumType.BIRCH), log(EnumFacing.Axis.X)};
        final ItemStack[] pieces = {stack(Blocks.DIRT), stack(Blocks.COBBLESTONE), stack(Blocks.PLANKS), new ItemStack(Blocks.LOG, 1, 2), stack(Blocks.LOG)};
        final FakePlayer player = h.player(Items.DIAMOND_PICKAXE);
        for (int i = 0; i < blocks.length; i++) {
            final int x = 2 + 2 * i;
            h.set(x, 0, 6, Blocks.BEDROCK);
            h.set(x, 1, 6, blocks[i]);
            holding(player, new ItemStack(Items.DIAMOND_PICKAXE));
            h.hit(player, x, 1, 6, EnumFacing.NORTH);
            h.hit(player, x, 1, 6, EnumFacing.SOUTH);
            h.hit(player, x, 1, 6, EnumFacing.NORTH);
            final ItemStack held = Quarters.of(pieces[i]);
            held.setCount(8);
            holding(player, held);
            for (int left = 2; left >= 0; left--) {
                h.use(player, x, 1, 6, EnumFacing.NORTH);
                final IBlockState now = h.get(x, 1, 6);
                check(left == 0 ? now == blocks[i] : now.getBlock() instanceof SlantedBlock && SlantedBlock.total(now) == left, blocks[i] + " is now " + now + " with " + left + " to go");
            }
            same("quarters left", held.getCount(), 5);
        }
    }

    static void quarterAlone(final H h) {
        h.floor();
        h.set(6, 1, 6, Blocks.BEDROCK);
        final ItemStack dirt = Quarters.of(stack(Blocks.DIRT));
        dirt.setCount(9);
        final FakePlayer player = holding(h.player((Item) null), dirt);
        h.use(player, 3, 0, 6, EnumFacing.UP);
        final IBlockState alone = h.get(3, 1, 6);
        check(alone.getBlock() instanceof SlantedBlock && SlantedBlock.total(alone) == 3, "no slope: " + alone);
        h.use(player, 6, 1, 6, EnumFacing.EAST);
        final IBlockState beside = h.get(7, 1, 6);
        check(beside.getBlock() instanceof SlantedBlock && ((SlantedBlock) beside.getBlock()).front == EnumFacing.EAST, "against a wall: " + beside);
        holding(player, Quarters.of(stack(Blocks.PLANKS)));
        h.use(player, 7, 1, 6, EnumFacing.UP);
        same("cut after another material", SlantedBlock.total(h.get(7, 1, 6)), 3);
        holding(player, dirt);
        for (int i = 0; i < 3; i++) {
            h.use(player, 7, 1, 6, EnumFacing.UP);
        }
        h.is(Blocks.DIRT, 7, 1, 6);
        same("quarters left", dirt.getCount(), 4);
        holding(player, new ItemStack(Items.DIAMOND_SHOVEL));
        h.hit(player, 3, 1, 6, EnumFacing.NORTH);
        h.is(Blocks.AIR, 3, 1, 6);
        h.at(2, () -> same("given back", h.quarters(stack(Blocks.DIRT)), 1));
    }

    // ---- Realism

    static void gallows(final H h) {
        h.floor();
        h.set(6, 1, 6, notch(16, EnumFacing.NORTH));
        h.fill(6, 2, 6, 6, 6, 6, Blocks.LOG);
        h.at(10, () -> h.expect(0));
        h.at(11, () -> h.fill(2, 6, 6, 5, 6, 6, log(EnumFacing.Axis.X)));
        h.at(18, () -> h.expect(1));
    }

    static void fallingStoneHurts(final H h) {
        h.floor();
        h.set(6, 6, 6, Blocks.BEDROCK);
        h.fill(6, 7, 6, 6, 8, 6, Blocks.STONE);
        final EntityLivingBase below = h.victim(6.5, 1, 6.5), beside = h.victim(8.5, 1, 6.5);
        h.at(5, () -> h.set(6, 6, 6, Blocks.AIR));
        h.at(60, () -> {
            h.say("below " + below.getHealth() + ", beside " + beside.getHealth());
            check(below.getHealth() < 12, "hardly hurt: " + below.getHealth());
            same("health next to it", beside.getHealth(), 20F);
        });
    }

    static void fallingTreeKills(final H h) {
        h.floor();
        h.set(6, 1, 10, notch(1, EnumFacing.NORTH));
        h.fill(6, 2, 10, 6, 9, 10, Blocks.LOG);
        final EntityLivingBase front = h.victim(6.5, 1, 4.5), behind = h.victim(6.5, 1, 11.8);
        h.at(5, () -> h.set(6, 1, 10, notch(2, EnumFacing.NORTH)));
        h.at(110, () -> {
            check(front.getHealth() <= 0, "survived with " + front.getHealth());
            same("health behind it", behind.getHealth(), 20F);
        });
    }

    // ---- Structures

    static void savedAndLoaded(final H h) {
        h.floor();
        h.fill(6, 1, 6, 6, 5, 6, Blocks.STONE);
        h.set(6, 6, 6, Blocks.PLANKS);
        h.set(7, 6, 6, Blocks.CHEST);
        h.set(5, 6, 6, SlantedBlock.state(false, EnumFacing.Axis.Y, EnumFacing.NORTH, 1));
        ((SlantedEntity) h.world.getTileEntity(h.pos(5, 6, 6))).set(Blocks.COBBLESTONE.getDefaultState(), 1);
        ((IInventory) h.world.getTileEntity(h.pos(7, 6, 6))).setInventorySlotContents(3, new ItemStack(Items.DIAMOND, 7));
        h.at(5, () -> h.fill(6, 1, 6, 6, 5, 6, Blocks.AIR));
        final Vector3d at = new Vector3d(), speed = new Vector3d();
        final NBTTagCompound tag = new NBTTagCompound();
        h.at(14, () -> {
            h.expect(1);
            final FallingStructure s = h.first();
            at.set(s.body.position);
            speed.set(s.body.velocity);
            check(s.writeToNBTOptional(tag), "not saved");
            s.discard();
            h.expect(0);
        });
        h.at(16, () -> {
            h.world.spawnEntity(net.minecraft.entity.EntityList.createEntityFromNBT(tag, h.world));
            final FallingStructure n = h.first();
            check(n.body.position.distance(at) < 1e-9 && n.body.velocity.distance(speed) < 1e-9, "moved while loading");
            boolean cobble = false;
            for (final IBlockState source : n.sources) {
                cobble |= source != null && source.getBlock() == Blocks.COBBLESTONE;
            }
            check(n.states.length == 3 && cobble, "blocks");
        });
        final FakePlayer player = h.player(Items.IRON_AXE);
        player.setSneaking(true);
        h.at(60, () -> {
            final FallingStructure s = h.first();
            for (int i = 0; i < s.states.length; i++) {
                if (s.states[i].getBlock() == Blocks.CHEST) {
                    Hitting.breakBlock(h.world, player, s, i, EnumFacing.UP);
                    return;
                }
            }
            throw new AssertionError("no chest");
        });
        h.at(65, () -> check(h.items(Items.DIAMOND) == 7 && h.items(Item.getItemFromBlock(Blocks.CHEST)) == 1, "gave " + h.items(Items.DIAMOND) + " diamonds"));
    }

    static void splits(final H h) {
        h.floor();
        h.set(6, 1, 6, Blocks.STONE);
        h.fill(4, 2, 6, 8, 2, 6, log(EnumFacing.Axis.X));
        h.at(5, () -> h.set(6, 1, 6, Blocks.AIR));
        final FakePlayer player = h.player(Items.IRON_AXE);
        player.setSneaking(true);
        h.at(50, () -> {
            final FallingStructure s = h.first();
            check(s.body.asleep(), "still moving");
            Hitting.breakBlock(h.world, player, s, s.cell(h.pos(6, 2, 6)), EnumFacing.UP);
        });
        h.at(80, () -> {
            h.expect(2);
            check(h.structures().stream().allMatch(s -> s.states.length == 2 && s.body.asleep()), "parts");
            same("logs", h.items(Item.getItemFromBlock(Blocks.LOG)), 1);
        });
    }

    static void standing(final H h) {
        h.floor();
        h.fill(4, 1, 4, 4, 2, 4, Blocks.STONE);
        h.fill(4, 3, 4, 8, 3, 8, Blocks.PLANKS);
        final EntityLiving rider = h.victim(6.5, 4, 6.5), runner = h.victim(1.5, 1, 6.5);
        h.at(10, () -> h.fill(4, 1, 4, 4, 2, 4, Blocks.AIR));
        for (int t = 2; t < 100; t++) {
            h.at(t, () -> rider.move(MoverType.SELF, 0, -0.5, 0));
        }
        for (int t = 100; t < 140; t++) {
            h.at(t, () -> runner.move(MoverType.SELF, 0.2, -0.1, 0));
        }
        h.at(141, () -> {
            final double up = rider.posY - h.zero.getY() - 1, x = runner.posX - h.zero.getX();
            h.say("rider " + up + " above the ground, runner at " + x);
            check(up > 0.9 && up < 1.1 && rider.onGround, "rider at " + up);
            check(x < 4, "walked through");
        });
    }

    static void leavesBreak(final H h) {
        h.walls();
        for (int y = 4; y <= 7; y++) {
            for (int dx = -2; dx <= 2; dx++) {
                for (int dz = -2; dz <= 2; dz++) {
                    final int side = Math.abs(dx) + Math.abs(dz);
                    if ((side > 0 || y == 7) && side < (y < 6 ? 4 : 2)) {
                        h.set(3 + dx, y, 6 + dz, Blocks.LEAVES);
                    }
                }
            }
        }
        h.fill(3, 1, 6, 3, 6, 6, Blocks.LOG);
        h.at(5, () -> {
            CollapseManager.INSTANCE.pushNext(h.world, h.pos(3, 1, 6), new Vector3d(1, 0, 0));
            h.set(3, 1, 6, Blocks.AIR);
        });
        h.at(240, () -> {
            final int left = h.count(Blocks.LEAVES);
            h.say(left + " of 49 leaves left");
            check(h.first().body.turnedOver() > 60 && left <= 49 && left > 24, "tilt " + h.first().body.turnedOver() + ", leaves " + left);
        });
    }

    /** Hanging leaves shatter when they come down hard. */
    static void leavesShatter(final H h) {
        h.walls();
        h.fill(4, 12, 4, 8, 14, 8, Blocks.LEAVES);
        h.set(6, 13, 6, Blocks.LOG);
        h.loose(4, 12, 4, 8, 14, 8);
        h.at(80, () -> {
            h.say(h.count(Blocks.LEAVES) + " of 74 leaves left");
            check(h.count(Blocks.LEAVES) < 66, h.count(Blocks.LEAVES) + " leaves left");
        });
    }

    static void tnt(final H h) {
        h.floor();
        h.fill(3, 2, 5, 9, 2, 7, Blocks.PLANKS);
        h.set(9, 3, 6, Blocks.TNT);
        h.set(3, 3, 6, Blocks.OBSIDIAN);
        h.loose();
        h.at(40, () -> {
            final int before = h.structures().stream().mapToInt(s -> s.states.length).sum();
            same("blocks", before, 23);
            final Vec3d at = h.vec(8, 2.6, 6.5);
            h.world.createExplosion(null, at.x, at.y, at.z, 4, true);
            final int after = h.structures().stream().mapToInt(s -> s.states.length).sum();
            final double fastest = h.structures().stream().mapToDouble(s -> s.body.velocity.length()).max().orElse(0);
            h.say(after + " blocks left, fastest " + fastest);
            check(after < before - 5 && after >= 1 && h.count(Blocks.OBSIDIAN) == 1, "blocks after " + after);
            check(fastest > 1 && fastest < 30, "speed " + fastest);
            same("second TNT", h.entities(EntityTNTPrimed.class).size(), 1);
        });
    }

    static void water(final H h) {
        h.floor();
        h.fill(1, 1, 1, 11, 4, 11, Blocks.BEDROCK);
        h.fill(2, 1, 2, 10, 4, 10, Blocks.WATER);
        h.fill(4, 6, 4, 4, 6, 6, Blocks.PLANKS);
        h.fill(8, 6, 4, 8, 6, 6, Blocks.STONE);
        h.at(200, () -> {
            h.expect(2);
            for (final FallingStructure s : h.structures()) {
                final double y = h.height(s);
                check(s.states[0].getBlock() == Blocks.STONE ? y < 0.7 : y > 3 && y < 4.5, s.states[0] + " at " + y);
            }
        });
    }

    static void wakesUp(final H h) {
        h.floor();
        h.set(6, 3, 6, Blocks.BEDROCK);
        h.set(6, 5, 6, Blocks.STONE);
        h.at(50, () -> {
            h.expect(1);
            check(h.first().body.asleep(), "not at rest");
            h.set(6, 3, 6, Blocks.AIR);
        });
        h.at(80, () -> check(h.height(h.first()) < 0.6, "hangs at " + h.height(h.first())));
    }

    static void shapes(final H h) {
        h.floor();
        h.fill(2, 4, 2, 4, 4, 4, Blocks.STONE_SLAB);
        h.fill(8, 4, 3, 8, 6, 3, Blocks.OAK_FENCE);
        final FallingStructure slab = h.loose(2, 4, 2, 4, 4, 4), post = h.loose(8, 4, 3, 8, 6, 3);
        post.body.spin.set(0.8, 0, 0.3);
        h.at(100, () -> {
            check(Math.abs(h.height(slab) - 0.25) < 0.02 && slab.body.asleep(), "slab at " + h.height(slab));
            check(Math.abs(h.height(post) - 0.125) < 0.02 && post.body.turnedOver() > 80, "post at " + h.height(post));
        });
    }

    static void beams(final H h) {
        h.floor();
        h.fill(6, 1, 1, 6, 1, 11, Blocks.BEDROCK);
        h.fill(2, 6, 3, 10, 6, 3, Blocks.STONEBRICK);
        h.fill(2, 6, 6, 10, 6, 6, log(EnumFacing.Axis.X));
        h.fill(2, 6, 9, 10, 6, 9, Blocks.IRON_BLOCK);
        h.loose(2, 6, 3, 10, 6, 3);
        final FallingStructure log = h.loose(2, 6, 6, 10, 6, 6), iron = h.loose(2, 6, 9, 10, 6, 9);
        h.at(90, () -> {
            final long stones = h.structures().stream().filter(s -> s.states[0].getBlock() == Blocks.STONEBRICK).count();
            check(stones >= 2 && h.count(Blocks.STONEBRICK) == 9, "stone in " + stones);
            check(log.states.length == 9 && iron.states.length == 9, "log " + log.states.length + ", iron " + iron.states.length);
        });
    }

    static void fragile(final H h) {
        h.floor();
        h.set(3, 1, 3, Blocks.HAY_BLOCK);
        h.set(3, 7, 3, Blocks.GLASS);
        h.set(9, 6, 3, Blocks.GLASS);
        final FallingStructure soft = h.loose(3, 7, 3, 3, 7, 3), hard = h.loose(9, 6, 3, 9, 6, 3);
        h.fill(5, 1, 8, 5, 3, 10, Blocks.BEDROCK);
        h.fill(7, 1, 8, 7, 3, 10, Blocks.BEDROCK);
        h.fill(6, 3, 8, 6, 3, 10, Blocks.GLASS);
        h.set(6, 9, 9, Blocks.STONE);
        final FallingStructure stone = h.loose(6, 9, 9, 6, 9, 9);
        h.at(80, () -> {
            check(!soft.isDead && hard.isDead, "on hay " + !soft.isDead + ", on rock " + !hard.isDead);
            h.is(Blocks.AIR, 6, 3, 9);
            check(h.height(stone) < 0.6, "stone at " + h.height(stone));
        });
    }

    static void grip(final H h) {
        h.floor();
        h.fill(0, 0, 1, 12, 0, 4, Blocks.PACKED_ICE);
        h.set(1, 1, 2, Blocks.STONE);
        h.set(1, 1, 7, Blocks.STONE);
        final FallingStructure ice = h.loose(1, 1, 2, 1, 1, 2), rock = h.loose(1, 1, 7, 1, 1, 7);
        ice.body.velocity.set(4, 0, 0);
        rock.body.velocity.set(4, 0, 0);
        final double from = ice.posX;
        h.fill(8, 1, 9, 10, 1, 11, Blocks.SLIME_BLOCK);
        h.set(9, 8, 10, Blocks.STONE);
        final FallingStructure ball = h.loose(9, 8, 10, 9, 8, 10);
        final double[] top = {0};
        final boolean[] low = {false};
        for (int t = 5; t < 80; t++) {
            h.at(t, () -> {
                low[0] |= h.height(ball) < 2.2;
                top[0] = low[0] ? Math.max(top[0], h.height(ball) - 1.5) : 0;
            });
        }
        h.at(40, () -> check(ice.posX - from > 5 && rock.posX - from < 2, "ice " + (ice.posX - from) + " rock " + (rock.posX - from)));
        h.at(81, () -> check(top[0] > 2 && top[0] < 5, "bounced to " + top[0]));
    }

    static void arrows(final H h) {
        h.floor();
        h.fill(6, 1, 4, 6, 3, 8, Blocks.PLANKS);
        final FallingStructure wall = h.loose();
        final Vec3d at = h.vec(2, 2.5, 6.5);
        final EntityTippedArrow arrow = new EntityTippedArrow(h.world, at.x, at.y, at.z);
        final EntitySnowball ball = new EntitySnowball(h.world, at.x, at.y - 1, at.z);
        h.at(30, () -> {
            arrow.shoot(1, 0, 0, 2, 0);
            ball.shoot(1, 0.05, 0, 1, 0);
            h.world.spawnEntity(arrow);
            h.world.spawnEntity(ball);
        });
        final Vec3d[] local = new Vec3d[1];
        h.at(40, () -> {
            final double x = arrow.posX - h.zero.getX();
            check(x > 5.4 && x < 6.2, "arrow at " + x);
            check(ball.isDead, "snowball flew through");
            local[0] = wall.toLocal(arrow.getPositionVector());
            wall.body.wake();
            wall.body.velocity.set(0, 6, 1);
            wall.body.spin.set(0, 1.5, 0);
        });
        h.at(46, () -> {
            final double off = wall.toLocal(arrow.getPositionVector()).distanceTo(local[0]);
            check(off < 0.5 && h.height(wall) > 2, "arrow " + off + " off, wall at " + h.height(wall));
            wall.discard();
        });
        h.at(90, () -> check(arrow.posY - h.zero.getY() < 1.2, "arrow hangs in the air"));
    }

    static void rubble(final H h) {
        h.floor();
        h.fill(3, 7, 3, 9, 12, 9, Blocks.STONE);
        final FallingStructure s = h.loose(3, 7, 3, 9, 12, 9);
        s.body.spin.set(0.15, 0, 0.1);
        h.at(180, () -> {
            final long asleep = h.structures().stream().filter(x -> x.body.asleep()).count();
            h.say(h.structures().size() + " parts, " + asleep + " at rest, " + h.count(Blocks.STONE) + " blocks");
            check(h.structures().size() >= 5 && asleep >= h.structures().size() - 1, "at rest " + asleep + " of " + h.structures().size());
        });
    }
}
