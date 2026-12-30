package dev.worldphysics;

import net.minecraft.block.Block;
import net.minecraft.block.BlockChest;
import net.minecraft.block.BlockDirectional;
import net.minecraft.block.BlockDoor;
import net.minecraft.block.BlockTorch;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiMainMenu;
import net.minecraft.client.gui.GuiOptions;
import net.minecraft.client.gui.inventory.GuiChest;
import net.minecraft.client.gui.inventory.GuiInventory;
import net.minecraft.client.settings.KeyBinding;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.init.Blocks;
import net.minecraft.init.Items;
import net.minecraft.inventory.IInventory;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.EnumHand;
import net.minecraft.util.ScreenShotHelper;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.GameType;
import net.minecraft.world.WorldServer;
import net.minecraft.world.WorldSettings;
import net.minecraft.world.WorldType;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;

import java.util.Map;
import java.util.TreeMap;

/** Looks at the mod through the eyes of a player: builds things, uses the real mouse buttons, and takes pictures. */
public final class Scenes {
    private final Minecraft mc = Minecraft.getMinecraft();
    private final Map<Integer, Runnable> plan = new TreeMap<>();
    private int ticks, time = 60, failed;
    private boolean open;
    private FallingStructure house, pusher;
    private boolean slid;

    private void server(final Runnable what) {
        this.mc.getIntegratedServer().addScheduledTask(what);
    }

    private WorldServer world() {
        return this.mc.getIntegratedServer().getWorld(0);
    }

    private void then(final int later, final Runnable what) {
        this.time += later;
        this.plan.put(this.time, what);
    }

    private void picture(final String name) {
        ScreenShotHelper.saveScreenshot(this.mc.gameDir, name + ".png", this.mc.displayWidth, this.mc.displayHeight, this.mc.getFramebuffer());
    }

    private void check(final boolean ok, final String what) {
        this.failed += ok ? 0 : 1;
        System.out.println("TRIAL " + (ok ? "ok      " : "FAILED  ") + what);
    }

    /** The eye goes there and looks at that point. */
    private void look(final Vec3d eye, final Vec3d at) {
        final Vec3d way = at.subtract(eye);
        final float yaw = (float) Math.toDegrees(Math.atan2(-way.x, way.z)), pitch = (float) -Math.toDegrees(Math.atan2(way.y, Math.sqrt(way.x * way.x + way.z * way.z)));
        this.mc.player.capabilities.isFlying = true;
        this.mc.player.sendPlayerAbilities();
        this.mc.player.setLocationAndAngles(eye.x, eye.y - this.mc.player.getEyeHeight(), eye.z, yaw, pitch);
        this.mc.player.motionX = this.mc.player.motionY = this.mc.player.motionZ = 0;
        this.server(() -> this.mc.getIntegratedServer().getPlayerList().getPlayers().get(0).connection.setPlayerLocation(eye.x, eye.y - 1.62, eye.z, yaw, pitch));
    }

    private void aim(final FallingStructure server, final int x, final int y, final int z, final EnumFacing side, final double distance) {
        final Vec3d middle = Within.middle(new BlockPos(x, y, z)).add(new Vec3d(side.getDirectionVec()).scale(0.45));
        this.look(server.toWorld(middle.add(new Vec3d(side.getDirectionVec()).scale(distance)).add(0, 0.3, 0)), server.toWorld(middle));
    }

    private static void press(final KeyBinding key) {
        KeyBinding.setKeyBindState(key.getKeyCode(), true);
        KeyBinding.onTick(key.getKeyCode());
    }

    private static void release(final KeyBinding key) {
        KeyBinding.setKeyBindState(key.getKeyCode(), false);
    }

    private void hold(final ItemStack stack) {
        this.server(() -> {
            final EntityPlayerMP player = this.mc.getIntegratedServer().getPlayerList().getPlayers().get(0);
            player.setHeldItem(EnumHand.MAIN_HAND, stack);
        });
    }

    private void mode(final GameType mode) {
        this.server(() -> {
            final EntityPlayerMP player = this.mc.getIntegratedServer().getPlayerList().getPlayers().get(0);
            player.setGameType(mode);
            player.capabilities.allowFlying = true;
            player.capabilities.isFlying = true;
            player.sendPlayerAbilities();
        });
    }

    private net.minecraft.block.state.IBlockState shown(final int x, final int y, final int z) {
        for (final FallingStructure s : Structures.in(this.mc.world)) {
            final int cell = s.cell(x, y, z);
            if (cell >= 0) {
                return s.states[cell];
            }
        }
        return Blocks.AIR.getDefaultState();
    }

    private void write() {
        this.then(1, () -> this.server(() -> {
            final WorldServer w = this.world();
            w.getGameRules().setOrCreateGameRule("doMobSpawning", "false");
            w.getGameRules().setOrCreateGameRule("doDaylightCycle", "false");
            w.setWorldTime(4000);
            // A row of cut blocks.
            final Block[] kinds = {Blocks.LOG, Blocks.STONE, Blocks.GRASS, Blocks.PLANKS, Blocks.BRICK_BLOCK, Blocks.STAINED_GLASS, Blocks.DIAMOND_BLOCK};
            for (int i = 0; i < kinds.length; i++) {
                for (int k = 0; k < 4; k++) {
                    final BlockPos at = new BlockPos(2 * i, 4, 3 * k);
                    w.setBlockState(at, SlantedBlock.state(kinds[i] == Blocks.LOG, EnumFacing.Axis.Y, k == 3 ? EnumFacing.WEST : EnumFacing.NORTH, new int[]{1, 2, 16, 3}[k]));
                    ((SlantedEntity) w.getTileEntity(at)).set(kinds[i].getDefaultState(), 1);
                }
            }
            // A little house that lies tilted, with all kinds of things in it.
            for (int x = 30; x <= 36; x++) {
                for (int z = 0; z <= 5; z++) {
                    w.setBlockState(new BlockPos(x, 20, z), Blocks.PLANKS.getDefaultState());
                }
                for (int y = 21; y <= 23; y++) {
                    w.setBlockState(new BlockPos(x, y, 5), x == 33 && y == 22 ? Blocks.GLASS.getDefaultState() : x == 34 && y == 22 ? Blocks.STAINED_GLASS.getStateFromMeta(14) : Blocks.STONEBRICK.getDefaultState());
                }
            }
            w.setBlockState(new BlockPos(31, 21, 3), Blocks.CHEST.getDefaultState().withProperty(BlockChest.FACING, EnumFacing.NORTH));
            ((IInventory) w.getTileEntity(new BlockPos(31, 21, 3))).setInventorySlotContents(4, new ItemStack(Items.DIAMOND, 5));
            w.setBlockState(new BlockPos(33, 21, 3), Blocks.OAK_DOOR.getDefaultState().withProperty(BlockDoor.FACING, EnumFacing.SOUTH), 2);
            w.setBlockState(new BlockPos(33, 22, 3), Blocks.OAK_DOOR.getDefaultState().withProperty(BlockDoor.FACING, EnumFacing.SOUTH).withProperty(BlockDoor.HALF, BlockDoor.EnumDoorHalf.UPPER), 2);
            w.setBlockState(new BlockPos(35, 21, 2), Blocks.GRASS.getDefaultState());
            w.setBlockState(new BlockPos(35, 22, 2), Blocks.RED_FLOWER.getDefaultState());
            w.setBlockState(new BlockPos(36, 22, 4), Blocks.TORCH.getDefaultState().withProperty(BlockTorch.FACING, EnumFacing.NORTH));
            w.setBlockState(new BlockPos(30, 21, 1), Blocks.FURNACE.getDefaultState());
            w.setBlockState(new BlockPos(36, 21, 0), Blocks.LEAVES.getDefaultState());
            w.setBlockState(new BlockPos(32, 21, 0), Blocks.STANDING_BANNER.getDefaultState());
            final java.util.List<BlockPos> all = new java.util.ArrayList<>();
            for (final BlockPos p : BlockPos.getAllInBox(30, 20, 0, 36, 23, 5)) {
                if (w.getBlockState(p).getBlock() != Blocks.AIR) {
                    all.add(p.toImmutable());
                }
            }
            this.house = Structures.start(w, all);
            H.turn(this.house, 12, 0);
        }));
        this.then(30, () -> this.look(new Vec3d(6, 9, -5), new Vec3d(6, 4, 3)));
        this.then(15, () -> this.picture("cuts"));
        this.then(1, () -> this.look(new Vec3d(33, 25, -6), new Vec3d(33, 21, 2)));
        this.then(15, () -> this.picture("house"));
        this.then(1, () -> this.look(new Vec3d(33, 25, 13), new Vec3d(33, 21, 2)));
        this.then(10, () -> this.picture("house-behind"));
        // The real right mouse button opens the door, then the chest.
        this.then(1, () -> this.aim(this.house, 33, 21, 3, EnumFacing.NORTH, 2.5));
        this.then(5, () -> press(this.mc.gameSettings.keyBindUseItem));
        this.then(3, () -> release(this.mc.gameSettings.keyBindUseItem));
        this.then(8, () -> {
            this.check(this.shown(33, 21, 3).getBlock() == Blocks.OAK_DOOR && this.shown(33, 21, 3).getValue(BlockDoor.OPEN), "the door opens with the right mouse button: " + this.shown(33, 21, 3));
            this.picture("door");
        });
        this.then(1, () -> this.aim(this.house, 31, 21, 3, EnumFacing.NORTH, 2.5));
        this.then(5, () -> press(this.mc.gameSettings.keyBindUseItem));
        this.then(2, () -> release(this.mc.gameSettings.keyBindUseItem));
        this.then(12, () -> {
            this.check(this.mc.currentScreen instanceof GuiChest, "the chest opens: " + this.mc.currentScreen);
            this.picture("chest");
            this.mc.player.closeScreen();
        });
        // Mining with the left one, in survival mode.
        this.then(5, () -> {
            this.mode(GameType.SURVIVAL);
            this.hold(new ItemStack(Items.WOODEN_PICKAXE));
            this.aim(this.house, 31, 22, 5, EnumFacing.NORTH, 2);
        });
        this.then(10, () -> press(this.mc.gameSettings.keyBindAttack));
        this.then(6, () -> this.picture("cracks"));
        this.then(1, () -> this.check(HittingClient.progress > 0 || this.shown(31, 22, 5).getBlock() instanceof SlantedBlock, "mining makes progress " + HittingClient.progress));
        this.then(40, () -> release(this.mc.gameSettings.keyBindAttack));
        this.then(5, () -> {
            this.check(this.shown(31, 22, 5).getBlock() instanceof SlantedBlock || this.shown(31, 22, 5).getBlock() == Blocks.AIR, "a quarter comes off the wall: " + this.shown(31, 22, 5));
            this.picture("notch");
        });
        // A block goes onto it.
        this.then(1, () -> {
            this.mode(GameType.CREATIVE);
            this.hold(new ItemStack(Blocks.GOLD_BLOCK, 3));
            this.aim(this.house, 35, 23, 5, EnumFacing.NORTH, 2.5);
        });
        this.then(8, () -> press(this.mc.gameSettings.keyBindUseItem));
        this.then(2, () -> release(this.mc.gameSettings.keyBindUseItem));
        this.then(8, () -> {
            this.check(this.shown(35, 23, 4).getBlock() == Blocks.GOLD_BLOCK, "a block goes onto it: " + this.shown(35, 23, 4));
            this.picture("placed");
        });
        // Ordinary blocks still work: a tree is chopped down by hand.
        this.then(1, () -> this.server(() -> {
            final WorldServer w = this.world();
            for (int y = 4; y <= 10; y++) {
                w.setBlockState(new BlockPos(-20, y, 0), Blocks.LOG.getDefaultState());
            }
            for (final BlockPos p : BlockPos.getAllInBox(-22, 8, -2, -18, 11, 2)) {
                if (w.isAirBlock(p) && Math.abs(p.getX() + 20) + Math.abs(p.getZ()) < (p.getY() > 9 ? 2 : 4)) {
                    w.setBlockState(p, Blocks.LEAVES.getDefaultState());
                }
            }
        }));
        this.then(5, () -> {
            this.mode(GameType.SURVIVAL);
            this.hold(new ItemStack(Items.IRON_AXE));
            this.look(new Vec3d(-19.5, 5.6, -2.4), new Vec3d(-19.5, 5.5, 0.1));
        });
        this.then(8, () -> press(this.mc.gameSettings.keyBindAttack));
        this.then(14, () -> this.picture("tree-notch"));
        this.then(40, () -> release(this.mc.gameSettings.keyBindAttack));
        this.then(1, () -> this.look(new Vec3d(-10, 9, -9), new Vec3d(-20, 7, -2)));
        this.then(12, () -> this.picture("tree-falling"));
        this.then(60, () -> {
            this.picture("tree-lying");
            this.check(Structures.in(this.mc.world).size() >= 2, "the tree fell: " + Structures.in(this.mc.world).size() + " structures");
        });
        // A piston of a tilted structure pushes wool, another one bricks of the world.
        this.then(1, () -> this.server(() -> {
            final WorldServer w = this.world();
            final java.util.List<BlockPos> all = new java.util.ArrayList<>();
            for (int x = 70; x <= 76; x++) {
                w.setBlockState(new BlockPos(x, 4, 0), Blocks.QUARTZ_BLOCK.getDefaultState());
                all.add(new BlockPos(x, 4, 0));
            }
            w.setBlockState(new BlockPos(70, 5, 0), Blocks.STICKY_PISTON.getDefaultState().withProperty(BlockDirectional.FACING, EnumFacing.EAST));
            for (int i = 0; i < 6; i++) {
                w.setBlockState(new BlockPos(71 + i, 5, 0), Blocks.WOOL.getStateFromMeta(i + 1));
            }
            for (int i = 0; i < 3; i++) {
                w.setBlockState(new BlockPos(77 + i, 5, 0), Blocks.BRICK_BLOCK.getDefaultState());
            }
            for (int i = 0; i < 5; i++) {
                w.setBlockState(new BlockPos(77 + i, 4, 0), Blocks.STONE.getDefaultState());
            }
            for (int x = 70; x <= 76; x++) {
                all.add(new BlockPos(x, 5, 0));
            }
            this.pusher = Structures.start(w, all);
        }));
        this.then(1, () -> this.look(new Vec3d(75, 7.5, -7), new Vec3d(75, 5, 0)));
        this.then(20, () -> this.picture("piston-0"));
        for (final boolean on : new boolean[]{true, false}) {
            this.then(10, () -> this.server(() -> Within.run(this.pusher, within -> {
                this.world().setBlockState(new BlockPos(70, 6, 0), (on ? Blocks.REDSTONE_BLOCK : Blocks.AIR).getDefaultState(), 3);
                return true;
            })));
            for (int i = 1; i <= 5; i++) {
                final int n = i;
                this.then(1, () -> {
                    this.slid |= Structures.in(this.mc.world).stream().anyMatch(s -> !s.slides.isEmpty());
                    this.picture("piston-" + (on ? "out-" : "in-") + n);
                });
            }
            this.then(1, () -> {
                this.check(this.slid, "the piston slides " + (on ? "out" : "in"));
                this.slid = false;
                this.check(this.mc.world.getBlockState(new BlockPos(80, 5, 0)).getBlock() == Blocks.BRICK_BLOCK, "bricks were pushed: " + this.mc.world.getBlockState(new BlockPos(80, 5, 0)));
                this.check(Structures.in(this.mc.world).stream().allMatch(s -> s.slides.isEmpty()), "the piston has arrived");
            });
        }
        // A tub, a little tilted, is filled and emptied with the real mouse button.
        this.then(1, () -> this.server(() -> {
            final WorldServer w = this.world();
            final java.util.List<BlockPos> all = new java.util.ArrayList<>();
            for (final BlockPos p : BlockPos.getAllInBox(90, 8, 0, 98, 10, 4)) {
                if (p.getY() == 8 || p.getX() == 90 || p.getX() == 98 || p.getZ() == 0 && p.getY() == 9 || p.getZ() == 4) {
                    w.setBlockState(p, (p.getY() == 8 ? Blocks.QUARTZ_BLOCK : Blocks.PLANKS).getDefaultState());
                    all.add(p.toImmutable());
                }
            }
            this.pusher = Structures.start(w, all);
            H.turn(this.pusher, 8, 0);
        }));
        this.then(1, () -> {
            this.mode(GameType.SURVIVAL);
            this.hold(new ItemStack(Items.WATER_BUCKET));
        });
        this.then(5, () -> this.aim(this.pusher, 93, 8, 2, EnumFacing.UP, 3));
        this.then(5, () -> press(this.mc.gameSettings.keyBindUseItem));
        this.then(2, () -> release(this.mc.gameSettings.keyBindUseItem));
        this.then(45, () -> {
            this.check(Flowing.wet(this.shown(93, 9, 2)) && Flowing.wet(this.shown(97, 9, 2)), "water fills the tub: " + this.shown(93, 9, 2) + " " + this.shown(97, 9, 2));
            this.check(this.mc.player.getHeldItemMainhand().getItem() == Items.BUCKET, "the bucket is empty: " + this.mc.player.getHeldItemMainhand());
            this.look(new Vec3d(94, 14, -5), new Vec3d(94, 9, 2));
        });
        this.then(8, () -> this.picture("water"));
        this.then(1, () -> this.look(new Vec3d(94, 10.5, -3), new Vec3d(94, 9.6, 2)));
        this.then(8, () -> this.picture("water-low"));
        this.then(1, () -> this.aim(this.pusher, 93, 9, 2, EnumFacing.UP, 2));
        this.then(5, () -> press(this.mc.gameSettings.keyBindUseItem));
        this.then(2, () -> release(this.mc.gameSettings.keyBindUseItem));
        this.then(60, () -> this.check(this.mc.player.getHeldItemMainhand().getItem() == Items.WATER_BUCKET && !Flowing.wet(this.shown(96, 9, 2)), "the water is in the bucket again: " + this.mc.player.getHeldItemMainhand() + " " + this.shown(96, 9, 2)));
        // Fire and lava.
        this.then(1, () -> this.server(() -> {
            final WorldServer w = this.world();
            for (final BlockPos p : BlockPos.getAllInBox(50, 3, 0, 58, 3, 8)) {
                w.setBlockState(p, Blocks.LAVA.getDefaultState());
            }
            final java.util.List<BlockPos> raft = new java.util.ArrayList<>();
            for (final BlockPos p : BlockPos.getAllInBox(52, 5, 2, 55, 5, 5)) {
                w.setBlockState(p, Blocks.PLANKS.getDefaultState());
                raft.add(p.toImmutable());
            }
            Structures.start(w, raft);
        }));
        this.then(1, () -> this.look(new Vec3d(54, 9, -5), new Vec3d(54, 4, 4)));
        this.then(60, () -> this.picture("lava"));
        // Quarters in the hand and in the inventory.
        this.then(1, () -> this.server(() -> {
            final EntityPlayerMP player = this.mc.getIntegratedServer().getPlayerList().getPlayers().get(0);
            int slot = 0;
            for (final ItemStack whole : new ItemStack[]{new ItemStack(Blocks.LOG), new ItemStack(Blocks.LOG, 1, 2), new ItemStack(Blocks.COBBLESTONE), new ItemStack(Blocks.DIRT), new ItemStack(Blocks.PLANKS), new ItemStack(Blocks.LOG2, 1, 1), new ItemStack(Blocks.DIAMOND_BLOCK)}) {
                player.inventory.setInventorySlotContents(slot++, Quarters.of(whole));
            }
        }));
        this.then(10, () -> this.mc.displayGuiScreen(new GuiInventory(this.mc.player)));
        this.then(5, () -> {
            this.picture("inventory");
            System.out.println("TRIAL name of a quarter: " + this.mc.player.inventory.getStackInSlot(1).getDisplayName());
            this.mc.displayGuiScreen(new GuiOptions(null, this.mc.gameSettings));
        });
        this.then(5, () -> {
            this.picture("options");
            this.mc.displayGuiScreen(new SettingsFactory().createConfigGui(null));
        });
        this.then(5, () -> {
            this.picture("settings");
            System.out.println("TRIAL done, " + this.failed + " failed");
            this.mc.shutdown();
        });
    }

    @SubscribeEvent
    public void tick(final TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        if (!this.open && this.mc.currentScreen instanceof GuiMainMenu) {
            this.open = true;
            this.mc.gameSettings.renderDistanceChunks = 8;
            this.mc.gameSettings.guiScale = 2;
            final WorldSettings settings = new WorldSettings(1, GameType.CREATIVE, false, false, WorldType.FLAT);
            settings.enableCommands();
            this.mc.launchIntegratedServer("scenes" + System.currentTimeMillis(), "scenes", settings);
            this.write();
        } else if (this.open && this.mc.world != null && this.mc.player != null) {
            this.server(() -> {
                if (this.pusher != null && !this.pusher.isDead && this.pusher.cell(93, 8, 2) >= 0) {
                    this.pusher.body.sleep();
                }
                if (this.house != null && !this.house.isDead) {
                    this.house.body.velocity.set(0, 0, 0);
                    this.house.body.spin.set(0, 0, 0);
                    this.house.body.sleep();
                }
            });
            this.mc.inGameHasFocus = this.mc.currentScreen == null;
            final Runnable now = this.plan.remove(++this.ticks);
            if (now != null) {
                try {
                    now.run();
                } catch (final RuntimeException e) {
                    e.printStackTrace();
                    this.check(false, "step at " + this.ticks + ": " + e);
                }
            }
        }
    }
}
