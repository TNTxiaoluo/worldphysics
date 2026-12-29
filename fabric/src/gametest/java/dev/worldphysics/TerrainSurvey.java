package dev.worldphysics;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;

import java.util.Map;
import java.util.TreeMap;

/** Test only: digs at random places of a natural world and counts what would come down, without changing anything. */
final class TerrainSurvey {
    static void run(final ServerLevel level) {
        //#if >=1.21.9
        final BlockPos spawn = level.getRespawnData().pos();
        //#else
        //$$ final BlockPos spawn = level.getSharedSpawnPos();
        //#endif
        final RandomSource random = RandomSource.create(5);
        for (final boolean cave : new boolean[]{false, true}) {
            int digs = 0;
            int falls = 0;
            int large = 0;
            long slowest = 0;
            int slow = 0;
            long sum = 0;
            final Map<String, Integer> what = new TreeMap<>();
            final StringBuilder examples = new StringBuilder();
            for (int attempt = 0; attempt < 60_000 && digs < 1500; attempt++) {
                final int x = spawn.getX() + random.nextInt(140) - 70;
                final int z = spawn.getZ() + random.nextInt(140) - 70;
                if (level.getChunkSource().getChunkNow(x >> 4, z >> 4) == null) {
                    continue;
                }
                final int top = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
                final BlockPos pos = new BlockPos(x, cave ? random.nextInt(Math.max(1, top + 50)) - 55 : top - 1 - random.nextInt(3), z);
                final BlockState old = level.getBlockState(pos);
                boolean open = false;
                for (final Direction d : Direction.values()) {
                    open |= level.getBlockState(pos.relative(d)).isAir();
                }
                if (!open || old.isAir() || old.getCollisionShape(level, pos).isEmpty() || old.getDestroySpeed(level, pos) < 0) {
                    continue;
                }
                digs++;
                level.setBlock(pos, Blocks.AIR.defaultBlockState(), 2 | 16);
                final int[] blocks = {0};
                final long from = System.nanoTime();
                new Stress(level, (list, start, cause, lean) -> {
                    blocks[0] += list.size();
                    what.merge(BuiltInRegistries.BLOCK.getKey(level.getBlockState(start).getBlock()).getPath(), 1, Integer::sum);
                }).check(pos);
                final long time = System.nanoTime() - from;
                level.setBlock(pos, old, 2 | 16);
                sum += time;
                if (digs > 200) {
                    slowest = Math.max(slowest, time);
                    slow += time > 50_000_000 ? 1 : 0;
                }
                falls += blocks[0] > 0 ? 1 : 0;
                large += blocks[0] > 30 ? 1 : 0;
                if (blocks[0] > 30 && examples.length() < 300) {
                    examples.append(pos.toShortString()).append(": ").append(blocks[0]).append("; ");
                }
            }
            WorldPhysics.LOGGER.info("PICTURES terrain {}: {} digs, {} with a fall, {} above 30 blocks, average {} ms, slowest {} ms, {} slower than 50 ms, {} | {}",
                    cave ? "caves" : "surface", digs, falls, large, sum / 1.0E6 / Math.max(1, digs), slowest / 1.0E6, slow, what, examples);
        }
    }
}