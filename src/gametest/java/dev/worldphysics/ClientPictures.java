package dev.worldphysics;

import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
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
    private static final boolean TERRAIN = "terrain".equals(System.getenv("WP_SCENE"));
    private static boolean started;
    private static int ticks;

    @SubscribeEvent
    public static void tick(final ClientTickEvent.Post event) {
        final Minecraft mc = Minecraft.getInstance();
        if (System.getProperty("worldphysics.pictures") == null) {
            return;
        }
        if (!started && mc.screen instanceof TitleScreen && mc.getOverlay() == null) {
            started = true;
            mc.createWorldOpenFlows().createFreshLevel("pictures" + System.currentTimeMillis(),
                    new LevelSettings("pictures", GameType.CREATIVE, false, Difficulty.PEACEFUL, true, new GameRules(), WorldDataConfiguration.DEFAULT),
                    new WorldOptions(1, TERRAIN, false),
                    r -> r.registryOrThrow(Registries.WORLD_PRESET).getHolderOrThrow(TERRAIN ? WorldPresets.NORMAL : WorldPresets.FLAT).value().createWorldDimensions(), mc.screen);
            return;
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
        final BlockPos cut = new BlockPos(0, Y + 1, 40);
        switch (++ticks) {
            case 40 -> mc.getSingleplayerServer().execute(() -> build(mc.getSingleplayerServer().overworld()));
            case 45 -> look(mc, 2.5, Y + 1, -3, 0, 35);
            case 70 -> picture(mc, "1-before");
            case 72, 77, 82 -> use(mc, new BlockPos(1, Y, 0), Direction.NORTH);
            case 87 -> use(mc, new BlockPos(3, Y - 1, 0), Direction.UP);
            case 88 -> use(mc, new BlockPos(5, Y, 1), Direction.NORTH);
            case 100 -> {
                picture(mc, "2-put-back");
                WorldPhysics.LOGGER.info("PICTURES refilled {} hand {}", mc.level.getBlockState(new BlockPos(1, Y, 0)), mc.player.getMainHandItem());
                mc.setScreen(new net.minecraft.client.gui.screens.options.OptionsScreen(new net.minecraft.client.gui.screens.PauseScreen(true), mc.options));
            }
            case 106 -> {
                picture(mc, "3-options");
                mc.setScreen(SettingsButton.open(mc.screen));
            }
            case 112 -> {
                picture(mc, "4-settings");
                WorldPhysics.LOGGER.info("PICTURES screen {}", mc.screen);
            }
            case 113 -> mc.stop();            default -> {
            }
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

    private static void build(final ServerLevel level) {
        level.setDayTime(5000);
        final ServerPlayer player = level.getServer().getPlayerList().getPlayers().getFirst();
        player.getInventory().clearContent();
        player.getInventory().setItem(0, SlantedBlocks.piece(net.minecraft.world.item.Items.DIRT).copyWithCount(16));
        level.setBlock(new BlockPos(1, Y, 0), SlantedBlocks.BLOCK.get().defaultBlockState().setValue(NotchedLogBlock.CUTS, 3), 3);
        ((SlantedBlockEntity) level.getBlockEntity(new BlockPos(1, Y, 0))).set(Blocks.GRASS_BLOCK.defaultBlockState(), 3);
        level.setBlock(new BlockPos(5, Y, 1), Blocks.STONE.defaultBlockState(), 3);
    }

    private static void use(final Minecraft mc, final BlockPos pos, final Direction face) {
        mc.gameMode.useItemOn(mc.player, net.minecraft.world.InteractionHand.MAIN_HAND, new net.minecraft.world.phys.BlockHitResult(
                net.minecraft.world.phys.Vec3.atCenterOf(pos).relative(face, 0.5), face, pos, false));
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