package dev.worldphysics;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.Containers;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Explosion;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.ShulkerBoxBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3d;

import java.util.ArrayList;
import java.util.List;

/** Explosions tear blocks out of structures and throw the rest away. */
public final class Blasting {
    private static final double STEP = 0.3;
    /** Strength an explosion loses per step in the open, as in the game itself. */
    private static final double FADE = 0.225;
    /** Momentum for a block right next to the explosion, per unit of its strength. A stone weighs 2. */
    private static final double PUSH = 5;
    private static final double MAX_SPEED = 25;
    private static final double MAX_SPIN = 8;

    private Blasting() {
    }

    public static void onExplosion(final Explosion explosion) {
        final ServerLevel level = explosion.level();
        // Wind only pushes.
        final boolean destroys = explosion.getBlockInteraction() == Explosion.BlockInteraction.DESTROY || explosion.getBlockInteraction() == Explosion.BlockInteraction.DESTROY_WITH_DECAY;
        final Vec3 center = explosion.center();
        final double reach = 2 * explosion.radius();
        for (final FallingStructure structure : List.copyOf(Structures.in(level))) {
            if (structure.isRemoved() || structure.position().distanceTo(center) > structure.reach() + reach) {
                continue;
            }
            final BlockState[] all = structure.states.clone();
            final List<Integer> gone = new ArrayList<>();
            for (int i = 0; i < all.length; i++) {
                final double left = explosion.radius() * (0.7 + 0.6 * level.getRandom().nextDouble());
                if (destroys && structure.middle(i).distanceTo(center) < reach
                        && left > loss(level, explosion, structure, center, surface(structure, i, center))) {
                    gone.add(i);
                }
            }
            final List<FallingStructure> rest;
            if (gone.isEmpty()) {
                rest = List.of(structure);
            } else {
                gone.forEach(i -> {
                    drop(level, explosion, structure, i);
                    all[i] = null;
                });
                rest = structure.rebuild(all, structure.contentsNow(), null);
            }
            for (final FallingStructure part : rest) {
                push(level, explosion, part, center, reach);
            }
        }
    }

    /** The point of a block that is hit first. */
    private static Vec3 surface(final FallingStructure structure, final int cell, final Vec3 center) {
        final Vec3 local = structure.toLocal(center);
        final int x = structure.cells[3 * cell], y = structure.cells[3 * cell + 1], z = structure.cells[3 * cell + 2];
        return structure.toWorld(new Vec3(Math.clamp(local.x, x + 0.1, x + 0.9), Math.clamp(local.y, y + 0.1, y + 0.9), Math.clamp(local.z, z + 0.1, z + 0.9)));
    }

    /** What an explosion loses on its way through blocks of the world and of the structure. */
    private static double loss(final ServerLevel level, final Explosion explosion, final FallingStructure structure, final Vec3 from, final Vec3 to) {
        final double length = to.distanceTo(from);
        final int steps = (int) (length / STEP);
        double loss = 0;
        for (int i = 0; i <= steps; i++) {
            final Vec3 at = from.lerp(to, steps == 0 ? 1 : (double) i / steps);
            final BlockPos pos = BlockPos.containing(at);
            final BlockState state = level.getBlockState(pos);
            loss += FADE;
            if (!state.isAir()) {
                loss += (SlantedBlock.behind(level, pos, state).getBlock().getExplosionResistance() + 0.3) * STEP;
            }
            final BlockPos local = BlockPos.containing(structure.toLocal(at));
            final int cell = structure.cell(local.getX(), local.getY(), local.getZ());
            if (cell >= 0) {
                final BlockState inside = structure.sources[cell] != null ? structure.sources[cell] : structure.states[cell];
                loss += (inside.getBlock().getExplosionResistance() + 0.3) * STEP;
            }
        }
        return loss;
    }

    private static void push(final ServerLevel level, final Explosion explosion, final FallingStructure part, final Vec3 center, final double reach) {
        final Vector3d speed = new Vector3d(part.body.velocity), spin = new Vector3d(part.body.spin);
        for (int i = 0; i < part.states.length; i++) {
            final Vec3 middle = part.middle(i);
            final double distance = middle.distanceTo(center);
            if (distance >= reach) {
                continue;
            }
            // Blocks behind a wall or behind the rest of the structure get less.
            final double shelter = Math.max(0, 1 - Math.max(0, loss(level, explosion, part, center, middle) - FADE * (distance / STEP + 1)) / (2 * explosion.radius()));
            final Vec3 way = distance < 0.01 ? new Vec3(0, 1, 0) : middle.subtract(center).scale(1 / distance);
            final double force = PUSH * explosion.radius() * (1 - distance / reach) * shelter * Math.min(1, 2 * part.body.mass / part.states.length);
            if (force > 0) {
                part.body.kick(new Vector3d(middle.x, middle.y, middle.z), new Vector3d(way.x * force, way.y * force + 0.2 * force, way.z * force));
            }
        }
        limit(part.body.velocity, speed, MAX_SPEED);
        limit(part.body.spin, spin, MAX_SPIN);
    }

    private static void limit(final Vector3d now, final Vector3d before, final double most) {
        final Vector3d change = now.sub(before, new Vector3d());
        if (change.length() > most) {
            now.set(before).fma(most / change.length(), change);
        }
    }

    private static void drop(final ServerLevel level, final Explosion explosion, final FallingStructure structure, final int cell) {
        final BlockState state = structure.states[cell];
        final BlockPos at = BlockPos.containing(structure.middle(cell));
        final BlockEntity entity = structure.blockEntity(cell, at);
        if (entity instanceof final Container container && !(state.getBlock() instanceof ShulkerBoxBlock)) {
            entity.setLevel(level);
            Containers.dropContents(level, at, container);
        }
        if (state.getBlock().dropFromExplosion(explosion)) {
            final LootParams.Builder loot = new LootParams.Builder(level).withParameter(LootContextParams.ORIGIN, Vec3.atCenterOf(at))
                    .withParameter(LootContextParams.TOOL, ItemStack.EMPTY).withOptionalParameter(LootContextParams.BLOCK_ENTITY, entity)
                    .withOptionalParameter(LootContextParams.THIS_ENTITY, explosion.getDirectSourceEntity());
            if (explosion.getBlockInteraction() == Explosion.BlockInteraction.DESTROY_WITH_DECAY) {
                loot.withParameter(LootContextParams.EXPLOSION_RADIUS, explosion.radius());
            }
            state.getDrops(loot).forEach(stack -> Block.popResource(level, at, stack));
        }
        state.getBlock().wasExploded(level, at, explosion); // sets off TNT
    }
}
