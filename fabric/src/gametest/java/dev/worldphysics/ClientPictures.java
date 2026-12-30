package dev.worldphysics;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.TestInput;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.gametest.v1.screenshot.TestScreenshotOptions;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.client.gui.screens.options.OptionsScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.data.worldgen.features.TreeFeatures;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.projectile.arrow.Arrow;
import net.minecraft.world.inventory.RecipeBookType;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RotatedPillarBlock;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaterniond;
import org.joml.Vector3d;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Test only: plays small scenes in new worlds with the real client and saves pictures. Every scene can run on its own. */
abstract class ClientPictures implements FabricClientGameTest {
    static final int Y = -60;
    ClientGameTestContext test;
    TestSingleplayerContext game;
    TestInput input;

    abstract void play();

    /** Only the scenes that were asked for (names with commas between them), or all of them. */
    @Override
    public final void runTest(final ClientGameTestContext context) {
        final String wanted = System.getProperty("worldphysics.scene", "");
        if (wanted.isEmpty() || List.of(wanted.split(",")).contains(this.getClass().getSimpleName())) {
            WorldPhysics.LOGGER.info("CLIENT scene {}", this.getClass().getSimpleName());
            this.run(context);
        }
    }

    void run(final ClientGameTestContext context) {
        this.test = context;
        this.input = context.getInput();
        this.enter(context.worldBuilder().create());
        this.server(level -> {
            level.getServer().getCommands().performPrefixedCommand(level.getServer().createCommandSourceStack(), "time set 5000");
            this.player(level).setGameMode(GameType.CREATIVE);
        });
        this.play();
        this.game.close();
    }

    void enter(final TestSingleplayerContext world) {
        this.game = world;
        world.getConnection().waitForChunksRender();
    }

    void server(final java.util.function.Consumer<ServerLevel> what) {
        this.game.getServer().runOnServer(server -> what.accept(server.overworld()));
    }

    void await(final java.util.function.Predicate<net.minecraft.server.MinecraftServer> what, final int ticks) {
        //#if >=26.2
        this.game.getServer().waitFor(what, ticks);
        //#else
        //$$ for (int i = 0; !this.game.getServer().computeOnServer(what::test); i++) {
        //$$     if (i == ticks) {
        //$$         throw new AssertionError("waited in vain");
        //$$     }
        //$$     this.test.waitTick();
        //$$ }
        //#endif
    }

    ServerPlayer player(final ServerLevel level) {
        return level.getServer().getPlayerList().getPlayers().getFirst();
    }

    void look(final double x, final double y, final double z, final float yaw, final float pitch) {
        this.server(level -> {
            final ServerPlayer player = this.player(level);
            player.getAbilities().flying = player.gameMode.getGameModeForPlayer() == GameType.CREATIVE;
            player.onUpdateAbilities();
            player.teleportTo(level, x, y, z, Set.of(), yaw, pitch, true);
        });
        this.test.waitTicks(5);
    }

    /** Looks from these feet at a point of the first structure, in its own coordinates, and presses the right button. */
    void click(final Vec3 feet, final double x, final double y, final double z) {
        final float[] turn = new float[2];
        this.server(level -> System.arraycopy(aim(Structures.in(level).getFirst(), feet, new Vec3(x, Y + y, z)), 0, turn, 0, 2));
        this.look(feet.x, feet.y, feet.z, turn[0], turn[1]);
        this.input.pressKey(options -> options.keyUse);
        this.test.waitTicks(6);
    }

    static float[] aim(final FallingStructure s, final Vec3 feet, final Vec3 local) {
        final Vec3 way = s.toWorld(local).subtract(feet.add(0, 1.62, 0));
        return new float[]{(float) Math.toDegrees(Math.atan2(-way.x, way.z)), (float) -Math.toDegrees(Math.atan2(way.y, way.horizontalDistance()))};
    }

    void hold(final Item item) {
        this.server(level -> this.player(level).setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(item)));
        this.test.waitTicks(3);
    }

    /** What one client sees of all structures, without the plain blocks. */
    static String seen(final Level level) {
        final StringBuilder all = new StringBuilder();
        for (final FallingStructure s : Structures.in(level)) {
            all.append(s.states.length).append(" blocks:");
            final Map<String, Integer> kinds = new java.util.TreeMap<>();
            for (final BlockState state : s.states) {
                final String text = state.toString();
                kinds.merge(state.getBlock().getDescriptionId().replace("block.minecraft.", "") + (text.contains("open=true") ? "+open" : "") + (text.contains("lit=true") ? "+lit" : "")
                        + (text.contains("powered=true") ? "+powered" : "") + (text.contains("extended=true") ? "+extended" : ""), 1, Integer::sum);
            }
            all.append(kinds).append(" ");
        }
        return all.toString();
    }

    void picture(final String name) {
        this.test.takeScreenshot(TestScreenshotOptions.of(name).disableCounterPrefix().withDestinationDir(Path.of("pictures")));
    }

    static void box(final ServerLevel level, final int x1, final int y1, final int z1, final int x2, final int y2, final int z2, final Block block, final List<BlockPos> all) {
        for (final BlockPos p : BlockPos.betweenClosed(x1, Y + y1, z1, x2, Y + y2, z2)) {
            level.setBlock(p.immutable(), block.defaultBlockState(), 2 | 16);
            if (all != null && !all.contains(p)) {
                all.add(p.immutable());
            }
        }
    }

    static void slanted(final ServerLevel level, final BlockPos pos, final Block source, final int cuts, final Direction front) {
        level.setBlock(pos, SlantedBlocks.BLOCK.defaultBlockState().setValue(NotchedLogBlock.CUTS, cuts).setValue(NotchedLogBlock.FRONT, front), 2 | 16);
        ((SlantedBlockEntity) level.getBlockEntity(pos)).set(source.defaultBlockState(), 0);
    }

    /** Cut blocks of all kinds next to each other, and all screens. */
    /** A copy of a player's city, only where City was made for that version of the game. */
    public static final class Town implements FabricClientGameTest {
        @Override
        public void runTest(final ClientGameTestContext test) {
            if ("City".equals(System.getProperty("worldphysics.scene", ""))) {
                try {
                    ((FabricClientGameTest) Class.forName("dev.worldphysics.City").getDeclaredConstructor().newInstance()).runTest(test);
                } catch (final ReflectiveOperationException e) {
                    throw new IllegalStateException(e);
                }
            }
        }
    }
    public static final class Looks extends ClientPictures {
        @Override
        void play() {
            this.server(level -> {
                box(level, -8, 0, 0, 8, 0, 8, Blocks.SMOOTH_STONE, null);
                int i = 0;
                for (final NotchedLogBlock log : Chopping.NOTCHED.values()) {
                    final int x = 6 - i;
                    level.setBlock(new BlockPos(x, Y + 1, 2), log.defaultBlockState().setValue(NotchedLogBlock.FRONT, Direction.NORTH).setValue(NotchedLogBlock.CUTS, 1 + i % 3), 2 | 16);
                    level.setBlock(new BlockPos(x, Y + 2, 2), log.log().defaultBlockState(), 2 | 16);
                    i++;
                }
                for (int cuts = 1; cuts <= 16; cuts++) {
                    level.setBlock(new BlockPos(8 - cuts, Y + 3, 5), Blocks.OAK_LOG.defaultBlockState(), 2 | 16);
                    level.setBlock(new BlockPos(8 - cuts, Y + 4, 5), Chopping.NOTCHED.get("oak_log").defaultBlockState().setValue(NotchedLogBlock.FRONT, Direction.NORTH).setValue(NotchedLogBlock.CUTS, cuts), 2 | 16);
                    level.setBlock(new BlockPos(8 - cuts, Y + 5, 5), Blocks.OAK_LOG.defaultBlockState(), 2 | 16);
                }
                final Block[] kinds = {Blocks.STONE, Blocks.GRASS_BLOCK, Blocks.DIRT, Blocks.COBBLESTONE, Blocks.OAK_PLANKS, Blocks.OAK_LEAVES, Blocks.SANDSTONE, Blocks.BOOKSHELF, Blocks.FURNACE, Blocks.DIAMOND_BLOCK, Blocks.GLOWSTONE, Blocks.QUARTZ_BRICKS};
                for (i = 0; i < kinds.length; i++) {
                    slanted(level, new BlockPos(6 - i, Y + 1, 0), kinds[i], 1 + i % 3, Direction.NORTH);
                }
            });
            this.look(0.5, Y + 3.2, -5, 0, 14);
            this.test.waitTicks(20);
            this.picture("a1-blocks");
            this.look(-3.5, Y + 2.2, -2.2, -15, 25);
            this.test.waitTicks(10);
            this.picture("a2-near");
            this.look(4.5, Y + 2.2, -2.2, 15, 25);
            this.test.waitTicks(10);
            this.picture("a3-near");

            // Somebody hits cut blocks that stand in the world.
            this.server(level -> {
                level.setBlock(new BlockPos(20, Y, 0), Chopping.NOTCHED.get("oak_log").defaultBlockState().setValue(NotchedLogBlock.FRONT, Direction.NORTH).setValue(NotchedLogBlock.CUTS, 2), 2 | 16);
                slanted(level, new BlockPos(24, Y, 0), Blocks.OAK_PLANKS, 2, Direction.NORTH);
                this.player(level).setGameMode(GameType.SURVIVAL);
            });
            for (final int x : new int[]{20, 24}) {
                this.look(x + 0.5, Y, -1.4, 0, 32);
                this.server(level -> level.destroyBlockProgress(-7, new BlockPos(x, Y, 0), 6));
                this.test.waitTicks(10);
                this.test.runOnClient(mc -> WorldPhysics.LOGGER.info("CLIENT cracks in the world at {}", mc.hitResult instanceof final net.minecraft.world.phys.BlockHitResult hit ? mc.level.getBlockState(hit.getBlockPos()) : null));
                this.picture("a3-cracks" + x);
                this.server(level -> level.destroyBlockProgress(-7, new BlockPos(x, Y, 0), -1));
                this.test.waitTicks(5);
            }

            this.server(level -> {
                final ServerPlayer player = this.player(level);
                player.setGameMode(GameType.SURVIVAL);
                player.getInventory().clearContent();
                Chopping.PIECES.values().forEach(piece -> player.getInventory().add(new ItemStack(piece, 4)));
                for (final Item whole : new Item[]{Items.COBBLESTONE, Items.DIRT, Items.GRASS_BLOCK, Items.OAK_PLANKS, Items.OAK_LEAVES, Items.BOOKSHELF, Items.FURNACE, Items.DIAMOND_BLOCK, Items.GLOWSTONE, Items.SANDSTONE, Items.STONE_BRICKS, Blocks.SNOW_BLOCK.asItem()}) {
                    player.getInventory().add(SlantedBlocks.piece(whole).copyWithCount(4));
                }
            });
            this.test.waitTicks(10);
            this.test.setScreen(() -> new InventoryScreen(net.minecraft.client.Minecraft.getInstance().player));
            this.test.waitTicks(5);
            this.picture("a4-inventory");
            this.test.setScreen(() -> null);
            this.test.runOnClient(mc -> mc.player.getRecipeBook().setOpen(RecipeBookType.CRAFTING, true));
            this.test.setScreen(() -> new InventoryScreen(net.minecraft.client.Minecraft.getInstance().player));
            this.test.waitTicks(10);
            this.picture("a5-recipe-book");
            this.test.setScreen(() -> new OptionsScreen(null, net.minecraft.client.Minecraft.getInstance().options));
            this.test.waitTicks(5);
            this.picture("a6-options");
            this.test.clickScreenButton("worldphysics.options");
            this.test.waitTicks(5);
            this.picture("a7-settings");
            this.test.runOnClient(mc -> {
                mc.getLanguageManager().setSelected("zh_cn");
                mc.options.languageCode = "zh_cn";
                mc.reloadResourcePacks();
            });
            this.test.waitTicks(5);
            this.test.waitFor(mc -> mc.gui.overlay() == null, 1200);
            this.test.setScreen(() -> new SettingsScreen(null));
            this.test.waitTicks(5);
            this.picture("a8-settings-zh");
            this.test.setScreen(() -> new InventoryScreen(net.minecraft.client.Minecraft.getInstance().player));
            this.input.setCursorPos(640, 390);
            this.test.waitTicks(5);
            this.picture("a9-inventory-zh");
            this.test.setScreen(() -> null);
            this.test.runOnClient(mc -> {
                mc.getLanguageManager().setSelected("en_us");
                mc.options.languageCode = "en_us";
                mc.reloadResourcePacks();
            });
            this.test.waitTicks(5);
            this.test.waitFor(mc -> mc.gui.overlay() == null, 1200);
        }
    }

    /** Chops trees, stands on a fallen floor, mines a block of it, blows it up, saves and loads. */
    public static final class Felling extends ClientPictures {
        /** Trees of the game: x, z, seed, kind, whether it is felled. */
        private static final int[][] GROWN = {{-14, 14, 3, 0, 1}, {-4, 16, 2, 1, 1}, {6, 16, 5, 2, 1}, {12, 18, 7, 2, 0}};
        private final Map<Integer, Vec3> last = new HashMap<>();
        private final Map<Integer, Integer> sizes = new HashMap<>();
        private double jump;
        private int changes;

        @Override
        void play() {
            this.server(Felling::build);
            this.look(-1, Y + 3, 7, 0, 5);
            this.test.waitTicks(40);
            this.picture("b0-before");
            final boolean[] watching = {true};
            net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents.END_CLIENT_TICK.register(mc -> {
                if (watching[0] && mc.level != null) {
                    this.smooth();
                }
            });
            this.server(Felling::cut);
            for (int t = 1; t <= 110; t++) {
                this.test.waitTick();
                if (t % 5 == 0 && t >= 20 && t <= 60) {
                    this.picture("b1-falling" + t);
                }
            }
            watching[0] = false;
            WorldPhysics.LOGGER.info("CLIENT smooth: largest jump between two ticks {} blocks, blocks changed {} times", this.jump, this.changes);
            this.picture("b2-rest");
            this.server(level -> {
                log(level, "rest");
                final ServerPlayer player = this.player(level);
                player.setGameMode(GameType.SURVIVAL);
                player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.IRON_AXE));
            });
            this.look(12.5, Y + 3, 1.2, 0, 30);
            this.test.waitTicks(20);
            this.test.runOnClient(mc -> WorldPhysics.LOGGER.info("CLIENT stands at y {} onGround {}", mc.player.getY() - Y, mc.player.onGround()));
            this.picture("b3-standing");
            this.input.holdKeyFor(options -> options.keyUp, 6);
            this.test.runOnClient(mc -> {
                WorldPhysics.LOGGER.info("CLIENT walked to z {} y {} onGround {}", mc.player.getZ(), mc.player.getY() - Y, mc.player.onGround());
                mc.player.setXRot(60);
            });
            this.test.waitTicks(3);
            this.picture("b4-outline");
            this.input.holdKey(options -> options.keyAttack);
            boolean cracked = false;
            for (int t = 0; t < 60; t++) {
                this.test.waitTick();
                if (!cracked && this.test.computeOnClient(mc -> HittingClient.progress > 0.5)) {
                    cracked = true;
                    this.picture("b5-cracks");
                }
                if (Boolean.getBoolean("worldphysics.closely")) {
                    this.test.runOnClient(mc -> WorldPhysics.LOGGER.info("CLIENT mining {} aim {} target {}", HittingClient.progress, HittingClient.aim == null ? null : HittingClient.aim.getBlockPos(), HittingClient.target));
                    this.picture("b5-" + (100 + t));
                }
            }
            this.input.releaseKey(options -> options.keyAttack);
            this.picture("b6-mined");
            final boolean seen = cracked;
            this.test.runOnClient(mc -> WorldPhysics.LOGGER.info("CLIENT cracks {} now at y {} onGround {} health {} items {}", seen, mc.player.getY() - Y, mc.player.onGround(), mc.player.getHealth(),
                    mc.player.getInventory().getNonEquipmentItems().stream().filter(i -> !i.isEmpty()).toList()));
            this.server(level -> this.player(level).setGameMode(GameType.CREATIVE));
            this.look(7, Y + 5, -13, 0, 15);
            this.server(level -> level.explode(null, 5, Y + 1, 0.5, 4, Level.ExplosionInteraction.TNT));
            this.test.waitTicks(3);
            this.picture("b7-tnt");
            this.test.waitTicks(8);
            this.server(level -> log(level, "saved"));
            this.game.close();
            this.enter(this.game.getWorldSave().open());
            this.test.waitTicks(20);
            this.server(level -> log(level, "loaded"));
            this.picture("b8-loaded");
        }

        /** Every tick has to be drawn from where the last one ended, also when leaves broke in between. */
        private void smooth() {
            for (final FallingStructure s : Structures.in(net.minecraft.client.Minecraft.getInstance().level)) {
                final var local = new Vector3d(0, Y + 3, 0).sub(s.center);
                final var old = new Quaterniond(s.before).transform(new Vector3d(local)).add(s.xOld, s.yOld, s.zOld);
                final var now = new Quaterniond(s.now).transform(local).add(s.getX(), s.getY(), s.getZ());
                final var was = this.last.put(s.getId(), new Vec3(now.x, now.y, now.z));
                final Integer size = this.sizes.put(s.getId(), s.states.length);
                if (was != null) {
                    this.jump = Math.max(this.jump, was.distanceTo(new Vec3(old.x, old.y, old.z)));
                    this.changes += size == s.states.length ? 0 : 1;
                }
            }
        }

        private static void tree(final ServerLevel level, final int x, final int z) {
            for (int y = 0; y < 8; y++) {
                level.setBlock(new BlockPos(x, Y + y, z), Blocks.OAK_LOG.defaultBlockState(), 3);
            }
            for (int dx = -2; dx <= 2; dx++) {
                for (int dy = 5; dy < 10; dy++) {
                    for (int dz = -2; dz <= 2; dz++) {
                        final BlockPos p = new BlockPos(x + dx, Y + dy, z + dz);
                        if (Math.abs(dx) + Math.abs(dz) < (dy < 8 ? 4 : 2) && level.getBlockState(p).isAir()) {
                            level.setBlock(p, Blocks.OAK_LEAVES.defaultBlockState(), 3);
                        }
                    }
                }
            }
        }

        private static void build(final ServerLevel level) {
            tree(level, 0, 0);
            for (final int[] at : GROWN) {
                FallTests.plant(level, at[3] == 0 ? TreeFeatures.FANCY_OAK : at[3] == 1 ? TreeFeatures.BIRCH : TreeFeatures.OAK, at[2], new BlockPos(at[0], Y, at[1]), 0);
            }
            box(level, 12, 0, 2, 12, 1, 2, Blocks.STONE_BRICKS, null);
            final Block[] floor = {Blocks.OAK_PLANKS, Blocks.GRASS_BLOCK, Blocks.OAK_LOG, Blocks.SPRUCE_PLANKS, Blocks.COBBLESTONE};
            for (int x = 10; x <= 14; x++) {
                box(level, x, 2, 0, x, 2, 4, floor[x - 10], null);
            }
            level.setBlock(new BlockPos(14, Y + 3, 4), Blocks.CHEST.defaultBlockState(), 3);
            level.setBlock(new BlockPos(10, Y + 3, 4), Blocks.TORCH.defaultBlockState(), 3);
            slanted(level, new BlockPos(10, Y + 3, 3), Blocks.GRASS_BLOCK, 2, Direction.NORTH);
        }

        private static void cut(final ServerLevel level) {
            final BlockPos cut = new BlockPos(0, Y + 1, 0);
            WorldPhysics.MANAGER.pushNext(level, cut, new Vector3d(1, 0, 0));
            level.setBlock(cut, Blocks.AIR.defaultBlockState(), 3);
            for (final int[] at : GROWN) {
                if (at[4] == 1) {
                    FallTests.chop(level, new BlockPos(at[0], Y + 1, at[1]));
                }
            }
            level.setBlock(new BlockPos(12, Y, 2), Blocks.AIR.defaultBlockState(), 3);
            level.setBlock(new BlockPos(12, Y + 1, 2), Blocks.AIR.defaultBlockState(), 3);
        }

        private static void log(final ServerLevel level, final String when) {
            for (final FallingStructure s : Structures.in(level)) {
                WorldPhysics.LOGGER.info("SERVER {}: {} blocks at {} rests {} | {} ms", when, s.states.length, s.position(), s.body.asleep(), Structures.lastMillis);
            }
        }
    }

    /** Two players in one world. The host builds, the guest fells the tree and takes a block of it. Both write down what they see. */
    public static final class Host extends ClientPictures {
        @Override
        void play() {
            this.server(level -> {
                Felling.tree(level, 0, 0);
                level.getServer().setUsesAuthentication(false); // the players of a test have no account
                try {
                    level.getServer().getConnection().startTcpServerListener(java.net.InetAddress.getLoopbackAddress(), Guest.PORT);
                } catch (final java.io.IOException e) {
                    throw new java.io.UncheckedIOException(e);
                }
            });
            this.look(0.5, Y + 4, -12, 0, 10);
            WorldPhysics.LOGGER.info("HOST open");
            this.await(server -> server.getPlayerList().getPlayers().size() == 2, 1200);
            this.server(level -> {
                final ServerPlayer guest = guest(level);
                guest.setGameMode(GameType.SURVIVAL);
                guest.teleportTo(level, 2.6, Y, 0.5, Set.of(), 90, 0, true);
                guest.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.IRON_AXE));
            });
            this.await(server -> !Structures.in(server.overworld()).isEmpty(), 600);
            this.server(level -> guest(level).teleportTo(level, 4.5, Y, -5, Set.of(), 0, 10, true)); // or the tree hits whoever felled it
            WorldPhysics.LOGGER.info("HOST tree falls");
            this.test.waitTicks(12);
            this.picture("d1-host");
            this.test.waitTicks(160);
            this.server(level -> {
                final ServerPlayer guest = guest(level);
                guest.hurtServer(level, level.damageSources().generic(), 1000);
                WorldPhysics.LOGGER.info("HOST guest has {} health", guest.getHealth());
            });
            // Both work on the same structure.
            this.await(server -> server.getPlayerList().getPlayers().size() == 2 && guest(server.overworld()).getHealth() > 0, 600);
            this.test.waitTicks(50);
            final Vec3 feet = new Vec3(10.5, Y + 1, -8.5), other = new Vec3(12.5, Y + 1, -8.5);
            this.server(level -> {
                List.copyOf(Structures.in(level)).forEach(FallingStructure::discard);
                final List<BlockPos> all = new ArrayList<>();
                box(level, 9, 0, -6, 13, 0, -5, Blocks.OAK_PLANKS, all);
                Working.add(level, all, 10, 1, -6, Blocks.LEVER.defaultBlockState().setValue(net.minecraft.world.level.block.LeverBlock.FACE, net.minecraft.world.level.block.state.properties.AttachFace.FLOOR));
                Working.add(level, all, 10, 1, -5, Blocks.REDSTONE_LAMP.defaultBlockState());
                Working.add(level, all, 12, 1, -5, Blocks.OAK_DOOR.defaultBlockState().setValue(net.minecraft.world.level.block.DoorBlock.FACING, Direction.SOUTH));
                Working.add(level, all, 12, 2, -5, Blocks.OAK_DOOR.defaultBlockState().setValue(net.minecraft.world.level.block.DoorBlock.FACING, Direction.SOUTH)
                        .setValue(net.minecraft.world.level.block.DoorBlock.HALF, net.minecraft.world.level.block.state.properties.DoubleBlockHalf.UPPER));
                final FallingStructure s = Structures.start(level, all);
                final ServerPlayer guest = guest(level);
                guest.setGameMode(GameType.CREATIVE);
                final float[] turn = aim(s, other, new Vec3(12.5, Y + 1.7, -4.9));
                guest.teleportTo(level, other.x, other.y - 1, other.z, Set.of(), turn[0], (float) (turn[1] - 12), true);
            });
            this.test.waitTicks(20);
            this.hold(Items.AIR);
            this.click(feet, 10.5, 1.2, -5.5);
            this.test.runOnClient(mc -> WorldPhysics.LOGGER.info("HOST pulled the lever and sees {}", seen(mc.level)));
            final int ticks = this.test.waitFor(mc -> seen(mc.level).contains("open"), 400);
            this.test.runOnClient(mc -> WorldPhysics.LOGGER.info("HOST after {} ticks sees {}", ticks, seen(mc.level)));
            this.picture("d2-together");
            // A piston and water, which the guest only knows from what the server tells.
            this.server(level -> {
                final List<BlockPos> pusher = new ArrayList<>(), cup = new ArrayList<>();
                box(level, 16, 0, -6, 18, 0, -5, Blocks.OAK_PLANKS, pusher);
                Working.add(level, pusher, 18, 1, -5, Blocks.STICKY_PISTON.defaultBlockState().setValue(net.minecraft.world.level.block.piston.PistonBaseBlock.FACING, Direction.EAST));
                Working.add(level, pusher, 19, 1, -5, Blocks.GOLD_BLOCK.defaultBlockState());
                Working.add(level, pusher, 18, 1, -6, Blocks.LEVER.defaultBlockState().setValue(net.minecraft.world.level.block.LeverBlock.FACE, net.minecraft.world.level.block.state.properties.AttachFace.FLOOR));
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
            this.test.waitTicks(40);
            this.server(level -> Crossing.toggle(level, new BlockPos(18, Y + 1, -6)));
            this.await(server -> server.getPlayerList().getPlayers().size() == 1, 1200);
            this.server(level -> Felling.log(level, "after the guest left"));
            this.picture("d2-host");
        }

        static ServerPlayer guest(final ServerLevel level) {
            return level.getServer().getPlayerList().getPlayers().get(1);
        }
    }

    public static final class Guest extends ClientPictures {
        static final int PORT = 25599;

        @Override
        void run(final ClientGameTestContext context) {
            this.test = context;
            this.input = context.getInput();
            this.play();
        }

        @Override
        void play() {
            this.test.runOnClient(mc -> net.minecraft.client.gui.screens.ConnectScreen.startConnecting(mc.gui.screen(), mc, net.minecraft.client.multiplayer.resolver.ServerAddress.parseString("127.0.0.1:" + PORT),
                    new net.minecraft.client.multiplayer.ServerData("test", "127.0.0.1:" + PORT, net.minecraft.client.multiplayer.ServerData.Type.OTHER), false, null));
            this.test.waitFor(mc -> mc.player != null && mc.gui.screen() == null && mc.player.getMainHandItem().is(Items.IRON_AXE), 1200);
            this.test.waitTicks(30);
            this.picture("e0-guest");
            this.input.holdKey(options -> options.keyAttack);
            final int ticks = this.test.waitFor(mc -> !Structures.in(mc.level).isEmpty(), 400);
            this.input.releaseKey(options -> options.keyAttack);
            WorldPhysics.LOGGER.info("GUEST felled the tree after {} ticks", ticks);
            this.test.waitTicks(12);
            this.picture("e1-guest");
            for (int i = 0; i < 5; i++) {
                this.test.waitTicks(20);
                this.test.runOnClient(mc -> WorldPhysics.LOGGER.info("GUEST {} sees {}", mc.player.position(), Structures.in(mc.level).stream().map(s -> s.states.length + " blocks at " + s.position()).toList()));
            }
            this.picture("e2-guest");
            this.input.holdKey(options -> options.keyAttack);
            this.test.waitTicks(30);
            this.input.releaseKey(options -> options.keyAttack);
            this.picture("e3-guest");
            // The host strikes.
            Crossing.watch();
            WorldPhysics.LOGGER.info("GUEST waits for the end");
            this.test.waitFor(mc -> mc.gui.screen() instanceof net.minecraft.client.gui.screens.DeathScreen, 400);
            this.test.waitTicks(25);
            this.test.runOnClient(mc -> WorldPhysics.LOGGER.info("GUEST dead sees {}", Structures.in(mc.level).stream().map(s -> s.states.length + " blocks at " + s.position()).toList()));
            this.test.clickScreenButton("deathScreen.respawn");
            this.test.waitTicks(40);
            this.test.runOnClient(mc -> WorldPhysics.LOGGER.info("GUEST again at {} sees {}", mc.player.position(), Structures.in(mc.level).stream().map(s -> s.states.length + " blocks at " + s.position()).toList()));
            this.picture("e4-guest");
            this.test.runOnClient(mc -> {
                WorldPhysics.LOGGER.info("GUEST has {}", mc.player.getInventory().getNonEquipmentItems().stream().filter(i -> !i.isEmpty()).toList());
            });
            this.test.waitFor(mc -> seen(mc.level).contains("lever+powered"), 600);
            this.test.runOnClient(mc -> WorldPhysics.LOGGER.info("GUEST sees the lever: {}", seen(mc.level)));
            this.test.waitTicks(10);
            this.input.pressKey(options -> options.keyUse);
            this.test.waitTicks(10);
            this.picture("e5-guest");
            this.test.runOnClient(mc -> WorldPhysics.LOGGER.info("GUEST opened the door: {}", seen(mc.level)));
            this.test.waitFor(mc -> Crossing.slid, 400);
            this.test.waitTicks(12);
            this.test.runOnClient(mc -> {
                WorldPhysics.LOGGER.info("GUEST saw it slide: {}, then {} at 21", seen(mc.level), mc.level.getBlockState(new BlockPos(21, Y + 1, -5)));
                if (!mc.level.getBlockState(new BlockPos(21, Y + 1, -5)).is(Blocks.BRICKS) || !mc.level.getBlockState(new BlockPos(20, Y + 1, -5)).isAir() || !seen(mc.level).contains("water=1")) {
                    throw new AssertionError("the guest sees something else than the host");
                }
            });
            this.test.waitTicks(20);
            this.test.runOnClient(mc -> {
                //#if >=1.21.9
                mc.disconnectFromWorld(net.minecraft.network.chat.Component.literal("done"));
                //#elseif >=1.21.6
                //$$ mc.level.disconnect(net.minecraft.network.chat.Component.literal("done"));
                //$$ mc.disconnect(new TitleScreen(), false);
                //#else
                //$$ mc.level.disconnect();
                //$$ mc.disconnect(new TitleScreen(), false);
                //#endif
            });
            this.test.waitTicks(20);
            this.test.setScreen(TitleScreen::new);
            this.test.waitTicks(5);
        }
    }

    /** How long a very large structure takes to draw. */
    public static final class Heavy extends ClientPictures {
        @Override
        void play() {
            final List<BlockPos> all = new ArrayList<>();
            this.server(level -> {
                box(level, -10, 3, 14, 9, 22, 33, Blocks.OAK_PLANKS, null);
                BlockPos.betweenClosed(-10, Y + 3, 14, 9, Y + 22, 33).forEach(p -> all.add(p.immutable()));
            });
            this.look(0, Y + 14, -14, 0, 8);
            this.test.waitTicks(40);
            this.server(level -> Structures.start(level, all).body.spin.set(0.1, 0.2, 0.1));
            this.test.waitFor(mc -> !Structures.in(mc.level).isEmpty(), 200);
            this.test.waitTicks(3);
            this.picture("f0-heavy");
            this.test.runOnClient(mc -> {
                final FallingStructure s = Structures.in(mc.level).iterator().next();
                final long[] time = new long[4];
                for (int i = 0; i < 40; i++) {
                    s.drawn = null;
                    final long a = System.nanoTime();
                    final StructureMesh mesh = StructureMesh.of(s);
                    final long b = System.nanoTime();
                    final int[] light = mesh.light(s);
                    final long c = System.nanoTime();
                    try (var memory = new com.mojang.blaze3d.vertex.ByteBufferBuilder(1 << 20)) {
                        final var buffer = new com.mojang.blaze3d.vertex.BufferBuilder(memory, com.mojang.renderpearl.api.pipeline.PrimitiveTopology.QUADS, com.mojang.blaze3d.vertex.DefaultVertexFormat.BLOCK);
                        for (final var layer : mesh.layers()) {
                            mesh.draw(layer, new com.mojang.blaze3d.vertex.PoseStack().last(), buffer, light, s.now, StructureMesh.Sides.in(mc.level));
                        }
                    }
                    final long d = System.nanoTime();
                    if (i >= 20) {
                        time[0] += b - a;
                        time[1] += c - b;
                        time[2] += d - c;
                    }
                }
                WorldPhysics.LOGGER.info("CLIENT heavy: {} blocks, surfaces {} us, light {} us, drawing {} us", s.states.length, time[0] / 20000, time[1] / 20000, time[2] / 20000);
            });
            this.test.waitTicks(60);
            this.picture("f1-heavy");
            this.server(level -> WorldPhysics.LOGGER.info("SERVER heavy: {} parts, {} ms", Structures.in(level).size(), Structures.lastMillis));
        }
    }

    /** What stands behind glass must be seen through it: in the same structure, in another one and in the world. */
    public static final class Glass extends ClientPictures {
        @Override
        void play() {
            this.server(level -> {
                box(level, -8, 0, -4, 8, 0, 14, Blocks.SMOOTH_STONE, null);
                box(level, -3, 1, 10, 3, 2, 10, Blocks.CHEST, null); // of the world, behind everything
                final Block[] panes = {Blocks.GLASS, Blocks.STAINED_GLASS.red(), Blocks.ICE, Blocks.SLIME_BLOCK, Blocks.STAINED_GLASS.lightBlue()};
                final List<FallingStructure> made = new ArrayList<>();
                for (int turn = 0; turn < 2; turn++) { // two of them, one behind the other from both sides
                    final int front = turn == 0 ? 3 : 7, back = turn == 0 ? 5 : 5 + 4;
                    final List<BlockPos> all = new ArrayList<>();
                    for (int x = -2; x <= 2; x++) {
                        box(level, x, 1, front, x, 1, back, Blocks.OAK_PLANKS, all);
                        box(level, x, 2, front, x, 4, front, panes[x + 2], all);
                    }
                    box(level, -2, 2, back, 2, 2, back, Blocks.GOLD_BLOCK, all); // chests and a banner stand on it
                    box(level, -2, 3, back, 0, 3, back, Blocks.CHEST, all);
                    box(level, 2, 3, back, 2, 3, back, net.minecraft.core.registries.BuiltInRegistries.BLOCK.getValue(net.minecraft.resources.Identifier.withDefaultNamespace("yellow_banner")), all);
                    made.add(Structures.start(level, all));
                }
                for (final FallingStructure s : made) {
                    s.body.place(new Vector3d(s.body.position), new Quaterniond().rotationY(0.12), new Vector3d(), new Vector3d());
                    s.follow();
                }
            });
            this.look(-1.5, Y + 2.5, -2.5, -12, 4);
            this.test.waitTicks(30);
            this.picture("h1-glass");
            this.look(4.5, Y + 4.5, 0, 32, 18);
            this.test.waitTicks(5);
            this.picture("h2-glass");
            this.look(1.5, Y + 2.5, 14.5, 168, 4);
            this.test.waitTicks(5);
            this.picture("h3-glass");
        }
    }

    /** Real right clicks on a tilted structure with a door, a lever, a lamp and a burning furnace, and new blocks on it. */
    public static final class Working extends ClientPictures {
        private static final Vec3 FEET = new Vec3(0.5, Y + 2.6, 1.6);

        @Override
        void play() {
            this.server(level -> {
                box(level, -8, 0, -4, 8, 0, 12, Blocks.SMOOTH_STONE, null);
                final List<BlockPos> all = new ArrayList<>();
                box(level, 2, 1, 4, 2, 1, 6, Blocks.POLISHED_ANDESITE, null); // it leans on this
                box(level, -2, 2, 4, 3, 2, 6, Blocks.SPRUCE_PLANKS, all);
                box(level, -2, 3, 6, 1, 4, 6, Blocks.STONE_BRICKS, all);
                add(level, all, -1, 3, 5, Blocks.FURNACE.defaultBlockState());
                final var furnace = (net.minecraft.world.level.block.entity.FurnaceBlockEntity) level.getBlockEntity(new BlockPos(-1, Y + 3, 5));
                furnace.setItem(0, new ItemStack(Items.RAW_IRON, 8));
                furnace.setItem(1, new ItemStack(Items.COAL, 2));
                add(level, all, 0, 3, 4, Blocks.LEVER.defaultBlockState().setValue(net.minecraft.world.level.block.LeverBlock.FACE, net.minecraft.world.level.block.state.properties.AttachFace.FLOOR));
                add(level, all, 0, 3, 5, Blocks.REDSTONE_LAMP.defaultBlockState());
                add(level, all, 2, 3, 5, Blocks.OAK_DOOR.defaultBlockState().setValue(net.minecraft.world.level.block.DoorBlock.FACING, Direction.SOUTH));
                add(level, all, 2, 4, 5, Blocks.OAK_DOOR.defaultBlockState().setValue(net.minecraft.world.level.block.DoorBlock.FACING, Direction.SOUTH)
                        .setValue(net.minecraft.world.level.block.DoorBlock.HALF, net.minecraft.world.level.block.state.properties.DoubleBlockHalf.UPPER));
                final FallingStructure s = Structures.start(level, all);
                final double angle = Math.atan(0.25), a = s.body.position.x + 2, b = s.body.position.y - Y - 2;
                s.body.place(new Vector3d(-2 + a * Math.cos(angle) - b * Math.sin(angle), Y + 1.02 + a * Math.sin(angle) + b * Math.cos(angle), s.body.position.z),
                        new Quaterniond().rotationZ(angle), new Vector3d(), new Vector3d());
                s.follow();
            });
            this.look(FEET.x, FEET.y, FEET.z - 2.5, 0, 12);
            this.test.waitTicks(40);
            this.picture("d0-before");
            this.log("before");
            this.click(0.5, 3.2, 4.5);
            this.click(2.5, 3.7, 5.1);
            this.log("switched");
            this.look(FEET.x, FEET.y, FEET.z - 2.5, 0, 12);
            this.test.waitTicks(10);
            this.picture("d1-switched");
            this.click(0.5, 3.2, 4.5);
            this.test.waitTicks(10);
            this.log("lever back");
            this.click(0.5, 3.2, 4.5);

            this.hold(Items.GOLD_BLOCK);
            this.click(-1.5, 3, 4.5);
            this.hold(Items.TORCH);
            this.click(-1.5, 4, 4.5);
            this.hold(Items.OAK_STAIRS);
            this.click(3.5, 3, 4.5);
            this.log("placed");
            this.look(FEET.x, FEET.y, FEET.z - 2.5, 0, 12);
            this.test.waitTicks(10);
            this.picture("d2-placed");
            this.look(-0.9, Y + 1.8, 2.4, 0, 10);
            this.test.waitTicks(60);
            this.picture("d3-furnace");

            this.hold(Items.AIR);
            this.click(-0.5, 3.5, 5);
            this.test.waitTicks(5);
            this.picture("d4-window");
            this.test.runOnClient(mc -> WorldPhysics.LOGGER.info("CLIENT window {} shows {}", mc.gui.screen() == null ? null : mc.gui.screen().getClass().getSimpleName(),
                    mc.player.containerMenu.slots.stream().limit(3).map(slot -> slot.getItem().toString()).toList()));
        }

        static void add(final ServerLevel level, final List<BlockPos> all, final int x, final int y, final int z, final BlockState state) {
            level.setBlock(new BlockPos(x, Y + y, z), state, 2 | 16);
            all.add(new BlockPos(x, Y + y, z));
        }

        private void click(final double x, final double y, final double z) {
            this.click(FEET, x, y, z);
        }

        /** What the client itself believes. */
        private void log(final String when) {
            this.test.runOnClient(mc -> {
                final FallingStructure s = Structures.in(mc.level).stream().findFirst().orElseThrow();
                final List<String> all = new ArrayList<>();
                for (int i = 0; i < s.states.length; i++) {
                    if (!s.states[i].is(Blocks.SPRUCE_PLANKS) && !s.states[i].is(Blocks.STONE_BRICKS)) {
                        final String text = s.states[i].toString();
                        all.add(s.states[i].getBlock().getDescriptionId().replace("block.minecraft.", "") + (text.contains("open=true") ? " open" : "") + (text.contains("lit=true") ? " lit" : "")
                                + (text.contains("powered=true") ? " powered" : ""));
                    }
                }
                WorldPhysics.LOGGER.info("CLIENT {}: {} blocks, {}", when, s.states.length, all);
            });
        }
    }

    /** Water is poured into a tub and taken out again, and a piston moves a block of the world. */
    public static final class Crossing extends ClientPictures {
        private static final BlockPos LEVER = new BlockPos(3, Y + 1, 4);

        @Override
        void play() {
            this.server(level -> {
                box(level, -8, -1, -6, 9, -1, 12, Blocks.SMOOTH_STONE, null);
                final List<BlockPos> tub = new ArrayList<>(), pusher = new ArrayList<>();
                box(level, -4, 0, 4, 0, 1, 8, Blocks.OAK_PLANKS, tub);
                box(level, -3, 1, 4, -1, 1, 4, Blocks.GLASS, tub);
                box(level, -3, 1, 5, -1, 1, 7, Blocks.AIR, null);
                tub.removeIf(p -> level.getBlockState(p).isAir());
                box(level, 1, 0, 4, 3, 0, 6, Blocks.SPRUCE_PLANKS, pusher);
                Working.add(level, pusher, 3, 1, 5, Blocks.STICKY_PISTON.defaultBlockState().setValue(net.minecraft.world.level.block.piston.PistonBaseBlock.FACING, Direction.EAST));
                Working.add(level, pusher, 4, 1, 5, Blocks.GOLD_BLOCK.defaultBlockState());
                Working.add(level, pusher, 3, 1, 4, Blocks.LEVER.defaultBlockState().setValue(net.minecraft.world.level.block.LeverBlock.FACE, net.minecraft.world.level.block.state.properties.AttachFace.FLOOR));
                box(level, 5, 0, 4, 7, 0, 6, Blocks.STONE, null);
                box(level, 5, 1, 5, 6, 1, 5, Blocks.BRICKS, null);
                Structures.start(level, tub.stream().distinct().toList());
                Structures.start(level, pusher);
            });
            this.hold(Items.WATER_BUCKET);
            this.test.waitTicks(30);
            this.click(new Vec3(-1.5, Y + 2.2, 3.4), -1.5, 1, 6.5);
            this.view();
            this.test.waitTicks(40);
            this.picture("w0-water");
            this.log("poured");
            this.look(-1.5, Y + 0.2, 1.8, 0, 10);
            this.test.waitTicks(5);
            this.picture("w1-glass");
            this.view();
            this.test.waitTicks(5);
            this.pull();
            this.picture("w2-sliding");
            this.log("sliding");
            this.test.waitTicks(10);
            this.picture("w3-pushed");
            this.pull();
            this.picture("w4-back");
            this.test.waitTicks(10);
            this.picture("w5-pulled");
            this.log("pulled");
            this.hold(Items.BUCKET);
            this.click(new Vec3(-1.5, Y + 2.2, 3.4), -1.5, 1.8, 6.5);
            this.test.waitTicks(60);
            this.log("scooped");
            this.view();
            this.test.waitTicks(5);
            this.picture("w6-dry");
        }

        private void view() {
            this.look(1.5, Y + 3.2, -1, 0, 35);
        }

        static void toggle(final ServerLevel level, final BlockPos lever) {
            Structures.in(level).stream().filter(s -> s.cell(lever.getX(), lever.getY(), lever.getZ()) >= 0).findFirst().ifPresent(s -> Within.run(s, within -> {
                final BlockState now = level.getBlockState(lever).cycle(net.minecraft.world.level.block.LeverBlock.POWERED);
                level.setBlock(lever, now, Block.UPDATE_ALL);
                level.updateNeighborsAt(lever, now.getBlock());
                level.updateNeighborsAt(lever.below(), now.getBlock());
                return true;
            }));
        }

        /** Whether the client had something that slides in any of its ticks. It only lasts two of them, too short to look now and then. */
        static volatile boolean slid;
        private static boolean watching;

        static void watch() {
            if (!watching) {
                watching = true;
                net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents.END_CLIENT_TICK.register(mc -> slid |= mc.level != null && Structures.in(mc.level).stream().anyMatch(s -> !s.slides.isEmpty()));
            }
            slid = false;
        }

        /** Switches the lever and waits until the client shows how the blocks slide. */
        private void pull() {
            watch();
            this.server(level -> toggle(level, LEVER));
            for (int i = 0; i < 40; i++) {
                if (slid) {
                    WorldPhysics.LOGGER.info("CLIENT slides after {} ticks", i);
                    return;
                }
                this.test.waitTick();
            }
            this.log("nothing slides");
            this.server(level -> WorldPhysics.LOGGER.info("SERVER nothing slides: {}, at {}", seen(level), Structures.in(level).stream().map(s -> s.position() + (s.body.asleep() ? " asleep" : " awake")).toList()));
            throw new AssertionError("nothing slides");
        }

        private void log(final String when) {
            this.test.runOnClient(mc -> WorldPhysics.LOGGER.info("CLIENT {}: {} blocks of water, holding {}, bricks at {}, {} slides, {}", when,
                    Structures.in(mc.level).stream().flatMap(s -> java.util.Arrays.stream(s.states)).filter(Flowing::wet).count(), mc.player.getMainHandItem(),
                    BlockPos.betweenClosedStream(4, Y + 1, 5, 9, Y + 1, 5).filter(p -> mc.level.getBlockState(p).is(Blocks.BRICKS)).map(p -> p.getX()).toList(),
                    Structures.in(mc.level).stream().mapToInt(s -> s.slides.size()).sum(), seen(mc.level)));
        }
    }
    /** Trunks fall into a shallow lake of lava. */
    public static final class Lava extends ClientPictures {
        @Override
        void play() {
            this.server(level -> {
                box(level, -4, -2, 2, 5, -2, 9, Blocks.STONE, null);
                box(level, -4, -1, 2, 5, -1, 9, Blocks.STONE, null);
                box(level, -3, -1, 3, 4, -1, 8, Blocks.LAVA, null);
            });
            this.look(0.5, Y + 4, -1.5, 0, 38);
            this.test.waitTicks(20);
            this.server(level -> {
                for (int i = 0; i < 2; i++) {
                    final List<BlockPos> trunk = new ArrayList<>();
                    for (int x = -2; x <= 2; x++) {
                        Working.add(level, trunk, x + i, 2 + i, 4 + 2 * i, (i == 0 ? Blocks.OAK_LOG : Blocks.BIRCH_LOG).defaultBlockState().setValue(RotatedPillarBlock.AXIS, Direction.Axis.X));
                    }
                    Structures.start(level, trunk);
                }
            });
            int waited = 0;
            for (final int t : new int[]{20, 50, 120, 250}) {
                this.test.waitTicks(t - waited);
                waited = t;
                this.picture("g" + t);
                this.test.runOnClient(mc -> WorldPhysics.LOGGER.info("CLIENT after {} ticks: {} {}", t, seen(mc.level), Structures.in(mc.level).stream().map(s -> s.getY() - Y).toList()));
            }
        }
    }

    /** A piston, a lamp of the world next to a structure, water poured beside it, and in the end it burns down. */
    public static final class Burning extends ClientPictures {
        private static final Vec3 FEET = new Vec3(0.5, Y + 2, 0.6);

        @Override
        void play() {
            this.server(level -> {
                box(level, -8, -1, -6, 8, -1, 12, Blocks.SMOOTH_STONE, null);
                final List<BlockPos> all = new ArrayList<>();
                box(level, -2, 0, 4, 3, 0, 6, Blocks.OAK_PLANKS, all);
                box(level, -2, 1, 6, 3, 3, 6, Blocks.SPRUCE_PLANKS, all);
                box(level, 3, 1, 4, 3, 3, 5, Blocks.SPRUCE_PLANKS, all);
                box(level, -2, 4, 4, 3, 4, 6, Blocks.WOOL.red(), all);
                Working.add(level, all, 1, 1, 5, Blocks.STICKY_PISTON.defaultBlockState().setValue(net.minecraft.world.level.block.piston.PistonBaseBlock.FACING, Direction.WEST));
                Working.add(level, all, 0, 1, 5, Blocks.GOLD_BLOCK.defaultBlockState());
                Working.add(level, all, 1, 1, 4, Blocks.LEVER.defaultBlockState().setValue(net.minecraft.world.level.block.LeverBlock.FACE, net.minecraft.world.level.block.state.properties.AttachFace.FLOOR));
                Structures.start(level, all);
                level.setBlock(new BlockPos(1, Y, 3), Blocks.REDSTONE_LAMP.defaultBlockState(), 3);
            });
            this.look(0.5, Y + 2, -2.5, 0, 14);
            this.test.waitTicks(40);
            this.picture("f0-before");
            this.click(FEET, 1.5, 1.2, 4.5);
            this.log("lever");
            this.look(0.5, Y + 2, -2.5, 0, 14);
            this.test.waitTicks(10);
            this.picture("f1-piston");
            this.hold(Items.WATER_BUCKET);
            this.click(FEET, -0.5, 0.7, 4);
            this.log("water");
            this.look(0.5, Y + 2, -2.5, 0, 14);
            this.test.waitTicks(15);
            this.picture("f2-water");
            this.hold(Items.FLINT_AND_STEEL);
            this.click(FEET, 2.4, 1, 4.2);
            this.click(FEET, -0.5, 1, 4.5);
            this.log("fire");
            this.look(0.5, Y + 2, -4.5, 0, 6);
            this.test.waitTicks(60);
            this.picture("f3-fire");
            this.test.waitTicks(200);
            this.picture("f4-burning");
            this.log("burning");
            this.test.waitTicks(250);
            this.picture("f5-later");
            this.log("later");
            this.server(level -> WorldPhysics.LOGGER.info("SERVER {} structures, {} ms per tick", Structures.in(level).size(), Structures.lastMillis));
        }

        private void log(final String when) {
            this.test.runOnClient(mc -> WorldPhysics.LOGGER.info("CLIENT {}: lamp of the world {}, water {}, {}", when, mc.level.getBlockState(new BlockPos(1, Y, 3)).toString().contains("lit=true"),
                    BlockPos.betweenClosedStream(-3, Y, 1, 4, Y, 3).filter(p -> !mc.level.getFluidState(p).isEmpty()).count(), seen(mc.level)));
        }
    }

    /** A tower topples over, a house falls from the sky, arrows hit a wall and a chest is opened. */
    public static final class Collapse extends ClientPictures {
        private final List<BlockPos> tower = new ArrayList<>(), house = new ArrayList<>(), shelf = new ArrayList<>();
        private double slowest;

        @Override
        void play() {
            this.server(level -> {
                box(level, -14, 0, 16, -10, 13, 20, Blocks.STONE_BRICKS, this.tower);
                for (int y = 2; y <= 11; y += 3) {
                    box(level, -13, y, 16, -11, y + 1, 16, Blocks.GLASS, this.tower);
                    box(level, -13, y - 1, 17, -11, y + 1, 19, Blocks.AIR, null);
                }
                box(level, 4, 9, 16, 10, 13, 22, Blocks.OAK_PLANKS, this.house);
                box(level, 5, 10, 17, 9, 12, 21, Blocks.AIR, null);
                box(level, 6, 10, 16, 8, 11, 16, Blocks.GLASS, this.house);
                box(level, 4, 10, 18, 4, 11, 20, Blocks.GLASS_PANE, this.house);
                box(level, 4, 14, 16, 10, 14, 22, Blocks.SPRUCE_SLAB, this.house);
                box(level, 4, 9, 16, 4, 13, 16, Blocks.OAK_LOG, this.house);
                box(level, 10, 9, 16, 10, 13, 16, Blocks.OAK_LOG, this.house);
                box(level, -2, 1, 6, 2, 2, 6, Blocks.OAK_PLANKS, this.shelf);
                box(level, 0, 3, 6, 0, 3, 6, Blocks.CHEST, this.shelf);
                ((ChestBlockEntity) level.getBlockEntity(new BlockPos(0, Y + 3, 6))).setItem(4, new ItemStack(Items.DIAMOND, 7));
            });
            this.look(0, Y + 6, -2, 0, 8);
            this.test.waitTicks(40);
            this.picture("c0-before");
            this.server(level -> {
                this.tower.removeIf(p -> level.getBlockState(p).isAir());
                this.house.removeIf(p -> level.getBlockState(p).isAir());
                final var body = Structures.start(level, this.tower).body;
                body.spin.set(0, 0, -0.6);
                body.velocity.set(4.2, 0, 0);
                Structures.start(level, this.house).body.spin.set(0.2, 0, 0.25);
                Structures.start(level, this.shelf);
            });
            for (int t = 1; t <= 180; t++) {
                this.test.waitTick();
                this.slowest = Math.max(this.slowest, Structures.lastMillis);
                if (t % 8 == 0 && t <= 80 || t == 140) {
                    this.picture("c1-" + t);
                }
            }
            this.server(level -> {
                WorldPhysics.LOGGER.info("SERVER collapse: {} parts, {} at rest, slowest tick {} ms, sizes {}", Structures.in(level).size(), Structures.in(level).stream().filter(s -> s.body.asleep()).count(), this.slowest,
                        Structures.in(level).stream().map(s -> s.states.length).sorted(Comparator.reverseOrder()).toList());
                for (int i = 0; i < 4; i++) {
                    final Arrow arrow = new Arrow(level, -1.5 + i, Y + 1.4 + 0.2 * i, 1, new ItemStack(Items.ARROW), null);
                    arrow.setDeltaMovement(0, 0, 1.6);
                    level.addFreshEntity(arrow);
                }
                this.player(level).setGameMode(GameType.SURVIVAL);
            });
            this.look(0.5, Y, 2.8, 0, -24);
            this.test.waitTicks(30);
            this.picture("c2-arrows");
            this.input.pressKey(options -> options.keyUse);
            this.test.waitTicks(10);
            this.test.runOnClient(mc -> WorldPhysics.LOGGER.info("CLIENT chest: screen {} slot {} aim {}", mc.gui.screen() == null ? null : mc.gui.screen().getClass().getSimpleName(),
                    mc.player.containerMenu.slots.get(4).getItem(), HittingClient.target == null ? null : HittingClient.aim.getBlockPos()));
            this.picture("c3-chest");
            this.test.runOnClient(mc -> mc.player.closeContainer());
            this.test.waitTicks(3);
        }
    }
}