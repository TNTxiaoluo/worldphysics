package dev.worldphysics;

import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.ConnectScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.resolver.ServerAddress;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.LeverBlock;
import net.minecraft.world.level.block.RotatedPillarBlock;
import net.minecraft.world.level.block.entity.FurnaceBlockEntity;
import net.minecraft.world.level.block.piston.PistonBaseBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.AttachFace;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaterniond;
import org.joml.Vector3d;

import java.io.File;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/** Test only: scenes with real clicks of the real client, written down as a list of steps. */
final class ClientScenes {
    private static final int Y = -60, PORT = 25599;
    private static final Minecraft MC = Minecraft.getInstance();
    private static final Deque<Step> STEPS = new ArrayDeque<>();
    private static int waited;

    private record Step(BooleanSupplier ready, int most, Runnable what) {
    }

    private ClientScenes() {
    }

    /** @return whether there is such a scene, which is then prepared */
    static boolean prepare(final String scene) {
        switch (scene) {
            case "working" -> working();
            case "burning" -> burning();
            case "lava" -> lava();
            case "crossing" -> crossing();
            case "host" -> host();
            case "guest" -> guest();
            case "old", "old2" -> old(scene);
            default -> {
                return false;
            }
        }
        after(5, MC::stop);
        return true;
    }

    static void tick() {
        final Step next = STEPS.peek();
        if (next != null && (next.ready.getAsBoolean() || ++waited >= next.most)) {
            if (waited >= next.most && next.most > 0 && !next.ready.getAsBoolean()) {
                WorldPhysics.LOGGER.error("CLIENT waited {} ticks in vain, {} steps left", waited, STEPS.size());
                STEPS.clear();
                MC.stop();
                return;
            }
            waited = 0;
            STEPS.remove().what.run();
        }
    }

    private static void after(final int ticks, final Runnable what) {
        STEPS.add(new Step(() -> waited >= ticks - 1, ticks, what));
    }

    private static void until(final BooleanSupplier ready, final int most, final Runnable what) {
        STEPS.add(new Step(ready, most, what));
    }

    private static void server(final int ticks, final Consumer<ServerLevel> what) {
        after(ticks, () -> MC.getSingleplayerServer().executeBlocking(() -> what.accept(MC.getSingleplayerServer().overworld())));
    }

    private static ServerPlayer player(final ServerLevel level) {
        return level.getServer().getPlayerList().getPlayers().getFirst();
    }

    private static void look(final double x, final double y, final double z, final float yaw, final float pitch) {
        server(1, level -> turn(player(level), new Vec3(x, y, z), yaw, pitch));
    }

    private static void turn(final ServerPlayer player, final Vec3 feet, final float yaw, final float pitch) {
        player.getAbilities().flying = player.gameMode.getGameModeForPlayer() == GameType.CREATIVE;
        player.onUpdateAbilities();
        player.teleportTo(player.serverLevel(), feet.x, feet.y, feet.z, yaw, pitch);
    }

    private static void aim(final ServerPlayer player, final Vec3 feet, final Vec3 local) {
        final Vec3 way = Structures.in(player.serverLevel()).iterator().next().toWorld(local).subtract(feet.add(0, 1.62, 0));
        turn(player, feet, (float) Math.toDegrees(Math.atan2(-way.x, way.z)), (float) -Math.toDegrees(Math.atan2(way.y, way.horizontalDistance())));
    }

    /** Looks from these feet at a point of the first structure, in its own coordinates, and presses the right button. */
    private static void click(final Vec3 feet, final double x, final double y, final double z) {
        server(1, level -> aim(player(level), feet, new Vec3(x, Y + y, z)));
        after(6, ClientScenes::press);
        after(1, () -> MC.options.keyUse.setDown(false));
        after(6, () -> { });
    }

    private static void press() {
        MC.options.keyUse.setDown(true);
        KeyMapping.click(MC.options.keyUse.getKey());
    }

    private static void hold(final Item item) {
        server(1, level -> player(level).setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(item)));
        after(4, () -> { });
    }

    private static void picture(final int ticks, final String name) {
        after(ticks, () -> {
            try (var image = Screenshot.takeScreenshot(MC.getMainRenderTarget())) {
                image.writeToFile(new File(MC.gameDirectory, name + ".png"));
            } catch (final java.io.IOException e) {
                WorldPhysics.LOGGER.error("PICTURES failed", e);
            }
        });
    }

    private static void log(final String when) {
        after(1, () -> WorldPhysics.LOGGER.info("CLIENT {}: {}", when, seen(MC.level)));
    }

    /** What one client sees of all structures. */
    private static String seen(final Level level) {
        final StringBuilder all = new StringBuilder();
        for (final FallingStructure s : Structures.in(level)) {
            all.append(s.states.length).append(" blocks:");
            final Map<String, Integer> kinds = new TreeMap<>();
            for (final BlockState state : s.states) {
                final String text = state.toString();
                kinds.merge(state.getBlock().getDescriptionId().replace("block.minecraft.", "") + (text.contains("open=true") ? "+open" : "") + (text.contains("lit=true") ? "+lit" : "")
                        + (text.contains("powered=true") ? "+powered" : "") + (text.contains("extended=true") ? "+extended" : ""), 1, Integer::sum);
            }
            all.append(kinds).append(" ");
        }
        return all.toString();
    }

    private static void box(final ServerLevel level, final int x1, final int y1, final int z1, final int x2, final int y2, final int z2, final Block block, final List<BlockPos> all) {
        for (final BlockPos p : BlockPos.betweenClosed(x1, Y + y1, z1, x2, Y + y2, z2)) {
            level.setBlock(p.immutable(), block.defaultBlockState(), 2 | 16);
            if (all != null && !all.contains(p)) {
                all.add(p.immutable());
            }
        }
    }

    private static void add(final ServerLevel level, final List<BlockPos> all, final int x, final int y, final int z, final BlockState state) {
        level.setBlock(new BlockPos(x, Y + y, z), state, 2 | 16);
        all.add(new BlockPos(x, Y + y, z));
    }

    private static BlockState door(final DoubleBlockHalf half) {
        return Blocks.OAK_DOOR.defaultBlockState().setValue(DoorBlock.FACING, Direction.SOUTH).setValue(DoorBlock.HALF, half);
    }

    private static BlockState lever() {
        return Blocks.LEVER.defaultBlockState().setValue(LeverBlock.FACE, AttachFace.FLOOR);
    }

    /** A tilted structure with a door, a lever, a lamp and a burning furnace, and new blocks on it. */
    private static void working() {
        final Vec3 feet = new Vec3(0.5, Y + 2.6, 1.6);
        server(40, level -> {
            level.setDayTime(5000);
            box(level, -8, 0, -4, 8, 0, 12, Blocks.SMOOTH_STONE, null);
            final List<BlockPos> all = new ArrayList<>();
            box(level, 2, 1, 4, 2, 1, 6, Blocks.POLISHED_ANDESITE, null); // it leans on this
            box(level, -2, 2, 4, 3, 2, 6, Blocks.SPRUCE_PLANKS, all);
            box(level, -2, 3, 6, 1, 4, 6, Blocks.STONE_BRICKS, all);
            add(level, all, -1, 3, 5, Blocks.FURNACE.defaultBlockState());
            final var furnace = (FurnaceBlockEntity) level.getBlockEntity(new BlockPos(-1, Y + 3, 5));
            furnace.setItem(0, new ItemStack(Items.RAW_IRON, 8));
            furnace.setItem(1, new ItemStack(Items.COAL, 2));
            add(level, all, 0, 3, 4, lever());
            add(level, all, 0, 3, 5, Blocks.REDSTONE_LAMP.defaultBlockState());
            add(level, all, 2, 3, 5, door(DoubleBlockHalf.LOWER));
            add(level, all, 2, 4, 5, door(DoubleBlockHalf.UPPER));
            final FallingStructure s = Structures.start(level, all);
            final double angle = Math.atan(0.25), a = s.body.position.x + 2, b = s.body.position.y - Y - 2;
            s.body.place(new Vector3d(-2 + a * Math.cos(angle) - b * Math.sin(angle), Y + 1.02 + a * Math.sin(angle) + b * Math.cos(angle), s.body.position.z),
                    new Quaterniond().rotationZ(angle), new Vector3d(), new Vector3d());
            s.follow();
        });
        look(feet.x, feet.y, feet.z - 2.5, 0, 12);
        picture(45, "d0-before");
        log("before");
        click(feet, 0.5, 3.2, 4.5);
        click(feet, 2.5, 3.7, 5.1);
        log("switched");
        look(feet.x, feet.y, feet.z - 2.5, 0, 12);
        picture(15, "d1-switched");
        click(feet, 0.5, 3.2, 4.5);
        after(10, () -> { });
        log("lever back");
        click(feet, 0.5, 3.2, 4.5);
        hold(Items.GOLD_BLOCK);
        click(feet, -1.5, 3, 4.5);
        hold(Items.TORCH);
        click(feet, -1.5, 4, 4.5);
        hold(Items.OAK_STAIRS);
        click(feet, 3.5, 3, 4.5);
        log("placed");
        look(feet.x, feet.y, feet.z - 2.5, 0, 12);
        picture(15, "d2-placed");
        look(-0.9, Y + 1.8, 2.4, 0, 10);
        picture(60, "d3-furnace");
        for (int i = 0; i < 3; i++) {
            picture(9, "d3-furnace" + i);
            after(1, () -> WorldPhysics.LOGGER.info("CLIENT particles: {}", MC.particleEngine.countParticles()));
        }
        hold(Items.AIR);
        click(feet, -0.5, 3.5, 5);
        after(5, () -> WorldPhysics.LOGGER.info("CLIENT window {} shows {}", MC.screen == null ? null : MC.screen.getClass().getSimpleName(),
                MC.player.containerMenu.slots.stream().limit(3).map(slot -> slot.getItem().toString()).toList()));
        picture(3, "d4-window");
        after(2, () -> MC.player.closeContainer());
    }

    /** A piston, a lamp of the world next to a structure, water poured beside it, and in the end it burns down. */
    private static void burning() {
        final Vec3 feet = new Vec3(0.5, Y + 2, 0.6);
        final BlockPos lamp = new BlockPos(1, Y, 3);
        final Consumer<String> say = when -> after(1, () -> WorldPhysics.LOGGER.info("CLIENT {}: lamp of the world {}, water {}, {}", when, MC.level.getBlockState(lamp).toString().contains("lit=true"),
                BlockPos.betweenClosedStream(-3, Y, 1, 4, Y, 3).filter(p -> !MC.level.getFluidState(p).isEmpty()).count(), seen(MC.level)));
        server(40, level -> {
            level.setDayTime(5000);
            box(level, -8, -1, -6, 8, -1, 12, Blocks.SMOOTH_STONE, null);
            final List<BlockPos> all = new ArrayList<>();
            box(level, -2, 0, 4, 3, 0, 6, Blocks.OAK_PLANKS, all);
            box(level, -2, 1, 6, 3, 3, 6, Blocks.SPRUCE_PLANKS, all);
            box(level, 3, 1, 4, 3, 3, 5, Blocks.SPRUCE_PLANKS, all);
            box(level, -2, 4, 4, 3, 4, 6, Blocks.RED_WOOL, all);
            add(level, all, 1, 1, 5, Blocks.STICKY_PISTON.defaultBlockState().setValue(PistonBaseBlock.FACING, Direction.WEST));
            add(level, all, 0, 1, 5, Blocks.GOLD_BLOCK.defaultBlockState());
            add(level, all, 1, 1, 4, lever());
            Structures.start(level, all);
            level.setBlock(lamp, Blocks.REDSTONE_LAMP.defaultBlockState(), 3);
        });
        look(0.5, Y + 2, -2.5, 0, 14);
        picture(45, "f0-before");
        click(feet, 1.5, 1.2, 4.5);
        say.accept("lever");
        look(0.5, Y + 2, -2.5, 0, 14);
        picture(15, "f1-piston");
        hold(Items.WATER_BUCKET);
        click(feet, -0.5, 0.7, 4);
        say.accept("water");
        look(0.5, Y + 2, -2.5, 0, 14);
        picture(20, "f2-water");
        hold(Items.FLINT_AND_STEEL);
        click(feet, 2.4, 1, 4.2);
        click(feet, -0.5, 1, 4.5);
        say.accept("fire");
        look(0.5, Y + 2, -4.5, 0, 6);
        picture(65, "f3-fire");
        picture(200, "f4-burning");
        say.accept("burning");
        picture(250, "f5-later");
        say.accept("later");
        server(1, level -> WorldPhysics.LOGGER.info("SERVER {} structures, {} ms per tick", Structures.in(level).size(), Structures.lastMillis));
    }

    /** Water is poured into a tub and taken out again, and a piston moves a block of the world. */
    private static void crossing() {
        final Vec3 feet = new Vec3(-1.5, Y + 2.2, 3.4);
        server(20, level -> {
            player(level).setGameMode(GameType.CREATIVE);
            level.setDayTime(5000);
            box(level, -8, -1, -6, 9, -1, 12, Blocks.SMOOTH_STONE, null);
            final List<BlockPos> tub = new ArrayList<>(), pusher = new ArrayList<>();
            box(level, -4, 0, 4, 0, 1, 8, Blocks.OAK_PLANKS, tub);
            box(level, -3, 1, 4, -1, 1, 4, Blocks.GLASS, null);
            box(level, -3, 1, 5, -1, 1, 7, Blocks.AIR, null);
            tub.removeIf(p -> level.getBlockState(p).isAir());
            box(level, 1, 0, 4, 3, 0, 6, Blocks.SPRUCE_PLANKS, pusher);
            add(level, pusher, 3, 1, 5, Blocks.STICKY_PISTON.defaultBlockState().setValue(net.minecraft.world.level.block.piston.PistonBaseBlock.FACING, Direction.EAST));
            add(level, pusher, 4, 1, 5, Blocks.GOLD_BLOCK.defaultBlockState());
            add(level, pusher, 3, 1, 4, lever());
            box(level, 5, 0, 4, 7, 0, 6, Blocks.STONE, null);
            box(level, 5, 1, 5, 6, 1, 5, Blocks.BRICKS, null);
            Structures.start(level, tub);
            Structures.start(level, pusher);
        });
        look(1.5, Y + 3.2, -1, 0, 35);
        hold(Items.WATER_BUCKET);
        after(30, () -> { });
        click(feet, -1.5, 1, 6.5);
        look(1.5, Y + 3.2, -1, 0, 35);
        picture(50, "w0-water");
        crossed("poured");
        look(-1.5, Y + 0.2, 1.8, 0, 10);
        picture(8, "w1-glass");
        look(1.5, Y + 3.2, -1, 0, 35);
        after(8, () -> { });
        pull();
        picture(1, "w2-sliding");
        picture(10, "w3-pushed");
        crossed("pushed");
        pull();
        picture(1, "w4-back");
        picture(10, "w5-pulled");
        crossed("pulled");
        hold(Items.BUCKET);
        click(feet, -1.5, 1.8, 6.5);
        look(1.5, Y + 3.2, -1, 0, 35);
        picture(60, "w6-dry");
        crossed("scooped");
    }

    private static void toggle(final ServerLevel level, final BlockPos lever) {
        Structures.in(level).stream().filter(s -> s.cell(lever.getX(), lever.getY(), lever.getZ()) >= 0).findFirst().ifPresent(s -> Within.run(s, within -> {
            final BlockState now = level.getBlockState(lever).cycle(net.minecraft.world.level.block.LeverBlock.POWERED);
            level.setBlock(lever, now, Block.UPDATE_ALL);
            level.updateNeighborsAt(lever, now.getBlock());
            level.updateNeighborsAt(lever.below(), now.getBlock());
            return true;
        }));
    }

    /** Switches the lever and waits until the client shows how the blocks slide. */
    private static void pull() {
        final BlockPos lever = new BlockPos(3, Y + 1, 4);
        server(1, level -> toggle(level, lever));
        until(() -> Structures.in(MC.level).stream().anyMatch(s -> !s.slides.isEmpty()), 40, () -> WorldPhysics.LOGGER.info("CLIENT slides"));
    }

    private static void crossed(final String when) {
        after(1, () -> WorldPhysics.LOGGER.info("CLIENT {}: {} blocks of water, holding {}, bricks at {}, {}", when,
                Structures.in(MC.level).stream().flatMap(s -> java.util.Arrays.stream(s.states)).filter(Flowing::wet).count(), MC.player.getMainHandItem(),
                BlockPos.betweenClosedStream(4, Y + 1, 5, 9, Y + 1, 5).filter(p -> MC.level.getBlockState(p).is(Blocks.BRICKS)).map(p -> p.getX()).toList(), seen(MC.level)));
    }
    /** Trunks fall into a shallow lake of lava. */
    private static void lava() {
        server(40, level -> {
            level.setDayTime(5000);
            box(level, -4, -2, 2, 5, -1, 9, Blocks.STONE, null);
            box(level, -3, -1, 3, 4, -1, 8, Blocks.LAVA, null);
        });
        look(0.5, Y + 4, -1.5, 0, 38);
        server(20, level -> {
            for (int i = 0; i < 2; i++) {
                final List<BlockPos> trunk = new ArrayList<>();
                for (int x = -2; x <= 2; x++) {
                    add(level, trunk, x + i, 2 + i, 4 + 2 * i, (i == 0 ? Blocks.OAK_LOG : Blocks.BIRCH_LOG).defaultBlockState().setValue(RotatedPillarBlock.AXIS, Direction.Axis.X));
                }
                Structures.start(level, trunk);
            }
        });
        int before = 0;
        for (final int t : new int[]{20, 50, 120, 250}) {
            picture(t - before, "g" + t);
            log("after " + t + " ticks");
            before = t;
        }
    }

    /** Two players on one structure, over a real connection. The host pulls the lever, the guest opens the door and places a block. */
    private static void host() {
        final Vec3 mine = new Vec3(10.5, Y + 1, -8.5), other = new Vec3(12.5, Y, -8.5);
        server(40, level -> {
            level.setDayTime(5000);
            level.getServer().setUsesAuthentication(false); // the players of a test have no account
            WorldPhysics.LOGGER.info("HOST open: {}", level.getServer().publishServer(GameType.CREATIVE, false, PORT));
        });
        look(mine.x, mine.y, mine.z, 0, 10);
        until(() -> MC.getSingleplayerServer().getPlayerList().getPlayers().size() == 2, 1600, () -> WorldPhysics.LOGGER.info("HOST the guest is here"));
        server(60, level -> {
            final List<BlockPos> all = new ArrayList<>();
            box(level, 9, 0, -6, 13, 0, -5, Blocks.OAK_PLANKS, all);
            add(level, all, 10, 1, -6, lever());
            add(level, all, 10, 1, -5, Blocks.REDSTONE_LAMP.defaultBlockState());
            add(level, all, 12, 1, -5, door(DoubleBlockHalf.LOWER));
            add(level, all, 12, 2, -5, door(DoubleBlockHalf.UPPER));
            Structures.start(level, all);
            final ServerPlayer guest = level.getServer().getPlayerList().getPlayers().get(1);
            guest.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.GOLD_BLOCK));
            aim(guest, other, new Vec3(12.5, Y + 1.7, -4.9));
        });
        hold(Items.AIR);
        click(mine, 10.5, 1.2, -5.5);
        log("HOST pulled the lever");
        until(() -> seen(MC.level).contains("open"), 400, () -> WorldPhysics.LOGGER.info("HOST sees the door: {}", seen(MC.level)));
        server(10, level -> aim(level.getServer().getPlayerList().getPlayers().get(1), other, new Vec3(11.5, Y + 1, -5.5)));
        until(() -> seen(MC.level).contains("gold"), 400, () -> WorldPhysics.LOGGER.info("HOST sees the block: {}", seen(MC.level)));
        picture(10, "h0-host");
        // A piston and water, which the guest only knows from what the server tells.
        server(1, level -> {
            final List<BlockPos> pusher = new ArrayList<>(), cup = new ArrayList<>();
            box(level, 16, 0, -6, 18, 0, -5, Blocks.OAK_PLANKS, pusher);
            add(level, pusher, 18, 1, -5, Blocks.STICKY_PISTON.defaultBlockState().setValue(net.minecraft.world.level.block.piston.PistonBaseBlock.FACING, Direction.EAST));
            add(level, pusher, 19, 1, -5, Blocks.DIAMOND_BLOCK.defaultBlockState());
            add(level, pusher, 18, 1, -6, lever());
            box(level, 19, 0, -5, 22, 0, -5, Blocks.STONE, null);
            box(level, 20, 1, -5, 20, 1, -5, Blocks.BRICKS, null);
            box(level, 16, 0, -13, 18, 1, -11, Blocks.OAK_PLANKS, cup);
            box(level, 17, 1, -12, 17, 1, -12, Blocks.AIR, null);
            cup.remove(new BlockPos(17, Y + 1, -12));
            Structures.start(level, pusher);
            Within.run(Structures.start(level, cup), within -> {
                within.pour(Map.of(new BlockPos(17, Y + 1, -12), Blocks.WATER.defaultBlockState()));
                return true;
            });
        });
        server(40, level -> toggle(level, new BlockPos(18, Y + 1, -6)));
        until(() -> MC.getSingleplayerServer().getPlayerList().getPlayers().size() == 1, 1200, () -> { });
        log("HOST after the guest left");
    }

    private static boolean open() {
        if (waited % 20 != 0) {
            return false;
        }
        try (var socket = new java.net.Socket()) {
            socket.connect(new java.net.InetSocketAddress("127.0.0.1", PORT), 30);
            return true;
        } catch (final java.io.IOException e) {
            return false;
        }
    }

    private static void guest() {
        until(() -> MC.screen instanceof TitleScreen && MC.getOverlay() == null, 2000, () -> { });
        until(ClientScenes::open, 1500, () -> { });
        after(20, () -> ConnectScreen.startConnecting(MC.screen, MC, ServerAddress.parseString("127.0.0.1:" + PORT), new ServerData("test", "127.0.0.1:" + PORT, ServerData.Type.OTHER), false, null));
        until(() -> MC.player != null && seen(MC.level).contains("lever+powered"), 2000, () -> WorldPhysics.LOGGER.info("GUEST sees the lever: {}", seen(MC.level)));
        after(5, ClientScenes::press);
        after(1, () -> MC.options.keyUse.setDown(false));
        until(() -> seen(MC.level).contains("open"), 100, () -> WorldPhysics.LOGGER.info("GUEST opened the door: {}", seen(MC.level)));
        after(30, ClientScenes::press);
        after(1, () -> MC.options.keyUse.setDown(false));
        until(() -> seen(MC.level).contains("gold"), 100, () -> WorldPhysics.LOGGER.info("GUEST placed a block: {}", seen(MC.level)));
        picture(10, "i0-guest");
        until(() -> Structures.in(MC.level).stream().anyMatch(s -> !s.slides.isEmpty()), 400, () -> WorldPhysics.LOGGER.info("GUEST sees it slide"));
        after(12, () -> {
            final boolean same = MC.level.getBlockState(new BlockPos(21, Y + 1, -5)).is(Blocks.BRICKS) && MC.level.getBlockState(new BlockPos(20, Y + 1, -5)).isAir() && seen(MC.level).contains("water=1");
            WorldPhysics.LOGGER.info("GUEST {}: {}", same ? "sees the same as the host" : "AssertionError, sees something else", seen(MC.level));
        });
        after(20, () -> {
            MC.level.disconnect();
            MC.disconnect(new TitleScreen());
        });
    }

    /** A world that was saved by an older version, named "old". */
    private static void old(final String world) {
        until(() -> MC.screen instanceof TitleScreen && MC.getOverlay() == null, 2000, () -> MC.createWorldOpenFlows().openWorld(world, () -> { }));
        for (int i = 0; i < 5; i++) { // warnings about experimental worlds and the like
            after(40, () -> {
                if (MC.player == null && MC.screen != null) {
                    MC.screen.children().stream().filter(c -> c instanceof net.minecraft.client.gui.components.Button).findFirst().ifPresent(c -> ((net.minecraft.client.gui.components.Button) c).onPress());
                }
            });
        }
        until(() -> MC.player != null, 1000, () -> { });
        server(40, level -> {
            for (final FallingStructure s : Structures.in(level)) {
                WorldPhysics.LOGGER.info("SERVER old: {} blocks at {} rests {} with {} contents", s.states.length, s.position(), s.body.asleep(), java.util.Arrays.stream(s.contents).filter(java.util.Objects::nonNull).toList());
            }
        });
        log("old");
        picture(20, "j0-" + world);
    }
}