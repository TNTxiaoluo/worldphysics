package dev.worldphysics;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.data.worldgen.features.TreeFeatures;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.levelgen.feature.ConfiguredFeature;
import net.neoforged.neoforge.common.CommonHooks;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.joml.Vector3d;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/** Fells real trees and writes down how they come down. */
@GameTestHolder(WorldPhysics.MOD_ID)
@PrefixGameTestTemplate(false)
public final class FallTests {
    private static final int Y = -60;

    /** One moving structure: number of leaves and of other blocks, the way its trunk points, where its middle is. */
    record Fallen(int leaves, int others, Vector3d up, Vector3d at) {
    }

    /** Builds a tree on flat ground, or on a hillside that goes down towards the east. @return the block to cut */
    static BlockPos plant(final ServerLevel level, final ResourceKey<ConfiguredFeature<?, ?>> kind, final int seed, final BlockPos foot, final int slope) {
        for (int x = (foot.getX() >> 4) - 2; x <= (foot.getX() >> 4) + 3; x++) {
            for (int z = (foot.getZ() >> 4) - 1; z <= (foot.getZ() >> 4) + 1; z++) {
                level.setChunkForced(x, z, true);
                level.getChunk(x, z);
            }
        }
        for (int dx = -8; slope > 0 && dx <= 6 * slope; dx++) {
            for (int dz = -14; dz <= 14; dz++) {
                for (int y = Y; y < foot.getY() - Math.max(0, dx + slope - 1) / slope; y++) {
                    level.setBlock(new BlockPos(foot.getX() + dx, y, foot.getZ() + dz), Blocks.GRASS_BLOCK.defaultBlockState(), 2 | 16);
                }
            }
        }
        if (kind == null) {
            // A short trunk with a crown like a plate, one or two blocks above the ground.
            for (int y = 0; y < 5 + seed; y++) {
                level.setBlock(foot.above(y), Blocks.OAK_LOG.defaultBlockState(), 2 | 16);
            }
            for (final BlockPos p : BlockPos.betweenClosed(foot.offset(-2, 3 + seed, -2), foot.offset(2, 4 + seed, 2))) {
                final int side = Math.abs(p.getX() - foot.getX()) + Math.abs(p.getZ() - foot.getZ());
                if (side > 0) {
                    level.setBlock(p.immutable(), Blocks.OAK_LEAVES.defaultBlockState().setValue(LeavesBlock.DISTANCE, side), 2 | 16);
                }
            }
            return foot.above();
        }
        level.registryAccess().registryOrThrow(Registries.CONFIGURED_FEATURE).getHolderOrThrow(kind).value()
                .place(level, level.getChunkSource().getGenerator(), RandomSource.create(seed), foot);
        return foot.above();
    }

    /** Two hits with an axe from the east. */
    static void chop(final ServerLevel level, final BlockPos cut) {
        final FakePlayer player = new FakePlayer(level, new com.mojang.authlib.GameProfile(UUID.randomUUID(), "chopper"));
        player.gameMode.changeGameModeForPlayer(GameType.SURVIVAL);
        player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, new ItemStack(Items.IRON_AXE));
        for (int i = 0; i < 2; i++) {
            CommonHooks.onLeftClickBlock(player, cut, Direction.EAST, ServerboundPlayerActionPacket.Action.START_DESTROY_BLOCK);
            player.gameMode.destroyBlock(cut);
        }
    }

    record Scene(String name, ResourceKey<ConfiguredFeature<?, ?>> kind, int seed, int slope, boolean neighbour) {
    }

    static final List<Scene> SCENES = List.of(
            new Scene("disc", null, 0, 0, false), new Scene("disc2", null, 1, 0, false), new Scene("oak", TreeFeatures.OAK, 1, 0, false), new Scene("oak2", TreeFeatures.OAK, 5, 0, false), new Scene("fancy", TreeFeatures.FANCY_OAK, 3, 0, false), new Scene("fancy2", TreeFeatures.FANCY_OAK, 8, 0, false),
            new Scene("birch", TreeFeatures.BIRCH, 2, 0, false), new Scene("spruce", TreeFeatures.SPRUCE, 2, 0, false), new Scene("oakHill", TreeFeatures.OAK, 1, 2, false),
            new Scene("fancyHill", TreeFeatures.FANCY_OAK, 3, 1, false), new Scene("oakNeighbour", TreeFeatures.OAK, 1, 0, true), new Scene("fancyNeighbour", TreeFeatures.FANCY_OAK, 3, 0, true));

    static BlockPos foot(final int i) {
        final Scene s = SCENES.get(i);
        return new BlockPos(3000, Y + (s.slope == 0 ? 0 : s.slope == 1 ? 14 : 6), i * 64);
    }

    @GameTest(template = "empty", timeoutTicks = 400, batch = "falls", skyAccess = true)
    public static void falls(final GameTestHelper h) {
        final ServerLevel level = h.getLevel();
        final List<BlockPos> cuts = new ArrayList<>();
        final List<StringBuilder> lines = new ArrayList<>();
        for (int i = 0; i < SCENES.size(); i++) {
            final Scene s = SCENES.get(i);
            if (s.neighbour) {
                plant(level, TreeFeatures.OAK, 7, foot(i).offset(6, 0, 1), 0);
            }
            cuts.add(plant(level, s.kind, s.seed, foot(i), s.slope));
            lines.add(new StringBuilder());
        }
        h.runAtTickTime(10, () -> cuts.forEach(cut -> chop(level, cut)));
        for (int t = 12; t <= 252; t += t < 92 ? 5 : 20) {
            final int time = t;
            h.runAtTickTime(t, () -> {
                for (int i = 0; i < cuts.size(); i++) {
                    final BlockPos foot = foot(i);
                    lines.get(i).append("\n   ").append(String.format(Locale.ROOT, "%4.1fs", (time - 10) / 20.0));
                    for (final Fallen f : near(level, foot)) {
                        lines.get(i).append(String.format(Locale.ROOT, " | leaves %3d wood %2d tilt %3.0f up %5.2f,%5.2f,%5.2f at %5.2f,%5.2f,%5.2f", f.leaves, f.others,
                                Math.toDegrees(Math.acos(Math.clamp(f.up.y, -1, 1))), f.up.x, f.up.y, f.up.z, f.at.x - foot.getX(), f.at.y - foot.getY(), f.at.z - foot.getZ())).append(String.format(Locale.ROOT, " deep %.2f", deep));
                    }
                }
            });
        }
        h.runAtTickTime(256, () -> {
            for (int i = 0; i < cuts.size(); i++) {
                WorldPhysics.LOGGER.info("FALL {}{}\nEND", SCENES.get(i).name, lines.get(i));
            }
            // Leaves left with Sable 2.0.7: oak2 54, fancy 67, fancy2 139, birch 25, spruce 28.
            for (final Object[] want : new Object[][]{{"oak2", 48, 54}, {"fancy", 60, 70}, {"fancy2", 125, 140}, {"birch", 15, 40}, {"spruce", 24, 33}}) {
                final int i = java.util.stream.IntStream.range(0, SCENES.size()).filter(k -> SCENES.get(k).name.equals(want[0])).findFirst().orElseThrow();
                final Fallen f = near(level, foot(i)).getFirst();
                h.assertTrue(f.leaves >= (int) want[1] && f.leaves <= (int) want[2], want[0] + " has " + f.leaves + " leaves left");
                h.assertTrue(f.up.y < 0.5 && deep < 0.05, want[0] + " points " + f.up + ", " + deep + " deep in the ground");
            }
            h.succeed();
        });
    }

    private static double deep;

    static List<Fallen> near(final ServerLevel level, final BlockPos foot) {
        final List<Fallen> result = new ArrayList<>();
        for (final FallingStructure s : Structures.in(level)) {
            if (Math.abs(s.getZ() - foot.getZ()) > 30 || Math.abs(s.getX() - foot.getX()) > 60) {
                continue;
            }
            final int leaves = (int) java.util.Arrays.stream(s.states).filter(b -> b.getBlock() instanceof LeavesBlock).count();
            deep = 0;
            for (int i = 0; i < s.states.length; i++) {
                for (int k = 0; k < 8; k++) {
                    deep = Math.max(deep, Y - s.toWorld(new net.minecraft.world.phys.Vec3(s.cells[3 * i] + (k & 1), s.cells[3 * i + 1] + (k >> 1 & 1), s.cells[3 * i + 2] + (k >> 2 & 1))).y);
                }
            }
            result.add(new Fallen(leaves, s.states.length - leaves, s.body.rotation.transform(new Vector3d(0, 1, 0)), new Vector3d(s.body.position)));
        }
        result.sort((x, y) -> y.leaves + y.others - x.leaves - x.others);
        return result.subList(0, Math.min(3, result.size()));
    }
}