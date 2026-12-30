package dev.worldphysics;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiMainMenu;
import net.minecraft.client.multiplayer.GuiConnecting;
import net.minecraft.block.BlockDoor;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.init.Blocks;
import net.minecraft.init.Items;
import net.minecraft.item.ItemStack;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.EnumHand;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.GameType;
import net.minecraft.world.WorldServer;
import net.minecraft.world.WorldSettings;
import net.minecraft.world.WorldType;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;

import java.io.IOException;
import java.net.InetAddress;
import java.util.ArrayList;
import java.util.List;

/** Two games: the host opens its world to the network, the guest joins, uses a structure there and compares what both see. */
public final class Together {
    private static final int PORT = 25611;
    private final Minecraft mc = Minecraft.getMinecraft();
    private final boolean host;
    private int ticks, joined;
    private boolean open, slid;
    private int guests;

    public Together(final boolean host) {
        this.host = host;
    }

    private static void say(final boolean ok, final String what) {
        System.out.println("TRIAL " + (ok ? "ok      " : "FAILED  ") + what);
    }

    @SubscribeEvent
    public void tick(final TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        this.ticks++;
        if (!this.open && this.mc.currentScreen instanceof GuiMainMenu && (this.host || this.ticks > 300)) {
            this.open = true;
            this.mc.gameSettings.renderDistanceChunks = 6;
            if (this.host) {
                final WorldSettings settings = new WorldSettings(1, GameType.CREATIVE, false, false, WorldType.FLAT);
                settings.enableCommands();
                this.mc.launchIntegratedServer("together" + System.currentTimeMillis(), "together", settings);
            } else {
                this.mc.displayGuiScreen(new GuiConnecting(new GuiMainMenu(), this.mc, "127.0.0.1", PORT));
            }
            return;
        }
        if (this.mc.world == null || this.mc.player == null) {
            return;
        }
        this.joined++;
        if (this.host) {
            this.host();
        } else {
            this.guest();
        }
    }

    private void host() {
        if (this.joined == 20) {
            final net.minecraft.server.integrated.IntegratedServer server = this.mc.getIntegratedServer();
            server.addScheduledTask(() -> {
                try {
                    server.getNetworkSystem().addEndpoint(InetAddress.getByName("127.0.0.1"), PORT);
                    server.setOnlineMode(false);
                    server.getPlayerList().setCommandsAllowedForAll(true);
                } catch (final IOException e) {
                    throw new IllegalStateException(e);
                }
                build(server.getWorld(0));
            });
        }
        if (this.joined % 20 == 0) {
            final net.minecraft.server.integrated.IntegratedServer server = this.mc.getIntegratedServer();
            server.addScheduledTask(() -> {
                for (final EntityPlayerMP player : server.getPlayerList().getPlayers()) {
                    if (player.getName().equals("Guest") && player.getHeldItemMainhand().isEmpty()) {
                        player.setHeldItem(EnumHand.MAIN_HAND, new ItemStack(Items.IRON_PICKAXE));
                        player.connection.setPlayerLocation(1.5, 5, -2.5, 0, 0);
                    }
                }
            });
        }
        if (this.joined == 60 || this.joined == 200 || this.joined == 600) {
            final WorldServer server = this.mc.getIntegratedServer().getWorld(0);
            this.mc.getIntegratedServer().addScheduledTask(() -> System.out.println("TRIAL the host has " + Structures.in(server).stream().map(f -> f.states.length + " at " + f.getPositionVector()).collect(java.util.stream.Collectors.toList()) + ", up there " + server.getBlockState(new BlockPos(12, 40, 0))));
        }
        if (this.mc.getIntegratedServer().getPlayerList().getCurrentPlayerCount() == 2 && ++this.guests == 260) {
            final WorldServer world = this.mc.getIntegratedServer().getWorld(0);
            this.mc.getIntegratedServer().addScheduledTask(() -> Structures.in(world).stream().filter(s -> s.cell(22, 5, 1) >= 0).findFirst().ifPresent(s -> Within.run(s, within -> {
                final BlockPos lever = new BlockPos(22, 5, 1);
                world.setBlockState(lever, world.getBlockState(lever).cycleProperty(net.minecraft.block.BlockLever.POWERED), 3);
                world.notifyNeighborsOfStateChange(lever, Blocks.LEVER, false);
                world.notifyNeighborsOfStateChange(lever.down(), Blocks.LEVER, false);
                return true;
            })));
        }
        if (this.joined > 2400 || new java.io.File(this.mc.gameDir, "../together.done").exists()) {
            new java.io.File(this.mc.gameDir, "../together.done").delete();
            say(true, "the host closes");
            this.mc.shutdown();
        }
    }

    private static void build(final WorldServer world) {
        final List<BlockPos> all = new ArrayList<>();
        for (final BlockPos p : BlockPos.getAllInBox(0, 4, 0, 4, 4, 3)) {
            world.setBlockState(p, Blocks.PLANKS.getDefaultState());
            all.add(p.toImmutable());
        }
        world.setBlockState(new BlockPos(1, 5, 1), Blocks.OAK_DOOR.getDefaultState().withProperty(BlockDoor.FACING, EnumFacing.SOUTH), 2);
        world.setBlockState(new BlockPos(1, 6, 1), Blocks.OAK_DOOR.getDefaultState().withProperty(BlockDoor.FACING, EnumFacing.SOUTH).withProperty(BlockDoor.HALF, BlockDoor.EnumDoorHalf.UPPER), 2);
        world.setBlockState(new BlockPos(3, 5, 1), Blocks.GOLD_BLOCK.getDefaultState());
        all.add(new BlockPos(1, 5, 1));
        all.add(new BlockPos(1, 6, 1));
        all.add(new BlockPos(3, 5, 1));
        Structures.start(world, all);
        // A piston and water, which the guest only knows from what the server tells.
        final List<BlockPos> pusher = new ArrayList<>(), cup = new ArrayList<>();
        for (final BlockPos p : BlockPos.getAllInBox(20, 4, 0, 22, 4, 1)) {
            world.setBlockState(p, Blocks.PLANKS.getDefaultState());
            pusher.add(p.toImmutable());
        }
        world.setBlockState(new BlockPos(22, 5, 0), Blocks.STICKY_PISTON.getDefaultState().withProperty(net.minecraft.block.BlockDirectional.FACING, EnumFacing.EAST));
        world.setBlockState(new BlockPos(23, 5, 0), Blocks.DIAMOND_BLOCK.getDefaultState());
        world.setBlockState(new BlockPos(22, 5, 1), Blocks.LEVER.getDefaultState().withProperty(net.minecraft.block.BlockLever.FACING, net.minecraft.block.BlockLever.EnumOrientation.UP_X));
        pusher.add(new BlockPos(22, 5, 0));
        pusher.add(new BlockPos(23, 5, 0));
        pusher.add(new BlockPos(22, 5, 1));
        for (int x = 23; x <= 26; x++) {
            world.setBlockState(new BlockPos(x, 4, 0), Blocks.STONE.getDefaultState());
        }
        world.setBlockState(new BlockPos(24, 5, 0), Blocks.BRICK_BLOCK.getDefaultState());
        for (final BlockPos p : BlockPos.getAllInBox(20, 4, 6, 22, 5, 8)) {
            if (!p.equals(new BlockPos(21, 5, 7))) {
                world.setBlockState(p, Blocks.PLANKS.getDefaultState());
                cup.add(p.toImmutable());
            }
        }
        Structures.start(world, pusher);
        Within.run(Structures.start(world, cup), within -> {
            within.pour(java.util.Collections.singletonMap(new BlockPos(21, 5, 7), Blocks.WATER.getDefaultState()));
            return true;
        });
        // One that keeps falling while the guest looks on.
        world.setBlockState(new BlockPos(12, 40, 0), Blocks.STONE.getDefaultState());
    }

    private void guest() {
        final List<FallingStructure> all = Structures.in(this.mc.world);
        this.slid |= all.stream().anyMatch(s -> !s.slides.isEmpty());
        if (this.joined == 100) {
            say(all.size() == 4, "the guest sees " + all.size() + " structures: " + all.stream().map(f -> f.states.length + " at " + f.getPositionVector()).collect(java.util.stream.Collectors.toList()));
            final FallingStructure s = this.house();
            say(s != null && s.states.length == 23, "it has " + (s == null ? 0 : s.states.length) + " blocks");
            Net.CHANNEL.sendToServer(new Net.Use(s.getEntityId(), new BlockPos(1, 5, 1), EnumFacing.NORTH, new Vec3d(1.5, 5.5, 1), false));
        } else if (this.joined == 130) {
            final FallingStructure s = this.house();
            say(s.states[s.cell(1, 5, 1)].getValue(BlockDoor.OPEN), "the door is open for the guest");
            Net.CHANNEL.sendToServer(new Net.Hit(s.getEntityId(), new BlockPos(3, 5, 1), EnumFacing.NORTH, false));
        } else if (this.joined == 131 || this.joined == 260 || this.joined == 390 || this.joined == 520) {
            final FallingStructure s = this.house();
            if (s.cell(3, 5, 1) >= 0) {
                Net.CHANNEL.sendToServer(new Net.Hit(s.getEntityId(), new BlockPos(3, 5, 1), EnumFacing.NORTH, true));
            }
        } else if (this.joined == 560) {
            final FallingStructure s = this.house();
            say(s.cell(3, 5, 1) < 0 || s.states[s.cell(3, 5, 1)].getBlock() instanceof SlantedBlock, "the guest mined gold: " + (s.cell(3, 5, 1) < 0 ? "gone" : s.states[s.cell(3, 5, 1)].toString()));
            say(this.slid, "the guest saw the piston move");
            say(this.mc.world.getBlockState(new BlockPos(25, 5, 0)).getBlock() == Blocks.BRICK_BLOCK && this.mc.world.isAirBlock(new BlockPos(24, 5, 0)), "the bricks moved for the guest: " + this.mc.world.getBlockState(new BlockPos(25, 5, 0)));
            say(all.stream().anyMatch(f -> f.cell(21, 5, 7) >= 0 && Flowing.wet(f.states[f.cell(21, 5, 7)])), "the guest sees the water");
            this.mc.player.sendChatMessage("/worldphysics clear");
        } else if (this.joined == 600) {
            say(all.isEmpty(), "after clearing the guest sees " + all.size());
            try {
                new java.io.File(this.mc.gameDir, "../together.done").createNewFile();
            } catch (final IOException e) {
                throw new IllegalStateException(e);
            }
            System.out.println("TRIAL done");
            this.mc.shutdown();
        }
    }

    private FallingStructure house() {
        return Structures.in(this.mc.world).stream().filter(s -> s.cell(0, 4, 0) >= 0).findFirst().orElse(null);
    }
}