package dev.worldphysics;

import dev.worldphysics.engine.Fracture;
import dev.worldphysics.engine.Solid;
import dev.worldphysics.engine.Space;
import dev.worldphysics.engine.Stuff;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.fabricmc.fabric.api.networking.v1.PlayerLookup;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.server.level.ServerPlayer;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** All moving structures of every world, on both sides, and on the server the physics that move them. */
final class Structures {
    static final double GRAVITY = 11;
    private static final double FRICTION = 0.6;
    /** Steps of the physics per game tick. */
    private static final int PARTS = 8;
    private static final Map<Level, Structures> ALL = new ConcurrentHashMap<>();
    private static final double TICK = 0.05;
    /** Cracks through one structure at a time, and ticks between two looks at those that only lie there. */
    private static final int CRACKS = 8, PATIENCE = 10;
    static double lastMillis;

    private final List<FallingStructure> list = new ArrayList<>();
    private final Space space;

    private Structures(final Level level) {
        final BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        this.space = new Space(new Solid() {
            @Override
            public boolean at(final int x, final int y, final int z) {
                return Materials.isFull(level.getBlockState(at.set(x, y, z)));
            }

            @Override
            public Stuff stuff(final int x, final int y, final int z) {
                return Materials.standing(level.getBlockState(at.set(x, y, z)));
            }

            @Override
            public double[][] parts(final int x, final int y, final int z) {
                return Materials.parts(level.getBlockState(at.set(x, y, z)));
            }
        }, GRAVITY, FRICTION);
        // Wood floats on lava as well, for as long as it lasts.
        this.space.water = (x, y, z) -> {
            final FluidState fluid = level.getFluidState(at.set(x, y, z));
            return fluid.is(FluidTags.WATER) || fluid.is(FluidTags.LAVA);
        };
    }

    /** How many more structures may appear. Those that lie still hardly cost anything. */
    static int room(final Level level) {
        int busy = 0;
        for (final FallingStructure structure : in(level)) {
            busy += structure.body.asleep() ? 1 : 4;
        }
        return Config.MAX_STRUCTURES.get() - (busy + 3) / 4;
    }

    static List<FallingStructure> in(final Level level) {
        final Structures structures = ALL.get(level);
        return structures == null ? List.of() : structures.list;
    }

    static void join(final FallingStructure structure) {
        final List<FallingStructure> list = ALL.computeIfAbsent(structure.level(), Structures::new).list;
        if (!list.contains(structure)) {
            list.add(structure);
        }
    }

    static void leave(final FallingStructure structure) {
        final Structures structures = ALL.get(structure.level());
        if (structures != null && structures.list.remove(structure) && !structure.level().isClientSide()) {
            // Whatever leaned on it has to move on.
            for (final FallingStructure other : structures.list) {
                if (other.distanceTo(structure) < other.reach() + structure.reach()) {
                    other.body.wake();
                }
            }
        }
    }

    /** A block changed: structures next to it may have lost their hold. */
    static void wake(final ServerLevel level, final BlockPos pos) {
        for (final FallingStructure structure : in(level)) {
            final double reach = structure.reach() + 2;
            if (structure.body.asleep() && structure.distanceToSqr(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5) < reach * reach) {
                structure.body.wake();
            }
        }
    }

    static void onUnload(final Level level) {
        ALL.remove(level);
        Linking.forget(level);
    }

    /** The client went somewhere else and only needs the structures of that world. */
    static void forgetClients(final @Nullable Level now) {
        ALL.keySet().removeIf(level -> level.isClientSide() && level != now);
    }

    /** Takes the blocks out of the world and lets them fall together. */
    static FallingStructure start(final ServerLevel level, final List<BlockPos> blocks) {
        final int[] cells = new int[3 * blocks.size()];
        final BlockState[] states = new BlockState[blocks.size()];
        final CompoundTag[] contents = new CompoundTag[states.length];
        for (int i = 0; i < states.length; i++) {
            final BlockPos pos = blocks.get(i);
            cells[3 * i] = pos.getX();
            cells[3 * i + 1] = pos.getY();
            cells[3 * i + 2] = pos.getZ();
            states[i] = level.getBlockState(pos);
            final BlockEntity entity = level.getBlockEntity(pos);
            contents[i] = entity == null ? null : entity.saveWithFullMetadata(level.registryAccess());
        }
        final FallingStructure structure = FallingStructure.create(level, cells, states, contents);
        Within.takeTicks(level, structure);
        structure.torn = true;
        for (final BlockPos pos : blocks) {
            level.removeBlockEntity(pos); // first, so that chests do not spill what goes along
            level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE | Block.UPDATE_MOVE_BY_PISTON
                    //#if >=1.21.5
                    | Block.UPDATE_SKIP_BLOCK_ENTITY_SIDEEFFECTS
                    //#endif
            );
        }
        level.addFreshEntity(structure);
        return structure;
    }

    static void send(final FallingStructure structure, final CustomPacketPayload news) {
        for (final ServerPlayer player : PlayerLookup.tracking(structure)) {
            ServerPlayNetworking.send(player, news);
        }
    }

    static void onLevelTick(final ServerLevel level) {
        final Structures structures = ALL.get(level);
        if (structures == null || structures.list.isEmpty()) {
            return;
        }
        final long start = System.nanoTime();
        structures.space.bodies.clear();
        final List<FallingStructure> active = new ArrayList<>();
        for (final FallingStructure structure : structures.list) {
            // Wait at the edge of the loaded world instead of falling into nothing.
            final AABB box = structure.getBoundingBox().inflate(4);
            if (level.hasChunksAt((int) Math.floor(box.minX), (int) Math.floor(box.minZ), (int) Math.floor(box.maxX), (int) Math.floor(box.maxZ))) {
                structures.space.bodies.add(structure.body);
                active.add(structure);
            }
        }
        structures.space.step(TICK, PARTS);
        active.forEach(FallingStructure::follow);
        int count = 0;
        for (final int[] cube : List.copyOf(structures.space.broken)) {
            final BlockPos pos = new BlockPos(cube[0], cube[1], cube[2]);
            final BlockState state = level.getBlockState(pos);
            if (Materials.standing(state).breaks() > 0) {
                Block.dropResources(state, level, pos);
                level.removeBlock(pos, false);
                FallingStructure.crumble(level, state, Vec3.atCenterOf(pos), count++ < FallingStructure.LOUD);
            }
        }
        int room = room(level);
        final boolean breaks = Config.FRACTURES.get();
        for (final FallingStructure structure : active) {
            final Fracture fracture = !breaks || structure.body.asleep() ? null : Fracture.of(structure.body, GRAVITY * TICK * Config.STRENGTH.get(), Math.min(CRACKS, room / 2),
                    (structure.tickCount + structure.getId()) % PATIENCE == 0);
            structure.body.forget();
            if (fracture != null || !structure.body.broken.isEmpty()) {
                room -= fracture == null ? 0 : fracture.changes.size();
                structure.wreck(fracture);
            }
        }
        active.forEach(Within::tick);
        lastMillis = (System.nanoTime() - start) / 1e6;
    }
}
