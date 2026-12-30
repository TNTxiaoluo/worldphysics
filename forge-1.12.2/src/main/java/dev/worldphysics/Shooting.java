package dev.worldphysics;

import com.google.common.collect.MapMaker;
import dev.worldphysics.joml.Quaterniond;
import dev.worldphysics.joml.Vector3d;
import net.minecraft.block.Block;
import net.minecraft.block.BlockTNT;
import net.minecraft.block.state.IBlockState;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.projectile.EntityArrow;
import net.minecraft.init.Blocks;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.RayTraceResult;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;
import net.minecraftforge.fml.relauncher.ReflectionHelper;

import java.lang.reflect.Field;
import java.util.Map;

/** Arrows and everything else that is shot or thrown hits structures like ordinary blocks. */
final class Shooting {
    /** Weights compared to a log, which has 0.5. */
    private static final double ARROW = 0.03, THROWN = 0.01;
    private static final double TICKS = 20;
    /** How far the end of a stuck arrow is away from the surface, as in the game itself. */
    private static final double OUT = 0.05;
    private static final int LIFE = 1200;
    private static final Map<EntityArrow, Stuck> STUCK = new MapMaker().weakKeys().makeMap();
    private static final Field IN_GROUND = ReflectionHelper.findField(EntityArrow.class, "inGround", "field_70254_i"),
            IN_TILE = ReflectionHelper.findField(EntityArrow.class, "inTile", "field_145790_g");

    private Shooting() {
    }

    /** A hit on a structure. The position of the block is where it is in the world now. */
    static final class StructureHit extends RayTraceResult {
        private final FallingStructure structure;
        private final BlockPos block;

        private StructureHit(final FallingStructure structure, final RayTraceResult local, final Vec3d location, final EnumFacing side) {
            super(location, side, new BlockPos(location));
            this.structure = structure;
            this.block = local.getBlockPos();
        }
    }

    /** An arrow in a structure moves and turns with it. */
    private static final class Stuck {
        private final FallingStructure structure;
        private final BlockPos block;
        private final Vec3d at;
        private final Vector3d way;
        private int age;

        private Stuck(final EntityArrow arrow, final StructureHit hit) {
            Vec3d moving = new Vec3d(arrow.motionX, arrow.motionY, arrow.motionZ);
            moving = (moving.lengthSquared() > 1.0E-9 ? moving : arrow.getLookVec()).normalize();
            this.structure = hit.structure;
            this.block = hit.block;
            this.at = hit.structure.toLocal(hit.hitVec.subtract(moving.scale(OUT)));
            this.way = new Quaterniond(hit.structure.now).transformInverse(new Vector3d(moving.x, moving.y, moving.z));
        }

        private boolean holds(final EntityArrow arrow) {
            return !this.structure.isDead && this.structure.world == arrow.world && this.structure.cell(this.block) >= 0;
        }

        private void move(final EntityArrow arrow) {
            final Vec3d to = this.structure.toWorld(this.at);
            final Vector3d d = new Quaterniond(this.structure.now).transform(new Vector3d(this.way));
            arrow.prevPosX = arrow.posX;
            arrow.prevPosY = arrow.posY;
            arrow.prevPosZ = arrow.posZ;
            arrow.setPosition(to.x, to.y, to.z);
            arrow.motionX = arrow.motionY = arrow.motionZ = 0;
            arrow.prevRotationYaw = arrow.rotationYaw = (float) Math.toDegrees(Math.atan2(d.x, d.z));
            arrow.prevRotationPitch = arrow.rotationPitch = (float) Math.toDegrees(Math.atan2(d.y, Math.hypot(d.x, d.z)));
        }
    }

    /** @param found what is hit in the world itself, or null */
    static RayTraceResult clip(final World world, final Vec3d from, final Vec3d to, final RayTraceResult found) {
        final boolean missed = found == null || found.typeOfHit == RayTraceResult.Type.MISS;
        final Vec3d end = missed ? to : found.hitVec;
        final double length = end.distanceTo(from);
        RayTraceResult first = found;
        double least = Double.MAX_VALUE;
        for (final FallingStructure structure : Structures.in(world)) {
            final double reach = structure.reach() + length;
            if (structure.getDistanceSq(from.x, from.y, from.z) > reach * reach) {
                continue;
            }
            final RayTraceResult hit = structure.clip(from, end, true);
            if (hit != null) {
                final Vec3d location = structure.toWorld(hit.hitVec);
                final double distance = location.distanceTo(from);
                if (distance < least) {
                    least = distance;
                    first = new StructureHit(structure, hit, location, structure.toWorld(hit.sideHit));
                }
            }
        }
        return first;
    }

    static void hit(final Entity projectile, final RayTraceResult result) {
        if (!(result instanceof StructureHit)) {
            return;
        }
        final StructureHit hit = (StructureHit) result;
        final FallingStructure structure = hit.structure;
        final World world = projectile.world;
        if (world.isRemote || structure.isDead) {
            return;
        }
        final Vec3d at = hit.hitVec, push = new Vec3d(projectile.motionX, projectile.motionY, projectile.motionZ).scale(TICKS * (projectile instanceof EntityArrow ? ARROW : THROWN));
        structure.body.kick(new Vector3d(at.x, at.y, at.z), new Vector3d(push.x, push.y, push.z));
        final int cell = structure.cell(hit.block);
        final IBlockState state = cell < 0 ? null : structure.states[cell];
        if (state != null && state.getBlock() instanceof BlockTNT && projectile.isBurning()) {
            final Entity owner = projectile instanceof EntityArrow ? ((EntityArrow) projectile).shootingEntity : null;
            if (owner instanceof EntityPlayer || world.getGameRules().getBoolean("mobGriefing")) {
                ((BlockTNT) state.getBlock()).explode(world, hit.getBlockPos(), state.withProperty(BlockTNT.EXPLODE, true), owner instanceof EntityLivingBase ? (EntityLivingBase) owner : null);
                structure.change(cell, null, null);
            }
        }
    }

    static void stick(final EntityArrow arrow, final RayTraceResult result) {
        if (result instanceof StructureHit) {
            hit(arrow, result);
            STUCK.put(arrow, new Stuck(arrow, (StructureHit) result));
        } else {
            STUCK.remove(arrow);
        }
    }

    /** @return whether the arrow is stuck in a structure, so that it does nothing else */
    static boolean follow(final EntityArrow arrow) {
        final Stuck stuck = STUCK.get(arrow);
        try {
            if (!IN_GROUND.getBoolean(arrow)) {
                if (stuck != null) {
                    STUCK.remove(arrow);
                }
                return false;
            }
            if (stuck != null && stuck.holds(arrow)) {
                arrow.onEntityUpdate();
                if (arrow.arrowShake > 0) {
                    arrow.arrowShake--;
                }
                stuck.move(arrow);
                if (++stuck.age >= LIFE && !arrow.world.isRemote) {
                    arrow.setDead();
                }
                return true;
            }
            final Block in = (Block) IN_TILE.get(arrow);
            if (stuck != null || in == null || in == Blocks.AIR) {
                // The structure it was stuck in is gone, or the world was loaded again.
                STUCK.remove(arrow);
                IN_GROUND.setBoolean(arrow, false);
            }
        } catch (final IllegalAccessException e) {
            throw new IllegalStateException(e);
        }
        return false;
    }
}
