package dev.worldphysics;

import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.data.worldgen.features.TreeFeatures;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Difficulty;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;

import java.io.File;

/** Test only: builds a scene in a new world, chops a tree through the real client and saves pictures. */
@EventBusSubscriber(modid = WorldPhysics.MOD_ID, value = Dist.CLIENT)
public final class ClientPictures {
    private static final int Y = -60;
    private static final boolean COLLAPSE = "collapse".equals(System.getenv("WP_SCENE"));
    private static final boolean TERRAIN = "terrain".equals(System.getenv("WP_SCENE"));
    private static boolean started;
    private static String scene;
    private static int ticks;

    @SubscribeEvent
    public static void tick(final ClientTickEvent.Post event) {
        final Minecraft mc = Minecraft.getInstance();
        if (System.getProperty("worldphysics.pictures") == null) {
            return;
        }
        if (scene == null) {
            final String wanted = String.valueOf(System.getenv("WP_SCENE"));
            scene = ClientScenes.prepare(wanted) ? wanted : "";
            mc.options.pauseOnLostFocus = false;
        }
        if (scene.equals("guest") || scene.startsWith("old") || !scene.isEmpty() && mc.player != null) {
            ClientScenes.tick();
            return;
        }
        if (!started && mc.screen instanceof TitleScreen && mc.getOverlay() == null) {
            started = true;
            world = "pictures" + System.currentTimeMillis();
            mc.createWorldOpenFlows().createFreshLevel(world,
                    new LevelSettings("pictures", GameType.CREATIVE, false, Difficulty.PEACEFUL, true, new GameRules(), WorldDataConfiguration.DEFAULT),
                    new WorldOptions(1, TERRAIN, false),
                    r -> r.registryOrThrow(Registries.WORLD_PRESET).getHolderOrThrow(TERRAIN ? WorldPresets.NORMAL : WorldPresets.FLAT).value().createWorldDimensions(), mc.screen);
            return;
        }
        if (again && mc.player == null && mc.screen != null && ++waited % 40 == 0) {
            WorldPhysics.LOGGER.info("CLIENT sees {}", mc.screen.getClass().getName());
            mc.screen.children().stream().filter(c -> c instanceof net.minecraft.client.gui.components.Button).findFirst().ifPresent(c -> ((net.minecraft.client.gui.components.Button) c).onPress());
            if (waited > 400) {
                mc.stop();
            }
        }
        if (mc.player == null || mc.level == null) {
            return;
        }
        if (TERRAIN) {
            if (++ticks == 160) {
                mc.getSingleplayerServer().executeBlocking(() -> TerrainSurvey.run(mc.getSingleplayerServer().overworld()));
                mc.stop();
            }
            return;
        }
        if (COLLAPSE) {
            collapse(mc, ++ticks);
            return;
        }
        ticks++;
        if (!again && ticks > 100 && ticks <= 200) {
            smooth(mc);
        }
        if (!again && ticks == 201) {
            WorldPhysics.LOGGER.info("CLIENT smooth: largest jump between two ticks {} blocks, blocks changed {} times", jump, changes);
        }
        final var server = mc.getSingleplayerServer();
        if (again) {
            if (ticks == 40) {
                log(server.overworld(), "loaded");
            } else if (ticks == 60) {
                picture(mc, "6-loaded");
                mc.stop();
            }
            return;
        }
        if (ticks == 40) {
            server.execute(() -> build(server.overworld()));
        } else if (ticks == 45) {
            look(mc, -1, Y + 3, 7, 0, 5);
        } else if (ticks == 100) {
            picture(mc, "0-before");
            server.execute(() -> cut(server.overworld()));
        } else if (ticks == 122) {
            picture(mc, "1-falling");
        } else if (ticks > 122 && ticks <= 160 && ticks % 4 == 0) {
            picture(mc, "1b-hit" + ticks);
        } else if (ticks == 220) {
            picture(mc, "2-rest");
            server.execute(() -> log(server.overworld(), "rest"));
            server.execute(() -> {
                final ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                player.setGameMode(GameType.SURVIVAL);
                player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, new ItemStack(net.minecraft.world.item.Items.IRON_AXE));
                player.teleportTo(player.serverLevel(), 12.5, Y + 3, 1.2, 0, 30);
            });
        } else if (ticks == 250) {
            WorldPhysics.LOGGER.info("CLIENT stands at y {} onGround {}", mc.player.getY() - Y, mc.player.onGround());
            picture(mc, "3-standing");
            mc.options.keyUp.setDown(true);
        } else if (ticks == 256) {
            mc.options.keyUp.setDown(false);
            WorldPhysics.LOGGER.info("CLIENT walked to z {} y {} onGround {}, server z {}", mc.player.getZ(), mc.player.getY() - Y, mc.player.onGround(), server.getPlayerList().getPlayers().getFirst().getZ());
            mc.player.setXRot(60);
        } else if (ticks == 260) {
            WorldPhysics.LOGGER.info("CLIENT aims at {}", HittingClient.target == null ? null : HittingClient.target.states[HittingClient.target.cell(HittingClient.aim.getBlockPos().getX(), HittingClient.aim.getBlockPos().getY(), HittingClient.aim.getBlockPos().getZ())]);
            mc.options.keyAttack.setDown(true);
        } else if (ticks > 260 && ticks < 330) {
            if (HittingClient.progress > 0.5 && !cracked) {
                cracked = true;
                picture(mc, "4-cracks");
            }
            if (ticks % 3 == 0) {
                WorldPhysics.LOGGER.info("CLIENT mining {}: key {} progress {} target {} aim {}", ticks, mc.options.keyAttack.isDown(), HittingClient.progress, HittingClient.target,
                        HittingClient.target == null ? null : HittingClient.target.states[HittingClient.target.cell(HittingClient.aim.getBlockPos().getX(), HittingClient.aim.getBlockPos().getY(), HittingClient.aim.getBlockPos().getZ())]);
            }
        } else if (ticks == 330) {
            mc.options.keyAttack.setDown(false);
            picture(mc, "5-mined");
            WorldPhysics.LOGGER.info("CLIENT now at y {} onGround {} health {} items {}", mc.player.getY() - Y, mc.player.onGround(), mc.player.getHealth(), mc.player.getInventory().items.stream().filter(i -> !i.isEmpty()).toList());
            look(mc, 7, Y + 5, -13, 0, 15);
        } else if (ticks == 334) {
            server.execute(() -> server.overworld().explode(null, 5, Y + 1, 0.5, 4, net.minecraft.world.level.Level.ExplosionInteraction.TNT));
        } else if (ticks == 337 || ticks == 344) {
            picture(mc, "5-tnt" + ticks);
        } else if (ticks == 345) {
            server.executeBlocking(() -> log(server.overworld(), "saved"));
            again = true;
            ticks = 0;
            mc.level.disconnect();
            mc.disconnect(new TitleScreen());
            mc.createWorldOpenFlows().openWorld(world, () -> { });
        }
    }

    private static void box(final ServerLevel level, final int x1, final int y1, final int z1, final int x2, final int y2, final int z2, final net.minecraft.world.level.block.Block block, final java.util.List<BlockPos> all) {
        for (final BlockPos p : BlockPos.betweenClosed(x1, Y + y1, z1, x2, Y + y2, z2)) {
            level.setBlock(p.immutable(), block.defaultBlockState(), 2 | 16);
            if (all != null && !all.contains(p)) {
                all.add(p.immutable());
            }
        }
    }

    private static final java.util.List<BlockPos> TOWER = new java.util.ArrayList<>(), HOUSE = new java.util.ArrayList<>(), SHELF = new java.util.ArrayList<>();
    private static volatile long slowest;

    /** A tower topples over, a house falls from the sky, arrows hit a wall and a chest is opened. */
    private static void collapse(final Minecraft mc, final int t) {
        final var server = mc.getSingleplayerServer();
        final ServerLevel level = server.overworld();
        if (t == 40) {
            server.execute(() -> {
                level.setDayTime(5000);
                box(level, -14, 0, 16, -10, 13, 20, Blocks.STONE_BRICKS, TOWER);
                for (int y = 2; y <= 11; y += 3) {
                    box(level, -13, y, 16, -11, y + 1, 16, Blocks.GLASS, TOWER);
                    box(level, -13, y - 1, 17, -11, y + 1, 19, Blocks.AIR, null);
                }
                box(level, 4, 9, 16, 10, 13, 22, Blocks.OAK_PLANKS, HOUSE);
                box(level, 5, 10, 17, 9, 12, 21, Blocks.AIR, null);
                box(level, 6, 10, 16, 8, 11, 16, Blocks.GLASS, HOUSE);
                box(level, 4, 10, 18, 4, 11, 20, Blocks.GLASS_PANE, HOUSE);
                box(level, 4, 14, 16, 10, 14, 22, Blocks.SPRUCE_SLAB, HOUSE);
                box(level, 4, 9, 16, 4, 13, 16, Blocks.OAK_LOG, HOUSE);
                box(level, 10, 9, 16, 10, 13, 16, Blocks.OAK_LOG, HOUSE);
                box(level, -2, 1, 6, 2, 2, 6, Blocks.OAK_PLANKS, SHELF);
                box(level, 0, 3, 6, 0, 3, 6, Blocks.CHEST, SHELF);
                ((net.minecraft.world.level.block.entity.ChestBlockEntity) level.getBlockEntity(new BlockPos(0, Y + 3, 6))).setItem(4, new ItemStack(net.minecraft.world.item.Items.DIAMOND, 7));
            });
            look(mc, 0, Y + 6, -2, 0, 8);
        } else if (t == 100) {
            picture(mc, "c0-before");
            server.execute(() -> {
                TOWER.removeIf(p -> level.getBlockState(p).isAir());
                HOUSE.removeIf(p -> level.getBlockState(p).isAir());
                final var tower = Structures.start(level, TOWER).body;
                tower.spin.set(0, 0, -0.6);
                tower.velocity.set(4.2, 0, 0);
                Structures.start(level, HOUSE).body.spin.set(0.2, 0, 0.25);
                Structures.start(level, SHELF);
            });
        } else if (t > 104 && t <= 260 && t % 6 == 0) {
            picture(mc, "c1-" + t);
        }
        if (t > 100 && t < 300) {
            server.execute(() -> slowest = Math.max(slowest, (long) (1000 * Structures.lastMillis)));
        }
        if (t == 300) {
            server.executeBlocking(() -> {
                WorldPhysics.LOGGER.info("SERVER collapse: {} parts, {} at rest, slowest tick {} us, sizes {}", Structures.in(level).size(), Structures.in(level).stream().filter(s -> s.body.asleep()).count(), slowest,
                        Structures.in(level).stream().map(s -> s.states.length).sorted(java.util.Comparator.reverseOrder()).toList());
                for (int i = 0; i < 4; i++) {
                    final var arrow = new net.minecraft.world.entity.projectile.Arrow(level, -1.5 + i, Y + 1.4 + 0.2 * i, 1, new ItemStack(net.minecraft.world.item.Items.ARROW), null);
                    arrow.setDeltaMovement(0, 0, 1.6);
                    level.addFreshEntity(arrow);
                }
                final ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                player.setGameMode(GameType.SURVIVAL);
                player.teleportTo(level, 0.5, Y, 2.8, 0, -15);
            });
        } else if (t == 330) {
            picture(mc, "c2-arrows");
        } else if (t == 332) {
            mc.options.keyUse.setDown(true);
            net.minecraft.client.KeyMapping.click(mc.options.keyUse.getKey());
        } else if (t == 334) {
            mc.options.keyUse.setDown(false);
        } else if (t == 345) {
            WorldPhysics.LOGGER.info("CLIENT chest: screen {} slot {} aim {}", mc.screen == null ? null : mc.screen.getClass().getSimpleName(), mc.player.containerMenu.slots.get(4).getItem(),
                    HittingClient.target == null ? null : HittingClient.aim.getBlockPos());
            picture(mc, "c3-chest");
            mc.player.closeContainer();
        } else if (t == 350) {
            mc.stop();
        }
    }

    /** Trees of the game: x, z, seed, kind, whether it is felled. */
    private static final int[][] GROWN = {{-14, 14, 3, 0, 1}, {-4, 16, 2, 1, 1}, {6, 16, 5, 2, 1}, {12, 18, 7, 2, 0}};
    private static final java.util.Map<Integer, net.minecraft.world.phys.Vec3> LAST = new java.util.HashMap<>();
    private static final java.util.Map<Integer, Integer> SIZES = new java.util.HashMap<>();
    private static double jump;
    private static int changes;

    /** Every tick has to be drawn from where the last one ended, also when leaves broke in between. */
    private static void smooth(final Minecraft mc) {
        for (final FallingStructure s : Structures.in(mc.level)) {
            final var local = new org.joml.Vector3d(0, Y + 3, 0).sub(s.center);
            final var old = new org.joml.Quaterniond(s.before).transform(new org.joml.Vector3d(local)).add(s.xOld, s.yOld, s.zOld);
            final var now = new org.joml.Quaterniond(s.now).transform(local).add(s.getX(), s.getY(), s.getZ());
            final var last = LAST.put(s.getId(), new net.minecraft.world.phys.Vec3(now.x, now.y, now.z));
            final Integer size = SIZES.put(s.getId(), s.states.length);
            if (last != null) {
                jump = Math.max(jump, last.distanceTo(new net.minecraft.world.phys.Vec3(old.x, old.y, old.z)));
                changes += size == s.states.length ? 0 : 1;
            }
        }
    }

    private static int waited;
    private static boolean again, cracked;
    private static String world;
    /** x of the four trees: with Sable at 0 and with our engine at 16, the second row falls onto a wall. */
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
        level.setDayTime(5000);
        level.getServer().getPlayerList().getPlayers().getFirst().getInventory().clearContent();
        tree(level, 0, 0);
        for (final int[] at : GROWN) {
            FallTests.plant(level, at[3] == 0 ? TreeFeatures.FANCY_OAK : at[3] == 1 ? TreeFeatures.BIRCH : TreeFeatures.OAK, at[2], new BlockPos(at[0], Y, at[1]), 0);
        }
        for (int y = 0; y < 2; y++) {
            level.setBlock(new BlockPos(12, Y + y, 2), Blocks.STONE_BRICKS.defaultBlockState(), 3);
        }
        final net.minecraft.world.level.block.Block[] floor = {Blocks.OAK_PLANKS, Blocks.GRASS_BLOCK, Blocks.OAK_LOG, Blocks.SPRUCE_PLANKS, Blocks.COBBLESTONE};
        for (int x = 10; x <= 14; x++) {
            for (int z = 0; z <= 4; z++) {
                level.setBlock(new BlockPos(x, Y + 2, z), floor[x - 10].defaultBlockState(), 3);
            }
        }
        level.setBlock(new BlockPos(14, Y + 3, 4), Blocks.CHEST.defaultBlockState(), 3);
        level.setBlock(new BlockPos(10, Y + 3, 4), Blocks.TORCH.defaultBlockState(), 3);
        final BlockPos slanted = new BlockPos(10, Y + 3, 3);
        level.setBlock(slanted, SlantedBlocks.BLOCK.get().defaultBlockState().setValue(NotchedLogBlock.CUTS, 2), 3);
        ((SlantedBlockEntity) level.getBlockEntity(slanted)).set(Blocks.GRASS_BLOCK.defaultBlockState(), 0);
    }

    private static void cut(final ServerLevel level) {
        final BlockPos cut = new BlockPos(0, Y + 1, 0);
        Chopping.manager.pushNext(level, cut, new org.joml.Vector3d(1, 0, 0));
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
            WorldPhysics.LOGGER.info("SERVER {}: {} blocks at {} turned {} rests {} | {} ms", when, s.states.length, s.position(), s.body.rotation, s.body.asleep(), Structures.lastMillis);
        }
    }
    private static void hit(final Minecraft mc, final BlockPos pos, final Direction side) {
        mc.gameMode.startDestroyBlock(pos, side);
        mc.gameMode.stopDestroyBlock();
    }

    private static void look(final Minecraft mc, final double x, final double y, final double z, final float yaw, final float pitch) {
        mc.getSingleplayerServer().execute(() -> {
            final ServerPlayer player = mc.getSingleplayerServer().getPlayerList().getPlayers().getFirst();
            player.getAbilities().flying = true;
            player.onUpdateAbilities();
            player.teleportTo(player.serverLevel(), x, y, z, yaw, pitch);
        });
    }

    private static void picture(final Minecraft mc, final String name) {
        try (var image = Screenshot.takeScreenshot(mc.getMainRenderTarget())) {
            image.writeToFile(new File(mc.gameDirectory, name + ".png"));
        } catch (final java.io.IOException e) {
            WorldPhysics.LOGGER.error("PICTURES failed", e);
        }
    }

    private ClientPictures() {
    }
}