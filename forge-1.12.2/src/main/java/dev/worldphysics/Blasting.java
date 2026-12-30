package dev.worldphysics;

import dev.worldphysics.joml.Vector3d;
import net.minecraft.block.Block;
import net.minecraft.block.BlockShulkerBox;
import net.minecraft.block.state.IBlockState;
import net.minecraft.entity.Entity;
import net.minecraft.inventory.IInventory;
import net.minecraft.inventory.InventoryHelper;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.Explosion;
import net.minecraft.world.WorldServer;
import net.minecraftforge.event.world.ExplosionEvent;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.relauncher.ReflectionHelper;

import java.util.ArrayList;
import java.util.Collections;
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

    private final WorldServer world;
    private final Explosion explosion;
    private final Vec3d center;
    private final float radius;
    private final Entity exploder;

    Blasting() {
        this.world = null;
        this.explosion = null;
        this.center = null;
        this.radius = 0;
        this.exploder = null;
    }

    private Blasting(final WorldServer world, final Explosion explosion) {
        this.world = world;
        this.explosion = explosion;
        this.center = explosion.getPosition();
        this.radius = ReflectionHelper.<Float, Explosion>getPrivateValue(Explosion.class, explosion, "size", "field_77280_f");
        this.exploder = ReflectionHelper.getPrivateValue(Explosion.class, explosion, "exploder", "field_77283_e");
    }

    @SubscribeEvent
    public void onExplosion(final ExplosionEvent.Detonate event) {
        if (event.getWorld() instanceof WorldServer && !Structures.in(event.getWorld()).isEmpty()) {
            new Blasting((WorldServer) event.getWorld(), event.getExplosion()).run();
        }
    }

    private void run() {
        final boolean breaks = ReflectionHelper.<Boolean, Explosion>getPrivateValue(Explosion.class, this.explosion, "damagesTerrain", "field_82755_b");
        final double reach = 2 * this.radius;
        for (final FallingStructure structure : new ArrayList<>(Structures.in(this.world))) {
            if (structure.isDead || structure.position().distanceTo(this.center) > structure.reach() + reach) {
                continue;
            }
            final IBlockState[] all = structure.states.clone();
            final List<Integer> gone = new ArrayList<>();
            for (int i = 0; i < all.length; i++) {
                final double left = this.radius * (0.7 + 0.6 * this.world.rand.nextDouble());
                if (breaks && structure.middle(i).distanceTo(this.center) < reach && left > this.loss(structure, this.surface(structure, i))) {
                    gone.add(i);
                }
            }
            final List<FallingStructure> rest;
            if (gone.isEmpty()) {
                rest = Collections.singletonList(structure);
            } else {
                gone.forEach(i -> {
                    this.drop(structure, i);
                    all[i] = null;
                });
                rest = structure.rebuild(all, structure.contentsNow(), null);
            }
            for (final FallingStructure part : rest) {
                this.push(part, reach);
            }
        }
    }

    /** The point of a block that is hit first. */
    private Vec3d surface(final FallingStructure structure, final int cell) {
        final Vec3d local = structure.toLocal(this.center);
        final int x = structure.cells[3 * cell], y = structure.cells[3 * cell + 1], z = structure.cells[3 * cell + 2];
        return structure.toWorld(new Vec3d(Masses.clamp(local.x, x + 0.1, x + 0.9), Masses.clamp(local.y, y + 0.1, y + 0.9), Masses.clamp(local.z, z + 0.1, z + 0.9)));
    }

    /** What an explosion loses on its way through blocks of the world and of the structure. */
    private double loss(final FallingStructure structure, final Vec3d to) {
        final double length = to.distanceTo(this.center);
        final int steps = (int) (length / STEP);
        double loss = 0;
        for (int i = 0; i <= steps; i++) {
            final Vec3d at = this.center.add(to.subtract(this.center).scale(steps == 0 ? 1 : (double) i / steps));
            final BlockPos pos = new BlockPos(at);
            final IBlockState state = this.world.getBlockState(pos);
            loss += FADE;
            if (!Kind.of(state).air) {
                loss += (state.getBlock().getExplosionResistance(this.world, pos, this.exploder, this.explosion) + 0.3) * STEP;
            }
            final BlockPos local = new BlockPos(structure.toLocal(at));
            final int cell = structure.cell(local.getX(), local.getY(), local.getZ());
            if (cell >= 0) {
                loss += (structure.source(cell).getBlock().getExplosionResistance(this.exploder) + 0.3) * STEP;
            }
        }
        return loss;
    }

    private void push(final FallingStructure part, final double reach) {
        final Vector3d speed = new Vector3d(part.body.velocity), spin = new Vector3d(part.body.spin);
        for (int i = 0; i < part.states.length; i++) {
            final Vec3d middle = part.middle(i);
            final double distance = middle.distanceTo(this.center);
            if (distance >= reach) {
                continue;
            }
            // Blocks behind a wall or behind the rest of the structure get less.
            final double shelter = Math.max(0, 1 - Math.max(0, this.loss(part, middle) - FADE * (distance / STEP + 1)) / (2 * this.radius));
            final Vec3d way = distance < 0.01 ? new Vec3d(0, 1, 0) : middle.subtract(this.center).scale(1 / distance);
            final double force = PUSH * this.radius * (1 - distance / reach) * shelter * Math.min(1, 2 * part.body.mass / part.states.length);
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

    private void drop(final FallingStructure structure, final int cell) {
        final IBlockState state = structure.states[cell];
        final Block block = state.getBlock();
        final BlockPos at = new BlockPos(structure.middle(cell));
        final TileEntity entity = structure.tileEntity(cell, at);
        if (block instanceof BlockShulkerBox) {
            Block.spawnAsEntity(this.world, at, Drops.packed(state, entity));
        } else {
            if (entity instanceof IInventory) {
                InventoryHelper.dropInventoryItems(this.world, at, (IInventory) entity);
            }
            if (block.canDropFromExplosion(this.explosion)) {
                Within.drops(structure, cell, null, 0).forEach(stack -> {
                    if (this.world.rand.nextFloat() <= 1 / this.radius) {
                        Block.spawnAsEntity(this.world, at, stack);
                    }
                });
            }
        }
        block.onExplosionDestroy(this.world, at, this.explosion); // sets off TNT
    }
}
