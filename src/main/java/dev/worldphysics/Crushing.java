package dev.worldphysics;

import dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.SubLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.neoforged.neoforge.event.tick.LevelTickEvent;
import org.joml.Vector3d;

import java.util.List;

/** Falling structures hurt whoever they hit, depending on how fast and how heavy they are. */
final class Crushing {
    static final ResourceKey<DamageType> CRUSHED = ResourceKey.create(Registries.DAMAGE_TYPE, ResourceLocation.fromNamespaceAndPath(WorldPhysics.MOD_ID, "crushed"));
    /** Blocks per second below which a hit is only a shove. */
    private static final double HARMLESS = 2.5;
    private static final double TICK = 0.05;
    private static final double REACH = 0.1;

    private Crushing() {
    }

    static float damage(final double speed, final double mass) {
        return speed <= HARMLESS ? 0 : (float) ((speed - HARMLESS) * Math.min(5, 1 + Math.sqrt(mass)) * Config.CRUSH_DAMAGE.get());
    }

    static void onLevelTick(final LevelTickEvent.Post event) {
        if (!(event.getLevel() instanceof final ServerLevel level) || !Config.ENABLED.get() || Config.CRUSH_DAMAGE.get() <= 0) {
            return;
        }
        final ServerSubLevelContainer container = SubLevelContainer.getContainer(level);
        if (container == null) {
            return;
        }
        for (final SubLevel subLevel : List.copyOf(container.getAllSubLevels())) {
            if (subLevel.isRemoved() || !(subLevel instanceof final ServerSubLevel structure)) {
                continue;
            }
            final var b = structure.boundingBox();
            final AABB box = new AABB(b.minX(), b.minY(), b.minZ(), b.maxX(), b.maxY(), b.maxZ());
            final double size = Math.max(box.getXsize(), Math.max(box.getYsize(), box.getZsize()));
            if (structure.latestLinearVelocity.length() + structure.latestAngularVelocity.length() * size <= HARMLESS) {
                continue;
            }
            for (final LivingEntity entity : level.getEntitiesOfClass(LivingEntity.class, box.inflate(1), e -> e.isAlive() && !e.isSpectator())) {
                final double speed = hitSpeed(level, structure, entity);
                final float damage = damage(speed, structure.getMassTracker().getMass());
                if (damage > 0) {
                    entity.hurt(level.damageSources().source(CRUSHED), damage);
                }
            }
        }
    }

    /** How fast the structure closes in on the entity where it touches it now or within the next tick. */
    private static double hitSpeed(final ServerLevel level, final ServerSubLevel structure, final LivingEntity entity) {
        final AABB body = entity.getBoundingBox().inflate(REACH);
        final Vec3 center = body.getCenter();
        final var middle = structure.logicalPose().position();
        final int layers = Math.max(2, (int) Math.ceil(body.getYsize() / 0.4));
        double fastest = 0;
        for (int ix = 0; ix <= 2; ix++) {
            for (int iy = 0; iy <= layers; iy++) {
                for (int iz = 0; iz <= 2; iz++) {
                    final Vec3 point = new Vec3(body.minX + body.getXsize() * ix / 2, body.minY + body.getYsize() * iy / layers, body.minZ + body.getZsize() * iz / 2);
                    final Vector3d arm = new Vector3d(point.x - middle.x(), point.y - middle.y(), point.z - middle.z());
                    final Vector3d velocity = structure.latestAngularVelocity.cross(arm, new Vector3d()).add(structure.latestLinearVelocity);
                    final Vec3 inward = center.subtract(point).normalize();
                    final double speed = velocity.dot(inward.x, inward.y, inward.z);
                    if (speed > Math.max(fastest, HARMLESS) && (isSolid(level, structure, point)
                            || isSolid(level, structure, point.subtract(velocity.x * TICK, velocity.y * TICK, velocity.z * TICK)))) {
                        fastest = speed;
                    }
                }
            }
        }
        return fastest;
    }

    private static boolean isSolid(final ServerLevel level, final ServerSubLevel structure, final Vec3 point) {
        final Vec3 local = structure.logicalPose().transformPositionInverse(point);
        final BlockPos pos = BlockPos.containing(local);
        final BlockState state = level.getBlockState(pos);
        if (state.isAir() || state.getBlock() instanceof LeavesBlock) {
            return false; // a crown only brushes past
        }
        final VoxelShape shape = state.getCollisionShape(level, pos);
        if (shape.isEmpty()) {
            return false;
        }
        final Vec3 inside = local.subtract(pos.getX(), pos.getY(), pos.getZ());
        return shape.toAabbs().stream().anyMatch(part -> part.contains(inside));
    }
}
