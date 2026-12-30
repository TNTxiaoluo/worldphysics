package dev.worldphysics;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.arrow.AbstractArrow;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.TntBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3d;

/** Arrows and everything else that is shot or thrown hits structures like ordinary blocks. */
public final class Shooting {
    /** Weights compared to a log, which has 0.5. */
    private static final double ARROW = 0.03, THROWN = 0.01;
    private static final double TICKS = 20;
    /** How far the end of a stuck arrow is away from the surface, as in the game itself. */
    private static final double OUT = 0.05;

    private Shooting() {
    }

    /** A hit on a structure. The position of the block is where it is in the world now. */
    public static final class StructureHit extends BlockHitResult {
        private final FallingStructure structure;
        private final BlockPos block;

        private StructureHit(final FallingStructure structure, final BlockHitResult local, final Vec3 location, final Direction side) {
            super(location, side, BlockPos.containing(location), local.isInside());
            this.structure = structure;
            this.block = local.getBlockPos();
        }
    }

    /** An arrow in a structure moves and turns with it. */
    public record Stuck(FallingStructure structure, BlockPos block, Vec3 at, Vector3d way) {
        public static Stuck of(final AbstractArrow arrow, final StructureHit hit) {
            final Vec3 moving = arrow.getDeltaMovement(), way = (moving.lengthSqr() > 1.0E-9 ? moving : arrow.getLookAngle()).normalize();
            final Vec3 at = hit.structure.toLocal(hit.getLocation().subtract(way.scale(OUT)));
            return new Stuck(hit.structure, hit.block, at, new org.joml.Quaterniond(hit.structure.now).transformInverse(new Vector3d(way.x, way.y, way.z)));
        }

        public boolean holds(final AbstractArrow arrow) {
            return !this.structure.isRemoved() && this.structure.level() == arrow.level() && this.structure.cell(this.block.getX(), this.block.getY(), this.block.getZ()) >= 0;
        }

        public void move(final AbstractArrow arrow) {
            arrow.setPos(this.structure.toWorld(this.at));
            final Vector3d d = new org.joml.Quaterniond(this.structure.now).transform(new Vector3d(this.way));
            arrow.setYRot((float) (Mth.atan2(d.x, d.z) * Mth.RAD_TO_DEG));
            arrow.setXRot((float) (Mth.atan2(d.y, Math.hypot(d.x, d.z)) * Mth.RAD_TO_DEG));
        }
    }

    /** @param found what is hit in the world itself */
    public static BlockHitResult clip(final Level level, final ClipContext way, final BlockHitResult found) {
        final Vec3 from = way.getFrom(), to = found.getType() == HitResult.Type.MISS ? way.getTo() : found.getLocation();
        final double length = to.distanceTo(from);
        BlockHitResult first = found;
        double least = Double.MAX_VALUE;
        for (final FallingStructure structure : Structures.in(level)) {
            final double reach = structure.reach() + length;
            if (structure.distanceToSqr(from) > reach * reach) {
                continue;
            }
            final BlockHitResult hit = structure.clip(from, to, true, false);
            if (hit != null) {
                final Vec3 location = structure.toWorld(hit.getLocation());
                final double distance = location.distanceTo(from);
                if (distance < least) {
                    least = distance;
                    first = new StructureHit(structure, hit, location, structure.toWorld(hit.getDirection()));
                }
            }
        }
        return first;
    }

    public static void hit(final Projectile projectile, final StructureHit hit) {
        final FallingStructure structure = hit.structure;
        if (!(projectile.level() instanceof final ServerLevel level) || structure.isRemoved()) {
            return;
        }
        final Vec3 at = hit.getLocation(), push = projectile.getDeltaMovement().scale(TICKS * (projectile instanceof AbstractArrow ? ARROW : THROWN));
        structure.body.kick(new Vector3d(at.x, at.y, at.z), new Vector3d(push.x, push.y, push.z));
        final int cell = structure.cell(hit.block.getX(), hit.block.getY(), hit.block.getZ());
        final BlockState state = cell < 0 ? null : structure.states[cell];
        if (state != null && state.getBlock() instanceof TntBlock && projectile.isOnFire() && projectile.mayInteract(level, hit.getBlockPos())) {
            final boolean lit;
            //#if >=26.3
            lit = TntBlock.prime(level, hit.getBlockPos(), projectile.getOwner() instanceof final LivingEntity owner ? owner : null, ItemStack.EMPTY);
            //#elseif >=1.21.5
            //$$ lit = TntBlock.prime(level, hit.getBlockPos());
            //#else
            //$$ TntBlock.explode(level, hit.getBlockPos());
            //$$ lit = true;
            //#endif
            if (lit) {
                structure.change(cell, null, null);
            }
        }
    }
}